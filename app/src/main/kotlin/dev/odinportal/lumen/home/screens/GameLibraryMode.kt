package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.home.shell.tapAction
import dev.odinportal.lumen.home.ui.DownloadBadge
import dev.odinportal.lumen.home.ui.RunningGameActions
import dev.odinportal.lumen.home.ui.StatRow
import dev.odinportal.lumen.home.ui.LocalChrome
import dev.odinportal.lumen.home.ui.ButtonGlyph
import dev.odinportal.lumen.home.ui.ArtImage
import dev.odinportal.lumen.home.ui.GameLogo
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.layout.ContentScale
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.border
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.zIndex
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.settings.GameLibrarySettings
import dev.odinportal.lumen.core.settings.LibraryTileNames
import dev.odinportal.lumen.core.settings.LibraryTileSize
import dev.odinportal.lumen.home.ui.BackgroundStage
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.CollectionOrder
import dev.odinportal.lumen.home.shell.ScreenFocus
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.lumenFocusable
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenAlpha
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.ArtOrGeneratedCover
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.home.ui.GlideHighlight
import dev.odinportal.lumen.home.ui.glideHost
import dev.odinportal.lumen.home.ui.lazyGridScrollShare
import dev.odinportal.lumen.home.ui.thinScrollbar
import dev.odinportal.lumen.home.ui.modalPanel
import dev.odinportal.lumen.home.ui.glideTarget
import dev.odinportal.lumen.home.ui.rememberGlideHighlight
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.ui.LumenIconImage
import dev.odinportal.lumen.home.ui.LumenTabs
import dev.odinportal.lumen.home.ui.decodePx
import dev.odinportal.lumen.home.ui.label
import dev.odinportal.lumen.home.ui.lumenGlassPanel

/*
 * The Library layout (user, 2026-12-07, after the PS5's Game Library): "Library" over the filters as text tabs with their
 * counts (L2 / R2), how many games the filter shows, then a grid of square tiles with the same margin either side. The
 * focused tile is outlined and shows the game's name and status. Sort is L3, named in the button guide (no sort button
 * on screen). The sources stay in the top bar (L1 / R1).
 */

/** Where the grid sits: [columns] square tiles of [tileSu], starting at [leftSu] (the header's left edge too). */
internal data class LibraryGridLayout(val columns: Int, val tileSu: Float, val leftSu: Float, val gridTopSu: Float)

/**
 * Five tiles a row on a wide screen, four on 4:3, one more or fewer for Settings' small or large tiles ([size]); never
 * tiles smaller than [MIN_TILE_SU] or fewer than [MIN_COLUMNS] a row.
 */
internal fun libraryGridLayout(widthSu: Float, heightSu: Float, size: LibraryTileSize = LibraryTileSize.MEDIUM): LibraryGridLayout {
    val room = widthSu - GRID_SIDE_SU * 2
    var columns = ((if (widthSu / heightSu >= WIDE_ASPECT) WIDE_COLUMNS else NARROW_COLUMNS) + size.columns).coerceAtLeast(MIN_COLUMNS)
    fun tile(c: Int) = (room - GRID_GAP_SU * (c - 1)) / c
    while (columns > MIN_COLUMNS && tile(columns) < MIN_TILE_SU) columns--
    return LibraryGridLayout(columns, tile(columns), GRID_SIDE_SU, GRID_TOP_SU)
}

/**
 * The tile a D-pad press goes to in a grid of [count] tiles, [columns] a row, from [index]; null at an edge (Left off the
 * Up off the first row the top bar). Down onto a shorter last row lands on its last tile.
 */
internal fun libraryGridMove(index: Int, count: Int, columns: Int, action: InputAction): Int? {
    if (index !in 0 until count || columns < 1) return null
    val column = index % columns
    return when (action) {
        InputAction.LEFT -> if (column > 0) index - 1 else null
        InputAction.RIGHT -> if (column < columns - 1 && index + 1 < count) index + 1 else null
        InputAction.UP -> (index - columns).takeIf { it >= 0 }
        InputAction.DOWN -> when {
            index + columns < count -> index + columns
            index / columns < (count - 1) / columns -> count - 1
            else -> null
        }
        else -> null
    }
}

