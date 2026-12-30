package com.rentalx.playa.data.sources

import com.rentalx.playa.data.TrackLog
import com.rentalx.playa.data.TrackRatingStore
import com.rentalx.playa.data.model.Song
import com.rentalx.playa.data.model.durationMillis
import com.rentalx.playa.data.model.normalizedArtistName
import com.rentalx.playa.data.personalization.WaveMemory
import com.rentalx.playa.data.settings.AppSettings
import com.rentalx.playa.data.soundcloud.SoundCloudPlaylistImporter
import com.rentalx.playa.data.soundcloud.toSearchSong
import com.rentalx.playa.data.yandex.YandexMusicApi
import com.rentalx.playa.playback.PersonalWavePlanner
import com.rentalx.playa.playback.QueueBuilder
import com.rentalx.playa.playback.RecordingIdentity
import com.rentalx.playa.playback.WaveSession
import com.rentalx.playa.playback.isUnwantedWaveUpload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A station's next tracks, built from the catalogues this app can actually
 * reach — not from YouTube, which is what a network in a country Google does
 * not serve simply never answers.
 *
 * The radio used to be one call: the seed's YouTube "next" queue. When that
 * call is refused (403 from a blocked network is the common one, a missing
 * YouTube twin is the other), the station had nothing at all, and the only way
 * to hear anything was to press play on a row by hand.
 *
 * This asks every other configured source for the seed's *artist* — the same
 * question a station asks, in the words each catalogue understands — and keeps
 * what comes back, minus the seed itself. The rows it returns are the sources'
 * own, so playing one goes back to the source that named it rather than
 * paying for a YouTube match.
 */
object SourceRadio {

    /** How long one source is given before the station moves on without it. */
    private const val PER_SOURCE_TIMEOUT_MS = 3_000L

    /** Ceiling for Yandex's recording-level similarity and track station. */
    private const val TRACK_SIMILAR_TIMEOUT_MS = 1_500L

    /**
     * After a timeout or a network error Yandex's similar list is not asked
     * again for this long. Without it every seed of a wave pays the full
     * timeout before the source fallback is reached, which is what made the
     * station crawl or come back empty when the network blocks Yandex.
     */
    private const val YANDEX_SIMILAR_BACKOFF_MS = 2 * 60 * 1000L

    @Volatile
    private var yandexSimilarRefusedUntilMs = 0L

    internal fun yandexSimilarAvailable(now: Long = System.currentTimeMillis()): Boolean =
        now >= yandexSimilarRefusedUntilMs

    internal fun resetYandexSimilarBackoffForTest() {
        yandexSimilarRefusedUntilMs = 0L
    }

    /**
     * Sources asked for one seed.
     *
     * The planner asks a radio per seed, so every source in this list is a
     * request on the way to the first track: the three the listener's own order
     * puts first answer for a station, and the rest are not worth the wait.
     */
    private const val SOURCES_PER_SEED = 3

    /** How long an artist's answer is reused: seeds repeat across one wave. */
    private const val RESULT_CACHE_MS = 2 * 60 * 1000L

    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Song>>>()

    /**
     * Sources that answered too slowly to be worth asking again for a while.
     *
     * A station asks a radio per seed, and one catalogue that takes two seconds
     * per question sets the pace for the whole station — the first wave measures
     * that, and the next five minutes go to the catalogues that answer.
     */
    private val slowSources = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private const val SLOW_SOURCE_NANOS = 1_200_000_000L
    private const val SLOW_SOURCE_REST_MS = 5 * 60 * 1000L

    /**
     * Where the next rotor request resumes, and what this session has already
     * served. The rotor answers five tracks per request and repeats them until
     * it is handed the last id back as `queue`; without these two values every
     * press of the pill was the same five songs.
     */
    @Volatile
    private var waveCursor: String? = null

    private val servedWaveIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** How many batches one call walks, so a press never waits on the whole day. */
    private const val WAVE_MAX_PAGES = 1

