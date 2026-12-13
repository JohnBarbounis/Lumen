package dev.odinportal.lumen.home.ui

import androidx.annotation.VisibleForTesting
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.shadow.DropShadowPainter
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/**
 * A blurred drop shadow of [shape] behind the content, faded by [alpha] (read at draw time, so animating it redraws
 * without recomposing). Use this instead of Compose's `Modifier.dropShadow`: that one keeps every shadow bitmap it ever
 * draws in a per-window cache keyed by size and by the whole [Shadow], alpha included, and never frees it. Animated alphas
 * (focus glows, pulses, fades) and animated sizes left a new full-size bitmap in the native
 * heap on every frame (device soak and heapprofd, 2026-12-06). Here each modifier records
 * its shadow once into its own graphics layer, again only when its size, shape or [shadow] changes, and draws that layer
 * at [alpha]; the old recording (and its bitmap) goes with it. A hidden shadow (alpha 0) or one leaving the screen frees
 * its layer.
 */
fun Modifier.lumenDropShadow(shape: Shape, shadow: Shadow, outsideOnly: Boolean = false, alpha: () -> Float = FULL_ALPHA): Modifier =
    this then LumenDropShadowElement(shape, shadow, alpha, outsideOnly)

private val FULL_ALPHA: () -> Float = { 1f }

/** [outsideOnly]: the shadow is cut out under the shape itself, so a translucent panel doesn't show it through its glass. */
private data class LumenDropShadowElement(val shape: Shape, val shadow: Shadow, val alpha: () -> Float, val outsideOnly: Boolean) :
    ModifierNodeElement<LumenDropShadowNode>() {
    override fun create() = LumenDropShadowNode(shape, shadow, alpha, outsideOnly)

    override fun update(node: LumenDropShadowNode) = node.update(shape, shadow, alpha, outsideOnly)
}

internal class LumenDropShadowNode(
    private var shape: Shape,
    private var shadow: Shadow,
    private var alpha: () -> Float,
    private var outsideOnly: Boolean = false,
) : Modifier.Node(), DrawModifierNode {
    /** The shape's outline at the recorded size (the cut-out of an [outsideOnly] shadow). */
    private var cut: Path? = null
    private var layer: GraphicsLayer? = null
    private var recordedSize = Size.Unspecified
    private var recordedLayoutDirection: LayoutDirection? = null
    private var recordedDensity = 0f

    fun update(shape: Shape, shadow: Shadow, alpha: () -> Float, outsideOnly: Boolean = false) {
        if (shape != this.shape || shadow != this.shadow || outsideOnly != this.outsideOnly) {
            this.shape = shape
            this.shadow = shadow
            this.outsideOnly = outsideOnly
            recordedSize = Size.Unspecified
        }
        this.alpha = alpha
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        val a = alpha().coerceIn(0f, 1f)
        if (a > 0f && size.width > 0f && size.height > 0f) {
            val target = layer ?: requireGraphicsContext().createGraphicsLayer().also {
                it.compositingStrategy = CompositingStrategy.ModulateAlpha
                layer = it
            }
            if (size != recordedSize || layoutDirection != recordedLayoutDirection || density != recordedDensity) record(target)
            target.alpha = a
            val cut = cut
            if (outsideOnly && cut != null) clipPath(cut, ClipOp.Difference) { drawLayer(target) } else drawLayer(target)
        } else if (a <= 0f) {
            releaseLayer()
        }
        drawContent()
    }

    /** Draws the shadow into [target], with room around the box for the blur, spread and offset. */
    private fun ContentDrawScope.record(target: GraphicsLayer) {
        val box = size
        val offset = shadow.offset
        val pad = ceil(2f * (shadow.radius.toPx() + max(shadow.spread.toPx(), 0f)) + max(abs(offset.x.toPx()), abs(offset.y.toPx()))).toInt()
        val painter = DropShadowPainter(shape, shadow)
        target.topLeft = IntOffset(-pad, -pad)
        // a plain Density, not this scope: the layer records with a draw scope this one may be built on
        target.record(Density(density, fontScale), layoutDirection, IntSize(ceil(box.width).toInt() + 2 * pad, ceil(box.height).toInt() + 2 * pad)) {
            translate(pad.toFloat(), pad.toFloat()) { with(painter) { draw(box) } }
        }
        cut = if (outsideOnly) Path().apply { addOutline(shape.createOutline(box, layoutDirection, this@record)) } else null
        recordedSize = box
        recordedLayoutDirection = layoutDirection
        recordedDensity = density
        shadowsRecorded++
    }

    override fun onDetach() = releaseLayer()

    private fun releaseLayer() {
        val current = layer ?: return
        layer = null
        recordedSize = Size.Unspecified
        requireGraphicsContext().releaseGraphicsLayer(current)
    }

    companion object {
        /** Shadows (one bitmap each) recorded since the process started (tests). */
        @VisibleForTesting
        @Volatile
        internal var shadowsRecorded = 0
    }
}
