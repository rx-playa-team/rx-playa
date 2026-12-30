package com.rentalx.playa.data.lyrics

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Where the player gets its lyrics.
 *
 * Sources tried in [order] — the user's own priority list in Settings,
 * defaulting to [LyricsSource.offered]; a [hidden][LyricsSource.hidden] one is
 * never asked, whatever the saved settings say:
 *
 *  - [LrcRed] — Apple Music TTML filed by ISRC, and the catalogue
 *    [BiniLyrics] itself answers from.
 *  - [BetterLyrics], [PaxSenix] and [BiniLyrics] — Apple Music TTML,
 *    per-syllable, from three independent hosts so one having a bad day
 *    doesn't cost the timing.
 *  - [LyricsPlus] — the YouLy+ backend; finest timing of the lot, flakiest hosting.
 *  - [SimpMusicLyrics] — keyed on the video id, so it can't fetch the wrong edit.
 *  - [Unison] — contributed rather than licensed; thin, and occasionally the
 *    only place a track exists.
 *  - [LrcLib], [Musixmatch], [KuGou] — line-synced only, but between them
 *    almost always up, and [KuGou] carries a lot that the others don't.
 *
 * Every enabled source is asked *at the same time*, but their answers are
 * taken in [order]: the loop awaits them one at a time in that sequence, so a
 * lower-priority source finishing first never preempts one still pending
 * ahead of it. Asked one after another instead, a miss on each source would
 * cost its own round trip before the next was even tried, and a track with no
 * lyrics anywhere would spend the best part of a minute finding that out with
 * eight of them. Run together, a miss costs whatever the slowest one needed
 * to still be waited on took.
 *
 * A word-timed answer wins outright. Failing that, a line-timed one is taken
 * from the highest-priority source that had it — better a whole line lighting
 * up in sync than the right animation on lyrics that don't exist.
 *
 * ### Matching on the recording
 *
 * Everything above matches a *name*, and a name is ambiguous in a way that
 * matters: a single and its album cut share a title, an artist and very nearly
 * a length, and routinely differ in the words. An ISRC names one recording and
 * settles it. Two sources accept one — [BiniLyrics] and [LyricsPlus] — and
 * [BiniLyrics] is also the one that hands them out, reporting the ISRC of
 * whatever its own search matched.
 *
 * So the recording is settled *before* anybody is asked for words: one small
 * search against [BiniLyrics], whose answer is a name every other source can
 * use. It costs a round trip at the head of the lookup, which is why it is
 * capped at [IDENTIFY_TIMEOUT_MS] and why its result is kept against the video
 * id — a track asked about twice pays for this once. A downloaded or local file
 * can skip it entirely: its own tags name the recording, which is what the
 * [isrc] parameter is for.
 *
 * Only run when the user has [LyricsSource.BINI_LYRICS] enabled. It is a
 * request to a third party like any other, and a source somebody has turned off
 * is a source this app does not contact — not even for something it would only
 * use to help the sources they left on.
 */
object LyricsRepository {

    /** Lyrics, and which source they turned out to come from. */
    data class Result(val source: LyricsSource, val lines: List<LyricLine>)

    /**
     * [sources] is the user's pick from Settings; anything not in it is not
     * contacted at all. An empty set means no lyrics, which is the same answer
     * as switching the feature off. [order] is tried first-to-last; a source
     * missing from it (an upgrade that added one after the order was last
     * saved) falls in after everything named, in [LyricsSource]'s own order.
     *
     * [prioritizeSyllableSync] decides what happens once *something* has come
     * back: off, the highest-priority source's own answer is taken as-is,
     * word-synced or not — priority is priority, and second-guessing it with
     * more network calls after it has already answered is not what "first"
     * was supposed to mean. On, a merely line-synced answer is kept only as a
     * fallback, and the search keeps going through the rest of [order] for a
     * word-synced one, taking the top-priority source that has one.
     */
    suspend fun lyrics(
        videoId: String,
        title: String,
        artist: String,
        durationMs: Long,
        album: String? = null,
        sources: Set<LyricsSource> = LyricsSource.entries.toSet(),
        order: List<LyricsSource> = LyricsSource.entries,
        prioritizeSyllableSync: Boolean = false,
        isrc: String? = null,
        onSourceStarted: ((LyricsSource) -> Unit)? = null,
        onSourceResult: ((LyricsSource, Result?) -> Unit)? = null,
        onSourceCancelled: ((LyricsSource) -> Unit)? = null,
    ): Result? {
        val key = cacheKey(videoId, durationMs, isrc, sources, order, prioritizeSyllableSync)
        if (answers.containsKey(key)) {
            val cached = answers[key]
            // A cached answer is still reported as this source's own: the picker
            // beside the words names whoever produced them, and "not fetched"
            // next to a full panel would be a lie about where they came from.
            cached?.let { onSourceResult?.invoke(it.source, it) }
            return cached
        }
        val running = inFlight[key]
        // Only the newest track is looked up in earnest: switching tracks faster
        // than a lookup finishes otherwise leaves one fan-out per track alive,
        // because they outlive the callers that asked for them.
        if (running == null) supersedeLiveLookup(key)
        val work = running ?: lookupScope.async {
            try {
                race(
                    videoId, title, artist, durationMs, album, sources, order,
                    prioritizeSyllableSync, isrc,
                    onSourceStarted, onSourceResult, onSourceCancelled,
                ).also { fresh -> answers[key] = fresh }
            } finally {
                inFlight.remove(key)
            }
        }
        if (running == null) inFlight[key] = work
        val result = work.await()
        // A caller that joined somebody else's lookup did not see its callbacks,
        // so it is told the answer here; its own view of which sources answered
        // can only be the one that mattered.
        if (running != null) result?.let { onSourceResult?.invoke(it.source, it) }
        return result
    }

