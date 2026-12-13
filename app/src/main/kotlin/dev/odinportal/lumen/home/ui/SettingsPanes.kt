package dev.odinportal.lumen.home.ui
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animateFloatAsState

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import dev.odinportal.lumen.home.shell.ScreenFocus
import dev.odinportal.lumen.home.shell.lumenFocusable
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su

/** A category on the settings' first page, with its icon. */
@Immutable
data class SettingsPaneGroup(val key: String, val label: String, val icon: LumenIcon)

/**
 * The shade behind every settings page (Settings, its search, About, Hidden games...); the backdrop's veil and the rows'
 * glass keep the words clear.
 */
const val SETTINGS_SCRIM = 0.55f

/** Selene's `Ui.Rise(row, 40 + i * 40, 12, 260)` for the groups as the screen opens. */
private const val GROUP_RISE_DELAY = 40
private const val GROUP_RISE_STEP = 40
private const val GROUP_RISE_SU = 12f
private const val GROUP_RISE_MILLIS = 260

/** Selene's `Ui.Rise(row, i * 40, 10, 220)` for a group's rows as it is chosen. */
private const val ROW_RISE_STEP = 40
private const val ROW_RISE_SU = 10f
private const val ROW_RISE_MILLIS = 220

/** Rows further down than this rise with the last of them (they start off screen). */
private const val ROW_RISE_MAX_INDEX = 16

/**
 * How far one element of a staggered rise has got at [clockMs] of the whole rise ([endMs] long): 0 before its [delayMs],
 * eased out over [durationMs], and 1 for everything once the rise is over.
 */
internal fun riseProgress(clockMs: Float, delayMs: Int, durationMs: Int, endMs: Float): Float {
    if (clockMs >= endMs) return 1f
    return LumenEasing.CubicOut.transform(((clockMs - delayMs) / durationMs).coerceIn(0f, 1f))
}

/** Fades this in and lifts it [distancePx] as [clock] runs (read while drawing, so the rise never recomposes). */
private fun Modifier.rise(clock: Animatable<Float, AnimationVector1D>, endMs: Float, delayMs: Int, durationMs: Int, distancePx: Float): Modifier =
    graphicsLayer {
        val p = riseProgress(clock.value, delayMs, durationMs, endMs)
        alpha = p
        translationY = (1f - p) * distancePx
    }

/**
 * The group column's height: what stays (the title's and the group names' lines) and what shrinks on a short screen (the
 * top margin, the rows' padding and the gaps), so the last group stays clear of the hints. The column scrolls past that.
 */
private const val SIDE_SU = 120f
private const val SIDE_NARROW_SU = 48f
private const val GROUP_COLUMN_SU = 400f
private const val GROUP_COLUMN_NARROW_SU = 300f
private const val GROUP_COLUMN_FIXED_SU = 422f
private const val GROUP_COLUMN_GAPS_SU = 440f