    /** Serialises rotor reads so a cancelled quick attempt cannot eat another call's page. */
    private val waveMutex = Mutex()

    /**
     * The account's own «Моя волна», when there is an account at all.
     *
     * Asked before anything this app invents: the rotor already knows what the
     * listener plays, in every genre they play it in — a per-seed artist search
     * can only offer more of the same artist, which is not a station.
     *
     * Every call walks the rotor's cursor from where the last one stopped, so
     * the next press continues the station instead of replaying its first page.
     * One page is fetched by default: five tracks are enough to start playing,
     * and waiting for several sequential pages is what made the pill feel stuck.
     */
    suspend fun yandexPersonalWave(
        limit: Int,
        maxPages: Int = WAVE_MAX_PAGES,
    ): List<Song> = waveMutex.withLock {
        val configId = SourceRegistry.activeForPlayback()
            .firstOrNull { it.kind == SourceKind.YANDEX_MUSIC }
            ?.configId ?: return@withLock emptyList()
        val token = AppSettings.yandexMusicToken.value.trim()
        if (token.isBlank()) return@withLock emptyList()

        val api = YandexMusicApi()
        val rows = mutableListOf<Song>()
        val seen = HashSet<String>()
        val freshIds = ArrayList<String>()
        var cursor = waveCursor
        var fetchedAny = false
        var reachedEnd = false
        var pages = 0
        while (rows.size < limit && pages < maxPages.coerceAtLeast(1)) {
            pages++
            val batch = withTimeoutOrNull(PER_SOURCE_TIMEOUT_MS * 2) {
                runCatching { api.waveTracks(token, queue = cursor) }
                    .onFailure {
                        if (it is CancellationException) throw it
                        TrackLog.d("Playa", "wave radio: personal rotor failed: ${it.message}")
                    }
                    .getOrNull()
            } ?: break
            fetchedAny = true
            val fresh = batch.tracks.filter { track ->
                val id = track.id
                id.isNotBlank() && seen.add(id) && id !in servedWaveIds
            }
            freshIds += fresh.map { it.id }
            rows += fresh.map { it.toSourceSong(configId) }
            val next = batch.cursor
            if (next == null || next == cursor || batch.tracks.isEmpty()) {
                // The station has run out of new tracks for now: begin again
                // rather than ask the same exhausted page forever.
                cursor = null
                reachedEnd = true
                break
            }
            cursor = next
        }
        // Commit only after the fetch finished normally. A timed-out or
        // cancelled attempt used to leave its ids in servedWaveIds while the
        // cursor stayed put, so the next call filtered out the very page it
        // had just fetched.
        if (fetchedAny) {
            if (reachedEnd) {
                waveCursor = null
                servedWaveIds.clear()
            } else {
                waveCursor = cursor
                servedWaveIds.addAll(freshIds)
            }
        }
        if (rows.isEmpty()) return@withLock emptyList()
        val disliked = TrackRatingStore.dislikedSongs()
        val liked = TrackRatingStore.likedSongs()
        val recentServed = WaveMemory.recentlyServed()
        val playable = rows
            .filterNot { isUnwantedWaveUpload(it) }
            .filterNot { TrackRatingStore.isDisliked(it, disliked) }
            // RX Wave recommends music the listener does not already have:
            // a liked song is not a suggestion, and the rotor's own favourites
            // used to be led first plus a few more injected on every refill.
            .filterNot { song -> liked.any { QueueBuilder.isSameRecording(it, song) } }
        val nonRecent = playable.filterNot { song ->
            song.videoId in recentServed.videoIds ||
                PersonalWavePlanner.recordingKey(song) in recentServed.recordings
        }
        val result = nonRecent
        TrackLog.d(
            "Playa",
            "wave radio: personal rotor → ${rows.size} tracks, ${result.size} after ratings/dedup, " +
                "cursor ${cursor ?: "reset"}",
        )
        return@withLock result
    }