/** The line under a focused tile's name: Playing, PC offline, Installed, Not installed, or its source. */
internal fun libraryTileStatus(game: GameView, running: Boolean): String = when {
    running -> "Playing"
    game.entry.hostOffline -> PC_OFFLINE
    game.entry.installState == InstallState.INSTALLED -> "Installed"
    game.entry.installState == InstallState.NOT_INSTALLED -> "Not installed"
    else -> game.entry.source.label()
}

internal const val LIBRARY_GRID_TAG = "library:grid"
internal const val LIBRARY_SORT_MENU_TAG = "library:sortMenu"
internal const val LIBRARY_ART_TAG = "library:art"
internal fun libraryTileNameTag(gameId: String) = "library:name:$gameId"

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LibraryGridContent(
    controller: ShellController,
    games: List<GameView>,
    focus: ScreenFocus,
    selection: Selection,
    filters: List<RowFilter>,
    /** How many games each filter shows in the source, beside its tab. */
    filterCounts: List<Int>,
    filterIndex: Int,
    filterFlash: Int,
    onFilterTap: (Int) -> Unit,
    order: CollectionOrder,
    sortOpen: Boolean,
    onSortPick: (CollectionOrder) -> Unit,
    rowStart: Int,
    settings: GameLibrarySettings = GameLibrarySettings(),
) {
    val scale = Lumen.scale
    val colors = Lumen.colors
    val type = Lumen.typography
    val motion = Lumen.motion
    val layout = remember(scale.viewWidthSu, scale.viewHeightSu, settings.tileSize) { libraryGridLayout(scale.viewWidthSu, scale.viewHeightSu, settings.tileSize) }
    val currentGames = rememberUpdatedState(games)
    val selectedGame = remember { derivedStateOf { currentGames.value.let { all -> all.firstOrNull { it.id == selection.value } ?: all.firstOrNull() } } }
    val settledGame = rememberSettledState(selectedGame) { it?.id }
    Box(Modifier.fillMaxSize()) {
        BackgroundStage(settledGame.value, motion.artCrossfadeLibrary, Modifier.testTag(LIBRARY_ART_TAG))
        Box(Modifier.fillMaxSize().background(colors.scrimAt(ART_SHADE)))
        // darker on the left, where the focused game's header is read over its art
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to colors.scrimAt(LEFT_SHADE), 0.6f to Color.Transparent)))
        Column(Modifier.padding(start = layout.leftSu.su, top = LumenSpacing.TOP_BAR_HEIGHT.su, end = GRID_SIDE_SU.su)) {
            // the focused game in place of a "Library" title (user, 2026-12-07 draft): its logo, then its figures
            Row {
                Box(Modifier.weight(1f)) { LibraryHeader(settledGame.value, controller, focus) }
                // the focused game's achievements at the right, as Art Book and Shelf show them (user 2026-12-07)
                LibraryAchievements(controller, settledGame, Modifier.padding(top = LumenSpacing.S10.su))
            }
            Spacer(Modifier.height(TITLE_GAP_SU.su))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val shown = filterTabWindow(filters.size, filterIndex)
                Box(Modifier.weight(1f)) {
                    LumenTabs(
                        filters.subList(shown.first, shown.last + 1).map { it.label },
                        filterIndex - shown.first,
                        flash = filterFlash,
                        style = type.bodyLarge,
                        onTap = { i -> onFilterTap(i + shown.first) },
                        counts = filterCounts.takeIf { it.size == filters.size }?.subList(shown.first, shown.last + 1),
                    )
                }
                // the sort in use at the tabs' end, with its button (L3), in place of a hint
                Row(
                    Modifier.padding(start = LumenSpacing.S22.su).tapAction(InputAction.LEFT_STICK_PRESS),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ButtonGlyph(InputAction.LEFT_STICK_PRESS, LocalChrome.current.swapConfirmBack)
                    Spacer(Modifier.width(LumenSpacing.S10.su))
                    LText(order.label, type.body, color = colors.ink70)
                }
            }
        }
        // an empty source or filter: the home's empty hero takes the space instead
        if (games.isEmpty()) return@Box

        // the selected game's row composed first (a layout switch, back from a game), so focus can land on it
        fun selectedIndex(): Int = maxOf(0, games.indexOfFirst { it.id == selection.value })
        val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = selectedIndex() / layout.columns * layout.columns)
        LaunchedEffect(rowStart) { if (rowStart > 0) gridState.scrollToItem(selectedIndex() / layout.columns * layout.columns) }
        // focus keeps the focused row clear of the grid's edges, so the next row is always partly drawn (composed) and
        // Up / Down never wait for one
        val scrollSpec = remember(motion) { motion.glideSpec() }
        val marginPx = scale.px(EDGE_MARGIN_SU)
        val bringIntoView = remember(marginPx, scrollSpec) { MarginBringIntoViewSpec(marginPx, scrollSpec) }
        val running = controller.runningGameId
        // the PS5's focus: one outline gliding from tile to tile (drawn by the grid as host, clipped to its viewport)
        val glide = rememberGlideHighlight()
        // more games past an edge: the grid fades out there, as the game page's description does (user, 2026-12-07)
        val fadeBottom by animateFloatAsState(if (gridState.canScrollForward) 1f else 0f, motion.tween(GRID_FADE_MILLIS), label = "gridFadeBottom")
        val fadeTop by animateFloatAsState(if (gridState.canScrollBackward) 1f else 0f, motion.tween(GRID_FADE_MILLIS), label = "gridFadeTop")
        val fadePx = scale.px(GRID_FADE_SU)
        // a source badge on each tile only where the games come from more than one source (All)
        val mixedSources = remember(games) { games.asSequence().map { it.entry.source }.distinct().take(2).count() > 1 }
        val railScope = rememberCoroutineScope()
        CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) {
            Box(Modifier.fillMaxSize()) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(layout.columns),
                    state = gridState,
                    modifier = Modifier
                        .padding(
                            start = (layout.leftSu - GRID_PAD_SU).su,
                            end = (GRID_SIDE_SU - GRID_PAD_SU).su,
                            top = layout.gridTopSu.su,
                            bottom = (LumenSpacing.HINT_BAR_HEIGHT - GRID_PAD_SU).su,
                        )
                        .fillMaxSize()
                        // a thin scrollbar right of the grid (user, 2026-12-07), outside the fade's layer so it isn't cut;
                        // sorted by name, a letter rail stands there instead
                        .then(if (order == CollectionOrder.NAME) Modifier else Modifier.thinScrollbar { lazyGridScrollShare(gridState, layout.columns) })
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            if (fadeTop > 0f || fadeBottom > 0f) {
                                val edge = (fadePx / size.height).coerceIn(0f, 0.5f)
                                val fade = Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = 1f - fadeTop),
                                    edge to Color.Black,
                                    1f - edge to Color.Black,
                                    1f to Color.Black.copy(alpha = 1f - fadeBottom),
                                )
                                drawRect(fade, blendMode = BlendMode.DstIn)
                            }
                        }
                        // the host is the grid's viewport and clips to it: a tile scrolled under the header by touch
                        // takes its outline with it (user, 2026-12-07: it stayed drawn over the title and tabs)
                        .glideHost(glide, clipToBounds = true)
                        .testTag(LIBRARY_GRID_TAG),
                    contentPadding = PaddingValues(GRID_PAD_SU.su),
                    horizontalArrangement = Arrangement.spacedBy(GRID_GAP_SU.su),
                    verticalArrangement = Arrangement.spacedBy(GRID_GAP_SU.su),
                ) {
                    items(games, key = { it.id }, contentType = { GRID_TILE }) { game ->
                        LibraryTile(
                            game = game,
                            tileSu = layout.tileSu,
                            running = game.id == running,
                            focus = focus,
                            onActivate = { controller.launch(game.entry) },
                            glide = glide,
                            onFocused = { selection.value = game.id },
                            names = settings.names,
                            dimNotInstalled = settings.dimNotInstalled,
                            sourcePackage = if (mixedSources) controller.deps.sourceApps.packageName(game.entry.source) else null,
                            sourceBadge = mixedSources,
                        )
                    }
                }
                if (order == CollectionOrder.NAME) {
                    LetterRail(
                        games,
                        selectedGame.value,
                        onPick = { index ->
                            railScope.launch { gridState.scrollToItem(index / layout.columns * layout.columns) }
                            selection.value = games[index].id
                            focus.focus(HomeKeys.grid(games[index].id))
                        },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = (layout.gridTopSu + GRID_PAD_SU).su, bottom = (LumenSpacing.HINT_BAR_HEIGHT + GRID_PAD_SU).su)
                            .width(GRID_SIDE_SU.su)
                            .fillMaxHeight(),
                    )
                }
            }
        }

        // [ModalMotion], as every modal: it fades out in place (its rows no longer take focus meanwhile)
        val sortModal = dev.odinportal.lumen.home.ui.rememberModalState(sortOpen)
        if (sortModal.visible) {
            SortMenu(
                order,
                focus,
                onSortPick,
                // over the grid's right end, under the count line (L3 opens it; no button to sit beside)
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = GRID_SIDE_SU.su, top = (layout.gridTopSu + GRID_PAD_SU).su)
                    .then(Modifier.modalPanel(sortModal, fade = true)),
                interactive = sortOpen,
            )
        }
    }
}

