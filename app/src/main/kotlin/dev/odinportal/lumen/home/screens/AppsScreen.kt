package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.shell.tapAction
import dev.odinportal.lumen.home.ui.LocalChrome
import dev.odinportal.lumen.home.ui.ButtonGlyph
import dev.odinportal.lumen.home.ui.LumenTabs
import dev.odinportal.lumen.home.ui.FieldFrame
import dev.odinportal.lumen.home.ui.rememberTextEntry
import androidx.compose.ui.focus.onFocusChanged
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.core.library.GameIds
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.mutableStateOf
import dev.odinportal.lumen.home.ui.thinScrollbar
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import dev.odinportal.lumen.home.shell.LocalInputDispatch
import dev.odinportal.lumen.home.shell.swipeSteps
import dev.odinportal.lumen.home.shell.tapToFocus
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.zIndex
import dev.odinportal.lumen.home.images.LumenImages
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.InstalledApp
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.ArtImage
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.GlideLook
import dev.odinportal.lumen.home.ui.glideHost
import dev.odinportal.lumen.home.ui.glideTarget
import dev.odinportal.lumen.home.ui.rememberGlideHighlight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import dev.odinportal.lumen.home.theme.LumenShapes

/**
 * Installed non-game apps. A opens; Options opens app actions, X adds it to games, Y searches, B goes back.
 */
