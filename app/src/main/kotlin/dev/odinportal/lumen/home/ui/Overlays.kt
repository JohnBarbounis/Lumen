package dev.odinportal.lumen.home.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import kotlin.math.roundToInt
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.odinportal.lumen.home.theme.LumenEasing
import androidx.compose.ui.draw.blur
import androidx.compose.runtime.mutableStateOf
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import dev.odinportal.lumen.home.shell.LaunchOrigin
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.home.shell.DialogSwitch
import dev.odinportal.lumen.home.shell.DownloadCard
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.Notice
import dev.odinportal.lumen.home.shell.ShellDialog
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su

/**
 * A notice: one at a time, not focusable, at the top right like every other card (user, 2026-12-06): it slides in from
 * the right edge. With a download or session card up it sits just below that card instead of over it. Compact like the
 * PS5's (user, 2026-12-07): its icon (two lines tall) on the left, then with a body the title as a small dim line over
 * the body as the message; without one, the title alone as the message. One line each. A new notice only comes in once
 * the old one has slid out, so two never overlap.
 */
@Composable
fun NoticeHost(
    notice: Notice?,
    modifier: Modifier = Modifier,
    belowCard: Boolean = false,
    /** A card is leaving the spot (it steps aside for the notice): the notice waits for it to go first. */
    afterCard: Boolean = false,
    onTap: () -> Unit = {},
) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val motion = Lumen.motion
    val scale = Lumen.scale
    val edgePx = scale.px(LumenSpacing.TOAST_EDGE).roundToInt()
    val top = LumenSpacing.TOAST_TOP + if (belowCard) DOWNLOAD_CARD_HEIGHT + LumenSpacing.S18 else 0f
    Box(modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = notice,
            contentKey = { it?.id },
            // a notice with a two-line body is a little taller than the bar: it grows evenly out of it
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = top.su, end = LumenSpacing.TOAST_EDGE.su),
            contentAlignment = Alignment.TopEnd,
            transitionSpec = { cardSlide(motion, edgePx, enterAfterExit = (initialState != null || afterCard) && targetState != null) },
            label = "notice",
        ) { shown ->
            if (shown == null) return@AnimatedContent
            val tint = when (shown.kind) {
                dev.odinportal.lumen.home.shell.NoticeKind.ALERT -> colors.warning
                dev.odinportal.lumen.home.shell.NoticeKind.DONE -> colors.success
                dev.odinportal.lumen.home.shell.NoticeKind.INFO -> colors.accentInk
            }
            Row(
                Modifier
                    .testTag(NOTICE_TAG)
                    .pointerInput(shown.id) { detectTapGestures { onTap() } }
                    // as wide as its text needs (no empty band on the right), up to the notice width
                    .width(IntrinsicSize.Max)
                    .widthIn(min = NOTICE_MIN_WIDTH.su, max = NOTICE_MAX_WIDTH.su)
                    .consoleGlass(Lumen.shapes.notice, tint, CARD_SHADOW_SU, CARD_SHADOW_ALPHA)
                    // PS5's room around the content (user, 2026-12-07: the edge sat too close)
                    // (user, 2026-12-07: then too much room left of the mark: closed up on that side)
                    .padding(start = NOTICE_PAD_START.su, end = NOTICE_PAD_X.su, top = NOTICE_PAD_Y.su, bottom = NOTICE_PAD_Y.su),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val mark: @Composable () -> Unit = {
                    Box(Modifier.size(NOTICE_MARK.su), contentAlignment = Alignment.Center) {
                        LumenIconImage(
                            when (shown.kind) {
                                dev.odinportal.lumen.home.shell.NoticeKind.ALERT -> LumenIcon.ERROR
                                dev.odinportal.lumen.home.shell.NoticeKind.DONE -> LumenIcon.DONE
                                dev.odinportal.lumen.home.shell.NoticeKind.INFO -> LumenIcon.INFO
                            },
                            tint,
                            Modifier.size(NOTICE_MARK.su),
                        )
                    }
                }
                NoticeSubjectIcon(shown.art, shown.packageName, mark)
                Spacer(Modifier.width(NOTICE_GAP.su))
                Column {
                    if (shown.body.isEmpty()) {
                        LText(shown.title, type.body, Modifier.testTag(NOTICE_TITLE_TAG), maxLines = 2)
                    } else {
                        LText(shown.title, type.caption, Modifier.testTag(NOTICE_TITLE_TAG), maxLines = 2, color = colors.ink70)
                        LText(shown.body, type.body, Modifier.testTag(NOTICE_BODY_TAG), maxLines = 2)
                    }
                }
                if (shown.open != null) {
                    // the button that opens it, at the far end like the PS5's PS button
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.width(NOTICE_BUTTON_GAP.su))
                    ButtonGlyph(InputAction.OPTIONS, LocalChrome.current.swapConfirmBack, Modifier.testTag(NOTICE_BUTTON_TAG))
                }
            }
        }
    }
}

internal const val NOTICE_TITLE_TAG = "notice:title"

