package com.rentalx.playa.playback

import com.rentalx.playa.data.AiArtistBlocklist
import com.rentalx.playa.data.TrackLog
import com.rentalx.playa.data.TrackRatingStore
import com.rentalx.playa.data.YtMusicRepository
import com.rentalx.playa.data.importing.BasicExternalPlaylistTrack
import com.rentalx.playa.data.importing.ExternalPlaylistImporter
import com.rentalx.playa.data.listentogether.ListenTogether
import com.rentalx.playa.playback.QueueSource
import com.rentalx.playa.data.model.PlaybackSourceType
import com.rentalx.playa.data.model.QueueTier
import com.rentalx.playa.data.model.Song
import com.rentalx.playa.data.model.durationMillis
import com.rentalx.playa.data.model.normalizedArtistName
import com.rentalx.playa.data.soundcloud.SOUNDCLOUD_TRACK_PREFIX
import com.rentalx.playa.data.personalization.TasteProfile
import com.rentalx.playa.data.personalization.WaveMemory
import com.rentalx.playa.data.settings.AppSettings
import com.rentalx.playa.data.sources.SourceRadio
import com.rentalx.playa.data.sources.TrackMatcher
import com.rentalx.playa.playback.TrackText
import com.rentalx.playa.playback.QueueCoordinator.asQueueEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/** Most AutoPlay-suggested tracks kept queued ahead of the current one at once. */
const val MAX_QUEUED_AUTOPLAY = 10

/** Target number of upcoming tracks maintained ahead in an active RX Wave queue. */
const val WAVE_TARGET_UPCOMING = 15

/** Number of upcoming tracks at or below which a non-wave queue also tops up early. */
private const val NON_WAVE_LOW_UPCOMING = 3

/** Maximum concurrency for parallel seed radio fetches when building a personal wave. */
private const val WAVE_FETCH_CONCURRENCY = 6

/**
 * Marks a row that belongs to the listener's own RX Wave, so its AutoPlay asks
 * the same station for the next tracks instead of guessing from the artist.
 */
const val RX_WAVE_SOURCE_ID = "rx-wave"

/**
 * Station name written on RX Wave rows so SoundCloud tracks (whose
 * [Song.playbackSourceId] must remain their track URL) and the Home screen's
 * RX Wave card can still recognize them unambiguously.
 */
const val RX_WAVE_RADIO_NAME = "RX Wave"

internal fun Song.isRxWaveTrack(): Boolean =
    playbackSourceId == RX_WAVE_SOURCE_ID ||
        (playbackSource == RX_WAVE_RADIO_NAME && radioName?.startsWith(RX_WAVE_RADIO_NAME) == true)

/** Most liked artists whose radios one wave asks, before it gives up. */
private const val MAX_PERSONAL_WAVE_SEEDS = 16

/** Compact seed budget for quick RX Wave background top-ups. */
private const val WAVE_REFILL_SEEDS = 8

/** How many artists discovered in the first radios are asked in the expansion pass. */
private const val WAVE_NEIGHBOR_SEEDS = 10

/** How long a seed is given to find a YouTube twin before the station moves on. */
private const val SEED_MATCH_TIMEOUT_MS = 1_500L

/** How many kin one source is asked for per wave seed. */
private const val WAVE_RADIO_PER_SOURCE = 12

/**
 * How long YouTube's radio is left alone after a refusal.
 *
 * A network Google blocks answers 403 to every call, and without this each
 * autoplay round paid for that round trip before reaching the sources that do
 * answer — several seconds per track, forever. Long enough to be worth it, short
 * enough that a network change picks it up again.
 */
private const val YOUTUBE_RADIO_BACKOFF_MS = 10 * 60 * 1000L

/**
 * Ceiling on one YouTube radio request. A blocked or black-holed network used
 * to hold this call open for the HTTP client's full read timeout, stalling a
 * track-seeded wave for ~20 seconds before the other catalogues were even
 * tried.
 */
private const val YOUTUBE_RADIO_TIMEOUT_MS = 2_500L

/** One seed's whole radio lookup (YouTube + fallback sources) for a personal wave. */
private const val WAVE_SEED_TIMEOUT_MS = 2_500L
private const val WAVE_SEED_YOUTUBE_TIMEOUT_MS = 1_500L
private const val WAVE_SEED_SOURCE_TIMEOUT_MS = 2_000L

/** How long Yandex similar may hold a seed before the fallback answers are used. */
private const val YANDEX_SIMILAR_GRACE_MS = 1_800L

/** One networking hop of a track-seeded wave. */
private const val TRACK_WAVE_HOP_TIMEOUT_MS = 2_500L
private const val TRACK_WAVE_YOUTUBE_TIMEOUT_MS = 1_500L
private const val TRACK_WAVE_SOURCE_TIMEOUT_MS = 2_000L
private const val TRACK_WAVE_YANDEX_GRACE_MS = 1_800L

/** Below this many Yandex similar rows the track wave also asks YouTube radio. */
private const val MIN_YANDEX_TRACK_WAVE_ROWS = 5

@Volatile
private var youTubeRadioRefusedUntilMs = 0L

/**
 * Short-lived memo for a video's watch queue.
 *
 * A wave refill asks the same seed (or the track wave's fixed seed) for its
 * radio every ten or so played tracks; YouTube's watch queue is static for a
 * while, and re-asking it only adds the round trip in front of the fresh
 * rows the recent window still leaves. The recent filter stays at pick time,
 * so cached rows age out of the window exactly as fresh ones come in.
 */
private const val YOUTUBE_RADIO_CACHE_MS = 5 * 60 * 1000L
private data class CachedRadio(val atMs: Long, val rows: List<Song>)
private val youTubeRadioCache = java.util.concurrent.ConcurrentHashMap<String, CachedRadio>()

/** Matched YouTube twin of a non-YouTube seed; matching is a search round trip, not a guess. */
private const val SEED_MATCH_CACHE_MS = 10 * 60 * 1000L
private const val SEED_MISS_CACHE_MS = 2 * 60 * 1000L
private data class CachedSeed(val expiresAtMs: Long, val videoId: String?)
private val seedMatchCache = java.util.concurrent.ConcurrentHashMap<String, CachedSeed>()

/**
 * Asks every radio for one seed at once: Yandex's similar graph first when it
 * answers in time, with YouTube radio and the other sources already in flight.
 *
 * Waiting for Yandex to fail before starting the fallback spent a whole seed
 * budget on the timeout; on a network that blocks Yandex every seed came back
 * empty even though the other catalogues would have answered.
 */
