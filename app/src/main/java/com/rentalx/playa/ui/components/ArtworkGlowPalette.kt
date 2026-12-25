package com.rentalx.playa.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.rentalx.playa.data.model.HEADER_ART_PX
import com.rentalx.playa.data.model.artworkAt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Accent colours pulled from a cover, for the glow around the RX Wave plate.
 *
 * Runs off the main thread against Coil's cache; anything that fails (no url,
 * no network, a decode error) returns an empty list and the caller falls back
 * to the theme's own glow colour.
 */
@Composable
fun rememberArtworkGlowColors(url: String?): List<Color> {
    val context = LocalContext.current
    val colors by produceState(initialValue = emptyList<Color>(), url) {
        if (url.isNullOrBlank()) {
            value = emptyList()
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(url.artworkAt(HEADER_ART_PX))
                    .allowHardware(false)
                    .build()
                val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult
                    ?: return@runCatching emptyList()
                val bitmap = result.image.toBitmap()
                val palette = Palette.from(bitmap)
                    .clearFilters()
                    .maximumColorCount(24)
                    .generate()
                listOfNotNull(
                    palette.getVibrantColor(0),
                    palette.getLightVibrantColor(0),
                    palette.getDominantColor(0),
                    palette.getDarkVibrantColor(0),
                    palette.getMutedColor(0),
                )
                    .filter { it != 0 }
                    .map { Color(it) }
                    .distinct()
                    .take(4)
            }.getOrDefault(emptyList())
        }
    }
    return colors
}
