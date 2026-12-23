package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.ui.StripFit
import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.home.theme.forLogoFallback
import dev.odinportal.lumen.home.ui.clipToMargins
import dev.odinportal.lumen.home.shell.LocalInputDispatch
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.swipeSteps
import dev.odinportal.lumen.core.settings.HomeBackground
import dev.odinportal.lumen.core.library.GameSource
import androidx.compose.runtime.State
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.odinportal.lumen.home.ui.SpotlightCardTile
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LaunchOrigin
import dev.odinportal.lumen.home.shell.ScreenFocus
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.LumenFocus
import dev.odinportal.lumen.home.theme.LumenShapes
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.ActionPill
import dev.odinportal.lumen.home.ui.ArtImage
import dev.odinportal.lumen.home.ui.BackgroundStage
import dev.odinportal.lumen.home.ui.EasedScrim
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.NowPlayingChip
import dev.odinportal.lumen.home.ui.LocalChrome
import dev.odinportal.lumen.home.ui.MediaTile
import dev.odinportal.lumen.home.ui.SpotlightTile
import dev.odinportal.lumen.home.ui.Stat
import dev.odinportal.lumen.home.ui.StatRow
import dev.odinportal.lumen.home.ui.ExpandedSpotlightArtwork
import dev.odinportal.lumen.home.ui.SPOTLIGHT_ARTWORK_EXTRA_SHIFT_SU
import dev.odinportal.lumen.home.ui.SPOTLIGHT_ARTWORK_HEIGHT
import dev.odinportal.lumen.home.ui.SPOTLIGHT_ARTWORK_WIDTH
import dev.odinportal.lumen.home.ui.glideHost
import dev.odinportal.lumen.home.ui.rememberGlideHighlight
import dev.odinportal.lumen.home.ui.animateTileShift
import dev.odinportal.lumen.home.ui.spotlightTileShiftPx
import dev.odinportal.lumen.home.ui.easedScrim
import dev.odinportal.lumen.home.ui.label
import dev.odinportal.lumen.home.ui.shadeStrength
import kotlin.math.roundToInt

/**
 * Spotlight's vertical layout for the canvas height in su. At 1080 it is Selene's (strip peeking from 773); at the
 * handheld's 864 the block and strip are recomposed so the strip still peeks at the foot.
 */
internal data class SpotlightLayout(val stripTop: Float, val blockBottom: Float, val logoSlot: Float, val liftSu: Float)

internal fun spotlightLayout(widthSu: Float, heightSu: Float): SpotlightLayout {
    val peek = when {
        heightSu >= 1000f -> 307f
        heightSu >= 840f -> 150f
        else -> 64f
    }
    val logoSlot = when {
        heightSu >= 1000f -> 170f
        heightSu >= 840f -> 150f
        else -> 110f
    }
    val stripTop = heightSu - peek
    val fullyVisibleTop = heightSu - LumenSpacing.HINT_BAR_HEIGHT - SHOT_HEIGHT - LumenSpacing.S26
    return SpotlightLayout(stripTop, stripTop - 28f, logoSlot, maxOf(SELENE_STRIP_LIFT, stripTop - fullyVisibleTop))
}

/** `HomeNav.cs` NewsSlide: focusing the strip slides the page up this far (more when the strip sits lower). */
private const val SELENE_STRIP_LIFT = 190f
/** Selene's Spotlight strip (`Main.xaml` SeleneShotTileStyle): up to six 448 x 252 shots, 22 apart, scrolling. */
private const val MAX_SHOTS = 6
private const val SHOT_WIDTH = 448f
/** Room past a strip's margins for a focused item's ring and growth. */
internal const val STRIP_RING_SU = 14f
private const val SHOT_HEIGHT = 252f

