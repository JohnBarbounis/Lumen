package dev.odinportal.lumen.home.ui

/*
 * The PS5's moving focus: one crisp outline that glides from item to item, with a band of light sweeping inside the
 * focused item now and then (the PS5's sheen).
 *
 * Gliding (lists, menus, grids):
 *
 *     val glide = rememberGlideHighlight()
 *     Box(Modifier.glideHost(glide)) {            // draws the fill, outline and sheen (outside any clip under it)
 *         LazyColumn { items(rows) { row ->
 *             var focused by remember { mutableStateOf(false) }
 *             Row(Modifier.glideTarget(glide, row.key, focused).lumenFocusable(..., onFocusChanged = { focused = it }))
 *         } }
 *     }
 *
 * The focused item reports where it is (every layout pass, so it follows scrolling and resizing); a change of item
 * glides from wherever the outline is drawn now, so a held D-pad keeps flowing. The glide's start is set at once, in
 * the report (not in a launched coroutine), so the frame after a move never draws the outline at the new item before
 * it glides there (A14: that one-frame jump was the flicker). Nothing recomposes while it moves: the host reads the
 * animation while drawing. The outline fades out a moment after no item in the host is focused. Reduced motion snaps.
 * The item must report from outside any graphicsLayer that moves it (a rise): a layer's move alone doesn't lay out
 * again, so the outline wouldn't follow.
 *
 * Items that grow or move in a layer (Spotlight's tiles, the Shelf's covers, the Apps grid) pass a live [GlideLook]
 * and report from inside the layer: the host then measures the item while drawing, and the look's `alpha` lambda reads
 * the states that drive the layer (the grow, the push, the scroll), so the host draws again on each of their frames
 * and the outline grows and moves with the item. Its corner grows with it too; `outsetPx` sets the outline off the edge.
 *
 * A single item that doesn't move (a button, a card): `Modifier.focusGlow(focused)` draws the same look on it. Tiles
 * that draw their own outline (Selene tiles, media tiles) use [drawFocusGlowLine] and
 * [drawFocusSheen] with a [rememberFocusSheen].
 *
 * The sheen: a soft diagonal band of white at low alpha, one gradient-filled rounded rect per frame, drawn only while a
 * sweep runs (one shortly after focus lands, then one every few seconds). It is read while drawing, so it never
 * recomposes; it stops while the screen is calm (ambient off, battery saver) and never plays with reduced motion.
 */

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.LumenMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

/**
 * How long the outline takes from one item to the next, and its curve: the row glide's (Selene's, about 95 % there
 * after 170 ms, no overshoot). A list scrolling the new item in moves on the same curve, so the outline and the row
 * arrive together and the outline never runs past the item and comes back (the Library grid's overshoot).
 */
private const val GLIDE_MILLIS = LumenMotion.GLIDE_MILLIS
private val GlideCurve = LumenMotion.GlideEasing
private const val GLIDE_FADE_MILLIS = 120

/**
 * Between items that grow on their own (live looks: Spotlight's tiles, the Shelf's covers) the outline moves on their
 * focus growth's curve (LumenMotion.focus, CubicOut), so it lands with the tile instead of trailing it (user,
 * 2026-12-07: "it gets left behind").
 */
private const val LIVE_GLIDE_MILLIS = 230
private val LiveGlideCurve = LumenEasing.CubicOut
private const val FRAME_NANOS = 16_666_667L

/** The default corner: nearly square, as on the PS5. */
const val FOCUS_GLOW_RADIUS_SU = 2f

/** The sheen: the first sweep this long after focus lands (the glide has settled), then one every period. */
internal const val SHEEN_DELAY_MILLIS = 360L
// slow and soft, as the PS5's (user, 2026-12-07: the first one was too fast and not smooth)
internal const val SHEEN_SWEEP_MILLIS = 1800L
internal const val SHEEN_PERIOD_MILLIS = 5200L

/** No sweep running. */
internal const val NO_SHEEN = -1f
private const val SHEEN_ALPHA = 0.13f

/** The band's width, as a share of the item's extent across it. */
private const val SHEEN_BAND = 0.6f

