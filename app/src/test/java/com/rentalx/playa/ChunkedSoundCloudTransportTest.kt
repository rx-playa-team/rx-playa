package com.rentalx.playa

import com.rentalx.playa.playback.contentRangeTotal
import com.rentalx.playa.playback.isSoundCloudMediaHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChunkedSoundCloudTransportTest {
    @Test
    fun `SoundCloud AAC and legacy media hosts use bounded ranges`() {
        assertTrue(isSoundCloudMediaHost("playback.media-streaming.soundcloud.cloud"))
        assertTrue(isSoundCloudMediaHost("cf-hls-media.sndcdn.com"))
        // Signed playlists come from api-media too: the same host family
        // `isTrustedSoundCloudMediaUrl` accepts, so the same transport.
        assertTrue(isSoundCloudMediaHost("api-media.soundcloud.com"))
        assertTrue(isSoundCloudMediaHost("soundcloud.com"))
        assertFalse(isSoundCloudMediaHost("soundcloud.cloud.evil.example"))
        assertFalse(isSoundCloudMediaHost("soundcloud.com.evil.example"))
    }

    @Test
    fun `Content Range exposes complete HLS object length`() {
        assertEquals(
            202_465L,
            contentRangeTotal(mapOf("content-range" to listOf("bytes 0-14335/202465"))),
        )
        assertNull(contentRangeTotal(mapOf("Content-Range" to listOf("bytes */202465"))))
        assertNull(contentRangeTotal(emptyMap()))
    }
}
