package dev.odinportal.lumen.home.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.SideEffect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.odinportal.lumen.home.input.ControllerMap
import dev.odinportal.lumen.home.theme.LumenEasing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BatteryInfo
import dev.odinportal.lumen.home.shell.WifiSignal
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.IdleState
import dev.odinportal.lumen.home.shell.ScreenFocus
import dev.odinportal.lumen.home.shell.lumenFocusable
import dev.odinportal.lumen.home.shell.tapAction
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenFocus
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su

@Immutable
data class ChromeState(
    val idle: IdleState = IdleState(),
    val swapConfirmBack: Boolean = false,
    val batterySaving: Boolean = false,
    /** The percentage inside the top bar's battery (Settings > Look > Battery percentage). */
    val batteryPercent: Boolean = true,
    /** Settings > Top bar > Clock and Battery. */
    val clock: Boolean = true,
    val battery: Boolean = true,
)

val LocalChrome = compositionLocalOf { ChromeState() }

/**
 * Extra room at the left of the top bar and the button guide, in px, for a screen with something of its own along the
 * left edge (Art Book's spine: the battery and the guide sat on it, user 2026-12-07). 0 everywhere else.
 */
object ChromeInsets {
    var topStartPx by mutableFloatStateOf(0f)
    var bottomStartPx by mutableFloatStateOf(0f)
}
val LocalBattery = compositionLocalOf<State<BatteryInfo?>?> { null }
val LocalClockText = compositionLocalOf<State<String>?> { null }

private val OrbitPath = listOf(
    IntOffset(0, 0), IntOffset(1, 0), IntOffset(2, 1), IntOffset(2, 2), IntOffset(1, 3),
    IntOffset(0, 2), IntOffset(-1, 2), IntOffset(-2, 1), IntOffset(-3, 0), IntOffset(-2, -1),
    IntOffset(-1, -2), IntOffset(0, -3), IntOffset(1, -2), IntOffset(2, -1),
)

fun orbitOffset(step: Int): IntOffset = OrbitPath[Math.floorMod(step, OrbitPath.size)]

/** Static chrome layer: pixel orbit (±3 px, whole pixels, no relayout). */
fun Modifier.orbit(step: Int): Modifier = this.offset { orbitOffset(step) }

@Composable
fun LText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
    wholeWords: Boolean = false,
) {
    val resolved = when {
        color != Color.Unspecified && textAlign != null -> style.copy(color = color, textAlign = textAlign)
        color != Color.Unspecified -> style.copy(color = color)
        textAlign != null -> style.copy(textAlign = textAlign)
        else -> style
    }
    // a word too long for the line is otherwise split across two ("RetroAchieveme / nts", QA 2026-12-05)
    val autoSize = if (wholeWords && maxLines > 1 && resolved.fontSize.isSp) {
        remember(resolved.fontSize) { WholeWordsAutoSize(resolved.fontSize.value) }
    } else {
        null
    }
    BasicText(text = text, style = resolved, modifier = modifier, maxLines = maxLines, overflow = TextOverflow.Ellipsis, autoSize = autoSize)
}

/**
 * The style's size, stepped down (to [MIN_SCALE] of it) until no line of the text ends inside a word and none is cut
 * short; a word too long even then still shows at the smallest size.
 */
internal class WholeWordsAutoSize(private val maxSp: Float) : androidx.compose.foundation.text.TextAutoSize {
    override fun androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope.getFontSize(
        constraints: androidx.compose.ui.unit.Constraints,
        text: androidx.compose.ui.text.AnnotatedString,
    ): androidx.compose.ui.unit.TextUnit {
        var size = maxSp
        val min = maxSp * MIN_SCALE
        while (size > min) {
            val result = performLayout(constraints, text, size.sp)
            if (wholeWords(result, text.text)) return size.sp
            size -= STEP_SP
        }
        return min.sp
    }

    override fun equals(other: Any?): Boolean = other is WholeWordsAutoSize && other.maxSp == maxSp

    override fun hashCode(): Int = maxSp.hashCode()

