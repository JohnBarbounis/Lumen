package dev.odinportal.lumen.home.screens

import androidx.compose.runtime.DisposableEffect
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.em
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.settings.ArtBookSettings
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.CollectionOrder
import dev.odinportal.lumen.home.shell.GameCollection
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.ScreenFocus
import dev.odinportal.lumen.home.shell.lumenFocusable
import dev.odinportal.lumen.home.shell.swipeSteps
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.NotoSans
import dev.odinportal.lumen.home.ui.ArtImage
import dev.odinportal.lumen.home.ui.GameView
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * The Art Book layout: a full-screen carousel of slanted panels, one per library section, with a game's artwork and a
 * generated wordmark. A opens the home's own browsing on that section ([ArtBookTarget]); B there comes back here.
 */

/** What a panel opens: the home's tab ([HomeTab.name]) and row filter ([RowFilter.key]). */
data class ArtBookTarget(val tabName: String, val filterKey: String)

/** The groups panels come in, in carousel order (L1 / R1 jump between them). */
enum class ArtBookGroup { COLLECTIONS, SOURCES, SYSTEMS, PLATFORMS }

/** One panel with a representative game's picture, if available. */
data class ArtBookEntry(
    val key: String,
    val label: String,
    val target: ArtBookTarget,
    val group: ArtBookGroup,
    val art: String? = null,
    /** A source's panel shows the source's logo beside the name. */
    val source: SourceTab? = null,
    /** The same game's other pictures, tried in order when [art] doesn't load. */
    val moreArt: List<String> = emptyList(),
)

/** A panel and its games, in the order its game list shows them ([ArtBookGames]). */
class ArtBookSection(val entry: ArtBookEntry, val games: List<GameView>)

/**
 * The panels for [games] (the library as the home shows it: hidden games and a kids' profile's limits already applied):
 * All games, Favourites and Recently played, each source, each console the ROMs are for (two or more, as the Emulators
 * tab's filters), then the player's own platforms. Only sections with games are shown.
 */
fun artBookEntries(
    games: List<GameView>,
    platforms: List<GameCollection> = emptyList(),
): List<ArtBookEntry> = artBookSections(games, platforms).map { it.entry }

/** [artBookEntries] with each panel's games, sorted by [order] (the Library's sort; Recently played newest first). */
fun artBookSections(
    games: List<GameView>,
    platforms: List<GameCollection> = emptyList(),
    order: CollectionOrder = CollectionOrder.NAME,
    /** Settings > Home Screen > Art Book: a panel per game source, and per console. */
    sources: Boolean = true,
    systems: Boolean = true,
    /** Apps pinned to Home: in All's panel, not a source's. */
    pinnedApps: Set<String> = emptySet(),
): List<ArtBookSection> {
    if (games.isEmpty()) return emptyList()
    val used = HashSet<String>()
    val out = ArrayList<ArtBookSection>()
    fun add(key: String, label: String, target: ArtBookTarget, group: ArtBookGroup, members: List<GameView>, source: SourceTab? = null) {
        if (members.isEmpty()) return
        val arts = panelArts(members, used)
        arts.firstOrNull()?.let { used += it }
        val sorted = collectionSorted(members, order).let { if (key == "recent") HomeFilter.RECENT.order(it) else it }
        out += ArtBookSection(ArtBookEntry(key, label, target, group, arts.firstOrNull(), source, arts.drop(1)), sorted)
    }
    val all = oneCopyPerGame(games)
    add("all", HomeFilter.ALL.label, ArtBookTarget(SourceTab.ALL.name, HomeFilter.ALL.key), ArtBookGroup.COLLECTIONS, all)
    add("favourites", HomeFilter.FAVOURITES.label, ArtBookTarget(SourceTab.ALL.name, HomeFilter.FAVOURITES.key), ArtBookGroup.COLLECTIONS, all.filter { HomeFilter.FAVOURITES.matches(it) })
    add("recent", HomeFilter.RECENT.label, ArtBookTarget(SourceTab.ALL.name, HomeFilter.RECENT.key), ArtBookGroup.COLLECTIONS, all.filter { HomeFilter.RECENT.matches(it) })
    for (tab in SourceTab.entries) {
        if (tab.source == null || !sources) continue
        add("source:${tab.name}", tab.label, ArtBookTarget(tab.name, HomeFilter.ALL.key), ArtBookGroup.SOURCES, games.filter { tab.shows(it.entry, pinnedApps) }, tab)
    }
    for (system in if (systems) systemFilters(games.map { it.entry }) else emptyList()) {
        add(system.key, system.label, ArtBookTarget(SourceTab.EMULATION.name, system.key), ArtBookGroup.SYSTEMS, games.filter { system.matches(it) })
    }
    for (platform in platformTabs(platforms, games.map { it.entry })) {
        add(platform.name, platform.label, ArtBookTarget(platform.name, HomeFilter.ALL.key), ArtBookGroup.PLATFORMS, games.filter { platform.matches(it.entry) })
    }
    return out
}

