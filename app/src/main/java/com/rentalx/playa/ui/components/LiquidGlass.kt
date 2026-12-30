/*
 * The glass rendering itself is Kyant0/backdrop (Apache-2.0), vendored at
 * [com.rentalx.playa.ui.components.backdrop] — see that package for the
 * upstream attribution. This file is the integration glue, adapted from
 * EchoMusicApp/Echo-Music's GlassEffectConfig/Modifier.liquidGlass
 * (GPL-3.0), cut down from Echo's full per-component/vibrancy-slider config
 * to the single on/off switch Playa exposes in Settings. It is used by the
 * floating nav bar and, while enabled, the app-wide floating top controls.
 */
package com.rentalx.playa.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rentalx.playa.data.settings.AppSettings
import com.rentalx.playa.ui.components.backdrop.Backdrop
import com.rentalx.playa.ui.components.backdrop.backdrops.LayerBackdrop
import com.rentalx.playa.ui.components.backdrop.drawBackdrop
import com.rentalx.playa.ui.components.backdrop.effects.blur
import com.rentalx.playa.ui.components.backdrop.effects.lens
import com.rentalx.playa.ui.components.backdrop.effects.vibrancy
import com.rentalx.playa.ui.components.backdrop.highlight.Highlight
import com.rentalx.playa.ui.components.backdrop.highlight.HighlightElement
import com.rentalx.playa.ui.components.backdrop.internal.ShapeProvider
import com.rentalx.playa.ui.components.backdrop.shadow.Shadow
import androidx.compose.ui.unit.dp

/** Whether the legacy liquid-glass material is enabled by a preview or host. */
val LocalLiquidGlassEnabled = staticCompositionLocalOf { false }

/** The backdrop content (app UI) that a liquid glass surface samples from. */
val LocalAppBackdrop = staticCompositionLocalOf<Backdrop> { error("No AppBackdrop provided") }

/**
 * Where a [liquidGlass] surface composed under it also records the glass it
 * draws — the sampled, blurred and tinted backdrop, without its rim or shadow —
 * so a lens above it can refract that surface rather than the page behind it.
 * The tab bar's travelling selection pill is the one reader; see
 * [com.rentalx.playa.ui.components.floatingtabbar.GlassSelectionPill].
 */
internal val LocalGlassExport = compositionLocalOf<LayerBackdrop?> { null }

/**
 * The backdrop blur pipeline requires [android.graphics.RenderEffect] on a
 * [android.graphics.RenderNode], available from Android 12 (API 31).
 */
fun isGlassSupported(sdkInt: Int = Build.VERSION.SDK_INT): Boolean = sdkInt >= Build.VERSION_CODES.S

/** Apple-matched defaults tuned for crisp, translucent iOS 26 Liquid Glass. */
private const val FULL_BLUR_PX = 5f
private const val LITE_BLUR_PX = 1f
private const val LENS_HEIGHT = 0.55f
private const val LENS_AMOUNT = 0.55f
private const val LENS_MAX_DP = 48f
private const val SURFACE_OPACITY = 0.26f

/**
 * Resolution fraction the glass surface records and processes its backdrop at.
 *
 * `FULL` uses 0.35× for crisp refraction with 5px blur; `LITE` uses 0.25×
 * with 1px blur and gentler refraction + frosted tint.
 */
private const val GLASS_RESOLUTION_SCALE = 0.35f
private const val LITE_GLASS_RESOLUTION_SCALE = 0.25f
private const val LITE_LENS_HEIGHT = 0.34f
private const val LITE_LENS_AMOUNT = 0.32f
private const val LITE_SURFACE_OPACITY = 0.46f
private const val LITE_RIM_ALPHA_SCALE = 0.72f
private const val LIGHTWEIGHT_FULL_OPACITY = 0.42f
private const val LIGHTWEIGHT_LITE_OPACITY = 0.54f
private const val FALLBACK_SURFACE_OPACITY = 0.78f

/**
 * Direct directional specular rim drawn via `drawWithCache` without any offscreen
 * FBO, `BlurMaskFilter`, or per-frame AGSL highlight pass.
 */
internal fun Modifier.glassSpecularRim(
    shape: CornerBasedShape,
    alphaScale: Float = 1f,
): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val strokePx = 0.75.dp.toPx()
    val brush = Brush.linearGradient(
        colorStops = arrayOf(
            0.0f to Color.White.copy(alpha = 0.28f * alphaScale),
            0.35f to Color.White.copy(alpha = 0.06f * alphaScale),
            0.70f to Color.White.copy(alpha = 0.03f * alphaScale),
            1.0f to Color.White.copy(alpha = 0.16f * alphaScale),
        ),
        start = Offset.Zero,
        end = Offset(size.width, size.height),
    )
    onDrawWithContent {
        drawContent()
        drawOutline(
            outline = outline,
            brush = brush,
            style = Stroke(width = strokePx),
        )
    }
}