internal const val NOTICE_BODY_TAG = "notice:body"
private const val CARD_SHADOW_SU = 30f
private const val CARD_SHADOW_ALPHA = 0.45f
private const val CARD_ICON = 48f
private const val CARD_ICON_GLYPH = 30f

/** A notice's icon: about as tall as its two lines, like the PS5's. */
private const val NOTICE_ICON = 44f
private const val NOTICE_MAX_WIDTH = 620f
private const val NOTICE_MARK = 34f
private const val NOTICE_PAD_X = 28f
private const val NOTICE_PAD_START = 20f
private const val NOTICE_PAD_Y = 20f
private const val NOTICE_GAP = 16f
private const val NOTICE_BUTTON_GAP = 28f
internal const val NOTICE_BUTTON_TAG = "notice:button"

/**
 * A notice's icon when it is about a game ([art], its tile picture) or an app ([packageName], its icon), as the PS5's
 * notices show the game's; [mark] (the kind's symbol) when there is neither or it can't be loaded.
 */
@Composable
private fun NoticeSubjectIcon(art: String?, packageName: String?, mark: @Composable () -> Unit) {
    val shape = Lumen.shapes.iconTile
    val iconModifier = Modifier.size(NOTICE_ICON.su).clip(shape).testTag(NOTICE_ICON_TAG)
    val appIcon by dev.odinportal.lumen.home.images.rememberAppIcon(if (art == null) packageName else null)
    val decode = Lumen.scale.px(NOTICE_ICON).roundToInt()
    when {
        art != null -> ArtImage(art, iconModifier, decodeWidth = decode, decodeHeight = decode, fallback = mark)
        appIcon != null -> androidx.compose.foundation.Image(
            bitmap = appIcon!!,
            contentDescription = null,
            modifier = iconModifier,
            contentScale = ContentScale.Crop,
        )
        else -> mark()
    }
}

internal const val NOTICE_ICON_TAG = "notice:icon"

/** The small icon of a card or question: the symbol in [tint] on a soft tile of it. */
@Composable
private fun CardIcon(icon: LumenIcon, tint: Color, size: Float = CARD_ICON) {
    Box(Modifier.size(size.su).background(tint.copy(alpha = 0.18f), Lumen.shapes.iconTile), contentAlignment = Alignment.Center) {
        LumenIconImage(icon, tint, Modifier.size((size * CARD_ICON_GLYPH / CARD_ICON).su))
    }
}

/**
 * The glass of every question and top-right card: the theme's glass taken a third of the way to its scrim (deep, but
 * still the theme's hue), a faint glow of [tone] from the top left, a hairline that is brighter at the top, and a soft
 * black shadow. Clips to [shape].
 */
private fun Modifier.consoleGlass(shape: androidx.compose.ui.graphics.Shape, tone: Color, shadowSu: Float, shadowAlpha: Float): Modifier =
    composed {
        val colors = Lumen.colors
        // the popup panels' translucent glass (user, 2026-12-06, after the PS5's), opaque with high contrast
        val glass = lerpColor(colors.glass, colors.scrim, GLASS_DEPTH).copy(alpha = colors.panelGlass.alpha)
        val edge = Brush.verticalGradient(listOf(colors.inkAt(0.18f), colors.inkAt(0.06f)))
        this
            .lumenDropShadow(shape, Shadow(radius = Lumen.scale.dp(shadowSu), color = Color.Black, alpha = shadowAlpha), outsideOnly = true)
            .clip(shape)
            .background(glass)
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        0f to tone.copy(alpha = 0.16f),
                        1f to Color.Transparent,
                        center = Offset(size.width * 0.1f, 0f),
                        radius = size.width * 0.8f,
                    ),
                )
            }
            .border(Lumen.strokes.hairline, edge, shape)
    }

private const val GLASS_DEPTH = 0.3f

/** Balanced line breaking: lines of even length, never one word left alone on the last line. */
private val EvenLines = LineBreak.Heading

private const val DOWNLOAD_CARD_HEIGHT = 84f

/** Lumen's text runs taller than Selene's in the 84-su card: even room above the title and below the bar. */
private const val DOWNLOAD_CARD_PADDING_Y = 18f
private const val DOWNLOAD_CARD_MIN_WIDTH = 240f
private const val CARD_IN_MILLIS = 340
private const val CARD_OUT_MILLIS = 260
private const val NOTICE_MIN_WIDTH = 220f

/**
 * Every top-right card (download card, session card) comes in from beyond the screen's right edge and slides left
 * into place, and leaves the same way: one movement, no fade (user, 2026-12-05).
 */
private fun cardSlide(
    motion: dev.odinportal.lumen.home.theme.LumenMotion,
    edgePx: Int,
    enterAfterExit: Boolean = false,
): androidx.compose.animation.ContentTransform =
    androidx.compose.animation.ContentTransform(
        // [enterAfterExit]: one card replacing another waits for it to leave instead of sliding in over it
        targetContentEnter = slideInHorizontally(
            motion.tween(CARD_IN_MILLIS, delayMillis = if (enterAfterExit) CARD_OUT_MILLIS else 0),
        ) { width -> width + edgePx },
        initialContentExit = slideOutHorizontally(
            if (motion.reduced) motion.tween(CARD_OUT_MILLIS) else tween(CARD_OUT_MILLIS, easing = androidx.compose.animation.core.Easing { it * it * it }),
        ) { width -> width + edgePx },
        sizeTransform = androidx.compose.animation.SizeTransform(clip = false),
    )