/** The band leans this far from upright, as "/". */
private const val SHEEN_ANGLE_DEG = 25.0
private val SHEEN_DX = cos(Math.toRadians(SHEEN_ANGLE_DEG)).toFloat()
private val SHEEN_DY = sin(Math.toRadians(SHEEN_ANGLE_DEG)).toFloat()
private val SHEEN_STOPS = arrayOf(
    // a bell-shaped band (no visible edges): the light thickens towards the middle and thins away smoothly
    0f to Color.White.copy(alpha = 0f),
    0.15f to Color.White.copy(alpha = SHEEN_ALPHA * 0.12f),
    0.3f to Color.White.copy(alpha = SHEEN_ALPHA * 0.45f),
    0.42f to Color.White.copy(alpha = SHEEN_ALPHA * 0.85f),
    0.5f to Color.White.copy(alpha = SHEEN_ALPHA),
    0.58f to Color.White.copy(alpha = SHEEN_ALPHA * 0.85f),
    0.7f to Color.White.copy(alpha = SHEEN_ALPHA * 0.45f),
    0.85f to Color.White.copy(alpha = SHEEN_ALPHA * 0.12f),
    1f to Color.White.copy(alpha = 0f),
)

/** The focus outline's fill and line. */
@Stable
class FocusGlowStyle(val fill: Color, val line: Color, val linePx: Float, val cornerPx: Float)

@Composable
fun rememberFocusGlowStyle(cornerRadiusSu: Float = FOCUS_GLOW_RADIUS_SU): FocusGlowStyle {
    val colors = Lumen.colors
    val scale = Lumen.scale
    val linePx = Lumen.strokes.focusBorderPx
    return remember(colors, scale, linePx, cornerRadiusSu) {
        FocusGlowStyle(colors.inkAt(0.08f), colors.focus, linePx, scale.px(cornerRadiusSu))
    }
}

/** Draws [style]'s fill (when [fill]) and outline round [rect], at [alpha], with corners of [cornerPx]. */
fun DrawScope.drawFocusGlow(rect: Rect, style: FocusGlowStyle, alpha: Float = 1f, fill: Boolean = true, cornerPx: Float = style.cornerPx) {
    if (alpha <= 0f || rect.isEmpty) return
    if (fill) drawRoundRect(style.fill, rect.topLeft, rect.size, CornerRadius(cornerPx), alpha = alpha)
    drawFocusGlowLine(rect, style.line, style.linePx, cornerPx, alpha)
}

/**
 * The crisp outline, inside [rect]'s edge, in [color]: the one focus look, shared by the gliding outline and the tiles
 * that draw their own (Selene tiles, media tiles). No glow round it (user, 2026-12-07).
 */
fun DrawScope.drawFocusGlowLine(rect: Rect, color: Color, linePx: Float, cornerPx: Float, alpha: Float = 1f) {
    if (alpha <= 0f || rect.isEmpty) return
    val half = linePx / 2f
    drawRoundRect(
        color,
        Offset(rect.left + half, rect.top + half),
        Size(rect.width - linePx, rect.height - linePx),
        CornerRadius((cornerPx - half).coerceAtLeast(0f)),
        style = Stroke(linePx),
        alpha = alpha,
    )
}

/**
 * Where the sheen is [elapsedMillis] after focus landed: [NO_SHEEN] between sweeps, else 0 (the band just off the
 * item's top-left) to 1 (just off its bottom-right).
 */
internal fun sheenPhaseAt(elapsedMillis: Long): Float {
    if (elapsedMillis < SHEEN_DELAY_MILLIS) return NO_SHEEN
    val t = (elapsedMillis - SHEEN_DELAY_MILLIS) % SHEEN_PERIOD_MILLIS
    return if (t < SHEEN_SWEEP_MILLIS) t.toFloat() / SHEEN_SWEEP_MILLIS else NO_SHEEN
}

/** How long from [elapsedMillis] to the next sweep's start (asked between sweeps). */
private fun millisToNextSheen(elapsedMillis: Long): Long =
    if (elapsedMillis < SHEEN_DELAY_MILLIS) {
        SHEEN_DELAY_MILLIS - elapsedMillis
    } else {
        SHEEN_PERIOD_MILLIS - (elapsedMillis - SHEEN_DELAY_MILLIS) % SHEEN_PERIOD_MILLIS
    }