/** The orders to sort by (L3); the one in use is marked. Up / Down, A picks, B or L3 closes. */
@Composable
private fun SortMenu(order: CollectionOrder, focus: ScreenFocus, onPick: (CollectionOrder) -> Unit, modifier: Modifier, interactive: Boolean = true) {
    val colors = Lumen.colors
    val shapes = Lumen.shapes
    val type = Lumen.typography
    Column(
        modifier
            .zIndex(2f)
            .width(SORT_MENU_WIDTH_SU.su)
            .lumenGlassPanel(shapes.dialog)
            .padding(vertical = LumenSpacing.S8.su)
            .then(if (interactive) Modifier.testTag(LIBRARY_SORT_MENU_TAG) else Modifier),
    ) {
        CollectionOrder.entries.forEachIndexed { i, option ->
            var focused by remember { mutableStateOf(false) }
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(SORT_ROW_SU.su)
                    .background(if (focused) colors.ink else Color.Transparent)
                    .then(if (interactive) Modifier.lumenFocusable(focus, HomeKeys.sortOption(i), { onPick(option) }, onFocusChanged = { focused = it }) else Modifier)
                    .padding(horizontal = LumenSpacing.S22.su),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val ink = if (focused) colors.scrim.copy(alpha = 1f) else colors.ink
                LText(option.label, type.body, Modifier.weight(1f), color = ink)
                if (option == order) LumenIconImage(LumenIcon.DONE, ink, Modifier.size(SORT_CHECK_SU.su))
            }
        }
    }
}