/** How far above the hint bar the foot shade starts easing in over the peeking strip. */
private const val SPOTLIGHT_FOOT_RISE = 120f

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SpotlightContent(
    controller: ShellController,
    games: List<GameView>,
    focus: ScreenFocus,
    selection: Selection,
    focusedTileIndex: MutableIntState,
    cards: List<SpotlightCard> = emptyList(),
    /** The games the cards' figures count: the whole library as All shows it. */
    cardGames: List<GameView> = games,
    rowKey: Any? = null,
    rowStep: Int = 0,
    rowStart: Int = 0,
    /** A drag or fling along the row (touch): +1 the next item, -1 the previous one, as Right / Left. */
    onRowStep: (Int) -> Unit = {},
    /** The focus key of the card or game being moved (Selene's Move), or null. */
    movingKey: String? = null,
    /** A tap on the moving item: the drop, as A. */
    onDrop: () -> Unit = {},
    onCard: (SpotlightCard) -> Unit = {},
) {
    val scale = Lumen.scale
    val motion = Lumen.motion
    val chrome = LocalChrome.current
    val layout = remember(scale.viewWidthSu, scale.viewHeightSu) { spotlightLayout(scale.viewWidthSu, scale.viewHeightSu) }
    // The row's derived states always read the current games and cards after a filter or sort.
    val currentGames = rememberUpdatedState(games)
    val currentCards = rememberUpdatedState(cards)
    val moving = rememberUpdatedState(movingKey)
    // the row's items slide to their new places while a move runs, and a little after (B puts the row back on the same glide)
    var placementOn by remember { mutableStateOf(false) }
    LaunchedEffect(movingKey != null) {
        if (movingKey == null) kotlinx.coroutines.delay(MOVE_PLACEMENT_TAIL_MILLIS)
        placementOn = movingKey != null
    }
    val placementSpec = if (placementOn) motion.glideTween<IntOffset>() else null
    val moveDropPx = scale.px(MOVE_DROP_SU)
    val selectedGame = remember {
        derivedStateOf { currentGames.value.let { row -> row.firstOrNull { it.id == selection.value } ?: row.firstOrNull() } }
    }
    val settledGame = rememberSettledState(selectedGame) { it?.id }
    // the strip's six pictures follow a moment later, so the settle doesn't build them in the same frame as the game block
    val stripGame = rememberSettledState(settledGame, settleMillis = STRIP_AFTER_MILLIS) { it?.id }
    // Only the focused game shows expanded artwork; buttons, section cards and Move leave it closed.
    val focusedGame = remember {
        derivedStateOf {
            val key = focus.focusedKey
            when {
                // Selene hides the preview while something is moved
                key == null || moving.value != null -> null
                key.startsWith("tile:") -> currentGames.value.firstOrNull { HomeKeys.tile(it.id) == key }
                // the buttons below close it (user, 2026-12-05; Selene keeps it playing there)
                else -> null
            }
        }
    }
    // the screenshot strip or a card's pictures: the page lifts to show them whole
    val stripFocused by remember { derivedStateOf { focus.focusedKey.let { it != null && (it.startsWith("shot:") || it.startsWith("pic:")) } } }
    // the focused card, or the card whose pictures are focused
    val focusedCard = remember { derivedStateOf { SpotlightCard.ofKey(focus.focusedKey) ?: SpotlightCard.ofPictureKey(focus.focusedKey) } }
    val sessionGame = remember(cardGames) { shownGameIdFor(cardGames) }
    val activity by produceState(dev.odinportal.lumen.core.session.PlayActivity.EMPTY, controller, sessionGame) { value = controller.deps.activity(sessionGame) }
    val captures by controller.captures.state.collectAsStateWithLifecycle()
    val storeCatalog = controller.deps.store
    val storeState = storeCatalog?.state?.collectAsStateWithLifecycle()
    val newsState = controller.deps.news?.state?.collectAsStateWithLifecycle()
    LaunchedEffect(focusedCard.value) { if (focusedCard.value == SpotlightCard.NEWS) controller.deps.news?.refresh() }
    // as Selene's card: the headlines are read a little after Spotlight shows (when downloads from the web are allowed)
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(8_000)
        if (controller.deps.mediaStorage.downloads.value?.allowed == true) controller.deps.news?.refresh()
    }
    // the Store card's messages take turns every 7 s while it's focused, from the first (this week's free games) each time;
    // they hold still once the home is calm (45 s without input), so a resting home draws nothing
    val storeTurning by rememberUpdatedState(chrome.idle.ambientActive)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val storeTurn by produceState(0, focusedCard.value, lifecycle) {
        value = 0
        if (focusedCard.value != SpotlightCard.STORE) return@produceState
        storeCatalog?.load()
        // only while Lumen is in view: no timer runs behind a game
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                kotlinx.coroutines.delay(7_000)
                if (storeTurning) value++
            }
        }
    }
    val showcaseActions = remember(controller) { SpotlightShowcaseActions(controller) }
    val spotlightSettings = controller.deps.uiSettings.collectAsStateWithLifecycle().value.spotlight
    val introRisePx = scale.px(INTRO_INFO_RISE_SU)
    val lift by animateFloatAsState(if (stripFocused) 1f else 0f, motion.inOut(motion.stripLift, LumenEasing.QuinticInOut), label = "stripLift")
    val liftPx = scale.px(layout.liftSu)

    // The logo checks the expanded artwork's bottom before making room.
    val rowTopPx = remember { mutableFloatStateOf(0f) }
    val artworkEnabled = rememberUpdatedState(spotlightSettings.expandedArtwork)
    val expandedGame = focusedGame.value.takeIf { spotlightSettings.expandedArtwork && it?.wideGridArt != null }
    val cardOpen = expandedGame != null
    val cardIndex = remember {
        derivedStateOf {
            val game = focusedGame.value
            if (game?.wideGridArt == null || !artworkEnabled.value) -1
            else currentGames.value.indexOfFirst { it.id == game.id }.takeIf { it >= 0 }?.plus(currentCards.value.size) ?: -1
        }
    }
    val logoDrop = animateFloatAsState(if (cardOpen) 1f else 0f, motion.inOut(motion.spotlightLogo, LumenEasing.CubicInOut), label = "logoDrop")
    val rowAnchor = remember { derivedStateOf { focusedTileIndex.intValue.takeIf { it >= 0 } ?: cardIndex.value } }
    val tileShifts = remember { mutableStateMapOf<Int, State<Float>>() }
    val artworkPushes = remember { mutableStateMapOf<Int, State<Float>>() }
    val artworkOpens = remember { mutableStateMapOf<Int, State<Float>>() }
    val tileCoords = remember { HashMap<String, LayoutCoordinates>() }
    val expandedCoords = remember { HashMap<String, LayoutCoordinates>() }
    fun launchOriginFor(gameId: String): LaunchOrigin? {
        val wide = expandedGame?.id == gameId
        val wideCoords = if (wide) expandedCoords[gameId]?.takeIf { it.isAttached } else null
        val coords = wideCoords ?: tileCoords[gameId]?.takeIf { it.isAttached } ?: return null
        val topLeft = coords.localToScreen(Offset.Zero)
        val bottomRight = coords.localToScreen(Offset(coords.size.width.toFloat(), coords.size.height.toFloat()))
        val width = (bottomRight.x - topLeft.x).coerceAtLeast(1f)
        val height = (bottomRight.y - topLeft.y).coerceAtLeast(1f)
        if (!topLeft.x.isFinite() || !topLeft.y.isFinite()) return null
        val cornerPx = if (wideCoords != null) {
            scale.px(LumenShapes.SPOTLIGHT_CARD_SU)
        } else {
            scale.px(LumenShapes.SPOTLIGHT_CARD_SU) * LumenFocus.tile.scale
        }
        return LaunchOrigin(
            leftPx = topLeft.x,
            topPx = topLeft.y,
            widthPx = width,
            heightPx = height,
            cornerPx = cornerPx,
            wide = wideCoords != null,
        )
    }
    val currentOriginFor = rememberUpdatedState<(String) -> LaunchOrigin?> { launchOriginFor(it) }
    val originProvider = remember { { id: String -> currentOriginFor.value(id) } }
    DisposableEffect(controller) {
        controller.spotlightOriginProvider = originProvider
        onDispose {
            if (controller.spotlightOriginProvider === originProvider) controller.spotlightOriginProvider = null
        }
    }

    // Selene's home: a section card (or "Background only") shows the backdrop instead of a game's art
    val backgroundOnly = controller.deps.uiSettings.collectAsStateWithLifecycle().value.homeBackground == HomeBackground.BACKGROUND_ONLY
    val artGame = remember(backgroundOnly) { derivedStateOf { if (backgroundOnly || focusedCard.value != null) null else settledGame.value } }
    // Selene's hero as one (`HomeNav.cs` HeroOnMove / HeroOut / HeroIn): the game block (logo, buttons, stats) fades out
    // over 180 ms as a move starts, stays out while a direction is held, and comes back over 240 ms once the new game
    // settles, 70 ms after its picture starts to fade in (220 when only the old picture fades away). Under a card it is
    // gone at once.
    val blockAlpha = remember { Animatable(1f) }
    LaunchedEffect(motion) {
        var leftArt = false
        snapshotFlow { HeroPhase.of(selectedGame.value?.id, settledGame.value?.id, focusedCard.value != null) }
            .collectLatest { phase ->
                when (phase) {
                    HeroPhase.CARD -> {
                        if (blockAlpha.value > 0f) leftArt = false
                        blockAlpha.snapTo(0f)
                    }
                    HeroPhase.MOVING -> {
                        if (blockAlpha.value >= 1f) leftArt = artGame.value.hasArt()
                        if (motion.reduced) blockAlpha.snapTo(0f) else blockAlpha.animateTo(0f, tween(HERO_OUT_MILLIS, easing = LumenEasing.CubicOut))
                    }
                    HeroPhase.SETTLED -> {
                        if (blockAlpha.value >= 1f) return@collectLatest
                        if (motion.reduced) return@collectLatest blockAlpha.snapTo(1f)
                        val wait = when {
                            artGame.value.hasArt() -> HERO_IN_AFTER_ART_MILLIS
                            leftArt -> HERO_IN_AFTER_ART_GONE_MILLIS
                            else -> 0L
                        }
                        kotlinx.coroutines.delay(wait)
                        blockAlpha.animateTo(1f, tween(HERO_IN_MILLIS, easing = LumenEasing.CubicOut))
                    }
                }
            }
    }

    // Selene's first-open fly-in (`HomeNav.cs` hub intro): the first time Spotlight shows after Lumen starts, unless
    // Settings > Start-up > Start-up animation is off
    val introOn = controller.deps.preferences.startUpAnimation.collectAsStateWithLifecycle().value
    val intro = remember { IntroClock(spotlightIntroPlayed || !introOn) }
    val introPlan = remember { mutableStateOf<IntroPlan?>(null) }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = introBackdropAlpha(intro.value) }) { SpotlightBackdrop(artGame, spotlightSettings.backgroundShade) }

        Box(Modifier.fillMaxSize().graphicsLayer { translationY = -lift * liftPx }) {
            // the selected game composed in the row (a mode switch, a new row), so focus can land on it
            fun selectedSlot(): Int = maxOf(0, cards.size + maxOf(0, games.indexOf(selectedGame.value)) - LumenSpacing.SPOTLIGHT_ANCHOR_SLOT)
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = selectedSlot())
            LaunchedEffect(rowStart) { if (rowStart > 0) listState.scrollToItem(selectedSlot()) }
            // Selene's MoveTo: the row scrolls by index so the focused tile rests in the anchor slot, on one glide. The
            // first tile focused in a row (Spotlight opening, a new filter or source) is put there at once.
            val rowGlide = remember { RowGlide() }
            LaunchedEffect(listState, motion, rowKey, rowStart) {
                var placed = false
                snapshotFlow { focusedTileIndex.intValue }
                    .filter { it >= 0 }
                    .collectLatest { index ->
                        snapshotFlow { listState.layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }
                        val instant = motion.reduced || !placed
                        placed = true
                        listState.glideToSlot(index, LumenSpacing.SPOTLIGHT_ANCHOR_SLOT, rowGlide, instant, motion.frameSeconds)
                    }
            }
            // the system bars still show for Lumen's first moments: the fly-in waits for them to go, so it never starts on
            // a layout that is about to change (user, 2026-12-05: the tiles jumped mid fly-in)
            val insetDensity = LocalDensity.current
            val barsShowing = rememberUpdatedState(
                WindowInsets.systemBars.getTop(insetDensity) > 0 || WindowInsets.systemBars.getBottom(insetDensity) > 0,
            )
            LaunchedEffect(games.isNotEmpty()) {
                if (spotlightIntroPlayed || games.isEmpty()) return@LaunchedEffect
                spotlightIntroPlayed = true
                try {
                    if (motion.reduced || !controller.deps.preferences.startUpAnimation.value) return@LaunchedEffect
                    kotlinx.coroutines.withTimeoutOrNull(INTRO_BARS_WAIT_MILLIS) { snapshotFlow { barsShowing.value }.first { !it } }
                    // the tiles fly in from where they rest: once the row is laid out and the first tile is in its slot
                    snapshotFlow { listState.layoutInfo.visibleItemsInfo.isNotEmpty() && focusedTileIndex.intValue >= 0 }.first { it }
                    // Selene's QueueIntro: the first fly-in after start waits for an idle moment (tile art still decoding)
                    // so it never stutters: a run of steady frames, at most INTRO_CALM_WAIT_MILLIS
                    waitForCalmFrames(INTRO_CALM_FRAMES, INTRO_CALM_FRAME_NANOS, INTRO_CALM_WAIT_MILLIS)
                    val plan = IntroPlan.of(listState)
                    introPlan.value = plan
                    intro.clock.animateTo(plan.endMillis, tween(plan.endMillis.toInt(), easing = LinearEasing))
                } finally {
                    // done, cut short or not played (reduced motion): everything at rest
                    intro.over.value = true
                }
            }
            val introPx = remember(scale) { IntroPx(scale.px(INTRO_TILE_DROP_SU)) }
            // Selene's PlayFilterSwitch: a new filter's row fades in over 220 ms (CubicOut) while it glides 60 su in from
            // the side the filter moved to
            val rowIn = remember { Animatable(1f) }
            val rowSlide = remember { Animatable(0f) }
            val shownRow = remember { mutableStateOf(rowKey) }
            LaunchedEffect(rowKey) {
                if (shownRow.value == rowKey) return@LaunchedEffect
                shownRow.value = rowKey
                if (motion.reduced) return@LaunchedEffect
                rowIn.snapTo(0f)
                rowSlide.snapTo(FILTER_SLIDE_SU * rowStep.coerceIn(-1, 1))
                launch { rowIn.animateTo(1f, tween(FILTER_FADE_MILLIS, easing = LumenEasing.CubicOut)) }
                rowSlide.animateTo(0f, motion.glideSpec())
            }
            // Selene's RowEdges: the row dissolves over its last 200 su where it runs on past the screen's edge, each edge
            // easing in or out over 220 ms (CubicOut)
            val leftCut by remember { derivedStateOf { listState.canScrollBackward } }
            val rightCut by remember { derivedStateOf { listState.canScrollForward } }
            val leftEdge by animateFloatAsState(if (leftCut) 1f else 0f, motion.fade(ROW_EDGE_MILLIS), label = "rowLeftEdge")
            val rightEdge by animateFloatAsState(if (rightCut) 1f else 0f, motion.fade(ROW_EDGE_MILLIS), label = "rowRightEdge")
            val rowEdgePx = scale.px(ROW_EDGE_SU)
            // the PS5's focus: one outline gliding from tile to tile, growing with the focused tile (drawn over the row,
            // outside the list, so its outline isn't cut)
            val focusGlide = rememberGlideHighlight()
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = (LumenSpacing.SPOTLIGHT_ROW_TOP - LumenSpacing.S16).su)
                    .onGloballyPositioned { rowTopPx.floatValue = it.positionInRoot().y }
                    .height((LumenSpacing.SPOTLIGHT_ROW_HEIGHT + LumenSpacing.S16).su)
                    .graphicsLayer { alpha = 1f - lift }
                    .glideHost(focusGlide, fill = false)
                    // touch: a drag steps the focus a tile at a time, so the row glides as for Left / Right (the row itself
                    // never scrolls under the finger, which would fight the glide)
                    .testTag(SPOTLIGHT_ROW_TAG)
                    .swipeSteps(horizontal = true, stepPx = scale.px(LumenSpacing.SPOTLIGHT_PITCH), onStep = onRowStep),
            ) {
                // an empty tab or filter: the home's empty hero takes the whole space instead
                if (games.isNotEmpty()) {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides NoBringIntoViewSpec) {
                        LazyRow(
                            state = listState,
                            userScrollEnabled = false,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    alpha = rowIn.value
                                    translationX = rowSlide.value * scale.pxPerSu
                                    // a layer of its own only while an edge dissolves (the cut-out needs one)
                                    compositingStrategy = if (leftEdge > 0f || rightEdge > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                                }
                                .rowEdges(rowEdgePx, { leftEdge }, { rightEdge }),
                            contentPadding = PaddingValues(
                                start = LumenSpacing.CONTENT_LEFT.su,
                                // room for every tile, the last one too, to rest in the anchor slot: a short row (an
                                // Installed filter with two games) sits as a long one does, and the last game's title
                                // beside it stays on screen (QA 2026-12-05)
                                end = maxOf(
                                    LumenSpacing.CONTENT_LEFT + LumenSpacing.SPOTLIGHT_TILE,
                                    scale.viewWidthSu - LumenSpacing.CONTENT_LEFT - LumenSpacing.SPOTLIGHT_ANCHOR_SLOT * LumenSpacing.SPOTLIGHT_PITCH - LumenSpacing.SPOTLIGHT_TILE,
                                ).su,
                                top = LumenSpacing.S16.su,
                            ),
                            horizontalArrangement = Arrangement.spacedBy((LumenSpacing.SPOTLIGHT_PITCH - LumenSpacing.SPOTLIGHT_TILE).su),
                            verticalAlignment = Alignment.Top,
                        ) {
                            itemsIndexed(cards, key = { _, card -> "card:${card.key}" }) { index, card ->
                                val shifted by remember(index) { derivedStateOf { rowAnchor.value in 0 until index } }
                                val shift = animateTileShift(shifted)
                                val cardKey = HomeKeys.card(card.key)
                                // the focused tile moved (the row re-sorted while a game was open): the row anchors on it again
                                LaunchedEffect(index) { if (focus.focusedKey == cardKey) focusedTileIndex.intValue = index }
                                val drop = animateFloatAsState(if (movingKey == cardKey) 1f else 0f, motion.tween(MOVE_DROP_MILLIS), label = "moveDrop")
                                SpotlightCardTile(
                                    modifier = Modifier
                                        .animateItem(fadeInSpec = null, placementSpec = placementSpec, fadeOutSpec = null)
                                        .offset { IntOffset(0, (drop.value * moveDropPx).roundToInt()) }
                                        .introFlight(index, intro, introPlan, introPx),
                                    shadowAlpha = { introShadowAlpha(index, intro, introPlan.value) },
                                    focus = focus,
                                    focusKey = HomeKeys.card(card.key),
                                    shift = { shift.value },
                                    ambientAllowed = chrome.idle.ambientActive,
                                    onActivate = { if (moving.value != null) onDrop() else onCard(card) },
                                    onFocusChanged = { focused ->
                                        if (focused) {
                                            focusedTileIndex.intValue = index
                                        } else if (focusedTileIndex.intValue == index) {
                                            focusedTileIndex.intValue = -1
                                        }
                                    },
                                    icon = card.icon,
                                    glide = focusGlide,
                                )
                            }
                            itemsIndexed(games, key = { _, game -> game.id }) { gameIndex, game ->
                                val index = cards.size + gameIndex
                                val shifted by remember(index) { derivedStateOf { rowAnchor.value in 0 until index } }
                                val shift = animateTileShift(shifted)
                                val pushed by remember(index) { derivedStateOf { cardIndex.value in 0 until index } }
                                val artworkPush = animateFloatAsState(if (pushed) 1f else 0f, motion.spotlightArtworkSpec(), label = "artworkPush")
                                val artworkOpen = animateFloatAsState(if (cardIndex.value == index) 1f else 0f, motion.spotlightArtworkSpec(), label = "artworkOpen")
                                // the focused tile moved (recently played re-sorted the row while a game was open): without
                                // this the row anchors on whatever tile took its old index and the card overlaps its neighbour
                                LaunchedEffect(index) { if (focus.focusedKey == HomeKeys.tile(game.id)) focusedTileIndex.intValue = index }
                                DisposableEffect(index, shift, artworkPush, artworkOpen) {
                                    tileShifts[index] = shift
                                    artworkPushes[index] = artworkPush
                                    artworkOpens[index] = artworkOpen
                                    onDispose {
                                        if (tileShifts[index] === shift) tileShifts.remove(index)
                                        if (artworkPushes[index] === artworkPush) artworkPushes.remove(index)
                                        if (artworkOpens[index] === artworkOpen) artworkOpens.remove(index)
                                    }
                                }
                                val drop = animateFloatAsState(if (movingKey == HomeKeys.tile(game.id)) 1f else 0f, motion.tween(MOVE_DROP_MILLIS), label = "moveDrop")
                                SpotlightTile(
                                    modifier = Modifier
                                        .animateItem(fadeInSpec = null, placementSpec = placementSpec, fadeOutSpec = null)
                                        .offset { IntOffset(0, (drop.value * moveDropPx).roundToInt()) }
                                        .introFlight(index, intro, introPlan, introPx),
                                    shadowAlpha = { introShadowAlpha(index, intro, introPlan.value) },
                                    game = game,
                                    focus = focus,
                                    focusKey = HomeKeys.tile(game.id),
                                    shift = { shift.value },
                                    ambientAllowed = chrome.idle.ambientActive,
                                    cardProgress = { artworkOpen.value },
                                    cardPush = { artworkPush.value },
                                    onActivate = { if (moving.value != null) onDrop() else controller.launch(game.entry, origin = launchOriginFor(game.id)) },
                                    onTilePlaced = { tileCoords[game.id] = it },
                                    onFocusChanged = { focused ->
                                        if (focused) {
                                            selection.value = game.id
                                            focusedTileIndex.intValue = index
                                        } else if (focusedTileIndex.intValue == index) {
                                            focusedTileIndex.intValue = -1
                                        }
                                    },
                                    glide = focusGlide,
                                )
                            }
                        }
                    }
                    FocusedTileTitle(
                        intro = intro,
                        focusedTileIndex = focusedTileIndex,
                        cardOpen = cardOpen,
                        listState = listState,
                        cardTitle = focusedCard.value?.title,
                        rowKey = rowKey,
                    )
                    key(rowKey) {
                        Crossfade(
                            targetState = expandedGame?.id,
                            animationSpec = motion.fade(motion.spotlightArtwork),
                            modifier = Modifier.fillMaxSize(),
                            label = "expandedArtwork",
                        ) { gameId ->
                            val gameIndex = currentGames.value.indexOfFirst { it.id == gameId }
                            if (gameIndex >= 0) {
                                val game = currentGames.value[gameIndex]
                                val index = currentCards.value.size + gameIndex
                                Box(Modifier.fillMaxSize()) {
                                    ExpandedSpotlightArtwork(
                                        game,
                                        Modifier
                                            .offset {
                                                val x = listState.itemXOrEstimate(index) ?: 0
                                                val shift = (tileShifts[index]?.value ?: 0f) * spotlightTileShiftPx(scale)
                                                val push = (artworkPushes[index]?.value ?: 0f) * scale.px(SPOTLIGHT_ARTWORK_EXTRA_SHIFT_SU)
                                                IntOffset((x + shift + push).roundToInt(), scale.px(LumenSpacing.S16).roundToInt())
                                            }
                                            .graphicsLayer {
                                                val progress = artworkOpens[index]?.value ?: 1f
                                                val tileSize = LumenSpacing.SPOTLIGHT_TILE * LumenFocus.tile.scale
                                                scaleX = tileSize / SPOTLIGHT_ARTWORK_WIDTH + (1f - tileSize / SPOTLIGHT_ARTWORK_WIDTH) * progress
                                                scaleY = tileSize / SPOTLIGHT_ARTWORK_HEIGHT + (1f - tileSize / SPOTLIGHT_ARTWORK_HEIGHT) * progress
                                                transformOrigin = TransformOrigin(0f, 0f)
                                            }
                                            .introFlight(index, intro, introPlan, introPx)
                                            .testTag(expandedArtworkTag(game.id)),
                                        onArtworkPlaced = { expandedCoords[game.id] = it },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // the achievements block beside the pills, its middle on theirs (user, 2026-12-07)
            val blockTopPx = remember { mutableFloatStateOf(Float.NaN) }
            val pillsMiddlePx = remember { mutableFloatStateOf(Float.NaN) }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(layout.blockBottom.su)
                    .onGloballyPositioned { blockTopPx.floatValue = it.positionInRoot().y }
                    .graphicsLayer {
                        alpha = introInfoAlpha(intro.value)
                        translationY = introInfoRise(intro.value) * introRisePx
                        // faded per draw, not through a layer cut to the block: a tall logo (Zelda's sword) stands
                        // above it, and was cut off until the intro ended (user, 2026-12-10)
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    },
            ) {
                // Selene's card panels: in over 300 ms after 120, gone at once; the game block hides at once under a card
                val cardShown = remember { Animatable(0f) }
                LaunchedEffect(focusedCard.value) {
                    cardShown.snapTo(0f)
                    if (focusedCard.value == null) return@LaunchedEffect
                    if (motion.reduced) cardShown.snapTo(1f) else cardShown.animateTo(1f, tween(300, delayMillis = 120, easing = LumenEasing.CubicOut))
                }
                val shownCard = remember { mutableStateOf<SpotlightCard?>(null) }
                focusedCard.value?.let { shownCard.value = it }
                if (focusedCard.value != null) {
                    shownCard.value?.let { card ->
                        CardInfoPanel(
                            cardInfo(card, cardGames, activity, captures, storeState?.value, storeTurn, newsState?.value),
                            Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = LumenSpacing.CONTENT_LEFT.su, bottom = LumenSpacing.S22.su)
                                .graphicsLayer { alpha = cardShown.value },
                        )
                    }
                }
                GameBlock(
                    game = settledGame,
                    logoSlot = layout.logoSlot,
                    logoDrop = { logoDrop.value },
                    cardBottomPx = { rowTopPx.floatValue + scale.px(LumenSpacing.S16 + SPOTLIGHT_ARTWORK_HEIGHT + LumenFocus.tile.ringGapSu) },
                    focus = focus,
                    onPlay = { selectedGame.value?.let { controller.launch(it.entry, origin = launchOriginFor(it.id)) } },
                    onDetails = { selectedGame.value?.let { controller.navigate(Destination.Details(it.id)) } },
                    onClose = { selectedGame.value?.let { controller.closeGame(it.entry) } },
                    onFavourite = { controller.setFavourite(it.entry, !it.entry.isFavourite) },
                    onAchievements = { controller.navigate(Destination.Achievements(it.id)) },
                    sourcePackage = controller.deps.sourceApps::packageName,
                    isRunning = { controller.isRunning(it.entry) },
                    compat = controller.deps.gameNativeCompat,
                    onPillsPlaced = { pillsMiddlePx.floatValue = it },
                    showStats = spotlightSettings.stats,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = LumenSpacing.CONTENT_LEFT.su)
                        .graphicsLayer {
                            alpha = if (focusedCard.value != null) 0f else blockAlpha.value
                            // no layer clipped to the block as it fades: a tall logo stands above it
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        },
                )
                if (spotlightSettings.achievements) LibraryAchievements(
                    controller,
                    settledGame,
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 64.su)
                        .offset {
                            val middle = pillsMiddlePx.floatValue - blockTopPx.floatValue
                            IntOffset(0, if (middle.isNaN()) 0 else middle.roundToInt())
                        }
                        .graphicsLayer {
                            val placed = !pillsMiddlePx.floatValue.isNaN() && !blockTopPx.floatValue.isNaN()
                            alpha = if (focusedCard.value != null || !placed) 0f else blockAlpha.value
                            // its middle on the pills' middle
                            translationY = -size.height / 2f
                        },
                )
            }

            val showcaseCard = focusedCard.value
            if (games.isNotEmpty() && showcaseCard != null && spotlightSettings.cardPictures) {
                val count = showcaseCount(scale.viewWidthSu)
                // Surprise draws its pictures once per visit to the card: updates to the row or the other cards keep them
                val draw = remember(showcaseCard) { kotlin.random.Random.nextLong() }
                val entries = remember(showcaseCard, games, captures, storeState?.value, newsState?.value, count) {
                    showcaseEntries(showcaseCard, games, count, showcaseActions, captures, storeState?.value, newsState?.value, kotlin.random.Random(draw))
                }
                CardShowcaseRow(
                    showcaseCard,
                    entries,
                    focus,
                    Modifier.padding(start = LumenSpacing.CONTENT_LEFT.su, top = layout.stripTop.su).wrapContentSize(Alignment.TopStart, unbounded = true),
                    still = controller.deps.captureStore::still,
                )
            }
            if (games.isNotEmpty() && focusedCard.value == null && spotlightSettings.screenshots) {
                ScreenshotStrip(
                    game = stripGame,
                    moving = { selectedGame.value?.id != stripGame.value?.id },
                    focus = focus,
                    onOpen = { game, index -> controller.navigate(Destination.Viewer(game.id, index)) },
                    modifier = Modifier.padding(top = (layout.stripTop - LumenSpacing.S14).su),
                )
            }
        }

        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height((LumenSpacing.HINT_BAR_HEIGHT + SPOTLIGHT_FOOT_RISE).su)
                .easedScrim(EasedScrim(Lumen.colors.scrim, topAlpha = 0f, bottomAlpha = 0xF7 / 255f)) { 1f - lift },
        )
    }
}