    companion object {
        const val MIN_SCALE = 0.7f
        const val STEP_SP = 0.5f

        /** No line ends between two letters or digits of a word, and nothing is cut short. */
        fun wholeWords(result: androidx.compose.ui.text.TextLayoutResult, text: String): Boolean {
            if (result.hasVisualOverflow || result.isLineEllipsized(result.lineCount - 1)) return false
            return (0 until result.lineCount - 1).none { line ->
                val end = result.getLineEnd(line)
                end in 1 until text.length && text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit()
            }
        }
    }
}

/** [LText] for text with styled spans (a bold count and a dim total, say). */
@Composable
fun LText(
    text: androidx.compose.ui.text.AnnotatedString,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    BasicText(text = text, style = style, modifier = modifier, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

/**
 * A button, after the PS5's (user, 2026-12-07): translucent glass at rest, solid ink with dark text when focused; pill-shaped,
 * no outline, no button letter inside (the hint bar shows the buttons).
 */
/** A pill's label, trimmed to its glyph box so it sits dead-centre between the pill's top and bottom edges. */
private fun TextStyle.pillCentered(): TextStyle = copy(
    lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
        androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
        androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
    ),
    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
)

@Composable
fun ActionPill(
    label: String,
    focus: ScreenFocus,
    key: String,
    onActivate: () -> Unit,
    modifier: Modifier = Modifier,
    minWidthSu: Float = LumenSpacing.PILL_MIN_WIDTH,
    heightSu: Float = LumenSpacing.PILL_HEIGHT,
    leading: (@Composable (Color) -> Unit)? = null,
    paddingSu: Float = 36f,
) {
    val colors = Lumen.colors
    val shapes = Lumen.shapes
    val motion = Lumen.motion
    val scale = Lumen.scale
    var focused by remember { mutableStateOf(false) }
    val progress by animateFloatAsState(if (focused) 1f else 0f, motion.focusSpec(), label = "pill")
    val fill = buttonFill(colors, progress)
    val textColor = buttonText(colors, progress)
    Box(
        modifier
            // The focused pill grows 6 % from its centre; it also takes that room in the row, so the gaps either side stay even.
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val grow = ((LumenFocus.action.scale - 1f) * progress * placeable.width / 2f).roundToInt()
                layout(placeable.width + grow * 2, placeable.height) { placeable.place(grow, 0) }
            }
            .graphicsLayer {
                val s = 1f + (LumenFocus.action.scale - 1f) * progress
                scaleX = s
                scaleY = s
            }
            .lumenDropShadow(shapes.pill, Shadow(radius = scale.dp(BUTTON_SHADOW_SU), color = Color.Black, alpha = BUTTON_SHADOW_ALPHA)) {
                progress
            }
            .height(heightSu.su)
            .widthIn(min = minWidthSu.su)
            .background(fill, shapes.pill)
            .lumenFocusable(focus, key, onActivate, onFocusChanged = { focused = it })
            .padding(horizontal = paddingSu.su),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LumenSpacing.S10.su)) {
            leading?.invoke(textColor)
            if (label.isNotEmpty()) LText(label, Lumen.typography.body.pillCentered(), color = textColor)
        }
    }
}

fun lerpColor(from: Color, to: Color, t: Float): Color = androidx.compose.ui.graphics.lerp(from, to, t.coerceIn(0f, 1f))

/** A button's fill, [progress] 0 (at rest: translucent ink) to 1 (focused: solid ink). */
fun buttonFill(colors: dev.odinportal.lumen.home.theme.LumenColors, progress: Float): Color =
    lerpColor(colors.inkAt(BUTTON_GLASS_ALPHA), colors.ink, progress)

/** A button's label: ink at rest, the scrim's dark on the focused ink fill. */
fun buttonText(colors: dev.odinportal.lumen.home.theme.LumenColors, progress: Float): Color =
    lerpColor(colors.ink, colors.scrim.copy(alpha = 1f), progress)

internal const val BUTTON_GLASS_ALPHA = 0.16f
private const val BUTTON_SHADOW_SU = 18f
private const val BUTTON_SHADOW_ALPHA = 0.35f

