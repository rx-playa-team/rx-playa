package com.rentalx.playa

import com.rentalx.playa.data.model.Song
import com.rentalx.playa.playback.RecordingIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** One identity for a recording across provider ids, packaging and scripts. */
class RecordingIdentityTest {

    private fun song(
        id: String,
        title: String,
        artist: String,
        duration: String = "3:00",
        explicit: Boolean? = null,
    ) = Song(id, title, artist, null, duration, isExplicit = explicit)

    @Test
    fun `title packaging and neutral editions fold to one key`() {
        val plain = RecordingIdentity.titleKey("Northern Lights")
        assertEquals(plain, RecordingIdentity.titleKey("Northern Lights (Official Audio)"))
        assertEquals(plain, RecordingIdentity.titleKey("Northern Lights (Remastered 2011)"))
        assertEquals(plain, RecordingIdentity.titleKey("Northern Lights - Radio Edit"))
        assertEquals(plain, RecordingIdentity.titleKey("Northern Lights (Album Version)"))
        assertNotEquals(plain, RecordingIdentity.titleKey("Northern Lights (Live)"))
        assertNotEquals(plain, RecordingIdentity.titleKey("Northern Lights (Remix)"))
    }

    @Test
    fun `the same recording from two platforms is one`() {
        assertTrue(
            RecordingIdentity.sameRecording(
                song("yt", "Northern Lights (Remastered)", "Artist", "3:21"),
                song("ym", "Northern Lights (Official Audio)", "Artist", "3:19"),
            ),
        )
        assertTrue(
            RecordingIdentity.sameRecording(
                song("yt", "Группа крови", "Кино"),
                song("ym", "Gruppa Krovi", "Kino"),
            ),
        )
        assertTrue(
            RecordingIdentity.sameRecording(
                song("a", "Song (feat. Guest)", "Main feat. Guest"),
                song("b", "Song", "Main"),
            ),
        )
    }

    @Test
    fun `different recordings stay apart`() {
        assertFalse(
            RecordingIdentity.sameRecording(
                song("a", "Northern Lights", "Artist", "3:00"),
                song("b", "Northern Lights", "Artist", "8:00"),
            ),
        )
        assertFalse(
            RecordingIdentity.sameRecording(
                song("a", "Northern Lights", "Artist One", "3:00"),
                song("b", "Northern Lights", "Artist Two", "3:00"),
            ),
        )
        assertFalse(
            RecordingIdentity.sameRecording(
                song("a", "Northern Lights", "Artist", explicit = false),
                song("b", "Northern Lights", "Artist", explicit = true),
            ),
        )
    }
}
