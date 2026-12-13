package dev.odinportal.lumen.home.ui

import androidx.compose.ui.unit.em
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import dev.odinportal.lumen.home.input.ControllerMap
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.su

/**
 * Controller glyph drawn by Lumen (DESIGN_SYSTEM §18), all in one glass look (user 2026-12-07: the shoulder badges didn't
 * match the face buttons): a translucent disc, or a pill as tall for the wider ones (shoulders, Left / Right), with a faint
 * edge and the letter or icon in ink.
 */
@Composable
fun ButtonGlyph(action: InputAction, swapConfirmBack: Boolean, modifier: Modifier = Modifier) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val ink = colors.ink
    when (action) {
        InputAction.PREV_TAB, InputAction.NEXT_TAB, InputAction.PREV_FILTER, InputAction.NEXT_FILTER -> GlassGlyph(modifier, pill = true) {
            val label = when (action) {
                InputAction.PREV_TAB -> "L1"
                InputAction.NEXT_TAB -> "R1"
                InputAction.PREV_FILTER -> "L2"
                else -> "R2"
            }
            InkCentredText(label, type.microCapsBold.copy(color = ink), Modifier.matchParentSize())
        }
        InputAction.LEFT, InputAction.RIGHT -> GlassGlyph(modifier, pill = true) {
            Canvas(Modifier.size(24.su, 9.su)) { drawLeftRight(size, ink) }
        }
        InputAction.UP, InputAction.DOWN -> GlassGlyph(modifier) {
            Canvas(Modifier.size(18.su, 7.su).graphicsLayer { rotationZ = 90f }) { drawLeftRight(size, ink) }
        }
        InputAction.LEFT_STICK_PRESS -> GlassGlyph(modifier) {
            InkCentredText("LS", type.microCapsBold.copy(color = ink), Modifier.matchParentSize())
        }
        InputAction.OPTIONS -> GlassGlyph(modifier) { Canvas(Modifier.size(15.su)) { drawViewIcon(size, ink) } }
        InputAction.MENU -> GlassGlyph(modifier) { Canvas(Modifier.size(15.su)) { drawMenuIcon(size, ink) } }
        else -> {
            val letter = when (action) {
                InputAction.CONFIRM -> ControllerMap.confirmButton(swapConfirmBack).letter
                InputAction.BACK -> ControllerMap.backButton(swapConfirmBack).letter
                InputAction.INFO -> "X"
                InputAction.ALT -> "Y"
                else -> "+"
            }
            GlassGlyph(modifier) { InkCentredText(letter, type.keyLetter.copy(color = ink), Modifier.matchParentSize()) }
        }
    }
}

