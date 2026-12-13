package dev.odinportal.lumen.home.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.core.store.StoreCatalog
import dev.odinportal.lumen.core.store.StoreDetails
import dev.odinportal.lumen.core.store.StoreFeeds
import dev.odinportal.lumen.core.store.StoreItem
import dev.odinportal.lumen.core.store.StoreLookup
import dev.odinportal.lumen.core.store.StoreState
import dev.odinportal.lumen.core.store.storeKey
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.LocalInputDispatch
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.swipeSteps
import dev.odinportal.lumen.home.shell.tapToFocus
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.ArtImage
import dev.odinportal.lumen.home.ui.HeldLayers
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.LoadingCard
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.ui.LumenIconImage
import dev.odinportal.lumen.home.ui.StoreMark
import dev.odinportal.lumen.home.ui.decodePx
import dev.odinportal.lumen.home.ui.focusGlow
import kotlin.math.roundToInt

/** The store filters ("Store opens on" picks one of these). */
val STORE_TABS = listOf("All", "Steam", "Epic Games", "GOG", "Xbox", "More stores")

/** The Store's tab row: the store filters, then Browse. */
internal val STORE_PAGE_TABS = STORE_TABS + "Browse"
internal val BROWSE_TAB = STORE_TABS.size

/** The PS5 Store's sizes, in Selene's 1080p units (the hint bar takes the bottom 130). */
private const val MARGIN = 110f
private const val CONTENT_TOP = 168f
private const val LABEL_H = 48f
private const val SECTION_GAP = 40f
private const val CARD = 420f
private const val CARD_PITCH = CARD + 24f
/** The cards are as wide as the stores' pictures, so the picture shows whole (the stores have no square art). */
private const val CARD_H = CARD / (616f / 353f)
private const val BANNER_H = 540f
private const val MORE_W = 330f
private const val MORE_H = 260f
private const val MORE_PITCH = MORE_W + 24f

/** The space round a focused tile for its outline (PS5's gap between the picture and the line). */
private const val FRAME_GAP = 6f

/** Selene's hint bar height: the page fades out behind it. */
private const val HINT_BAR = 130f

/** The stores' pictures: Steam's capsules are 616 × 353. */
private const val WIDE = 616f / 353f

/** The rows a tab shows and the lists each is made of (mixed in turn), as Selene's RowsFor. */
fun storeRows(tab: Int): List<Pair<String, List<String>>> = when (STORE_TABS.getOrNull(tab)) {
    "Steam" -> listOf("On sale" to listOf("steam:sale"), "Top sellers" to listOf("steam:top"), "New releases" to listOf("steam:new"), "Coming soon" to listOf("steam:soon"))
    "Epic Games" -> listOf("Free now" to listOf("epic:free"), "Free next" to listOf("epic:next"), "On sale" to listOf("epic:sale"))
    "GOG" -> listOf("On sale" to listOf("gog:sale"), "Bestsellers" to listOf("gog:best"))
    "Xbox" -> listOf("PC Game Pass" to listOf("xbox:gamepass"))
    "More stores" -> listOf("Best deals" to listOf("deals:best"))
    else -> listOf(
        "Free now" to listOf("epic:free"),
        "On sale" to listOf("steam:sale", "epic:sale", "gog:sale"),
        "Top sellers" to listOf("steam:top"),
        "New releases" to listOf("steam:new"),
        "PC Game Pass" to listOf("xbox:gamepass"),
        "Best deals in other stores" to listOf("deals:best"),
        "Coming soon" to listOf("epic:next", "steam:soon"),
    )
}

/** Lists mixed in turn (one from each, then the next of each), each game once. */
fun mixStoreLists(state: StoreState, keys: List<String>): List<StoreItem> {
    val lists = keys.map(state::list)
    val all = ArrayList<StoreItem>()
    val seen = HashSet<String>()
    var i = 0
    while (lists.any { i < it.size }) {
        lists.forEach { list -> if (i < list.size && seen.add(storeKey(list[i].title))) all += list[i] }
        i++
    }
    return all
}

/** One part of a Store tab's page, top to bottom. */
sealed interface StoreSection {
    val title: String
}

/** A row of big square cards. */
data class StoreRow(override val title: String, val keys: List<String>, val items: List<StoreItem>) : StoreSection

/** The big wide banner: one game picked from the tab's lists. */
data class StoreFeatured(val item: StoreItem) : StoreSection {
    override val title: String get() = "Featured"
}

/** Tiles that open Browse on a list. */
data class StoreSeeMore(val sets: List<StoreBrowseSet>) : StoreSection {
    override val title: String get() = "See more"
}

/**
 * A tab's page, as the PS5 Store's: its first row, the featured banner, the other rows, then "See more" (every list of
 * the tab, then each list). Empty while nothing has loaded.
 */