/**
 * The PS5's sheen on the focused item. [phase] is read while drawing (only the drawing that reads it redraws); it
 * runs on frames only during a sweep and waits between sweeps without asking for frames.
 */
@Stable
class FocusSheen {
    private val state = mutableFloatStateOf(NO_SHEEN)

    /** [NO_SHEEN], or how far the band is across (0 to 1). */
    val phase: Float get() = state.floatValue

    /** Sweeps from now (focus just landed) until cancelled; then no band. */
    internal suspend fun play() {
        try {
            var start = -1L
            while (true) {
                val now = withFrameNanos { it }
                if (start < 0) start = now
                val elapsed = (now - start) / 1_000_000L
                val p = sheenPhaseAt(elapsed)
                state.floatValue = p
                if (p == NO_SHEEN) delay(millisToNextSheen(elapsed))
            }
        } finally {
            state.floatValue = NO_SHEEN
        }
    }
}

/** Whether the sheen may play: not with reduced motion, nor while the screen is calm (idle, battery saver). */
@Composable
private fun sheenAllowed(): Boolean {
    val chrome = LocalChrome.current
    return !Lumen.motion.reduced && chrome.idle.ambientActive && !chrome.batterySaving
}

/** A sheen for one item that draws its own focus look: it sweeps while [focused], starting over each time it lands. */
@Composable
fun rememberFocusSheen(focused: Boolean): FocusSheen {
    val sheen = remember { FocusSheen() }
    val plays = focused && sheenAllowed()
    LaunchedEffect(sheen, plays) { if (plays) sheen.play() }
    return sheen
}

/**
 * Draws the sheen's band across [rect] (rounded by [cornerPx]) at [phase] (nothing at [NO_SHEEN]): one rounded rect
 * filled with a soft diagonal gradient, so the band is cut to the item's shape for free.
 */
fun DrawScope.drawFocusSheen(rect: Rect, cornerPx: Float, phase: Float, alpha: Float = 1f) {
    if (phase < 0f || alpha <= 0f || rect.isEmpty) return
    // the rect's extent along the band's direction (both components positive: top-left lowest, bottom-right highest)
    val lo = rect.left * SHEEN_DX + rect.top * SHEEN_DY
    val hi = rect.right * SHEEN_DX + rect.bottom * SHEEN_DY
    val band = (hi - lo) * SHEEN_BAND
    val centre = lo - band / 2f + (hi - lo + band) * LumenEasing.SineInOut.transform(phase.coerceIn(0f, 1f))
    val a = centre - band / 2f
    val b = centre + band / 2f
    val brush = Brush.linearGradient(
        colorStops = SHEEN_STOPS,
        start = Offset(SHEEN_DX * a, SHEEN_DY * a),
        end = Offset(SHEEN_DX * b, SHEEN_DY * b),
    )
    // the light also fades in as it enters and out as it leaves, so a sweep never starts or ends with a pop
    val envelope = sin(Math.PI * phase.coerceIn(0f, 1f)).toFloat()
    drawRoundRect(brush, rect.topLeft, rect.size, CornerRadius(cornerPx.coerceAtLeast(0f)), alpha = (alpha * envelope).coerceIn(0f, 1f))
}

/** The outline and sheen on this one item while [focused] (no glide). */
@Composable
fun Modifier.focusGlow(focused: Boolean, cornerRadiusSu: Float = FOCUS_GLOW_RADIUS_SU, fill: Boolean = true): Modifier {
    val style = rememberFocusGlowStyle(cornerRadiusSu)
    val sheen = rememberFocusSheen(focused)
    if (!focused) return this
    return drawWithContent {
        val rect = Rect(Offset.Zero, size)
        if (fill) drawFocusGlow(rect, style, fill = true)
        drawContent()
        drawFocusSheen(rect, style.cornerPx, sheen.phase)
        drawFocusGlow(rect, style, fill = false)
    }
}

/**
 * How the outline sits on one item. [cornerPx] (NaN: the host's corner) is at the item's laid-out size and [outsetPx]
 * is how far outside the item's edge the outline runs, on screen; a [live] item is measured while drawing, so a grow in its layer
 * grows the outline and its corner with it. [alpha] fades the outline on this item (a card opening over it); the host
 * reads it while drawing, so whatever state it reads (the item's grow, its push, a scroll in a layer) redraws the host.
 */
