package dev.odinportal.lumen.home.screens

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import dev.odinportal.lumen.home.ui.artRequestSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.CollectionOrder
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.swipeSteps
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.ArtImage
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.home.ui.GeneratedCover
import dev.odinportal.lumen.home.ui.HeldLayers
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.ui.LumenIconImage
import dev.odinportal.lumen.home.ui.RunningGameActions
import dev.odinportal.lumen.home.ui.StatRow
import dev.odinportal.lumen.home.ui.drawFocusSheen
import dev.odinportal.lumen.home.ui.lumenGlassPanel
import dev.odinportal.lumen.home.ui.rememberFocusSheen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * Art Book's game list: Lumen's own (not Art Book Next's gamelist, nor ES-DE's, the PS5's or Playnite's). Picking a panel
 * closes it into a book spine: the panel slides to the left edge and narrows to a slanted strip, its logo turned to run
 * up it. Its games open beside it as a strip of cards along the bottom, cut to the same slant, coming out of the spine;
 * the focused card widens (more of its picture is uncovered, nothing zooms) and brightens. The focused game's background
 * art fills the screen behind it all (under the spine too, faded dark); at the
 * top its logo (or name), its facts beside it and its achievements on the right.
 *
 * Left / Right walk the games, Up / Down jump ten, A plays, X details, Y game options, R2 / L2 the sort and filter menu,
 * L1 / R1 the previous or next panel's games without leaving, B closes the list back onto the same panel. Touch: a tap on
 * a card focuses it, on the focused one plays it, a swipe scrolls, a tap on the spine goes back. Only the cards on screen
 * are composed.
 */

/** What the game list's buttons do with a game (the home's own launching, details and options). */
class ArtBookGameActions(
    val play: (GameView) -> Unit,
    val details: (GameView) -> Unit,
    val options: (GameView) -> Unit,
    /** The list was closed (B, a tap on the spine). */
    val closed: () -> Unit = {},
    /** The interface sounds (a move, the menu). */
    val sound: (UiSound) -> Unit = {},
)

/** What the game list shows from the rest of the home: the source apps' logos and achievements. */
class ArtBookGameExtras(
    val sourcePackage: (GameSource) -> String? = { null },
    /** The game playing now, so the list shows Now Playing with Resume / Close game (user, 2026-12-08). */
    val isRunning: (GameView) -> Boolean = { false },
    /** The focused game's achievements (drawing nothing without data), top right. */
    val achievements: (@Composable (State<GameView?>, Modifier) -> Unit)? = null,
)

/** A panel's own order and filter in the game list (the R2 menu); a null [order] is the panel's usual one. */
data class ArtBookListView(val order: CollectionOrder? = null, val installedOnly: Boolean = false)

/** The game list's selection (one game remembered per panel, by key), each panel's sort and filter, and the scroll. */
@Stable
class ArtBookGamesState(initial: Map<String, String> = emptyMap(), initialViews: Map<String, ArtBookListView> = emptyMap()) {
    private val picked = mutableStateMapOf<String, String>().apply { putAll(initial) }
    private val views = mutableStateMapOf<String, ArtBookListView>().apply { putAll(initialViews) }

    /** The panel [target] and [position] are for. */
    internal var section: String? by mutableStateOf(null)

    /** Where the strip is going and where it is, in cards. */
    internal var target by mutableFloatStateOf(0f)
    internal var position by mutableFloatStateOf(0f)

    /** The last move came from a held direction. */
    internal var fast by mutableStateOf(false)

    /** The running game's caption pills: 0 the card is focused, 1 Resume, 2 Close. Down enters them, Up leaves. */
    var pillFocus by mutableIntStateOf(0)
        internal set

    /** The sort and filter menu is up, on row [menuIndex] ([MENU_ORDERS], then Installed only). */
    var menuOpen by mutableStateOf(false)
        private set
    var menuIndex by mutableIntStateOf(0)
        private set

    internal fun picks(): Map<String, String> = picked.toMap()
    internal fun views(): Map<String, ArtBookListView> = views.toMap()

    fun view(section: String): ArtBookListView = views[section] ?: ArtBookListView()

    // the last list [shown] made per panel, so the same games in the same view are the same list (no work, no new keys)
    private val shownCache = HashMap<String, Triple<List<GameView>, ArtBookListView, List<GameView>>>()

    /** [section]'s [games] as its list shows them: in its own order, only installed ones when it says so. */
    fun shown(section: String, games: List<GameView>): List<GameView> {
        val view = view(section)
        if (view == ArtBookListView()) return games
        shownCache[section]?.let { (from, cachedView, out) -> if (from === games && cachedView == view) return out }
        val ordered = view.order?.let { collectionSorted(games, it) } ?: games
        val out = if (view.installedOnly) ordered.filter { HomeFilter.INSTALLED.matches(it) } else ordered
        shownCache[section] = Triple(games, view, out)
        return out
    }

    fun selectedIndex(section: String, games: List<GameView>): Int {
        val id = picked[section] ?: return 0
        return games.indexOfFirst { it.id == id }.coerceAtLeast(0)
    }

    fun selected(section: String, games: List<GameView>): GameView? = games.getOrNull(selectedIndex(section, games))

    /** Snaps the strip to [section]'s game when it isn't there (first show, another panel, the game moved in the list). */
    internal fun sync(section: String, games: List<GameView>) {
        val index = selectedIndex(section, games)
        if (this.section != section || target.roundToInt() != index) {
            this.section = section
            target = index.toFloat()
            position = target
        }
    }