internal fun storeSections(tab: Int, state: StoreState): List<StoreSection> {
    val rows = storeRows(tab).mapNotNull { (title, keys) -> mixStoreLists(state, keys).takeIf { it.isNotEmpty() }?.let { StoreRow(title, keys, it) } }
    if (rows.isEmpty()) return emptyList()
    val sections = ArrayList<StoreSection>()
    sections += rows.first()
    storeFeatured(rows)?.let { sections += StoreFeatured(it) }
    sections += rows.drop(1)
    val all = StoreBrowseSet(STORE_ALL_GAMES, rows.flatMap { it.keys }.distinct())
    sections += StoreSeeMore(listOf(all) + rows.map { StoreBrowseSet(it.title, it.keys) })
    return sections
}

/** The banner's game: the biggest discount near the top of the tab's lists (one with a picture), else the first game. */
internal fun storeFeatured(rows: List<StoreRow>): StoreItem? {
    val near = rows.flatMap { it.items.take(FEATURED_POOL) }
    val pool = near.filter { it.image != null }.ifEmpty { near }
    return pool.filter { !it.free && it.discount > 0 }.maxByOrNull { it.discount } ?: pool.firstOrNull()
}

private const val FEATURED_POOL = 20

/** Where you were in the Store, so coming back from a game's page (or the Store again) puts you there (Selene's statics). */
internal class StoreSpot {
    var tab = 0

    /** The focused section of the tab's page (the tabs never take the focus: L1 / R1 or a tap change them). */
    var row = 0
    val index = HashMap<String, Int>()
    var browse: StoreBrowseSet? = null
    var browseFrom: Int? = null
    var sort = StoreSort.FEATURED
    var cell = 0

    /** The "Store opens on" tab the spot was last started from: a new choice in Settings starts the Store there again. */
    private var startedFrom: Int? = null

    /** The tab to open on: where the player was, or [startTab] the first time and whenever the setting has changed. */
    fun open(startTab: Int): Int {
        val start = startTab.coerceIn(0, STORE_TABS.lastIndex)
        if (startedFrom != start) {
            startedFrom = start
            tab = start
            row = 0
            browse = null
            browseFrom = null
            cell = 0
        }
        return tab
    }
}

private var StoreMemory = StoreSpot()

/** Forgets where the player was in the Store (tests: each starts fresh). */
internal fun resetStoreSpot() {
    StoreMemory = StoreSpot()
}

/**
 * The Store, laid out as the PS5's: the store filters as tabs on top (L1 / R1 too), then rows of big square cards, a
 * featured banner and "See more" tiles that open Browse, a five-wide grid with a sort button. A opens a game's page,
 * Y the store apps, X the currency. Buying happens in the store's own app or page.
 */
