package com.rentalx.playa.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import kotlin.math.pow
import kotlin.math.sin

/** Height of the RX Wave capsule on the phone feed. */
internal val RX_HERO_HEIGHT = 120.dp

/** Same capsule silhouette as the floating bottom dock. */
private val RX_HERO_SHAPE = RoundedCornerShape(percent = 50)
private val RX_BADGE_SHAPE = RoundedCornerShape(50)

/**
 * The RX Wave capsule, built like the floating bottom dock: a deep glass pill
 * with a light-catching rim, a circular sleeve with a live badge, a small
 * station badge and the accent-coloured play/pause control on the right.
 * A quiet wave runs along the bottom of the glass while the wave plays.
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
    val buttonColor = if (neon.luminance() < 0.30f) lerp(neon, Color.White, 0.38f) else neon
    val buttonInk = if (buttonColor.luminance() > 0.55f) Color(0xFF0B1220) else Color.White

    // Frosted dock plate: a surface with a lift at the top, a soft accent
    // reflection and a darker lower lip, finished with a hairline rim.
    val dockBase = if (dark) {
        lerp(scheme.surface, Color.Black, 0.24f)
    } else {
        lerp(scheme.surface, scheme.surfaceVariant, 0.48f)
    }
    val capsuleTop = lerp(
        lerp(dockBase, Color.White, if (dark) 0.055f else 0.10f),
        neon,
        if (dark) 0.07f else 0.03f,
    )
    val capsuleMid = lerp(dockBase, neon, if (dark) 0.045f else 0.03f)
    val capsuleBottom = if (dark) lerp(dockBase, Color.Black, 0.26f) else lerp(dockBase, Color.Black, 0.04f)
    val edgeTop = if (dark) Color.White.copy(alpha = 0.20f) else Color.Black.copy(alpha = 0.10f)
    val edgeMid = if (dark) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.04f)
    val edgeBottom = neon.copy(alpha = if (dark) 0.20f else 0.24f)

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
            .height(RX_HERO_HEIGHT),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 2.dp)
                .shadow(10.dp, RX_HERO_SHAPE, clip = false)
                .clip(RX_HERO_SHAPE)
                .background(Brush.verticalGradient(listOf(capsuleTop, capsuleMid, capsuleBottom)))
                .border(
                    BorderStroke(
                        0.8.dp,
                        Brush.verticalGradient(listOf(edgeTop, edgeMid, edgeBottom)),
                    ),
                    RX_HERO_SHAPE,
                ),
        ) {
            // Ambient accent reflections inside the capsule.
            Box(
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        val rightRadius = size.height * 1.35f
                        val rightCenter = Offset(size.width * 0.92f, size.height * 0.06f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    neon.copy(alpha = if (dark) 0.20f else 0.13f),
                                    neon.copy(alpha = 0.055f),
                                    Color.Transparent,
                                ),
                                center = rightCenter,
                                radius = rightRadius,
                            ),
                            radius = rightRadius,
                            center = rightCenter,
                        )
                        val leftRadius = size.height * 1.1f
                        val leftCenter = Offset(size.width * 0.04f, size.height * 0.98f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    neon.copy(alpha = if (dark) 0.11f else 0.06f),
                                    Color.Transparent,
                                ),
                                center = leftCenter,
                                radius = leftRadius,
                            ),
                            radius = leftRadius,
                            center = leftCenter,
                        )
                    },
            )
            WaveRibbon(
                playing = playing,
                reduceMotion = reduceMotion,
                phase = { phase.floatValue },
                beat = { beat.floatValue },
                accent = neon,
                modifier = Modifier.matchParentSize(),
            )

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 14.dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WaveArtwork(
                    artworkUrl = artworkUrl,
                    accent = neon,
                    base = dockBase,
                    playing = playing,
                    reduceMotion = reduceMotion,
                    phase = { phase.floatValue },
                    beat = { beat.floatValue },
                    size = 66.dp,
                )

                Spacer(Modifier.width(15.dp))

                Column(
                    modifier = Modifier.weight(1f),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RX_BADGE_SHAPE)
                            .background(neon.copy(alpha = if (dark) 0.13f else 0.10f))
                            .border(0.5.dp, neon.copy(alpha = 0.24f), RX_BADGE_SHAPE)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TinyEqualizer(
                            playing = playing,
                            reduceMotion = reduceMotion,
                            phase = { phase.floatValue },
                            beat = { beat.floatValue },
                            color = neon,
                            modifier = Modifier.size(width = 15.dp, height = 10.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = label.uppercase(Locale.ROOT),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.W800,
                                fontSize = 9.5.sp,
                                letterSpacing = 1.55.sp,
                            ),
                            color = neon,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.W800,
                            fontSize = 26.sp,
                            lineHeight = 29.sp,
                            letterSpacing = (-0.55).sp,
                        ),
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.sp,
                                lineHeight = 15.sp,
                            ),
                            color = ink.copy(alpha = 0.62f),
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
                    glow = neon,
                    reduceMotion = reduceMotion,
                    beat = { beat.floatValue },
                    size = 58.dp,
                    iconSize = 26.dp,
                    onClick = primaryAction,
                )
            }
        }
    }
}

/** Circular sleeve with an accent rim and a small live equalizer badge. */
@Composable
private fun WaveArtwork(
    artworkUrl: String?,
    accent: Color,
    base: Color,
    playing: Boolean,
    reduceMotion: Boolean,
    phase: () -> Float,
    beat: () -> Float,
    size: Dp,
) {
    val source = artworkUrl?.artworkAt(HEADER_ART_PX)
    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .matchParentSize()
                .drawBehind {
                    val radius = this.size.minDimension * 0.66f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accent.copy(alpha = if (playing) 0.30f else 0.16f),
                                accent.copy(alpha = 0.06f),
                                Color.Transparent,
                            ),
                        ),
                        radius = radius,
                    )
                },
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(base),
            contentAlignment = Alignment.Center,
        ) {
            if (!source.isNullOrBlank()) {
                AsyncImage(
                    model = source,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .matchParentSize()
                        .drawBehind {
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.10f),
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.24f),
                                    ),
                                ),
                            )
                        },
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = accent.copy(alpha = 0.80f),
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .border(
                    1.3.dp,
                    Brush.sweepGradient(
                        listOf(
                            accent.copy(alpha = if (playing) 0.92f else 0.62f),
                            Color.White.copy(alpha = 0.34f),
                            accent.copy(alpha = 0.42f),
                            accent.copy(alpha = if (playing) 0.92f else 0.62f),
                        ),
                    ),
                    CircleShape,
                ),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(20.dp)
                .clip(CircleShape)
                .background(base)
                .border(0.8.dp, accent.copy(alpha = 0.68f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            TinyEqualizer(
                playing = playing,
                reduceMotion = reduceMotion,
                phase = phase,
                beat = beat,
                color = accent,
                modifier = Modifier.size(width = 10.dp, height = 8.dp),
            )
        }
    }
}