/**
 * Selene's settings (`SettingsScreen`): a 400-wide column of groups on the left, the chosen group's rows on the right under
 * its name. [inRows] says where the focus is: the chosen group is filled while the focus is on the groups, and dimmed to a
 * soft ink while it is in the rows. [rightContent], when given, takes the right pane's place (an empty group's look).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsPanes(
    title: String,
    groups: List<SettingsPaneGroup>,
    chosenKey: String,
    inRows: Boolean,
    focus: ScreenFocus,
    onGroupFocused: (String) -> Unit,
    onGroupActivated: (String) -> Unit,
    rowsTitle: String,
    items: List<SettingsItem>,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    rightContent: (@Composable () -> Unit)? = null,
    /** Bumped each time a group is chosen by moving to it: its rows rise in, one after another. */
    rowsGeneration: Int = 0,
    /** A choice's list, open over its value. */
    picker: ChoicePickerState? = null,
    onOpenChoice: (SettingsItem.Choice) -> Unit = {},
    onPick: (Int) -> Unit = {},
    onClosePicker: () -> Unit = {},
) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val reduced = Lumen.motion.reduced
    // the lines grow with the text size beyond the default (Lumen's Text size above 115 %, Android's font size above
    // 100 %), so the gaps give way for them
    val textGrowth = (scale.textMultiplier * LocalDensity.current.fontScale / dev.odinportal.lumen.core.settings.TextSize.P115.multiplier).coerceAtLeast(1f)
    val k = ((scale.viewHeightSu - LumenSpacing.HINT_BAR_HEIGHT - GROUP_COLUMN_FIXED_SU * textGrowth) / GROUP_COLUMN_GAPS_SU).coerceIn(0.5f, 1f)
    val groupsEnd = (GROUP_RISE_DELAY + groups.size * GROUP_RISE_STEP + GROUP_RISE_MILLIS).toFloat()
    val groupsClock = remember { Animatable(if (reduced) groupsEnd else 0f) }
    LaunchedEffect(Unit) {
        if (groupsClock.value < groupsEnd) groupsClock.animateTo(groupsEnd, tween(groupsEnd.toInt(), easing = LinearEasing))
    }
    val rowsEnd = (minOf(items.size, ROW_RISE_MAX_INDEX) * ROW_RISE_STEP + ROW_RISE_MILLIS).toFloat()
    val rowsClock = remember { Animatable(Float.MAX_VALUE) }
    LaunchedEffect(rowsGeneration, inRows) {
        if (rowsGeneration == 0 || reduced || !inRows) return@LaunchedEffect
        rowsClock.snapTo(0f)
        rowsClock.animateTo(rowsEnd, tween(rowsEnd.toInt(), easing = LinearEasing))
    }
    val groupRisePx = scale.px(GROUP_RISE_SU)
    val rowRisePx = scale.px(ROW_RISE_SU)
    var origin by remember { mutableStateOf(Offset.Zero) }
    // 0: the categories' page, 1: the chosen category's page; both stay composed (the focus moves between them)
    val page by animateFloatAsState(
        if (inRows) 1f else 0f,
        if (reduced) snap() else tween(PAGE_MILLIS, easing = LumenEasing.CubicOut),
        label = "settingsPage",
    )
    val pageShiftPx = scale.px(PAGE_SHIFT_SU)
    Box(
        modifier
            .fillMaxSize()
            .background(colors.scrimAt(SETTINGS_SCRIM))
            .onGloballyPositioned { origin = it.positionInRoot() },
    ) {
        // the margins give way on a narrow panel (4:3, near-square), so the rows keep room for their labels
        val side = scale.byWidth(SIDE_NARROW_SU, SIDE_SU)
        val listStart = scale.byWidth(SIDE_NARROW_SU, LIST_START_SU)
        val top = (PAGE_TOP_SU * k).su
        // the categories (the PS5's Settings list): the title, then one row per category under it
        Column(
            Modifier
                .fillMaxSize()
                .hiddenPage(inRows)
                .graphicsLayer {
                    alpha = 1f - page
                    translationX = -page * pageShiftPx
                }
                .padding(top = top),
        ) {
            LText(title, type.screenTitle, Modifier.padding(start = side.su, bottom = (26f * k).su))
            val groupsScroll = rememberScrollState()
            val groupsFadePx = scale.px(LumenSpacing.S40)
            val lastKey = groups.lastOrNull()?.key
            val firstKey = groups.firstOrNull()?.key
            val groupsGlide = rememberGlideHighlight()
            val groupsFades = rememberEdgeFades(groupsGlide, groupsFadePx) { groupsScroll.value }
            LaunchedEffect(chosenKey, groupsScroll.maxValue) {
                when (chosenKey) {
                    lastKey -> groupsScroll.animateScrollTo(groupsScroll.maxValue)
                    firstKey -> groupsScroll.animateScrollTo(0)
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    // the list sits centred, the same margin each side (the title keeps to the page's left margin)
                    .padding(start = listStart.su, end = listStart.su, bottom = LumenSpacing.HINT_BAR_HEIGHT.su)
                    // the column scrolls by touch too: the outline stays inside it, never over the title
                    .glideHost(groupsGlide, SETTINGS_OUTLINE_RADIUS_SU, clipToBounds = true)
                    .thinScrollbar {
                        val max = groupsScroll.maxValue
                        if (max <= 0 || max == Int.MAX_VALUE) {
                            null
                        } else {
                            val view = groupsScroll.viewportSize.toFloat()
                            val share = view / (view + max)
                            share to groupsScroll.value.toFloat() / max
                        }
                    }
                    .fillMaxWidth()
                    .onSizeChanged { groupsFades.heightPx = it.height.toFloat() }
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        // (each fade starts past the focused category where that reaches into it: it never dims the focused row)
                        val bottomStart = size.height - groupsFadePx + groupsFades.bottom.value
                        if (groupsScroll.canScrollForward && bottomStart < size.height) {
                            drawRect(
                                brush = Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = bottomStart, endY = size.height),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                        val topEnd = groupsFadePx - groupsFades.top.value
                        if (groupsScroll.canScrollBackward && topEnd > 0f) {
                            drawRect(
                                brush = Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = 0f, endY = topEnd),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                    }
                    .verticalScroll(groupsScroll),
            ) {
                // room for the focused row's outline at either end
                Spacer(Modifier.height(GROUP_EDGE_ROOM_SU.su))
                groups.forEachIndexed { index, group ->
                    SettingsGroupRow(
                        group = group,
                        chosen = group.key == chosenKey,
                        inRows = inRows,
                        focus = focus,
                        k = k,
                        divider = index < groups.lastIndex,
                        glide = groupsGlide,
                        onFocused = { onGroupFocused(group.key) },
                        onActivate = { onGroupActivated(group.key) },
                        modifier = Modifier.rise(groupsClock, groupsEnd, GROUP_RISE_DELAY + index * GROUP_RISE_STEP, GROUP_RISE_MILLIS, groupRisePx),
                        appear = { riseProgress(groupsClock.value, GROUP_RISE_DELAY + index * GROUP_RISE_STEP, GROUP_RISE_MILLIS, groupsEnd) },
                    )
                }
                Spacer(Modifier.height(GROUP_EDGE_ROOM_SU.su))
            }
        }
        // the chosen category's page: its name as the title, its rows under it
        Column(
            Modifier
                .fillMaxSize()
                .hiddenPage(!inRows)
                .graphicsLayer {
                    alpha = page
                    translationX = (1f - page) * pageShiftPx
                }
                .panelBlurSource(PANEL_SOURCE_SCREEN)
                .padding(top = top),
        ) {
            LText(rowsTitle, type.screenTitle, Modifier.padding(start = side.su, bottom = (26f * k).su))
            val rowsGlide = rememberGlideHighlight()
            Box(
                Modifier
                    .weight(1f)
                    .padding(start = listStart.su, end = listStart.su)
                    // the outline stays inside the list, never over the title (user, 2026-12-07)
                    .glideHost(rowsGlide, SETTINGS_OUTLINE_RADIUS_SU, clipToBounds = true)
                    .then(if (rightContent == null) Modifier.thinScrollbar(footSu = LumenSpacing.HINT_BAR_HEIGHT + LumenSpacing.S40) { lazyScrollShare(listState) } else Modifier),
            ) {
                if (rightContent != null) {
                    Box(Modifier.rise(rowsClock, rowsEnd, 0, ROW_RISE_MILLIS, rowRisePx)) { rightContent() }
                } else {
                    SettingsRows(
                        items,
                        focus,
                        listState,
                        picker,
                        onOpenChoice,
                        rowsGlide,
                        appear = { index -> { riseProgress(rowsClock.value, minOf(index, ROW_RISE_MAX_INDEX) * ROW_RISE_STEP, ROW_RISE_MILLIS, rowsEnd) } },
                    ) { index ->
                        Modifier.rise(rowsClock, rowsEnd, minOf(index, ROW_RISE_MAX_INDEX) * ROW_RISE_STEP, ROW_RISE_MILLIS, rowRisePx)
                    }
                }
            }
        }
        ChoiceListHost(picker, origin, onPick, onClosePicker)
    }
}

/** The page off screen keeps its focus targets but takes no taps: they would land on rows nobody can see. */
private fun Modifier.hiddenPage(hidden: Boolean): Modifier =
    if (!hidden) {
        this
    } else {
        // (nor is it read out: it is see-through)
        zIndex(-1f).semantics { hideFromAccessibility() }.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
    }

private const val PAGE_MILLIS = 240
private const val PAGE_SHIFT_SU = 60f
private const val PAGE_TOP_SU = 64f

/** Where the lists start, under the title (the PS5's indented list). */
private const val LIST_START_SU = 300f

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SettingsRows(
    items: List<SettingsItem>,
    focus: ScreenFocus,
    listState: LazyListState,
    picker: ChoicePickerState?,
    onOpenChoice: (SettingsItem.Choice) -> Unit,
    glide: GlideHighlight,
    /** How far row i has risen in (0 to 1), read while drawing: its outline comes in with it. */
    appear: (Int) -> () -> Float,
    rise: (Int) -> Modifier,
) {
    val scale = Lumen.scale
    val footPx = scale.px(LumenSpacing.HINT_BAR_HEIGHT + LumenSpacing.S40)
    val bringIntoViewSpec = remember(footPx, listState) { ClearOfFootBringIntoViewSpec(footPx, listState) }
    val fadeStartPx = scale.px(LumenSpacing.HINT_BAR_HEIGHT + LumenSpacing.S80)
    val fadeEndPx = scale.px(LumenSpacing.HINT_BAR_HEIGHT / 2f)
    val fadeShift = rememberFadeShift(glide, fadeStartPx, fadeEndPx) { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
    // once a scroll settles (a jump from the search, a group opened on its last row), nothing stays cut across the top
    LaunchedEffect(listState, footPx) {
        snapshotFlow { if (listState.isScrollInProgress) 0f else wholeTopCorrection(listState.layoutInfo, focus.focusedKey, footPx) }
            .collect { distance -> if (distance != 0f) listState.scrollBy(distance) }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoViewSpec) {
        LazyColumn(
            state = listState,
            userScrollEnabled = false,
            modifier = Modifier
                .fillMaxSize()
                .testTag(SETTINGS_ROWS_TAG)
                .rowSwipe(items, focus, listState)
                .onSizeChanged { fadeShift.heightPx = it.height.toFloat() }
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    // (starting under the focused row when it reaches into the fade: it never dims the focused row)
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Black,
                            1f to Color.Transparent,
                            startY = size.height - fadeStartPx + fadeShift.shift.value,
                            endY = size.height - fadeEndPx,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                },
            // the last row stops on the list's foot, where the scrollbar ends (user, 2026-12-07: no gap under it at the end)
            contentPadding = PaddingValues(bottom = (LumenSpacing.HINT_BAR_HEIGHT + LumenSpacing.S40).su),
            verticalArrangement = Arrangement.spacedBy(LumenSpacing.S8.su),
        ) {
            itemsIndexed(items, key = { _, item -> item.key }) { index, item ->
                if (item is SettingsItem.Header) {
                    SettingsSectionHeading(item.title, first = index == 0, modifier = rise(index))
                } else {
                    SettingsRow(
                        item,
                        focus,
                        rise(index),
                        onOpenChoice = onOpenChoice,
                        glideAppear = appear(index),
                        onValueBounds = if (picker?.key == item.key) ({ picker.anchor = it }) else null,
                        glide = glide,
                        captionOnFocus = true,
                    )
                }
            }
        }
    }
}

/** A choice's list while it is open (Selene's `ChoiceList`): [index] is the highlighted one, [current] the value now. */
@Stable
class ChoicePickerState(
    val key: String,
    val options: List<String>,
    val current: Int,
    /** A picture of the highlighted option beside the list (Settings > Layout's sketch of each layout). */
    val preview: (@Composable (Int) -> Unit)? = null,
) {
    var index by mutableIntStateOf(current.coerceIn(0, (options.size - 1).coerceAtLeast(0)))

    /** Where the choice's value sits on screen (root coordinates), once laid out. */
    var anchor by mutableStateOf<Rect?>(null)

    /** Up / Down: false at either end. */
    fun move(step: Int): Boolean {
        val next = index + step
        if (next !in options.indices) return false
        index = next
        return true
    }
}

internal const val SETTINGS_ROWS_TAG = "settings:rows"

/** Space above the first group and below the last, for a focused group's highlight and glow. */
private const val GROUP_EDGE_ROOM_SU = 16f

private const val CHOICE_ROW_SU = 46f
private const val CHOICE_PAD_SU = 6f
private const val CHOICE_EDGE_SU = 40f

/**
 * A choice's dropdown (the PS5's): a dark square panel beside the value, right edges lined up (20 past it) and the current
 * choice level with the row, kept on the screen, everything else dimmed. A check marks the current choice; the highlighted
 * one has the moving outline. It comes and goes with [ModalMotion] (the last list stays while it fades out). A tap
 * picks; a tap outside closes.
 */
@Composable
private fun ChoiceListHost(picker: ChoicePickerState?, origin: Offset, onPick: (Int) -> Unit, onClose: () -> Unit) {
    val open = picker?.anchor != null
    val modal = rememberModalState(open)
    val last = remember { mutableStateOf<ChoicePickerState?>(null) }
    if (open) last.value = picker
    if (!modal.visible) return
    val shown = (if (open) picker else last.value) ?: return
    val anchor = shown.anchor ?: return
    // (read when tapped: a list fading out takes no taps)
    if (shown.preview != null) {
        PreviewPicker(shown, modal, onPick = { if (modal.entering) onPick(it) })
    } else {
        ChoiceList(shown, anchor.translate(-origin), modal, onPick = { if (modal.entering) onPick(it) }, onClose = { if (modal.entering) onClose() })
    }
}

/**
 * A choice shown as itself (Settings > Layout, user 2026-12-07: "lets not even make it a dropdown since this is a
 * fullscreen"): the highlighted option's preview fills the screen, the options in a row of pills along the bottom,
 * Left / Right move, A picks, B closes. A tap on a pill picks it.
 */
@Composable
private fun PreviewPicker(state: ChoicePickerState, modal: ModalState, onPick: (Int) -> Unit) {
    val colors = Lumen.colors
    val glide = rememberGlideHighlight()
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = modal.shown }) {
        state.preview?.invoke(state.index)
        // a shade at the foot so the row reads over any screenshot
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(PREVIEW_SHADE_SU.su)
                .background(Brush.verticalGradient(0f to Color.Transparent, 1f to colors.scrimAt(0.85f))),
        )
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = (LumenSpacing.HINT_BAR_HEIGHT + PREVIEW_ROW_LIFT_SU).su)
                .background(colors.panelGlassOverControls, RoundedCornerShape(PREVIEW_ROW_RADIUS_SU.su))
                .border(1.dp, colors.inkAt(0.12f), RoundedCornerShape(PREVIEW_ROW_RADIUS_SU.su))
                .glideHost(glide, SETTINGS_OUTLINE_RADIUS_SU)
                .padding(CHOICE_PAD_SU.su)
                .testTag(ChoiceListKeys.LIST),
            horizontalArrangement = Arrangement.spacedBy(6.su),
        ) {
            state.options.forEachIndexed { i, name ->
                val on = i == state.index
                Row(
                    Modifier
                        .height(CHOICE_ROW_SU.su)
                        .glideTarget(glide, i, on)
                        .pointerInput(i) { detectTapGestures { onPick(i) } }
                        .testTag(ChoiceListKeys.option(i))
                        .padding(horizontal = 22.su),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (i == state.current) {
                        TickGlyph(colors.ink, Modifier.testTag(ChoiceListKeys.CHECK))
                        Spacer(Modifier.width(8.su))
                    }
                    LText(name, Lumen.typography.label, color = if (on) colors.ink else colors.inkAt(0.75f))
                }
            }
        }
    }
}