private const val DOWNLOAD_BAR_MILLIS = 240

/**
 * Selene's progress card (ProgressToast) for the media download: a solid strip under the top bar at the right, a 48-su
 * download tile, "Game media" over the game being fetched and its count, and a thin bar filling as games finish. It
 * slides in from the right edge and back out once done. Not focusable; a tap goes to [onTap] (the media card opens
 * Settings > Downloads).
 */
@Composable
fun DownloadCardHost(
    card: DownloadCard?,
    modifier: Modifier = Modifier,
    /** A notice is leaving the spot: the card waits for it to go before it slides back in. */
    afterNotice: Boolean = false,
    onTap: (DownloadCard) -> Unit = {},
) {
    val motion = Lumen.motion
    val scale = Lumen.scale
    val edgePx = scale.px(LumenSpacing.TOAST_EDGE).roundToInt()
    Box(modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = card,
            contentKey = { it != null },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = LumenSpacing.TOAST_TOP.su, end = LumenSpacing.TOAST_EDGE.su),
            contentAlignment = Alignment.TopEnd,
            transitionSpec = { cardSlide(motion, edgePx, enterAfterExit = afterNotice) },
            label = "downloadCard",
        ) { shown ->
            if (shown != null) DownloadCardView(shown, Modifier.pointerInput(shown.title) { detectTapGestures { onTap(shown) } })
        }
    }
}

@Composable
private fun DownloadCardView(card: DownloadCard, modifier: Modifier = Modifier) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val motion = Lumen.motion
    val scale = Lumen.scale
    val fill by animateFloatAsState(card.fraction, motion.tween(DOWNLOAD_BAR_MILLIS), label = "downloadBar")
    Row(
        modifier
            .widthIn(min = DOWNLOAD_CARD_MIN_WIDTH.su, max = LumenSpacing.TOAST_WIDTH.su)
            .heightIn(min = DOWNLOAD_CARD_HEIGHT.su)
            .consoleGlass(Lumen.shapes.notice, colors.accent, CARD_SHADOW_SU, CARD_SHADOW_ALPHA)
            .padding(start = LumenSpacing.S18.su, top = DOWNLOAD_CARD_PADDING_Y.su, end = 26.su, bottom = DOWNLOAD_CARD_PADDING_Y.su)
            .testTag(DOWNLOAD_CARD_TAG),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CardIcon(LumenIcon.INSTALL, colors.accentInk)
        Spacer(Modifier.width(LumenSpacing.S18.su))
        Column(Modifier.width(IntrinsicSize.Max)) {
            LText(card.title, type.labelStrong)
            Spacer(Modifier.height(LumenSpacing.S2.su))
            LText(card.line, type.caption, color = colors.ink70)
            Spacer(Modifier.height(LumenSpacing.S8.su))
            ProgressLine(fill, Modifier.fillMaxWidth())
        }
    }
}

/** Selene's thin progress bar (ProgressToast's track, 4 su, Ink@0.14) with a glowing accent fill to [fill]. */
@Composable
fun ProgressLine(fill: Float, modifier: Modifier = Modifier) {
    val colors = Lumen.colors
    val scale = Lumen.scale
    Box(
        modifier
            .height(4.su)
            .background(colors.inkAt(0.14f), RoundedCornerShape(scale.dp(2f))),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fill.coerceIn(0f, 1f))
                .height(4.su)
                .lumenDropShadow(RoundedCornerShape(scale.dp(3f)), Shadow(radius = scale.dp(10f), color = colors.accent, alpha = 0.7f))
                .background(colors.accent, RoundedCornerShape(scale.dp(3f)))
                .then(if (Lumen.motion.reduced || fill <= 0f || fill >= 1f) Modifier else Modifier.progressSweep()),
        )
    }
}

/**
 * A soft light running along a progress fill and round again, so a slow download still shows it is moving (user
 * 2026-12-07). Drawn from one infinite clock read while drawing: the bar isn't recomposed for it.
 */
@Composable
private fun Modifier.progressSweep(): Modifier {
    val clock = androidx.compose.animation.core.rememberInfiniteTransition(label = "progressSweep")
    val t = clock.animateFloat(
        0f,
        1f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(PROGRESS_SWEEP_MILLIS, easing = androidx.compose.animation.core.LinearEasing)),
        label = "sweep",
    )
    return clipToBounds().drawWithContent {
        drawContent()
        val band = size.width.coerceAtLeast(1f) * 0.35f
        val x = -band + (size.width + 2 * band) * t.value
        drawRect(
            Brush.horizontalGradient(
                0f to Color.Transparent,
                0.5f to Color.White.copy(alpha = 0.55f),
                1f to Color.Transparent,
                startX = x - band,
                endX = x + band,
            ),
        )
    }
}