@Composable
fun AppsScreen(controller: ShellController, entry: BackStackEntry) {
    val apps by produceState<List<InstalledApp>?>(null) {
        value = withContext(Dispatchers.IO) { controller.deps.systemActions.installedApps() }
    }
    val all = apps.orEmpty()
    val games by controller.deps.library.games.collectAsStateWithLifecycle()
    val hiddenGames by controller.deps.libraryActions.hiddenGames.collectAsStateWithLifecycle()
    val pinnedApps by controller.deps.preferences.pinnedApps.collectAsStateWithLifecycle()
    val hiddenGameIds = remember(hiddenGames) { hiddenGames.mapTo(HashSet()) { it.id } }
    val gameIds = remember(games, pinnedApps) {
        val pinned = pinnedApps.toHashSet()
        games.filterNot { it.id in pinned }.mapTo(HashSet()) { it.id }
    }
    val visible = remember(all, hiddenGameIds, gameIds) {
        all.filterNot { it.isGame || GameIds.android(it.packageName) in hiddenGameIds || GameIds.android(it.packageName) in gameIds }
    }
    // categories from Android's own (user, 2026-12-07); a tab with no apps isn't shown
    val tabs = remember(visible) { AppTab.entries.filter { tab -> tab == AppTab.ALL || visible.any { tab.matches(it) } } }
    var selectedTab by rememberSaveable { mutableStateOf(AppTab.ALL.name) }
    val selectedIndex = tabs.indexOfFirst { it.name == selectedTab }
    val tabIndex = selectedIndex.coerceAtLeast(0)
    val tab = tabs[tabIndex]
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val searchField = rememberTextEntry(controller.onKeyboardToggled)
    var index by rememberSaveable { mutableIntStateOf(0) }
    var firstRow by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(tabs, selectedTab) {
        if (selectedIndex < 0) {
            selectedTab = AppTab.ALL.name
            index = 0
            firstRow = 0
        }
    }
    val list = remember(visible, tab, query) {
        visible.filter { tab.matches(it) && (query.isBlank() || it.label.contains(query.trim(), ignoreCase = true)) }
    }
    // (an app removed while Lumen was away can leave the kept place past the end)
    val focused = index.coerceIn(0, (list.size - 1).coerceAtLeast(0))
    val rows = (list.size + APPS_COLUMNS - 1) / APPS_COLUMNS
    val first = appsWindowStart(firstRow, focused / APPS_COLUMNS, APPS_FULL_ROWS, rows)
    val focusedApp = list.getOrNull(focused)

    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.LEFT, InputAction.RIGHT, InputAction.UP, InputAction.DOWN -> gridMove(focused, action, list.size, APPS_COLUMNS)?.let {
                index = it
                firstRow = appsWindowStart(first, it / APPS_COLUMNS, APPS_FULL_ROWS, rows)
                controller.sounds.play(UiSound.MOVE)
            }
            InputAction.CONFIRM -> list.getOrNull(focused)?.let { controller.openApp(it.packageName, it.label) }
            // any app as a game (user, 2026-12-07: a recomp, an emulator), then a platform of its own from its options
            InputAction.INFO -> list.getOrNull(focused)?.let { controller.addAppAsGame(it.packageName, it.label) }
            InputAction.OPTIONS -> {
                val app = focusedApp ?: return@ScreenInput false
                controller.navigate(Destination.AppOptions(app.packageName, app.label))
            }
            // Y searches by name, as the PS5's All apps
            InputAction.ALT -> {
                controller.sounds.play(UiSound.CONFIRM)
                searching = true
                searchField.open()
            }
            // L2 / R2 step through the categories
            InputAction.PREV_FILTER, InputAction.NEXT_FILTER -> {
                val next = (tabIndex + if (action == InputAction.NEXT_FILTER) 1 else -1).coerceIn(0, tabs.size - 1)
                if (next != tabIndex) {
                    selectedTab = tabs[next].name
                    index = 0
                    firstRow = 0
                    controller.sounds.play(UiSound.MOVE)
                }
            }
            // B hides the keyboard, then ends the search, then leaves
            InputAction.BACK -> when {
                searchField.putKeyboardAway() -> Unit
                searching -> {
                    searching = false
                    query = ""
                    index = 0
                    firstRow = 0
                    controller.sounds.play(UiSound.BACK)
                }
                else -> return@ScreenInput false
            }
            else -> return@ScreenInput false
        }
        true
    }
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, if (searchField.keyboardUp) "Hide keyboard" else if (searching) "End search" else "Back")),
            right = listOfNotNull(
                Hint(InputAction.OPTIONS, "Options").takeIf { list.isNotEmpty() },
                Hint(InputAction.INFO, "Add to games").takeIf { list.isNotEmpty() },
                Hint(InputAction.ALT, "Search"),
                Hint(InputAction.CONFIRM, "Open").takeIf { list.isNotEmpty() },
            ),
        ),
    )

    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    // the five columns always fit across: on a near-square panel the grid shrinks a little rather than run off the side
    val k = minOf(scale.seleneFit, scale.viewWidthSu / (APPS_COLUMNS * TILE + (APPS_COLUMNS - 1) * GAP + 2 * APPS_SIDE))
    // the grid centred on the screen (no empty band on the right, user 2026-12-05)
    val side = appsSide(scale.viewWidthSu / k)
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = (side * k).su, top = (HEADER_TOP * k).su)) {
            // the PS5's All apps header: a small grid mark and the name (user, 2026-12-07)
            Row(Modifier.width(((scale.viewWidthSu / k - 2 * side) * k).su), verticalAlignment = Alignment.CenterVertically) {
                AppsMark(k)
                Spacer(Modifier.width((22f * k).su))
                LText("All apps", type.title.copy(fontSize = scale.sp(28f * k)), color = colors.ink)
                Spacer(Modifier.weight(1f))
                // the search, at the right as the PS5's: a field while searching, else its button
                if (searching) {
                    FieldFrame(k, active = searchField.focused, modifier = Modifier.width((SEARCH_WIDTH * k).su)) {
                        if (query.isEmpty()) LText("Search apps", type.body.copy(fontSize = scale.sp(20f * k)), color = colors.inkAt(0.4f))
                        androidx.compose.foundation.text.BasicTextField(
                            value = query,
                            onValueChange = {
                                query = it.take(40)
                                index = 0
                                firstRow = 0
                                controller.deps.idle.onInput()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(APPS_SEARCH_FIELD)
                                .focusRequester(searchField.focusRequester)
                                .onFocusChanged { searchField.focused = it.isFocused },
                            singleLine = true,
                            textStyle = type.body.copy(fontSize = scale.sp(20f * k), color = colors.ink),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(colors.focus),
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { searchField.hideKeyboard() }),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                        )
                    }
                } else {
                    Row(Modifier.tapAction(InputAction.ALT), verticalAlignment = Alignment.CenterVertically) {
                        ButtonGlyph(InputAction.ALT, LocalChrome.current.swapConfirmBack)
                        Spacer(Modifier.width((10f * k).su))
                        LText("Search", type.body.copy(fontSize = scale.sp(20f * k)), color = colors.ink70)
                    }
                }
            }
            if (tabs.size > 1) {
                Spacer(Modifier.height((22f * k).su))
                LumenTabs(
                    tabs.map { it.label },
                    tabIndex,
                    style = type.bodyLarge.copy(fontSize = scale.sp(22f * k)),
                    counts = tabs.map { t -> visible.count { t.matches(it) } },
                    onTap = { i ->
                        selectedTab = tabs[i].name
                        index = 0
                        firstRow = 0
                    },
                )
            }
            if (apps != null && list.isEmpty()) {
                LText(if (query.isNotBlank()) "No apps match" else "No apps found", type.bodyLarge.copy(fontSize = scale.sp(21f * k)), Modifier.padding(top = (24f * k).su), color = colors.ink70)
            }
        }
        if (list.isNotEmpty()) {
            AppsGrid(
                list,
                focused,
                first,
                k,
                Modifier.offset(x = ((side - GRID_PAD) * k).su, y = ((GRID_TOP - GRID_PAD) * k).su),
            ) { i ->
                index = i
                firstRow = appsWindowStart(first, i / APPS_COLUMNS, APPS_FULL_ROWS, rows)
            }
        }
    }
}