private const val PREVIEW_SHADE_SU = 320f
private const val PREVIEW_ROW_LIFT_SU = 24f
private const val PREVIEW_ROW_RADIUS_SU = 14f

@Composable
private fun ChoiceList(state: ChoicePickerState, anchor: Rect, modal: ModalState, onPick: (Int) -> Unit, onClose: () -> Unit) {
    val colors = Lumen.colors
    val scale = Lumen.scale
    val glide = rememberGlideHighlight()
    val shape = RoundedCornerShape(SETTINGS_OUTLINE_RADIUS_SU.su)
    val dim = colors.scrimAt(CHOICE_DIM)
    Layout(
        content = {
            Column(
                Modifier
                    .modalPanel(modal, fade = true)
                    .widthIn(min = maxOf(220f * scale.pxPerSu, anchor.width + 40f * scale.pxPerSu).let { with(LocalDensity.current) { it.toDp() } })
                    // as wide as the longest option, so every highlight spans the whole list
                    .width(IntrinsicSize.Max)
                    // opaque: the list sits over its own rows' controls, which mustn't read through
                    .background(colors.panelGlassOverControls, shape)
                    .border(1.dp, colors.inkAt(0.1f), shape)
                    .glideHost(glide, SETTINGS_OUTLINE_RADIUS_SU)
                    .padding(CHOICE_PAD_SU.su)
                    .testTag(ChoiceListKeys.LIST),
            ) {
                state.options.forEachIndexed { i, name ->
                    val on = i == state.index
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(CHOICE_ROW_SU.su)
                            .glideTarget(glide, i, on)
                            .pointerInput(i) { detectTapGestures { onPick(i) } }
                            .testTag(ChoiceListKeys.option(i))
                            .padding(start = 12.su, end = 24.su, bottom = 2.su),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(34.su)) { if (i == state.current) TickGlyph(colors.ink, Modifier.testTag(ChoiceListKeys.CHECK)) }
                        LText(name, Lumen.typography.label, Modifier.weight(1f, fill = false), color = if (on) colors.ink else colors.inkAt(0.85f))
                    }
                }
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .drawBehind { drawRect(dim, alpha = modal.shown) }
            .pointerInput(Unit) { detectTapGestures { onClose() } },
    ) { measurables, constraints ->
        val panel = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
        val edge = scale.px(CHOICE_EDGE_SU)
        val row = scale.px(CHOICE_ROW_SU)
        val left = (anchor.right - panel.width + scale.px(20f)).coerceAtLeast(scale.px(20f))
        // placed once, from the value chosen when it opened: the list stays still and only the highlight moves (it used
        // to follow the highlight, so the whole list slid on every Up / Down)
        val top = anchor.center.y - scale.px(CHOICE_PAD_SU) - row / 2f - state.current * row
        // kept above the hint bar (QA 2026-12-05: a six-choice list on the last row ran over it)
        val floor = constraints.maxHeight - scale.px(LumenSpacing.HINT_BAR_HEIGHT)
        val clamped = top.coerceIn(edge, (floor - panel.height).coerceAtLeast(edge))
        layout(constraints.maxWidth, constraints.maxHeight) { panel.place(left.toInt(), clamped.toInt()) }
    }
}