    /** [delta] games along [section]'s list, stopping at its ends. False when it didn't move. */
    fun move(section: String, games: List<GameView>, delta: Int, held: Boolean = false): Boolean {
        if (games.isEmpty()) return false
        val from = selectedIndex(section, games)
        val to = (from + delta).coerceIn(0, games.lastIndex)
        if (to == from) return false
        fast = held
        picked[section] = games[to].id
        if (this.section == section) target = to.toFloat()
        return true
    }

    /** Selects [index] in [section]'s list (a tap). */
    fun pick(section: String, games: List<GameView>, index: Int) {
        move(section, games, index - selectedIndex(section, games))
    }

    fun openMenu(section: String, defaultOrder: CollectionOrder? = null) {
        menuIndex = MENU_ORDERS.indexOf(view(section).order ?: defaultOrder).coerceAtLeast(0)
        menuOpen = true
    }

    fun closeMenu() {
        menuOpen = false
    }

    /** Row [index] of the menu picked (A, a tap): an order (the menu closes) or Installed only (switched). */
    fun pickMenu(section: String, index: Int, sound: (UiSound) -> Unit = {}) {
        menuIndex = index.coerceIn(0, MENU_ROWS - 1)
        val view = view(section)
        val order = MENU_ORDERS.getOrNull(menuIndex)
        if (order != null) {
            views[section] = view.copy(order = order)
            menuOpen = false
            sound(UiSound.CONFIRM)
        } else {
            views[section] = view.copy(installedOnly = !view.installedOnly)
            sound(UiSound.KEY)
        }
    }

    /** The menu's buttons: Up / Down move, A picks, B (or R2 / L2 again) closes; anything else waits. */
    private fun handleMenu(action: InputAction, isRepeat: Boolean, section: String, sound: (UiSound) -> Unit): Boolean {
        when (action) {
            InputAction.UP, InputAction.DOWN -> {
                val to = (menuIndex + if (action == InputAction.DOWN) 1 else -1).coerceIn(0, MENU_ROWS - 1)
                if (to != menuIndex) {
                    menuIndex = to
                    sound(UiSound.MOVE)
                }
            }
            InputAction.CONFIRM -> if (!isRepeat) pickMenu(section, menuIndex, sound)
            InputAction.BACK, InputAction.NEXT_FILTER, InputAction.PREV_FILTER -> if (!isRepeat) {
                menuOpen = false
                sound(UiSound.BACK)
            }
            else -> Unit
        }
        return true
    }

    /** The list's own buttons (B and L1 / R1 are [ArtBookState.handle]'s); [games] as the list shows them ([shown]). */
    fun handle(
        action: InputAction,
        isRepeat: Boolean,
        section: String,
        games: List<GameView>,
        actions: ArtBookGameActions,
        defaultOrder: CollectionOrder? = null,
        running: Boolean = false,
    ): Boolean {
        if (menuOpen) return handleMenu(action, isRepeat, section, actions.sound)
        // the game stopped (or changed under the pills): drop back to the card
        if (!running && pillFocus != 0) pillFocus = 0
        val game = selected(section, games)
        return when (action) {
            InputAction.LEFT, InputAction.RIGHT -> {
                if (pillFocus != 0) {
                    pillFocus = if (action == InputAction.RIGHT) 2 else 1
                    actions.sound(UiSound.MOVE)
                } else if (move(section, games, if (action == InputAction.RIGHT) 1 else -1, held = isRepeat)) {
                    actions.sound(UiSound.MOVE)
                }
                true
            }
            InputAction.UP, InputAction.DOWN -> {
                when {
                    // in the pills: Up steps back to the card, Down stays put
                    pillFocus != 0 -> { if (action == InputAction.UP) { pillFocus = 0; actions.sound(UiSound.MOVE) } }
                    // Down from a running game's card drops onto its Resume / Close pills in the caption
                    running && action == InputAction.DOWN -> { pillFocus = 1; actions.sound(UiSound.MOVE) }
                    move(section, games, if (action == InputAction.DOWN) JUMP else -JUMP, held = isRepeat) -> actions.sound(UiSound.MOVE)
                }
                true
            }
            InputAction.CONFIRM -> {
                // on a pill, A fires that pill (Resume plays, Close ends the game via details); otherwise A plays the card
                if (!isRepeat && game != null) if (pillFocus == 2) actions.details(game) else actions.play(game)
                true
            }
            InputAction.INFO -> {
                if (!isRepeat && game != null) actions.details(game)
                true
            }
            InputAction.ALT -> {
                if (!isRepeat && game != null) actions.options(game)
                true
            }
            InputAction.NEXT_FILTER, InputAction.PREV_FILTER -> {
                if (!isRepeat) {
                    openMenu(section, defaultOrder)
                    actions.sound(UiSound.CONFIRM)
                }
                true
            }
            else -> false
        }
    }

    companion object {
        /** Up / Down jump this many games. */
        const val JUMP = 10

        /** The orders the menu offers, then its Installed only switch. */
        val MENU_ORDERS = listOf(CollectionOrder.NAME, CollectionOrder.LAST_PLAYED, CollectionOrder.MOST_PLAYED)
        val MENU_ROWS = MENU_ORDERS.size + 1
    }
}

/** The game list's measurements, as fractions of the screen height H (the slant is the panels'). */
internal object ArtBookListGeometry {
    /** The spine: Art Book's panel narrowed to this horizontal width, its box flush with the left edge. */
    const val SPINE_EDGE = 0.10f

    /** The strip's cards, low on the screen: this tall, with a clear band this tall above the button guide's room. */
    const val CARD_HEIGHT = 0.34f
    const val CARD_BOTTOM_GAP = 0.12f