@Composable
private fun SpotlightBackdrop(settledGame: State<GameView?>, shadePercent: Int) {
    val motion = Lumen.motion
    val game = settledGame.value
    val strength by animateFloatAsState(shadeStrength(game?.heroBrightness), motion.fade(motion.shade), label = "shade")
    val share by animateFloatAsState(Lumen.colors.artShadeShare(shadePercent.coerceIn(0, 100) / 100f), motion.fade(motion.shade), label = "shadeSetting")
    BackgroundStage(game, motion.artCrossfadeSpotlight) {
        val scrim = Lumen.colors.scrim
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = spotlightShades(strength, share).left }.background(Lumen.brushes.homeShadeLeft))
        Box(
            Modifier
                .fillMaxSize()
                .easedScrim(EasedScrim(scrim, topAlpha = 0f, bottomAlpha = 0xE6 / 255f, start = 0.4f)) { spotlightShades(strength, share).bottom }
                .easedScrim(EasedScrim(scrim, topAlpha = 0xCC / 255f, bottomAlpha = 0f, end = 0.28f)) { spotlightShades(strength, share).top },
        )
    }
}

/** The left, bottom and top shades' strengths over Spotlight's art. */
internal data class SpotlightShades(val left: Float, val bottom: Float, val top: Float)

