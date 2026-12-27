package com.rentalx.playa.data.discord

import com.rentalx.playa.data.model.Song
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The card both transports share, and the local Social SDK activity shape built
 * from it.
 */
class DiscordLocalCardTest {

    private val song = Song(
        videoId = "dQw4w9WgXcQ",
        title = "Deemz ma ten sos",
        artist = "Afan",
        thumbnailUrl = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
    )

    private fun card(
        playbackSpeed: Float = 1f,
        useDetails: Boolean = false,
        audioQuality: String? = null,
        button1Visible: Boolean = true,
        button2Visible: Boolean = true,
        durationMillis: Long = 150_000L,
    ) = buildDiscordCard(
        song = song,
        currentPlaybackTimeMillis = 30_000L,
        durationMillis = durationMillis,
        playbackSpeed = playbackSpeed,
        useDetails = useDetails,
        status = "online",
        button1Text = "",
        button1Visible = button1Visible,
        button2Text = "",
        button2Visible = button2Visible,
        activityType = "listening",
        activityName = "",
        appName = "RX Playa",
        audioQuality = audioQuality,
        listenUrl = "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
        defaultButton1Text = DiscordRPC.DEFAULT_BUTTON_1,
        nowMs = 1_000_000L,
    )

    @Test
    fun `speed stretches the title and divides the countdown`() {
        val card = card(playbackSpeed = 1.5f)
        assertEquals("Deemz ma ten sos [1.50x]", card.details)
        assertEquals(1_000_000L - 20_000L, card.startTimeMs)
        assertEquals(1_000_000L + 80_000L, card.endTimeMs)
        assertEquals("Afan", card.state)
        assertEquals(2, card.buttons.size)
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ", card.buttons[0].second)
        assertEquals(DiscordRPC.PROJECT_URL, card.buttons[1].second)
    }

    @Test
    fun `local activity payload carries the full Social SDK card`() {
        val card = card(useDetails = true, audioQuality = "Hi-Res Lossless", button2Visible = false)
        val activity = card.toLocalActivity()

        assertEquals("RX Playa", activity["name"]?.jsonPrimitive?.content)
        assertEquals(2, activity["type"]?.jsonPrimitive?.int)
        assertEquals(2, activity["status_display_type"]?.jsonPrimitive?.int)
        assertEquals(DiscordApplication.ID.toLong(), activity["application_id"]?.jsonPrimitive?.long)
        assertEquals("Deemz ma ten sos", activity["details"]?.jsonPrimitive?.content)
        assertEquals("Afan", activity["state"]?.jsonPrimitive?.content)
        assertEquals(
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
            activity["details_url"]?.jsonPrimitive?.content,
        )

        val timestamps = activity["timestamps"]?.jsonObject
        assertNotNull(timestamps)
        assertEquals(card.startTimeMs, timestamps!!["start"]?.jsonPrimitive?.long)
        assertEquals(card.endTimeMs, timestamps["end"]?.jsonPrimitive?.long)

        val assets = activity["assets"]?.jsonObject
        assertNotNull(assets)
        assertEquals(card.largeImageUrl, assets!!["large_image"]?.jsonPrimitive?.content)
        assertEquals("Hi-Res Lossless", assets["large_text"]?.jsonPrimitive?.content)

        val buttons = activity["buttons"]?.jsonArray
        assertEquals(1, buttons?.size)
        assertEquals("Listen on YouTube Music", buttons!![0].jsonObject["label"]?.jsonPrimitive?.content)
        assertEquals(
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
            buttons[0].jsonObject["url"]?.jsonPrimitive?.content,
        )
    }

    @Test
    fun `unknown duration omits the end timestamp instead of inverting it`() {
        val card = card(durationMillis = 0L)
        val activity = card.toLocalActivity()
        val timestamps = activity["timestamps"]?.jsonObject
        assertNotNull(timestamps)
        assertEquals(card.startTimeMs, timestamps!!["start"]?.jsonPrimitive?.long)
        assertTrue("end" !in timestamps)
    }
}