/** [logo] stands in for [value] when given (a source's logo); [value] stays its spoken name. [leading] goes before [value]. */
@Immutable
data class Stat(
    val caption: String,
    val value: String,
    val logo: (@Composable () -> Unit)? = null,
    val leading: (@Composable () -> Unit)? = null,
)

/** A stat value's line: bodyStrong (21 su) at its 1.33 line height, a little taller for a logo. */
private const val STAT_VALUE_HEIGHT_SU = 30f

/**
 * Stats side by side, a divider between each, every value centred under its caption. With [stackWhenNarrow], stats that
 * don't fit side by side (a narrow column: Game options' 300-su cover cut "LAST PLAYED" and "Today" to "LAST PL…" and
 * "Tod…", QA 2026-12-05) go one under the other instead, whole.
 */
@Composable
fun StatRow(stats: List<Stat>, modifier: Modifier = Modifier, stackWhenNarrow: Boolean = false) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val gapPx = Lumen.scale.px(LumenSpacing.S26).roundToInt()
    val stackGapPx = Lumen.scale.px(LumenSpacing.S14).roundToInt()
    Layout(
        content = {
            stats.forEachIndexed { index, stat ->
                if (index > 0) {
                    Box(Modifier.width(Lumen.strokes.divider).height(40.su).background(colors.ink25))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LText(stat.caption.uppercase(), type.microCaps)
                    Spacer(Modifier.height(LumenSpacing.S2.su))
                    val logo = stat.logo
                    if (logo != null) {
                        Box(Modifier.height(STAT_VALUE_HEIGHT_SU.su).semantics { contentDescription = "${stat.caption} ${stat.value}" }, contentAlignment = Alignment.Center) {
                            logo()
                        }
                    } else {
                        val leading = stat.leading
                        if (leading != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                leading()
                                LText(stat.value, type.bodyStrong)
                            }
                        } else {
                            LText(stat.value, type.bodyStrong)
                        }
                    }
                }
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        if (measurables.isEmpty()) return@Layout layout(0, 0) {}
        // stats at the even indices, the dividers between them at the odd ones
        val natural = measurables.withIndex().sumOf { (i, m) -> m.maxIntrinsicWidth(constraints.maxHeight) + if (i % 2 == 1) 2 * gapPx else 0 }
        val stacked = stackWhenNarrow && constraints.hasBoundedWidth && natural > constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        if (stacked) {
            val placeables = measurables.filterIndexed { i, _ -> i % 2 == 0 }.map { it.measure(loose) }
            val width = placeables.maxOf { it.width }.coerceIn(constraints.minWidth, constraints.maxWidth)
            val height = placeables.sumOf { it.height } + stackGapPx * (placeables.size - 1)
            layout(width, height) {
                var y = 0
                placeables.forEach {
                    it.place((width - it.width) / 2, y)
                    y += it.height + stackGapPx
                }
            }
        } else {
            var room = constraints.maxWidth
            val placeables = measurables.mapIndexed { i, m ->
                val pad = if (i % 2 == 1) 2 * gapPx else 0
                m.measure(loose.copy(maxWidth = (room - pad).coerceAtLeast(0))).also { room = (room - it.width - pad).coerceAtLeast(0) }
            }
            val width = placeables.withIndex().sumOf { (i, p) -> p.width + if (i % 2 == 1) 2 * gapPx else 0 }.coerceIn(constraints.minWidth, constraints.maxWidth)
            val height = placeables.maxOf { it.height }
            layout(width, height) {
                var x = 0
                placeables.forEachIndexed { i, p ->
                    if (i % 2 == 1) x += gapPx
                    p.place(x, (height - p.height) / 2)
                    x += p.width + if (i % 2 == 1) gapPx else 0
                }
            }
        }
    }
}