/** Between a dropdown and its preview. */
private const val PREVIEW_GAP_SU = 28f

/** How dark everything but an open dropdown goes. */
private const val CHOICE_DIM = 0.6f

object ChoiceListKeys {
    const val LIST = "choice_list"
    /** The check on the current choice. */
    const val CHECK = "choice_list:check"
    fun option(index: Int) = "choice_list:$index"
}

@Composable
private fun TickGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(20.su)) {
        val w = size.width
        val h = size.height
        val tick = Path().apply {
            moveTo(w * 0.2f, h * 0.52f)
            lineTo(w * 0.42f, h * 0.72f)
            lineTo(w * 0.8f, h * 0.3f)
        }
        drawPath(tick, color, style = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Selene's section heading over its first row: sentence case, 17 SemiBold, in the accent colour. */
@Composable
private fun SettingsSectionHeading(title: String, first: Boolean, modifier: Modifier = Modifier) {
    LText(
        title,
        Lumen.typography.chip,
        modifier.padding(start = 8.su, top = (if (first) 0f else 18f).su, bottom = 2.su),
        color = Lumen.colors.accentInk,
    )
}

/**
 * A category (the PS5's Settings list): its icon and name on a plain row with a thin line under it; the focused one is
 * outlined.
 */
@Composable
private fun SettingsGroupRow(
    group: SettingsPaneGroup,
    chosen: Boolean,
    inRows: Boolean,
    focus: ScreenFocus,
    k: Float,
    divider: Boolean,
    glide: GlideHighlight,
    onFocused: () -> Unit,
    onActivate: () -> Unit,
    modifier: Modifier = Modifier,
    /** How far the row has risen in (0 to 1), read while drawing: the outline comes in with it, not before. */
    appear: () -> Float = { 1f },
) {
    val colors = Lumen.colors
    val focused = chosen && !inRows
    val look = remember(appear) { GlideLook(live = true, alpha = appear) }
    val line = colors.inkAt(0.12f)
    val labelStartPx = Lumen.scale.px(GROUP_PAD_SU + GROUP_ICON_SU + GROUP_ICON_GAP_SU)
    val dividerEndPx = Lumen.scale.px(GROUP_DIVIDER_END_SU)
    Row(
        // inside the rise, live (measured while drawing, its alpha reading the rise): the outline rises and fades in with
        // the row instead of waiting at its place before the row is there (user, 2026-12-07)
        Modifier
            .then(modifier)
            .glideTarget(glide, group.key, focused, look)
            .fillMaxWidth()
            .drawBehind {
                // from the label on, as on the PS5 (not under the icon)
                if (divider && !focused) drawLine(line, Offset(labelStartPx, size.height), Offset(size.width - dividerEndPx, size.height), strokeWidth = 1.dp.toPx())
            }
            .lumenFocusable(focus, group.key, onActivate, onFocusChanged = { if (it) onFocused() })
            .padding(horizontal = GROUP_PAD_SU.su, vertical = (19f * k).su),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LumenIconImage(group.icon, if (focused) colors.ink else colors.ink85, Modifier.size(GROUP_ICON_SU.su))
        Spacer(Modifier.width(GROUP_ICON_GAP_SU.su))
        LText(group.label, Lumen.typography.bodyLarge, color = if (focused) colors.ink else colors.ink85)
    }
}

private const val GROUP_PAD_SU = 22f
private const val GROUP_ICON_SU = 30f
private const val GROUP_ICON_GAP_SU = 22f
private const val GROUP_DIVIDER_END_SU = 14f

/** The PS5's scrollbar: a thin light line just right of the list, its thumb brighter. */
private const val SCROLLBAR_WIDTH_SU = 3f
private const val SCROLLBAR_GAP_SU = 16f

/**
 * A thin scrollbar just past this layout's right edge, down its height less [footSu]. [thumb] gives the thumb's share of
 * the track and how far along it is (0 to 1), or null when nothing scrolls; it is read while drawing, so scrolling never
 * recomposes.
 */
@Composable
internal fun Modifier.thinScrollbar(footSu: Float = 0f, contentEndPx: (() -> Float?)? = null, thumb: () -> Pair<Float, Float>?): Modifier {
    val scale = Lumen.scale
    val track = Lumen.colors.inkAt(0.12f)
    val knob = Lumen.colors.inkAt(0.5f)
    val widthPx = scale.px(SCROLLBAR_WIDTH_SU)
    val gapPx = scale.px(SCROLLBAR_GAP_SU)
    val footPx = scale.px(footSu)
    return drawWithContent {
        drawContent()
        val (share, at) = thumb() ?: return@drawWithContent
        val x = size.width + gapPx
        // [contentEndPx]: where the content ends on screen; the track stops there rather than run on past the last row
        val end = contentEndPx?.invoke()?.coerceIn(0f, size.height) ?: size.height
        val height = minOf(size.height - footPx, end)
        if (height <= 0f) return@drawWithContent
        drawRect(track, Offset(x, 0f), androidx.compose.ui.geometry.Size(widthPx, height))
        val thumbHeight = (height * share.coerceIn(0.05f, 1f))
        val top = (height - thumbHeight) * at.coerceIn(0f, 1f)
        drawRect(knob, Offset(x, top), androidx.compose.ui.geometry.Size(widthPx, thumbHeight))
    }
}

/** A plain scroll's thumb: its share of the track and how far along it is; null when nothing scrolls. */
internal fun scrollShare(state: androidx.compose.foundation.ScrollState): Pair<Float, Float>? {
    val max = state.maxValue
    if (max <= 0 || max == Int.MAX_VALUE) return null
    val view = state.viewportSize.toFloat()
    return view / (view + max) to state.value.toFloat() / max
}

/** A grid's thumb from its laid-out tiles, a row being [columns] tiles (as [lazyScrollShare]). */
internal fun lazyGridScrollShare(state: androidx.compose.foundation.lazy.grid.LazyGridState, columns: Int): Pair<Float, Float>? {
    if (!state.canScrollForward && !state.canScrollBackward) return null
    val info = state.layoutInfo
    val visible = info.visibleItemsInfo
    if (visible.isEmpty() || info.totalItemsCount == 0 || columns < 1) return null
    val pitch = visible.first().size.height + info.mainAxisItemSpacing
    val rows = (info.totalItemsCount + columns - 1) / columns
    val content = (pitch * rows - info.mainAxisItemSpacing + info.beforeContentPadding + info.afterContentPadding).toFloat()
    val view = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
    if (content <= view || pitch <= 0) return null
    val scrolled = (state.firstVisibleItemIndex / columns) * pitch + state.firstVisibleItemScrollOffset
    val at = when {
        !state.canScrollForward -> 1f
        !state.canScrollBackward -> 0f
        else -> (scrolled / (content - view)).coerceIn(0f, 0.98f)
    }
    return (view / content) to at
}

/** A lazy list's thumb from its laid-out rows (their average height stands in for the rows not laid out). */
internal fun lazyScrollShare(state: LazyListState): Pair<Float, Float>? {
    if (!state.canScrollForward && !state.canScrollBackward) return null
    val info = state.layoutInfo
    val visible = info.visibleItemsInfo
    if (visible.isEmpty() || info.totalItemsCount == 0) return null
    val average = visible.sumOf { it.size }.toFloat() / visible.size
    val content = average * info.totalItemsCount + info.afterContentPadding + info.beforeContentPadding
    val view = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
    if (content <= view) return null
    val scrolled = state.firstVisibleItemIndex * average + state.firstVisibleItemScrollOffset
    // the average height is only an estimate (headers are shorter than rows): pin the thumb to the ends it has reached,
    // so at the bottom it sits on the track's foot instead of a sliver above it (QA 2026-12-07)
    val at = when {
        !state.canScrollForward -> 1f
        !state.canScrollBackward -> 0f
        else -> (scrolled / (content - view)).coerceIn(0f, 0.98f)
    }
    return (view / content) to at
}

/** The outline round the focused settings row, as on the PS5: square. */
internal const val SETTINGS_OUTLINE_RADIUS_SU = FOCUS_GLOW_RADIUS_SU

/** How long a scroll fade takes to make way for the focused row, or come back. */
internal const val EDGE_FADE_MILLIS = 150

/**
 * How far a list's scroll fade at each end gives way for the focused row, in px (0: the whole fade), with the list's
 * height (set from its layout).
 */
@Stable
internal class EdgeFades {
    val top = Animatable(0f)
    val bottom = Animatable(0f)
    var heightPx by mutableFloatStateOf(0f)
}

/**
 * How far the [fadePx] fade at the list's top or bottom gives way for the outlined row ([focused], list coordinates): the
 * top fade ends above it and the bottom one starts under it, so only the part it actually reaches into goes.
 */
internal fun edgeFadeCut(focused: Rect?, heightPx: Float, fadePx: Float, top: Boolean): Float {
    if (focused == null || focused.isEmpty || heightPx <= 0f) return 0f
    val over = if (top) fadePx - focused.top else focused.bottom - (heightPx - fadePx)
    return over.coerceIn(0f, fadePx)
}

/**
 * The [fadePx] fades at a list's ends, each giving way only as far as [glide]'s focused row reaches into it (user,
 * 2026-12-07: the fade dimmed the focused row at the edge, then vanished while the row was clear of it). Follows where the
 * row is now, not where it was when the focus moved (before its list scrolled or its rise ended): [scroll] reads the list's
 * scroll so a scroll measures again. The fades are read while drawing.
 */
@Composable
internal fun rememberEdgeFades(glide: GlideHighlight, fadePx: Float, scroll: () -> Any?): EdgeFades {
    val fades = remember { EdgeFades() }
    val currentScroll by rememberUpdatedState(scroll)
    LaunchedEffect(glide, fadePx) {
        snapshotFlow {
            currentScroll()
            val focused = glide.liveTarget()
            edgeFadeCut(focused, fades.heightPx, fadePx, top = true) to edgeFadeCut(focused, fades.heightPx, fadePx, top = false)
        }.collectLatest { (top, bottom) ->
            coroutineScope {
                launch { fades.top.animateTo(top, tween(EDGE_FADE_MILLIS)) }
                launch { fades.bottom.animateTo(bottom, tween(EDGE_FADE_MILLIS)) }
            }
        }
    }
    return fades
}

/** How far down a bottom fade starts, in px, so it begins under the focused row ([focused], list coordinates). */
internal fun fadeShiftFor(focused: Rect?, heightPx: Float, fadeStartPx: Float, fadeEndPx: Float): Float {
    if (focused == null || focused.isEmpty || heightPx <= 0f) return 0f
    val over = focused.bottom - (heightPx - fadeStartPx)
    // (the fade keeps some length: it never becomes a hard edge)
    return over.coerceIn(0f, ((fadeStartPx - fadeEndPx) * 0.6f).coerceAtLeast(0f))
}

/** A bottom fade's start, moved under the focused row while that row reaches into it. */
@Stable
internal class FadeShift {
    val shift = Animatable(0f)
    var heightPx by mutableFloatStateOf(0f)
}

/** [rememberEdgeFades]'s live measure, for a bottom fade that moves under the focused row. */
@Composable
internal fun rememberFadeShift(glide: GlideHighlight, fadeStartPx: Float, fadeEndPx: Float, scroll: () -> Any?): FadeShift {
    val fade = remember { FadeShift() }
    val currentScroll by rememberUpdatedState(scroll)
    LaunchedEffect(glide, fadeStartPx, fadeEndPx) {
        snapshotFlow {
            currentScroll()
            fadeShiftFor(glide.liveTarget(), fade.heightPx, fadeStartPx, fadeEndPx)
        }
            .collectLatest { fade.shift.animateTo(it, tween(EDGE_FADE_MILLIS)) }
    }
    return fade
}