/**
 * The first row the window shows: it moves only as far as it must to keep [focusedRow] among the [fullRows] whole rows
 * (the next row peeks in below, faded), and never past the last row.
 */
internal fun appsWindowStart(current: Int, focusedRow: Int, fullRows: Int, rows: Int): Int {
    val start = when {
        focusedRow < current -> focusedRow
        focusedRow > current + fullRows - 1 -> focusedRow - fullRows + 1
        else -> current
    }
    return start.coerceIn(0, (rows - fullRows).coerceAtLeast(0))
}

/**
 * Five across, [TILE] px squares [GAP] apart. The window glides (220 ms) only when the focus leaves its three whole rows;
 * rows leaving over the top fade out, and the next row peeks in faded below when there is more. Each tile is drawn from its cached art; only the focused one carries the ring, the
 * glow and the name.
 */
@Composable
private fun AppsGrid(apps: List<InstalledApp>, focused: Int, firstRow: Int, k: Float, modifier: Modifier, onTap: (Int) -> Unit) {
    val scale = Lumen.scale
    val dispatch = LocalInputDispatch.current
    val colors = Lumen.colors
    val pitch = TILE + GAP
    val pitchY = TILE + ROW_GAP
    val rows = (apps.size + APPS_COLUMNS - 1) / APPS_COLUMNS
    val shift = remember { Animatable(firstRow.toFloat()) }
    LaunchedEffect(firstRow) { shift.animateTo(firstRow.toFloat(), tween(220, easing = LumenEasing.CubicOut)) }
    val bottomFade = scale.px(if (firstRow + APPS_FULL_ROWS < rows) BOTTOM_FADE * k else 0f)
    val tileShape = RoundedCornerShape((TILE_RADIUS * k).su)
    val decode = remember(scale, k) { (ceil(scale.px(TILE * k) * FOCUS_SCALE / 16f) * 16f).toInt() }
    // the PS5's focus: one outline gliding from tile to tile, growing with the focused tile (drawn outside the window's
    // clip and fade)
    val focusGlide = rememberGlideHighlight()
    Box(
        modifier
            .width(((APPS_COLUMNS * pitch - GAP + 2 * GRID_PAD) * k).su)
            .height(((GRID_PAD + APPS_FULL_ROWS * pitchY + PEEK) * k).su)
            // a thin scrollbar right of the window while there are more rows than show
            .thinScrollbar { if (rows <= APPS_FULL_ROWS) null else APPS_FULL_ROWS.toFloat() / rows to (shift.value / (rows - APPS_FULL_ROWS)).coerceIn(0f, 1f) }
            .testTag(APPS_WINDOW_TAG)
            // touch: a drag steps the focus a row at a time (the window glides as for Up / Down)
            .swipeSteps(horizontal = false, stepPx = scale.px((TILE + ROW_GAP) * k)) { dispatch(if (it > 0) InputAction.DOWN else InputAction.UP) }
            // clipped to the window: rows gliding under its edge took the outline past it (user, 2026-12-07)
            .glideHost(focusGlide, fill = false, clipToBounds = true)
            .clipToBounds()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val h = size.height
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Black,
                        ((h - bottomFade) / h).coerceIn(0.5f, 1f) to Color.Black,
                        1f to (if (bottomFade > 0f) Color.Transparent else Color.Black),
                    ),
                    blendMode = BlendMode.DstIn,
                )
            },
    ) {
        apps.forEachIndexed { i, app ->
            val r = i / APPS_COLUMNS
            if (r < firstRow - 1 || r > firstRow + APPS_FULL_ROWS + 1) return@forEachIndexed
            val c = i % APPS_COLUMNS
            val on = i == focused
            val lift by animateFloatAsState(if (on) 1f else 0f, Lumen.motion.focusSpec(), label = "appFocus")
            Box(
                Modifier
                    .offset(x = ((GRID_PAD + c * pitch) * k).su, y = (GRID_PAD * k).su)
                    .zIndex(if (on) 1f else 0f)
                    .graphicsLayer {
                        translationY = (r - shift.value) * pitchY * k * scale.pxPerSu
                        // a row leaving over the top fades out as it goes (the window's top edge stays crisp for the
                        // focused row's ring)
                        alpha = (1f - (shift.value - r)).coerceIn(0f, 1f)
                        val grow = 1f + (FOCUS_SCALE - 1f) * lift
                        scaleX = grow
                        scaleY = grow
                    }
                    .size((TILE * k).su)
                    .testTag(appTileTag(app.packageName))
                    // touch: the first tap focuses an app, the next opens it (A)
                    .tapToFocus(on, onFocus = { onTap(i) })
                    .glideTarget(
                        focusGlide,
                        app.packageName,
                        on,
                        GlideLook(
                            cornerPx = scale.px(TILE_RADIUS * k),
                            outsetPx = scale.px(RING_GAP * k),
                            live = true,
                            // the grow and the window's glide are in the layer: read here, they redraw the outline
                            alpha = { if ((lift + shift.value).isNaN()) 0f else 1f },
                        ),
                    ),
            ) {
                Box(Modifier.fillMaxSize().clip(tileShape).background(colors.glass86)) {
                    ArtImage(LumenImages.appTileModel(app.packageName), Modifier.fillMaxSize(), decode, decode, fallback = {})
                    // the name in the tile over a dark fade at its foot (user, 2026-12-07: better than under it)
                    if (lift > 0f) AppName(app.label, k, Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = lift })
                }
            }
        }
    }
}

