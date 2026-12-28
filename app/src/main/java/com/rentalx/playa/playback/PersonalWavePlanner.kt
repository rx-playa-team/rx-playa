package com.rentalx.playa.playback

import com.rentalx.playa.data.AiArtistBlocklist
import com.rentalx.playa.data.model.Song
import com.rentalx.playa.data.model.durationMillis
import com.rentalx.playa.data.model.normalizedArtistName
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random

/**
 * The planning half of RX Wave: everything that decides what plays, with no
 * network and no Android in it.
 *
 * It exists as a separate, pure piece because the audio half — which radios to
 * ask — can only be judged by looking at what it produced. Everything here is
 * therefore a function of (likes, history, radios), and every decision is
 * recorded: [WavePlan.picks] carries the score and the reason a track got in,
 * and [WavePlan.rejects] every track that did not, with the rule that stopped
 * it. That log is what the self-test prints and what a "why is this in my wave"
 * question is answered from.
 *
 * ### The rules, in the order they are applied
 *
 * 1. A track must have an id, a title and an artist.
 * 2. A disliked artist, or a disliked recording, never plays.
 * 3. Anything already in the likes is not a recommendation.
 * 4. One recording appears once: by id, and by title plus runtime (a radio
 *    returns the same master under several uploads).
 * 5. A 30-second interlude or an hour-long "mix" is not a station track.
 * 6. Re-uploads are banned outright, for everybody, however liked the artist:
 *    slowed, reverb, sped up, nightcore, TikTok, 8D, karaoke, cover, tribute,
 *    instrumental, mashup, reaction, phonk, Brazilian funk. This is the exact
 *    class of upload that made the wave feel like somebody else's playlist.
 * 7. Chart and playlist filler is banned by title: top-N lists, "hits",
 *    "viral", "trending", "playlist", year-stamped compilations.
 * 8. An artist is *known* when they are in the likes, or in the history **and**
 *    named by the radios of at least one liked seed. History alone is not
 *    taste: it is whatever previous autoplay pushed, phonk included.
 * 9. An artist the likes do not know joins only when several seed radios name
 *    them — a neighbour of the taste, not a chart pick — and never more than
 *    one such artist in [DISCOVERY_EVERY] rows.
 * 10. An artist takes at most [MAX_PER_ARTIST] rows, and never two in a row —
 *     and with at least [ARTIST_GAP] rows in between, so a station cannot read
 *     as one artist's page even when the pool is mostly them.
 * 11. A track that was served by an earlier wave or played since goes to the
 *     back of the station. Press the pill twice and the second one opens with
 *     tracks the first one did not use; a repeat only appears once the fresh
 *     pool is smaller than the station.
 * 12. The order carries a little jitter, so the head of the station and the
 *     handful of newcomers are not the same rows on every press. Which liked
 *     artists get asked at all is also a sample — see [rotateSeeds].
 *
 * There is no branch that returns an unfiltered radio list. When the filtered
 * pool is too small the planner asks for more seeds; when the seeds run out it
 * returns the shortstation it managed to build.
 */
internal object PersonalWavePlanner {

    /** One liked track used to ask a radio. */
    data class Seed(val song: Song, val liked: Boolean)

    /** A seed offered to [rotateSeeds], with how much its radio is worth asking. */
    data class SeedCandidate(val song: Song, val weight: Double)

    /**
     * Picks the seeds of one wave: a weighted sample without replacement.
     *
     * Always taking the first N likes was half of why the station never
     * changed — the same radios answered the same tracks and scored them the
     * same way. A like still outranks a neighbour of a like, so the sample leans
     * on the taste, but which liked artists get asked moves from press to press.
     */
    fun rotateSeeds(candidates: List<SeedCandidate>, limit: Int, random: Random): List<Song> {
        if (candidates.size <= limit) return candidates.shuffled(random).map { it.song }
        // Efraimidis–Spirakis: one uniform per candidate raised to 1/weight,
        // sorted down. One pass, no rejection loop, and the weights hold.
        return candidates
            .map { it.song to Math.pow(random.nextDouble(), 1.0 / it.weight.coerceAtLeast(MIN_SEED_WEIGHT)) }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }

