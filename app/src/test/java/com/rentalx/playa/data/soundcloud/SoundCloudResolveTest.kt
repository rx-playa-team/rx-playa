package com.rentalx.playa.data.soundcloud

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * Resolving a SoundCloud track is a list of presets to try, and the bug that
 * made tracks spin forever was in how that list gave up: `runCatching` caught
 * the caller's deadline along with the ordinary refusals, so a track that had
 * already run out of time went on to try every remaining preset and then the
 * two-minute YouTube fallback.
 */
class SoundCloudResolveTest {

    private fun transcoding(preset: String, mime: String? = "audio/mp4; codecs=\"mp4a.40.2\"") =
        SoundCloudTranscoding(
            endpoint = "https://api-media.soundcloud.com/media/$preset/stream/hls",
            preset = preset,
            protocol = "hls",
            mimeType = mime,
        )

    private fun stream(preset: String) = SoundCloudStream(
        url = "rx-sc-manifest://$preset/playlist.m3u8",
        bitrateKbps = soundCloudBitrateKbps(preset),
        mimeType = "application/x-mpegURL",
        headers = emptyMap(),
    )

    @Test
    fun `a refused preset falls through to the next one`() = runTest {
        val attempts = mutableListOf<String>()
        val resolved = soundCloudStreamFrom(listOf(transcoding("aac_96k"), transcoding("aac_160k"))) { preset ->
            attempts += preset.preset
            if (preset.preset == "aac_160k") throw IOException("preset refused")
            stream(preset.preset)
        }
        assertEquals(listOf("aac_160k", "aac_96k"), attempts)
        assertEquals("rx-sc-manifest://aac_96k/playlist.m3u8", resolved.url)
    }

    @Test
    fun `a track whose every preset refused keeps the last reason`() = runTest {
        val failure = runCatching {
            soundCloudStreamFrom(listOf(transcoding("aac_160k"))) { throw IOException("preset refused") }
        }.exceptionOrNull()
        assertTrue(failure is IOException)
        assertEquals("preset refused", failure?.cause?.message)
    }

    @Test
    fun `running out of time cancels instead of trying the rest`() = runTest {
        val attempts = mutableListOf<String>()
        val failure = runCatching {
            withTimeout(1_000L) {
                soundCloudStreamFrom(listOf(transcoding("aac_160k"), transcoding("aac_96k"))) { preset ->
                    attempts += preset.preset
                    // The first preset refuses at once; the second hangs, as the
                    // manifest read does when the CDN stalls.
                    if (preset.preset == "aac_160k") throw IOException("preset refused")
                    delay(60_000L)
                    stream(preset.preset)
                }
            }
        }.exceptionOrNull()
        assertTrue("expected the deadline to cancel, got $failure", failure is TimeoutCancellationException)
        assertEquals(listOf("aac_160k", "aac_96k"), attempts)
    }

    @Test
    fun `legacy mp3 and Opus HLS are dropped while metadata is parsed`() {
        val metadata = parseSoundCloudPlaybackMetadata(
            Json.parseToJsonElement(
                """
                {
                  "kind":"track", "streamable":true, "policy":"ALLOW", "duration":180000,
                  "media":{"transcodings":[
                    {"preset":"mp3_128","url":"https://api-media.soundcloud.com/media/mp3/stream/hls",
                     "format":{"protocol":"hls","mime_type":"audio/mpeg"}},
                    {"preset":"opus_64","url":"https://api-media.soundcloud.com/media/opus/stream/hls",
                     "format":{"protocol":"hls","mime_type":"audio/ogg; codecs=\"opus\""}},
                    {"preset":"aac_96k","url":"https://api-media.soundcloud.com/media/96/stream/hls",
                     "format":{"protocol":"hls","mime_type":"audio/mp4; codecs=\"mp4a.40.2\""}},
                    {"preset":"unnamed","url":"https://api-media.soundcloud.com/media/x/stream/hls",
                     "format":{"protocol":"hls"}}
                  ]}
                }
                """.trimIndent(),
            ).jsonObject,
        )

        // The manifest store rebuilds fMP4 playlists only: an init segment out
        // of `#EXT-X-MAP` and `dataNNN.m4s` fragments. Anything else in the
        // list costs a manifest read that has to fail.
        assertEquals(listOf("aac_96k"), metadata.transcodings.map { it.preset })
    }

    @Test
    fun `a track with only legacy renditions is refused before any fetch`() {
        val failure = runCatching {
            parseSoundCloudPlaybackMetadata(
                Json.parseToJsonElement(
                    """
                    {
                      "kind":"track", "streamable":true, "policy":"ALLOW", "duration":180000,
                      "media":{"transcodings":[
                        {"preset":"mp3_128","url":"https://api-media.soundcloud.com/media/mp3/stream/hls",
                         "format":{"protocol":"hls","mime_type":"audio/mpeg"}}
                      ]}
                    }
                    """.trimIndent(),
                ).jsonObject,
            )
        }.exceptionOrNull()

        assertTrue(failure is IOException)
        assertEquals("No public SoundCloud HLS stream is available", failure?.message)
    }

    @Test
    fun `only AAC in fMP4 counts as a rebuildable transcoding`() {
        assertTrue(isSoundCloudFmp4Transcoding("aac_160k", "audio/mp4; codecs=\"mp4a.40.2\""))
        assertTrue(isSoundCloudFmp4Transcoding("aac_96k", null))
        assertFalse(isSoundCloudFmp4Transcoding("mp3_128", "audio/mpeg"))
        assertFalse(isSoundCloudFmp4Transcoding("opus_64", "audio/ogg; codecs=\"opus\""))
        assertFalse(isSoundCloudFmp4Transcoding("unknown", null))
    }
}