@Stable
class GlideLook(
    val cornerPx: Float = Float.NaN,
    val outsetPx: Float = 0f,
    val live: Boolean = false,
    val liveMillis: Int = LIVE_GLIDE_MILLIS,
    val alpha: () -> Float = { 1f },
)

private val PlainLook = GlideLook()

/**
 * One gliding outline for the items in a [glideHost]. Rects are in the host's coordinates, worked out from the live layout
 * coordinates, so a move of a layer over both (a page sliding in) cancels out.
 */
@Stable
class GlideHighlight internal constructor(private val scope: CoroutineScope, private val reduced: Boolean) {
    private var owner: Any? = null
    private var ownerLook: GlideLook = PlainLook
    private var ownerCoords: LayoutCoordinates? = null
    private var from = Rect.Zero
    private var fromCorner = Float.NaN

    /**
     * The item the glide left, and where it was then: the start rides along with it, so when the list scrolls during a
     * glide both ends move with the content (the start isn't left behind at a place on screen, which made the outline
     * run past the new item and come back: the Library grid's overshoot). [fromShift] is its last move, kept when it
     * leaves the composition.
     */
    private var fromCoords: LayoutCoordinates? = null
    private var fromAnchor = Offset.Zero
    private var fromShift = Offset.Zero

    /** The item the glide left grows on its own (live): the start is that item as it is now, shrinking back. */
    private var fromLook: GlideLook = PlainLook
    internal var target by mutableStateOf(Rect.Zero)
        private set
    /**
     * How far the glide is from [from] to [target]: plain state, set at once when focus moves, so the first frame after
     * a move draws the outline where it was (an Animatable reset in a launched coroutine let one frame draw it at the
     * new item, then jump back: the flicker of A14).
     */
    private val progressState = mutableFloatStateOf(1f)
    internal val progress: Float get() = progressState.floatValue
    internal val shown = Animatable(0f)

    /** Counts focus landing on an item or leaving the host: the sheen starts over on each. */
    internal var landings by mutableIntStateOf(0)
        private set
    private var glide: Job? = null
    private var fade: Job? = null

    /** Where and how the outline was last drawn (host coordinates), for the next glide to start from. */
    private var drawnRect = Rect.Zero
    private var drawnCorner = Float.NaN

    /** The focused item still waiting for the host's place (reported before the host was laid out). */
    private var waitingKey: Any? = null
    private var waitingCoords: LayoutCoordinates? = null
    private var waitingLook: GlideLook = PlainLook

    internal var host: LayoutCoordinates? = null
        set(value) {
            field = value
            val key = waitingKey ?: return
            val coords = waitingCoords ?: return
            rectOf(coords)?.let {
                waitingKey = null
                waitingCoords = null
                moveTo(key, it, coords, waitingLook)
            }
        }

    /** The key of the item outlined now, if any. */
    val focusedKey: Any? get() = owner

    /** Where the outline is drawn now (host coordinates). */
    internal fun current(): Rect = currentWith(Float.NaN).first

    /**
     * Where the outlined item is now (host coordinates), or null while no item is outlined. [target] is where it was when
     * it last reported; this measures it again, so it also takes in a move in a layer since (a rise). A snapshot reading it
     * runs again when the item reports or its look's alpha changes (the rise); read the list's scroll beside it.
     */
    internal fun liveTarget(): Rect? {
        if (shown.targetValue <= 0f) return null
        val laidOut = target
        ownerLook.alpha()
        return ownerCoords?.let(::rectOf) ?: laidOut
    }

    /** How far the outlined item's own edge is inside the outline (its look's outset). */
    internal val ownerOutsetPx: Float get() = ownerLook.outsetPx

