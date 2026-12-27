package com.rentalx.playa

import com.rentalx.playa.data.AiArtistBlocklist
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiArtistBlocklistTest {

    @Test
    fun `blocked artists match case, punctuation and collaborations`() {
        AiArtistBlocklist.setNames(listOf("Suno AI", "Нейро-Певец"))
        try {
            assertTrue(AiArtistBlocklist.isBlocked("suno ai"))
            assertTrue(AiArtistBlocklist.isBlocked("SUNO AI"))
            assertTrue(AiArtistBlocklist.isBlocked("Suno AI feat. Someone"))
            assertTrue(AiArtistBlocklist.isBlocked("Someone & Suno AI"))
            assertTrue(AiArtistBlocklist.isBlocked("нейро певец"))
            assertFalse(AiArtistBlocklist.isBlocked("Sunny Day"))
            assertFalse(AiArtistBlocklist.isBlocked(""))
        } finally {
            AiArtistBlocklist.setNames(emptyList())
        }
    }
}
