package com.rentalx.playa

import com.rentalx.playa.data.yandex.newestLikedFirstIndices
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The order a liked library is imported in (issue #80).
 *
 * `TrackRatingStore.importLikes` stamps index 0 as the most recently liked, and
 * Favorites sorts by that stamp, so the order handed over is the order the list
 * is shown in. Yandex answers oldest-liked first, which is how an import put
 * years-old likes on top of the list; the per-entry timestamps it sends are the
 * order that was meant.
 */
class YandexLikedOrderTest {

    @Test
    fun `newest like comes first`() {
        val newest = 30L
        val oldest = 10L
        val middle = 20L
        val stamps = listOf(newest, oldest, middle)
        assertEquals(listOf(0, 2, 1), newestLikedFirstIndices(stamps))
    }

    @Test
    fun `entries without a timestamp follow the dated ones`() {
        val dated = 20L
        val stamps = listOf<Long?>(null, dated, null)
        assertEquals(listOf(1, 0, 2), newestLikedFirstIndices(stamps))
    }

    @Test
    fun `nothing to order stays as it is`() {
        assertEquals(emptyList<Int>(), newestLikedFirstIndices(emptyList()))
        assertEquals(listOf(0), newestLikedFirstIndices(listOf(null)))
    }
}