/**
 * Spotlight's three shades for art needing [strength] (Selene's `Contrast.Apply`: as deep as the picture needs), each scaled
 * by [share] of it, Settings > Spotlight > Background shade (1 is the full shade, 0 none).
 */
internal fun spotlightShades(strength: Float, share: Float): SpotlightShades {
    val s = share.coerceIn(0f, 1f)
    return SpotlightShades(
        left = strength * s,
        bottom = (strength + 0.1f).coerceAtMost(1f) * s,
        top = (strength - 0.1f).coerceAtLeast(0f) * s,
    )
}

/** The focused tile's x inside the row, in px, or null while it is not laid out. */
private fun LazyListState.itemX(index: Int): Int? {
    val info = layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return null
    return item.offset - info.viewportStartOffset
}

/**
 * Item [index]'s x in the row even once it has scrolled out of the laid-out items: worked out from the first laid-out
 * item and the row's even pitch. Artwork still fading on a tile a held direction carried away goes off with
 * the row instead of falling back to x 0 and staying at the left edge (user, 2026-12-06).
 */
private fun LazyListState.itemXOrEstimate(index: Int): Int? {
    itemX(index)?.let { return it }
    val info = layoutInfo
    val first = info.visibleItemsInfo.firstOrNull() ?: return null
    return estimatedItemX(index, first.index, first.offset - info.viewportStartOffset, first.size + info.mainAxisItemSpacing)
}