@Composable
fun StoreScreen(controller: ShellController, entry: BackStackEntry) {
    val catalog = controller.deps.store ?: return
    val loaded by catalog.state.collectAsStateWithLifecycle()
    // Settings > Store > Hide games you own, Game art background
    val uiSettings = controller.deps.uiSettings.collectAsStateWithLifecycle().value
    val hideOwned = uiSettings.storeHideOwned
    val state = remember(loaded, hideOwned) { if (hideOwned) withoutOwned(loaded) else loaded }
    LaunchedEffect(catalog) { catalog.load() }

    var tab by remember { mutableIntStateOf(StoreMemory.open(controller.deps.preferences.storeStartTab.value)) }
    var section by remember { mutableIntStateOf(StoreMemory.row.coerceAtLeast(0)) }
    var tabFlash by remember { mutableIntStateOf(0) }
    var indices by remember { mutableStateOf(StoreMemory.index.toMap()) }
    var browse by remember { mutableStateOf(StoreMemory.browse) }
    var browseFrom by remember { mutableStateOf(StoreMemory.browseFrom) }
    var sort by remember { mutableStateOf(StoreMemory.sort) }
    var cell by remember { mutableIntStateOf(StoreMemory.cell) }
    var sortFocused by remember { mutableStateOf(false) }

    val browsing = tab == BROWSE_TAB
    val sections = remember(state.lists, tab) { if (browsing) emptyList() else storeSections(tab, state) }
    val browseSet = browse ?: STORE_ALL_SET
    val browseItems = remember(state.lists, browseSet, sort, browsing) { if (browsing) sortStoreItems(mixStoreLists(state, browseSet.keys), sort) else emptyList() }
    // the tabs change only with L1 / R1 or a tap, as the home's source tabs: Up from the top row stays on it (user, 2026-12-07)
    val focusedSection = if (browsing) 0 else section.coerceIn(0, (sections.size - 1).coerceAtLeast(0))
    val focusedCell = cell.coerceIn(0, (browseItems.size - 1).coerceAtLeast(0))
    fun indexKey(s: StoreSection) = "${STORE_PAGE_TABS[tab]}/${s.title}"
    fun countOf(s: StoreSection) = when (s) {
        is StoreRow -> s.items.size
        is StoreSeeMore -> s.sets.size
        is StoreFeatured -> 1
    }
    fun indexOf(s: StoreSection): Int = (indices[indexKey(s)] ?: 0).coerceIn(0, (countOf(s) - 1).coerceAtLeast(0))
    val current = if (browsing) null else sections.getOrNull(focusedSection)
    val focusedItem: StoreItem? = when {
        browsing -> if (!sortFocused) browseItems.getOrNull(focusedCell) else null
        current is StoreRow -> current.items.getOrNull(indexOf(current))
        current is StoreFeatured -> current.item
        else -> null
    }

    fun saveSpot() {
        StoreMemory.tab = tab
        StoreMemory.row = focusedSection
        StoreMemory.index.putAll(indices)
        StoreMemory.browse = browse
        StoreMemory.browseFrom = browseFrom
        StoreMemory.sort = sort
        StoreMemory.cell = focusedCell
    }

    fun switchTab(next: Int) {
        saveSpot()
        tab = Math.floorMod(next, STORE_PAGE_TABS.size)
        section = 0
        if (tab == BROWSE_TAB) {
            browse = null
            browseFrom = null
            cell = 0
            sortFocused = false
        }
        tabFlash++
        controller.sounds.play(UiSound.MOVE)
    }

    fun openBrowse(set: StoreBrowseSet) {
        saveSpot()
        browseFrom = tab
        browse = set
        tab = BROWSE_TAB
        section = 0
        cell = 0
        sortFocused = false
        tabFlash++
    }

    fun nextSort() {
        sort = StoreSort.entries[(sort.ordinal + 1) % StoreSort.entries.size]
        cell = 0
        controller.sounds.play(UiSound.MOVE)
    }

    fun moreFor(s: StoreRow, i: Int) {
        if (i >= s.items.size - 6) s.keys.forEach { catalog.more(it) }
    }

    fun focusCell(i: Int) {
        if (i !in browseItems.indices) return
        section = 0
        sortFocused = false
        cell = i
        if (i >= browseItems.size - 2 * BROWSE_COLUMNS) browseSet.keys.forEach { catalog.more(it) }
    }

    // touch: a tap focuses (the next tap is A on it), a drag along a row or down the page steps the focus
    val dispatch = LocalInputDispatch.current
    fun focusAt(s: Int, i: Int) {
        val target = sections.getOrNull(s) ?: return
        if (i !in 0 until countOf(target)) return
        section = s
        indices = indices + (indexKey(target) to i)
        if (target is StoreRow) moreFor(target, i)
    }

    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.BACK -> {
                val from = browseFrom
                if (browsing && from != null) {
                    // back from a "See more" list: to its tile
                    tab = from
                    browseFrom = null
                    browse = null
                    section = storeSections(from, state).indexOfFirst { it is StoreSeeMore }.coerceAtLeast(0)
                    tabFlash++
                    controller.sounds.play(UiSound.BACK)
                    return@ScreenInput true
                }
                saveSpot()
                return@ScreenInput false
            }
            InputAction.ALT -> {
                saveSpot()
                controller.sounds.play(UiSound.CONFIRM)
                controller.navigate(Destination.StoreApps)
            }
            InputAction.INFO -> {
                saveSpot()
                controller.sounds.play(UiSound.CONFIRM)
                controller.navigate(Destination.StoreCurrency)
            }
            InputAction.PREV_TAB, InputAction.NEXT_TAB -> switchTab(tab + if (action == InputAction.NEXT_TAB) 1 else -1)
            InputAction.LEFT, InputAction.RIGHT -> {
                val step = if (action == InputAction.RIGHT) 1 else -1
                when {
                    browsing -> when {
                        sortFocused -> if (step > 0 && browseItems.isNotEmpty()) {
                            sortFocused = false
                            controller.sounds.play(UiSound.MOVE)
                        }
                        focusedCell % BROWSE_COLUMNS == 0 && step < 0 -> {
                            sortFocused = true
                            controller.sounds.play(UiSound.MOVE)
                        }
                        (step < 0 || focusedCell % BROWSE_COLUMNS < BROWSE_COLUMNS - 1) && focusedCell + step in browseItems.indices -> {
                            focusCell(focusedCell + step)
                            controller.sounds.play(UiSound.MOVE)
                        }
                    }
                    current != null && current !is StoreFeatured -> {
                        val next = indexOf(current) + step
                        if (next in 0 until countOf(current)) {
                            indices = indices + (indexKey(current) to next)
                            controller.sounds.play(UiSound.MOVE)
                            if (current is StoreRow) moreFor(current, next)
                        }
                    }
                }
            }
            InputAction.UP, InputAction.DOWN -> {
                val down = action == InputAction.DOWN
                when {
                    browsing -> when {
                        sortFocused || (!down && focusedCell < BROWSE_COLUMNS) -> Unit
                        !down -> {
                            focusCell(focusedCell - BROWSE_COLUMNS)
                            controller.sounds.play(UiSound.MOVE)
                        }
                        focusedCell / BROWSE_COLUMNS < (browseItems.size - 1) / BROWSE_COLUMNS -> {
                            focusCell(minOf(focusedCell + BROWSE_COLUMNS, browseItems.size - 1))
                            controller.sounds.play(UiSound.MOVE)
                        }
                    }
                    else -> {
                        val next = focusedSection + if (down) 1 else -1
                        if (next in sections.indices) {
                            section = next
                            controller.sounds.play(UiSound.MOVE)
                        }
                    }
                }
            }
            InputAction.CONFIRM -> when {
                browsing && sortFocused -> nextSort()
                current is StoreSeeMore -> current.sets.getOrNull(indexOf(current))?.let {
                    controller.sounds.play(UiSound.CONFIRM)
                    openBrowse(it)
                }
                else -> focusedItem?.let { item ->
                    saveSpot()
                    controller.sounds.play(UiSound.CONFIRM)
                    controller.navigate(Destination.StoreGame(item.store, item.id))
                }
            }
            else -> return@ScreenInput false
        }
        true
    }
    val confirm = when {
        browsing && sortFocused -> "Sort"
        current is StoreSeeMore -> "Open"
        focusedItem != null -> "Details"
        else -> null
    }
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, "Back"), Hint(InputAction.ALT, "Store apps"), Hint(InputAction.INFO, "Currency")),
            right = confirm?.let { listOf(Hint(InputAction.CONFIRM, it)) } ?: emptyList(),
        ),
    )

    val colors = Lumen.colors
    val scale = Lumen.scale
    val k = scale.seleneFit
    val width = scale.viewWidthSu / k
    // the focused game's art behind the Store when enabled; otherwise shade the base backdrop for legible cards and text
    Box(Modifier.fillMaxSize().background(if (uiSettings.storeArtBackground) colors.scrim else colors.scrimAt(STORE_BASE_SHADE))) {
        if (uiSettings.storeArtBackground) StoreBackdrop(focusedItem, k)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to colors.inkAt(0.06f), 0.5f to Color.Transparent)))
        val offline = if (state.fromDisk && state.loadedAt > 0) "Offline: prices from ${storeAgo(state.loadedAt)} ago" else null
        StoreHeader(tab, tabFlash, offline, k) { if (it != tab) switchTab(it) }

        Box(Modifier.padding(top = (CONTENT_TOP * k).su).fillMaxSize()) {
            if (browsing) {
                key(browseSet) {
                    StoreBrowse(
                        browseSet, browseItems, sort, focusedCell, sortFocused, true, k, MARGIN, width,
                        onTapCell = ::focusCell,
                        onSort = ::nextSort,
                        onFocusSort = {
                            section = 0
                            sortFocused = true
                        },
                        onPageStep = { dispatch(if (it > 0) InputAction.DOWN else InputAction.UP) },
                    )
                }
                if (browseItems.isEmpty() && (state.busy || state.loadedAt == 0L)) LoadingCard("Loading the store…", Modifier.align(Alignment.Center))
            } else if (sections.isNotEmpty()) {
                key(tab) {
                    StorePage(
                        catalog, sections, focusedSection, k, width,
                        indexOf = ::indexOf,
                        onTap = ::focusAt,
                        onRowStep = { s, step -> if (s != focusedSection) focusAt(s, indexOf(sections[s])) else dispatch(if (step > 0) InputAction.RIGHT else InputAction.LEFT) },
                        onPageStep = { dispatch(if (it > 0) InputAction.DOWN else InputAction.UP) },
                    )
                }
            } else if (state.busy || state.loadedAt == 0L) {
                LoadingCard("Loading the store…", Modifier.align(Alignment.Center))
            } else {
                LText("Nothing here right now.", Lumen.typography.body.copy(fontSize = scale.sp(23f * k)), Modifier.align(Alignment.Center), color = colors.ink60)
            }
        }
    }
}