@Composable
fun HintItem(action: InputAction, label: String, swapConfirmBack: Boolean, hold: String? = null) {
    // a tap is the button, a long press holding it ("Hold: Search")
    Row(Modifier.testTag(hintTag(action)).tapAction(action, hold = hold != null), verticalAlignment = Alignment.CenterVertically) {
        ButtonGlyph(action, swapConfirmBack)
        Spacer(Modifier.width(LumenSpacing.S10.su))
        if (hold == null && label in PLAY_LABELS) {
            // Play / Install / Resume keep the widest one's room, so the guide doesn't jump as a held direction runs
            // over installed and not-installed games (user 2026-12-07)
            Box(contentAlignment = Alignment.CenterStart) {
                PLAY_LABELS.forEach { LText(it, Lumen.typography.label, Modifier.graphicsLayer { alpha = 0f }.clearAndSetSemantics {}) }
                LText(label, Lumen.typography.label)
            }
        } else if (hold == null) {
            LText(label, Lumen.typography.label)
        } else {
            // Selene's HomeHints.Hold / HintHold: what holding the button does, 13 su at 60 % under the label
            Column {
                LText(label, Lumen.typography.label)
                LText(hold, Lumen.typography.label.copy(fontSize = Lumen.scale.sp(HINT_HOLD_SU), color = Lumen.colors.ink60))
            }
        }
    }
}

private const val HINT_HOLD_SU = 13f

/** The A button's labels on a game, which change as focus moves. */
private val PLAY_LABELS = listOf("Play", "Install", "Resume")

/** A hint's test tag: the hint bar shows each button at most once. */
fun hintTag(action: InputAction): String = "hint:${action.name}"

/**
 * How wide the hint bar's left and right groups are, in px, for a notice to sit in the free middle of the bar: the one
 * strip of the screen no list or focusable row ever uses (QA 2026-12-05).
 */
@Stable
class HintExtents {
    var leftPx by mutableIntStateOf(0)
    var rightPx by mutableIntStateOf(0)
}

/** Bottom hint bar (104 su, side margins 64). Auto-hides with the idle timer; orbit layer. [extents] learns its groups' widths. */
@Composable
fun HintBar(hintSet: HintSet?, modifier: Modifier = Modifier, extents: HintExtents? = null) {
    val chrome = LocalChrome.current
    val motion = Lumen.motion
    val visible = chrome.idle.hintsVisible && hintSet != null
    val alpha = animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = motion.fade(if (visible) motion.hintShow else motion.hintHide),
        label = "hints",
    )
    // (the fade is read in the layer only: the bar isn't recomposed on every frame of it)
    val drawn by remember { derivedStateOf { alpha.value > 0f } }
    // a screen without hints frees the whole bar; hints faded out at idle keep their room (they come back on input)
    if (hintSet == null && extents != null) SideEffect { extents.leftPx = 0; extents.rightPx = 0 }
    if (!drawn || hintSet == null) return
    val insetBottom by animateFloatAsState(ChromeInsets.bottomStartPx, motion.tween(motion.focus), label = "hintInset")
    Row(
        modifier
            .fillMaxWidth()
            .height(LumenSpacing.HINT_BAR_FULL.su)
            .orbit(chrome.idle.orbitStep)
            .graphicsLayer { this.alpha = alpha.value }
            .padding(horizontal = LumenSpacing.CHROME_MARGIN.su)
            .padding(start = with(LocalDensity.current) { insetBottom.toDp() }),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // the groups with their "Hold: …" lines; where those don't fit beside each other (a narrow panel), without them
        // (the buttons still hold as before), so no label is squeezed to nothing (QA 2026-12-07)
        val gapPx = Lumen.scale.px(LumenSpacing.S34)
        SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            fun group(slot: String, hints: List<Hint>, holds: Boolean) = subcompose(slot) {
                Row(horizontalArrangement = Arrangement.spacedBy(LumenSpacing.S34.su), verticalAlignment = Alignment.CenterVertically) {
                    hints.forEach { HintItem(it.action, it.label, chrome.swapConfirmBack, it.hold.takeIf { holds }) }
                }
            }.first().measure(loose)
            var left = group("left", hintSet.left, holds = true)
            var right = group("right", hintSet.right, holds = true)
            val hasHolds = (hintSet.left + hintSet.right).any { it.hold != null }
            if (hasHolds && left.width + gapPx + right.width > constraints.maxWidth) {
                left = group("left-compact", hintSet.left, holds = false)
                right = group("right-compact", hintSet.right, holds = false)
            }
            extents?.let {
                if (it.leftPx != left.width) it.leftPx = left.width
                if (it.rightPx != right.width) it.rightPx = right.width
            }
            val height = maxOf(left.height, right.height).coerceIn(constraints.minHeight, constraints.maxHeight)
            layout(constraints.maxWidth, height) {
                left.place(0, (height - left.height) / 2)
                right.place(constraints.maxWidth - right.width, (height - right.height) / 2)
            }
        }
    }
}