    /**
     * Tracks Yandex Music places next to [seed]: the recording's own similar
     * list plus one page of Yandex's track station. Both follow the catalogue's
     * similarity graph rather than an artist-name search, which is why this is
     * asked before [related] for a track-seeded wave.
     */
    suspend fun yandexTrackWave(seed: Song, limit: Int): List<Song> {
        val (configId, trackId) = SourceRegistry.parseTrackKey(seed.videoId) ?: return emptyList()
        if (SourceRegistry.config(configId)?.kind != SourceKind.YANDEX_MUSIC) return emptyList()
        val token = AppSettings.yandexMusicToken.value.trim()
        if (token.isBlank()) return emptyList()
        val fetchLimit = (limit * 3).coerceAtLeast(36)
        val cacheKey = "yandex-track:$trackId|$fetchLimit"
        val now = System.currentTimeMillis()
        cache[cacheKey]?.let { (at, rows) ->
            if (now - at < RESULT_CACHE_MS) return freshRelated(rows, limit)
        }
        if (!yandexSimilarAvailable(now)) return emptyList()
        val api = YandexMusicApi()
        // Recording-level similarity only. The rotor's `track:<id>` station is
        // deliberately not asked: for a niche track Yandex can answer with the
        // account's personal wave instead, pouring unrelated pop/rap into a
        // phonk track station. `similarTracks` follows the actual recording
        // graph and returned clean phonk rows for ANIMESTAR.
        var failed = false
        val fetched = withTimeoutOrNull(TRACK_SIMILAR_TIMEOUT_MS) {
            runCatching { api.similarTracks(token, trackId) }
                .onFailure {
                    if (it is CancellationException) throw it
                    failed = true
                    TrackLog.d("Playa", "track wave: Yandex similar failed: ${it.message}")
                }
                .getOrNull()
        }
        if (fetched == null) {
            failed = true
            TrackLog.d(
                "Playa",
                "track wave: Yandex similar timed out after ${TRACK_SIMILAR_TIMEOUT_MS}ms",
            )
        }
        val rows = fetched.orEmpty()
            .map { it.toSourceSong(configId) }
            .filterNot { isUnwantedWaveUpload(it) }
            .filterNot { RecordingIdentity.sameRecording(seed, it) }
            .let(RecordingIdentity::distinctSongs)
            .take(fetchLimit)
        if (failed) {
            yandexSimilarRefusedUntilMs = System.currentTimeMillis() + YANDEX_SIMILAR_BACKOFF_MS
        } else if (rows.isNotEmpty()) {
            yandexSimilarRefusedUntilMs = 0L
        }
        TrackLog.d("Playa", "track wave: Yandex similar → ${rows.size} tracks")
        if (rows.isNotEmpty()) {
            if (cache.size > 32) cache.clear()
            cache[cacheKey] = now to rows
        }
        return freshRelated(rows, limit)
    }