private const val PROGRESS_SWEEP_MILLIS = 1_600

const val DOWNLOAD_CARD_TAG = "download_card"

/**
 * A question over the whole shell: the screen dimmed (darker at its edges) behind [DialogCard]. It comes and goes with
 * [ModalMotion], like every modal: the dim fades in while the card rises into place, and an answer fades both out in
 * place. Input reaches it through [dev.odinportal.lumen.home.shell.ShellController]; taps work too.
 */
@Composable
fun DialogHost(dialog: ShellDialog?, onSwitch: (Int) -> Unit, onAnswer: (Boolean) -> Unit) {
    val motion = Lumen.motion
    val risePx = Lumen.scale.px(ModalMotion.RISE_SU).roundToInt()
    // only the card moves, and only coming in: the dim always covers the whole screen
    AnimatedContent(
        targetState = dialog,
        modifier = Modifier.fillMaxSize(),
        // no size animation: AnimatedContent's default shrank the box toward the empty state, so a closing card slid
        // down and to the right as it faded (the user's "goes to the bottom right")
        transitionSpec = { (ModalMotion.enter(motion) togetherWith ModalMotion.exit(motion)).using(null) },
        label = "dialog",
    ) { shown ->
        if (shown != null) {
            val card = Modifier.animateEnterExit(
                enter = ModalMotion.panelEnter(motion, risePx),
                // leaving, the card only fades with the dim, in place (user, 2026-12-07: no sinking or drifting away)
                exit = androidx.compose.animation.ExitTransition.None,
            )
            DialogCard(shown, onSwitch, onAnswer, card)
        }
    }
}

internal const val DIALOG_CARD_TAG = "dialog:card"
internal const val NOTICE_TAG = "notice"
internal const val DIALOG_TITLE_TAG = "dialog:title"
internal const val DIALOG_BODY_TAG = "dialog:body"
internal const val DIALOG_NO_TAG = "dialog:no"
internal const val DIALOG_YES_TAG = "dialog:yes"
internal const val DIALOG_SWITCH_TAG = "dialog:switch:"
internal const val DIALOG_TITLE_MAX_LINES = 3
internal const val DIALOG_BODY_MAX_LINES = 4
private const val DIALOG_PAD_SIDE = 48f
private const val DIALOG_PAD_TOP = 44f
private const val DIALOG_PAD_BOTTOM = 34f
private const val DIALOG_ICON_GAP = 22f
private const val DIALOG_BUTTON_HEIGHT = 60f
private const val DIALOG_BUTTON_GAP = 16f
private const val DIALOG_FOOTER_PAD_SIDE = 32f
private const val DIALOG_FOOTER_PAD_VERTICAL = 26f
private const val DIALOG_BUTTON_FOCUS_SCALE = 1.03f
private const val DIALOG_BUTTON_MILLIS = 160
private const val DIALOG_RING_GAP = 5f
private const val DIALOG_RING_WIDTH = 3f

/** How much darker the screen's corners are than its middle behind a question. */
private const val DIALOG_DIM_EDGE = 0.16f

/** Dark ink on the warning colour (onFocus is light on some themes, unreadable on red). */
private val DangerInk = Color(0xFF1E0707)

/**
 * The question card, in the console style of PS5 and Steam Deck dialogs within Selene's language: deep theme-tinted glass
 * with a faint glow of the accent (warning for a destructive question) behind a small icon, the title and its line set
 * left beside it, optional switch rows, and a footer of two equal answers spanning the card, the safe one first. The
 * focused answer fills with the theme's focus colour inside an accent ring; a destructive Yes is red.
 */
