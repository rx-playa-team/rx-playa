package com.rentalx.playa.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import org.jetbrains.compose.resources.stringResource
import com.rentalx.playa.data.model.HEADER_ART_PX
import com.rentalx.playa.data.model.artworkAt
import com.rentalx.playa.sharedui.resources.Res
import com.rentalx.playa.sharedui.resources.pause
import com.rentalx.playa.sharedui.resources.rx_wave_resume
import com.rentalx.playa.sharedui.resources.rx_wave_start
import com.rentalx.playa.sharedui.resources.rx_wave_tagline
import com.rentalx.playa.ui.player.PlayerSettings
import com.rentalx.playa.ui.rememberIsForeground
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/** Height of the RX Wave strip on the phone feed. */
internal val RX_HERO_HEIGHT = 88.dp

/**
 * The RX Wave strip: an ambient row that sits in the feed without a card,
 * capsule or outline. A faint accent wash fades out to the right, the sleeve
 * feathers into the page, and only a quiet ghost play control remains.
 */
@Composable
internal fun RxWaveHero(
    label: String,
    status: String?,
    artworkUrl: String?,
    onStart: () -> Unit,
    onToggle: (() -> Unit)?,
    isWavePlaying: Boolean,
    isWaveStation: Boolean,
    energy: () -> Float,
    glowColors: List<Color> = emptyList(),
    systemAccent: Color? = null,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val ink = scheme.onSurface
    val dark = ink.luminance() > 0.5f
    val reduceMotion by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()
    val foreground = rememberIsForeground()

    val phase = remember { mutableFloatStateOf(0.35f) }
    val beat = remember { mutableFloatStateOf(0f) }

    val tagline = stringResource(Res.string.rx_wave_tagline)
    val startLabel = stringResource(Res.string.rx_wave_start)
    val resumeLabel = stringResource(Res.string.rx_wave_resume)
    val pauseLabel = stringResource(Res.string.pause)

    val playing = isWaveStation && isWavePlaying
    val primaryLabel = when {
        playing -> pauseLabel
        isWaveStation -> resumeLabel
        else -> startLabel
    }
    val primaryAction = { (onToggle ?: onStart).invoke() }

    val rawAccent = systemAccent?.takeIf { it != Color.Unspecified }
        ?: glowColors.firstOrNull { it != Color.Unspecified }
        ?: scheme.primary
    val neon = when {
        dark && rawAccent.luminance() < 0.34f -> lerp(rawAccent, Color.White, 0.52f)
        dark -> lerp(rawAccent, Color.White, 0.08f)
        !dark && rawAccent.luminance() > 0.78f -> lerp(rawAccent, Color.Black, 0.28f)
        else -> rawAccent
    }
    val buttonColor = neon
    val buttonInk = neon

    val title = tagline
    val subtitle = status?.takeIf { it.isNotBlank() && !it.equals(tagline, ignoreCase = true) }

    LaunchedEffect(reduceMotion, foreground, playing) {
        if (reduceMotion || !foreground || !playing) {
            beat.floatValue = 0f
            return@LaunchedEffect
        }
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 1f / 60f else ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                last = now
                val raw = energy().coerceIn(0f, 1f)
                val current = beat.floatValue
                beat.floatValue = if (raw > current) {
                    current + (raw - current) * (1f - exp(-dt * 90f))
                } else {
                    current * exp(-dt * 6f)
                }
                phase.floatValue = (phase.floatValue + dt * (0.8f + 3.4f * beat.floatValue)) % (2f * PI.toFloat())
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(RX_HERO_HEIGHT)
            .drawBehind {
                // No plate and no hard edges: a radial accent glow that fades
                // to fully transparent well before any edge of the strip.
                val center = Offset(size.width * 0.10f, size.height * 0.5f)
                val radius = size.width * 0.72f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            neon.copy(alpha = if (dark) 0.15f else 0.10f),
                            neon.copy(alpha = if (dark) 0.05f else 0.03f),
                            Color.Transparent,
                        ),
                        center = center,
                        radius = radius,
                    ),
                    radius = radius,
                    center = center,
                )
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 4.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WaveArtwork(
                artworkUrl = artworkUrl,
                accent = neon,
                playing = playing,
                size = 54.dp,
            )

            Spacer(Modifier.width(14.dp))

            Column(
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TinyEqualizer(
                        playing = playing,
                        reduceMotion = reduceMotion,
                        phase = { phase.floatValue },
                        beat = { beat.floatValue },
                        color = neon,
                        modifier = Modifier.size(width = 13.dp, height = 9.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = label.uppercase(Locale.ROOT),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.W800,
                            fontSize = 9.5.sp,
                            letterSpacing = 1.35.sp,
                        ),
                        color = neon,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.W800,
                        fontSize = 22.sp,
                        lineHeight = 25.sp,
                        letterSpacing = (-0.4).sp,
                    ),
                    color = ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.sp,
                            lineHeight = 15.sp,
                        ),
                        color = ink.copy(alpha = 0.64f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            WavePlayButton(
                playing = playing,
                label = primaryLabel,
                accent = buttonColor,
                iconTint = buttonInk,
                reduceMotion = reduceMotion,
                size = 44.dp,
                iconSize = 22.dp,
                onClick = primaryAction,
            )
        }
    }
}