const val TOP_BAR_BATTERY_TAG = "top_bar_battery"
const val TOP_BAR_WIFI_TAG = "top_bar_wifi"

/**
 * Top bar (110 su): battery left, the clock right in the same type (each can be turned off in Settings), [center] centred
 * on the screen (or in the free space when it would collide), [beforeClock] (the signed-in profile's avatar) just left of
 * the clock. Orbit layer, dims at idle-calm.
 */
@Composable
fun TopBar(modifier: Modifier = Modifier, wifiSignal: WifiSignal? = null, beforeClock: @Composable () -> Unit = {}, center: @Composable () -> Unit = {}) {
    val chrome = LocalChrome.current
    val motion = Lumen.motion
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val dim by animateFloatAsState(if (chrome.idle.chromeDimmed) 0.6f else 1f, motion.fade(motion.shade), label = "topbar")
    val gapPx = scale.px(LumenSpacing.S22).roundToInt()
    val insetTop by animateFloatAsState(ChromeInsets.topStartPx, motion.tween(motion.focus), label = "topInset")
    Layout(
        content = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val battery = if (chrome.idle.screenDimmed || !chrome.battery) null else LocalBattery.current?.value
                if (battery != null) {
                    // iOS 27's battery: a solid pill, its level inside; green charging, yellow on battery saver, red when low
                    PillBattery(battery.levelPercent, battery.charging, chrome.batterySaving, showPercent = chrome.batteryPercent, Modifier.testTag(TOP_BAR_BATTERY_TAG), plugged = battery.plugged, passthrough = battery.passthrough)
                }
                if (wifiSignal != null && !chrome.idle.screenDimmed) {
                    if (battery != null) Spacer(Modifier.width(6.su))
                    WifiSignalIcon(wifiSignal, colors.ink90)
                }
            }
            Box { center() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                beforeClock()
                val clock = if (chrome.idle.screenDimmed || !chrome.clock) null else LocalClockText.current
                // the battery's bold rounded digits, a little larger (user, 2026-12-09: the clock read smaller than the battery's number)
                if (clock != null) LText(clock.value, batteryTextStyle(Lumen.scale.sp(CLOCK_SP)), color = colors.ink90)
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .height(LumenSpacing.TOP_BAR_HEIGHT.su)
            .orbit(chrome.idle.orbitStep)
            .graphicsLayer { alpha = dim }
            .padding(horizontal = LumenSpacing.CHROME_MARGIN.su)
            .padding(start = with(LocalDensity.current) { insetTop.toDp() }),
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val left = measurables[0].measure(loose)
        val right = measurables[2].measure(loose)
        val width = constraints.maxWidth
        val leftEdge = if (left.width > 0) left.width + gapPx else 0
        val rightEdge = width - right.width - gapPx
        val center = measurables[1].measure(loose.copy(maxWidth = (rightEdge - leftEdge).coerceAtLeast(0)))
        val ideal = (width - center.width) / 2
        val centerX = ideal.coerceAtMost(rightEdge - center.width).coerceAtLeast(leftEdge)
        val height = constraints.maxHeight
        layout(width, height) {
            left.place(0, (height - left.height) / 2)
            center.place(centerX, (height - center.height) / 2)
            right.place(width - right.width, (height - right.height) / 2)
        }
    }
}

