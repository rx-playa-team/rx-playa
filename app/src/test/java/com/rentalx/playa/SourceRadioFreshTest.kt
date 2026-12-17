package com.rentalx.playa

import com.rentalx.playa.data.model.Song
import com.rentalx.playa.data.personalization.WaveMemory
import com.rentalx.playa.data.sources.SourceRadio
import org.junit.Assert.assertEquals
import org.junit.Test

/** Cached artist rows above the recent window keep RX Wave moving forward (#66). */
class SourceRadioFreshTest {

    private fun song(id: String) = Song(
        videoId = id,
        title = "Track $id",
        artist = "Artist $id",
        thumbnailUrl = null,
        durationText = "3:00",
    )

    @Test
    fun `the next fresh slice is served as the recent window advances`() {
        WaveMemory.resetForTest()
        val rows = (1..7).map { song("r$it") }
        WaveMemory.remember(listOf(rows[0], rows[1]), nowMs = System.currentTimeMillis())
        val fresh = SourceRadio.freshRelated(rows, limit = 1)
        assertEquals(listOf("r3", "r4", "r5"), fresh.map { it.videoId })
    }

    @Test
    fun `a wholly recent cached list yields nothing instead of repeats`() {
        WaveMemory.resetForTest()
        val rows = (1..3).map { song("old$it") }
        WaveMemory.remember(rows, nowMs = System.currentTimeMillis())
        assertEquals(emptyList<Song>(), SourceRadio.freshRelated(rows, limit = 12))
    }
}