/** A game's pictures for a panel, best first: its background art, its screenshots, its cover. */
internal fun gameArts(game: GameView): List<String> =
    (listOfNotNull(game.heroArt) + game.screenshots + listOfNotNull(game.coverArt)).distinct()

/**
 * A panel's pictures, best first, from the most recently played of [members] with art (then by name): the first game
 * whose main picture no earlier panel shows ([used]); else the first with any picture not shown yet, that one first;
 * else the most recent game's. Pictures count, not games: a Steam game in GameNative and DroidDeck is one picture.
 */
internal fun panelArts(members: List<GameView>, used: Set<String>): List<String> {
    val candidates = members
        .sortedWith(compareByDescending<GameView> { it.entry.lastPlayedAtMillis ?: Long.MIN_VALUE }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        .map(::gameArts)
        .filter { it.isNotEmpty() }
    if (candidates.isEmpty()) return emptyList()
    candidates.firstOrNull { it.first() !in used }?.let { return it }
    for (arts in candidates) {
        val free = arts.firstOrNull { it !in used } ?: continue
        return listOf(free) + (arts - free)
    }
    return candidates.first()
}

/** Where panel [index] sits relative to the carousel's [position] (in panels), wrapped into -count/2 until count/2. */
internal fun artBookOffset(index: Int, position: Float, count: Int): Float {
    if (count <= 1) return index - position
    val raw = (index - position) % count
    var d = if (raw < 0f) raw + count else raw
    if (d >= count / 2f) d -= count
    return d
}

/** The panels within [reach] panels of [position]: the only ones composed. */
internal fun artBookWindow(position: Float, count: Int, reach: Float): List<Int> =
    (0 until count).filter { abs(artBookOffset(it, position, count)) <= reach }

/**
 * The carousel's selection and scroll position. [selectedKey] is the panel A opens; it is kept across trips to the
 * browse view and (saved) across the activity being recreated.
 */
@Stable
class ArtBookState(
    initialKey: String? = null,
    initialOpen: Boolean = false,
    initialGames: Map<String, String> = emptyMap(),
    initialViews: Map<String, ArtBookListView> = emptyMap(),
) {
    var selectedKey: String? by mutableStateOf(initialKey)
        private set

    /** The selected panel's game list is open ([ArtBookGames]); B closes it, back on the same panel. */
    var gamesOpen: Boolean by mutableStateOf(initialOpen && initialKey != null)
        private set

    /** The game list's selection and scroll (one game remembered per panel). */
    val games = ArtBookGamesState(initialGames, initialViews)

    /** Opens [entry]'s game list (selecting it first, when it isn't already). */
    fun openGames(entries: List<ArtBookEntry>, entry: ArtBookEntry) {
        if (entry.key != selectedKey) select(entries, entry.key)
        gamesOpen = true
    }

    fun closeGames() {
        gamesOpen = false
        games.closeMenu()
    }

    /** Where the carousel is going, in panels (unbounded: it wraps). */
    internal var target by mutableFloatStateOf(0f)

    /** Where it is now, animating to [target]. */
    internal var position by mutableFloatStateOf(0f)

    /** The last step came from a held direction (fast scrolling). */
    internal var fast by mutableStateOf(false)

    /** [selectedKey]'s place in [keys], snapping the carousel to it when it isn't there already (first show, a new list). */
    internal fun sync(keys: List<String>) {
        if (keys.isEmpty()) {
            gamesOpen = false
            return
        }
        var index = keys.indexOf(selectedKey)
        if (index < 0) {
            index = 0
            selectedKey = keys[0]
            // its section is gone: back to the carousel
            gamesOpen = false
        }
        if (Math.floorMod(target.roundToInt(), keys.size) != index) {
            target = index.toFloat()
            position = target
        }
    }

    fun selectedIndex(entries: List<ArtBookEntry>): Int = entries.indexOfFirst { it.key == selectedKey }.coerceAtLeast(0)

    /** [delta] panels along (wrapping). */
    fun step(entries: List<ArtBookEntry>, delta: Int, held: Boolean = false) {
        if (entries.isEmpty() || delta == 0) return
        fast = held
        target = target.roundToInt().toFloat() + delta
        selectedKey = entries[Math.floorMod(target.roundToInt(), entries.size)].key
    }

    /** Selects [key] by the shortest way round. */
    fun select(entries: List<ArtBookEntry>, key: String) {
        val to = entries.indexOfFirst { it.key == key }
        if (to < 0) return
        step(entries, shortestStep(selectedIndex(entries), to, entries.size))
    }

    /** To the first panel of the previous or next group (wrapping). */
    fun jumpGroup(entries: List<ArtBookEntry>, forward: Boolean) {
        if (entries.isEmpty()) return
        val from = selectedIndex(entries)
        val group = entries[from].group
        val n = entries.size
        val to = if (forward) {
            (1 until n).map { (from + it) % n }.firstOrNull { entries[it].group != group } ?: return
        } else {
            // the start of this group, or of the one before when already there
            val start = groupStart(entries, from)
            if (start != from) start else groupStart(entries, Math.floorMod(from - 1, n))
        }
        val delta = if (forward) Math.floorMod(to - from, n) else -Math.floorMod(from - to, n)
        step(entries, delta)
    }

    private fun groupStart(entries: List<ArtBookEntry>, at: Int): Int {
        var i = at
        val n = entries.size
        repeat(n - 1) {
            val prev = Math.floorMod(i - 1, n)
            if (entries[prev].group != entries[at].group) return i
            i = prev
        }
        return i
    }

    /**
     * Art Book's controls: Left / Right step (held: faster), L1 / R1 jump a group, A opens. Anything else is left to the
     * home (menu, layout, settings, search). With the game list open, [games] (each panel's, by key) and [actions] take
     * its controls ([ArtBookGamesState.handle]); [defaultOrder] is the order the panels' lists come in.
     */
    fun handle(
        action: InputAction,
        isRepeat: Boolean,
        entries: List<ArtBookEntry>,
        onOpen: (ArtBookEntry) -> Unit,
        games: Map<String, List<GameView>> = emptyMap(),
        actions: ArtBookGameActions? = null,
        defaultOrder: CollectionOrder? = null,
        isRunning: (GameView) -> Boolean = { false },
    ): Boolean {
        if (entries.isEmpty()) return false
        val sound = actions?.sound ?: {}
        if (gamesOpen && actions != null) {
            val key = selectedKey ?: return false
            // the sort menu takes everything while it is up (B closes it, not the list)
            if (this.games.menuOpen) return this.games.handle(action, isRepeat, key, this.games.shown(key, games[key].orEmpty()), actions)
            val shownGames = this.games.shown(key, games[key].orEmpty())
            val running = this.games.selected(key, shownGames)?.let(isRunning) == true
            return when (action) {
                InputAction.BACK -> {
                    if (!isRepeat) {
                        // B on the running game's pills steps back to the card; otherwise it closes the list
                        if (this.games.pillFocus != 0) {
                            this.games.pillFocus = 0
                            sound(UiSound.MOVE)
                        } else {
                            closeGames()
                            actions.closed()
                        }
                    }
                    true
                }
                // the previous or next panel's games, without leaving the list
                InputAction.PREV_TAB, InputAction.NEXT_TAB -> {
                    if (!isRepeat && entries.size > 1) {
                        step(entries, if (action == InputAction.NEXT_TAB) 1 else -1)
                        sound(UiSound.MOVE)
                    }
                    true
                }
                else -> {
                    val order = if (key == "recent") CollectionOrder.LAST_PLAYED else defaultOrder
                    this.games.handle(action, isRepeat, key, shownGames, actions, order, running)
                }
            }
        }
        return when (action) {
            InputAction.LEFT, InputAction.RIGHT -> {
                if (entries.size > 1) {
                    step(entries, if (action == InputAction.RIGHT) 1 else -1, held = isRepeat)
                    sound(UiSound.MOVE)
                }
                true
            }
            InputAction.PREV_TAB, InputAction.NEXT_TAB -> {
                if (!isRepeat) {
                    val from = selectedKey
                    jumpGroup(entries, forward = action == InputAction.NEXT_TAB)
                    if (selectedKey != from) sound(UiSound.MOVE)
                }
                true
            }
            InputAction.CONFIRM -> {
                if (!isRepeat) onOpen(entries[selectedIndex(entries)])
                true
            }
            // the carousel is one row: Up / Down / B have nowhere to go
            InputAction.UP, InputAction.DOWN, InputAction.BACK -> true
            else -> false
        }
    }

    companion object {
        /**
         * The selected panel, whether its list is open, each panel's sort and filter, then each panel's game:
         * [key, "1"/"0", views, panel, game, ...] (views: a "panel, order, installed" line each, order "" for the panel's own).
         */
        val Saver: Saver<ArtBookState, Any> = listSaver(
            save = { state ->
                val views = state.games.views().entries.joinToString("\n") { (k, v) -> "$k\t${v.order?.name.orEmpty()}\t${if (v.installedOnly) 1 else 0}" }
                listOf(state.selectedKey.orEmpty(), if (state.gamesOpen) "1" else "0", views) + state.games.picks().flatMap { (k, v) -> listOf(k, v) }
            },
            restore = { saved ->
                val views = saved.getOrNull(2).orEmpty().split("\n").mapNotNull { line ->
                    val parts = line.split("\t")
                    if (parts.size != 3) return@mapNotNull null
                    parts[0] to ArtBookListView(CollectionOrder.entries.firstOrNull { it.name == parts[1] }, parts[2] == "1")
                }.toMap()
                val picks = saved.drop(3).chunked(2).filter { it.size == 2 }.associate { it[0] to it[1] }
                ArtBookState(saved.getOrNull(0)?.ifEmpty { null }, saved.getOrNull(1) == "1", picks, views)
            },
        )
    }
}

@Composable
fun rememberArtBookState(): ArtBookState = rememberSaveable(saver = ArtBookState.Saver) { ArtBookState() }

/**
 * The hints for Art Book (beside the home's own Search and Menu hints): the carousel's, or with the game list open
 * ([ArtBookState.gamesOpen]) its own; [focused] is the list's game, [running] the game playing now (X closes it), [menu]
 * the sort menu being up. Up / Down's jump of ten goes unlabelled (a shorter guide, user 2026-12-07).
 */
fun artBookHints(open: Boolean = false, focused: GameView? = null, running: String? = null, menu: Boolean = false): List<Hint> {
    if (!open) return listOf(Hint(InputAction.CONFIRM, "Open"))
    if (menu) return listOf(Hint(InputAction.BACK, "Close"), Hint(InputAction.CONFIRM, "Select"))
    if (focused == null) return listOf(Hint(InputAction.BACK, "Back"), Hint(InputAction.NEXT_FILTER, "Sort"))
    val isRunning = focused.id == running
    return listOf(
        Hint(InputAction.BACK, "Back"),
        Hint(InputAction.NEXT_FILTER, "Sort"),
        Hint(InputAction.INFO, if (isRunning) "Close game" else "Details"),
        Hint(InputAction.ALT, "Game options"),
        Hint(
            InputAction.CONFIRM,
            when {
                isRunning -> "Resume"
                focused.entry.hostOffline -> PC_OFFLINE
                focused.entry.installState == InstallState.NOT_INSTALLED -> "Install"
                else -> "Play"
            },
        ),
    )
}

/** Art Book's measurements, as fractions of the screen height H (RESEARCH.md "Carousel geometry"). */
internal object ArtBookGeometry {
    /** Centre to centre of neighbouring panels: about 9 px of black between them at 1080p. */
    const val PITCH = 0.3232f

    /** How far the top edge leans right of the bottom edge. */
    const val SLANT = 0.1041f

    /** A panel's horizontal width (top and bottom edges). */
    const val EDGE = 0.3147f
    const val BOX = SLANT + EDGE

    /** Unselected panels draw at half the selected one's opacity (ES-DE's unfocusedItemOpacity). */
    const val UNSELECTED = 0.5f

    /** Art tint alpha: Dark 0xdd, OLED full. */
    const val DARK_ART_ALPHA = 0xdd / 255f
    const val OLED_ART_ALPHA = 1f

    const val SLIDE_MILLIS = 500
    const val HELD_SLIDE_MILLIS = 110
    const val LOGO_FADE_MILLIS = 150

    /** The decode height of a panel's picture, of H: the crop is full height, so this is all that is ever drawn. */
    const val DECODE = 0.6f

    /**
     * The logo's contain box (width of W, height of H) for a screen of [aspect] W / H. Art Book Next's per-aspect sizes;
     * ratios wider than 16:9 by a margin keep the base 0.5 x 0.3.
     */
    fun logoBox(aspect: Float): Pair<Float, Float> = when {
        aspect > 1.9f -> 0.50f to 0.30f
        aspect > 1.69f -> 0.50f to 0.35f
        aspect > 1.55f -> 0.55f to 0.35f
        aspect > 1.42f -> 0.60f to 0.35f
        aspect > 1.2f -> 0.65f to 0.35f
        aspect > 1.07f -> 0.65f to 0.40f
        else -> 0.70f to 0.50f
    }
}

/** A panel's outline: Art Book's parallelogram in a box [ArtBookGeometry.BOX] H wide, the top edge leaning right. */
internal object ArtBookPanelShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val slant = size.width * (ArtBookGeometry.SLANT / ArtBookGeometry.BOX)
        val path = Path().apply {
            moveTo(slant, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width - slant, size.height)
            lineTo(0f, size.height)
            close()
        }
        return Outline.Generic(path)
    }
}