/**
 * The hairline along a bar's edge, and what stands in for the glass rim
 * wherever the glass itself is not drawn.
 *
 * A surface filled with the theme's own `surface` colour has no edge of its own
 * against a dark page — it is the same near-black the page is. The glass gets
 * its edge from [Highlight], and this is that edge for everything that does not.
 */
internal val GLASS_EDGE_WIDTH = 0.5.dp
internal val GLASS_EDGE_COLOR = Color.White.copy(alpha = 0.10f)

/**
 * Icon and label colour for content sitting on a glass surface.
 *
 * Glass shows whatever is behind it rather than the theme's surface colour, so
 * the usual onSurface greys have nothing dependable to sit against. Pure black
 * or white off the theme's luminance is the only tint that holds against
 * arbitrary artwork, and it is what Echo's own glass nav bar uses.
 */
@Composable
fun glassContentColor(): Color =
    if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) Color.Black else Color.White

/**
 * Selected-tab indicator colour for a glass surface: white in both themes.
 *
 * In light theme that is the inverse of [glassContentColor], a bright lift
 * behind a dark glyph. In dark theme it is a faint white lift over the bar's
 * dark glass rather than a black scrim pressed into it — the selected tab is
 * raised out of the bar, as on iOS, not sunk.
 */
@Composable
fun glassIndicatorColor(): Color =
    if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) {
        Color.White.copy(alpha = 0.5f)
    } else {
        Color.White.copy(alpha = DARK_INDICATOR_OPACITY)
    }

/** The selected tab's pill in dark theme, a step whiter than the bar. */
private const val DARK_INDICATOR_OPACITY = 0.14f

/**
 * A lightweight visual match for liquid glass over a stable background.
 *
 * This keeps the same translucent tint, directional rim and hairline as
 * [liquidGlass], with zero backdrop capture, blur, lens refraction or FBOs.
 * When Liquid Glass is disabled, [fallbackColor] preserves the control's filled
 * appearance; the FALLBACK tier (Android 9, weak GPUs, matte mode) keeps the
 * frosted translucent fill without the offscreen passes (#83).
 */
private val DefaultGlassHighlight: () -> Highlight = { Highlight.Default }
private val DefaultGlassShadow: () -> Shadow = { Shadow.Default }

/** Rim strength the degraded (no-backdrop) glass draws its highlight at. */
private const val FALLBACK_RIM_ALPHA_SCALE = 0.65f

@Composable
fun Modifier.lightweightLiquidGlass(
    shape: CornerBasedShape,
    fallbackColor: Color,
): Modifier {
    val tier = LocalGlassTier.current
    val useGlass = LocalLiquidGlassEnabled.current
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val glassTint = if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) {
        Color(0xFFFAFAFA)
    } else {
        Color(0xFF121212)
    }

    return clip(shape)
        .background(
            color = if (useGlass) {
                glassTint.copy(
                    alpha = when (tier) {
                        GlassTier.FULL -> LIGHTWEIGHT_FULL_OPACITY
                        GlassTier.LITE -> LIGHTWEIGHT_LITE_OPACITY
                        GlassTier.FALLBACK -> FALLBACK_SURFACE_OPACITY
                    },
                )
            } else {
                fallbackColor
            },
            shape = shape,
        )
        .then(
            when {
                useGlass && tier == GlassTier.FULL -> {
                    val shapeProvider = remember(shape) { ShapeProvider({ shape }, shape) }
                    HighlightElement(
                        shapeProvider = shapeProvider,
                        highlight = DefaultGlassHighlight,
                    )
                }
                useGlass && !reduceDynamicBlur ->
                    Modifier.glassSpecularRim(
                        shape,
                        alphaScale = if (tier == GlassTier.LITE) 1f else FALLBACK_RIM_ALPHA_SCALE,
                    )
                else -> Modifier
            },
        )
        .border(GLASS_EDGE_WIDTH, GLASS_EDGE_COLOR, shape)
}

/**
 * Just the rim of liquid glass — the directional highlight that catches
 * light along a glass edge — for a control that keeps its own fill.
 */
@Composable
fun Modifier.liquidGlassRim(shape: CornerBasedShape): Modifier {
    val tier = LocalGlassTier.current
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    if (!LocalLiquidGlassEnabled.current || reduceDynamicBlur) return this
    return if (tier == GlassTier.FULL) {
        val shapeProvider = remember(shape) { ShapeProvider({ shape }, shape) }
        then(
            HighlightElement(
                shapeProvider = shapeProvider,
                highlight = DefaultGlassHighlight,
            ),
        )
    } else if (tier == GlassTier.LITE) {
        glassSpecularRim(shape)
    } else {
        glassSpecularRim(shape, alphaScale = FALLBACK_RIM_ALPHA_SCALE)
    }
}