    /** A card's horizontal width, and the focused card's. */
    const val CARD_EDGE = 0.115f
    const val CARD_FOCUS_EDGE = 0.325f
    const val CARD_GAP = 0.012f

    /** Between the spine and the strip: the same gap as between two cards (user 2026-12-07). */
    const val STRIP_GAP = CARD_GAP

    /** Cards composed off screen each side (their art loading before they slide in), and cards warmed further ahead. */
    const val COMPOSED_AHEAD = 6
    const val WARMED_AHEAD = 24

    /** The title (logo or name) at the top left: its box, and its gap from the spine. */
    const val TITLE_WIDTH = 0.48f
    const val TITLE_HEIGHT = 0.13f
    const val TITLE_INSET = 0.04f

    /** The place in the list sits this far above the cards. */
    const val COUNT_GAP = 0.02f

    const val OPEN_MILLIS = 400
    const val REDUCED_FADE_MILLIS = 220
    const val HERO_FADE_MILLIS = 300
    /**
     * A held direction's background waits this long after the last step: a full-screen decode on every repeat kept the
     * decoder busy, and the cards sliding in behind it came in black (user, 2026-12-07).
     */
    const val HERO_SETTLE_MILLIS = 420L

    /** A card's art asked for again after this long: the memory cache may have let it go (cards slid in black). */
    const val REWARM_MILLIS = 2_000L
    const val INFO_FADE_MILLIS = 150
    const val SECTION_FADE_MILLIS = 200

    /** A logo that hasn't loaded by then gives way anyway (its name shows until it does). */
    const val TITLE_WAIT_MILLIS = 250L

    /** Unfocused cards are dimmed by this much black. */
    const val CARD_DIM = 0.55f
}

/**
 * The game list's layout for a screen of [widthPx] by [heightPx], keeping [topPx] for the top bar and [bottomPx] for the
 * button guide: the spine, the strip's clip line (parallel to the spine's right edge), each card's place for a strip at
 * [position][cardX] (in cards; the focused card sits at [anchor], one card in from the spine) and the info at the top.
 */
internal class ArtBookListLayout(val widthPx: Float, val heightPx: Float, val topPx: Float = 0f, val bottomPx: Float = 0f) {
    /** Horizontal shift per pixel down: the panels' slant. */
    val slope = ArtBookGeometry.SLANT
    val spineEdge = heightPx * ArtBookListGeometry.SPINE_EDGE
    val spineBox = heightPx * ArtBookGeometry.SLANT + spineEdge
    val cardHeight = heightPx * ArtBookListGeometry.CARD_HEIGHT
    val cardBottom = heightPx - bottomPx - heightPx * ArtBookListGeometry.CARD_BOTTOM_GAP
    val cardTop = cardBottom - cardHeight
    val cardSlant = slope * cardHeight
    val edge = heightPx * ArtBookListGeometry.CARD_EDGE
    val focusEdge = heightPx * ArtBookListGeometry.CARD_FOCUS_EDGE
    val gap = heightPx * ArtBookListGeometry.CARD_GAP
    val pitch = edge + gap

    /** The spine's right edge at height [y]. */
    fun spineRight(y: Float): Float = spineEdge + slope * (heightPx - y)

    /** The strip's left boundary at height [y]: the spine's right edge, a card gap off it. */
    fun clipX(y: Float): Float = spineRight(y) + heightPx * ArtBookListGeometry.STRIP_GAP

    /** The focused card's bottom-left corner: right at the strip's edge (the games before it slide under the spine). */
    val anchor = clipX(cardBottom)

    /** The info at the top: the title's top-left corner and box, the right margin. */
    val infoTop = topPx
    val infoLeft = clipX(infoTop) + heightPx * ArtBookListGeometry.TITLE_INSET
    val titleWidth = heightPx * ArtBookListGeometry.TITLE_WIDTH
    val titleHeight = heightPx * ArtBookListGeometry.TITLE_HEIGHT

    /** Card [index]'s bottom-left corner with the strip at [position]: the focused card widened, the rest pushed on. */
    fun cardX(index: Int, position: Float): Float {
        val d = index - position
        return anchor + d * pitch + (focusEdge - edge) * d.coerceIn(0f, 1f)
    }

    /** Card [index]'s horizontal width: wider the nearer it is to [position]. */
    fun cardEdge(index: Int, position: Float): Float = edge + (focusEdge - edge) * max(0f, 1f - abs(index - position))

    /** The cards that reach the screen with the strip at [position], of [count]. */
    fun window(position: Float, count: Int): IntRange {
        if (count <= 0) return IntRange.EMPTY
        val before = ceil(anchor / pitch).toInt() + 1 + ArtBookListGeometry.COMPOSED_AHEAD
        val after = ceil((widthPx - anchor - focusEdge) / pitch).toInt() + 2 + ArtBookListGeometry.COMPOSED_AHEAD
        return (floor(position).toInt() - before).coerceAtLeast(0)..(ceil(position).toInt() + after).coerceAtMost(count - 1)
    }

    /** The card under ([x], [y]) with the strip at [position], of [count]; null for none. */
    fun cardAt(x: Float, y: Float, position: Float, count: Int): Int? {
        if (y < cardTop || y > cardBottom) return null
        // along the slant, back to the cards' bottom edge
        val atBottom = x - slope * (cardBottom - y)
        return window(position, count).firstOrNull { i ->
            val left = cardX(i, position)
            atBottom >= left && atBottom <= left + cardEdge(i, position) && left >= clipX(cardBottom) - 0.5f
        }
    }