private suspend fun fetchSeedRadio(seed: Song): List<Song> = coroutineScope {
    val yandexJob = async {
        if (!SourceRadio.yandexSimilarAvailable()) return@async emptyList<Song>()
        runCatching { SourceRadio.yandexTrackWave(seed, WAVE_RADIO_PER_SOURCE) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrDefault(emptyList())
    }
    val fallbackJob = async {
        coroutineScope {
            val sources = async {
                SourceRadio.related(
                    seed,
                    WAVE_RADIO_PER_SOURCE,
                    timeoutMs = WAVE_SEED_SOURCE_TIMEOUT_MS,
                )
            }
            val fromYouTube = async {
                withTimeoutOrNull(WAVE_SEED_YOUTUBE_TIMEOUT_MS) {
                    val videoId = youtubeSeedFor(seed)
                    videoId?.let { youTubeRadio(it, preferVideo = seed.isVideo) }.orEmpty()
                }.orEmpty()
            }
            // Prefer the catalogues above YouTube: a Yandex row plays at
            // FLAC/Lossless and does not depend on the EJS/signature walk;
            // SoundCloud is the next rung on blocked networks. YouTube radio
            // is used only when neither source answered, instead of cancelling
            // them just because YouTube happened to reply first.
            val sourceRows = sources.await()
            if (sourceRows.isNotEmpty()) {
                fromYouTube.cancel()
                sourceRows
            } else {
                fromYouTube.await()
            }
        }
    }
    val fromSimilar = withTimeoutOrNull(YANDEX_SIMILAR_GRACE_MS) { yandexJob.await() }.orEmpty()
    if (fromSimilar.isNotEmpty()) {
        fallbackJob.cancel()
        fromSimilar
    } else {
        val fallback = fallbackJob.await()
        if (fallback.isNotEmpty()) fallback else yandexJob.await()
    }
}

/**
 * YouTube's related queue, or nothing — and nothing for the next ten minutes
 * once it has said the network itself is refused.
 */
private suspend fun youTubeRadio(videoId: String, preferVideo: Boolean): List<Song> {
    if (System.currentTimeMillis() < youTubeRadioRefusedUntilMs) return emptyList()
    val cacheKey = "$videoId|$preferVideo"
    val now = System.currentTimeMillis()
    youTubeRadioCache[cacheKey]?.let { cached ->
        if (now - cached.atMs < YOUTUBE_RADIO_CACHE_MS) return cached.rows
    }
    val radio = withTimeoutOrNull(YOUTUBE_RADIO_TIMEOUT_MS) {
        YtMusicRepository.radio(videoId, preferVideo = preferVideo)
    } ?: return emptyList()
    return radio.getOrElse { failure ->
        val message = failure.message.orEmpty()
        if (message.contains("403") || message.contains("451")) {
            youTubeRadioRefusedUntilMs = System.currentTimeMillis() + YOUTUBE_RADIO_BACKOFF_MS
            TrackLog.d("Playa", "wave radio: YouTube refused this network, using the sources")
        }
        emptyList()
    }.filterNot { isUnwantedWaveUpload(it) }.also { rows ->
        if (rows.isNotEmpty()) {
            if (youTubeRadioCache.size > 32) youTubeRadioCache.clear()
            youTubeRadioCache[cacheKey] = CachedRadio(now, rows)
        }
    }
}

/** How many tracks the RX Wave station is built from before the queue trims it. */
private const val PERSONAL_WAVE_TRACKS = 40


private val YOUTUBE_VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")

/**
 * Uploads that advertise themselves as somebody else's edit of a song.
 *
 * Slowed, sped up, nightcore, 8D, karaoke and cover uploads are what a radio
 * answers with when it has run out of the real thing — and one of them in the
 * middle of a station is enough to make the whole queue feel wrong. The rule
 * only bites when the credit does not match the seed's: an artist's own slowed
 * edit is still their song, and a listener whose taste is built on those edits
 * would otherwise lose exactly what they asked for.
 *
 * The marker list now lives in [PersonalWavePlanner.isBannedEditionText]: the
 * two copies had drifted apart, and the planner's is the fuller one.
 */
private fun isStrangerEdit(candidate: Song, seed: Song): Boolean {
    if (PersonalWavePlanner.isBannedEditionText(seed.title)) return false
    if (!PersonalWavePlanner.isBannedEditionText(candidate.title)) return false
    return !TrackMatcher.sharesArtist(seed.artist, candidate.artist)
}

/**
 * Whether a wave never recommends [candidate]: an edit, re-upload or neural
 * upload, judged on its own title and artist.
 *
 * Unlike [isStrangerEdit] this does not bend for a seed that carries the marker
 * itself, nor for a candidate whose artist matches the seed's — which is
 * exactly how neural covers sharing the act leaked into «волна по треку»
 * (issue #87). The planner's own pass is the same marker list.
 */
internal fun isUnwantedWaveUpload(candidate: Song): Boolean =
    PersonalWavePlanner.isBannedEditionText(candidate.title) ||
        PersonalWavePlanner.isBannedEditionText(candidate.artist) ||
        AiArtistBlocklist.isBlocked(candidate.artist) ||
        candidate.artists.any { artist ->
            artist.name.isNotBlank() && (
                PersonalWavePlanner.isBannedEditionText(artist.name) ||
                    AiArtistBlocklist.isBlocked(artist.name)
                )
        } ||
        candidate.albumName?.let(PersonalWavePlanner::isAiGeneratedText) == true

/**
 * Picks the row a personal RX Wave starts playing while the station is still
 * being built. Unwanted uploads and disliked tracks never win, and rows the
 * recent window has already served are skipped so pressing RX Wave again does
 * not replay the same fixed fallback.
 */
internal fun pickWaveFallbackSeed(
    candidates: List<Song>,
    recent: WaveMemory.Served,
    disliked: List<Song>,
): Song? {
    val usable = candidates.asSequence()
        .filter { it.videoId.isNotBlank() && it.title.isNotBlank() && it.artist.isNotBlank() }
        .filterNot { isUnwantedWaveUpload(it) }
        .filterNot { TrackRatingStore.isDisliked(it, disliked) }
        .distinctBy { PersonalWavePlanner.recordingKey(it) }
        .toList()
    val fresh = usable.filterNot {
        it.videoId in recent.videoIds ||
            PersonalWavePlanner.recordingKey(it) in recent.recordings
    }
    return (fresh.ifEmpty { usable }).firstOrNull()
}

/**
 * Whether AutoPlay is on for the music this device is playing.
 *
 * In a party it is the party's setting and not this phone's: AutoPlay is shared
 * there, so one member's preference cannot be what decides. [localPreference] is
 * `AppSettings.autoplay` and applies everywhere else.
 *
 * Shared by the playback service and by every surface that draws the toggle,
 * because they went their own ways once and the result was a button that lied:
 * the player read the local preference while the service obeyed the party's, so
 * a listener could sit under "AutoPlay on" getting no suggestions at all, press
 * it, and watch the label stay exactly as it was.
 */
fun autoplayEnabledFor(party: ListenTogether.State, localPreference: Boolean): Boolean =
    if (party.inParty) party.playback.autoplayEnabled else localPreference

/**
 * The one device in a party that tops the queue up, or null if there is none.
 *
 * Everybody runs this over the same membership and gets the same answer, which
 * is what stops five phones appending five different sets of suggestions to one
 * queue. The host supplies while it is connected; otherwise the lowest member id
 * takes over, chosen for being stable rather than for meaning anything.
 *
 * Except in a party locked to its host, where there is no stand-in. The server
 * refuses a `queueAdd` from a listener outright — `host_only`, whatever the
 * listener believes it is doing — so electing one produced a control that was
 * always refused, an error on that listener's phone and suggestions for nobody.
 * Returning null instead lets AutoPlay wait for the host, which is what the
 * party's own policy already says should happen.
 */
fun autoplaySupplierId(party: ListenTogether.State): String? {
    if (!party.inParty) return null
    val host = party.members.firstOrNull { it.isHost && it.connected }?.memberId
    if (party.hostOnlyControl) return host
    return host ?: party.members.asSequence()
        .filter { it.connected }
        .minByOrNull { it.memberId }
        ?.memberId
}

/**
 * Whether AutoPlay should forget its last seed and try the current track again.
 *
 * A completed load normally leaves its seed behind to de-duplicate the several
 * player callbacks caused by one queue edit. If that edit leaves the current
 * track with nothing after it, however, the seed is no longer useful: keeping
 * it would make an enabled AutoPlay queue stay empty forever.
 */
fun autoplayQueueNeedsRefresh(
    enabled: Boolean,
    repeatAll: Boolean,
    currentIndex: Int,
    itemCount: Int,
    loadInProgress: Boolean,
): Boolean = enabled &&
    !repeatAll &&
    !loadInProgress &&
    currentIndex >= 0 &&
    currentIndex == itemCount - 1

internal data class QueueRefillDecision(
    val shouldRefill: Boolean,
    val tracksToRequest: Int,
    val totalUpcoming: Int,
)

/**
 * Computes whether the active queue needs an ahead-of-time top-up and how many
 * tracks to request.
 *
 * RX Wave stations stay active even when global non-wave AutoPlay is disabled
 * and top back up to [waveTargetUpcoming] whenever [totalUpcoming] drops to
 * [waveRefillThreshold] or below. Ordinary queues respect [autoplayEnabled] and
 * refill when AutoPlay's buffer is below [maxQueuedAutoplay].
 */
internal fun queueRefillDecision(
    isRxWave: Boolean,
    autoplayEnabled: Boolean,
    repeatAll: Boolean,
    inParty: Boolean,
    partyAutoplayEnabled: Boolean,
    isPartySupplier: Boolean,
    currentIndex: Int,
    itemCount: Int,
    autoplayAheadCount: Int,
    loadInProgress: Boolean,
    waveRefillThreshold: Int = AppSettings.DEFAULT_WAVE_REFILL_THRESHOLD,
    waveTargetUpcoming: Int = WAVE_TARGET_UPCOMING,
    maxQueuedAutoplay: Int = MAX_QUEUED_AUTOPLAY,
): QueueRefillDecision {
    val totalUpcoming = if (currentIndex >= 0 && itemCount > currentIndex + 1) {
        itemCount - 1 - currentIndex
    } else {
        0
    }
    if (repeatAll || loadInProgress || currentIndex < 0) {
        return QueueRefillDecision(false, 0, totalUpcoming)
    }
    if (inParty && (!partyAutoplayEnabled || !isPartySupplier)) {
        return QueueRefillDecision(false, 0, totalUpcoming)
    }
    if (isRxWave) {
        if (totalUpcoming > waveRefillThreshold.coerceAtLeast(0)) {
            return QueueRefillDecision(false, 0, totalUpcoming)
        }
        val needed = (waveTargetUpcoming - totalUpcoming).coerceAtLeast(1)
        return QueueRefillDecision(true, needed, totalUpcoming)
    }
    if (!autoplayEnabled) {
        return QueueRefillDecision(false, 0, totalUpcoming)
    }
    val needed = (maxQueuedAutoplay - autoplayAheadCount).coerceAtLeast(0)
    val low = needed > 0 || (totalUpcoming <= NON_WAVE_LOW_UPCOMING && autoplayAheadCount < maxQueuedAutoplay)
    return QueueRefillDecision(low && needed > 0, needed, totalUpcoming)
}

/** True only for a real YouTube upload id, never an external provider identity. */
internal fun isYouTubeVideoId(id: String): Boolean = YOUTUBE_VIDEO_ID.matches(id)

/**
 * Finds the strict YouTube recording that can seed AutoPlay. SoundCloud, Spotify,
 * VK, addon and device identities are metadata ids, not YouTube video ids; sending
 * one directly to `next` yields an empty/broken RX Wave.
 */
suspend fun youtubeSeedFor(song: Song): String? {
    if (isYouTubeVideoId(song.videoId)) return song.videoId
    val cacheKey = "${song.artist.lowercase()}|${song.title.lowercase()}|${song.durationMillis()}"
    val now = System.currentTimeMillis()
    seedMatchCache[cacheKey]?.let { cached ->
        if (now < cached.expiresAtMs) return cached.videoId
        seedMatchCache.remove(cacheKey, cached)
    }
    // Asking YouTube to match a seed costs a round trip, and once the network
    // has refused it every one of them waits out its timeout — a station of a
    // dozen seeds then took minutes to start, or never did. While YouTube is
    // refused the sources are the answer, and no seed is matched.
    if (now < youTubeRadioRefusedUntilMs) return null
    // Bounded: a match that has not answered by now is a match the station
    // cannot wait for. On a blocked network this used to be the five-second
    // timeout in front of every seed before the wave could even begin.
    val matched = withTimeoutOrNull(SEED_MATCH_TIMEOUT_MS) {
        ExternalPlaylistImporter.match(
            BasicExternalPlaylistTrack(
                title = song.title,
                artist = song.artist,
                album = song.albumName,
                durationMs = song.durationMillis(),
                coverUrl = song.thumbnailUrl,
            ),
        )?.videoId
    }
    if (seedMatchCache.size > 64) seedMatchCache.clear()
    seedMatchCache[cacheKey] = CachedSeed(
        expiresAtMs = now + if (matched != null) SEED_MATCH_CACHE_MS else SEED_MISS_CACHE_MS,
        videoId = matched,
    )
    return matched
}
/** Tags [this] song as belonging to RX Wave while preserving SoundCloud playback routing. */
internal fun Song.asRxWaveTrack(stationName: String = RX_WAVE_RADIO_NAME): Song {
    val preservedSourceId = if (videoId.startsWith(SOUNDCLOUD_TRACK_PREFIX)) {
        playbackSourceId
    } else {
        RX_WAVE_SOURCE_ID
    }
    return withQueueSource(QueueSource(RX_WAVE_RADIO_NAME, PlaybackSourceType.QUEUE, preservedSourceId))
        .copy(radioName = stationName, playbackSourceId = preservedSourceId)
}

/**
 * Loads, de-duplicates and resolves one AutoPlay or RX Wave batch.
 *
 * When [seedSong] belongs to RX Wave, respects [WaveSession.mode] (personal taste
 * graph vs track-seeded wave) and enforces positional deduplication via [WaveMemory]
 * even when Yandex "My Wave" is absent.
 */
suspend fun loadAutoplayTracks(
    existing: List<Song>,
    seedSong: Song,
    limit: Int = MAX_QUEUED_AUTOPLAY,
): Result<List<Song>> {
    val trackWave = trackWaveModeFor(seedSong, existing)
    if (seedSong.isRxWaveTrack() || trackWave != null) {
        return loadWaveAutoplayBatch(existing, seedSong, limit)
    }
    val seed = youtubeSeedFor(seedSong)
    // A music video plays on with music videos, as YouTube Music does.
    val videos = seedSong.isVideo && seed == seedSong.videoId
    val fromYouTube = seed?.let { youTubeRadio(it, preferVideo = videos) }.orEmpty()
    // A station is not a YouTube feature. When that call is refused — a network
    // Google blocks answers 403 and nothing else — or the track has no YouTube
    // twin at all, the other catalogues are asked instead of the queue simply
    // ending.
    val liked = TrackRatingStore.likedSongs()
    val disliked = TrackRatingStore.dislikedSongs()
    val recentServed = WaveMemory.recentlyServed()
    val related = fromYouTube.ifEmpty { SourceRadio.related(seedSong, limit) }
        .filterNot { isUnwantedWaveUpload(it) }
        .filterNot { isStrangerEdit(it, seedSong) }
        .filterNot { song ->
            song.videoId in recentServed.videoIds ||
                PersonalWavePlanner.recordingKey(song) in recentServed.recordings ||
                liked.any { QueueBuilder.isSameRecording(it, song) }
        }
        .let { QueueBuilder.rankRelated(seedSong, it) }
    val extra = QueueBuilder.extend(
        existing = existing,
        candidates = related,
        limit = limit,
        preferVideos = videos,
        excluded = disliked,
        seedSong = seedSong,
    )
    if (extra.isEmpty()) return Result.success(emptyList())

    return Result.success(extra.map {
        val isSoundCloud = it.videoId.startsWith(SOUNDCLOUD_TRACK_PREFIX)
        val resolvedSourceId = if (isSoundCloud && !it.playbackSourceId.isNullOrBlank()) {
            it.playbackSourceId
        } else {
            seedSong.playbackSourceId
        }
        it.copy(
            radioName = seedSong.radioName,
            playbackSource = seedSong.playbackSource,
            playbackSourceType = seedSong.playbackSourceType,
            playbackSourceId = resolvedSourceId,
        ).asQueueEntry(QueueTier.AUTOPLAY)
    })
}

/**
 * Which track-seeded station this batch belongs to, if any.
 *
 * [WaveSession.mode] is in memory only and resets to Personal on process death,
 * while a restored queue still carries `RX Wave · <seed>` on its rows. Without
 * recovering the seed from the queue, AutoPlay's first top-up after a restart
 * treated a track station as a personal one and poured Yandex My Wave pop/rap
 * into a phonk queue.
 */
private fun trackWaveModeFor(seedSong: Song, existing: List<Song>): WaveSession.Mode.Track? {
    val session = WaveSession.mode as? WaveSession.Mode.Track
    if (session != null && (
            seedSong.videoId == session.seed.videoId ||
                seedSong.radioName == session.stationName ||
                existing.any { it.radioName == session.stationName }
            )
    ) return session
    val stationName = sequenceOf(seedSong.radioName)
        .plus(existing.asSequence().map { it.radioName })
        .filterNotNull()
        .firstOrNull { it.startsWith("$RX_WAVE_RADIO_NAME · ") }
        ?: return null
    val seedTitle = stationName.removePrefix("$RX_WAVE_RADIO_NAME · ")
    val seed = sequenceOf(seedSong)
        .plus(existing.asSequence())
        .firstOrNull { it.title.equals(seedTitle, ignoreCase = true) && !it.isRxWaveTrack() }
        ?: sequenceOf(seedSong).plus(existing.asSequence())
            .firstOrNull { it.title.equals(seedTitle, ignoreCase = true) }
        ?: return null
    WaveSession.setTrack(seed, stationName)
    return WaveSession.Mode.Track(seed, stationName)
}

private suspend fun loadWaveAutoplayBatch(
    existing: List<Song>,
    seedSong: Song,
    limit: Int,
): Result<List<Song>> {
    val inferredTrackMode = trackWaveModeFor(seedSong, existing)
    val activeMode: WaveSession.Mode = when {
        inferredTrackMode != null -> inferredTrackMode
        // A personal RX Wave row must never inherit a stale track-seeded mode
        // left in memory from an earlier station.
        seedSong.isRxWaveTrack() -> WaveSession.Mode.Personal
        else -> WaveSession.mode
    }
    val stationName = when (activeMode) {
        is WaveSession.Mode.Track -> activeMode.stationName
        WaveSession.Mode.Personal -> seedSong.radioName ?: RX_WAVE_RADIO_NAME
    }
    val disliked = TrackRatingStore.dislikedSongs()
    val liked = TrackRatingStore.likedSongs()
    val recentServed = WaveMemory.recentlyServed()
    val tasteProfile = WaveSession.effectiveProfile(likedFallback = liked, disliked = disliked)
    val picked = ArrayList<Song>(limit)
    val skipLiked = activeMode !is WaveSession.Mode.Track
    fun accept(songs: List<Song>, allowRecent: Boolean = false) {
        for (song in songs) {
            if (picked.size >= limit) return
            if (isUnwantedWaveUpload(song)) continue
            if (TrackRatingStore.isDisliked(song, disliked)) continue
            // A track-seeded station keeps its similarity graph: if most of the
            // similar rows are already liked, replaying them beats substituting
            // an unrelated personal-wave row just to stay novel.
            if (skipLiked && liked.any { QueueBuilder.isSameRecording(it, song) }) continue
            if (!allowRecent && (song.videoId in recentServed.videoIds ||
                PersonalWavePlanner.recordingKey(song) in recentServed.recordings)
            ) continue
            if (existing.any { QueueBuilder.isSameRecording(it, song) }) continue
            if (picked.any { QueueBuilder.isSameRecording(it, song) }) continue
            picked += song
        }
    }

    if (activeMode is WaveSession.Mode.Track) {
        // A track-seeded station stays on its seed's similarity graph. When
        // its pool runs dry the recent window is relaxed before anything else:
        // borrowing unrelated rows from the personal wave is what turned
        // "radio by track" into random music.
        val trackWave = loadTrackWave(
            seed = activeMode.seed,
            existing = existing,
            limit = limit,
            stationName = stationName,
        )
        accept(trackWave)
        if (picked.size < limit) {
            val more = loadTrackWave(
                seed = activeMode.seed,
                existing = existing + picked,
                limit = limit - picked.size,
                stationName = stationName,
                ignoreRecent = true,
            )
            accept(more, allowRecent = true)
        }
        TrackLog.d(
            "Playa",
            "track wave refill: seed=${activeMode.seed.videoId} first=${trackWave.size} picked=${picked.size}",
        )
        if (picked.isEmpty()) return Result.success(emptyList())
        WaveMemory.remember(picked)
        return Result.success(
            picked.map { it.asRxWaveTrack(stationName).asQueueEntry(QueueTier.AUTOPLAY) },
        )
    }

    if (picked.size < limit) {
        // Personal RX Wave comes only from the listener's taste graph: radios
        // of liked artists (including Yandex's recording-level similar lists)
        // filtered through PersonalWavePlanner. The raw Yandex My Wave rotor is
        // deliberately not asked — its eclectic seasonal pop/rap leaked into
        // RX Wave and made it sound like a different station.
        var planned = if (!tasteProfile.isEmpty) {
            loadPersonalWave(
                profile = tasteProfile,
                disliked = disliked,
                exclude = existing + picked,
                limit = limit - picked.size,
                seedBudget = WAVE_REFILL_SEEDS,
                usePersonalRotor = false,
            ).getOrNull().orEmpty()
        } else {
            emptyList()
        }
        var relaxed = false
        if (planned.isEmpty() && !tasteProfile.isEmpty) {
            // A dry fresh pool must still produce a station: replay what the
            // recent window hid instead of handing back an empty wave.
            planned = loadPersonalWave(
                profile = tasteProfile,
                disliked = disliked,
                exclude = existing + picked,
                limit = limit - picked.size,
                seedBudget = WAVE_REFILL_SEEDS,
                ignoreRecent = true,
                usePersonalRotor = false,
            ).getOrNull().orEmpty()
            relaxed = planned.isNotEmpty()
        }
        accept(planned, allowRecent = relaxed)
        TrackLog.d(
            "Playa",
            "wave refill: personal planned=${planned.size} relaxed=$relaxed picked=${picked.size} seeds=${tasteProfile.tracks.size}",
        )
    }

    if (picked.isEmpty()) {
        // Last resort: source radio from current track + queue neighbors. When
        // the fresh pool is dry the recent window is lifted; disliked, liked
        // and AI rows still never pass.
        val seed = (activeMode as? WaveSession.Mode.Track)?.seed ?: seedSong
        val related = fetchTrackWavePool(seed, existing, limit)
        val fallback = QueueBuilder.extend(
            existing = existing,
            candidates = QueueBuilder.rankRelated(seed, related),
            limit = limit,
            preferVideos = seed.isVideo,
            excluded = disliked,
            seedSong = seed,
        )
        accept(fallback, allowRecent = true)
        TrackLog.d(
            "Playa",
            "wave refill: source fallback related=${related.size} accepted=${picked.size}",
        )
    }

    if (picked.isEmpty()) return Result.success(emptyList())
    WaveMemory.remember(picked)
    return Result.success(
        picked.map { it.asRxWaveTrack(stationName).asQueueEntry(QueueTier.AUTOPLAY) },
    )
}

/**
 * Builds an RX Wave station anchored on a specific [seed] track: combines its
 * own radio with parallel neighbor exploration so the station feels like My Wave
 * on that track's vibe rather than an endless discography of one artist.
 */
suspend fun loadTrackWave(
    seed: Song,
    existing: List<Song> = emptyList(),
    limit: Int = PERSONAL_WAVE_TRACKS,
    stationName: String = WaveSession.trackWaveTitle(seed),
    expandNeighbors: Boolean = true,
    ignoreRecent: Boolean = false,
): List<Song> {
    val disliked = TrackRatingStore.dislikedSongs()
    val recentServed = WaveMemory.recentlyServed()
    val pool = fetchTrackWavePool(seed, existing, limit * 2, expandNeighbors)
    val freshCandidates = if (ignoreRecent) {
        pool
    } else {
        pool.filterNot { candidate ->
            candidate.videoId in recentServed.videoIds ||
                PersonalWavePlanner.recordingKey(candidate) in recentServed.recordings
        }
    }
    // Provenance order is kept here: Yandex's own similarity graph first, then
    // YouTube's radio, then the source artist search only as filler. Re-ranking
    // the mixed pool used to promote same-artist search hits over the
    // catalogue's actual recommendations.
    val picked = QueueBuilder.extend(
        existing = existing,
        candidates = freshCandidates,
        limit = limit,
        preferVideos = seed.isVideo,
        excluded = disliked,
        seedSong = seed,
    )
    if (picked.isEmpty()) return emptyList()
    WaveMemory.remember(picked)
    return picked.map { it.asRxWaveTrack(stationName) }
}

private suspend fun fetchTrackWavePool(
    seed: Song,
    neighbors: List<Song>,
    targetSize: Int,
    expandNeighbors: Boolean = true,
): List<Song> = coroutineScope {
    val enough = targetSize.coerceAtLeast(12) / 2
    val yandexJob = async { SourceRadio.yandexTrackWave(seed, targetSize) }
    val ytJob = async {
        withTimeoutOrNull(TRACK_WAVE_YOUTUBE_TIMEOUT_MS) {
            val vid = youtubeSeedFor(seed) ?: return@withTimeoutOrNull emptyList<Song>()
            youTubeRadio(vid, preferVideo = seed.isVideo)
        }.orEmpty()
    }
    // Start the source search before knowing whether Yandex or YouTube will
    // answer: on a blocked network it is the only catalogue left, and waiting
    // for two timeouts first cost several seconds before it even began.
    val sourceJob = async {
        SourceRadio.relatedDiverse(
            seed = seed,
            neighbors = neighbors,
            limit = targetSize.coerceAtLeast(12),
            timeoutMs = TRACK_WAVE_SOURCE_TIMEOUT_MS,
        )
    }
    val yandexGrace = withTimeoutOrNull(TRACK_WAVE_YANDEX_GRACE_MS) { yandexJob.await() }
    val yandexRows = yandexGrace.orEmpty()
    if (yandexGrace == null) yandexJob.cancel()
    var youtubeCount = 0
    var sourceCount = 0
    val firstHopRaw = if (yandexRows.size >= MIN_YANDEX_TRACK_WAVE_ROWS) {
        // Yandex's recording-level similarity is the cleanest source for a
        // track station. Once it has spoken, keep YouTube's radio out of the
        // first hop: a fuzzy twin or a broad watch queue can inject unrelated
        // pop/rap. Fill the rest from the neighbours the similar graph named.
        ytJob.cancel()
        if (yandexRows.size >= enough) {
            sourceJob.cancel()
            yandexRows
        } else {
            val sources = sourceJob.await()
            sourceCount = sources.size
            yandexRows + sources
        }
    } else {
        val youtubeRows = ytJob.await()
        youtubeCount = youtubeRows.size
        val base = yandexRows + youtubeRows
        if (base.size >= enough) {
            sourceJob.cancel()
            base
        } else {
            // Artist search is only filler for what the similarity graph and
            // YouTube radio did not supply.
            val sources = sourceJob.await()
            sourceCount = sources.size
            base + sources
        }
    }
    TrackLog.d(
        "Playa",
        "track wave: seed=${seed.videoId} yandex=${yandexRows.size} youtube=$youtubeCount " +
            "sources=$sourceCount firstHop=${firstHopRaw.size}",
    )
    val firstHop = firstHopRaw
        .filterNot { isUnwantedWaveUpload(it) }
        .filterNot { isStrangerEdit(it, seed) }
        .let(RecordingIdentity::distinctSongs)

    // Hop 2: query up to 4 distinct artists discovered in hop 1 in parallel so
    // track-seeded waves blend related acts smoothly without drifting off-topic.
    // Neighbours whose rows are already in the recent window go last, and the
    // slice rotates with the served count so later refills ask other acts
    // instead of the same three artists forever.
    val seedArtist = normalizedArtistName(seed.artist)
    val recentServed = WaveMemory.recentlyServed()
    val allNeighbourSeeds = firstHop.asSequence()
        .filter { it.artist.isNotBlank() && normalizedArtistName(it.artist) != seedArtist }
        .distinctBy { normalizedArtistName(it.artist) }
        .toList()
    val freshArtistNames = firstHop.asSequence()
        .filterNot {
            it.videoId in recentServed.videoIds ||
                PersonalWavePlanner.recordingKey(it) in recentServed.recordings
        }
        .map { normalizedArtistName(it.artist) }
        .filter { it.isNotEmpty() && it != seedArtist }
        .toHashSet()
    val orderedNeighbourSeeds = allNeighbourSeeds
        .sortedBy { if (normalizedArtistName(it.artist) in freshArtistNames) 0 else 1 }
        .let { list ->
            if (list.size <= 1) return@let list
            val shift = Math.floorMod(recentServed.videoIds.size + seed.videoId.hashCode(), list.size)
            list.drop(shift) + list.take(shift)
        }
    val neighborSeeds = orderedNeighbourSeeds.take(4)
    // Only expand when the seed's own radio did not already fill the request;
    // the second round used to add several seconds to every launch even when
    // the first page already held everything the queue needed.
    val secondHop = if (expandNeighbors && firstHop.size < targetSize / 2 && neighborSeeds.isNotEmpty()) {
        val sem = Semaphore(neighborSeeds.size.coerceAtLeast(1))
        neighborSeeds.map { neighbor ->
            async {
                sem.withPermit {
                    withTimeoutOrNull(TRACK_WAVE_HOP_TIMEOUT_MS) {
                        // Same-artist catalogue search only. Expanding a track
                        // station through YouTube radio for a neighbour artist
                        // was another way for unrelated acts (Medkid, random
                        // pop/rap) to leak into a phonk seed's station.
                        SourceRadio.related(
                            neighbor,
                            WAVE_RADIO_PER_SOURCE,
                            timeoutMs = TRACK_WAVE_SOURCE_TIMEOUT_MS,
                        )
                    }.orEmpty()
                }
            }
        }.awaitAll().flatten()
    } else {
        emptyList()
    }
    val finalRows = (firstHop + secondHop)
        .filterNot { isUnwantedWaveUpload(it) }
        .filterNot { isStrangerEdit(it, seed) }
        .let(RecordingIdentity::distinctSongs)
    TrackLog.d(
        "Playa",
        "track wave pool: seed=${seed.videoId} firstHop=${firstHop.size} " +
            "neighbours=${neighborSeeds.size} secondHop=${secondHop.size} final=${finalRows.size}",
    )
    // Track-seeded stations must not trade similar tracks for unrelated ones
    // merely because they are already liked: fresh rows lead, liked similar
    // rows stay behind them as a safe tail.
    val likedKeys = TrackRatingStore.likedSongs()
        .mapTo(HashSet()) { PersonalWavePlanner.recordingKey(it) }
    val fresh = finalRows.filterNot { PersonalWavePlanner.recordingKey(it) in likedKeys }
    val familiar = finalRows.filter { PersonalWavePlanner.recordingKey(it) in likedKeys }
    fresh + familiar
}

private fun filterWaveCandidates(
    candidates: List<Song>,
    existing: List<Song>,
    disliked: List<Song>,
    liked: List<Song>,
    recentServed: WaveMemory.Served,
    limit: Int,
): List<Song> {
    val strict = candidates.asSequence()
        .filterNot { isUnwantedWaveUpload(it) }
        .filterNot { TrackRatingStore.isDisliked(it, disliked) }
        .filterNot { song -> liked.any { QueueBuilder.isSameRecording(it, song) } }
        .filterNot { c -> existing.any { QueueBuilder.isSameRecording(it, c) } }
        .filterNot {
            it.videoId in recentServed.videoIds ||
                PersonalWavePlanner.recordingKey(it) in recentServed.recordings
        }
        .distinctBy { PersonalWavePlanner.recordingKey(it) }
        .take(limit)
        .toList()
    return strict
}


/**
 * The station behind the "RX Wave" pill.
 *
 * This is only the wiring: likes in, a radio per seed, the planner's answer
 * out. Every rule about what is allowed lives in [PersonalWavePlanner], which
 * is pure and self-tested — see `PersonalWavePlannerTest`, which prints the
 * exact list and the reason for each row.
 *
 * One thing deliberately absent: a fallback. There is no branch here that
 * returns the catalogue's mix, an unfiltered radio list, or "the top tracks"
 * when the filtered pool runs dry. A wave that cannot be built from the
 * listener's own liked artists is short, and a short station is honest.
 */
/** How many of an artist's tracks must be thumbed down before the act goes too. */
private const val DISLIKES_TO_DROP_ARTIST = 2

suspend fun loadPersonalWave(
    profile: TasteProfile,
    disliked: List<Song> = TrackRatingStore.dislikedSongs(),
    exclude: Collection<Song> = emptyList(),
    limit: Int = PERSONAL_WAVE_TRACKS,
    random: Random = Random.Default,
    nowMs: Long = System.currentTimeMillis(),
    /** Build the station even if every row in it played recently — the last resort before a one-seed radio. */
    ignoreRecent: Boolean = false,
    seedBudget: Int = MAX_PERSONAL_WAVE_SEEDS,
    /** Whether this build may spend an extra network round on neighbour artists. */
    expandNeighbors: Boolean = true,
    /** Raw Yandex My Wave is off by default: it leaked unrelated pop into RX Wave. */
    usePersonalRotor: Boolean = false,
): Result<List<Song>> {
    val liked = profile.tracks.filter { it.liked && it.song.videoId.isNotBlank() }
    val deviceLiked = TrackRatingStore.likedSongs().filter { it.videoId.isNotBlank() }
    val baseTracks = liked.ifEmpty {
        profile.tracks
            .filter { it.song.videoId.isNotBlank() && it.song.title.isNotBlank() && it.song.artist.isNotBlank() }
            .sortedByDescending { it.score }
            .take(30)
    }
    if (baseTracks.isEmpty() && deviceLiked.isEmpty()) return Result.success(emptyList())

    val likedArtists = (liked.map { it.song } + deviceLiked)
        .filter { it.artist.isNotBlank() }
        .groupingBy { normalizedArtistName(it.artist) }
        .eachCount()
        .filterKeys { it.isNotEmpty() }
        .mapValues { (_, count) -> count.toDouble() }

    val dislikedArtists = disliked
        .groupingBy { normalizedArtistName(it.artist) }
        .eachCount()
        .filterValues { count -> count >= DISLIKES_TO_DROP_ARTIST }
        .keys

    // Rule 12: every press asks a different sample of the taste graph.
    val seedCandidates = (profile.recentLikes.map { it.song } + baseTracks.sortedByDescending { it.score }.map { it.song } + deviceLiked)
        .filter { it.videoId.isNotBlank() && it.title.isNotBlank() && it.artist.isNotBlank() }
        .filterNot { isUnwantedWaveUpload(it) }
        .filterNot { normalizedArtistName(it.artist) in dislikedArtists }
        .distinctBy { normalizedArtistName(it.artist) }
        .toMutableList()
    if (seedCandidates.size < seedBudget) {
        // Few likes (or none): let familiar artists from the listening history
        // seed radios as well, or the station has too few acts to grow from.
        val known = seedCandidates.mapTo(HashSet()) { normalizedArtistName(it.artist) }
        profile.tracks.asSequence()
            .sortedByDescending { it.score }
            .map { it.song }
            .filter { it.videoId.isNotBlank() && it.title.isNotBlank() && it.artist.isNotBlank() }
            .filterNot { isUnwantedWaveUpload(it) }
            .filter {
                val artist = normalizedArtistName(it.artist)
                artist.isNotEmpty() && artist !in dislikedArtists && artist !in known
            }
            .distinctBy { normalizedArtistName(it.artist) }
            .take(seedBudget)
            .forEach { seedCandidates += it }
    }
    val candidateSongs = seedCandidates.distinctBy { normalizedArtistName(it.artist) }
    val seeds = PersonalWavePlanner.rotateSeeds(
        candidates = candidateSongs.map { song ->
            PersonalWavePlanner.SeedCandidate(
                song = song,
                weight = 1.0 + (likedArtists[normalizedArtistName(song.artist)] ?: 0.0),
            )
        },
        limit = seedBudget.coerceAtLeast(1),
        random = random,
    )
    if (seeds.isEmpty()) return Result.success(emptyList())

    val historyArtists = profile.tracks
        .filterNot { it.liked }
        .map { normalizedArtistName(it.song.artist) }
        .filter { it.isNotEmpty() }
        .toSet()

    // Rule 11: exclude tracks in the active N-track dedup window and the live queue.
    // Listened tracks are otherwise welcome in the wave — only the session's own
    // repeat window keeps a station from circling the same rows.
    val served = WaveMemory.recentlyServed(nowMs)
    val recentVideoIds = if (ignoreRecent) emptySet() else buildSet {
        addAll(served.videoIds)
        exclude.forEach { add(it.videoId) }
    }
    val recentRecordings = if (ignoreRecent) emptySet() else buildSet {
        addAll(served.recordings)
        exclude.forEach { add(PersonalWavePlanner.recordingKey(it)) }
    }

    // Fetch Yandex My Wave once and every seed's fallback radio in parallel so
    // absent/blocked networks complete in ~2-3s instead of stalling sequentially.
    val (personalRotor, prefetchedRadios) = coroutineScope {
        val rotorDeferred = async {
            if (!usePersonalRotor) return@async emptyList<Song>()
            withTimeoutOrNull(WAVE_SEED_TIMEOUT_MS) {
                runCatching { SourceRadio.yandexPersonalWave(WAVE_RADIO_PER_SOURCE) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrDefault(emptyList())
            }.orEmpty()
        }
        val semaphore = Semaphore(WAVE_FETCH_CONCURRENCY)
        val radioJobs = seeds.map { seed ->
            async {
                semaphore.withPermit {
                    val rows = runCatching {
                        withTimeoutOrNull(WAVE_SEED_TIMEOUT_MS) {
                            fetchSeedRadio(seed)
                        }.orEmpty()
                    }.onFailure { if (it is CancellationException) throw it }
                        .getOrDefault(emptyList())
                    seed.videoId to rows
                }
            }
        }
        val rotor = rotorDeferred.await()
        val fetched = radioJobs.awaitAll().toMap()
        rotor to fetched
    }

    val dislikedRecordings = disliked.mapTo(HashSet()) { PersonalWavePlanner.recordingKey(it) }
    val likedRecordings = (liked.map { it.song } + deviceLiked)
        .mapTo(HashSet()) { PersonalWavePlanner.recordingKey(it) }

    fun inputFor(
        seedSongs: List<Song>,
        history: Set<String>,
        videos: Set<String>,
        recordings: Set<PersonalWavePlanner.RecordingKey>,
        count: Int,
        priorArtistCounts: Map<String, Int> = emptyMap(),
    ) = PersonalWavePlanner.Input(
        seeds = seedSongs.map { PersonalWavePlanner.Seed(it, liked = true) },
        likedRecordings = likedRecordings,
        likedArtists = likedArtists,
        historyArtists = history,
        dislikedArtists = dislikedArtists,
        dislikedRecordings = dislikedRecordings,
        limit = count,
        recentVideoIds = videos,
        recentRecordings = recordings,
        random = random,
        allowRepeats = false,
        artistPriorCounts = priorArtistCounts,
    )

    val firstSeedId = seeds.first().videoId
    fun rowsFor(seed: Song): List<Song> {
        val rows = prefetchedRadios[seed.videoId].orEmpty()
        return if (seed.videoId == firstSeedId && personalRotor.isNotEmpty()) {
            RecordingIdentity.distinctSongs(personalRotor + rows)
        } else {
            rows
        }
    }

    val firstPlan = PersonalWavePlanner.plan(
        input = inputFor(seeds, historyArtists, recentVideoIds, recentRecordings, limit),
        radio = { seed -> rowsFor(seed) },
    )

    val pickedSongs = firstPlan.picks.map { it.song }.toMutableList()
    var rejectedCount = firstPlan.rejects.size
    var seedsAsked = firstPlan.seedsAsked.size

    // Fresh radios run dry quickly when YouTube's radio is blocked and the
    // sources only answer an artist-name search: those return the same top rows,
    // so once they are heard planner picks only a handful of fresh tracks. Walk
    // the graph through the artists those radios did name and ask their radios
    // too, instead of filling the gap with repeats or ending the station early.
    if (expandNeighbors && pickedSongs.size < limit) {
        val seedArtists = seeds.mapTo(HashSet()) { normalizedArtistName(it.artist) }
        val neighborGroups = (personalRotor + prefetchedRadios.values.flatten()).asSequence()
            .filterNot { isUnwantedWaveUpload(it) }
            .filter { it.videoId.isNotBlank() && it.title.isNotBlank() && it.artist.isNotBlank() }
            .filterNot {
                it.videoId in recentVideoIds ||
                    PersonalWavePlanner.recordingKey(it) in recentRecordings
            }
            .distinctBy { it.videoId }
            .map { normalizedArtistName(it.artist) to it }
            .filter { (artist, _) ->
                artist.isNotEmpty() &&
                    artist !in seedArtists &&
                    artist !in likedArtists &&
                    artist !in dislikedArtists
            }
            .groupBy({ it.first }, { it.second })
            .entries
            .sortedByDescending { it.value.size }
            .let { list ->
                if (list.size <= 1) return@let list
                // The same first page must not choose the same neighbours on
                // every refill; rotate with the served window + seed rotation.
                val shift = Math.floorMod(recentVideoIds.size + random.nextInt(list.size), list.size)
                list.drop(shift) + list.take(shift)
            }
            .take(WAVE_NEIGHBOR_SEEDS)
        if (neighborGroups.isNotEmpty()) {
            val neighborSongs = neighborGroups.map { it.value.first() }
            val neighborRadios = coroutineScope {
                // Neighbours are independent and bounded in count; asking them
                // all at once keeps the expansion pass to one timeout instead
                // of two serial waves before the station can open.
                val semaphore = Semaphore(neighborSongs.size.coerceAtLeast(1))
                neighborSongs.map { song ->
                    async {
                        semaphore.withPermit {
                            val rows = withTimeoutOrNull(WAVE_SEED_TIMEOUT_MS) {
                                fetchSeedRadio(song)
                            }.orEmpty()
                            song.videoId to rows
                        }
                    }
                }.awaitAll().toMap()
            }
            val pickedIds = pickedSongs.mapTo(HashSet()) { it.videoId }
            val pickedRecordings = pickedSongs.mapTo(HashSet()) {
                PersonalWavePlanner.recordingKey(it)
            }
            val second = PersonalWavePlanner.plan(
                input = inputFor(
                    seedSongs = seeds + neighborSongs,
                    // Neighbours need a second radio to vouch for them too: asking
                    // their own radio must not count as consensus by itself.
                    history = historyArtists,
                    videos = recentVideoIds + pickedIds,
                    recordings = recentRecordings + pickedRecordings,
                    count = limit - pickedSongs.size,
                    priorArtistCounts = pickedSongs.groupingBy { normalizedArtistName(it.artist) }.eachCount(),
                ),
                radio = { seed ->
                    neighborRadios[seed.videoId] ?: rowsFor(seed)
                },
            )
            pickedSongs += second.picks.map { it.song }
            rejectedCount += second.rejects.size
            seedsAsked += second.seedsAsked.size
        }
    }

    WaveMemory.remember(pickedSongs, nowMs)
    TrackLog.d(
        "Playa",
        "wave: $seedsAsked seeds asked (parallel), ${pickedSongs.size} picked, " +
            "$rejectedCount rejected, ${recentVideoIds.size} recent ids skipped, " +
            "radio rows=${prefetchedRadios.values.sumOf { it.size }}, " +
            "radios answered=${prefetchedRadios.values.count { it.isNotEmpty() }}/${prefetchedRadios.size}",
    )
    return Result.success(pickedSongs)
}