/**
 * A square tile: the game's square art (else its cover, cropped), sharp corners. Focused, the grid's gliding outline
 * comes to it and it shows its name and status at the bottom left over a dark fade. Not installed, it is dimmed as elsewhere.
 */
@Composable
private fun LibraryTile(
    game: GameView,
    tileSu: Float,
    running: Boolean,
    focus: ScreenFocus,
    glide: GlideHighlight,
    onActivate: () -> Unit,
    onFocused: () -> Unit,
    names: LibraryTileNames = LibraryTileNames.FOCUSED,
    dimNotInstalled: Boolean = true,
    sourcePackage: String? = null,
    sourceBadge: Boolean = false,
) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val motion = Lumen.motion
    var focused by remember { mutableStateOf(false) }
    // the name fades and rises in when focus lands and fades out when it leaves (user, 2026-12-07: it popped)
    val captionState = animateFloatAsState(
        when (names) {
            LibraryTileNames.ALWAYS -> 1f
            LibraryTileNames.OFF -> 0f
            LibraryTileNames.FOCUSED -> if (focused) 1f else 0f
        },
        motion.tween(motion.focus),
        label = "libraryTile",
    )
    val progress by captionState
    // composed while it shows or fades out; derived, so the fade's frames redraw its layer without recomposing the tile
    val captionShown by remember { derivedStateOf { captionState.value > 0f } }
    val captionRisePx = if (motion.reduced) 0f else scale.px(CAPTION_RISE_SU)
    Box(
        Modifier
            .size(tileSu.su)
            .glideTarget(glide, game.id, focused)
            .lumenFocusable(
                focus,
                HomeKeys.grid(game.id),
                onActivate,
                tapActivatesUnfocused = false,
                onFocusChanged = {
                    focused = it
                    if (it) onFocused()
                },
            ),
    ) {
        val px = decodePx(scale, tileSu, 1f)
        val notInstalled = dimNotInstalled && game.entry.installState == InstallState.NOT_INSTALLED
        ArtOrGeneratedCover(
            game,
            game.tileArt,
            Modifier
                .fillMaxSize()
                .graphicsLayer { if (notInstalled) alpha = LumenAlpha.NOT_INSTALLED }
                .clip(Lumen.shapes.tileFace),
            px,
            px,
        )
        if (sourceBadge) SourceBadge(game.entry.source, sourcePackage, Modifier.align(Alignment.TopStart).padding(TILE_BADGE_INSET_SU.su))
        // not installed: a download arrow as well as the dim, out of the way of the name when it shows
        if (game.entry.installState == InstallState.NOT_INSTALLED) {
            DownloadBadge(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(TILE_BADGE_INSET_SU.su)
                    .graphicsLayer { alpha = 1f - progress },
            )
        }
        if ((focused && names != LibraryTileNames.OFF) || captionShown) {
            Column(
                Modifier
                    .testTag(libraryTileNameTag(game.id))
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = progress
                        translationY = (1f - progress) * captionRisePx
                    }
                    .background(Brush.verticalGradient(listOf(Color.Transparent, colors.scrimAt(TILE_SHADE))))
                    .padding(start = LumenSpacing.S16.su, end = LumenSpacing.S16.su, top = LABEL_FADE_SU.su, bottom = LumenSpacing.S14.su),
            ) {
                LText(game.title, type.bodyStrong, maxLines = 2, color = colors.ink)
                LText(libraryTileStatus(game, running), type.bodySmall, color = colors.ink70)
            }
        }
    }
}