/** A backdrop's picture: the game (for tests) and its art. */
private data class StoreBackdropKey(val game: String, val url: String)

/** How long the focus rests on a game before the backdrop follows it, so a fast scroll doesn't load every picture. */
private const val BACKDROP_SETTLE_MILLIS = 150L

/**
 * The focused game's art behind the Store, dimmed so the page reads over it (user, 2026-12-07). As the home's
 * [dev.odinportal.lumen.home.ui.BackgroundStage]: the old picture stays whole until the new one has loaded and faded in
 * over it ([HeldLayers]), never a dip to black; no game (or no picture) fades it away.
 */
@Composable
private fun StoreBackdrop(item: StoreItem?, k: Float) {
    val colors = Lumen.colors
    val scale = Lumen.scale
    val motion = Lumen.motion
    val focusedKey = item?.let { i -> StoreFeeds.sharp(i)?.let { StoreBackdropKey("${i.store}:${i.id}", it) } }
    val settled by rememberSettledState(rememberUpdatedState(focusedKey), BACKDROP_SETTLE_MILLIS) { it }
    val held = remember { HeldLayers<StoreBackdropKey?>(null) }
    LaunchedEffect(settled) { held.show(settled) }
    // the cards' own decode size, so the picture usually comes straight from the memory cache
    val decodeW = decodePx(scale, CARD * k, 1f)
    val decodeH = decodePx(scale, CARD * k / WIDE, 1f)
    Box(Modifier.fillMaxSize()) {
        val layers = held.layers
        layers.forEachIndexed { i, layer ->
            key(layer) {
                LaunchedEffect(layer, layer.ready) {
                    if (!layer.ready) return@LaunchedEffect
                    layer.alpha.animateTo(1f, motion.fade(motion.artCrossfadeLibrary))
                    held.revealed(layer)
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            // an opaque picture covers the ones under it; an empty one (no picture) fades them out
                            var a = layer.alpha.value
                            for (j in i + 1 until layers.size) if (layers[j].key == null) a *= 1f - layers[j].alpha.value
                            alpha = a
                        }
                        .testTag(storeBackdropTag(layer.key?.game)),
                ) {
                    val shown = layer.key
                    if (shown == null) {
                        LaunchedEffect(Unit) { layer.ready = true }
                    } else {
                        ArtImage(
                            shown.url, Modifier.fillMaxSize(), decodeW, decodeH,
                            onLoaded = { _, _ -> layer.ready = true },
                            // a picture that won't load: nothing, rather than holding the last game's
                            fallback = { LaunchedEffect(Unit) { layer.ready = true } },
                        )
                    }
                }
            }
        }
        // the shade: the page's text and cards read over any picture
        Box(Modifier.fillMaxSize().background(colors.scrimAt(0.72f)))
    }
}

