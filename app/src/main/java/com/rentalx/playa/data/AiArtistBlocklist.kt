package com.rentalx.playa.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.Normalizer
import java.util.Locale

/**
 * Artist names the listener never wants recommended again — the manual
 * counterpart to the automatic AI-upload markers.
 *
 * Entries are matched case-insensitively and ignoring punctuation, so
 * "Suno AI", "sunø ai" and a collaboration line "Artist feat. Suno AI" all hit.
 * Kept out of search results and the listener's own library: it only silences
 * recommendations (home, waves, radio, autoplay).
 */
object AiArtistBlocklist {
    private val _names = MutableStateFlow<List<String>>(emptyList())
    val names = _names.asStateFlow()

    private val _normalized = MutableStateFlow<Set<String>>(emptySet())
    private var prefs: android.content.SharedPreferences? = null

    private val bracketTags = Regex("""\([^)]*\)|\[[^]]*]""")
    private val noiseWords = Regex(
        """\b(?:official|music|prod\.?|remix|topic|band|artist|vevo|feat\.?|ft\.?|featuring)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val punctuation = Regex("""[^\p{L}\p{N}]+""")
    private val spaces = Regex("""\s+""")
    private val collaborators = Regex(
        """\s*(?:,|;|/|&|\+|×|\bx\b|\bfeat\.?\b|\bft\.?\b|\bfeaturing\b|при участии)\s*""",
        RegexOption.IGNORE_CASE,
    )

    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext
            .getSharedPreferences("rx_ai_artist_blocklist", Context.MODE_PRIVATE)
        val raw = prefs?.getString(KEY_NAMES, "").orEmpty()
        applyNames(raw.lineSequence().toList())
    }

    @Synchronized
    fun setNames(values: Collection<String>) {
        val cleaned = applyNames(values)
        prefs?.edit()?.putString(KEY_NAMES, cleaned.joinToString("\n"))?.apply()
    }

    fun add(name: String) = setNames(_names.value + name)

    private fun applyNames(values: Collection<String>): List<String> {
        val cleaned = values.asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinctBy(::normalize)
            .toList()
        _names.value = cleaned
        _normalized.value = cleaned.map(::normalize).filter(String::isNotEmpty).toSet()
        return cleaned
    }

    fun isBlocked(artist: String?): Boolean {
        val blocked = _normalized.value
        if (blocked.isEmpty() || artist.isNullOrBlank()) return false
        val full = normalize(artist)
        if (full.isNotEmpty() && full in blocked) return true
        return artist.split(collaborators)
            .map(::normalize)
            .any { it.isNotEmpty() && it in blocked }
    }

    internal fun normalize(raw: String): String {
        val lowered = Normalizer.normalize(raw, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        return lowered
            .replace(bracketTags, " ")
            .replace(noiseWords, " ")
            .replace(punctuation, " ")
            .replace(spaces, " ")
            .trim()
    }

    private const val KEY_NAMES = "names_v1"
}