    /**
     * The outline's rect, corner (NaN: [defaultCorner]) and the owner's own alpha now. Reads [target] and the owner's
     * alpha, so a host drawing it draws again when the item moves.
     */
    internal fun currentWith(defaultCorner: Float): Triple<Rect, Float, Float> {
        val laidOut = target
        val look = ownerLook
        val alpha = look.alpha()
        val coords = ownerCoords
        var rect = laidOut
        var grow = 1f
        if (look.live && coords != null) {
            rectOf(coords)?.let { live ->
                rect = live
                if (coords.size.width > 0) grow = live.width / coords.size.width
            }
        }
        val outset = look.outsetPx
        if (outset != 0f) rect = rect.inflate(outset)
        val baseCorner = if (look.cornerPx.isNaN()) defaultCorner else look.cornerPx
        val corner = if (baseCorner.isNaN()) Float.NaN else baseCorner * grow + outset
        val p = progress
        if (p >= 1f) return Triple(rect, corner, alpha)
        val startCorner = if (fromCorner.isNaN()) corner else fromCorner
        val lerpCorner = if (corner.isNaN() || startCorner.isNaN()) corner else startCorner + (corner - startCorner) * p
        return Triple(lerp(liveFrom(), rect, p), lerpCorner, alpha)
    }

    /** The glide's start, moved as far as the item it left has moved (scrolled) since. */
    private fun liveFrom(): Rect {
        val c = fromCoords ?: return from
        // an item that grows in its layer (and the row it's in scrolls): the start follows it as it shrinks and moves
        if (fromLook.live) rectOf(c)?.let { return it.inflate(fromLook.outsetPx) }
        rectOf(c)?.let { fromShift = it.topLeft - fromAnchor }
        return from.translate(fromShift)
    }

    internal fun drawn(rect: Rect, corner: Float) {
        drawnRect = rect
        drawnCorner = corner
    }

    private fun rectOf(coords: LayoutCoordinates): Rect? {
        val h = host ?: return null
        if (!h.isAttached || !coords.isAttached) return null
        return h.localBoundingBoxOf(coords, clipBounds = false)
    }

    internal fun report(key: Any, coords: LayoutCoordinates, look: GlideLook = PlainLook) {
        val rect = rectOf(coords)
        if (rect == null) {
            waitingKey = key
            waitingCoords = coords
            waitingLook = look
            return
        }
        if (waitingKey == key) {
            waitingKey = null
            waitingCoords = null
        }
        moveTo(key, rect, coords, look)
    }

    private fun moveTo(key: Any, rect: Rect, coords: LayoutCoordinates, look: GlideLook) {
        if (key == owner) {
            ownerCoords = coords
            ownerLook = look
            target = rect
            return
        }
        val previousCoords = ownerCoords
        val previousLook = ownerLook
        val wasShown = shown.value > 0f || shown.targetValue > 0f
        val glides = wasShown && !reduced && !drawnRect.isEmpty
        owner = key
        ownerCoords = coords
        ownerLook = look
        target = rect
        from = if (glides) drawnRect else rect
        val left = if (glides) previousCoords?.let { c -> rectOf(c)?.let { c to it.topLeft } } else null
        fromCoords = left?.first
        fromAnchor = left?.second ?: Offset.Zero
        fromShift = Offset.Zero
        fromLook = if (left != null) previousLook else PlainLook
        fromCorner = if (glides) drawnCorner else Float.NaN
        landings++
        fade?.cancel()
        glide?.cancel()
        glide = null
        if (reduced) {
            progressState.floatValue = 1f
            fade = scope.launch { shown.snapTo(1f) }
            return
        }
        fade = scope.launch { shown.animateTo(1f, tween(GLIDE_FADE_MILLIS)) }
        if (!glides || from == rect) {
            progressState.floatValue = 1f
            return
        }
        // set now, not in the coroutine: the next frame must draw the outline where it was, never at the new item
        progressState.floatValue = 0f
        val live = look.live && fromLook.live
        val millis = if (live) look.liveMillis else GLIDE_MILLIS
        val curve = if (live) LiveGlideCurve else GlideCurve
        glide = scope.launch {
            var start = -1L
            while (true) {
                val now = withFrameNanos { it }
                // the first frame already moves a frame's worth, so the outline never holds still for a frame
                if (start < 0) start = now - FRAME_NANOS
                val t = ((now - start) / 1_000_000f / millis).coerceAtMost(1f)
                progressState.floatValue = curve.transform(t)
                if (t >= 1f) break
            }
        }
    }