@Composable
private fun DialogCard(dialog: ShellDialog, onSwitch: (Int) -> Unit, onAnswer: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val shape = Lumen.shapes.dialog
    val tone = if (dialog.warning) colors.warning else colors.accent
    val scrim = colors.scrim
    val hairlinePx = Lumen.strokes.hairlinePx
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val middle = dialog.scrimAlpha
                val edge = (middle + DIALOG_DIM_EDGE).coerceAtMost(1f)
                drawRect(
                    Brush.radialGradient(
                        0f to scrim.copy(alpha = middle),
                        1f to scrim.copy(alpha = edge),
                        center = center,
                        radius = size.maxDimension * 0.62f,
                    ),
                )
            }
            // a tap outside the card is B: the safe answer (taps on the card itself stop there)
            .pointerInput(dialog) { detectTapGestures { onAnswer(false) } }
            .testTag(DIALOG_TAG),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .then(modifier)
                .testTag(DIALOG_CARD_TAG)
                .pointerInput(dialog) { detectTapGestures { } }
                .width(dialog.widthSu.su)
                .consoleGlass(shape, tone, 60f, 0.55f),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = DIALOG_PAD_SIDE.su, top = DIALOG_PAD_TOP.su, end = DIALOG_PAD_SIDE.su, bottom = DIALOG_PAD_BOTTOM.su),
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    // one title line tall, so it sits level with the first line of the title
                    CardIcon(dialog.icon, if (dialog.warning) colors.warning else colors.accentInk)
                    Spacer(Modifier.width(DIALOG_ICON_GAP.su))
                    Column(Modifier.weight(1f)) {
                        LText(
                            dialog.title,
                            type.headline.copy(lineBreak = EvenLines),
                            Modifier.testTag(DIALOG_TITLE_TAG),
                            maxLines = DIALOG_TITLE_MAX_LINES,
                        )
                        if (dialog.body.isNotEmpty()) {
                            Spacer(Modifier.height(LumenSpacing.S6.su))
                            LText(
                                dialog.body,
                                type.body.copy(lineBreak = EvenLines),
                                Modifier.testTag(DIALOG_BODY_TAG),
                                maxLines = DIALOG_BODY_MAX_LINES,
                                color = colors.ink75,
                            )
                        }
                    }
                }
                if (dialog.switches.isNotEmpty()) {
                    Spacer(Modifier.height(28.su))
                    Column(verticalArrangement = Arrangement.spacedBy(LumenSpacing.S10.su)) {
                        dialog.switches.forEachIndexed { index, switch ->
                            DialogSwitchRow(switch, index, focused = dialog.focusedRow == index, onTap = { onSwitch(index) })
                        }
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(scrim.copy(alpha = 0.22f))
                    .drawBehind { drawRect(colors.inkAt(0.08f), size = Size(size.width, hairlinePx)) }
                    .padding(horizontal = DIALOG_FOOTER_PAD_SIDE.su, vertical = DIALOG_FOOTER_PAD_VERTICAL.su),
                horizontalArrangement = Arrangement.spacedBy(DIALOG_BUTTON_GAP.su),
            ) {
                DialogAnswer(
                    dialog.noLabel,
                    AnswerStyle.SECONDARY,
                    focused = dialog.answersFocused && !dialog.onYesButton,
                    tag = DIALOG_NO_TAG,
                    modifier = Modifier.weight(1f),
                ) { onAnswer(false) }
                DialogAnswer(
                    dialog.yesLabel,
                    if (dialog.warning) AnswerStyle.DANGER else AnswerStyle.PRIMARY,
                    focused = dialog.answersFocused && dialog.onYesButton,
                    tag = DIALOG_YES_TAG,
                    modifier = Modifier.weight(1f),
                ) { onAnswer(true) }
            }
        }
    }
}

const val DIALOG_TAG = "selene_dialog"

/** A switch inside the card: faint glass, the focus outline and glow when focused (instant). */
@Composable
private fun DialogSwitchRow(switch: DialogSwitch, index: Int, focused: Boolean, onTap: () -> Unit) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val shape = Lumen.shapes.settingsRow
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.inkAt(if (focused) 0.10f else 0.05f), shape)
            .border(Lumen.strokes.focusBorder, if (focused) Color.Transparent else colors.inkAt(0.08f), shape)
            // the focus look (outline and soft glow) on the one focused switch
            .focusGlow(focused, fill = false)
            .semantics { selected = focused }
            .testTag(DIALOG_SWITCH_TAG + index)
            .pointerInput(onTap) { detectTapGestures { onTap() } }
            .padding(start = 24.su, top = LumenSpacing.S16.su, end = LumenSpacing.S22.su, bottom = LumenSpacing.S16.su),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            LText(switch.label, type.bodyStrong)
            Spacer(Modifier.height(LumenSpacing.S2.su))
            LText(switch.about, type.caption, maxLines = 2)
        }
        Spacer(Modifier.width(LumenSpacing.S22.su))
        SwitchVisual(switch.checked)
    }
}

private enum class AnswerStyle { SECONDARY, PRIMARY, DANGER }

/**
 * One answer, half the footer wide. At rest: faint glass (the safe answer), an accent tint (Yes) or a red tint (a
 * destructive Yes). Focused: it fills with the focus colour (red when destructive), an accent ring stands 5 su off its
 * edge, it glows and grows 3 %.
 */