    /** The spine's box left edge and horizontal width at [geo] (0: the carousel's panel at [startX], 1: the spine). */
    fun spineX(geo: Float, startX: Float): Float = startX * (1f - geo)
    fun spineWidth(geo: Float, boxPx: Float): Float = boxPx + (spineBox - boxPx) * geo
}

/** A parallelogram with its top edge [slantPx] right of its bottom edge (a spine or card cut to Art Book's slant). */
internal class SlantShape(private val slantPx: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(slantPath(0f, size.width - slantPx, size.height, slantPx))
}

/** The parallelogram with its bottom-left corner at ([left], [height]), horizontal width [edge], top edge [slant] right. */
internal fun slantPath(left: Float, edge: Float, height: Float, slant: Float, top: Float = 0f): Path = Path().apply {
    moveTo(left + slant, top)
    lineTo(left + slant + edge, top)
    lineTo(left + edge, top + height)
    lineTo(left, top + height)
    close()
}

internal const val ART_BOOK_GAMES_TAG = "artbook:games"
internal const val ART_BOOK_SPINE_TAG = "artbook:spine"
internal const val ART_BOOK_EMPTY_TAG = "artbook:games:empty"
internal const val ART_BOOK_TITLE_TAG = "artbook:title"
internal const val ART_BOOK_FACTS_TAG = "artbook:facts"
internal const val ART_BOOK_COUNT_TAG = "artbook:count"
internal const val ART_BOOK_MENU_TAG = "artbook:menu"
internal fun artBookCardTag(id: String) = "artbook:card:$id"
internal fun artBookHeroTag(id: String?) = "artbook:hero:${id ?: "none"}"
internal fun artBookMenuRowTag(index: Int) = "artbook:menu:$index"

/** A card's picture: its square art, else its cover, else its background art. */
internal fun cardArt(game: GameView): String? = game.tileArt ?: game.coverArt ?: game.heroArt

/** The art behind the focused card: its background art, else a screenshot. */
internal fun heroArt(game: GameView): String? = game.heroArt ?: game.screenshots.firstOrNull()

/**
 * Behind the list (under the spine, which sits on it): the focused game's background art filling the screen, drifting a
 * little as the list moves, and the shades that keep the
 * spine, the title at the top and the cards at the bottom readable. [shown] fades it in with the list.
 */
@Composable
internal fun ArtBookGameBackdrop(
    section: String,
    games: List<GameView>,
    state: ArtBookGamesState,
    layout: ArtBookListLayout,
    shown: () -> Float,
    extras: ArtBookGameExtras,
) {
    val reduced = Lumen.motion.reduced
    val colors = Lumen.colors
    val list = state.shown(section, games)
    val selected = state.selected(section, list)
    // the background art follows the focus once it rests (a held D-pad doesn't load every game's)
    val hero by produceState<GameView?>(selected, selected?.id) {
        if (value != null && state.fast) delay(ArtBookListGeometry.HERO_SETTLE_MILLIS)
        value = selected
    }
    val heroState = rememberUpdatedState(hero)
    val held = remember { HeldLayers(HeroKey(hero)) }
    LaunchedEffect(hero?.id, hero?.let(::heroArt)) { held.show(HeroKey(hero)) }
    val decodeWidth = layout.widthPx.roundToInt().coerceAtLeast(1)
    val fadeMillis = if (reduced) 0 else ArtBookListGeometry.HERO_FADE_MILLIS

    Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown() }) {
        for (layer in held.layers) {
            key(layer) {
                val art = layer.key.game?.let(::heroArt)
                LaunchedEffect(layer, layer.ready) {
                    if (!layer.ready) return@LaunchedEffect
                    layer.alpha.animateTo(1f, tween(fadeMillis, easing = LumenEasing.CubicOut))
                    held.revealed(layer)
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = layer.alpha.value }
                        .testTag(artBookHeroTag(layer.key.game?.id)),
                ) {
                    if (art == null) {
                        LaunchedEffect(Unit) { layer.ready = true }
                    } else {
                        ArtImage(
                            art,
                            Modifier.fillMaxSize(),
                            decodeWidth = decodeWidth,
                            onLoaded = { _, _ -> layer.ready = true },
                            fallback = { LaunchedEffect(Unit) { layer.ready = true } },
                        )
                    }
                }
            }
        }
        // the spine's side, the title's top and the cards' bottom under the theme's shade (soft, no boxes)
        val shades = remember(colors) {
            listOf(
                Brush.horizontalGradient(0f to colors.scrimAt(0.5f), 0.25f to colors.scrimAt(0.25f), 0.55f to Color.Transparent),
                Brush.verticalGradient(0f to colors.scrimAt(0.8f), 0.42f to Color.Transparent),
                Brush.verticalGradient(0.42f to Color.Transparent, 0.75f to colors.scrimAt(0.6f), 1f to colors.scrimAt(0.92f)),
            )
        }
        Box(Modifier.fillMaxSize().drawWithContent { shades.forEach { drawRect(it) } })
    }
}

/** The background art's game. */
internal class HeroKey(val game: GameView?) {
    // one picture per game and art: the same game in another panel stays put
    override fun equals(other: Any?): Boolean = other is HeroKey && other.game?.id == game?.id && other.art == art
    override fun hashCode(): Int = (game?.id to art).hashCode()
    private val art: String? get() = game?.let(::heroArt)
}

/**
 * The strip of [games] along the bottom beside the spine, with the focused one's title, facts and achievements at the
 * top. [shown] fades it in (0 to 1) and [slide] brings it out of the spine; both are read while drawing. [logos]: the
 * games' logos (else their names), Settings > Art Book's Logos. [slideMillis]: its Scroll speed.
 */