/** Where item [index] sits given item [knownIndex] at [knownX] and an even [pitch] between items, in px. */
internal fun estimatedItemX(index: Int, knownIndex: Int, knownX: Int, pitch: Int): Int = knownX + (index - knownIndex) * pitch

/**
 * Item [index]'s x inside the row once the row has come to rest with it in [slot] (Selene's `PlaceTitle`: a running
 * slide's remaining offset taken out), in px, or null while it is not laid out. Constant for the whole glide.
 */
private fun LazyListState.restingItemX(index: Int, slot: Int): Int? {
    val x = itemX(index) ?: return null
    return (x - (distanceToSlot(index, slot) ?: 0f)).roundToInt()
}

private const val FILTER_SLIDE_SU = 60f
private const val FILTER_FADE_MILLIS = 220
private const val ROW_EDGE_SU = 200f
private const val ROW_EDGE_MILLIS = 220

/** Cuts the row's edges away over [edgePx] (black to clear), by [left] / [right]; the brushes are cached per size. */
private fun Modifier.rowEdges(edgePx: Float, left: () -> Float, right: () -> Float): Modifier = drawWithCache {
    val w = minOf(edgePx, size.width / 3f)
    val leftCut = Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent, startX = 0f, endX = w)
    val rightCut = Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black, startX = size.width - w, endX = size.width)
    onDrawWithContent {
        drawContent()
        val l = left()
        val r = right()
        if (l > 0f) drawRect(leftCut, Offset.Zero, Size(w, size.height), alpha = l, blendMode = BlendMode.DstOut)
        if (r > 0f) drawRect(rightCut, Offset(size.width - w, 0f), Size(w, size.height), alpha = r, blendMode = BlendMode.DstOut)
    }
}

/** Selene's intro plays once per run of Lumen (`introDone`). */
internal var spotlightIntroPlayed = false

private const val INTRO_DONE = Float.MAX_VALUE
private const val INTRO_BACKDROP_MILLIS = 900f
private const val INTRO_INFO_AT = 900f
private const val INTRO_INFO_FADE = 500f
private const val INTRO_INFO_RISE = 550f
private const val INTRO_INFO_RISE_SU = 40f
private const val INTRO_TILE_AT = 300f
private const val INTRO_TILE_STAGGER = 45f
private const val INTRO_TILE_FLIGHT = 650f
private const val INTRO_TILE_FADE = 350f
private const val INTRO_LATE_FADE = 300f
private const val INTRO_TILE_FROM_SCALE = 0.35f
private const val INTRO_TILE_DROP_SU = 18f
/** Selene's SetMoveVisual: the item being moved sits 16 lower, eased over 160 ms. */
private const val MOVE_DROP_SU = 16f
private const val MOVE_DROP_MILLIS = 160

/** How long the row's items keep sliding to new places after a move ends (B's way back is one glide). */
private const val MOVE_PLACEMENT_TAIL_MILLIS = 400L

/** The longest the fly-in waits for the system bars to hide before it plays anyway. */
private const val INTRO_BARS_WAIT_MILLIS = 1_500L
/** Steady frames in a row (each under [INTRO_CALM_FRAME_NANOS]) before the fly-in starts, waiting at most [INTRO_CALM_WAIT_MILLIS]. */
private const val INTRO_CALM_FRAMES = 10
private const val INTRO_CALM_FRAME_NANOS = 22_000_000L
private const val INTRO_CALM_WAIT_MILLIS = 1_400L

/** Suspends until [frames] frames in a row each took under [frameNanos] (nothing heavy is happening), or [maxMillis]. */
private suspend fun waitForCalmFrames(frames: Int, frameNanos: Long, maxMillis: Long) {
    var calm = 0
    var last = 0L
    var start = 0L
    while (calm < frames) {
        val now = withFrameNanos { it }
        if (start == 0L) start = now
        calm = if (last != 0L && now - last < frameNanos) calm + 1 else 0
        last = now
        if (now - start > maxMillis * 1_000_000L) return
    }
}
private const val INTRO_TITLE_AT = 1300f
private const val INTRO_TITLE_FADE = 200f