    /** Everything the planner is allowed to look at. */
    data class Input(
        val seeds: List<Seed>,
        /** Liked recordings, for rule 3. */
        val likedRecordings: Set<RecordingKey>,
        /** Every artist the likes name, with a weight per like. */
        val likedArtists: Map<String, Double>,
        /** Artists seen in history only, for rule 8. */
        val historyArtists: Set<String>,
        val dislikedArtists: Set<String>,
        val dislikedRecordings: Set<RecordingKey>,
        val limit: Int,
        /** Tracks served by an earlier wave or played recently, for rule 11. */
        val recentVideoIds: Set<String> = emptySet(),
        val recentRecordings: Set<RecordingKey> = emptySet(),
        /** Rule 12. Fixed in tests, unpredictable in the app. */
        val random: Random = Random.Default,
        /**
         * Whether the last pass may refill [limit] with recordings served in
         * the recent window. Stations that must stay fresh turn this off, so
         * a dry pool comes back short and the caller expands its seeds instead
         * of replaying the same tracks.
         */
        val allowRepeats: Boolean = true,
        /**
         * Rows an earlier planning pass already picked per artist — an
         * expansion pass continues rule 10's cap across the combined station
         * instead of giving one act twice the allowed share.
         */
        val artistPriorCounts: Map<String, Int> = emptyMap(),
    )

    /**
     * Title, artist and runtime bucket: the same master under two uploads is
     * one track, and two different recordings that happen to share a name are
     * still two.
     *
     * The artist is part of it because leaving it out made every "Intro" and
     * "Outro" in the library one track — one of them was dropped as a duplicate
     * of the other, and never reached the station at all.
     */
    data class RecordingKey(val title: String, val artist: String = "", val versions: String = "")

    data class Pick(val song: Song, val score: Double, val reason: String, val fresh: Boolean = true)
    data class Reject(val song: Song, val reason: String)

    data class Result(
        val picks: List<Pick>,
        val rejects: List<Reject>,
        val seedsAsked: List<Song>,
        val artistHits: Map<String, Int>,
    )

    private const val MAX_PER_ARTIST = 2

    /** How many rows must sit between two rows by the same artist. */
    private const val ARTIST_GAP = 4
    private const val SCORE_JITTER = 1.0
    private const val MIN_SEED_WEIGHT = 0.25
    private const val DISCOVERY_EVERY = 5
    private const val MIN_TRACK_MS = 60_000L
    private const val MAX_TRACK_MS = 15 * 60_000L
    private const val LIKED_ARTIST_BONUS = 4.0
    private const val CONSENSUS_BONUS = 2.0
    private const val SEED_ARTIST_BONUS = 1.0
    private const val HISTORY_ARTIST_BONUS = 0.5