internal fun storeBackdropTag(game: String?) = "store:backdrop:${game ?: "none"}"

/** The Store's name and the tabs (L1 / R1 or a tap; never focused, so never outlined). */
@Composable
private fun StoreHeader(tab: Int, flash: Int, note: String?, k: Float, onTap: (Int) -> Unit) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val pop = remember { Animatable(1f) }
    LaunchedEffect(flash) {
        if (flash == 0) return@LaunchedEffect
        pop.snapTo(0.9f)
        pop.animateTo(1f, tween(200, easing = LumenEasing.CubicOut))
    }
    Box(Modifier.fillMaxWidth().padding(start = (MARGIN * k).su, end = (MARGIN * k).su, top = (30f * k).su)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LumenIconImage(LumenIcon.STORE, colors.ink, Modifier.size((30f * k).su))
                LText("Store", type.headlineQuiet.copy(fontSize = scale.sp(28f * k)), Modifier.padding(start = (12f * k).su))
            }
            Row(Modifier.padding(top = (16f * k).su).offset(x = (-14f * k).su), verticalAlignment = Alignment.CenterVertically) {
                STORE_PAGE_TABS.forEachIndexed { i, label ->
                    val on = i == tab
                    Box(
                        Modifier
                            .testTag("$STORE_TAB_TAG:$i")
                            .pointerInput(i) { detectTapGestures { onTap(i) } }
                            .padding(start = (14f * k).su, end = (14f * k).su, top = (6f * k).su, bottom = (8f * k).su),
                    ) {
                        LText(
                            label,
                            type.body.copy(fontSize = scale.sp(25f * k), fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal),
                            Modifier
                                .graphicsLayer {
                                    val grow = if (on) pop.value else 1f
                                    scaleX = grow
                                    scaleY = grow
                                },
                            color = if (on) colors.ink else colors.inkAt(0.5f),
                        )
                    }
                }
            }
        }
        if (note != null) LText(note, type.label.copy(fontSize = scale.sp(18f * k)), Modifier.align(Alignment.TopEnd), color = colors.ink60)
    }
}

/** How tall a section is: its name, its tiles and the gap under them. */
private fun sectionHeight(s: StoreSection): Float = LABEL_H + SECTION_GAP + when (s) {
    is StoreRow -> CARD_H
    is StoreFeatured -> BANNER_H
    is StoreSeeMore -> MORE_H
}

