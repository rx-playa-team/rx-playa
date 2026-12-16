package com.rentalx.playa.download

import com.rentalx.playa.data.soundcloud.synthesizeSoundCloudManifest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Reading an HLS playlist into the fragments an offline package has to fetch.
 *
 * The case that matters is the one SoundCloud uses: the stream reaches the
 * downloader as `rx-sc-manifest://…/playlist.m3u8`, a playlist this app
 * synthesised in memory, so there is no HTTP base URL to resolve its fragments
 * against — they are absolute already and must come out of the playlist
 * untouched. Treating the scheme as a base is what made every SoundCloud
 * download fail before the first byte.
 */
class OfflineHlsTest {

    @Test
    fun `a synthesised SoundCloud playlist names its own absolute fragments`() {
        val query = "?expires=123&Policy=public&Signature=sig&Key-Pair-Id=key"
        val manifest = synthesizeSoundCloudManifest(
            initUrl = "https://playback.media-streaming.soundcloud.cloud/path/init.mp4$query",
            firstSegmentUrl = "https://playback.media-streaming.soundcloud.cloud/path/data007.m4s$query",
            durationMs = 25_500L,
        )

        val fragments = offlineHlsFragments(manifest, "rx-sc-manifest://1a/playlist.m3u8")

        assertEquals(
            listOf(
                "https://playback.media-streaming.soundcloud.cloud/path/init.mp4$query",
                "https://playback.media-streaming.soundcloud.cloud/path/data007.m4s$query",
                "https://playback.media-streaming.soundcloud.cloud/path/data008.m4s$query",
                "https://playback.media-streaming.soundcloud.cloud/path/data009.m4s$query",
            ),
            fragments.map { it.url },
        )
        // Each fragment is written out in full in the playlist, so the local
        // rewrite can look every one of them up by the text it replaces.
        assertEquals(fragments.map { it.url }, fragments.map { it.reference })
    }

    @Test
    fun `relative fragments hang off the playlist URL`() {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:10.000,
            segment0.m4s
            #EXTINF:10.000,
            segment1.m4s
            #EXT-X-ENDLIST
        """.trimIndent()

        assertEquals(
            listOf(
                OfflineHlsFragment("init.mp4", "https://cdn.example/list/init.mp4"),
                OfflineHlsFragment("segment0.m4s", "https://cdn.example/list/segment0.m4s"),
                OfflineHlsFragment("segment1.m4s", "https://cdn.example/list/segment1.m4s"),
            ),
            offlineHlsFragments(playlist, "https://cdn.example/list/playlist.m3u8"),
        )
    }

    @Test
    fun `a fragment named twice is fetched once`() {
        val playlist = """
            #EXTM3U
            #EXT-X-MAP:URI="https://cdn.example/init.mp4"
            #EXTINF:10.000,
            https://cdn.example/data000.m4s
            #EXTINF:10.000,
            https://cdn.example/data000.m4s
            #EXT-X-ENDLIST
        """.trimIndent()

        assertEquals(
            listOf("https://cdn.example/init.mp4", "https://cdn.example/data000.m4s"),
            offlineHlsFragments(playlist, "rx-sc-manifest://2/playlist.m3u8").map { it.url },
        )
    }
}