    /**
     * What makes two lookups the same one.
     *
     * The track identifies the words; the source set, their order and the
     * syllable preference decide which answer wins. Title and artist are left
     * out on purpose: the same recording is asked about with the names the
     * caller happens to hold, and a downloaded file and its stream are one
     * recording.
     */
    internal fun cacheKey(
        videoId: String,
        durationMs: Long,
        isrc: String?,
        sources: Set<LyricsSource>,
        order: List<LyricsSource>,
        prioritizeSyllableSync: Boolean,
    ): String = buildString {
        append(videoId).append('|').append(durationMs).append('|')
        append(isrc.orEmpty()).append('|')
        append(if (prioritizeSyllableSync) '1' else '0').append('|')
        append(sources.sorted().joinToString(",") { it.name }).append('|')
        append(order.joinToString(",") { it.name })
    }

    /** Learnt answers, most recently used last; see [lyrics]. */
    private val answers: MutableMap<String, Result?> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Result?>(CACHED_ANSWERS, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<String, Result?>) = size > CACHED_ANSWERS
        },
    )

    /** Lookups in flight, so a second screen asking for the same track joins one. */
    private val inFlight = ConcurrentHashMap<String, Deferred<Result?>>()

    /** Owns no view: a lookup outlives the screen that asked for it, briefly. */
    private val lookupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * How many sources may be talking to the network at once.
     *
     * Asking every source at the same time is the design — a miss on each one
     * would otherwise cost its own round trip. But each of those calls blocks a
     * thread for up to six seconds, and fifteen of them starting together on a
     * slow link is fifteen handshakes on the same socket pool the player is
     * resolving its own stream on. Four at a time keeps the race short without
     * the pile-up; see issue #78.
     */
    private val networkBudget = Semaphore(MAX_PARALLEL_FETCHES)

    private const val MAX_PARALLEL_FETCHES = 4

    /**
     * The track whose lookup is the one that matters, as last asked for.
     *
     * Guarded by [liveLookupLock] because two screens can ask at once.
     */
    private var liveLookup: String? = null
    private val liveLookupLock = Any()

    /**
     * Stops the lookup of the track just skipped, so fan-outs cannot accumulate.
     *
     * Called only when [key] itself is not already in flight. The answer it was
     * going to cache is lost, which is the point: it was asked for a track that
     * is no longer playing, and every source it has not reached yet would spend
     * the listener's bandwidth on words nobody is waiting for.
     */
    private fun supersedeLiveLookup(key: String) {
        val previous = synchronized(liveLookupLock) {
            liveLookup.also { liveLookup = key }
        }
        if (previous == null || previous == key) return
        inFlight.remove(previous)?.cancel()
    }

    /** How many answers to keep. Each is a few kilobytes. */
    private const val CACHED_ANSWERS = 120

    private suspend fun race(
        videoId: String,
        title: String,
        artist: String,
        durationMs: Long,
        album: String? = null,
        sources: Set<LyricsSource> = LyricsSource.entries.toSet(),
        order: List<LyricsSource> = LyricsSource.entries,
        prioritizeSyllableSync: Boolean = false,
        isrc: String? = null,
        /** Called from the provider job itself, including for lazily-started providers. */
        onSourceStarted: ((LyricsSource) -> Unit)? = null,
        /**
         * Reports a completed provider attempt. A null result is a genuine miss;
         * a cancelled race loser is deliberately not reported as one.
         */
        onSourceResult: ((LyricsSource, Result?) -> Unit)? = null,
        /** Lets callers turn a cancelled race loser back into "not fetched". */
        onSourceCancelled: ((LyricsSource) -> Unit)? = null,
    ): Result? = coroutineScope {
        val sequence = (order + LyricsSource.offered)
            .distinct()
            .filter { it in sources && !it.hidden }

        // Every source but [SimpMusicLyrics] is asked for a name, and
        // YouTube's is not the name anyone catalogued. Cleaned once, here,
        // rather than by whichever source thought to do it for itself.
        val searchTitle = title.forLyricsSearch()
        val searchArtist = artist.artistForLyricsSearch()

        // Settled before anyone is asked for words, so every source that can
        // name the recording does. What the caller knows beats what we worked
        // out last time, and both beat asking again.
        val known = isrc?.takeIf { it.isNotBlank() } ?: isrcs[videoId]
        val hit = if (known == null) {
            identify(videoId, searchTitle, searchArtist, durationMs, album, sequence)
        } else {
            null
        }
        val recording = known ?: hit?.isrc?.takeIf { it.isNotBlank() }
        val documents = SharedDocuments(this)

        // Genius is a plain text web scraper. To preserve bandwidth and avoid rate-limiting,
        // it starts lazily and is only contacted if all higher-priority synced sources miss.
        val racing: List<Pair<LyricsSource, Deferred<Result?>>> = sequence.map { source ->
            val startMode = if (source == LyricsSource.GENIUS) kotlinx.coroutines.CoroutineStart.LAZY else kotlinx.coroutines.CoroutineStart.DEFAULT
            source to async(Dispatchers.IO, start = startMode) {
                onSourceStarted?.invoke(source)
                try {
                    val found = networkBudget.withPermit {
                        fetch(
                            source,
                            videoId,
                            searchTitle,
                            searchArtist,
                            durationMs,
                            album,
                            recording,
                            hit,
                            documents::get,
                        )?.let { result(source, it) }
                    }
                    onSourceResult?.invoke(source, found)
                    found
                } catch (cancelled: CancellationException) {
                    onSourceCancelled?.invoke(source)
                    throw cancelled
                } catch (_: Exception) {
                    onSourceResult?.invoke(source, null)
                    null
                }
            }
        }

        try {
            var lineSynced: Result? = null
            for ((source, job) in racing) {
                // If we already found a line-synced or better result, skip Genius completely
                if (lineSynced != null && source == LyricsSource.GENIUS) continue

                val found = try {
                    job.await()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                } ?: continue
                if (found.lines.any { it.isWordSynced }) return@coroutineScope found
                if (!prioritizeSyllableSync && found.lines.any { it.timeMs > 0 }) {
                    return@coroutineScope found
                }
                if (lineSynced == null) lineSynced = found
            }
            lineSynced
        } finally {
            // Whoever lost the race is no longer worth waiting on, and
            // coroutineScope will not return while they are still running.
            racing.forEach { it.second.cancel() }
            documents.cancel()
        }
    }

    private suspend fun fetch(
        source: LyricsSource,
        videoId: String,
        title: String,
        artist: String,
        durationMs: Long,
        album: String?,
        isrc: String?,
        /** What [identify] already found, where it ran; saves a second search. */
        hit: BiniLyrics.Hit?,
        /** Fetches a document once per lookup, however many sources want it. */
        get: suspend (String) -> String?,
    ): List<LyricLine>? {
        val found = when (source) {
            LyricsSource.LRC_RED -> LrcRed.lyrics(title, artist, durationMs, isrc, get)
            LyricsSource.BETTER_LYRICS -> BetterLyrics.lyrics(title, artist, durationMs, album)
            LyricsSource.BETTER_LYRICS_PORTATO -> BetterLyrics.portato(title, artist, durationMs, album)
            LyricsSource.LYRICS_PLUS -> LyricsPlus.lyrics(title, artist, durationMs, album, isrc)
            LyricsSource.BINI_LYRICS ->
                (hit?.let { BiniLyrics.lyricsFor(it, get) }
                    ?: BiniLyrics.lyrics(title, artist, durationMs, album, isrc, get))
                    ?.also { remember(videoId, it.isrc) }
                    ?.lines
            LyricsSource.UNISON -> Unison.lyrics(title, artist, durationMs, album)
            LyricsSource.SIMP_MUSIC -> SimpMusicLyrics.lyrics(videoId, durationMs)
            LyricsSource.YOUTUBE_TRANSCRIPT -> YouTubeTranscriptLyrics.lyrics(videoId)
            LyricsSource.YOUTUBE_MUSIC -> YouTubeMusicLyrics.lyrics(videoId)
            LyricsSource.LRCLIB -> LrcLib.lyrics(title, artist, durationMs)
            LyricsSource.MUSIXMATCH -> Musixmatch.lyrics(title, artist, durationMs)
            LyricsSource.PAXSENIX -> PaxSenix.lyrics(title, artist, durationMs, album)
            LyricsSource.PAXSENIX_SPOTIFY -> PaxSenix.spotifyLyrics(title, artist, durationMs)
            LyricsSource.PAXSENIX_MUSIXMATCH -> PaxSenix.musixmatchLyrics(title, artist, durationMs)
            LyricsSource.KUGOU -> KuGou.lyrics(title, artist, durationMs, album)
            LyricsSource.MEGALOBIZ -> Megalobiz.lyrics(title, artist)
            LyricsSource.GENIUS -> Genius.lyrics(title, artist)
        }
        return found
    }

    /**
     * Whichever source won, its lines get the same last pass: the answering
     * vocal split off the lead so it can be drawn under it. Done here rather
     * than in each parser because most of them write it as a bracket and only
     * [TtmlLyrics] knows it structurally — [withBackgroundVocals] leaves that
     * one's own split alone.
     */
    private fun result(source: LyricsSource, lines: List<LyricLine>): Result? {
        val cleaned = lines.withBackgroundVocals().mapNotNull(::cleanLine)
        // A result needs at least one line with actual sung words. Bracket-only
        // section/caption markers, credits, notices and instrumental labels
        // are not lyrics and must not make the panel claim the track has words.
        if (cleaned.none { it.hasLyricWords() || it.background?.hasLyricWords() == true }) return null
        return Result(source, cleaned)
    }

    private fun cleanLine(line: LyricLine): LyricLine? {
        if (line.isGap) return line
        if (isJunkLine(line.text)) return null
        val background = line.background
        val cleanedBackground = if (background != null && !isJunkLine(background.text)) background else null
        return if (cleanedBackground === background) line else line.copy(background = cleanedBackground)
    }

    private fun LyricLine.hasLyricWords(): Boolean {
        val text = text.trim()
        if (text.isEmpty() || isJunkLine(text)) return false
        if (isSectionOrCaption(text)) return false
        return text.count { it.isLetter() } >= 2
    }

    private fun isSectionOrCaption(text: String): Boolean =
        CAPTION_TAG.matches(text.trim()) && ANNOTATION_WORD.containsMatchIn(text)

    private fun isJunkLine(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty()) return true
        if (text.all { it in "♪♫★☆~_-–—.…\u3000 " }) return true
        if (INSTRUMENTAL_LINE.matches(text) || PURE_MUSIC_NOTICE.containsMatchIn(text)) return true
        if (CAPTION_TAG.matches(text) && INSTRUMENTAL_CAPTION.containsMatchIn(text)) return true
        if (CREDIT_OR_NOTICE.containsMatchIn(text)) return true
        if (URL_LINE.matches(text)) return true
        return false
    }

    private val INSTRUMENTAL_LINE = Regex(
        """(?i)^\s*[\[【(]?(instrumental|инструментал[а-яё]*|минус|纯音乐[，,]?\s*请?欣赏?|纯音乐|音乐|♪+|♫+|★+|☆+|~\.\.\.|…+)[\]】)]?\s*$""",
    )
    private val PURE_MUSIC_NOTICE = Regex("""纯音乐""")
    private val CAPTION_TAG = Regex("""^\s*[\[(【].*?[\])】]\s*$""")
    private val INSTRUMENTAL_CAPTION = Regex(
        """(?i)\b(?:music|instrumental|applause|silence|singing|vocals?|background(?:\s+noise)?|noise|laughter|cheering|guitar\s+solo|drum\s+solo|solo)\b|музык|аплодисмент|тишин|инструментал|вокал|смех|оваци""",
    )
    private val ANNOTATION_WORD = Regex(
        """(?i)\b(?:intro|outro|verse|chorus|bridge|hook|refrain|interlude|instrumental|guitar\s+solo|drum\s+solo|solo|music|applause|silence|singing|vocals?|background|noise|laughter|cheering)\b|интро|аутро|куплет|припев|бридж|проигрыш|инструментал|музык|аплодисмент|тишин|вокал|смех|оваци""",
    )
    private val CREDIT_OR_NOTICE = Regex(
        """(?i)^\s*(?:текст\s+песни(?:\s*[«"“].*?[»"”])?\s*:?.*|lyrics?\s*[:\-].*|lyrics?\s+by\b.*|lyricist\s*[:\-].*|слова\s*[:\-].*|музыка\s*[:\-].*|композитор\s*[:\-].*|автор\s+слов\s*[:\-].*|аранжировк\w*\s*[:\-].*|продюсер\w*\s*[:\-].*|produced\s+by\b.*|producer\s*[:\-].*|written\s+by\b.*|composer\s*[:\-].*|mixed\s+by\b.*|mastered\s+by\b.*|recorded\s+by\b.*|arranged\s+by\b.*|vocals?\s+by\b.*|label\s*[:\-].*|distributed\s+by\b.*|copyright\b.*|©.*|℗.*|all\s+rights\s+reserved.*|provided\s+to\s+youtube\b.*|auto[-\s]?generated\s+by\s+youtube.*|you\s+might\s+also\s+like.*|embed\s*$|read\s+more\b.*|source\s*[:\-].*|источник\s*[:\-].*|genius\b.*|lyrics?\s+(?:not|is\s+not|are\s+not)\s+(?:found|available).*|no\s+lyrics.*|this\s+(?:song|track)\s+is\s+instrumental.*|инструментальная\s+композиция.*|\d+\s*contributors?)\s*$""",
    )
    private val URL_LINE = Regex("""(?i)^(?:https?://|www\.)\S+$""")

    /**
     * Longest the lookup will wait to find out which recording this is.
     *
     * Short on purpose. Knowing the recording makes every match better, but not
     * knowing it only puts things back where they were a release ago, and a
     * lyrics panel sitting empty because one host is having a slow morning is a
     * worse failure than a fuzzy match.
     */
    private const val IDENTIFY_TIMEOUT_MS = 2_500L

    /**
     * The one request made before the race: which recording is this?
     *
     * Skipped entirely when the source that answers it is switched off, and
     * given up on rather than waited out — see [IDENTIFY_TIMEOUT_MS]. What it
     * finds is remembered, so a track pays for this once rather than once per
     * lookup, and the hit is handed back so [BiniLyrics] need not search twice.
     */
    private suspend fun identify(
        videoId: String,
        title: String,
        artist: String,
        durationMs: Long,
        album: String?,
        sequence: List<LyricsSource>,
    ): BiniLyrics.Hit? {
        if (LyricsSource.BINI_LYRICS !in sequence) return null
        val hit = withTimeoutOrNull(IDENTIFY_TIMEOUT_MS) {
            runCatching { BiniLyrics.identify(title, artist, durationMs, album) }.getOrNull()
        }
        if (hit == null) return null
        remember(videoId, hit.isrc)
        return hit
    }

    /** How many recordings to keep in hand; see [isrcs]. */
    private const val REMEMBERED = 100

    /**
     * The recording behind a video id, once something has worked it out.
     *
     * Bounded, least-recently-used, and in memory only. This is a shortcut,
     * not a store: losing it costs one fuzzy match, which is what every lookup
     * did before any of this, and keeping it on disk would mean keeping a
     * wrong answer on disk too.
     */
    private val isrcs: MutableMap<String, String> = Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(REMEMBERED, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<String, String>) = size > REMEMBERED
        },
    )

    private fun remember(videoId: String, isrc: String?) {
        if (isrc.isNullOrBlank() || videoId.isEmpty()) return
        isrcs.put(videoId, isrc)
    }

    /**
     * Documents fetched during one lookup, by URL, so two sources after the
     * same file make one request between them. That is the ordinary case, not
     * an edge: [BiniLyrics]' search answers with an [LrcRed] URL, and [LrcRed],
     * handed the ISRC that search found, asks for exactly that URL too.
     *
     * Each download runs in the lookup's own scope rather than the asking
     * source's, so the source that started it losing the race doesn't take
     * the other one's copy down with it; [cancel] ends whatever is left.
     */
    private class SharedDocuments(private val scope: CoroutineScope) {
        private val inFlight = ConcurrentHashMap<String, Deferred<String?>>()

        suspend fun get(url: String): String? =
            inFlight.computeIfAbsent(url) { scope.async(Dispatchers.IO) { lyricsGet(url) } }.await()

        fun cancel() = inFlight.values.forEach { it.cancel() }
    }
}