@Composable
private fun WifiSignalIcon(signal: WifiSignal, color: Color) {
    val level = signal.level?.coerceIn(0, signal.maxLevel.coerceAtLeast(0))
    val litArcs = if (level != null && signal.maxLevel > 0) (level * 4f / signal.maxLevel).roundToInt() else 0
    val description = if (level == null) "Wi-Fi connected" else "Wi-Fi signal $level of ${signal.maxLevel}"
    Canvas(Modifier.size(30.su).testTag(TOP_BAR_WIFI_TAG).semantics { contentDescription = description }) {
        val center = Offset(size.width / 2f, size.height * 0.79f)
        val stroke = size.width * 0.07f
        drawCircle(if (level == null) color.copy(alpha = 0.35f) else color, stroke / 2f, center)
        for (arc in 1..4) {
            val radius = size.width * (0.10f + arc * 0.10f)
            drawArc(
                color = if (arc <= litArcs) color else color.copy(alpha = 0.25f),
                startAngle = 220f,
                sweepAngle = 100f,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2f, radius * 2f),
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
fun SwitchVisual(on: Boolean, modifier: Modifier = Modifier) {
    val colors = Lumen.colors
    val motion = Lumen.motion
    val travelPx = Lumen.scale.px(26f)
    val progress by animateFloatAsState(if (on) 1f else 0f, motion.tween(motion.press), label = "switch")
    Box(
        modifier
            .size(56.su, 30.su)
            .background(lerpColor(colors.inkAt(0.2f), colors.accent, progress), Lumen.shapes.switchTrack)
            .padding(horizontal = 4.su),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset { IntOffset((progress * travelPx).roundToInt(), 0) }
                .size(22.su)
                .background(Color.White, Lumen.shapes.circle),
        )
    }
}

@Composable
fun StatusChip(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .background(color.copy(alpha = 0.16f), Lumen.shapes.chip)
            .border(Lumen.strokes.hairline, color.copy(alpha = 0.45f), Lumen.shapes.chip)
            .padding(horizontal = LumenSpacing.S12.su, vertical = LumenSpacing.S4.su),
    ) {
        LText(text, Lumen.typography.chip, color = color)
    }
}

/**
 * Selene's "now playing" chip (`Main.xaml` under the logo): a pulsing green dot and NOW PLAYING, on light glass with an
 * ink-25 edge. Selene's "Continue where you left off" after it is left out (it restates the chip; AGENTS.md §1a).
 */
@Composable
fun NowPlayingChip(modifier: Modifier = Modifier) {
    val colors = Lumen.colors
    val playingColor = colors.fixed.nowPlaying
    val type = Lumen.typography
    val scale = Lumen.scale
    val motion = Lumen.motion
    // the ring grows and fades from the dot every 1.4 s (CubicOut), at the ambient rate; it rests hidden once calm
    // (45 s without input), with reduced motion or the battery saver, so a resting home draws nothing
    var ring by remember { mutableFloatStateOf(1f) }
    val pulsing = LocalChrome.current.idle.ambientActive && !motion.reduced
    LaunchedEffect(pulsing) {
        if (!pulsing) {
            ring = 1f
            return@LaunchedEffect
        }
        ambientFrames(motion) { t -> ring = LumenEasing.CubicOut.transform((t % NOW_PLAYING_PULSE_MS) / NOW_PLAYING_PULSE_MS.toFloat()) }
    }
    val shape = Lumen.shapes.chip
    Row(
        modifier
            .background(colors.glass45, shape)
            .border(scale.strokeDp(1f), colors.ink25, shape)
            .padding(start = 12.su, end = 18.su, top = 6.su, bottom = 7.su),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.su), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(20.su)
                    .graphicsLayer {
                        val grow = 0.5f + 0.5f * ring
                        scaleX = grow
                        scaleY = grow
                        alpha = 0.45f * (1f - ring)
                    }
                    .background(playingColor, Lumen.shapes.circle),
            )
            Box(Modifier.size(9.su).background(playingColor, Lumen.shapes.circle))
        }
        Spacer(Modifier.width(9.su))
        LText("NOW PLAYING", type.badge.copy(fontSize = scale.sp(14f)), color = playingColor)
    }
}