/** A tab's page: the sections one under another, the focused one's name just under the tabs. */
@Composable
private fun StorePage(
    catalog: StoreCatalog,
    sections: List<StoreSection>,
    focused: Int,
    k: Float,
    width: Float,
    indexOf: (StoreSection) -> Int,
    onTap: (Int, Int) -> Unit,
    onRowStep: (Int, Int) -> Unit,
    onPageStep: (Int) -> Unit,
) {
    val scale = Lumen.scale
    val type = Lumen.typography
    val tops = remember(sections) { sections.runningFold(0f) { top, s -> top + sectionHeight(s) } }
    val target = -tops[focused.coerceAtLeast(0)]
    val shift = remember { Animatable(target) }
    LaunchedEffect(target) { shift.animateTo(target, tween(260, easing = LumenEasing.CubicOut)) }
    val fadeIn = remember { Animatable(0f) }
    LaunchedEffect(Unit) { fadeIn.animateTo(1f, tween(220, easing = LumenEasing.CubicOut)) }
    Box(
        Modifier
            .fillMaxSize()
            .swipeSteps(horizontal = false, stepPx = scale.px(LABEL_H + CARD_H) * k, onStep = onPageStep)
            // a page scrolled by D-pad and swipe (moved by a layer, not a scroll container): said so for accessibility
            .semantics { verticalScrollAxisRange = ScrollAxisRange(value = { -shift.value }, maxValue = { tops.last() }) }
            .clipToBounds()
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                alpha = fadeIn.value
            }
            .storeFade(k, 20f)
    ) {
        // the focused section, one above and two below: the rest is off screen
        for (s in maxOf(0, focused - 1)..minOf(sections.size - 1, focused + 2)) {
            val section = sections[s]
            key(section.title) {
                Column(
                    Modifier
                        .padding(start = (MARGIN * k).su)
                        .graphicsLayer { translationY = (tops[s] + shift.value) * k * scale.pxPerSu },
                ) {
                    Box(Modifier.height((LABEL_H * k).su)) {
                        LText(section.title, type.body.copy(fontSize = scale.sp(23f * k)), Modifier.padding(start = (2f * k).su))
                    }
                    val on = s == focused
                    when (section) {
                        is StoreRow -> StoreStrip(section.items.size, indexOf(section), CARD, CARD_PITCH, k, onStep = { onRowStep(s, it) }) { i ->
                            val item = section.items[i]
                            Box(Modifier.testTag("$STORE_TILE_TAG:${section.title}:$i").tapToFocus(on && i == indexOf(section), onFocus = { onTap(s, i) })) {
                                StoreCard(item, CARD * k, on && i == indexOf(section), k)
                            }
                        }
                        is StoreFeatured -> Box(Modifier.testTag(STORE_FEATURED_TAG).tapToFocus(on, onFocus = { onTap(s, 0) })) {
                            StoreBanner(catalog, section.item, (width - 2 * MARGIN) * k, BANNER_H * k, on, k)
                        }
                        is StoreSeeMore -> StoreStrip(section.sets.size, indexOf(section), MORE_H, MORE_PITCH, k, onStep = { onRowStep(s, it) }) { i ->
                            Box(Modifier.testTag("$STORE_MORE_TAG:${section.sets[i].title}").tapToFocus(on && i == indexOf(section), onFocus = { onTap(s, i) })) {
                                StoreMoreTile(section.sets[i], on && i == indexOf(section), k)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Fades a scrolling area in under the tabs (over [topSu]) and out behind the hint bar; needs an offscreen layer. */
@Composable
internal fun Modifier.storeFade(k: Float, topSu: Float): Modifier {
    val pxPerSu = Lumen.scale.pxPerSu
    return drawWithContent {
        drawContent()
        val su = k * pxPerSu / size.height
        drawRect(
            Brush.verticalGradient(
                0f to Color.Transparent,
                (topSu * su).coerceAtMost(0.4f) to Color.Black,
                (1f - (HINT_BAR + 60f) * su).coerceAtLeast(0.5f) to Color.Black,
                // gone by the hint labels' top: nothing of the page shows through them (QA 2026-12-07)
                (1f - (HINT_BAR - 30f) * su).coerceIn(0.5f, 1f) to Color.Transparent,
                endY = size.height,
            ),
            blendMode = BlendMode.DstIn,
        )
    }
}

/** A row that slides along to keep its focused tile in view (the one before it still showing). */
@Composable
private fun StoreStrip(count: Int, index: Int, heightSu: Float, pitch: Float, k: Float, onStep: (Int) -> Unit, tile: @Composable (Int) -> Unit) {
    val scale = Lumen.scale
    val target = -maxOf(0, index - 1) * pitch
    val shift = remember { Animatable(target) }
    LaunchedEffect(target) { shift.animateTo(target, tween(220, easing = LumenEasing.CubicOut)) }
    Box(
        Modifier
            .height((heightSu * k).su)
            .fillMaxWidth()
            .swipeSteps(horizontal = true, stepPx = scale.px(pitch * k), onStep = onStep)
            .semantics { horizontalScrollAxisRange = ScrollAxisRange(value = { -shift.value }, maxValue = { maxOf(0, count - 1) * pitch }) },
    ) {
        for (i in maxOf(0, index - 2) until minOf(count, index + 6)) {
            key(i) {
                Box(Modifier.offset(x = (i * pitch * k).su).graphicsLayer { translationX = shift.value * k * scale.pxPerSu }) { tile(i) }
            }
        }
    }
}

/**
 * A tile's face: sharp, the outline a little outside it and the sheen over it while [focused] (the PS5's). [widthSu] and [heightSu]
 * are the face's; the outline sits in the room around it, so the face lands where it's placed.
 */
@Composable
private fun StoreFrame(widthSu: Float, heightSu: Float, focused: Boolean, k: Float, content: @Composable BoxScope.() -> Unit) {
    val gap = FRAME_GAP * k
    Box(
        Modifier
            .offset((-gap).su, (-gap).su)
            .size((widthSu + 2 * gap).su, (heightSu + 2 * gap).su)
            .then(if (focused) Modifier.testTag(STORE_FOCUSED_TAG) else Modifier)
            .focusGlow(focused, fill = false)
            .padding(gap.su),
    ) {
        Box(Modifier.fillMaxSize().clip(Lumen.shapes.tileClip).background(Lumen.colors.glass86), content = content)
    }
}

/** How long a focused card's name takes to come in or go. */
private const val CAPTION_MILLIS = 180

/**
 * A game as a card (the PS5 Store's), as wide as the store's picture so it shows whole; the name (when focused) and the
 * price at the foot, over a shade.
 */
@Composable
internal fun StoreCard(item: StoreItem, sizeSu: Float, focused: Boolean, k: Float, small: Boolean = false) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val heightSu = sizeSu / WIDE
    StoreFrame(sizeSu, heightSu, focused, k) {
        val url = StoreFeeds.sharp(item)
        if (url != null) {
            ArtImage(url, Modifier.fillMaxSize(), decodePx(scale, sizeSu, 1f), decodePx(scale, heightSu, 1f), fadeInMillis = 260)
        } else {
            LText(
                item.title,
                type.bodyStrong.copy(fontSize = scale.sp((if (small) 20f else 26f) * k)),
                Modifier.align(Alignment.Center).padding((20f * k).su),
                maxLines = 3,
                textAlign = TextAlign.Center,
            )
        }
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black.copy(alpha = 0.55f), 1f to Color.Black.copy(alpha = 0.75f)))
                .padding(start = (14f * k).su, end = (14f * k).su, top = (28f * k).su, bottom = (12f * k).su),
        ) {
            // the name fades and opens in when focus lands and goes the same way, instead of popping (user, 2026-12-07)
            AnimatedVisibility(
                visible = focused && url != null,
                enter = fadeIn(tween(CAPTION_MILLIS, easing = LumenEasing.CubicOut)) +
                    expandVertically(tween(CAPTION_MILLIS, easing = LumenEasing.CubicOut), expandFrom = Alignment.Bottom),
                exit = fadeOut(tween(CAPTION_MILLIS, easing = LumenEasing.CubicOut)) +
                    shrinkVertically(tween(CAPTION_MILLIS, easing = LumenEasing.CubicOut), shrinkTowards = Alignment.Bottom),
            ) {
                LText(item.title, type.bodyStrong.copy(fontSize = scale.sp((if (small) 19f else 22f) * k)), Modifier.padding(bottom = (6f * k).su), color = Color.White)
            }
            val label = if (item.free) "Free" else item.price ?: item.note
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.discount > 0 && !item.free) {
                    Box(
                        Modifier.padding(end = (8f * k).su).background(colors.focus, Lumen.shapes.chip)
                            .padding(start = (6f * k).su, end = (6f * k).su, top = (1f * k).su, bottom = (2f * k).su),
                    ) {
                        LText("-${item.discount}%", type.bodyStrong.copy(fontSize = scale.sp(16f * k)), color = colors.onFocus)
                    }
                }
                if (!label.isNullOrEmpty()) LText(label, type.label.copy(fontSize = scale.sp((if (small) 17f else 19f) * k)), color = Color.White)
            }
        }
        if (item.owned) {
            Box(
                Modifier.align(Alignment.TopStart).padding((8f * k).su)
                    .background(Color(0xCC000000), Lumen.shapes.chip)
                    .padding(start = (8f * k).su, end = (8f * k).su, top = (2f * k).su, bottom = (3f * k).su),
            ) {
                LText("Owned", type.microCaps.copy(fontSize = scale.sp(13f * k), fontWeight = FontWeight.SemiBold), color = Color.White)
            }
        }
    }
}

/** The featured banner: the game's big picture, its store, name and price over a shade at the left. */
@Composable
private fun StoreBanner(catalog: StoreCatalog, item: StoreItem, widthSu: Float, heightSu: Float, focused: Boolean, k: Float) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val url by produceState(StoreFeeds.sharp(item), item) { catalog.bigArt(item)?.let { value = it } }
    StoreFrame(widthSu, heightSu, focused, k) {
        url?.let {
            ArtImage(it, Modifier.fillMaxSize(), scale.px(widthSu).roundToInt(), scale.px(heightSu).roundToInt(), fadeInMillis = 260)
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.8f), 0.6f to Color.Transparent)))
        Column(Modifier.align(Alignment.BottomStart).padding(start = (40f * k).su, bottom = (34f * k).su).widthIn(max = (900f * k).su)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StoreMark(item.storeName, colors.accentInk, Modifier.padding(end = (9f * k).su).size((18f * k).su))
                LText(item.storeName.uppercase(), type.microCaps.copy(fontSize = scale.sp(15f * k), fontWeight = FontWeight.SemiBold), color = colors.accentInk)
            }
            LText(item.title, type.headline.copy(fontSize = scale.sp(46f * k)), Modifier.padding(top = (6f * k).su), maxLines = 2, color = Color.White)
            StorePriceLine(item, k, Modifier.padding(top = (14f * k).su), big = false)
        }
    }
}