/** A quiet accent wave running along the lower glass edge. */
@Composable
private fun WaveRibbon(
    playing: Boolean,
    reduceMotion: Boolean,
    phase: () -> Float,
    beat: () -> Float,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val p = phase()
        val b = beat()
        val baseline = size.height - 8.dp.toPx()
        val amplitude = (2.2f + 2.4f * b) * density
        val cycles = 2.2f
        val moving = playing && !reduceMotion
        repeat(2) { layer ->
            val path = Path()
            val step = 6.dp.toPx()
            var x = 0f
            val phaseOffset = if (layer == 0) 0f else 1.35f
            while (x <= size.width) {
                val t = x / size.width.coerceAtLeast(1f)
                val envelope = sin(t * PI.toFloat()).coerceAtLeast(0f).pow(0.6f)
                val spin = if (moving) p * 1.9f else 0f
                val y = baseline +
                    sin(t * cycles * 2f * PI.toFloat() + spin + phaseOffset) *
                    amplitude * envelope * (if (layer == 0) 1f else 0.68f)
                if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                x += step
            }
            val alpha = when {
                playing && layer == 0 -> 0.24f
                playing -> 0.11f
                layer == 0 -> 0.13f
                else -> 0.055f
            }
            drawPath(
                path = path,
                color = accent.copy(alpha = alpha),
                style = Stroke(
                    width = (if (layer == 0) 1.2f else 0.9f).dp.toPx(),
                    cap = StrokeCap.Round,
                ),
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
 * The capsule's play/pause control: a springy press, a goldilocks glow driven
 * by the music, pulsing rings while the station plays and a scale/fade morph
 * between the two glyphs.
 */
@Composable
private fun WavePlayButton(
    playing: Boolean,
    label: String,
    accent: Color,
    iconTint: Color,
    glow: Color,
    reduceMotion: Boolean,
    beat: () -> Float,
    size: Dp,
    iconSize: Dp,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.88f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 900f),
        label = "waveButtonPress",
    )

    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(size * 1.42f)
                .drawBehind {
                    val energy = beat().coerceIn(0f, 1f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                glow.copy(alpha = 0.22f + 0.18f * energy),
                                glow.copy(alpha = 0.07f + 0.05f * energy),
                                Color.Transparent,
                            ),
                        ),
                    )
                },
        )
        if (playing && !reduceMotion) {
            WavePlayRings(accent = accent, buttonSize = size)
        }
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .shadow(6.dp, CircleShape, clip = false)
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            lerp(accent, Color.White, 0.22f),
                            accent,
                            lerp(accent, Color.Black, 0.14f),
                        ),
                    ),
                )
                .border(
                    0.9.dp,
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.58f),
                            Color.White.copy(alpha = 0.10f),
                        ),
                    ),
                    CircleShape,
                )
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

@Composable
private fun WavePlayRings(
    accent: Color,
    buttonSize: Dp,
) {
    val ring = rememberInfiniteTransition(label = "waveButtonRing")
    val ringPhase = ring.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing)),
        label = "waveButtonRingPhase",
    )
    Box(
        Modifier
            .size(buttonSize * 1.58f)
            .drawBehind {
                val phase = ringPhase.value
                repeat(2) { index ->
                    val p = (phase + index * 0.5f) % 1f
                    val radius = buttonSize.toPx() / 2f * (1.04f + 0.38f * p)
                    drawCircle(
                        color = accent.copy(alpha = (1f - p) * 0.32f),
                        radius = radius,
                        style = Stroke(width = 1.6.dp.toPx()),
                    )
                }
            },
    )
}
