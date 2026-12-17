package com.rentalx.playa.data.personalization

import android.content.Context
import android.content.SharedPreferences
import com.rentalx.playa.data.model.Song
import com.rentalx.playa.data.model.durationMillis
import com.rentalx.playa.data.settings.AppSettings
import com.rentalx.playa.playback.PersonalWavePlanner
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * What RX Wave has already served, so that pressing the pill again is a
 * different station.
 *
 * Without this the station was a pure function of the likes: the same seed
 * radios answered the same rows, the planner scored them the same way, and the
 * queue was refilled with the tracks that had just finished. The listener reads
 * that as "it plays the same thing in a circle" — rule 11 in
 * [PersonalWavePlanner] is written against this memory.
 *
 * Entries expire after [COOLDOWN_MS] rather than for good: with a few hundred
 * likes the pool would otherwise run dry and the station would start short.
 */
internal object WaveMemory {

    @Serializable
    private data class Entry(
        val id: String,
        val titleKey: String,
        val seconds: Int,
        val atMs: Long,
        // Defaulted rather than required: entries written by an earlier build
        // have no artist or versions, and refusing them would empty the
        // cooldown after an update.
        val artistKey: String = "",
        val versions: String = "",
    )

    /** How long a served track stays out of the wave. */
    const val COOLDOWN_MS = 72L * 60L * 60L * 1000L

    private const val MAX_ENTRIES = 600
    private const val KEY_DATA = "served"
    private const val PREFS = "rx_wave_memory"

    /** The two ways a recording is recognised: by upload id and by master. */
    class Served(
        val videoIds: Set<String>,
        val recordings: Set<PersonalWavePlanner.RecordingKey>,
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var prefs: SharedPreferences? = null
    private var active = false
    private val entries = ArrayList<Entry>()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = store
        active = true
        entries.clear()
        val restored = runCatching {
            json.decodeFromString(ListSerializer(Entry.serializer()), store.getString(KEY_DATA, null) ?: "[]")
        }.getOrDefault(emptyList())
        entries.addAll(restored)
    }

    @Synchronized
    internal fun resetForTest() {
        prefs = null
        active = true
        entries.clear()
    }

    /** Everything still in its cooldown and within the active track-count window, for rule 11. */
    @Synchronized
    fun recentlyServed(nowMs: Long = System.currentTimeMillis()): Served {
        val window = runCatching { AppSettings.waveDedupCount.value }
            .getOrDefault(AppSettings.DEFAULT_WAVE_DEDUP_COUNT)
        return recentlyServedWindow(window, nowMs)
    }

    /**
     * Last [limit] tracks served or played in RX Wave within [COOLDOWN_MS].
     *
     * Entries are maintained oldest-to-newest so taking the tail gives exact
     * positional deduplication across restarts and source switches.
     */
    @Synchronized
    fun recentlyServedWindow(
        limit: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): Served {
        if (!active || limit <= 0) return Served(emptySet(), emptySet())
        prune(nowMs)
        val tail = if (entries.size > limit) entries.subList(entries.size - limit, entries.size) else entries
        val ids = HashSet<String>(tail.size)
        val recordings = HashSet<PersonalWavePlanner.RecordingKey>(tail.size)
        tail.forEach {
            ids += it.id
            recordings += PersonalWavePlanner.RecordingKey(it.titleKey, it.artistKey, it.versions)
        }
        return Served(ids, recordings)
    }

    /** Records one station or played wave track at the tail of the window. */
    @Synchronized
    fun remember(songs: List<Song>, nowMs: Long = System.currentTimeMillis()) {
        if (!active || songs.isEmpty()) return
        prune(nowMs)
        songs.forEach { song ->
            if (song.videoId.isBlank()) return@forEach
            val key = PersonalWavePlanner.recordingKey(song)
            // Move existing id or master to the tail so recency order reflects the latest play/serve.
            entries.removeAll { existing ->
                existing.id == song.videoId ||
                    (existing.titleKey == key.title &&
                        existing.artistKey == key.artist &&
                        existing.versions == key.versions)
            }
            entries += Entry(
                id = song.videoId,
                titleKey = key.title,
                seconds = (song.durationMillis() / 1000L).toInt().coerceAtLeast(0),
                atMs = nowMs,
                artistKey = key.artist,
                versions = key.versions,
            )
        }
        while (entries.size > MAX_ENTRIES) entries.removeAt(0)
        persist()
    }

    private fun prune(nowMs: Long) {
        val cutoff = nowMs - COOLDOWN_MS
        entries.removeAll { it.atMs < cutoff }
    }

    private fun persist() {
        val encoded = runCatching {
            json.encodeToString(ListSerializer(Entry.serializer()), entries.toList())
        }.getOrNull() ?: return
        prefs?.edit()?.putString(KEY_DATA, encoded)?.apply()
    }
}