@Composable
internal fun ArtBookGameList(
    section: String,
    games: List<GameView>,
    state: ArtBookGamesState,
    layout: ArtBookListLayout,
    shown: () -> Float,
    slide: () -> Float,
    onPlay: (GameView) -> Unit,
    onClose: () -> Unit,
    logos: Boolean = true,
    slideMillis: Int = ArtBookGeometry.SLIDE_MILLIS,
    extras: ArtBookGameExtras = ArtBookGameExtras(),
    defaultOrder: CollectionOrder? = null,
    sound: (UiSound) -> Unit = {},
    prefetch: ((ImageRequest) -> Unit)? = null,
) {
    val list = state.shown(section, games)
    state.sync(section, list)
    val reduced = Lumen.motion.reduced
    // a step slides at the Scroll speed; a held direction glides (the rows' spring, [RowGlide]): each repeat only moves
    // the target and the strip keeps its speed, instead of a new eased slide starting from rest on every repeat
    val glide = remember { RowGlide() }
    LaunchedEffect(state, reduced, slideMillis, layout) {
        snapshotFlow { state.target to state.fast }.collectLatest { (to, held) ->
            if (reduced || state.position == to) {
                glide.velocity = 0f
                glide.running = false
                state.position = to
                return@collectLatest
            }
            if (held || glide.running) {
                // a repeat restarts this loop: it steps on from the last frame, so no frame stands still
                if (!glide.running) glide.lastPressFrameNanos = 0L
                glide.running = true
                while (true) {
                    val now = withFrameNanos { it }
                    val last = glide.lastPressFrameNanos
                    val dt = if (last == 0L) 0f else RowGlide.clampStep((now - last) / 1_000_000_000f)
                    glide.lastPressFrameNanos = now
                    // in pixels, the spring's units
                    val x = glide.step((state.position - to) * layout.pitch, dt)
                    if (glide.settled(x)) {
                        state.position = to
                        glide.velocity = 0f
                        glide.running = false
                        break
                    }
                    state.position = to + x / layout.pitch
                }
                return@collectLatest
            }
            val spec = tween<Float>(slideMillis, easing = LumenEasing.CubicOut)
            animate(state.position, to, animationSpec = spec) { value, _ -> state.position = value }
        }
    }
    // the art of the cards ahead loads before they come on screen (a held direction outran it: cards slid in empty)
    ArtBookCardWarmer(list, state, layout, prefetch)
    // a new panel's list (L1 / R1) fades in over the last one's place
    val appear = remember { Animatable(0f) }
    LaunchedEffect(appear) { appear.animateTo(1f, tween(ArtBookListGeometry.SECTION_FADE_MILLIS)) }
    val density = LocalDensity.current
    val currentGames by rememberUpdatedState(list)
    val currentPlay by rememberUpdatedState(onPlay)
    val currentClose by rememberUpdatedState(onClose)
    val selectedIndex = state.selectedIndex(section, list)
    val selected = list.getOrNull(selectedIndex)
    val count = list.size
    val window by remember(layout, count) { derivedStateOf { layout.window(state.position, count) } }
    val stripClip = remember(layout) {
        Path().apply {
            moveTo(layout.clipX(0f), 0f)
            lineTo(layout.widthPx, 0f)
            lineTo(layout.widthPx, layout.heightPx)
            lineTo(layout.clipX(layout.heightPx), layout.heightPx)
            close()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .testTag(ART_BOOK_GAMES_TAG)
            .graphicsLayer { alpha = shown() * appear.value }
            .swipeSteps(horizontal = true, stepPx = layout.pitch) { step -> state.move(section, currentGames, step) }
            .pointerInput(layout, section) {
                detectTapGestures { tap ->
                    if (state.menuOpen) {
                        state.closeMenu()
                        return@detectTapGestures
                    }
                    if (tap.x < layout.clipX(tap.y)) {
                        currentClose()
                        return@detectTapGestures
                    }
                    val shownList = currentGames
                    val index = layout.cardAt(tap.x, tap.y, state.position, shownList.size) ?: return@detectTapGestures
                    if (index == state.selectedIndex(section, shownList)) currentPlay(shownList[index]) else state.pick(section, shownList, index)
                }
            },
    ) {
        if (list.isEmpty()) {
            BasicText(
                if (games.isEmpty()) "No games here" else "No installed games here",
                style = Lumen.typography.body.copy(color = Color.White.copy(alpha = 0.7f)),
                modifier = Modifier
                    .testTag(ART_BOOK_EMPTY_TAG)
                    .offset { IntOffset(layout.anchor.roundToInt(), (layout.cardTop + layout.cardHeight / 2f).roundToInt()) },
            )
        } else {
            // the strip, cut along the spine's slant so cards slide out of it and back in
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationX = (1f - slide()) * layout.heightPx * 0.2f }
                    .drawWithContent { clipPath(stripClip) { this@drawWithContent.drawContent() } },
            ) {
                val boxWidthPx = layout.cardSlant + layout.focusEdge
                val boxWidth = with(density) { boxWidthPx.toDp() }
                val boxHeight = with(density) { layout.cardHeight.toDp() }
                val decodeHeight = artBookCardDecodeHeight(layout)
                for (index in window) {
                    val game = list.getOrNull(index) ?: continue
                    key(game.id) {
                        GameCard(game, index, index == selectedIndex, state, layout, boxWidth, boxHeight, boxWidthPx, decodeHeight)
                    }
                }
            }

            // the top: the title with its figures and a short description under it, lined up with the strip, the
            // achievements at the right (user, 2026-12-07 draft)
            val selectedState = rememberUpdatedState(selected)
            Row(
                Modifier
                    .offset { IntOffset(layout.infoLeft.roundToInt(), layout.infoTop.roundToInt()) }
                    .width(with(density) { (layout.widthPx - layout.infoLeft).coerceAtLeast(1f).toDp() })
                    .padding(end = INFO_RIGHT_SU.su),
            ) {
                Column(Modifier.weight(1f)) {
                    GameTitle(selected, logos, with(density) { layout.titleWidth.toDp() }, with(density) { layout.titleHeight.toDp() })
                    Spacer(Modifier.height(LumenSpacing.S10.su))
                    Crossfade(
                        targetState = selected,
                        animationSpec = tween(if (reduced) 0 else ArtBookListGeometry.INFO_FADE_MILLIS),
                        modifier = Modifier.testTag(ART_BOOK_FACTS_TAG),
                        label = "artBookFacts",
                    ) { game ->
                        if (game != null) {
                            Column {
                                StatRow(spotlightStats(game, extras.sourcePackage(game.entry.source), null))
                                val about = game.meta?.description?.trim()?.takeIf { it.isNotEmpty() }
                                if (about != null) {
                                    Spacer(Modifier.height(LumenSpacing.S14.su))
                                    BasicText(
                                        about,
                                        style = Lumen.typography.body.copy(color = Color.White.copy(alpha = 0.75f)),
                                        modifier = Modifier.widthIn(max = DESCRIPTION_WIDTH_SU.su),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                extras.achievements?.invoke(selectedState, Modifier)
            }

            // under the strip: the focused game's name and status, its genres under that
            Crossfade(
                targetState = selected,
                animationSpec = tween(if (reduced) 0 else ArtBookListGeometry.INFO_FADE_MILLIS),
                modifier = Modifier.offset { IntOffset(layout.anchor.roundToInt(), (layout.cardBottom + layout.heightPx * ArtBookListGeometry.COUNT_GAP).roundToInt()) },
                label = "artBookCaption",
            ) { game ->
                if (game != null) CardCaption(
                    game,
                    running = extras.isRunning(game),
                    onResume = { currentPlay(game) },
                    onClose = currentClose,
                    highlight = state.pillFocus - 1,
                )
            }

            // the place in the list, small, over the right end of the strip (with the panel's own order, when it has one)
            PlaceLine(
                selected,
                selectedIndex + 1,
                count,
                state.view(section),
                Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, (layout.cardBottom + layout.heightPx * ArtBookListGeometry.COUNT_GAP).roundToInt()) }
                    .padding(end = INFO_RIGHT_SU.su),
            )
        }

        val menu = remember { Animatable(0f) }
        LaunchedEffect(state.menuOpen, reduced) {
            val to = if (state.menuOpen) 1f else 0f
            if (reduced) menu.snapTo(to) else menu.animateTo(to, tween(ArtBookListGeometry.INFO_FADE_MILLIS))
        }
        if (state.menuOpen || menu.value > 0f) {
            SortMenu(
                state.view(section),
                state.menuIndex,
                defaultOrder,
                interactive = state.menuOpen,
                onPick = { state.pickMenu(section, it, sound) },
                // over the button guide's right end, where R2 Sort is (user 2026-12-07: it floated mid-screen, lost in the
                // cards; top right, notices came over it)
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = LumenSpacing.CHROME_MARGIN.su, bottom = (LumenSpacing.HINT_BAR_HEIGHT + 8f).su)
                    .graphicsLayer {
                        alpha = menu.value
                        translationY = (1f - menu.value) * 12f * this.density
                    },
            )
        }
    }
}

/** The card art's decode height for [layout] (one size for every card, so a picture is decoded and cached once). */
internal fun artBookCardDecodeHeight(layout: ArtBookListLayout): Int = layout.cardHeight.roundToInt().coerceAtLeast(1)

/**
 * The card art's decode width: the focused card's, so every card's picture is decoded once at a size that fills it. With
 * the height alone a cropped card asked Coil for the whole picture (a full-size decode for each card), and the warmed
 * copies didn't count for it, so cards past the first screen came in black while a direction was held (user, 2026-12-07).
 */
internal fun artBookCardDecodeWidth(layout: ArtBookListLayout): Int = (layout.cardSlant + layout.focusEdge).roundToInt().coerceAtLeast(1)

/** The cards to warm with the strip going to [target] of [count]: the next [ahead] beyond those composed, both ways. */
internal fun artBookWarmIndices(target: Int, count: Int, window: IntRange, ahead: Int = ArtBookListGeometry.WARMED_AHEAD): List<Int> {
    if (count <= 0 || window.isEmpty()) return emptyList()
    val after = (window.last + 1..minOf(count - 1, window.last + ahead))
    val before = (window.first - 1 downTo maxOf(0, window.first - ahead))
    // nearest the target first
    return (after + before).sortedBy { abs(it - target) }
}

/**
 * Asks Coil for the art of the cards just beyond those composed, at the cards' own request (same model and size, so
 * they land in the memory cache under the key the card looks up). A picture asked for again only after [ArtBookListGeometry.REWARM_MILLIS]
 * (a memory-cache hit then costs nothing; one let go is decoded again before its card arrives).
 */
@Composable
private fun ArtBookCardWarmer(list: List<GameView>, state: ArtBookGamesState, layout: ArtBookListLayout, prefetch: ((ImageRequest) -> Unit)?) {
    val context = LocalContext.current
    val send = prefetch ?: remember(context) { { request: ImageRequest -> SingletonImageLoader.get(context).enqueue(request); Unit } }
    val asked = remember(list, layout) { HashMap<String, Long>() }
    val currentList by rememberUpdatedState(list)
    LaunchedEffect(list, layout) {
        snapshotFlow { state.target.roundToInt() }.collect { target ->
            val shownList = currentList
            val window = layout.window(target.toFloat(), shownList.size)
            for (i in artBookWarmIndices(target, shownList.size, window)) {
                val art = cardArt(shownList[i]) ?: continue
                val now = android.os.SystemClock.uptimeMillis()
                val last = asked[art]
                if (last != null && now - last < ArtBookListGeometry.REWARM_MILLIS) continue
                asked[art] = now
                send(
                    ImageRequest.Builder(context)
                        .data(art)
                        .apply { artRequestSize(artBookCardDecodeWidth(layout), artBookCardDecodeHeight(layout))?.let { size(it) } }
                        // as the card's own (ContentScale.Crop), so the warmed picture is the one it looks up
                        .scale(coil3.size.Scale.FILL)
                        .build(),
                )
            }
        }
    }
}

/** The info's right margin, as the other layouts'. */
private const val INFO_RIGHT_SU = 64f
private const val DESCRIPTION_WIDTH_SU = 820f
private const val PLACE_LINE_SU = 220f
private const val CAPTION_NAME_SU = 700f

@Composable
private fun GameCard(
    game: GameView,
    index: Int,
    focused: Boolean,
    state: ArtBookGamesState,
    layout: ArtBookListLayout,
    boxWidth: Dp,
    boxHeight: Dp,
    boxWidthPx: Float,
    decodeHeight: Int,
) {
    val sheen = rememberFocusSheen(focused)
    val focusColor = Lumen.colors.focus
    val linePx = Lumen.strokes.focusBorderPx
    Box(
        Modifier
            .size(boxWidth, boxHeight)
            .graphicsLayer {
                // the card's box is as wide as the focused card, centred on the card: widening uncovers more picture
                val edge = layout.cardEdge(index, state.position)
                translationX = layout.cardX(index, state.position) + edge / 2f - layout.focusEdge / 2f
                translationY = layout.cardTop
            }
            .drawWithContent {
                val edge = layout.cardEdge(index, state.position)
                val near = max(0f, 1f - abs(index - state.position))
                val path = slantPath((boxWidthPx - layout.cardSlant - edge) / 2f, edge, size.height, layout.cardSlant)
                clipPath(path) {
                    this@drawWithContent.drawContent()
                    drawRect(Color.Black, alpha = ArtBookListGeometry.CARD_DIM * (1f - near))
                    if (focused) drawFocusSheen(Rect(Offset.Zero, size), 0f, sheen.phase)
                }
                // the focus outline: the glide's line, cut to the slant (sharp corners), fading between cards as they widen
                if (near > 0f) drawPath(path, focusColor, alpha = near, style = Stroke(linePx))
            }
            .testTag(artBookCardTag(game.id))
            .semantics {
                contentDescription = game.title
                selected = focused
            },
    ) {
        Box(Modifier.fillMaxSize().background(ART_BOOK_EMPTY_CARD))
        val art = cardArt(game)
        val generated: @Composable () -> Unit = { GeneratedCover(game.entry, Modifier.fillMaxSize()) }
        if (art == null) generated() else ArtImage(art, Modifier.fillMaxSize(), decodeWidth = artBookCardDecodeWidth(layout), decodeHeight = decodeHeight, fallback = generated)
    }
}

/**
 * The focused game's logo, large, in a [width] x [height] box at the top left (its name when it has none, or [logos] is
 * off). A new game's logo takes over once it has loaded (its name meanwhile), so the title never blinks out.
 */
@Composable
private fun GameTitle(game: GameView?, logos: Boolean, width: Dp, height: Dp) {
    val reduced = Lumen.motion.reduced
    val held = remember { HeldLayers(game) }
    LaunchedEffect(game?.id, game?.logoArt, logos) { held.show(game) }
    Box(Modifier.size(width, height).testTag(ART_BOOK_TITLE_TAG).semantics { contentDescription = game?.title.orEmpty() }) {
        val layers = held.layers
        layers.forEachIndexed { i, layer ->
            key(layer) {
                LaunchedEffect(layer, layer.ready) {
                    if (!layer.ready) return@LaunchedEffect
                    layer.alpha.animateTo(1f, tween(if (reduced) 0 else ArtBookListGeometry.INFO_FADE_MILLIS))
                    held.revealed(layer)
                }
                // a logo is see-through: the one under it fades out as this one comes in
                val above = layers.getOrNull(i + 1)
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = layer.alpha.value * (1f - (above?.alpha?.value ?: 0f)) }, contentAlignment = Alignment.CenterStart) {
                    val shown = layer.key
                    if (shown != null) TitleFace(shown, logos) { layer.ready = true }
                }
            }
        }
    }
}