@Composable
private fun DialogAnswer(label: String, style: AnswerStyle, focused: Boolean, tag: String, modifier: Modifier, onTap: () -> Unit) {
    val colors = Lumen.colors
    val scale = Lumen.scale
    val progress by animateFloatAsState(if (focused) 1f else 0f, Lumen.motion.tween(DIALOG_BUTTON_MILLIS), label = "dialogAnswer")
    val danger = style == AnswerStyle.DANGER
    val restFill = when (style) {
        AnswerStyle.SECONDARY -> colors.inkAt(0.08f)
        AnswerStyle.PRIMARY -> colors.accent.copy(alpha = 0.16f)
        AnswerStyle.DANGER -> colors.warning.copy(alpha = 0.14f)
    }
    val restEdge = when (style) {
        AnswerStyle.SECONDARY -> colors.inkAt(0.14f)
        AnswerStyle.PRIMARY -> colors.accent.copy(alpha = 0.40f)
        AnswerStyle.DANGER -> colors.warning.copy(alpha = 0.45f)
    }
    val restInk = when (style) {
        AnswerStyle.SECONDARY -> colors.ink85
        AnswerStyle.PRIMARY -> colors.ink
        AnswerStyle.DANGER -> colors.warning
    }
    val focusFill = if (danger) colors.warning else colors.focus
    val focusInk = if (danger) DangerInk else colors.onFocus
    val ring = if (danger) colors.warning else colors.accent
    val ringGapPx = scale.px(DIALOG_RING_GAP)
    val ringWidthPx = scale.px(DIALOG_RING_WIDTH)
    Box(
        modifier
            .graphicsLayer {
                val grow = 1f + (DIALOG_BUTTON_FOCUS_SCALE - 1f) * progress
                scaleX = grow
                scaleY = grow
            }
            .drawBehind {
                if (progress <= 0f) return@drawBehind
                val inset = ringGapPx + ringWidthPx / 2f
                drawRoundRect(
                    ring.copy(alpha = 0.6f * progress),
                    topLeft = Offset(-inset, -inset),
                    size = Size(size.width + inset * 2f, size.height + inset * 2f),
                    cornerRadius = CornerRadius(size.height / 2f + inset),
                    style = Stroke(ringWidthPx),
                )
            }
            .lumenDropShadow(Lumen.shapes.circle, Shadow(radius = scale.dp(18f), color = focusFill, alpha = 0.4f)) { progress }
            .height(DIALOG_BUTTON_HEIGHT.su)
            .background(lerpColor(restFill, focusFill, progress), Lumen.shapes.circle)
            .border(Lumen.strokes.hairline, lerpColor(restEdge, focusFill, progress), Lumen.shapes.circle)
            .semantics { selected = focused }
            .testTag(tag)
            .pointerInput(onTap) { detectTapGestures { onTap() } }
            .padding(horizontal = LumenSpacing.S22.su),
        contentAlignment = Alignment.Center,
    ) {
        LText(label, Lumen.typography.body.copy(fontWeight = FontWeight.Medium), color = lerpColor(restInk, focusInk, progress))
    }
}

/** Idle dimming: a scrim, never a brightness write. */
@Composable
fun DimScrim(dimmed: Boolean) {
    val motion = Lumen.motion
    val alpha = animateFloatAsState(if (dimmed) 0.65f else 0f, motion.fade(motion.shade), label = "dim")
    val drawn by remember { derivedStateOf { alpha.value > 0f } }
    if (!drawn) return
    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }.background(Color.Black))
}

/** What the session card shows: the game and how long this session was. */
class SessionCardContent(val id: Long, val game: GameView, val playedMillis: Long)

/**
 * Selene's session card (`ProgressToast.ShowSession`, after Selene Legacy): 640 × 128 under the top bar at the right,
 * darker glass with the game's art faint on the right, "Session ended", the name, this session's time and the total,
 * the logo at the right. Slides in like every card. Not focusable.
 */
@Composable
fun SessionCardHost(card: SessionCardContent?, modifier: Modifier = Modifier, afterNotice: Boolean = false) {
    val motion = Lumen.motion
    val scale = Lumen.scale
    val edgePx = scale.px(LumenSpacing.TOAST_EDGE).roundToInt()
    Box(modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = card,
            contentKey = { it?.id },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = LumenSpacing.TOAST_TOP.su, end = LumenSpacing.TOAST_EDGE.su),
            contentAlignment = Alignment.TopEnd,
            transitionSpec = { cardSlide(motion, edgePx, enterAfterExit = afterNotice) },
            label = "sessionCard",
        ) { shown ->
            if (shown != null) SessionCardView(shown)
        }
    }
}

@Composable
private fun SessionCardView(card: SessionCardContent) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val game = card.game
    Box(
        Modifier
            // (on a narrow panel no wider than half the screen, so the game's name under it stays readable)
            .size(minOf(SESSION_CARD_WIDTH, scale.viewWidthSu * SESSION_CARD_MAX_SHARE).su, SESSION_CARD_HEIGHT.su)
            .consoleGlass(Lumen.shapes.notice, colors.accent, CARD_SHADOW_SU, CARD_SHADOW_ALPHA)
            .testTag(SESSION_CARD_TAG),
    ) {
        val art = game.heroArt
        if (art != null) {
            // The art at 42 %, coming in from the left (0.15 → 0.85) and fading toward the bottom (from 0.45).
            ArtImage(
                art,
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen; alpha = 0.42f }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            Brush.horizontalGradient(0.15f to Color.Transparent, 0.85f to Color.Black),
                            blendMode = BlendMode.DstIn,
                        )
                        drawRect(
                            Brush.verticalGradient(0f to Color.Black, 0.45f to Color.Black, 1f to Color.Transparent),
                            blendMode = BlendMode.DstIn,
                        )
                    },
                decodeWidth = scale.px(760f).toInt(),
            )
        }
        // "Session ended" and the name over two figures (value over its label, as the home's stats), the logo on the right:
        // room to breathe instead of one compressed line that ran out of space
        Row(
            Modifier.fillMaxSize().padding(start = 26.su, end = 22.su),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                LText("Session ended", type.caption.copy(fontSize = scale.sp(16f)), color = colors.inkAt(0.62f))
                LText(
                    game.title,
                    type.bodyStrong.copy(fontSize = scale.sp(26f)),
                    Modifier.padding(top = 2.su, bottom = 14.su),
                    maxLines = 1,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SessionFigure(sessionDuration(card.playedMillis / 1000), "This session")
                    val total = game.entry.totalPlayMillis
                    if (total > 0) {
                        Box(
                            Modifier
                                .padding(horizontal = 20.su)
                                .width(Lumen.strokes.divider)
                                .height(36.su)
                                .background(colors.ink25),
                        )
                        SessionFigure(sessionDuration(total / 1000), "Total")
                    }
                }
            }
            val logo = game.logoArt
            if (logo != null) {
                GameLogo(logo, Modifier.padding(start = 18.su).width(200.su).height(104.su))
            }
        }
    }
}

