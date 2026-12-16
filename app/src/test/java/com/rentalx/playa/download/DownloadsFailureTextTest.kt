package com.rentalx.playa.download

import com.rentalx.playa.R
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

/**
 * Which string a failed download shows.
 *
 * The text is picked by what went wrong because the refusals come from layers
 * with no shared type — OkHttp's URL parser, the stream resolver, the downloader
 * — and their own messages reached the listener verbatim before this.
 */
class DownloadsFailureTextTest {

    private fun failure(message: String) = Downloads.downloadFailure(IOException(message))

    @Test
    fun `a SoundCloud manifest the downloader cannot open is unsupported audio`() {
        assertEquals(
            Downloads.DownloadFailureText(R.string.download_failed_unsupported),
            failure("Expected URL scheme 'http' or 'https' but was 'rx-sc-manifest'"),
        )
        assertEquals(
            Downloads.DownloadFailureText(R.string.download_failed_unsupported),
            failure("Invalid rx-sc-manifest URL"),
        )
    }

    @Test
    fun `a track nothing can be matched to says there is no audio`() {
        assertEquals(
            Downloads.DownloadFailureText(R.string.download_failed_no_audio),
            failure("This track isn't available to download — no matching copy was found"),
        )
        assertEquals(
            Downloads.DownloadFailureText(R.string.download_failed_no_audio),
            failure("No downloadable audio for this track"),
        )
    }

    @Test
    fun `http failures keep their status`() {
        assertEquals(
            Downloads.DownloadFailureText(R.string.download_failed_expired),
            failure("The source refused the link (HTTP 403)"),
        )
        assertEquals(
            Downloads.DownloadFailureText(R.string.download_failed_wait),
            failure("Slow down (HTTP 429)"),
        )
        assertEquals(
            Downloads.DownloadFailureText(R.string.download_failed_source, 502),
            failure("Bad gateway (HTTP 502)"),
        )
    }

    @Test
    fun `anything else is reported as a connection problem`() {
        assertEquals(
            Downloads.DownloadFailureText(R.string.download_failed_generic),
            failure("expected Android API level 21+ but was 30"),
        )
    }
}
