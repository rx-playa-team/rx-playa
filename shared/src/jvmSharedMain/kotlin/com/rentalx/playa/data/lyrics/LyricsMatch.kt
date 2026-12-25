package com.rentalx.playa.data.lyrics

import com.rentalx.playa.data.sources.TrackMatcher
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * Strict identity check for a lyrics hit: both the title and at least one
 * artist have to line up, and stated durations have to be close.
 *
 * Providers index huge catalogues by name, so an unchecked title hit for
 * "MEMPHIS" or "DARK SOUL" happily returns a completely different song —
 * including one in another language. A missing result is recoverable; wrong
 * words scrolling in sync with the right song are not.
 */
internal object LyricsMatch {
    private const val DURATION_TOLERANCE_MS = 12_000L

    fun sameSong(
        wantedTitle: String,
        wantedArtist: String,
        candidateTitle: String?,
        candidateArtist: String?,
        wantedDurationMs: Long = 0L,
        candidateDurationMs: Long = 0L,
        durationToleranceMs: Long = DURATION_TOLERANCE_MS,
    ): Boolean {
        val wantedVariants = titleVariants(wantedTitle, wantedArtist)
        if (wantedVariants.isEmpty()) return false
        val candidateVariants = titleVariants(candidateTitle.orEmpty(), wantedArtist)
        if (candidateVariants.isEmpty()) return false
        if (wantedVariants.intersect(candidateVariants).isEmpty()) return false

        val wantArtist = wantedArtist.trim()
        val gotArtist = candidateArtist.orEmpty().trim()
        if (wantArtist.isNotEmpty()) {
            if (gotArtist.isEmpty() || !TrackMatcher.sharesArtist(wantArtist, gotArtist)) {
                return false
            }
        }
        if (wantedDurationMs > 0L && candidateDurationMs > 0L) {
            if (abs(wantedDurationMs - candidateDurationMs) > durationToleranceMs) return false
        }
        return true
    }

    fun titleVariants(rawTitle: String, wantedArtist: String): Set<String> {
        val cleaned = cleanPackaging(rawTitle)
        if (cleaned.isBlank()) return emptySet()
        val variants = linkedSetOf<String>()
        normalized(cleaned).takeIf { it.isNotEmpty() }?.let(variants::add)

        val dashParts = cleaned.split(DASH).map { it.trim() }.filter { it.isNotEmpty() }
        if (dashParts.size >= 2 && wantedArtist.isNotBlank()) {
            val tail = normalized(dashParts.drop(1).joinToString(" "))
            // "Artist - Title" uploads: the tail is the song only when the
            // head really names this artist. Otherwise a dash belongs to the
            // title ("Song - Remix") and must not match the bare "Song".
            if (tail.isNotEmpty() && TrackMatcher.sharesArtist(wantedArtist, dashParts.first())) {
                variants += tail
            }
        }
        return variants
    }

    private fun cleanPackaging(raw: String): String = raw
        .replace(PACKAGING, " ")
        .replace(SPACES, " ")
        .trim()

    private fun normalized(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(COMBINING_MARKS, "")
            .lowercase(Locale.ROOT)
            .map { if (it.isLetterOrDigit()) it else ' ' }
            .joinToString("")
            .replace(SPACES, " ")
            .trim()

    private val COMBINING_MARKS = Regex("""\p{Mn}+""")
    private val SPACES = Regex("""\s+""")
    private val DASH = Regex("""\s+[-–—]\s+""")
    private val PACKAGING = Regex(
        """(?i)[(\[]\s*(?:official\s*)?(?:music\s*)?(?:video|audio|visuali[sz]er|lyrics?\s*video|lyrics?|m/?v|mv|hd|hq|4k|full\s*song)\s*[)\]]|""" +
            """\b(?:official\s+(?:music\s+)?(?:video|audio)|lyrical\s+video|visuali[sz]er)\b""",
    )
}