    /**
     * Tracks near [seed], from every source that can answer.
     *
     * [limit] is per source: a catalogue that answers with ten kin of the seed
     * is more useful than four catalogues that each answered one.
     */
    suspend fun related(
        seed: Song,
        limit: Int,
        timeoutMs: Long = PER_SOURCE_TIMEOUT_MS,
    ): List<Song> {
        val artist = normalizedArtistName(seed.artist)
        val query = artist.ifBlank { seed.title }.ifBlank { return emptyList() }
        // Ask every source for a deeper slice than the batch needs: the top rows
        // are the ones already played, and a search that only returns those can
        // never offer anything fresh. Cached rows stay wide; the recent window
        // is applied when answering so each refill sees the next fresh rows.
        val fetchLimit = (limit * 3).coerceAtLeast(36)
        val cacheKey = "$query|${seed.videoId}|${seed.title.lowercase()}|$fetchLimit"
        val now = System.currentTimeMillis()
        cache[cacheKey]?.let { (at, rows) ->
            if (now - at < RESULT_CACHE_MS) return freshRelated(rows, limit)
        }
        val (primaryRows, cloudRows) = coroutineScope {
            val nonYouTube = SourceRegistry.activeForPlayback()
                .filter { it.kind != SourceKind.YOUTUBE }
                .sortedBy { it.kind.rank }
            val fastSources = nonYouTube.filter { source ->
                val until = slowSources[source.configId] ?: 0L
                now >= until
            }
            val sourceJobs = fastSources.ifEmpty { nonYouTube }
                .take(SOURCES_PER_SEED)
                .map { source ->
                    async {
                        val startedAt = System.nanoTime()
                        val rows = withTimeoutOrNull(timeoutMs) {
                            runCatching { source.search(query, fetchLimit) }
                                .onFailure {
                                    if (it is CancellationException) throw it
                                    TrackLog.d("Playa", "wave radio: ${source.displayName} failed: ${it.message}")
                                }
                                .getOrDefault(emptyList())
                        }.orEmpty()
                        if (System.nanoTime() - startedAt > SLOW_SOURCE_NANOS) {
                            slowSources[source.configId] = now + SLOW_SOURCE_REST_MS
                        }
                        rows
                    }
                }
            val registryResults = sourceJobs.awaitAll().flatten()
            val cleanedPrimary = registryResults
                .filterNot { isUnwantedWaveUpload(it) }
                // A source search by artist name can return rows credited to
                // somebody else (sponsored results, mismatched search hits);
                // Radio recommendations stay with the seed's artists.
                .filter { candidate ->
                    artist.isBlank() || TrackMatcher.sharesArtist(artist, candidate.artist)
                }
                .filterNot { RecordingIdentity.sameRecording(seed, it) }
            // SoundCloud is playable natively but is not a playback source in
            // SourceRegistry. It is only a fallback: ask it after the real
            // sources answer so a healthy wave does not wait out a SoundCloud
            // timeout, and keep its rows only when the lossless sources did
            // not already answer enough.
            if (cleanedPrimary.size >= limit) {
                cleanedPrimary to emptyList()
            } else {
                val cleanedCloud = coroutineScope {
                    val soundCloudJob = async {
                        withTimeoutOrNull(timeoutMs) {
                            runCatching {
                                SoundCloudPlaylistImporter.search(query, fetchLimit)
                                    .filterNot { it.aiTagged }
                                    .mapIndexed { index, track -> track.toSearchSong(index) }
                            }.onFailure {
                                if (it is CancellationException) throw it
                                TrackLog.d("Playa", "wave radio: SoundCloud failed: ${it.message}")
                            }.getOrDefault(emptyList())
                        }.orEmpty()
                    }
                    // SoundCloud's own related graph nominates neighbouring artists
                    // rather than more uploads by the seed's act — the difference
                    // between a one-artist list and a station when YouTube and Yandex
                    // are unreachable.
                    val relatedJob = async {
                        soundCloudRelated(seed, fetchLimit, timeoutMs)
                    }
                    (soundCloudJob.await() + relatedJob.await())
                        .filterNot { isUnwantedWaveUpload(it) }
                        .filterNot { it.videoId == seed.videoId }
                        .filterNot { RecordingIdentity.sameRecording(seed, it) }
                }
                cleanedPrimary to cleanedCloud
            }
        }
        val primarySufficient = primaryRows.size >= limit
        val cloudCap = if (primaryRows.isEmpty()) cloudRows.size else {
            (limit - primaryRows.size).coerceAtLeast(0)
        }
        val cloudTaken = cloudRows.take(cloudCap)
        val rows = RecordingIdentity.distinctSongs(primaryRows + cloudTaken)
        TrackLog.d(
            "Playa",
            "wave radio: \"$query\" → primary=${primaryRows.size} cloud=${cloudRows.size} " +
                "cloudTaken=${cloudTaken.size} kept=${rows.size} " +
                "(${if (primarySufficient) "primary" else if (primaryRows.isEmpty()) "cloud" else "mixed"})",
        )
        if (cache.size > 32) cache.clear()
        cache[cacheKey] = now to rows
        return freshRelated(rows, limit)
    }