/**
 * The sleeve with a feathered circular edge: the image stays crisp in the
 * middle and dissolves into the capsule near its rim, like the blurred plate
 * behind it.
 */
@Composable
private fun WaveArtwork(
    artworkUrl: String?,
    accent: Color,
    playing: Boolean,
    size: Dp,
) {
    val source = artworkUrl?.artworkAt(HEADER_ART_PX)
    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.00f to Color.Black,
                            0.68f to Color.Black,
                            0.82f to Color.Black.copy(alpha = 0.78f),
                            0.93f to Color.Black.copy(alpha = 0.30f),
                            1.00f to Color.Transparent,
                        ),
                        center = this.center,
                        radius = this.size.minDimension / 2f,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        if (!source.isNullOrBlank()) {
            AsyncImage(
                model = source,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = accent.copy(alpha = if (playing) 0.90f else 0.72f),
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

/** Tiny equalizer; lively while playing, a soft meter while still. */
@Composable
private fun TinyEqualizer(
    playing: Boolean,
    reduceMotion: Boolean,
    phase: () -> Float,
    beat: () -> Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val bars = 4
        val gap = size.width * 0.11f
        val barWidth = (size.width - gap * (bars - 1)) / bars
        val p = phase()
        val b = beat()
        val idle = floatArrayOf(0.46f, 0.84f, 0.60f, 0.94f)
        for (i in 0 until bars) {
            val motion = if (playing && !reduceMotion) {
                val base = when (i) {
                    0 -> 0.44f
                    1 -> 0.68f
                    2 -> 0.52f
                    else -> 0.78f
                }
                base + 0.22f * abs(sin(p * 2.0f + i * 1.05f)) + 0.22f * b
            } else {
                idle[i]
            }
            val barHeight = size.height * motion.coerceIn(0.22f, 1f)
            drawRoundRect(
                color = color.copy(alpha = if (playing) 0.96f else 0.72f),
                topLeft = Offset(i * (barWidth + gap), (size.height - barHeight) / 2f),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

/**
 * Play/pause control with the same soft-edged treatment: the accent disc is
 * blurred at its rim, the glyph above it stays sharp. Only the press spring
 * and the play/pause glyph swap remain.
 */
@Composable
private fun WavePlayButton(
    playing: Boolean,
    label: String,
    accent: Color,
    iconTint: Color,
    reduceMotion: Boolean,
    size: Dp,
    iconSize: Dp,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 900f),
        label = "waveButtonPress",
    )

    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .background(accent.copy(alpha = 0.16f), CircleShape),
        )
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick,
                )
                .semantics {
                    role = Role.Button
                    contentDescription = label
                },
            contentAlignment = Alignment.Center,
        ) {
            if (reduceMotion) {
                Icon(
                    imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(iconSize),
                )
            } else {
                AnimatedContent(
                    targetState = playing,
                    transitionSpec = {
                        (scaleIn(
                            initialScale = 0.55f,
                            animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f),
                        ) + fadeIn(tween(160))) togetherWith
                            (scaleOut(targetScale = 0.55f, animationSpec = tween(120)) + fadeOut(tween(120)))
                    },
                    label = "wavePlayPause",
                ) { isPlaying ->
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(iconSize),
                    )
                }
            }
        }
    }
}