private fun introPhase(clock: Float, at: Float, length: Float): Float = ((clock - at) / length).coerceIn(0f, 1f)

/** The game art fades up over 0.9 s (CubicOut). */
private fun introBackdropAlpha(clock: Float): Float = LumenEasing.CubicOut.transform(introPhase(clock, 0f, INTRO_BACKDROP_MILLIS))

/** The game block fades in over 0.5 s from 0.9 s ... */
private fun introInfoAlpha(clock: Float): Float = introPhase(clock, INTRO_INFO_AT, INTRO_INFO_FADE)

/** ... rising 40 su into place over 0.55 s (CubicOut): the part of the rise still to go. */
private fun introInfoRise(clock: Float): Float = 1f - LumenEasing.CubicOut.transform(introPhase(clock, INTRO_INFO_AT, INTRO_INFO_RISE))

/** The title under the focused tile comes at 1.3 s. */
private fun introTitleAlpha(clock: Float): Float = introPhase(clock, INTRO_TITLE_AT, INTRO_TITLE_FADE)

private class IntroPx(val dropPx: Float)

/** The intro's time in ms, or [INTRO_DONE] once it is [over]. Read in draw only. */
private class IntroClock(played: Boolean) {
    val clock = Animatable(0f)
    val over = mutableStateOf(played)
    val value: Float get() = if (over.value) INTRO_DONE else clock.value
}

/**
 * Where each tile on screen flies in from when the intro starts (Selene: from towards the row's centre, 0.75 of the way,
 * in order, 45 ms apart from 0.30 s); tiles past the right edge only fade in after them.
 */
private class IntroPlan(private val order: IntArray, private val fromX: FloatArray, private val flown: Int) {
    val endMillis: Float = maxOf(INTRO_INFO_AT + INTRO_INFO_RISE, INTRO_TITLE_AT + INTRO_TITLE_FADE, INTRO_TILE_AT + flown * INTRO_TILE_STAGGER + INTRO_TILE_FLIGHT)

    fun order(index: Int): Int = if (index in order.indices) order[index] else -1
    fun fromX(index: Int): Float = if (index in fromX.indices) fromX[index] else 0f
    fun lateDelay(): Float = INTRO_TILE_AT + flown * INTRO_TILE_STAGGER

    companion object {
        fun of(list: LazyListState): IntroPlan {
            val info = list.layoutInfo
            val count = info.totalItemsCount
            val order = IntArray(count) { -1 }
            val fromX = FloatArray(count)
            val width = info.viewportSize.width.toFloat()
            val center = width / 2f
            var k = 0
            for (item in info.visibleItemsInfo) {
                val x = (item.offset - info.viewportStartOffset).toFloat()
                if (x + item.size < 0f || x > width) continue
                order[item.index] = k++
                fromX[item.index] = (center - (x + item.size / 2f)) * 0.75f
            }
            return IntroPlan(order, fromX, k)
        }
    }
}

/** One tile's flight: scale 0.35 to 1 about its centre, from towards the middle and 18 su up, over 0.65 s (CubicOut). */
/** A tile's shadow during the fly-in: none while it flies, in over the end of its flight (full once the intro is over). */
private fun introShadowAlpha(index: Int, intro: IntroClock, plan: IntroPlan?): Float {
    val clock = intro.value
    if (clock == INTRO_DONE) return 1f
    if (plan == null) return 0f
    val k = plan.order(index)
    if (k < 0) return introPhase(clock, plan.lateDelay(), INTRO_LATE_FADE)
    val landed = introPhase(clock, INTRO_TILE_AT + k * INTRO_TILE_STAGGER, INTRO_TILE_FLIGHT)
    return landed * landed * landed
}

private fun Modifier.introFlight(index: Int, intro: IntroClock, plan: State<IntroPlan?>, px: IntroPx): Modifier = graphicsLayer {
    val clock = intro.value
    if (clock == INTRO_DONE) return@graphicsLayer
    val p = plan.value
    if (p == null) {
        alpha = 0f
        return@graphicsLayer
    }
    val k = p.order(index)
    if (k < 0) {
        alpha = introPhase(clock, p.lateDelay(), INTRO_LATE_FADE)
        return@graphicsLayer
    }
    val at = INTRO_TILE_AT + k * INTRO_TILE_STAGGER
    alpha = introPhase(clock, at, INTRO_TILE_FADE)
    val fly = 1f - LumenEasing.CubicOut.transform(introPhase(clock, at, INTRO_TILE_FLIGHT))
    val s = 1f - (1f - INTRO_TILE_FROM_SCALE) * fly
    scaleX = s
    scaleY = s
    translationX = p.fromX(index) * fly
    // Selene's: from 18 above
    translationY = -px.dropPx * fly
    transformOrigin = TransformOrigin.Center
    // the fade is applied to each drawing, not through an offscreen buffer: a buffer is the tile's own size, and the tiles
    // after the focused one are drawn shifted right inside it (making room for its zoom), so their right side was cut off
    // until they were opaque (user, 2026-12-05)
    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
}

/** What the pictures under Spotlight's cards open. */
private class SpotlightShowcaseActions(private val controller: ShellController) : ShowcaseActions {
    override fun showGame(gameId: String) = controller.showGameOnHome(gameId)
    override fun openCapture(uri: String) = controller.navigate(Destination.CaptureView(uri))
    override fun surprise(gameId: String) {
        surpriseLandOn = gameId
        controller.navigate(Destination.Surprise)
    }
    override fun openUrl(url: String) {
        controller.deps.systemActions.openUrl(url)
    }
    override fun openStoreGame(store: String, id: String) = controller.navigate(Destination.StoreGame(store, id))
}

@Composable
private fun FocusedTileTitle(
    intro: IntroClock,
    focusedTileIndex: MutableIntState,
    cardOpen: Boolean,
    listState: LazyListState,
    cardTitle: String? = null,
    rowKey: Any? = null,
) {
    val motion = Lumen.motion
    val scale = Lumen.scale
    // Selene's ScheduleTitle: gone at once on a move (and while a direction is held), back 230 ms later over 200 ms. A new
    // tile, a new name in the same slot or a new row (L2 / R2) each count as a move.
    val index = focusedTileIndex.intValue
    val text = cardTitle.orEmpty()
    val shown = TitleFor(index, text, rowKey)
    val fade = remember { Animatable(0f) }
    // what the fade belongs to: until the effect below has restarted for a move it is the previous title's, and the new
    // one stays hidden even in the frame the focus moved in
    val fadedFor = remember { mutableStateOf<TitleFor?>(null) }
    LaunchedEffect(shown) {
        fade.snapTo(0f)
        fadedFor.value = shown
        if (index < 0 || cardTitle == null) return@LaunchedEffect
        if (motion.reduced) return@LaunchedEffect fade.snapTo(1f)
        kotlinx.coroutines.delay(TITLE_DELAY_MILLIS)
        fade.animateTo(1f, tween(TITLE_FADE_MILLIS, easing = LinearEasing))
    }
    if (index < 0 || cardTitle == null) return
    val leftOffsetPx = scale.px((if (cardOpen) SPOTLIGHT_ARTWORK_WIDTH else LumenSpacing.SPOTLIGHT_TILE * LumenFocus.tile.scale) + LumenSpacing.S18)
    val topPx = scale.px(LumenSpacing.S16 + LumenSpacing.SPOTLIGHT_TILE + LumenSpacing.S12)
    LText(
        text,
        Lumen.typography.bodyLarge,
        Modifier
            .offset {
                // Selene's PlaceTitle: where the tile will come to rest, so it never slides in with the row's glide
                val x = listState.restingItemX(index, LumenSpacing.SPOTLIGHT_ANCHOR_SLOT) ?: 0
                IntOffset((x + leftOffsetPx).roundToInt(), topPx.roundToInt())
            }
            // the whole name, as far as the screen goes (user, 2026-12-07: it stopped at 420 with room to its right)
            .graphicsLayer { this.alpha = if (fadedFor.value == shown) fade.value * introTitleAlpha(intro.value) else 0f }
            .testTag(SPOTLIGHT_TITLE_TAG),
    )
}