const val ART_BOOK_FOCUS_KEY = "artbook"
internal const val ART_BOOK_LOGO_TAG = "artbook:logo"
internal fun artBookPanelTag(key: String) = "artbook:panel:$key"

/** A panel with no picture (Art Book's dark grey), and behind a game's picture while it loads. */
private val EMPTY_PANEL = Color(0xFF262626)

/** The logo tint: white in Art Book's Dark and OLED schemes. */
private val LOGO_COLOR = Color.White

/**
 * Art Book's system view for [entries]: black, the slanted panels, the selected one's logo. Input reaches it through
 * [ArtBookState.handle] from the home's handler; this draws, takes the focus under [ART_BOOK_FOCUS_KEY] and handles
 * touch (a tap on a side panel brings it to the centre, on the centred one opens it; a swipe scrolls).
 * [oled]: Settings' OLED black, Art Book's OLED scheme (the art at full opacity).
 * With [ArtBookState.gamesOpen], the selected panel closes into a spine and its [games] open beside it
 * ([ArtBookGameList]); [actions] are what the list's buttons do.
 */
@Composable
fun ArtBookMode(
    entries: List<ArtBookEntry>,
    state: ArtBookState,
    focus: ScreenFocus,
    onOpen: (ArtBookEntry) -> Unit,
    modifier: Modifier = Modifier,
    oled: Boolean = false,
    games: Map<String, List<GameView>> = emptyMap(),
    actions: ArtBookGameActions? = null,
    settings: ArtBookSettings = ArtBookSettings(),
    extras: ArtBookGameExtras = ArtBookGameExtras(),
    /** The order the panels' lists come in (the menu marks it until a panel has its own). */
    defaultOrder: CollectionOrder? = null,
    /** The installed app behind a source panel, whose own logo it shows (null: Lumen's glyph). */
    logoPackage: (SourceTab) -> String? = { null },
) {
    val keys = remember(entries) { entries.map { it.key } }
    // before anything is drawn, so the first frame already shows the selected panel in the middle
    state.sync(keys)
    val reduced = Lumen.motion.reduced
    val slideMillis = settings.speed.slideMillis
    LaunchedEffect(state, reduced, slideMillis) {
        snapshotFlow { state.target to state.fast }.collectLatest { (to, held) ->
            if (reduced || state.position == to) {
                state.position = to
                return@collectLatest
            }
            val spec = tween<Float>(if (held) ArtBookGeometry.HELD_SLIDE_MILLIS else slideMillis, easing = LumenEasing.CubicOut)
            animate(state.position, to, animationSpec = spec) { value, _ -> state.position = value }
        }
    }
    val currentEntries by rememberUpdatedState(entries)
    val currentOpen by rememberUpdatedState(onOpen)
    val artAlpha = if (oled) ArtBookGeometry.OLED_ART_ALPHA else ArtBookGeometry.DARK_ART_ALPHA
    // the game list opening (0: the carousel, 1: the list); with reduced motion only a crossfade
    val open = remember { Animatable(if (state.gamesOpen) 1f else 0f) }
    LaunchedEffect(state.gamesOpen, reduced) {
        val millis = if (reduced) ArtBookListGeometry.REDUCED_FADE_MILLIS else ArtBookListGeometry.OPEN_MILLIS
        open.animateTo(if (state.gamesOpen) 1f else 0f, tween(millis, easing = LumenEasing.CubicOut))
    }
    val listShown by remember { derivedStateOf { open.value > 0f } }

    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black)) {
        val density = LocalDensity.current
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val pitch = heightPx * ArtBookGeometry.PITCH
        val boxPx = heightPx * ArtBookGeometry.BOX
        val slantPx = heightPx * ArtBookGeometry.SLANT
        // panels whose box reaches the screen, and one more each side so art is loading before it slides in
        val reach = (widthPx / 2f + boxPx / 2f) / pitch + 1f
        val count = entries.size
        val window by remember(count, reach) { derivedStateOf { artBookWindow(state.position, count, reach) } }
        val decodeHeight = (heightPx * ArtBookGeometry.DECODE).roundToInt().coerceAtLeast(1)

        Box(
            Modifier
                .fillMaxSize()
                .lumenFocusable(focus, ART_BOOK_FOCUS_KEY)
                .swipeSteps(horizontal = true, stepPx = pitch, enabled = !state.gamesOpen) { step -> state.step(currentEntries, step) }
                .pointerInput(pitch, slantPx, widthPx, heightPx) {
                    detectTapGestures { tap ->
                        val list = currentEntries
                        if (list.isEmpty() || state.gamesOpen) return@detectTapGestures
                        // along the slant: the panels' centre line leans right towards the top
                        val dx = tap.x - widthPx / 2f - slantPx * (0.5f - tap.y / heightPx)
                        val along = (dx / pitch).roundToInt()
                        if (along == 0) {
                            currentOpen(list[state.selectedIndex(list)])
                        } else {
                            state.step(list, along)
                        }
                    }
                },
        ) {
            for (index in window) {
                val item = entries[index]
                androidx.compose.runtime.key(item.key) {
                    val selected = item.key == state.selectedKey
                    val pictures = remember(item) { artBookPanelPictures(item) }
                    Box(
                        Modifier
                            .width(with(density) { boxPx.toDp() })
                            .fillMaxHeight()
                            .graphicsLayer {
                                val d = artBookOffset(index, state.position, count)
                                val o = open.value
                                // opening the list: the others fade and part, the selected one becomes the spine (drawn there)
                                val part = if (reduced) 0f else Math.signum(d) * o * pitch * PART
                                translationX = widthPx / 2f + d * pitch - boxPx / 2f + part
                                val fade = abs(d).coerceAtMost(1f)
                                val hidden = !reduced && o > 0f && item.key == state.selectedKey
                                alpha = if (hidden) 0f else artAlpha * (1f - fade * (1f - ArtBookGeometry.UNSELECTED)) * (1f - o)
                            }
                            .testTag(artBookPanelTag(item.key))
                            .semantics {
                                contentDescription = item.label
                                this.selected = selected
                            },
                    ) {
                        PanelPictures(pictures, 0, decodeHeight)
                    }
                }
            }
        }

        val selected = entries.getOrNull(state.selectedIndex(entries))
        // the cards keep clear of the button guide and the info of the top bar
        val topPx = Lumen.scale.px(LumenSpacing.TOP_BAR_HEIGHT)
        val bottomPx = Lumen.scale.px(LumenSpacing.HINT_BAR_HEIGHT)
        val list = remember(widthPx, heightPx, topPx, bottomPx) { ArtBookListLayout(widthPx, heightPx, topPx, bottomPx) }
        val listAlpha = { if (reduced) open.value else ((open.value - LIST_DELAY) / (1f - LIST_DELAY)).coerceIn(0f, 1f) }
        // with the list open the battery and the button guide's left side move off the spine, beside it
        val marginPx = Lumen.scale.px(LumenSpacing.CHROME_MARGIN)
        val chromeGapPx = Lumen.scale.px(LumenSpacing.S22)
        val gamesOpen = state.gamesOpen
        DisposableEffect(gamesOpen, list) {
            if (gamesOpen) {
                dev.odinportal.lumen.home.ui.ChromeInsets.topStartPx = (list.spineRight(topPx / 2f) + chromeGapPx - marginPx).coerceAtLeast(0f)
                dev.odinportal.lumen.home.ui.ChromeInsets.bottomStartPx = (list.spineRight(heightPx - bottomPx / 2f) + chromeGapPx - marginPx).coerceAtLeast(0f)
            }
            onDispose {
                dev.odinportal.lumen.home.ui.ChromeInsets.topStartPx = 0f
                dev.odinportal.lumen.home.ui.ChromeInsets.bottomStartPx = 0f
            }
        }
        if (selected != null && listShown && actions != null) {
            // the focused game's art behind everything, the spine on it
            ArtBookGameBackdrop(selected.key, games[selected.key].orEmpty(), state.games, list, listAlpha, extras)
        }
        if (selected != null) {
            // the selected panel as the spine: where the carousel shows it, narrowing to the left edge as the list opens
            ArtBookSpine(
                selected,
                picturesFor = { artBookPanelPictures(it) },
                list = list,
                boxPx = boxPx,
                slantPx = slantPx,
                geo = { if (reduced) 1f else open.value },
                startX = { widthPx / 2f + artBookOffset(state.selectedIndex(currentEntries), state.position, count) * pitch - boxPx / 2f },
                alpha = {
                    val o = open.value
                    if (reduced) {
                        o
                    } else if (o <= 0f) {
                        0f
                    } else {
                        val d = artBookOffset(state.selectedIndex(currentEntries), state.position, count)
                        val start = 1f - abs(d).coerceAtMost(1f) * (1f - ArtBookGeometry.UNSELECTED)
                        artAlpha * (start + (1f - start) * o)
                    }
                },
                crossfade = state.gamesOpen && !reduced,
                gameDecodeHeight = decodeHeight,
            )
        }
        if (selected != null && listShown && actions != null) {
            // one list at a time (they share the strip's scroll): L1 / R1 swaps it, the new one fading in
            androidx.compose.runtime.key(selected.key) {
                val key = selected.key
                ArtBookGameList(
                    key,
                    games[key].orEmpty(),
                    state.games,
                    list,
                    shown = listAlpha,
                    slide = { if (reduced) 1f else open.value },
                    onPlay = actions.play,
                    onClose = {
                        state.closeGames()
                        actions.closed()
                    },
                    logos = settings.logos,
                    slideMillis = slideMillis,
                    extras = extras,
                    defaultOrder = if (key == "recent") CollectionOrder.LAST_PLAYED else defaultOrder,
                    sound = actions.sound,
                )
            }
        }
        if (selected != null) {
            val (boxW, boxH) = ArtBookGeometry.logoBox(widthPx / heightPx)
            val logoW = widthPx * boxW
            val logoH = heightPx * boxH
            // on the list, the logo runs up the spine along its slant
            val spineScale = min(list.spineEdge * SPINE_LOGO_FILL / logoH, heightPx * SPINE_LOGO_LENGTH / logoW)
            Crossfade(
                targetState = selected,
                animationSpec = tween(if (reduced) 0 else ArtBookGeometry.LOGO_FADE_MILLIS),
                modifier = Modifier
                    .align(Alignment.Center)
                    .graphicsLayer {
                        val o = open.value
                        // reduced motion: out at the centre, back in on the spine
                        val g = if (reduced) (if (o > 0.5f) 1f else 0f) else o
                        alpha = if (reduced) abs(1f - 2f * o) else 1f
                        translationX = (list.spineBox / 2f - widthPx / 2f) * g
                        rotationZ = SPINE_LOGO_ANGLE * g
                        val scale = 1f + (spineScale - 1f) * g
                        scaleX = scale
                        scaleY = scale
                    },
                label = "artBookLogo",
            ) { shown ->
                // every logo in the same box, centred: a Crossfade lays its children out from the top left, so a smaller
                // one sat high while both showed (the upward flicker on GameNative, Moonlight and the other wordmarks)
                Box(Modifier.size(with(density) { logoW.toDp() }, with(density) { logoH.toDp() }), contentAlignment = Alignment.Center) {
                    ArtBookLogo(shown, logoW, logoH, glyphs = settings.logos, logoPackage = logoPackage)
                }
            }
        }
    }
}