@Composable
private fun SessionFigure(value: String, label: String) {
    val type = Lumen.typography
    val scale = Lumen.scale
    Column {
        LText(value, type.bodyStrong.copy(fontSize = scale.sp(22f)), maxLines = 1)
        LText(label.uppercase(), type.badge, Modifier.padding(top = 2.su), color = Lumen.colors.inkAt(0.6f))
    }
}

/** A session's length, short enough to sit over its label: "Under 1 min", "26 min", "1 h 5 min". */
fun sessionDuration(seconds: Long): String {
    if (seconds < 60) return "Under 1 min"
    val hours = seconds / 3600
    val minutes = seconds % 3600 / 60
    if (hours == 0L) return "$minutes min"
    return "$hours h" + if (minutes > 0) " $minutes min" else ""
}

const val SESSION_CARD_TAG = "session_card"
private const val SESSION_CARD_WIDTH = 720f
private const val SESSION_CARD_MAX_SHARE = 0.5f
private const val SESSION_CARD_HEIGHT = 156f

/**
 * Selene's closing screen (`HomeNav.ShowClosingScreen`) while Close game ends the game: the game's art soft and dark
 * (blurred, 55 %, 1.1×), a radial veil, the square or cover tile (220, r26, a white edge), the logo or the name, and
 * "Closing game" with three pulsing dots; it fades in over 320 ms while the tile rises 18 su (520 ms),
 * and fades out over 450 ms once the game is gone.
 */
@Composable
fun ClosingScreenHost(game: GameView?, origin: ((String) -> LaunchOrigin?)? = null) {
    val shown = remember { mutableStateOf<GameView?>(null) }
    val alpha = remember { Animatable(0f) }
    val collapse = remember { Animatable(0f) }
    var collapseOrigin by remember { mutableStateOf<LaunchOrigin?>(null) }
    val reducedMotion = Lumen.motion.reduced

    if (game != null) shown.value = game
    val visible = game != null

    LaunchedEffect(visible, game?.id) {
        val current = shown.value
        if (visible) {
            collapseOrigin = null
            collapse.snapTo(0f)
            alpha.animateTo(1f, tween(320, easing = LumenEasing.CubicOut))
        } else if (current != null) {
            val resolved = if (!reducedMotion) origin?.invoke(current.id) else null
            if (resolved != null) {
                collapseOrigin = resolved
                collapse.animateTo(1f, tween(CLOSING_COLLAPSE_MS, easing = CubicInOutEasing))
            } else {
                alpha.animateTo(0f, tween(450, easing = CubicInOutEasing))
            }
            shown.value = null
            collapseOrigin = null
            collapse.snapTo(0f)
        }
    }

    val current = shown.value ?: return
    ClosingScreen(
        current,
        Modifier.graphicsLayer { this.alpha = alpha.value },
        collapseProgress = collapse.value,
        collapseOrigin = collapseOrigin,
    )
}

const val CLOSING_COLLAPSE_MS = 560

/** A darker foot for the loading and closing screens, so text over bright art reads. */
val ScreenFootVeil: Brush = Brush.verticalGradient(
    0.5f to Color.Transparent,
    1f to Color.Black.copy(alpha = 0.6f),
)

private val CubicInOutEasing = androidx.compose.animation.core.Easing { t ->
    if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).let { it * it * it } / 2f
}