/** The title Spotlight shows beside its focused tile, and the row it is in. */
private data class TitleFor(val index: Int, val text: String, val rowKey: Any?)

internal const val SPOTLIGHT_TITLE_TAG = "spotlight:title"

internal fun expandedArtworkTag(gameId: String) = "expandedArtwork:$gameId"

internal const val SPOTLIGHT_STATS_TAG = "spotlight:stats"

/** Where Selene's game block is: under a card, out for a move, or in for the game it shows. */
private enum class HeroPhase {
    CARD, MOVING, SETTLED;

    companion object {
        fun of(selected: String?, settled: String?, onCard: Boolean): HeroPhase = when {
            onCard -> CARD
            selected != settled -> MOVING
            else -> SETTLED
        }
    }
}

private fun GameView?.hasArt(): Boolean = this != null && (heroArt != null || coverArt != null)

private const val HERO_OUT_MILLIS = 180
private const val HERO_IN_MILLIS = 240
private const val HERO_IN_AFTER_ART_MILLIS = 70L
private const val HERO_IN_AFTER_ART_GONE_MILLIS = 220L

/** Hero-as-one (`HomeNav.cs:428-560`): logo, pills and stats change together, after the art. */
@Composable
private fun GameBlock(
    game: State<GameView?>,
    logoSlot: Float,
    logoDrop: () -> Float,
    /** Where the expanded artwork's bottom edge is, in root pixels. */
    cardBottomPx: () -> Float,
    focus: ScreenFocus,
    onPlay: () -> Unit,
    onDetails: () -> Unit,
    onClose: () -> Unit,
    onFavourite: (GameView) -> Unit,
    onAchievements: (GameView) -> Unit,
    sourcePackage: (GameSource) -> String?,
    isRunning: (GameView) -> Boolean,
    compat: dev.odinportal.lumen.core.library.GameNativeCompatibility,
    /** The pills row's middle, in root pixels. */
    onPillsPlaced: (Float) -> Unit = {},
    /** Settings > Home Screen > Spotlight > Game stats. */
    showStats: Boolean = true,
    modifier: Modifier,
) {
    val motion = Lumen.motion
    val scale = Lumen.scale
    // the block's contents change while it is out; the logo also comes in on its own: hidden 100 ms, then in by 400 while
    // it slides from -30 (Main.xaml LogoShift)
    val shown = game.value
    val logoClock = remember { Animatable(LOGO_IN_MILLIS) }
    LaunchedEffect(shown?.id) {
        if (shown == null || motion.reduced) return@LaunchedEffect logoClock.snapTo(LOGO_IN_MILLIS)
        logoClock.snapTo(0f)
        logoClock.animateTo(LOGO_IN_MILLIS, tween(LOGO_IN_MILLIS.toInt(), easing = LinearEasing))
    }
    Box(modifier.width(LumenSpacing.SPOTLIGHT_BLOCK_WIDTH.su)) {
        if (shown == null) return@Box
        Column {
            val logo = shown.logoArt
            val logoHeight = minOf(logoSlot, 215f)
            // Selene's SetPreviewLogoSpacing shrinks the logo while the card is open; here only when the drawn logo (or
            // name) would actually reach the card (user, 2026-12-05): a short, wide logo stays as it is
            val slotBottomPx = remember { mutableFloatStateOf(Float.NaN) }
            val drawnHeightPx = remember(shown.id) { mutableFloatStateOf(Float.NaN) }
            val logoAspect = remember(logo) { mutableFloatStateOf(Float.NaN) }
            val gapPx = scale.px(LOGO_CARD_GAP)
            val needsRoom by remember(shown.id) {
                derivedStateOf {
                    val bottom = slotBottomPx.floatValue
                    // the logo's drawn height once it has loaded; the name's when there is no logo or it didn't load
                    val aspect = logoAspect.floatValue
                    val height = if (logo != null && !aspect.isNaN()) {
                        scale.px(logoDrawnHeight(aspect, logoHeight, LOGO_MAX_WIDTH))
                    } else {
                        drawnHeightPx.floatValue
                    }
                    if (bottom.isNaN() || height.isNaN()) false else bottom - height < cardBottomPx() + gapPx
                }
            }
            val slotPlace = Modifier.onGloballyPositioned { slotBottomPx.floatValue = it.positionInRoot().y + it.size.height }
            val logoIn = Modifier.graphicsLayer {
                val t = ((logoClock.value - LOGO_HOLD_MILLIS) / (LOGO_IN_MILLIS - LOGO_HOLD_MILLIS)).coerceIn(0f, 1f)
                alpha = t
                // faded per draw, not through a layer clipped to the slot: a tall logo (Zelda's sword) stands above it
                compositingStrategy = CompositingStrategy.ModulateAlpha
                translationX = -scale.px(30f) * (1f - LumenEasing.CubicOut.transform(t))
                // its top comes down while its foot stays on the buttons
                val drop = 1f - (if (needsRoom) logoDrop() else 0f) * SPOTLIGHT_LOGO_DROP / logoHeight
                scaleX = drop
                scaleY = drop
                transformOrigin = TransformOrigin(0f, 1f)
            }
            // Selene's name in place of a missing logo: the hero font at 56, foot on the buttons
            val name = @Composable {
                LText(
                    shown.title,
                    Lumen.typography.heroName.forLogoFallback(shown.entry.source),
                    Modifier.testTag(HomeKeys.SPOTLIGHT_NAME).onSizeChanged { drawnHeightPx.floatValue = it.height.toFloat() },
                    maxLines = 2,
                )
            }
            if (logo != null) {
                Box(Modifier.height(logoSlot.su).widthIn(max = LOGO_MAX_WIDTH.su).then(slotPlace).then(logoIn), contentAlignment = Alignment.BottomStart) {
                    dev.odinportal.lumen.home.ui.GameLogo(
                        logo,
                        Modifier.height(minOf(logoSlot, 215f).su).width(LOGO_MAX_WIDTH.su),
                        alignment = Alignment.BottomStart,
                        // a logo file that can't be read (cleared, damaged) shows the name instead of nothing
                        fallback = name,
                        onLoaded = { w, h -> if (w > 0 && h > 0) logoAspect.floatValue = w.toFloat() / h },
                    )
                }
            } else {
                Box(Modifier.height(logoSlot.su).then(slotPlace).then(logoIn), contentAlignment = Alignment.BottomStart) {
                    name()
                }
            }
            val running = isRunning(shown)
            if (running) {
                Spacer(Modifier.height(24.su))
                NowPlayingChip()
                Spacer(Modifier.height(18.su))
            } else {
                // Selene's pills sit 18 under the logo (Main.xaml, SelenePillsRow)
                Spacer(Modifier.height(18.su))
            }
            Row(
                Modifier.onGloballyPositioned { onPillsPlaced(it.positionInRoot().y + it.size.height / 2f) },
                horizontalArrangement = Arrangement.spacedBy(LumenSpacing.S14.su),
            ) {
                val install = !running && shown.entry.installState == dev.odinportal.lumen.core.library.InstallState.NOT_INSTALLED
                ActionPill(
                    if (running) "Resume" else if (shown.entry.hostOffline) PC_OFFLINE else if (install) "Install" else "Play",
                    focus,
                    HomeKeys.PILL_PLAY,
                    onPlay,
                )
                // Selene: the Details pill becomes Close Game while the game runs (X does the same)
                ActionPill(if (running) "Close Game" else "Details", focus, HomeKeys.PILL_DETAILS, if (running) onClose else onDetails)
                // Selene's SeleneFavBtn: a 52-wide heart, filled when the game is a favourite
                ActionPill(
                    "",
                    focus,
                    HomeKeys.PILL_FAV,
                    { onFavourite(shown) },
                    minWidthSu = 52f,
                    paddingSu = 0f,
                    leading = { color ->
                        dev.odinportal.lumen.home.ui.LumenIconImage(
                            if (shown.entry.isFavourite) dev.odinportal.lumen.home.ui.LumenIcon.FAVOURITE_ON else dev.odinportal.lumen.home.ui.LumenIcon.FAVOURITE,
                            color,
                            Modifier.size(24.su),
                        )
                    },
                )
                if (dev.odinportal.lumen.core.retro.RomRef.of(shown.entry) != null) {
                    ActionPill(
                        "",
                        focus,
                        HomeKeys.PILL_ACH,
                        { onAchievements(shown) },
                        minWidthSu = 52f,
                        paddingSu = 0f,
                        leading = { color -> dev.odinportal.lumen.home.ui.LumenIconImage(dev.odinportal.lumen.home.ui.LumenIcon.ACHIEVEMENTS, color, Modifier.size(24.su)) },
                    )
                }
            }
            if (showStats) {
                Spacer(Modifier.height(26.su))
                StatRow(spotlightStats(shown, sourcePackage(shown.entry.source), rememberGameNativeVerdict(compat, shown.id)), Modifier.testTag(SPOTLIGHT_STATS_TAG))
            }
        }
    }
}