/** The focused tile's name, centred at the foot over a soft shade that rises from it. */
@Composable
private fun AppName(label: String, k: Float, modifier: Modifier) {
    val colors = Lumen.colors
    val scale = Lumen.scale
    Box(
        modifier
            .fillMaxWidth()
            .fillMaxHeight(0.5f)
            .background(Brush.verticalGradient(0f to Color.Transparent, 1f to colors.scrim65)),
        contentAlignment = Alignment.BottomCenter,
    ) {
        LText(
            label,
            Lumen.typography.bodyStrong.copy(fontSize = scale.sp(20f * k)),
            Modifier.padding(start = (16f * k).su, end = (16f * k).su, bottom = (14f * k).su),
            color = colors.ink,
            maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/** The header's mark: four squares in a glass tile. */
@Composable
private fun AppsMark(k: Float) {
    val colors = Lumen.colors
    val ink = colors.ink
    Box(
        Modifier
            .size((52f * k).su)
            .background(colors.inkAt(0.12f), RoundedCornerShape((10f * k).su)),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.Canvas(Modifier.size((24f * k).su)) {
            val g = size.width * 0.14f
            val c = (size.width - g) / 2f
            for (x in 0..1) for (y in 0..1) {
                drawRoundRect(ink, androidx.compose.ui.geometry.Offset(x * (c + g), y * (c + g)), androidx.compose.ui.geometry.Size(c, c), androidx.compose.ui.geometry.CornerRadius(c * 0.18f))
            }
        }
    }
}

internal fun appTileTag(packageName: String) = "appTile:$packageName"
internal const val APPS_SEARCH_FIELD = "apps:search"

/** The Apps page's pin for [packageName]: Unpin when pinned, nothing for a game ([gameIds]), else Pin. */
internal fun appPinLabel(packageName: String, gameIds: Set<String>, pinnedApps: Collection<String>): String? {
    val id = GameIds.android(packageName)
    return when {
        id in pinnedApps -> UNPIN_FROM_HOME
        id in gameIds -> null
        else -> PIN_TO_HOME
    }
}

internal const val APPS_WINDOW_TAG = "appsWindow"
internal const val APPS_COLUMNS = 5
internal const val APPS_FULL_ROWS = 2

// px on a 1080-line screen (× k)
/** The least margin beside the grid (a near-square panel); the device's is far wider, the grid being centred. */
private const val APPS_SIDE = 40f

/** The grid's left edge on a [widthPx]-wide screen (× k): centred, never closer to the edge than [APPS_SIDE]. */
internal fun appsSide(widthPx: Float): Float = maxOf(APPS_SIDE, (widthPx - (APPS_COLUMNS * TILE + (APPS_COLUMNS - 1) * GAP)) / 2f)
private const val GRID_TOP = 236f
private const val SEARCH_WIDTH = 520f
private const val HEADER_TOP = 46f
/** Between rows: room for the focused tile's name under it. */
private const val ROW_GAP = 18f // the same as GAP
private const val NAME_GAP = 12f
/** Room inside the clipped window for the focused tile's growth, ring and glow. */
private const val GRID_PAD = 36f
private const val TILE = 290f
private const val GAP = 18f
private const val TILE_RADIUS = LumenShapes.SHARP_SU
private const val RING_GAP = 6f
/** How much of the row after the last whole one shows (faded) when there is more below. */
private const val PEEK = 60f
private const val BOTTOM_FADE = 70f
private const val FOCUS_SCALE = 1.06f


/** The Apps page's categories, from Android's ApplicationInfo.category. */
internal enum class AppTab(val label: String) {
    ALL("All"), MEDIA("Media"), TOOLS("Tools"), SOCIAL("Social"), OTHER("Other");

    fun matches(app: InstalledApp): Boolean = this == ALL || this == of(app.category)

    companion object {
        fun of(category: Int): AppTab = when (category) {
            android.content.pm.ApplicationInfo.CATEGORY_AUDIO,
            android.content.pm.ApplicationInfo.CATEGORY_VIDEO,
            android.content.pm.ApplicationInfo.CATEGORY_IMAGE -> MEDIA
            android.content.pm.ApplicationInfo.CATEGORY_PRODUCTIVITY,
            android.content.pm.ApplicationInfo.CATEGORY_MAPS,
            android.content.pm.ApplicationInfo.CATEGORY_ACCESSIBILITY -> TOOLS
            android.content.pm.ApplicationInfo.CATEGORY_SOCIAL,
            android.content.pm.ApplicationInfo.CATEGORY_NEWS -> SOCIAL
            else -> OTHER
        }
    }
}