@Composable
private fun TitleFace(game: GameView, logos: Boolean, ready: () -> Unit) {
    val name: @Composable () -> Unit = {
        LText(game.title, Lumen.typography.display, maxLines = 2, color = Color.White)
    }
    val logo = game.logoArt?.takeIf { logos }
    if (logo == null) {
        name()
        LaunchedEffect(Unit) { ready() }
        return
    }
    var loaded by remember(logo) { mutableStateOf(false) }
    LaunchedEffect(logo) {
        delay(ArtBookListGeometry.TITLE_WAIT_MILLIS)
        ready()
    }
    if (!loaded) name()
    dev.odinportal.lumen.home.ui.GameLogo(
        logo,
        Modifier.fillMaxSize(),
        alignment = Alignment.CenterStart,
        onLoaded = { _, _ ->
            loaded = true
            ready()
        },
        fallback = {
            name()
            LaunchedEffect(Unit) { ready() }
        },
    )
}

/** "14 / 46", faint, a heart before it for a favourite, the panel's own order and filter after it. */
@Composable
private fun PlaceLine(game: GameView?, number: Int, count: Int, view: ArtBookListView, modifier: Modifier) {
    val type = Lumen.typography
    Row(modifier.testTag(ART_BOOK_COUNT_TAG), verticalAlignment = Alignment.CenterVertically) {
        if (game?.entry?.isFavourite == true) {
            LumenIconImage(LumenIcon.FAVOURITE_ON, Color.White.copy(alpha = 0.6f), Modifier.size(16.su))
            Spacer(Modifier.width(8.su))
        }
        val tags = listOfNotNull(view.order?.label, "Installed".takeIf { view.installedOnly })
        val text = (listOf("$number / $count") + tags).joinToString("  ·  ")
        Column(horizontalAlignment = Alignment.End) {
            BasicText(text, style = type.meta.copy(color = Color.White.copy(alpha = 0.6f)), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(LumenSpacing.S6.su))
            // how far along the list the focus is
            val share = if (count > 0) number.toFloat() / count else 0f
            Box(Modifier.width(PLACE_LINE_SU.su).height(2.su).background(Color.White.copy(alpha = 0.2f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0f, 1f)).background(Color.White.copy(alpha = 0.85f)))
            }
        }
    }
}

