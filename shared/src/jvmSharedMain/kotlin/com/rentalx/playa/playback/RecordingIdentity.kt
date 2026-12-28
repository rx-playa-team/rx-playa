package com.rentalx.playa.playback

import com.rentalx.playa.data.model.Song
import com.rentalx.playa.data.model.durationMillis
import com.rentalx.playa.data.sources.TrackMatcher
import kotlin.math.abs

/**
 * One cross-platform identity for "the same recording".
 *
 * Providers package the same master differently: YouTube Music says
 * `Song (Official Audio)` or `Song (Remastered 2011)`, Yandex says `Song`,
 * a video upload runs tens of seconds longer, and a collaboration is billed in
 * another order on every catalogue. Previously four helpers answered "is this
 * the same song?" with four different strictness levels (titleKey without
 * packaging stripping, a 2-second bucket, artist string equality, no duration),
 * so duplicates from two platforms slipped into a station and a liked song
 * came back as a recommendation under another provider's id.
 *
 * This is the single source of truth: title packaging and take markers through
 * [TrackMatcher.parseTitle], scripts folded, artists compared by shared credit,
 * duration as a tolerance rather than a hash bucket.
 */
object RecordingIdentity {

    /** Canonical title: core without packaging plus the take markers that differ. */
    data class Title(val core: String, val versions: String)

    /** Title identity for one row; `remastered/official audio/album version` vanish. */
    fun title(title: String, artist: String = ""): Title {
        val parts = TrackMatcher.parseTitle(title, artist)
        val folded = TrackText.foldScript(parts.core)
            .ifBlank { TrackText.foldScript(parts.words.joinToString("")) }
            .replace(WHITESPACE, " ")
            .trim()
        val versions = parts.versions
            .map { TrackText.foldScript(it) }
            .sorted()
            .joinToString("|")
        return Title(folded, versions)
    }

    /** Hashable title key: `Song (Official Audio)` and `Song (Remastered)` meet. */
    fun titleKey(title: String, artist: String = ""): String {
        val parsed = title(title, artist)
        return if (parsed.versions.isEmpty()) parsed.core else "${parsed.core}#${parsed.versions}"
    }

    /** Folded credited-artist names; order and `feat.`/`&` spelling do not matter. */
    fun artistNames(artist: String): Set<String> =
        TrackMatcher.artistNames(artist).mapTo(HashSet()) { words ->
            TrackText.foldScript(words.joinToString(" ")).replace(WHITESPACE, " ").trim()
        }.filterTo(HashSet()) { it.isNotEmpty() }

    /** All credited names of [song], including the structured artist refs. */
    fun artistNames(song: Song): Set<String> = buildSet {
        addAll(artistNames(song.artist))
        song.artists.forEach { addAll(artistNames(it.name)) }
    }

    /**
     * Canonical artist key for hash sets: the alphabetically first credit.
     *
     * Order-independent for the common `A, B` / `B, A` re-billing and for
     * `A` / `A feat. B`; [sameRecording] still checks the full credit overlap
     * for rows the key does not group together.
     */
    fun artistKey(song: Song): String = artistNames(song).minOrNull().orEmpty()

    fun artistKey(artist: String): String = artistNames(artist).minOrNull().orEmpty()

    /** Whether two rows are the same recording across providers. */
    fun sameRecording(left: Song, right: Song): Boolean {
        if (left.videoId.isNotBlank() && left.videoId == right.videoId) return true
        val lt = title(left.title, left.artist)
        val rt = title(right.title, right.artist)
        if (lt.core.isBlank() || lt.core != rt.core || lt.versions != rt.versions) return false
        if (left.isExplicit != null && right.isExplicit != null && left.isExplicit != right.isExplicit) return false
        val leftArtists = artistNames(left)
        val rightArtists = artistNames(right)
        val da = left.durationMillis()
        val db = right.durationMillis()
        if (leftArtists.isEmpty() || rightArtists.isEmpty()) {
            return da <= 0L || db <= 0L || abs(da - db) <= 30_000L
        }
        val share = leftArtists.any { a -> rightArtists.any { b -> sameArtistName(a, b) } }
        // A shared credit is required: an equal title and runtime alone also
        // matches different artists' "Intro" or cover at the same length.
        if (!share) return false
        // A lyric/live upload of the album cut can run tens of seconds off.
        return da <= 0L || db <= 0L || abs(da - db) <= 30_000L
    }

    /** Whole-word run containment, so Queen never matches Queensrÿche. */
    fun sameArtistName(left: String, right: String): Boolean {
        if (left.isEmpty() || right.isEmpty()) return false
        if (left == right) return true
        val a = left.split(' ')
        val b = right.split(' ')
        return containsRun(a, b) || containsRun(b, a)
    }

    private fun containsRun(outer: List<String>, inner: List<String>): Boolean {
        if (inner.isEmpty() || inner.size > outer.size) return false
        return (0..outer.size - inner.size).any { at ->
            outer.subList(at, at + inner.size) == inner
        }
    }

    /** Keeps the first row of each recording across provider ids. */
    fun distinctSongs(songs: Iterable<Song>): List<Song> {
        val out = ArrayList<Song>()
        val seenIds = HashSet<String>()
        // Prepare each row once. The old loop re-normalised both sides with
        // several regexes on every pair, so a few hundred radio rows froze the
        // main thread long enough for an ANR (seen in #154).
        val buckets = HashMap<Title, MutableList<Prepared>>()
        for (song in songs) {
            val prepared = prepare(song)
            val id = song.videoId
            if (id.isNotBlank() && id in seenIds) continue
            val bucket = buckets.getOrPut(prepared.title) { ArrayList() }
            if (bucket.any { samePrepared(prepared, it) }) continue
            if (id.isNotBlank()) seenIds += id
            bucket += prepared
            out += song
        }
        return out
    }

    private class Prepared(
        val title: Title,
        val artists: Set<String>,
        val durationMs: Long,
        val isExplicit: Boolean?,
    )

    private fun prepare(song: Song): Prepared = Prepared(
        title = title(song.title, song.artist),
        artists = artistNames(song),
        durationMs = song.durationMillis(),
        isExplicit = song.isExplicit,
    )

    private fun samePrepared(left: Prepared, right: Prepared): Boolean {
        if (left.title.core.isBlank() || left.title.core != right.title.core ||
            left.title.versions != right.title.versions
        ) return false
        if (left.isExplicit != null && right.isExplicit != null &&
            left.isExplicit != right.isExplicit
        ) return false
        val da = left.durationMs
        val db = right.durationMs
        if (left.artists.isEmpty() || right.artists.isEmpty()) {
            return da <= 0L || db <= 0L || abs(da - db) <= 30_000L
        }
        val share = left.artists.any { a ->
            right.artists.any { b -> sameArtistName(a, b) }
        }
        if (!share) return false
        return da <= 0L || db <= 0L || abs(da - db) <= 30_000L
    }

    private val WHITESPACE = Regex("""\s+""")
}