private const val NOW_PLAYING_PULSE_MS = 1_400L

/**
 * A button in a page ([ActionPill]'s look without its focus handling): [main] is the focused one, solid ink with dark
 * text; the others translucent. A tap is [button]. With [glyph] the button's letter goes inside, for a screen whose hint
 * bar doesn't show it.
 */
@Composable
fun SeleneActionPill(
    button: InputAction,
    label: String,
    main: Boolean,
    modifier: Modifier = Modifier,
    onTap: (() -> Unit)? = null,
    glyph: Boolean = false,
) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val swap = LocalChrome.current.swapConfirmBack
    val shape = Lumen.shapes.pill
    val progress = if (main) 1f else 0f
    val textColor = buttonText(colors, progress)
    Row(
        modifier
            // a tap is the button the pill stands for
            .tapAction(button, onTap = onTap)
            .background(buttonFill(colors, progress), shape)
            .semantics { selected = main }
            .padding(start = if (glyph) 6.su else 24.su, top = 7.su, end = 24.su, bottom = 7.su)
            .heightIn(min = 34.su),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph) {
            val letter = when (button) {
                InputAction.CONFIRM -> ControllerMap.confirmButton(swap).letter
                InputAction.BACK -> ControllerMap.backButton(swap).letter
                InputAction.INFO -> "X"
                InputAction.ALT -> "Y"
                else -> "•"
            }
            Box(Modifier.size(26.su).background(textColor, Lumen.shapes.circle), contentAlignment = Alignment.Center) {
                LText(letter, type.keyLetter, color = buttonText(colors, 1f - progress))
            }
            Spacer(Modifier.width(10.su))
        }
        LText(label, type.chip.pillCentered(), color = textColor)
    }
}

/**
 * The running-game affordance for the non-Spotlight layouts (user, 2026-12-08: parity with Spotlight's pills): the
 * Now Playing chip over a Resume (A, primary) and Close game (X) pill. Not focusable — the layout's tile/cover/panel
 * keeps focus; the pills stand for the same buttons the hint bar shows, so A resumes and X closes the focused running
 * game. [onResume] launches (resumes) it, [onClose] closes it.
 */
@Composable
fun RunningGameActions(
    onResume: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** True for a short info area (the Library grid's header): the chip and pills sit on one row instead of stacked. */
    horizontal: Boolean = false,
    /** Given (with [resumeKey]/[closeKey]) the pills become D-pad focusable, so Up lands on them (Shelf, Library grid). */
    focus: ScreenFocus? = null,
    resumeKey: String? = null,
    closeKey: String? = null,
    /** Manual-focus layouts (Art Book): which pill reads as focused — 0 Resume, 1 Close, -1 none (Resume shown primary). */
    highlight: Int = -1,
) {
    val pills = @Composable {
        if (focus != null && resumeKey != null && closeKey != null) {
            ActionPill("Resume", focus, resumeKey, onResume, minWidthSu = 0f, heightSu = 44f, paddingSu = 28f)
            ActionPill("Close game", focus, closeKey, onClose, minWidthSu = 0f, heightSu = 44f, paddingSu = 28f)
        } else {
            // Art Book: a pill reads as selected only once focus is on it (highlight 0 / 1), not while the card is focused (-1)
            SeleneActionPill(InputAction.CONFIRM, "Resume", main = highlight == 0, onTap = onResume)
            SeleneActionPill(InputAction.INFO, "Close game", main = highlight == 1, onTap = onClose)
        }
    }
    if (horizontal) {
        Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LumenSpacing.S12.su)) {
            NowPlayingChip()
            pills()
        }
    } else {
        Column(modifier) {
            NowPlayingChip()
            Spacer(Modifier.height(LumenSpacing.S14.su))
            Row(horizontalArrangement = Arrangement.spacedBy(LumenSpacing.S12.su)) { pills() }
        }
    }
}

/** The top bar clock's size: the battery's digits are 21. */
internal const val CLOCK_SP = 24f