/** PLAYTIME | LAST PLAYED | PLATFORM, and GameNative's COMPATIBILITY when its list knows the game. */
internal fun spotlightStats(game: GameView, sourcePackage: String?, compat: dev.odinportal.lumen.core.library.GameNativeVerdict?): List<Stat> = listOfNotNull(
    Stat("Playtime", formatPlaytime(game.entry.totalPlayMillis)),
    Stat("Last played", formatLastPlayed(game.entry.lastPlayedAtMillis)),
    sourceStat("Platform", game.entry.source, sourcePackage, game.entry.launchExtras[Emulation.EXTRA_SYSTEM], game.entry.id),
    compatibilityStat(compat),
)

private const val SPOTLIGHT_LOGO_DROP = 45f
private const val LOGO_MAX_WIDTH = 620f
/** How close (su) the logo may come to the open card's bottom edge before it makes room. */
private const val LOGO_CARD_GAP = 16f

/** How tall a logo of [aspect] (width / height) is drawn, fitted into [maxHeight] x [maxWidth] su. */
internal fun logoDrawnHeight(aspect: Float, maxHeight: Float, maxWidth: Float, coverage: Float = dev.odinportal.lumen.home.ui.REF_COVERAGE): Float =
    if (aspect <= 0f) maxHeight else dev.odinportal.lumen.home.ui.logoSize(aspect, maxWidth, maxHeight, coverage).second
private const val TITLE_DELAY_MILLIS = 230L
private const val TITLE_FADE_MILLIS = 200
private const val STRIP_OUT_MILLIS = 140
private const val STRIP_BACK_MILLIS = 200
private const val STRIP_RISE_MILLIS = 380
private const val STRIP_STAGGER_MILLIS = 50
private const val STRIP_RISE_SU = 28f
private const val STRIP_NONE_MILLIS = 260
private const val STRIP_NONE_DELAY_MILLIS = 80
private const val LOGO_HOLD_MILLIS = 100f
private const val STRIP_AFTER_MILLIS = 90L
private const val LOGO_IN_MILLIS = 400f

/** Selene's screenshot strip (`Main.xaml:1433-1498`): the settled game's shots; A opens the viewer. */
@Composable
private fun ScreenshotStrip(
    game: State<GameView?>,
    moving: () -> Boolean,
    focus: ScreenFocus,
    onOpen: (GameView, Int) -> Unit,
    modifier: Modifier,
) {
    val motion = Lumen.motion
    val shown = game.value ?: return
    val shots = shown.screenshotsLarge.take(MAX_SHOTS)
    // Selene's GameMedia: the strip fades out over 140 ms as a move starts, back over 200 if the move comes back to
    // the same game; a new game's shots fade in and rise 28 su one after another (380 ms CubicOut, 50 ms apart)
    val stripAlpha = remember { Animatable(1f) }
    LaunchedEffect(shown.id) {
        stripAlpha.snapTo(1f)
        snapshotFlow { moving() }.collectLatest { away ->
            when {
                motion.reduced -> stripAlpha.snapTo(if (away) 0f else 1f)
                away -> stripAlpha.animateTo(0f, tween(STRIP_OUT_MILLIS, easing = LinearEasing))
                else -> stripAlpha.animateTo(1f, tween(STRIP_BACK_MILLIS, easing = LinearEasing))
            }
        }
    }
    val rise = remember(shown.id) { Animatable(0f) }
    val riseEnd = STRIP_RISE_MILLIS + STRIP_STAGGER_MILLIS * (shots.size - 1).coerceAtLeast(0)
    LaunchedEffect(rise) {
        if (motion.reduced) rise.snapTo(riseEnd.toFloat()) else rise.animateTo(riseEnd.toFloat(), tween(riseEnd, easing = LinearEasing))
    }
    if (shots.isEmpty()) {
        // "No screenshots" fades in with the game block: over 260 ms after 80 (CubicOut)
        val noneIn = remember(shown.id) { Animatable(if (motion.reduced) 1f else 0f) }
        LaunchedEffect(noneIn) { noneIn.animateTo(1f, tween(STRIP_NONE_MILLIS, delayMillis = STRIP_NONE_DELAY_MILLIS, easing = LumenEasing.CubicOut)) }
        LText(
            "No screenshots for this game",
            Lumen.typography.label.copy(fontSize = Lumen.scale.sp(18f)),
            modifier
                .padding(start = LumenSpacing.CONTENT_LEFT.su, top = LumenSpacing.S14.su)
                .graphicsLayer { alpha = noneIn.value * stripAlpha.value },
            color = Lumen.colors.ink60,
        )
        return
    }
    val risePx = Lumen.scale.px(STRIP_RISE_SU)
    val dispatch = LocalInputDispatch.current
    // a new game's strip starts at its first shot; the room for the focus ring is inside the scrolled content
    val scroll = remember(shown.id) { androidx.compose.foundation.ScrollState(0) }
    val edgePx = Lumen.scale.px(LumenSpacing.CONTENT_LEFT)
    val keepClear = remember(edgePx) { dev.odinportal.lumen.home.ui.MarginBringIntoViewSpec(edgePx) }
    // whole shots between equal margins: none sticks out on the right while the left margin is empty
    val shotWidth = StripFit.itemWidth(Lumen.scale.viewWidthSu - 2f * LumenSpacing.CONTENT_LEFT, SHOT_WIDTH, LumenSpacing.SHOT_GAP)
    val ringPx = Lumen.scale.px(STRIP_RING_SU)
    CompositionLocalProvider(LocalBringIntoViewSpec provides keepClear) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight(Alignment.Top, unbounded = true)
            .graphicsLayer { alpha = stripAlpha.value }
            // touch: a drag steps along the shots (the strip follows the focus as for Left / Right)
            .clipToMargins(edgePx, ringPx)
            .swipeSteps(horizontal = true, stepPx = Lumen.scale.px(shotWidth + LumenSpacing.SHOT_GAP)) { step ->
                if (focus.focusedKey?.startsWith("shot:") == true) {
                    dispatch(if (step > 0) InputAction.RIGHT else InputAction.LEFT)
                } else {
                    focus.focus(HomeKeys.shot(0))
                }
            }
            .horizontalScroll(scroll, enabled = false)
            .padding(
                start = LumenSpacing.CONTENT_LEFT.su,
                end = LumenSpacing.CONTENT_LEFT.su,
                top = LumenSpacing.S14.su,
                bottom = LumenSpacing.S14.su,
            ),
        horizontalArrangement = Arrangement.spacedBy(LumenSpacing.SHOT_GAP.su),
    ) {
        shots.forEachIndexed { index, uri ->
            key("${shown.id}:$index:$uri") {
                MediaTile(
                    model = uri,
                    widthSu = shotWidth,
                    heightSu = SHOT_HEIGHT,
                    focus = focus,
                    focusKey = HomeKeys.shot(index),
                    onActivate = { onOpen(shown, index) },
                    modifier = Modifier.graphicsLayer {
                        val t = LumenEasing.CubicOut.transform(((rise.value - index * STRIP_STAGGER_MILLIS) / STRIP_RISE_MILLIS).coerceIn(0f, 1f))
                        alpha = t
                        translationY = risePx * (1f - t)
                    },
                )
            }
        }
    }
    }
}

internal const val SPOTLIGHT_ROW_TAG = "spotlight:row"