/**
 * Renders this composable using smart 3-tier Liquid Glass:
 * - [GlassTier.FULL]: 0.35x light blur (2.5dp) + refraction lens + Apple beveled [Highlight] & [Shadow]
 * - [GlassTier.LITE]: 0.25x refraction lens + frosted translucent tint + direct specular rim (zero blur)
 * - [GlassTier.FALLBACK]: frosted translucent fill + hairline border (zero offscreen passes)
 */
@Composable
fun Modifier.liquidGlass(
    shape: CornerBasedShape,
    /** Drawn over the glass in place of the theme's default tint, when set. */
    surfaceTint: Color? = null,
): Modifier {
    val glassEnabled = LocalLiquidGlassEnabled.current
    val tier = LocalGlassTier.current
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val isLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val themeTint = if (isLight) Color(0xFFFAFAFA) else Color(0xFF121212)

    if (!glassEnabled || reduceDynamicBlur || tier == GlassTier.FALLBACK || !isGlassSupported()) {
        // Solid under "reduce dynamic blur" and with the glass off; the
        // FALLBACK tier is the frosted surface the glass degrades to (#83).
        val fallbackTint = surfaceTint ?: if (reduceDynamicBlur || !glassEnabled) {
            themeTint
        } else {
            themeTint.copy(alpha = FALLBACK_SURFACE_OPACITY)
        }
        return clip(shape)
            .background(fallbackTint, shape)
            .then(
                if (glassEnabled && !reduceDynamicBlur) {
                    Modifier.glassSpecularRim(shape, alphaScale = FALLBACK_RIM_ALPHA_SCALE)
                } else {
                    Modifier
                },
            )
            .border(GLASS_EDGE_WIDTH, GLASS_EDGE_COLOR, shape)
    }

    val isLite = tier == GlassTier.LITE
    val surfaceTintColor = surfaceTint ?: themeTint.copy(
        alpha = if (isLite) LITE_SURFACE_OPACITY else SURFACE_OPACITY,
    )
    if (isLite && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return clip(shape)
            .background(surfaceTintColor, shape)
            .glassSpecularRim(shape, alphaScale = LITE_RIM_ALPHA_SCALE)
            .border(GLASS_EDGE_WIDTH, GLASS_EDGE_COLOR, shape)
    }

    val scale = if (isLite) LITE_GLASS_RESOLUTION_SCALE else GLASS_RESOLUTION_SCALE
    val backdrop = LocalAppBackdrop.current
    val exportedBackdrop = LocalGlassExport.current
    val density = LocalDensity.current
    val blurPx = if (isLite) LITE_BLUR_PX else FULL_BLUR_PX
    val lensHeightFraction = if (isLite) LITE_LENS_HEIGHT else LENS_HEIGHT
    val lensAmountFraction = if (isLite) LITE_LENS_AMOUNT else LENS_AMOUNT
    val lensHeightPx = with(density) { (lensHeightFraction * LENS_MAX_DP).dp.toPx() } * scale
    val lensAmountPx = with(density) { (lensAmountFraction * LENS_MAX_DP).dp.toPx() } * scale
    val rememberedShape = remember(shape) { { shape } }
    val rememberedEffects = remember(isLite, blurPx, lensHeightPx, lensAmountPx) {
        val block: com.rentalx.playa.ui.components.backdrop.BackdropEffectScope.() -> Unit = {
            if (isLite) {
                blur(blurPx)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    lens(
                        refractionHeight = lensHeightPx,
                        refractionAmount = lensAmountPx,
                        depthEffect = false,
                        chromaticAberration = false,
                    )
                }
            } else {
                vibrancy()
                blur(blurPx)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    lens(
                        refractionHeight = lensHeightPx,
                        refractionAmount = lensAmountPx,
                        depthEffect = true,
                        chromaticAberration = false,
                    )
                }
            }
        }
        block
    }
    val rememberedSurface = remember(surfaceTintColor) {
        val block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = {
            drawRect(color = surfaceTintColor, size = size)
        }
        block
    }

    return drawBackdrop(
        backdrop = backdrop,
        shape = rememberedShape,
        effects = rememberedEffects,
        highlight = if (isLite) null else DefaultGlassHighlight,
        shadow = if (isLite) null else DefaultGlassShadow,
        onDrawSurface = rememberedSurface,
        exportedBackdrop = exportedBackdrop,
        backdropScale = scale,
        shapeKey = shape,
    ).then(
        if (isLite) {
            Modifier
                .glassSpecularRim(shape, alphaScale = 0.90f)
                .border(GLASS_EDGE_WIDTH, GLASS_EDGE_COLOR, shape)
        } else {
            Modifier
        },
    )
}
