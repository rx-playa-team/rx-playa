package com.rentalx.playa

import com.rentalx.playa.playback.QueueSource
import com.rentalx.playa.playback.withQueueSource
import com.rentalx.playa.data.model.PlaybackSourceType
import com.rentalx.playa.data.model.Song
import com.rentalx.playa.data.personalization.TasteProfile
import com.rentalx.playa.data.personalization.WaveMemory
import com.rentalx.playa.playback.RX_WAVE_RADIO_NAME
import com.rentalx.playa.playback.PersonalWavePlanner
import com.rentalx.playa.playback.RX_WAVE_SOURCE_ID
import com.rentalx.playa.playback.WAVE_TARGET_UPCOMING
import com.rentalx.playa.playback.WaveSession
import com.rentalx.playa.playback.asRxWaveTrack
import com.rentalx.playa.playback.isRxWaveTrack
import com.rentalx.playa.playback.pickWaveFallbackSeed
import com.rentalx.playa.playback.queueRefillDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RxWaveOverhaulTest {

    private fun song(id: String, title: String = "Track $id", artist: String = "Artist $id") = Song(
        videoId = id,
        title = title,
        artist = artist,
        thumbnailUrl = null,
        durationText = "3:15",
    )

    @Test
    fun `track wave songs and soundcloud wave songs are both recognized as RX Wave`() {
        val personal = song("yt123456789").asRxWaveTrack()
        val trackWave = song("yt987654321").asRxWaveTrack(WaveSession.trackWaveTitle(song("yt0", "Daft Punk", "One More Time")))
        val soundCloud = song("soundcloud:12345").copy(playbackSourceId = "https://soundcloud.com/x/y")
            .asRxWaveTrack()

        assertTrue(personal.isRxWaveTrack())
        assertEquals(RX_WAVE_SOURCE_ID, personal.playbackSourceId)
        assertTrue(trackWave.isRxWaveTrack())
        assertTrue(trackWave.radioName?.startsWith(RX_WAVE_RADIO_NAME) == true)
        assertTrue(soundCloud.isRxWaveTrack())
        assertEquals("https://soundcloud.com/x/y", soundCloud.playbackSourceId)

        val plain = song("plain").withQueueSource(QueueSource("Album", PlaybackSourceType.BROWSE, "MPRE123"))
        assertFalse(plain.isRxWaveTrack())
    }

    @Test
    fun `queueRefillDecision proactively tops up RX Wave when remaining tracks fall to threshold`() {
        val below = queueRefillDecision(
            isRxWave = true,
            autoplayEnabled = false, // RX Wave stays self-refilling even when global autoplay is off
            repeatAll = false,
            inParty = false,
            partyAutoplayEnabled = false,
            isPartySupplier = true,
            currentIndex = 4,
            itemCount = 10, // 5 upcoming
            autoplayAheadCount = 0,
            loadInProgress = false,
            waveRefillThreshold = 5,
        )
        assertTrue(below.shouldRefill)
        assertEquals(5, below.totalUpcoming)
        assertEquals(WAVE_TARGET_UPCOMING - 5, below.tracksToRequest)

        val healthy = queueRefillDecision(
            isRxWave = true,
            autoplayEnabled = false,
            repeatAll = false,
            inParty = false,
            partyAutoplayEnabled = false,
            isPartySupplier = true,
            currentIndex = 0,
            itemCount = 10, // 9 upcoming > 5
            autoplayAheadCount = 0,
            loadInProgress = false,
            waveRefillThreshold = 5,
        )
        assertFalse(healthy.shouldRefill)

        val repeatAll = queueRefillDecision(
            isRxWave = true,
            autoplayEnabled = true,
            repeatAll = true,
            inParty = false,
            partyAutoplayEnabled = false,
            isPartySupplier = true,
            currentIndex = 0,
            itemCount = 1,
            autoplayAheadCount = 0,
            loadInProgress = false,
            waveRefillThreshold = 5,
        )
        assertFalse(repeatAll.shouldRefill)

        val nonSupplierParty = queueRefillDecision(
            isRxWave = true,
            autoplayEnabled = true,
            repeatAll = false,
            inParty = true,
            partyAutoplayEnabled = true,
            isPartySupplier = false,
            currentIndex = 0,
            itemCount = 2,
            autoplayAheadCount = 0,
            loadInProgress = false,
            waveRefillThreshold = 5,
        )
        assertFalse(nonSupplierParty.shouldRefill)
    }

    @Test
    fun `WaveSession synthesizes fallback taste profile when primary profile is empty`() {
        val fallbackSeeds = listOf(
            song("s1", "First", "Artist A"),
            song("s2", "Second", "Artist B"),
        )
        val profile = WaveSession.effectiveProfile(
            explicitProfile = TasteProfile(),
            likedFallback = listOf(song("l1", "Liked", "Artist C")),
            extraSeeds = fallbackSeeds,
            disliked = listOf(song("d1", "Bad", "Artist D")),
        )
        assertFalse(profile.isEmpty)
        assertTrue(profile.tracks.any { it.song.videoId == "l1" && it.liked })
        assertTrue(profile.tracks.any { it.song.videoId == "s1" })
        assertTrue(profile.dislikes.any { it.videoId == "d1" })
    }

    @Test
    fun `wave memory remembers packaging twins as one recording`() {
        WaveMemory.resetForTest()
        val first = song("p1", "Northern Lights (Remastered)", "Artist")
        val twin = song("p2", "Northern Lights (Official Audio)", "Artist")
        WaveMemory.remember(listOf(first))
        assertTrue(PersonalWavePlanner.recordingKey(twin) in WaveMemory.recentlyServed().recordings)
    }

    @Test
    fun `WaveMemory recentlyServedWindow limits history strictly to latest N tracks`() {
        WaveMemory.resetForTest()
        val tracks = (1..5).map { song("w$it", "Title $it", "Artist $it") }
        WaveMemory.remember(tracks, nowMs = 1_000_000L)

        val lastTwo = WaveMemory.recentlyServedWindow(limit = 2, nowMs = 1_000_100L)
        assertEquals(setOf("w4", "w5"), lastTwo.videoIds)

        // Re-remembering w1 moves it to the tail so it enters the latest-2 window.
        WaveMemory.remember(listOf(tracks.first()), nowMs = 1_000_200L)
        val updatedTwo = WaveMemory.recentlyServedWindow(limit = 2, nowMs = 1_000_300L)
        assertEquals(setOf("w5", "w1"), updatedTwo.videoIds)
    }

    @Test
    fun `fallback seed skips unwanted and recently served rows so repeat presses differ`() {
        WaveMemory.resetForTest()
        val ai = song("ai1", "Summer Dance", "Suno AI")
        val fresh1 = song("f1", "First", "Artist One")
        val fresh2 = song("f2", "Second", "Artist Two")
        val recent = song("f3", "Third", "Artist Three")
        WaveMemory.remember(listOf(recent), nowMs = 1_000_000L)
        val candidates = listOf(ai, recent, fresh1, fresh2)
        val first = pickWaveFallbackSeed(
            candidates = candidates,
            recent = WaveMemory.recentlyServed(nowMs = 1_000_100L),
            disliked = emptyList(),
        )
        assertEquals("f1", first?.videoId)
        WaveMemory.remember(listOf(requireNotNull(first)), nowMs = 1_000_200L)
        val second = pickWaveFallbackSeed(
            candidates = candidates,
            recent = WaveMemory.recentlyServed(nowMs = 1_000_300L),
            disliked = emptyList(),
        )
        assertEquals("f2", second?.videoId)
    }
}