    /** The exact class of upload that is never a recommendation. */
    private val BANNED_EDITION = Regex(
        """(?<![\p{L}\p{N}])(?:karaoke|cover|tribute|nightcore|8d|8д|sped(?:[ -]?up)?|speed[ -]?up|slowed|slower|reverb|daycore|""" +
            """instrumental|ringtone|mashup|reaction|lyrics? ?video|phonk|brazil|brasil|""" +
            """br ?funk|funk ?brasileiro|tiktok|meme|remix|bootleg|flip|""" +
            """mixtape|1 ?hour|hour-?long|loop|""" +
            """караоке|кавер\p{L}*|трибьют\p{L}*|найткор\p{L}*|реверб\p{L}*|замедл\p{L}*|ускорен\p{L}*|""" +
            """спид[ -]?ап\p{L}*|инструментал\p{L}*|ремикс\p{L}*|мэшап\p{L}*|мэш[ -]?ап\p{L}*|""" +
            """фонк\p{L}*|тикток\p{L}*)(?![\p{L}\p{N}])""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * A standalone uppercase "AI". Case-sensitive on purpose: the Japanese
     * singer and ordinary words spelled "Ai" are not neural markers, while a
     * title or channel that writes the acronym in capitals is one.
     */
    private val STANDALONE_AI = Regex("""(?<![\p{L}\p{N}])AI(?![\p{L}\p{N}])""")

    /**
     * Artificial-intelligence uploads: generative services, AI covers/voices
     * and the neural tracks that flood the catalogues.
     *
     * The list is spelled out rather than guessed from a model: each group is
     * a spelling the sources really use, in both alphabets. Standalone "AI" is
     * deliberately absent — "Ai" is a common name and song title — so only
     * compounds ("AI cover", "AI song", "A.I.", "(AI)", "Suno AI") match.
     */
    private val AI_EDIT = Regex(
        // Bracket tags and the dotted abbreviation.
        """\(ai\)|\[ai\]|(?<![\p{L}\p{N}])a\.i\.(?![\p{L}\p{N}])""" +
            // AI cover / AI song / AI voice / AI remix / AI generated / AI version,
            // including mixed Latin-Cyrillic spellings like “AI-кавер”.
            """|(?<![\p{L}\p{N}])ai[ -]?(?:cover|song|music|voice|vocal|vocals|generated|generation|version|remix|edit|mashup|track|artist|singer|slop|banger|hit|assisted|enhanced|remaster(?:ed)?|кавер|трек|песн|музык|вокал|генерац|верси|ремикс|эдит|мэшап|хит)(?:s|ы)?(?![\p{L}\p{N}])""" +
            """|(?<![\p{L}\p{N}])(?:generated|made|created|produced|written|sung|performed)[ -](?:by|with|using)[ -]ai(?![\p{L}\p{N}])""" +
            """|(?<![\p{L}\p{N}])by[ -]ai(?![\p{L}\p{N}])""" +
            """|(?<![\p{L}\p{N}])аи[ -]?(?:кавер|трек|музык|вокал|песн|генерац)\p{L}*""" +
            // Generative services and model names.
            """|(?<![\p{L}\p{N}])(?:suno|udio|riffusion|musicgen|stable[ -]?audio|aiva|boomy|soundraw|mubert|chatgpt|gpt|elevenlabs|mureka|sonauto)(?![\p{L}\p{N}])""" +
            // Neural / neuro in both alphabets. "Neural" and "neuro" alone only
            // match as words, so "neuralgia" and "neurology" are left alone.
            """|(?<![\p{L}\p{N}])neural(?:[ -]?(?:music|cover|song|voice|vocal|vocals|track|remix|edit|version|generated|net|network|ai)s?)?(?![\p{L}\p{N}])""" +
            """|(?<![\p{L}\p{N}])neuro(?:[ -]?(?:music|cover|song|voice|vocal|vocals|track|remix|edit|version|generated|slop|artist|banger)s?)?(?![\p{L}\p{N}])""" +
            """|(?<![\p{L}\p{N}])нейросет\p{L}*""" +
            """|(?<![\p{L}\p{N}])нейро(?:трек|треки|музык|кавер|вокал|песн|песен|голос|генерац|арт|дрисн|исполн|пени|бит|хит|поп)\p{L}*""" +
            """|(?<![\p{L}\p{N}])нейро(?![\p{L}\p{N}])""" +
            """|(?<![\p{L}\p{N}])нейронк\p{L}*""" +
            // ИИ (Cyrillic) and the phrases around it.
            """|(?<![\p{L}\p{N}])ии(?![\p{L}\p{N}])""" +
            """|(?<![\p{L}\p{N}])иишн\p{L}*""" +
            """|искусственн\p{L}*\s+интеллект\p{L}*""" +
            """|сгенерир\p{L}*""",
        RegexOption.IGNORE_CASE,
    )

    /** Whether [text] — a title, artist or album — carries AI-upload markers. */
    internal fun isAiGeneratedText(text: String): Boolean =
        STANDALONE_AI.containsMatchIn(text) || AI_EDIT.containsMatchIn(text.lowercase())

    /** Whether [text] — a title or an artist name — marks an edit, re-upload or neural upload. */
    internal fun isBannedEditionText(text: String): Boolean {
        // Lowercased here because Java's IGNORE_CASE folds ASCII only: "Нейросеть"
        // with a capital letter slipped past the Cyrillic markers.
        val lower = text.lowercase()
        return BANNED_EDITION.containsMatchIn(lower) || isAiGeneratedText(text)
    }

    /** Chart and playlist filler, by title. */
    private val CHART_FILLER = Regex(
        """\b(top ?\d{1,3}|billboard|hits?|viral|trending|playlist|charts?|""" +
            """best of \d{4}|mix \d{4}|compilation)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun recordingKey(song: Song): RecordingKey {
        val parsed = RecordingIdentity.title(song.title, song.artist)
        return RecordingKey(parsed.core, RecordingIdentity.artistKey(song), parsed.versions)
    }

    /**
     * Builds the station from [input], asking [radio] for one seed at a time.
     *
     * Seeds are taken in the order they are given (likes first, one per artist,
     * already handled by the caller). Radios are asked until the pool of
     * allowable tracks is comfortably larger than [Input.limit] or the seeds run
     * out — that is the "next seed" growth path, and it never loosens a rule.
     */
    suspend fun plan(input: Input, radio: suspend (Song) -> List<Song>): Result {
        val rejects = mutableListOf<Reject>()
        val seenIds = HashSet<String>()
        val seenRecordings = HashSet<RecordingKey>()
        val artistHits = HashMap<String, Int>()
        val seedArtists = input.seeds.mapTo(HashSet()) { normalizedArtistName(it.song.artist) }
        val candidates = mutableListOf<Song>()
        val passed = mutableListOf<Pick>()
        val asked = mutableListOf<Song>()
        val radios = mutableListOf<List<Song>>()

        for (seed in input.seeds) {
            // Do not stop on raw candidate count: an artist-name search returns
            // dozens of rows for one act, so the first seed alone crossed the
            // old `limit * 3` threshold and the planner never asked the rest
            // of its seeds — leaving one or two tracks after the per-artist
            // cap. Callers bound [Input.seeds] (sixteen at most) and prefetch
            // every seed radio in parallel, so asking each one is cheap.
            val tracks = try {
                radio(seed.song)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            if (tracks.isEmpty()) continue
            asked += seed.song
            radios += tracks
            tracks.mapTo(HashSet()) { normalizedArtistName(it.artist) }
                .forEach { artist -> artistHits[artist] = (artistHits[artist] ?: 0) + 1 }
            candidates += tracks
        }

        // Rule 8: history is not a free pass. It lets a familiar artist through
        // on one radio nomination, but an artist nobody's radio names still
        // never enters — autoplay's own leftovers cannot re-enter by history.
        val historyConfirmed = input.historyArtists

        for (song in candidates) {
            val reject = rejection(
                song = song,
                input = input,
                seedArtists = seedArtists,
                historyConfirmed = historyConfirmed,
                artistHits = artistHits,
                radiosAsked = radios.size,
                seenIds = seenIds,
                seenRecordings = seenRecordings,
            )
            if (reject != null) {
                if (reject.second) rejects += Reject(song, reject.first)
                continue
            }
            // Passed every rule — score it. A liked artist is the strongest
            // signal; radios agreeing on one is the next; the seed's own artist
            // gets a nudge so a station on an artist starts with their kin. The
            // jitter is rule 12 and smaller than any one of those signals, so it
            // reorders equals without promoting a lesser track over a better one.
            val artist = normalizedArtistName(song.artist)
            val score = buildScore(artist, song, input, seedArtists, historyConfirmed, artistHits) +
                input.random.nextDouble() * SCORE_JITTER
            val fresh = song.videoId !in input.recentVideoIds &&
                recordingKey(song) !in input.recentRecordings
            passed += Pick(
                song = song,
                score = score,
                reason = reasonFor(artist, song, input, seedArtists, historyConfirmed, artistHits) +
                    if (fresh) "" else ", звучал недавно",
                fresh = fresh,
            )
        }

        // Rule 11 is an order: everything fresh first, repeats only once no fresh
        // row is left for that slot.
        val ordered = passed.sortedWith(
            compareByDescending<Pick> { it.fresh }.thenByDescending { it.score },
        )
        val picks = ArrayList<Pick>(input.limit)
        val perArtist = HashMap<String, Int>(input.artistPriorCounts)
        val lastAt = HashMap<String, Int>()
        val taken = HashSet<String>()
        var lastArtist = ""
        var sinceDiscovery = DISCOVERY_EVERY

        fun fits(pick: Pick, gap: Int): String? {
            val artist = normalizedArtistName(pick.song.artist)
            if (pick.song.videoId in taken) return null
            if ((perArtist[artist] ?: 0) >= MAX_PER_ARTIST) return null
            if (artist == lastArtist) return null
            // Rule 10, spread out: two rows by one artist belong in a station,
            // but not within a handful of rows of each other.
            lastAt[artist]?.let { at -> if (picks.size - at <= gap) return null }
            val liked = artist in input.likedArtists
            val confirmed = artist in historyConfirmed
            if (!liked && !confirmed) {
                // Rule 9: a newcomer only every DISCOVERY_EVERY rows.
                if (sinceDiscovery < DISCOVERY_EVERY) return null
            }
            return artist
        }

        fun add(pick: Pick, artist: String) {
            val liked = artist in input.likedArtists
            val confirmed = artist in historyConfirmed
            if (!liked && !confirmed) sinceDiscovery = 0 else sinceDiscovery++
            picks += pick
            taken += pick.song.videoId
            perArtist[artist] = (perArtist[artist] ?: 0) + 1
            lastAt[artist] = picks.size
            lastArtist = artist
        }

        // Three passes, and the order of them is rule 11: the whole fresh pool
        // is placed first, first honouring the artist gap and then not, and only
        // then does a repeated row fill what is left. A pool too small for the
        // gap still yields a station; a station never opens with repeats.
        for (pick in ordered) {
            if (picks.size >= input.limit) break
            if (!pick.fresh) break
            fits(pick, ARTIST_GAP)?.let { add(pick, it) }
        }
        for (pick in ordered) {
            if (picks.size >= input.limit) break
            if (!pick.fresh) break
            fits(pick, 0)?.let { add(pick, it) }
        }
        if (input.allowRepeats) {
            for (pick in ordered) {
                if (picks.size >= input.limit) break
                if (pick.fresh) continue
                fits(pick, 0)?.let { add(pick, it) }
            }
        }

        return Result(picks, rejects, asked, artistHits)
    }

    /** Null when the track passes, otherwise (reason, worth showing) — reason always worth showing. */
    private fun rejection(
        song: Song,
        input: Input,
        seedArtists: Set<String>,
        historyConfirmed: Set<String>,
        artistHits: Map<String, Int>,
        radiosAsked: Int,
        seenIds: MutableSet<String>,
        seenRecordings: MutableSet<RecordingKey>,
    ): Pair<String, Boolean>? {
        if (song.videoId.isBlank() || song.title.isBlank() || song.artist.isBlank()) {
            return "пустые поля" to false
        }
        val artist = normalizedArtistName(song.artist)
        if (AiArtistBlocklist.isBlocked(song.artist) ||
            song.artists.any { ref ->
                ref.name.isNotBlank() && (
                    isBannedEditionText(ref.name) || AiArtistBlocklist.isBlocked(ref.name)
                    )
            }
        ) {
            return "исполнитель в чёрном списке ИИ" to true
        }
        if (artist in input.dislikedArtists) return "артист в дизлайках" to true
        val key = recordingKey(song)
        if (key in input.dislikedRecordings) return "трек в дизлайках" to true
        if (key in input.likedRecordings) return "уже в лайках" to true
        val runtime = song.durationMillis()
        if (runtime in 1 until MIN_TRACK_MS) return "короче минуты" to true
        if (runtime > MAX_TRACK_MS) return "длиннее 15 минут" to true
        if (isBannedEditionText(song.title)) return "перезалив/эдит (${editionWord(song.title)})" to true
        if (song.albumName?.let { isAiGeneratedText(it) } == true) {
            return "AI-альбом (${editionWord(song.albumName.orEmpty())})" to true
        }
        // The uploader's own name gives them away even when the title is clean:
        // "Sewerslvt slowed", "Nightcore Channel", "MC Phonkzilla". A liked
        // artist whose *name* carries such a word is left alone — that is their
        // name, not an edit of somebody else's song.
        if (isBannedEditionText(song.artist) &&
            (artist !in input.likedArtists || isAiGeneratedText(song.artist))
        ) {
            return "канал-перезалив (${editionWord(song.artist)})" to true
        }
        if (CHART_FILLER.containsMatchIn(song.title)) return "чарт/сборник в названии" to true
        if (song.title.length > 120) return "название-простыня" to true
        // Dedupe is last, so a row that both repeats and is junk is reported as
        // junk rather than as a duplicate of junk.
        if (!seenIds.add(song.videoId)) return "дубль по id" to false
        if (!seenRecordings.add(key)) return "дубль по названию и артисту" to true
        if (artist in input.likedArtists) return null
        val hits = artistHits[artist] ?: 0
        // A newcomer has to be a neighbour: named by the radios, not pulled in
        // by a single search page. With only one or two radios in play a single
        // nomination is the only evidence there can be, so demanding two would
        // empty the station; a familiar artist from history needs one radio to
        // vouch for them. An unknown artist that *every* radio pushes is still
        // the platform's own promotion and is rejected by the mainstream cap.
        val requiredHits = if (radiosAsked <= 2) 1 else 2
        if (hits < requiredHits && !(hits >= 1 && artist in historyConfirmed)) {
            return "артист не из вкуса и не подтверждён нишей ($hits радио)" to true
        }
        if (radiosAsked > 2 && hits * 2 >= radiosAsked) {
            return "платформенный мейнстрим: почти в каждом радио ($hits из $radiosAsked)" to true
        }
        return null
    }

    private fun buildScore(
        artist: String,
        song: Song,
        input: Input,
        seedArtists: Set<String>,
        historyConfirmed: Set<String>,
        artistHits: Map<String, Int>,
    ): Double {
        var score = 0.0
        if (artist in input.likedArtists) {
            score += LIKED_ARTIST_BONUS + minOf(2.0, (input.likedArtists[artist] ?: 0.0) * 0.25)
        }
        if (artist in historyConfirmed) score += HISTORY_ARTIST_BONUS
        if (artist in seedArtists) score += SEED_ARTIST_BONUS
        score += (artistHits[artist] ?: 0) * CONSENSUS_BONUS
        return score
    }

    private fun reasonFor(
        artist: String,
        song: Song,
        input: Input,
        seedArtists: Set<String>,
        historyConfirmed: Set<String>,
        artistHits: Map<String, Int>,
    ): String = buildList {
        if (artist in input.likedArtists) add("артист из лайков")
        if (artist in historyConfirmed) add("артист из истории, подтверждён радио")
        if (artist in seedArtists) add("артист сида")
        add("радио согласны ×${artistHits[artist] ?: 1}")
    }.joinToString(", ")

    private fun editionWord(title: String): String =
        BANNED_EDITION.find(title)?.value?.lowercase()
            ?: AI_EDIT.find(title)?.value?.lowercase()
            ?: "-"
}