/** The carousel's other panels part by this share of the pitch as the list opens. */
private const val PART = 0.6f

/** The list fades in over the last part of the opening, after the spine has started to move. */
private const val LIST_DELAY = 0.25f

/** On the spine, the logo's box height fills this share of the spine's width, its length at most this share of H. */
private const val SPINE_LOGO_FILL = 0.8f
private const val SPINE_LOGO_LENGTH = 0.55f

/** Turned to run up the spine: a quarter turn back, less the panels' lean. */
private val SPINE_LOGO_ANGLE = -(90f - Math.toDegrees(kotlin.math.atan(ArtBookGeometry.SLANT.toDouble())).toFloat())

/**
 * The selected panel as the game list's spine: at [geo] 0 exactly where (and as) the carousel draws it, at 1 the narrow
 * slanted strip at the left edge, darkened under the logo. Always composed (invisible while closed), so its picture is
 * already loaded when the list opens.
 */
@Composable
private fun ArtBookSpine(
    entry: ArtBookEntry,
    picturesFor: (ArtBookEntry) -> List<PanelPicture>,
    list: ArtBookListLayout,
    boxPx: Float,
    slantPx: Float,
    geo: () -> Float,
    startX: () -> Float,
    alpha: () -> Float,
    crossfade: Boolean,
    gameDecodeHeight: Int,
) {
    val shape = remember(slantPx) { SlantShape(slantPx) }
    Box(
        Modifier
            .fillMaxHeight()
            .layout { measurable, constraints ->
                val width = list.spineWidth(geo(), boxPx).roundToInt().coerceAtLeast(1)
                val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                layout(width, placeable.height) { placeable.place(0, 0) }
            }
            .graphicsLayer {
                translationX = list.spineX(geo(), startX())
                this.alpha = alpha()
            }
            .clip(shape)
            .testTag(ART_BOOK_SPINE_TAG),
    ) {
        Crossfade(
            targetState = entry,
            animationSpec = tween(if (crossfade) ArtBookListGeometry.SECTION_FADE_MILLIS else 0),
            modifier = Modifier.graphicsLayer { this.alpha = 1f - geo() },
            label = "artBookSpine",
        ) { shown ->
            val pictures = remember(shown) { picturesFor(shown) }
            // the panel picture keeps its width, centred: the spine is a narrower slice of the same slant
            Box(
                Modifier
                    .fillMaxHeight()
                    .layout { measurable, constraints ->
                        val width = boxPx.roundToInt()
                        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                        layout(constraints.maxWidth, placeable.height) { placeable.place((constraints.maxWidth - width) / 2, 0) }
                    },
            ) {
                PanelPictures(pictures, 0, gameDecodeHeight)
            }
        }
        // as the list opens the panel's picture gives way to dark glass over the game's art (the spine is no separate
        // strip of the platform's picture: user 2026-12-07), its slanted right edge catching the light
        val edge = Lumen.colors.inkAt(SPINE_EDGE_ALPHA)
        val linePx = Lumen.strokes.focusBorderPx / 2f
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val g = geo()
                    // the picture fades out under the glass
                    drawRect(Color.Black, alpha = g * SPINE_GLASS)
                    // (no light along its edge: on the narrow spine it read as a stray white outline, user 2026-12-07)
                },
        )
    }
}

