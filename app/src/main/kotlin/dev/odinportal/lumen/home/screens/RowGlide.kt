package dev.odinportal.lumen.home.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.withFrameNanos
import kotlin.math.abs
import kotlin.math.exp

/**
 * Selene's row slide (`HomeNav.Glide`, `OnGlideFrame`): one critically damped spring that the row follows, stepped
 * exactly on every frame. A tap starts at full speed and eases out exponentially (x(t) = x0 e^-wt, no overshoot); a
 * press while the row still moves (within 260 ms) keeps its speed and only moves the target, so a held direction glides
 * instead of braking at every tile.
 */
internal class RowGlide {
    /** d(remaining)/dt in px/s while a slide runs. */
    var velocity = 0f
    var running = false
    var lastPressFrameNanos = 0L

    /**
     * One exact step of the spring around rest: x(t) = (x0 + (v0 + w x0) t) e^-wt. Returns the new remaining distance
     * and stores the new velocity.
     */
    fun step(x0: Float, dtSeconds: Float): Float {
        val k = exp(-OMEGA * dtSeconds)
        val b = velocity + OMEGA * x0
        val x = (x0 + b * dtSeconds) * k
        velocity = (velocity - OMEGA * b * dtSeconds) * k
        return x
    }

    fun settled(x: Float): Boolean = abs(x) < REST_PX && abs(velocity) < REST_SPEED

    companion object {
        /** 1/s: a tap is about 95 % there after 0.23 s. */
        const val OMEGA = 13f
        const val CHAIN_NANOS = 260_000_000L
        const val REST_PX = 0.3f
        const val REST_SPEED = 6f
        private const val MAX_STEP_SECONDS = 0.05f
        fun clampStep(seconds: Float): Float = seconds.coerceIn(0f, MAX_STEP_SECONDS)
    }
}

/** The row scrolls by index ([glideToSlot]), never toward a focused tile's drawn (zoomed, shifted) bounds. */
@OptIn(ExperimentalFoundationApi::class)
internal object NoBringIntoViewSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/**
 * How far the row still has to scroll for item [index] to rest in slot [slot] (Selene's `AnchorOffset`: item-based,
 * clamped at both ends), from the laid-out pitch. Every item of the row has the same layout size; the focus zoom and
 * the followers' shift are drawn, so they never move this target. Null before the row is laid out.
 */
internal fun LazyListState.distanceToSlot(index: Int, slot: Int): Float? {
    val info = layoutInfo
    val first = info.visibleItemsInfo.firstOrNull() ?: return null
    val spacing = info.mainAxisItemSpacing
    val pitch = (first.size + spacing).toFloat()
    val current = first.index * pitch - first.offset
    val count = info.totalItemsCount
    val content = info.beforeContentPadding + count * first.size + (count - 1).coerceAtLeast(0) * spacing + info.afterContentPadding
    val max = (content - info.viewportSize.width).coerceAtLeast(0).toFloat()
    val target = ((index - slot) * pitch).coerceIn(0f, max)
    return target - current
}

/** Scrolls item [index] into slot [slot]: at once when [instant], else on Selene's glide. */
internal suspend fun LazyListState.glideToSlot(index: Int, slot: Int, glide: RowGlide, instant: Boolean, frameSeconds: Float) {
    if (instant) {
        glide.velocity = 0f
        glide.running = false
        distanceToSlot(index, slot)?.let { if (abs(it) > 0f) scrollBy(it) }
        return
    }
    scroll {
        val start = withFrameNanos { it }
        var x = distanceToSlot(index, slot) ?: return@scroll
        val chained = glide.running && start - glide.lastPressFrameNanos < RowGlide.CHAIN_NANOS
        glide.lastPressFrameNanos = start
        if (!chained) glide.velocity = -RowGlide.OMEGA * x
        glide.running = true
        var last = start
        var dt = frameSeconds
        while (true) {
            val next = glide.step(x, dt)
            if (glide.settled(next)) {
                scrollBy(x)
                break
            }
            val wanted = x - next
            val consumed = scrollBy(wanted)
            // the end of the row (or a list that changed under the slide): nothing more to glide
            if (abs(consumed - wanted) > 0.5f) break
            x = next
            val now = withFrameNanos { it }
            dt = RowGlide.clampStep((now - last) / 1_000_000_000f)
            last = now
        }
        glide.velocity = 0f
        glide.running = false
    }
}