    /** SoundCloud related tracks for [seed], matched by id or by a strict search. */
    private suspend fun soundCloudRelated(seed: Song, limit: Int, timeoutMs: Long): List<Song> =
        withTimeoutOrNull(timeoutMs) {
            val trackId = runCatching {
                soundCloudTrackId(seed) ?: run {
                    val query = listOf(seed.artist, seed.title)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                        .take(100)
                    if (query.isBlank()) return@run null
                    val candidates = SoundCloudPlaylistImporter.search(query, 10)
                        .filterNot { it.aiTagged }
                        .mapIndexed { index, track -> track.toSearchSong(index) }
                    candidates.firstOrNull {
                        RecordingIdentity.sameRecording(seed, it) &&
                            TrackMatcher.sharesArtist(seed.artist, it.artist)
                    }?.let(::soundCloudTrackId)
                }
            }.onFailure {
                if (it is CancellationException) throw it
                TrackLog.d("Playa", "wave radio: SoundCloud related seed failed: ${it.message}")
            }.getOrNull() ?: return@withTimeoutOrNull emptyList()
            runCatching {
                SoundCloudPlaylistImporter.related(trackId, limit)
                    .mapIndexed { index, track -> track.toSearchSong(index) }
            }.onFailure {
                if (it is CancellationException) throw it
                TrackLog.d("Playa", "wave radio: SoundCloud related failed: ${it.message}")
            }.getOrDefault(emptyList())
        }.orEmpty()

    private fun soundCloudTrackId(song: Song): String? {
        val prefix = "soundcloud:tracks:"
        if (!song.videoId.startsWith(prefix)) return null
        return song.videoId.removePrefix(prefix).takeIf { it.matches(Regex("[0-9]+")) }
    }

    /** Cached artist rows have a fixed order; keep only those outside the recent window. */
    internal fun freshRelated(rows: List<Song>, limit: Int): List<Song> {
        val recent = WaveMemory.recentlyServed()
        return rows.asSequence()
            .filterNot {
                it.videoId in recent.videoIds ||
                    PersonalWavePlanner.recordingKey(it) in recent.recordings
            }
            .take(limit * 3)
            .toList()
    }

    /**
     * Fetches related tracks from [seed] and distinct-artist [neighbors] in
     * parallel, interleaving results so a station keeps variety even when
     * YouTube's watch queue is unavailable.
     */
    suspend fun relatedDiverse(
        seed: Song,
        neighbors: List<Song>,
        limit: Int,
        timeoutMs: Long = PER_SOURCE_TIMEOUT_MS,
    ): List<Song> {
        val seenArtists = HashSet<String>().apply {
            normalizedArtistName(seed.artist).takeIf { it.isNotEmpty() }?.let(::add)
        }
        // Most recently queued rows first: during a refill the tail holds the
        // wave's newest tracks, while the head is the same opening queue every
        // time — sampling from the head kept asking the same three artists.
        val extraSeeds = neighbors.asReversed().asSequence()
            .filter { it.artist.isNotBlank() && it.videoId != seed.videoId }
            .filter { seenArtists.add(normalizedArtistName(it.artist)) }
            .take(3)
            .toList()
        val allSeeds = listOf(seed) + extraSeeds
        val perSeedLimit = (limit / allSeeds.size).coerceAtLeast(6)
        val batches = coroutineScope {
            allSeeds.map { candidate -> async { related(candidate, perSeedLimit, timeoutMs) } }.awaitAll()
        }
        val out = ArrayList<Song>(limit * 2)
        val maxLen = batches.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            for (batch in batches) {
                val track = batch.getOrNull(i) ?: continue
                if (out.none { RecordingIdentity.sameRecording(it, track) }) out += track
            }
        }
        return out
    }
}