/** A "See more" tile: the list's symbol and name. */
@Composable
private fun StoreMoreTile(set: StoreBrowseSet, focused: Boolean, k: Float) {
    val colors = Lumen.colors
    StoreFrame(MORE_W * k, MORE_H * k, focused, k) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(storeSetIcon(set.title)), null, Modifier.size((60f * k).su), colorFilter = ColorFilter.tint(colors.ink))
            LText(set.title, Lumen.typography.body.copy(fontSize = Lumen.scale.sp(23f * k)), Modifier.padding(top = (16f * k).su))
        }
    }
}

/** A Store game's facts line: genres, release date and score, from its details once they're in, else from its list (GOG's). */
internal fun storeFacts(item: StoreItem, details: StoreDetails?): String =
    listOfNotNull(details?.genres ?: item.genres, (details?.released ?: item.released)?.let(::releaseDay), details?.score).joinToString("   ·   ")

/**
 * Whether the facts line keeps its room while the details are still being looked up ([lookup] null): only when facts are
 * sure to come (Steam's details always carry genres and a date), so the price under it doesn't drop when they arrive,
 * and a game that has none (Epic's, Xbox's) gets no empty line.
 */
internal fun storeFactsRoom(item: StoreItem, lookup: StoreLookup?): Boolean = lookup == null && item.steamAppId.let { it != null && it != "0" }

