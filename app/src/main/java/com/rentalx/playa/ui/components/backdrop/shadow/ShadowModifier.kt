/*
 * Vendored from Kyant0/backdrop v2.0.0 (io.github.kyant0:backdrop)
 * https://github.com/Kyant0/backdrop — Copyright 2025 Kyant0, Apache License 2.0
 *
 * Vendored so the library ships as source with this app (binary AARs compiled
 * against older Compose broke at runtime) and to add a backdrop resolution
 * scale for cheaper effect rendering. KMP expect/actual declarations were
 * merged into this single Android source set. Package renamed accordingly.
 */
package com.rentalx.playa.ui.components.backdrop.shadow

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.rentalx.playa.ui.components.backdrop.internal.ShapeProvider
import com.rentalx.playa.ui.components.backdrop.internal.blur
import kotlin.math.abs
import kotlin.math.ceil

private const val SHADOW_SCALE = 0.5f

internal class ShadowElement(
    val shapeProvider: ShapeProvider,
    val shadow: () -> Shadow?
) : ModifierNodeElement<ShadowNode>() {

    override fun create(): ShadowNode {
        return ShadowNode(shapeProvider, shadow)
    }

    override fun update(node: ShadowNode) {
        if (node.shapeProvider != shapeProvider || node.shadow != shadow) {
            node.invalidateShadowCache()
        }
        node.shapeProvider = shapeProvider
        node.shadow = shadow
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "shadow"
        properties["shapeProvider"] = shapeProvider
        properties["shadow"] = shadow
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ShadowElement) return false

        if (shapeProvider != other.shapeProvider) return false
        if (shadow != other.shadow) return false

        return true
    }

    override fun hashCode(): Int {
        var result = shapeProvider.hashCode()
        result = 31 * result + shadow.hashCode()
        return result
    }
}

internal class ShadowNode(
    var shapeProvider: ShapeProvider,
    var shadow: () -> Shadow?
) : DrawModifierNode, Modifier.Node() {

    override val shouldAutoInvalidate: Boolean = false

    private var shadowLayer: GraphicsLayer? = null

    private val paint = Paint()

    private var hasRecorded = false
    private var recordedSize = Size.Unspecified
    private var recordedDensity = Float.NaN
    private var recordedLayoutDirection: LayoutDirection? = null
    private var recordedShapeKey: Any? = null
    private var recordedShadow: Shadow? = null

    fun invalidateShadowCache() {
        hasRecorded = false
    }

    override fun ContentDrawScope.draw() {
        val shadow = shadow() ?: return drawContent()

        val shadowLayer = shadowLayer
        if (shadowLayer != null) {
            val size = size
            val density: Density = this
            val layoutDirection = layoutDirection
            val shapeKey = shapeProvider.key ?: shapeProvider.innerShape

            val radius = shadow.radius.toPx()
            val needsRecord = !hasRecorded ||
                recordedSize != size ||
                recordedDensity != density.density ||
                recordedLayoutDirection != layoutDirection ||
                recordedShapeKey != shapeKey ||
                recordedShadow != shadow

            if (needsRecord) {
                val offsetX = shadow.offset.x.toPx()
                val offsetY = shadow.offset.y.toPx()
                val shadowSize = IntSize(
                    ceil((size.width + radius * 4f + abs(offsetX)) * SHADOW_SCALE).toInt().coerceAtLeast(1),
                    ceil((size.height + radius * 4f + abs(offsetY)) * SHADOW_SCALE).toInt().coerceAtLeast(1),
                )
                val outline = shapeProvider.shape.createOutline(size, layoutDirection, density)

                configurePaint(shadow)

                shadowLayer.alpha = shadow.alpha
                shadowLayer.blendMode = shadow.blendMode
                shadowLayer.record(shadowSize) {
                    scale(SHADOW_SCALE, SHADOW_SCALE, pivot = Offset.Zero) {
                        translate(radius * 2f + offsetX, radius * 2f + offsetY) {
                            val canvas = drawContext.canvas
                            canvas.drawOutline(outline, paint)
                            canvas.translate(-offsetX, -offsetY)
                            canvas.drawOutline(outline, ShadowMaskPaint)
                            canvas.translate(offsetX, offsetY)
                        }
                    }
                }
                hasRecorded = true
                recordedSize = size
                recordedDensity = density.density
                recordedLayoutDirection = layoutDirection
                recordedShapeKey = shapeKey
                recordedShadow = shadow
            }

            translate(-radius * 2f, -radius * 2f) {
                scale(1f / SHADOW_SCALE, 1f / SHADOW_SCALE, pivot = Offset.Zero) {
                    drawLayer(shadowLayer)
                }
            }
        }

        drawContent()
    }

    override fun onAttach() {
        hasRecorded = false
        val graphicsContext = requireGraphicsContext()
        shadowLayer =
            graphicsContext.createGraphicsLayer().apply {
                compositingStrategy = CompositingStrategy.Offscreen
            }
    }

    override fun onDetach() {
        hasRecorded = false
        val graphicsContext = requireGraphicsContext()
        shadowLayer?.let { layer ->
            graphicsContext.releaseGraphicsLayer(layer)
            shadowLayer = null
        }
    }

    private fun DrawScope.configurePaint(shadow: Shadow) {
        paint.color = shadow.color
        paint.blur(shadow.radius.toPx())
    }
}

private val ShadowMaskPaint = Paint().apply {
    blendMode = BlendMode.Clear
}