@Composable
fun ClosingScreen(
    game: GameView,
    modifier: Modifier = Modifier,
    collapseProgress: Float = 0f,
    collapseOrigin: LaunchOrigin? = null,
) {
    val scale = Lumen.scale
    val type = Lumen.typography
    val lift = remember { androidx.compose.animation.core.Animatable(18f) }
    LaunchedEffect(game.id) {
        lift.animateTo(0f, tween(520, easing = androidx.compose.animation.core.Easing { 1f - (1f - it).let { r -> r * r * r * r * r } }))
    }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var containerScreenOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val p = collapseProgress.coerceIn(0f, 1f)
    val collapsing = collapseOrigin != null && p > 0f && containerSize.width > 0 && containerSize.height > 0
    val innerAlpha = if (collapsing) (1f - p / 0.55f).coerceIn(0f, 1f) else 1f
    val tileArtAlpha = if (collapsing) (p / 0.45f).coerceIn(0f, 1f) else 0f
    val cardEndAlpha = if (collapsing) (1f - ((p - 0.84f) / 0.16f)).coerceIn(0f, 1f) else 1f

    Box(
        modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                containerSize = coords.size
                containerScreenOrigin = coords.localToScreen(androidx.compose.ui.geometry.Offset.Zero)
            },
    ) {
        val cardModifier = if (collapsing) {
            val fullW = containerSize.width.toFloat()
            val fullH = containerSize.height.toFloat()
            val targetLeft = collapseOrigin.leftPx - containerScreenOrigin.x
            val targetTop = collapseOrigin.topPx - containerScreenOrigin.y
            Modifier
                .layout { measurable, _ ->
                    val w = lerp(fullW, collapseOrigin.widthPx, p).roundToInt().coerceAtLeast(1)
                    val h = lerp(fullH, collapseOrigin.heightPx, p).roundToInt().coerceAtLeast(1)
                    val placeable = measurable.measure(Constraints.fixed(w, h))
                    layout(placeable.width, placeable.height) {
                        val x = lerp(0f, targetLeft, p).roundToInt()
                        val y = lerp(0f, targetTop, p).roundToInt()
                        placeable.place(x, y)
                    }
                }
                .graphicsLayer {
                    this.alpha = cardEndAlpha
                    clip = true
                    shape = RoundedCornerShape(lerp(0f, collapseOrigin.cornerPx, p))
                }
        } else {
            Modifier.fillMaxSize()
        }
        Box(cardModifier.background(Color.Black).testTag(CLOSING_SCREEN_TAG)) {
            if (collapsing) {
                val tileArt = if (collapseOrigin.wide) game.wideGridArt ?: game.tileArt else game.tileArt
                ArtOrGeneratedCover(
                    game = game,
                    art = tileArt,
                    modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = tileArtAlpha },
                    decodeWidth = null,
                    decodeHeight = null,
                )
            }
            val art = game.heroArt ?: game.tileArt
            if (art != null && innerAlpha > 0f) {
                ArtImage(
                    art,
                    Modifier.fillMaxSize().graphicsLayer {
                        scaleX = 1.06f
                        scaleY = 1.06f
                        alpha = 0.7f * innerAlpha
                    }.blur(scale.dp(6f)),
                    decodeWidth = scale.px(480f).toInt(),
                )
            }
            if (innerAlpha > 0f) {
                // the loading screen's dim, so the two read as one picture
                Box(
                    Modifier.fillMaxSize().graphicsLayer { this.alpha = innerAlpha }.background(
                        Brush.radialGradient(0f to Color.Black.copy(alpha = 0x60 * 0.5f / 255f), 1f to Color.Black.copy(alpha = 0xE0 * 0.5f / 255f)),
                    ),
                )
                Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = innerAlpha }.background(ScreenFootVeil))
                Column(
                    Modifier
                        .align(Alignment.Center)
                        .graphicsLayer {
                            this.alpha = innerAlpha
                            translationY = scale.px(lift.value)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val tile = game.tileArt
                    if (tile != null) {
                        val tileShape = Lumen.shapes.tileFace
                        ArtImage(
                            tile,
                            Modifier
                                .size(220.su)
                                .lumenDropShadow(tileShape, Shadow(radius = scale.dp(46f), color = Color.Black, alpha = 0.65f))
                                .clip(tileShape)
                                .border(scale.strokeDp(2f), Color.White.copy(alpha = 0x40 / 255f), tileShape),
                            decodeWidth = scale.px(440f).toInt(),
                            decodeHeight = scale.px(440f).toInt(),
                            fallback = {},
                        )
                    }
                    val logo = game.logoArt
                    val title = @Composable {
                        LText(
                            game.title,
                            type.title.copy(fontSize = scale.sp(38f), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                            Modifier.padding(top = 34.su),
                            maxLines = 2,
                            color = Color.White,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                    if (logo != null) {
                        GameLogo(logo, Modifier.padding(top = 34.su).width(520.su).height(150.su), alignment = Alignment.Center, fallback = title)
                    } else {
                        title()
                    }
                    Row(Modifier.padding(top = 14.su), verticalAlignment = Alignment.CenterVertically) {
                        LText("Closing game", type.bodyLarge.copy(fontSize = scale.sp(24f)), color = Color.White.copy(alpha = 0xB8 / 255f))
                        val dots = rememberInfiniteTransition(label = "closingDots")
                        repeat(3) { i ->
                            val dot by dots.animateFloat(
                                initialValue = 0.25f,
                                targetValue = 1f,
                                animationSpec = infiniteRepeatable(
                                    tween(480, delayMillis = 0),
                                    repeatMode = RepeatMode.Reverse,
                                    initialStartOffset = androidx.compose.animation.core.StartOffset(i * 160),
                                ),
                                label = "closingDot$i",
                            )
                            Box(
                                Modifier
                                    .padding(start = (if (i == 0) 12f else 6f).su, top = 6.su)
                                    .size(7.su)
                                    .graphicsLayer { alpha = dot }
                                    .background(Color.White, Lumen.shapes.circle),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun lerp(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction

const val CLOSING_SCREEN_TAG = "closing_screen"