/**
 * Whether a game page keeps a line for the description: while it's being looked up (so the buttons drop less when it
 * comes), and when there is one; a game known to have none leaves no gap.
 */
internal fun storeAboutRoom(lookup: StoreLookup?): Boolean = lookup == null || !lookup.details?.about.isNullOrEmpty()

private fun storeAgo(at: Long): String {
    val minutes = (System.currentTimeMillis() - at) / 60_000
    return if (minutes >= 60) "${minutes / 60} h" else "${minutes.coerceAtLeast(1)} min"
}

/** The discount chip, the struck-out old price, the price and "In your library". */
@Composable
internal fun StorePriceLine(item: StoreItem, k: Float, modifier: Modifier, big: Boolean) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (item.discount > 0) {
            Box(
                Modifier.padding(end = (14f * k).su)
                    .background(colors.focus, Lumen.shapes.chip)
                    .padding(start = (10f * k).su, end = (10f * k).su, top = (3f * k).su, bottom = (4f * k).su),
            ) {
                LText(if (item.free) "Free to keep" else "-${item.discount}%", type.bodyStrong.copy(fontSize = scale.sp(20f * k)), color = colors.onFocus)
            }
        }
        item.oldPrice?.let {
            LText(
                it,
                type.body.copy(fontSize = scale.sp((if (big) 22f else 21f) * k), textDecoration = TextDecoration.LineThrough),
                Modifier.padding(end = (12f * k).su),
                color = colors.inkAt(0.5f),
            )
        }
        val price = if (item.free) "Free" else item.price ?: if (big) item.note.orEmpty() else ""
        if (price.isNotEmpty()) LText(price, type.bodyStrong.copy(fontSize = scale.sp((if (big) 34f else 30f) * k)))
        if (item.owned) {
            Box(
                Modifier.padding(start = (16f * k).su)
                    .background(colors.inkAt(0.16f), Lumen.shapes.chip)
                    .padding(start = (10f * k).su, end = (10f * k).su, top = (3f * k).su, bottom = (4f * k).su),
            ) {
                LText("In your library", type.label.copy(fontSize = scale.sp(17f * k)))
            }
        }
    }
}

internal const val STORE_TILE_TAG = "store:tile"
internal const val STORE_TAB_TAG = "store:tab"
internal const val STORE_FEATURED_TAG = "store:featured"
internal const val STORE_MORE_TAG = "store:more"

/** On whatever has the focus in the Store (a tile, the banner, a tab, the sort button). */
internal const val STORE_FOCUSED_TAG = "store:focused"

/** Finds a game in the Store's lists (the game page and its "More from" row open by store and id). */
/** [state] without the games already in the library (Settings > Store > Hide games you own). */
internal fun withoutOwned(state: StoreState): StoreState = state.copy(lists = state.lists.mapValues { (_, items) -> items.filterNot { it.owned } })

fun findStoreItem(state: StoreState, store: String, id: String): StoreItem? =
    state.lists.values.asSequence().flatten().firstOrNull { it.store == store && it.id == id }

/** How dark the backdrop is under the Store without game art. */
private const val STORE_BASE_SHADE = 0.45f
