package com.rentalx.playa.playback

import com.rentalx.playa.data.model.HomeSource
import com.rentalx.playa.data.model.Song
import com.rentalx.playa.data.personalization.TasteProfile
import com.rentalx.playa.data.personalization.TasteSignal
import com.rentalx.playa.data.personalization.TasteSignalKind
import com.rentalx.playa.data.personalization.TasteProfiles

/**
 * Shared state for the active RX Wave station so queue top-ups inside
 * [PlaybackService] preserve whether the listener is on their personal wave
 * or a track-seeded wave even when Yandex "My Wave" is unavailable.
 */
internal object WaveSession {

    sealed interface Mode {
        data object Personal : Mode
        data class Track(val seed: Song, val stationName: String) : Mode
    }

    @Volatile
    var mode: Mode = Mode.Personal
        private set

    private val _modeFlow = kotlinx.coroutines.flow.MutableStateFlow<Mode>(Mode.Personal)
    val modeFlow: kotlinx.coroutines.flow.StateFlow<Mode> = _modeFlow

    @Volatile
    private var latestProfile: TasteProfile = TasteProfile()

    @Volatile
    private var fallbackPool: List<Song> = emptyList()

    fun setPersonal() {
        mode = Mode.Personal
        _modeFlow.value = Mode.Personal
    }

    /**
     * Songs the listener actually played in the last 72 h, from the latest
     * taste profile. Radio and wave suggestions exclude these so a station
     * never hands back the same listen it already knows about.
     */
    fun recentlyPlayedSongs(nowMs: Long = System.currentTimeMillis()): List<Song> {
        val cutoff = nowMs - PLAYED_COOLDOWN_MS
        return latestProfile.tracks
            .filter { (it.lastPlayedAtMs ?: 0L) >= cutoff }
            .map { it.song }
    }

    private const val PLAYED_COOLDOWN_MS = 72L * 60L * 60L * 1000L

    fun setTrack(seed: Song, stationName: String = trackWaveTitle(seed)) {
        val next = Mode.Track(seed, stationName)
        mode = next
        _modeFlow.value = next
    }

    fun trackWaveTitle(seed: Song): String = "$RX_WAVE_RADIO_NAME · ${seed.title}"

    fun updateContext(profile: TasteProfile, extraSeeds: List<Song> = emptyList()) {
        if (!profile.isEmpty) latestProfile = profile
        if (extraSeeds.isNotEmpty()) {
            fallbackPool = extraSeeds
                .filter { it.videoId.isNotBlank() && it.title.isNotBlank() && it.artist.isNotBlank() }
                .distinctBy { it.videoId }
                .take(80)
        }
    }

    /**
     * Returns the best available [TasteProfile] for building or extending a
     * personal RX Wave, synthesising one from likes, recent queue tracks and
     * home/download seeds when the full taste graph has not warmed up yet.
     */
    fun effectiveProfile(
        explicitProfile: TasteProfile = latestProfile,
        likedFallback: List<Song> = emptyList(),
        extraSeeds: List<Song> = emptyList(),
        disliked: List<Song> = emptyList(),
    ): TasteProfile {
        val base = if (!explicitProfile.isEmpty) explicitProfile else latestProfile
        if (base.tracks.count { it.liked } >= 3) return base

        val signals = ArrayList<TasteSignal>()
        base.tracks.forEachIndexed { idx, track ->
            signals += TasteSignal(
                id = "base:${track.song.videoId}",
                source = track.sources.firstOrNull() ?: HomeSource.LOCAL,
                kind = if (track.liked) TasteSignalKind.LIKE else TasteSignalKind.LISTEN,
                song = track.song,
                atMs = track.likedAtMs ?: track.lastPlayedAtMs,
                count = track.plays.coerceAtLeast(1),
                order = idx,
            )
        }
        likedFallback.filter { it.videoId.isNotBlank() }.forEachIndexed { idx, song ->
            signals += TasteSignal(
                id = "like:${song.videoId}",
                source = HomeSource.LOCAL,
                kind = TasteSignalKind.LIKE,
                song = song,
                order = idx,
            )
        }
        (extraSeeds + fallbackPool)
            .filter { it.videoId.isNotBlank() && it.title.isNotBlank() && it.artist.isNotBlank() }
            .distinctBy { it.videoId }
            .take(40)
            .forEachIndexed { idx, song ->
                signals += TasteSignal(
                    id = "seed:${song.videoId}",
                    source = HomeSource.LOCAL,
                    kind = TasteSignalKind.LISTEN,
                    song = song,
                    order = idx,
                )
            }
        disliked.filter { it.videoId.isNotBlank() }.forEachIndexed { idx, song ->
            signals += TasteSignal(
                id = "dislike:${song.videoId}",
                source = HomeSource.LOCAL,
                kind = TasteSignalKind.DISLIKE,
                song = song,
                order = idx,
            )
        }
        return if (signals.isEmpty()) base else TasteProfiles.merge(signals)
    }
}