/**
 * The focused game's name under the strip, its genres as chips under it. While the game runs, the Now Playing chip and
 * the Resume / Close game pills sit here (user, 2026-12-08) instead of the plain "Playing" status, which is dropped.
 */
@Composable
private fun CardCaption(game: GameView, running: Boolean, onResume: () -> Unit = {}, onClose: () -> Unit = {}, highlight: Int = -1) {
    val type = Lumen.typography
    val genres = game.meta?.genres.orEmpty().take(3)
    Column {
        // name with its genres as chips to the right (user, 2026-12-08), the "Playing" status only when not running
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(game.title, style = type.bodyStrong.copy(color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = CAPTION_NAME_SU.su))
            if (genres.isNotEmpty()) {
                Spacer(Modifier.width(LumenSpacing.S14.su))
                Row(horizontalArrangement = Arrangement.spacedBy(LumenSpacing.S8.su), verticalAlignment = Alignment.CenterVertically) {
                    genres.forEach { genre ->
                        BasicText(
                            genre,
                            style = type.caption.copy(color = Color.White.copy(alpha = 0.85f)),
                            maxLines = 1,
                            modifier = Modifier
                                .background(Color.White.copy(alpha = 0.12f), Lumen.shapes.circle)
                                .padding(horizontal = 12.su, vertical = 4.su),
                        )
                    }
                }
            }
            if (!running) {
                Spacer(Modifier.width(LumenSpacing.S14.su))
                BasicText(libraryTileStatus(game, running), style = type.bodySmall.copy(color = Color.White.copy(alpha = 0.6f)), maxLines = 1)
            }
        }
        if (running) {
            Spacer(Modifier.height(LumenSpacing.S10.su))
            RunningGameActions(onResume = onResume, onClose = onClose, horizontal = true, highlight = highlight)
        }
    }
}