    /**
     * [key] lost the focus: the outline fades unless another item takes it within [RELEASE_GRACE_FRAMES] frames (a row
     * a lazy list composes and scrolls in can take a few frames to report).
     */
    internal fun release(key: Any) {
        if (waitingKey == key) {
            waitingKey = null
            waitingCoords = null
        }
        if (key != owner) return
        owner = null
        landings++
        fade?.cancel()
        fade = scope.launch {
            repeat(RELEASE_GRACE_FRAMES) { withFrameNanos { } }
            if (owner != null) return@launch
            if (reduced) shown.snapTo(0f) else shown.animateTo(0f, tween(GLIDE_FADE_MILLIS))
        }
    }
}

/** Frames the outline waits for another item after its item loses the focus, before fading. */
private const val RELEASE_GRACE_FRAMES = 6

@Composable
fun rememberGlideHighlight(): GlideHighlight {
    val scope = rememberCoroutineScope()
    val reduced = Lumen.motion.reduced
    return remember(scope, reduced) { GlideHighlight(scope, reduced) }
}

/**
 * Draws [glide]'s outline: the fill under this layout's content (unless not [fill]: art tiles), the sheen and line over
 * it. Put it outside any clipping list so an outline standing off its item isn't cut off. A host that is itself a
 * viewport the player scrolls by touch passes [clipToBounds], so an item scrolled out under a header takes its outline
 * with it.
 */
@Composable
fun Modifier.glideHost(
    glide: GlideHighlight,
    cornerRadiusSu: Float = FOCUS_GLOW_RADIUS_SU,
    fill: Boolean = true,
    clipToBounds: Boolean = false,
): Modifier {
    val style = rememberFocusGlowStyle(cornerRadiusSu)
    val sheen = remember(glide) { FocusSheen() }
    val sheenOn = sheenAllowed()
    LaunchedEffect(glide, sheen, sheenOn) {
        if (!sheenOn) return@LaunchedEffect
        // each landing starts the sweeps over (a held D-pad cancels them before the first): no sweep mid-glide
        snapshotFlow { glide.landings }.collectLatest { if (glide.focusedKey != null) sheen.play() }
    }
    return onGloballyPositioned { glide.host = it }
        .drawWithContent {
            val shown = glide.shown.value
            if (shown <= 0f) {
                drawContent()
                return@drawWithContent
            }
            val (rect, corner, own) = glide.currentWith(style.cornerPx)
            glide.drawn(rect, corner)
            val alpha = shown * own.coerceIn(0f, 1f)
            if (fill) clippedIf(clipToBounds) { drawFocusGlow(rect, style, alpha, fill = true, cornerPx = corner) }
            drawContent()
            clippedIf(clipToBounds) {
                val phase = sheen.phase
                if (phase >= 0f) {
                    // inside the item itself, not the outline standing off it
                    val outset = glide.ownerOutsetPx
                    drawFocusSheen(rect.deflate(outset), corner - outset, phase, alpha)
                }
                drawFocusGlow(rect, style, alpha, fill = false, cornerPx = corner)
            }
        }
}

private inline fun DrawScope.clippedIf(clip: Boolean, block: DrawScope.() -> Unit) {
    if (clip) clipRect(0f, 0f, size.width, size.height) { block() } else block()
}

/** Marks an item that reports to a gliding outline (tests look for it). */
val GlideTargetKey = SemanticsPropertyKey<Any>("GlideTarget")

/**
 * Reports this item's bounds to [glide] while [focused]; [key] tells items apart. [look] sets its corner and offset, and
 * makes it live (measured while drawing) for an item that grows or moves in a layer; then put this inside that layer.
 */
@Composable
fun Modifier.glideTarget(glide: GlideHighlight, key: Any, focused: Boolean, look: GlideLook? = null): Modifier {
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val isFocused by rememberUpdatedState(focused)
    val currentLook by rememberUpdatedState(look ?: PlainLook)
    LaunchedEffect(glide, key, focused) {
        if (focused) coords[0]?.let { glide.report(key, it, currentLook) } else glide.release(key)
    }
    DisposableEffect(glide, key) { onDispose { glide.release(key) } }
    return semantics { this[GlideTargetKey] = key }
        .onGloballyPositioned {
            coords[0] = it
            if (isFocused) glide.report(key, it, currentLook)
        }
}