/** How dark the spine's glass is over the game's art, and its edge's light. */
private const val SPINE_GLASS = 0.45f
private const val SPINE_EDGE_ALPHA = 0.25f

/** A panel picture from game artwork. */
internal data class PanelPicture(val model: String)

/** Game artwork in priority order; a missing image falls through to the next image. */
internal fun artBookPanelPictures(entry: ArtBookEntry): List<PanelPicture> =
    (listOfNotNull(entry.art) + entry.moreArt).map(::PanelPicture)

/** [pictures] from [from] on: the first that loads; a dark grey panel when none does. */
@Composable
private fun PanelPictures(pictures: List<PanelPicture>, from: Int, decodeHeight: Int) {
    val picture = pictures.getOrNull(from)
    if (picture == null) {
        Box(Modifier.fillMaxSize().clip(ArtBookPanelShape).background(EMPTY_PANEL))
        return
    }
    val next: @Composable () -> Unit = { PanelPictures(pictures, from + 1, decodeHeight) }
    Box(Modifier.fillMaxSize().clip(ArtBookPanelShape).background(EMPTY_PANEL)) {
        ArtImage(picture.model, Modifier.fillMaxSize(), decodeHeight = decodeHeight, fallback = next)
    }
}

/** The selected panel's generated wordmark, with a source glyph when enabled. */
@Composable
private fun ArtBookLogo(
    entry: ArtBookEntry,
    maxWidthPx: Float,
    maxHeightPx: Float,
    glyphs: Boolean = true,
    logoPackage: (SourceTab) -> String? = { null },
) {
    val density = LocalDensity.current
    val source = entry.source?.takeIf { glyphs }
    val text = entry.label.uppercase()
    val measurer = rememberTextMeasurer()
    val base = TextStyle(
        fontFamily = NotoSans,
        fontWeight = FontWeight.Bold,
        fontStyle = FontStyle.Italic,
        fontSize = with(density) { BASE_TEXT_PX.toSp() },
        letterSpacing = WORDMARK_TRACKING.em,
        color = LOGO_COLOR,
    )
    val measured = remember(text, density) { measurer.measure(text, base, maxLines = 1, softWrap = false) }
    // the glyph (as tall as the capitals' line) and its gap count towards the width the wordmark may take
    val widthEm = measured.size.width / BASE_TEXT_PX + if (source != null) GLYPH_EM + GLYPH_GAP_EM else 0f
    val textPx = min(maxWidthPx * WORDMARK_WIDTH / widthEm.coerceAtLeast(0.1f), maxHeightPx * WORDMARK_HEIGHT)
    val style = base.copy(fontSize = with(density) { textPx.toSp() }, textAlign = TextAlign.Center)
    Row(
        Modifier.testTag(ART_BOOK_LOGO_TAG).semantics { contentDescription = entry.label },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (source != null) {
            // the app's own logo (user, 2026-12-07: GameNative's and Moonlight's, sharp), Lumen's glyph without the app
            SourceLogoGlyph(source, logoPackage(source), LOGO_COLOR, textPx * GLYPH_EM / Lumen.scale.pxPerSu)
            Spacer(Modifier.width(with(density) { (textPx * GLYPH_GAP_EM).toDp() }))
        }
        // heavier than Noto Sans Bold, like the theme's own logos: an outline under the fill thickens the letters
        Box {
            BasicText(
                text,
                style = style.copy(drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = textPx * WORDMARK_WEIGHT, join = androidx.compose.ui.graphics.StrokeJoin.Round)),
                // drawing only: the name is read once, from the fill
                modifier = Modifier.clearAndSetSemantics {},
                maxLines = 1,
                softWrap = false,
            )
            BasicText(text, style = style, maxLines = 1, softWrap = false)
        }
    }
}

private const val BASE_TEXT_PX = 100f

/** A wordmark is set at most this share of the logo box wide (the theme's logos rarely fill it), and its capitals' type size at most this share of its height. */
private const val WORDMARK_WIDTH = 0.85f
private const val WORDMARK_HEIGHT = 0.30f

/** The wordmark's letter spacing, in ems. */
private const val WORDMARK_TRACKING = 0.04f

/** The outline that thickens a wordmark, as a share of its type size. */
private const val WORDMARK_WEIGHT = 0.07f

/** A source's glyph beside its name: this many ems square, this many ems before the name. */
private const val GLYPH_EM = 1.05f
private const val GLYPH_GAP_EM = 0.3f