private const val GRID_TILE = "tile"
/** The same margin left and right of the header and grid (user, 2026-12-07: "make the left and right symmetrical"). */
private const val GRID_SIDE_SU = LumenSpacing.CONTENT_LEFT
private const val GRID_GAP_SU = 16f

/** Room round the tiles inside the grid's clip, for the focus outline. */
private const val GRID_PAD_SU = 8f

/** Top bar, the title and the tabs. */
private const val GRID_TOP_SU = LumenSpacing.TOP_BAR_HEIGHT + 150f + 66f // the header (HEADER_SU), its gap and the tabs
private const val TITLE_GAP_SU = 8f
private const val WIDE_ASPECT = 1.55f
private const val WIDE_COLUMNS = 5
private const val NARROW_COLUMNS = 4
private const val MIN_COLUMNS = 3
private const val MIN_TILE_SU = 170f
private const val EDGE_MARGIN_SU = 48f

/** How deep the grid's edge fades are (inside [EDGE_MARGIN_SU] plus the padding, so a focused tile is never faded). */
private const val GRID_FADE_SU = 56f
private const val GRID_FADE_MILLIS = 180
private const val SORT_MENU_WIDTH_SU = 300f
private const val SORT_ROW_SU = 56f
private const val SORT_CHECK_SU = 26f
private const val TILE_SHADE = 0.85f
private const val LABEL_FADE_SU = 48f

/** How far the focused tile's name rises as it fades in. */
private const val CAPTION_RISE_SU = 10f
// Slightly lighter than the main backdrop when game art is hidden.
private const val BACKDROP_SHADE = 0.12f

/** Over game art (Settings > Library > Background): dark enough for the title, tabs and names. */
private const val ART_SHADE = 0.5f

/** The extra shade at the left edge over game art, fading out by 60 % of the width. */
private const val LEFT_SHADE = 0.55f