/** R2's menu: the orders (the one in use marked), then Installed only. Up / Down, A picks, B closes; a tap picks. */
@Composable
private fun SortMenu(
    view: ArtBookListView,
    index: Int,
    defaultOrder: CollectionOrder?,
    interactive: Boolean,
    onPick: (Int) -> Unit,
    modifier: Modifier,
) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val inUse = view.order ?: defaultOrder
    Column(
        modifier
            .width(SORT_MENU_WIDTH_SU.su)
            // solid, so it reads over the cards and the art
            .background(colors.panelGlassOverControls, Lumen.shapes.dialog)
            .border(1.dp, colors.inkAt(0.12f), Lumen.shapes.dialog)
            .padding(vertical = LumenSpacing.S8.su)
            .then(if (interactive) Modifier.testTag(ART_BOOK_MENU_TAG) else Modifier),
    ) {
        val labels = ArtBookGamesState.MENU_ORDERS.map { it.label } + "Installed only"
        labels.forEachIndexed { i, label ->
            val focused = i == index
            val on = if (i < ArtBookGamesState.MENU_ORDERS.size) ArtBookGamesState.MENU_ORDERS[i] == inUse else view.installedOnly
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(SORT_ROW_SU.su)
                    .background(if (focused) colors.ink else Color.Transparent)
                    .then(if (interactive) Modifier.pointerInput(i) { detectTapGestures { onPick(i) } } else Modifier)
                    .testTag(artBookMenuRowTag(i))
                    .semantics { selected = on }
                    .padding(horizontal = LumenSpacing.S22.su),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val ink = if (focused) colors.scrim.copy(alpha = 1f) else colors.ink
                LText(label, type.body, Modifier.weight(1f), color = ink)
                if (on) LumenIconImage(LumenIcon.DONE, ink, Modifier.size(SORT_CHECK_SU.su))
            }
        }
    }
}

private const val SORT_MENU_WIDTH_SU = 300f
private const val SORT_ROW_SU = 56f
private const val SORT_CHECK_SU = 24f

/** A card behind its picture while it loads. */
private val ART_BOOK_EMPTY_CARD = Color(0xFF1A1A1A)