/** The glass behind every glyph: [GLYPH_SU] tall, a disc or ([pill]) a pill. */
@Composable
private fun GlassGlyph(modifier: Modifier, pill: Boolean = false, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    val colors = Lumen.colors
    val shape = Lumen.shapes.circle
    Box(
        modifier
            .size(if (pill) GLYPH_PILL_SU.su else GLYPH_SU.su, GLYPH_SU.su)
            .background(colors.inkAt(0.16f), shape)
            .border(Lumen.strokes.hairline, colors.inkAt(0.22f), shape),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

private const val GLYPH_SU = 30f
private const val GLYPH_PILL_SU = 44f

/** [text] centred in its box by its ink (the letters' drawn outline), not by the font's line box. */
@Composable
private fun InkCentredText(text: String, style: TextStyle, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val layout = remember(text, style, measurer) { measurer.measure(text, style) }
    val ink = remember(layout) { layout.getPathForRange(0, text.length).getBounds() }
    Canvas(modifier) {
        drawText(layout, topLeft = Offset(size.width / 2f - ink.center.x, size.height / 2f - ink.center.y))
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawViewIcon(size: Size, color: Color) {
    val stroke = Stroke(width = size.width * 0.11f)
    val box = Size(size.width * 0.6f, size.height * 0.5f)
    val corner = CornerRadius(size.width * 0.08f)
    drawRoundRect(color, Offset(size.width * 0.05f, size.height * 0.12f), box, corner, style = stroke)
    drawRoundRect(color, Offset(size.width * 0.35f, size.height * 0.38f), box, corner, style = stroke)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMenuIcon(size: Size, color: Color) {
    val w = size.width * 0.11f
    listOf(0.25f, 0.5f, 0.75f).forEach { y ->
        drawLine(color, Offset(size.width * 0.1f, size.height * y), Offset(size.width * 0.9f, size.height * y), w, StrokeCap.Round)
    }
}

@Composable
fun BatteryGlyph(level: Int, charging: Boolean, color: Color, width: Dp, height: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(width, height)) {
        val stroke = size.height * 0.1f
        val bodyWidth = size.width * 0.9f
        drawRoundRect(
            color = color,
            topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(bodyWidth - stroke, size.height - stroke),
            cornerRadius = CornerRadius(size.height * 0.2f),
            style = Stroke(stroke),
        )
        drawRoundRect(
            color = color,
            topLeft = Offset(bodyWidth, size.height * 0.3f),
            size = Size(size.width - bodyWidth, size.height * 0.4f),
            cornerRadius = CornerRadius(size.height * 0.08f),
        )
        val inset = stroke * 2f
        val fillWidth = (bodyWidth - inset * 2) * (level.coerceIn(0, 100) / 100f)
        drawRoundRect(
            color = color,
            topLeft = Offset(inset, inset),
            size = Size(fillWidth, size.height - inset * 2),
            cornerRadius = CornerRadius(size.height * 0.1f),
        )
        if (charging) {
            val bolt = Path().apply {
                moveTo(bodyWidth * 0.55f, size.height * 0.08f)
                lineTo(bodyWidth * 0.3f, size.height * 0.55f)
                lineTo(bodyWidth * 0.48f, size.height * 0.55f)
                lineTo(bodyWidth * 0.42f, size.height * 0.92f)
                lineTo(bodyWidth * 0.7f, size.height * 0.42f)
                lineTo(bodyWidth * 0.52f, size.height * 0.42f)
                close()
            }
            drawPath(bolt, Color.Black)
            drawPath(bolt, color, style = Stroke(stroke * 0.6f, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun ChevronGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.su)) {
        val path = Path().apply {
            moveTo(size.width * 0.38f, size.height * 0.22f)
            lineTo(size.width * 0.66f, size.height * 0.5f)
            lineTo(size.width * 0.38f, size.height * 0.78f)
        }
        drawPath(path, color, style = Stroke(size.width * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun PlayGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.su)) {
        val path = Path().apply {
            moveTo(size.width * 0.3f, size.height * 0.18f)
            lineTo(size.width * 0.82f, size.height * 0.5f)
            lineTo(size.width * 0.3f, size.height * 0.82f)
            close()
        }
        drawPath(path, color)
    }
}

/** "All games": a 2x2 grid of rounded squares. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGrid(color: Color) {
    val gap = size.minDimension * 0.14f
    val cell = (size.minDimension - gap) / 2f
    val corner = CornerRadius(cell * 0.28f)
    for (row in 0..1) for (col in 0..1) {
        drawRoundRect(color, Offset(col * (cell + gap), row * (cell + gap)), Size(cell, cell), corner)
    }
}

/** Android's own games: the robot's head (two antennae, eyes cut out), centred in its box. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawAndroidHead(color: Color) {
    val w = size.width
    val h = size.height
    val stroke = w * 0.075f
    val clear = androidx.compose.ui.graphics.BlendMode.Clear
    drawLine(color, Offset(w * 0.32f, h * 0.36f), Offset(w * 0.22f, h * 0.2f), stroke, StrokeCap.Round)
    drawLine(color, Offset(w * 0.68f, h * 0.36f), Offset(w * 0.78f, h * 0.2f), stroke, StrokeCap.Round)
    drawArc(color, 180f, 180f, useCenter = true, topLeft = Offset(w * 0.04f, h * 0.3f), size = Size(w * 0.92f, h * 0.92f))
    drawCircle(Color.Black, w * 0.055f, Offset(w * 0.32f, h * 0.56f), blendMode = clear)
    drawCircle(Color.Black, w * 0.055f, Offset(w * 0.68f, h * 0.56f), blendMode = clear)
}

/** GameNative: a gamepad with a cross pad and two face buttons cut out. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGamepad(color: Color) {
    val w = size.width
    val h = size.height
    val clear = androidx.compose.ui.graphics.BlendMode.Clear
    drawRoundRect(color, Offset(w * 0.04f, h * 0.24f), Size(w * 0.92f, h * 0.4f), CornerRadius(h * 0.2f))
    drawCircle(color, w * 0.19f, Offset(w * 0.25f, h * 0.6f))
    drawCircle(color, w * 0.19f, Offset(w * 0.75f, h * 0.6f))
    val arm = w * 0.075f
    val reach = w * 0.2f
    drawRect(Color.Black, Offset(w * 0.27f - reach / 2f, h * 0.44f - arm / 2f), Size(reach, arm), blendMode = clear)
    drawRect(Color.Black, Offset(w * 0.27f - arm / 2f, h * 0.44f - reach / 2f), Size(arm, reach), blendMode = clear)
    drawCircle(Color.Black, w * 0.045f, Offset(w * 0.68f, h * 0.4f), blendMode = clear)
    drawCircle(Color.Black, w * 0.045f, Offset(w * 0.79f, h * 0.5f), blendMode = clear)
}

/** DroidDeck: a wide handheld with its screen and two sticks cut out. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHandheld(color: Color) {
    val w = size.width
    val h = size.height
    val clear = androidx.compose.ui.graphics.BlendMode.Clear
    drawRoundRect(color, Offset(0f, h * 0.27f), Size(w, h * 0.46f), CornerRadius(h * 0.17f))
    drawRoundRect(Color.Black, Offset(w * 0.25f, h * 0.34f), Size(w * 0.5f, h * 0.32f), CornerRadius(h * 0.035f), blendMode = clear)
    drawCircle(Color.Black, w * 0.055f, Offset(w * 0.125f, h * 0.43f), blendMode = clear)
    drawCircle(Color.Black, w * 0.055f, Offset(w * 0.875f, h * 0.57f), blendMode = clear)
}

/** Moonlight: a crescent moon. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCrescent(color: Color) {
    val w = size.width
    val h = size.height
    drawCircle(color, w * 0.42f, Offset(w * 0.5f, h * 0.5f))
    drawCircle(Color.Black, w * 0.36f, Offset(w * 0.7f, h * 0.36f), blendMode = androidx.compose.ui.graphics.BlendMode.Clear)
}

/** Selene's download sign (MDL2 E896 / Material file_download): an arrow down onto a line. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDownload(color: Color) {
    val w = size.width
    val h = size.height
    val stroke = Stroke(w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawLine(color, Offset(w * 0.5f, h * 0.12f), Offset(w * 0.5f, h * 0.66f), stroke.width, StrokeCap.Round)
    val head = Path().apply {
        moveTo(w * 0.26f, h * 0.44f)
        lineTo(w * 0.5f, h * 0.68f)
        lineTo(w * 0.74f, h * 0.44f)
    }
    drawPath(head, color, style = stroke)
    drawLine(color, Offset(w * 0.18f, h * 0.88f), Offset(w * 0.82f, h * 0.88f), stroke.width, StrokeCap.Round)
}

/** A drawn glyph in its own small layer, so the cut-outs (eyes, screens) show what is behind the icon. */
@Composable
fun GlyphIcon(sizeSu: Float, modifier: Modifier = Modifier, draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) {
    Canvas(
        modifier
            .size(sizeSu.su)
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen },
    ) { draw() }
}

/** Selene's "◀ ▶" prompt: two small arrowheads apart. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLeftRight(size: Size, color: Color) {
    val h = size.height
    val w = size.width
    val left = androidx.compose.ui.graphics.Path().apply {
        moveTo(0f, h / 2f)
        lineTo(w * 0.32f, 0f)
        lineTo(w * 0.32f, h)
        close()
    }
    val right = androidx.compose.ui.graphics.Path().apply {
        moveTo(w, h / 2f)
        lineTo(w * 0.68f, 0f)
        lineTo(w * 0.68f, h)
        close()
    }
    drawPath(left, color)
    drawPath(right, color)
}

/** The battery's shape, as fractions of its height (measured off an iPhone, user 2026-12-06). */
internal const val BATTERY_CORNER = 0.27f
internal const val BATTERY_NUB_WIDTH = 0.12f
internal const val BATTERY_NUB_GAP = 0.06f
internal const val BATTERY_NUB_HEIGHT = 0.38f
internal const val BATTERY_BOLT_HEIGHT = 0.80f
internal const val BATTERY_BOLT_WIDTH = 0.48f
internal const val BATTERY_BOLT_TUCK = 0.05f

/** How long passthrough must last before the battery turns blue: plugging in reports "plugged" before "charging". */
internal const val PASSTHROUGH_SETTLE_MILLIS = 2_500L

/** At or below this the battery's fill turns red, as on the iPhone. */
internal const val BATTERY_LOW_PERCENT = 20

/** The fill colour's state: charging (green) beats battery saver (yellow) beats low (red); otherwise the ink. */
/** A plug (two prongs over a rounded body and a short cord), [w] x [h] from [at]: power straight from the charger. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPlug(at: Offset, w: Float, h: Float, color: Color) {
    val prongW = w * 0.16f
    val prongH = h * 0.28f
    drawRect(color, Offset(at.x + w * 0.24f, at.y), Size(prongW, prongH))
    drawRect(color, Offset(at.x + w * 0.60f, at.y), Size(prongW, prongH))
    drawRoundRect(color, Offset(at.x + w * 0.08f, at.y + prongH), Size(w * 0.84f, h * 0.42f), CornerRadius(w * 0.18f))
    drawRect(color, Offset(at.x + w * 0.42f, at.y + prongH + h * 0.42f), Size(w * 0.16f, h * 0.30f))
}

/** Passthrough charging's fill (iOS's system blue). */
internal val PASSTHROUGH_BLUE = Color(0xFF0A84FF)

internal enum class BatteryTone { CHARGING, PASSTHROUGH, SAVER, LOW, NORMAL }

/**
 * On the charger (user, 2026-12-05): blue while passthrough charging runs the device, green the rest of the time it's
 * plugged in (filling or held at the charge limit).
 */
internal fun batteryTone(level: Int, charging: Boolean, saver: Boolean, plugged: Boolean = charging, passthrough: Boolean = false): BatteryTone = when {
    passthrough -> BatteryTone.PASSTHROUGH
    charging || plugged -> BatteryTone.CHARGING
    saver -> BatteryTone.SAVER
    level <= BATTERY_LOW_PERCENT -> BatteryTone.LOW
    else -> BatteryTone.NORMAL
}

/**
 * The level inside the pill: Nunito Bold's rounded tabular digits, tracked a little tight, for iOS's compact rounded (ExtraBold read too fat)
 * battery figures (user, 2026-12-06: Noto Sans and Roboto read too wide and too light).
 */
internal fun batteryTextStyle(fontSize: androidx.compose.ui.unit.TextUnit) = androidx.compose.ui.text.TextStyle(
    fontFamily = dev.odinportal.lumen.home.theme.BatteryDigits,
    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
    fontSize = fontSize,
    fontFeatureSettings = "tnum",
    letterSpacing = (-0.03f).em,
    lineHeight = 1.em,
    lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
        androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
        androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
    ),
)

/**
 * iOS 27's battery (user, 2026-12-05): a solid pill with no outline, the empty part a translucent grey and the level a
 * solid fill from the left, the nub at the right. With [showPercent] the level's number sits inside: cut out of the pill
 * (the background shows through it) while on battery, white with a bolt while charging. A charge starting grows the bolt in
 * up once and pops the bolt (no endless animation: the home stays still when nothing moves).
 */
@Composable
fun PillBattery(
    level: Int,
    charging: Boolean,
    saver: Boolean,
    showPercent: Boolean,
    modifier: Modifier = Modifier,
    plugged: Boolean = charging,
    /** Passthrough charging (user, 2026-12-05): blue with a plug instead of the bolt, so it's clear the charger runs the device. */
    passthrough: Boolean = false,
) {
    val colors = Lumen.colors
    val scale = Lumen.scale
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    // plugging in, the system says "plugged" a moment before "charging": passthrough only counts once it has lasted, so
    // a charge starting never flashes blue first (user, 2026-12-06)
    val settledPassthrough by androidx.compose.runtime.produceState(false, passthrough) {
        if (!passthrough) { value = false; return@produceState }
        kotlinx.coroutines.delay(PASSTHROUGH_SETTLE_MILLIS)
        value = true
    }
    val onCharger = charging || plugged || passthrough
    val tone = batteryTone(level, charging, saver, onCharger, settledPassthrough)
    val fillColor = when (tone) {
        BatteryTone.CHARGING -> Color(0xFF34C759)
        BatteryTone.PASSTHROUGH -> PASSTHROUGH_BLUE
        BatteryTone.SAVER -> Color(0xFFFFCC00)
        BatteryTone.LOW -> Color(0xFFFF3B30)
        BatteryTone.NORMAL -> colors.ink
    }
    val pct = level.coerceIn(0, 100)
    // a charge starting: the bolt grows in
    val sweep = remember { androidx.compose.animation.core.Animatable(1f) }
    val reduced = Lumen.motion.reduced
    LaunchedEffect(charging) {
        if (!charging || reduced) return@LaunchedEffect sweep.snapTo(1f)
        sweep.snapTo(0f)
        sweep.animateTo(1f, androidx.compose.animation.core.tween(700, easing = dev.odinportal.lumen.home.theme.LumenEasing.CubicOut))
    }
    // measured against an iPhone's (user, 2026-12-06): the number fills about half the body's height (user, later: 60% read too big)
    val textStyle = batteryTextStyle(scale.sp(if (pct == 100) 16.5f else 21f))
    val width = if (showPercent) 57f else 41f
    val height = if (showPercent) 27f else 20f
    Canvas(
        modifier
            .size(width.su, height.su)
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen },
    ) {
        // iOS's proportions (user, 2026-12-06, measured off an iPhone): a body about 1.9 times as wide as it is tall with
        // corners of about a quarter of its height, and a D-shaped nub (flat against the body, round outside)
        val nubW = size.height * BATTERY_NUB_WIDTH
        val gap = size.height * BATTERY_NUB_GAP
        val bodyW = size.width - nubW - gap
        val r = CornerRadius(size.height * BATTERY_CORNER)
        val empty = colors.inkAt(0.38f)
        // the empty pill, then the level clipped to it
        drawRoundRect(empty, Offset.Zero, Size(bodyW, size.height), r)
        // the fill stays at the level (no sweep up from empty when a charge starts: user 2026-12-07); only the bolt grows in
        val fillW = bodyW * (pct / 100f)
        if (fillW > 0f) {
            clipRect(right = fillW) { drawRoundRect(fillColor, Offset.Zero, Size(bodyW, size.height), r) }
        }
        val nubH = size.height * BATTERY_NUB_HEIGHT
        val nub = Path().apply {
            addRoundRect(
                androidx.compose.ui.geometry.RoundRect(
                    left = bodyW + gap, top = (size.height - nubH) / 2f, right = bodyW + gap + nubW, bottom = (size.height + nubH) / 2f,
                    topRightCornerRadius = CornerRadius(nubW, nubH / 2f), bottomRightCornerRadius = CornerRadius(nubW, nubH / 2f),
                ),
            )
        }
        drawPath(nub, if (pct >= 100) fillColor else empty)
        // plugged in but not filling (a charge limit, a charger giving nothing): the bolt shows, cut out like the number
        val boltShown = charging || plugged
        if (showPercent) {
            val text = measurer.measure(pct.toString(), textStyle)
            // iOS's bolt (user, 2026-12-06): about as tall as the body's inner height, right against the number (tabular
            // digits carry a little side bearing, so it tucks in by that)
            val boltW = if (boltShown) size.height * BATTERY_BOLT_WIDTH else 0f
            val boltGap = -size.height * BATTERY_BOLT_TUCK
            val contentW = text.size.width + if (boltShown) boltW + boltGap else 0f
            val x = (bodyW - contentW) / 2f
            val y = (size.height - text.size.height) / 2f
            if (settledPassthrough) {
                // white number and a plug on the blue fill
                drawText(text, Color.White, Offset(x, y), drawStyle = androidx.compose.ui.graphics.drawscope.Fill)
                drawPlug(Offset(x + text.size.width + boltGap, size.height * 0.2f), boltW, size.height * 0.6f, Color.White)
            } else if (boltShown) {
                val ink = if (onCharger) Color.White else Color.Black
                val mode = if (onCharger) androidx.compose.ui.graphics.BlendMode.SrcOver else androidx.compose.ui.graphics.BlendMode.Clear
                drawText(text, ink, Offset(x, y), blendMode = mode, drawStyle = androidx.compose.ui.graphics.drawscope.Fill)
                val bh = size.height * BATTERY_BOLT_HEIGHT * (0.6f + 0.4f * sweep.value)
                val bx = x + text.size.width + boltGap
                val by = (size.height - bh) / 2f
                val bolt = Path().apply {
                    moveTo(bx + boltW * 0.62f, by)
                    lineTo(bx + boltW * 0.08f, by + bh * 0.56f)
                    lineTo(bx + boltW * 0.46f, by + bh * 0.56f)
                    lineTo(bx + boltW * 0.36f, by + bh)
                    lineTo(bx + boltW * 0.92f, by + bh * 0.42f)
                    lineTo(bx + boltW * 0.54f, by + bh * 0.42f)
                    close()
                }
                drawPath(bolt, ink, blendMode = mode)
            } else {
                // cut out of the pill: whatever is behind the top bar shows through the number. One solid cut only: an extra
                // outline pass to make the figures heavier left them hollow on the device (user, 2026-12-06)
                drawText(text, Color.Black, Offset(x, y), blendMode = androidx.compose.ui.graphics.BlendMode.Clear, drawStyle = androidx.compose.ui.graphics.drawscope.Fill)
            }
        }
    }
}