/** The focused game's header: its whole box, and its logo's. */
private const val HEADER_SU = 150f
private const val HEADER_LOGO_SU = 86f
private const val HEADER_LOGO_WIDTH_SU = 520f
private const val TILE_BADGE_INSET_SU = 10f
private const val SOURCE_BADGE_SU = 34f
private const val RAIL_LETTER_SU = 26f


/**
 * The focused game over the grid: its logo (its name where it has none) and its figures, the source among them. It
 * follows the settled selection and crossfades, so a held direction doesn't flash every game past.
 */
@Composable
private fun LibraryHeader(game: GameView?, controller: ShellController, focus: ScreenFocus) {
    val type = Lumen.typography
    val scale = Lumen.scale
    val motion = Lumen.motion
    Crossfade(game, Modifier.height(HEADER_SU.su).fillMaxWidth(), animationSpec = motion.tween(motion.focus), label = "libraryHeader") { shown ->
        if (shown == null) return@Crossfade
        Column {
            Box(Modifier.height(HEADER_LOGO_SU.su), contentAlignment = Alignment.CenterStart) {
                val name = @Composable { LText(shown.title, type.screenTitle, maxLines = 1) }
                val logo = shown.logoArt
                if (logo != null) {
                    GameLogo(logo, Modifier.height(HEADER_LOGO_SU.su).width(HEADER_LOGO_WIDTH_SU.su), fallback = name)
                } else {
                    name()
                }
            }
            Spacer(Modifier.height(LumenSpacing.S10.su))
            if (controller.isRunning(shown.entry)) {
                RunningGameActions(
                    onResume = { controller.launch(shown.entry) },
                    onClose = { controller.closeGame(shown.entry) },
                    horizontal = true,
                    focus = focus,
                    resumeKey = HomeKeys.RUN_RESUME,
                    closeKey = HomeKeys.RUN_CLOSE,
                )
            } else {
                StatRow(spotlightStats(shown, controller.deps.sourceApps.packageName(shown.entry.source), null))
            }
        }
    }
}

/** The game's source as a small dark disc on its tile (All shows several sources). */
@Composable
private fun SourceBadge(source: GameSource, packageName: String?, modifier: Modifier) {
    val colors = Lumen.colors
    Box(
        modifier
            .size(SOURCE_BADGE_SU.su)
            .background(colors.scrimAt(0.55f), Lumen.shapes.circle)
            .border(Lumen.strokes.hairline, colors.inkAt(0.22f), Lumen.shapes.circle),
        contentAlignment = Alignment.Center,
    ) {
        val tab = SourceTab.entries.firstOrNull { it.source == source } ?: return@Box
        SourceLogoGlyph(tab, packageName, colors.ink, SOURCE_BADGE_SU * 0.5f)
    }
}

/** The first letter a game sorts under: A to Z, else #. */
internal fun libraryLetter(title: String): Char {
    val c = title.trimStart().firstOrNull()?.uppercaseChar() ?: return '#'
    return if (c in 'A'..'Z') c else '#'
}

/**
 * The letters of the games sorted by name, right of the grid (user, 2026-12-07 draft); the focused game's letter is
 * lit, and a tap goes to that letter's first game.
 */
@Composable
private fun LetterRail(games: List<GameView>, focused: GameView?, onPick: (Int) -> Unit, modifier: Modifier) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val firsts = remember(games) {
        val out = LinkedHashMap<Char, Int>()
        games.forEachIndexed { i, g -> out.getOrPut(libraryLetter(g.title)) { i } }
        out.toList()
    }
    if (firsts.size < 2) return
    val lit = focused?.let { libraryLetter(it.title) }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
        firsts.forEach { (letter, index) ->
            val on = letter == lit
            Box(
                Modifier
                    .size(RAIL_LETTER_SU.su)
                    .background(if (on) colors.ink else Color.Transparent, Lumen.shapes.circle)
                    .tapAction(InputAction.CONFIRM) { onPick(index) },
                contentAlignment = Alignment.Center,
            ) {
                LText(letter.toString(), type.microCapsBold, color = if (on) colors.scrim.copy(alpha = 1f) else colors.ink55)
            }
        }
    }
}
