package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.shell.swipeSteps
import androidx.compose.ui.platform.testTag
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import dev.odinportal.lumen.core.pchost.FoundHost
import dev.odinportal.lumen.core.pchost.PcHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.odinportal.lumen.home.ui.LumenTabs
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.core.library.GameCopies
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.steamCopyKey
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.settings.MediaConsent
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.media.SongGame
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.HOME_START_LAST_USED
import dev.odinportal.lumen.home.shell.ScreenFocus
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.SpotlightOrder
import dev.odinportal.lumen.home.shell.GameCollection
import dev.odinportal.lumen.home.shell.lumenFocusable
import dev.odinportal.lumen.home.shell.rememberScreenFocus
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.home.ui.GameViewCache
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.panelBlurSource
import dev.odinportal.lumen.home.ui.TopBar
import dev.odinportal.lumen.home.ui.label
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch

object HomeKeys {
    const val PILL_PLAY = "pill:play"
    const val PILL_DETAILS = "pill:details"

    const val EMPTY_ACTION = "empty:action"
    const val EMPTY_SECONDARY = "empty:secondary"
    const val PILL_FAV = "pill:fav"
    const val SPOTLIGHT_NAME = "spotlight:name"
    const val PILL_ACH = "pill:achievements"

    /** Holds focus, unseen, while the row is replaced. */
    const val HOLD = "home:hold"
    val PILLS = listOf(PILL_PLAY, PILL_DETAILS, PILL_FAV, PILL_ACH)
    fun tile(id: String) = "tile:$id"
    fun isGame(key: String?): Boolean = key?.startsWith("tile:") == true
    fun card(key: String) = "card:$key"
    fun shot(index: Int) = "shot:$index"

    /** A picture under a Spotlight card (Selene's CardShowcase). */
    fun pic(card: SpotlightCard, index: Int) = "pic:${card.key}:$index"
    fun tab(tab: HomeTab) = "tab:${tab.name}"
}

/** Top-bar tabs: every game (in the middle of the carousel) and one per library source. */
/** A home tab: one of the sources ([SourceTab]) or one of the player's own platforms ([PlatformTab]). */
sealed interface HomeTab {
    val name: String
    val label: String
    fun matches(game: GameEntry): Boolean
}

/** One of the player's platforms ([ShellController.platforms]) as a tab: the games put in it. */
data class PlatformTab(val platform: GameCollection) : HomeTab {
    override val name: String get() = PREFIX + platform.id
    override val label: String get() = platform.name
    override fun matches(game: GameEntry): Boolean = platform.holds(game.id)

    companion object {
        const val PREFIX = "platform:"
    }
}

/**
 * The platforms that hold a game in the library, after the sources: those named like a console first, in Lumen's console
 * order (a player on Reddit, 2026-12-09: "PS1, PS2, PS3"), then PC and Android, then the rest by name.
 */
fun platformTabs(platforms: List<GameCollection>, games: List<GameEntry>): List<PlatformTab> =
    platforms.filter { p -> games.any { p.holds(it.id) } }
        .sortedWith(compareBy<GameCollection> { autoPlatformRank(it.name) }.thenBy(String.CASE_INSENSITIVE_ORDER, GameCollection::name))
        .map(::PlatformTab)

/** An automatic platform's id ([autoPlatforms]) starts with this. */
internal const val AUTO_PLATFORM = "auto:"
internal const val PC_PLATFORM = "PC"
internal const val ANDROID_PLATFORM = "Android"

private val autoPlatformNames = Emulation.systems.map { it.name } + PC_PLATFORM + ANDROID_PLATFORM

private fun autoPlatformRank(name: String): Int =
    autoPlatformNames.indexOfFirst { it.equals(name, ignoreCase = true) }.let { if (it < 0) Int.MAX_VALUE else it }

/**
 * The platforms [games] fall into by themselves (a player on Reddit, 2026-12-09: "auto-sort into platforms"; Settings >
 * Games > Platforms > Sort automatically): each console with ROMs, PC (GameNative, DroidDeck, Moonlight) and Android.
 */
fun autoPlatforms(games: List<GameEntry>): List<GameCollection> {
    val consoles = Emulation.systems.mapNotNull { system ->
        val ids = games.filter { it.source == GameSource.EMULATION && it.launchExtras[Emulation.EXTRA_SYSTEM] == system.id }.map { it.id }
        if (ids.isEmpty()) null else GameCollection(AUTO_PLATFORM + system.id, system.name, ids)
    }
    val pcSources = setOf(GameSource.GAMENATIVE, GameSource.DROIDDECK, GameSource.MOONLIGHT)
    val pc = games.filter { it.source in pcSources }.map { it.id }
    val android = games.filter { it.source == GameSource.ANDROID_NATIVE }.map { it.id }
    return consoles +
        listOfNotNull(
            pc.takeIf { it.isNotEmpty() }?.let { GameCollection(AUTO_PLATFORM + "pc", PC_PLATFORM, it) },
            android.takeIf { it.isNotEmpty() }?.let { GameCollection(AUTO_PLATFORM + "android", ANDROID_PLATFORM, it) },
        )
}

/** The player's [platforms], with [autoPlatforms] added when [auto]: one named like a player's platform joins it as one tab. */
fun withAutoPlatforms(platforms: List<GameCollection>, games: List<GameEntry>, auto: Boolean): List<GameCollection> {
    if (!auto) return platforms
    val result = platforms.toMutableList()
    autoPlatforms(games).forEach { made ->
        val same = result.indexOfFirst { it.name.equals(made.name, ignoreCase = true) }
        if (same < 0) result += made else result[same] = result[same].let { it.copy(gameIds = (it.gameIds + made.gameIds).distinct()) }
    }
    return result
}

enum class SourceTab(override val label: String, val source: GameSource?) : HomeTab {
    ALL("All", null),
    GAMENATIVE("GameNative", GameSource.GAMENATIVE),
    DROIDDECK("DroidDeck", GameSource.DROIDDECK),
    ANDROID("Android", GameSource.ANDROID_NATIVE),
    MOONLIGHT("Moonlight", GameSource.MOONLIGHT),
    EMULATION("Emulators", GameSource.EMULATION);

    override fun matches(game: GameEntry): Boolean = source == null || game.source == source
}

/**
 * A game in several sources shows in each one's tab; All keeps one copy: the one installed on the device, else a stream of
 * a PC that is on, else GameNative's ([GameCopies.rank]). The Steam copies of GameNative and DroidDeck, and games of those
 * two and Moonlight with the same title, are one game. Other games pass through untouched.
 */
/** Tabs that mix sources (All, and platforms: PC holds GameNative's and DroidDeck's copies of a Steam game) show one copy of each game. */
fun oneCopyIn(tab: HomeTab): Boolean = tab == SourceTab.ALL || tab is PlatformTab

fun oneCopyPerGame(games: List<GameView>): List<GameView> {
    val keep = GameCopies.groups(games.map { it.entry }).mapTo(HashSet()) { group -> group.minWith(compareBy(GameCopies::rank).thenBy { it.source.ordinal }).id }
    return games.filter { it.entry.id in keep }
}

/**
 * Which of [shown] a play session belongs to: the game itself, or the copy shown for a Steam game played from its other
 * source; null for a game not shown (gone from the library, hidden, or not allowed). Activity figures counted this way
 * add up to the shown games' play time (QA 2026-12-05: "played this week" was more than "all play time").
 */
fun shownGameIdFor(shown: List<GameView>): (String) -> String? {
    val ids = shown.mapTo(HashSet()) { it.entry.id }
    val bySteamKey = shown.mapNotNull { game -> steamCopyKey(game.entry.id)?.let { it to game.entry.id } }.toMap()
    return { id -> if (id in ids) id else steamCopyKey(id)?.let(bySteamKey::get) }
}

/** [games] without any copy of a Steam game that has a hidden copy (one game, several sources). */
fun withoutHiddenCopies(games: List<GameEntry>, hidden: List<GameEntry>): List<GameEntry> {
    val hiddenSteam = hidden.mapNotNull { steamAppIdOf(it.id) }.toSet()
    if (hiddenSteam.isEmpty()) return games
    return games.filterNot { steamAppIdOf(it.id) in hiddenSteam }
}

/** [games] without the apps pinned to Home (Apps > Pin to home): those aren't games, and show in All only. */
fun withoutPinnedApps(games: List<GameEntry>, pinnedApps: Collection<String>): List<GameEntry> =
    if (pinnedApps.isEmpty()) games else pinnedApps.toHashSet().let { ids -> games.filterNot { it.id in ids } }

/** Whether this tab shows [game]: an app pinned to Home is in All (and a platform the player put it in), never a source's tab. */
fun HomeTab.shows(game: GameEntry, pinnedApps: Set<String>): Boolean =
    matches(game) && (this !is SourceTab || this == SourceTab.ALL || game.id !in pinnedApps)

/** The home's tabs before the player's order: the sources and platforms of the games, pinned apps left out. */
fun homeTabs(library: List<GameEntry>, installed: Set<GameSource>, platforms: List<GameCollection>, autoPlatforms: Boolean, pinnedApps: Collection<String>): List<HomeTab> {
    val games = withoutPinnedApps(library, pinnedApps)
    return visibleSourceTabs(games, installed) + platformTabs(withAutoPlatforms(platforms, games, autoPlatforms), library)
}

/** All, then each source whose app is installed or that has games, in [SourceTab] order. */
fun visibleSourceTabs(games: List<GameEntry>, installed: Set<GameSource>): List<SourceTab> {
    val sources = SourceTab.entries.filter { tab -> tab.source != null && (tab.source in installed || games.any { it.source == tab.source }) }
    // All sits in the middle of the carousel, with sources on both sides of it
    return sources.toMutableList().apply { add(sources.size / 2, SourceTab.ALL) }
}

/** Spotlight keeps recency with favourites first; Library (Selene's Collection) is alphabetical. */
/** One entry of the L2 / R2 strip: a built-in filter ([HomeFilter]) or one of the player's collections ([CollectionFilter]). */
sealed interface RowFilter {
    /** Kept across recompositions and trips away (rememberSaveable), and the row's identity. */
    val key: String
    val label: String
    fun matches(game: GameView): Boolean

    /** The row's order given the view's; the view's by default. */
    fun order(games: List<GameView>): List<GameView> = games
}

/** One of the player's collections as a filter: its games (any it holds that are in the library), in the view's order. */
class CollectionFilter(val collection: GameCollection) : RowFilter {
    override val key: String get() = KEY_PREFIX + collection.id
    override val label: String get() = collection.name
    override fun matches(game: GameView): Boolean = collection.holds(game.entry.id)

    // the same collection is the same row, whatever it holds now (adding a game mustn't restart the row)
    override fun equals(other: Any?): Boolean = other is CollectionFilter && other.collection.id == collection.id
    override fun hashCode(): Int = collection.id.hashCode()

    companion object {
        const val KEY_PREFIX = "collection:"
    }
}

/** The strip: the built-in filters, then the player's collections in the order they were made (empty ones too). */
fun homeFilters(collections: List<GameCollection>): List<RowFilter> = HomeFilter.entries + collections.map(::CollectionFilter)

/**
 * One console of the Emulators tab as a filter (a player on Reddit, 2026-12-07: "all platforms in one place and each
 * platform division"): its ROMs.
 */
class SystemFilter(val systemId: String, override val label: String) : RowFilter {
    override val key: String get() = KEY_PREFIX + systemId
    override fun matches(game: GameView): Boolean = game.entry.launchExtras[Emulation.EXTRA_SYSTEM] == systemId
    override fun equals(other: Any?): Boolean = other is SystemFilter && other.systemId == systemId
    override fun hashCode(): Int = systemId.hashCode()

    companion object {
        const val KEY_PREFIX = "system:"
    }
}

/** A filter for each console the library has ROMs of, in Lumen's console order; none unless there are two or more. */
fun systemFilters(games: List<GameEntry>): List<SystemFilter> {
    val held = games.filter { it.source == GameSource.EMULATION }.mapNotNull { it.launchExtras[Emulation.EXTRA_SYSTEM] }.toSet()
    if (held.size < 2) return emptyList()
    return Emulation.systems.filter { it.id in held }.map { SystemFilter(it.id, it.name) }
}

/** Selene's home-row filters (`BuiltInFilters`), on L2 / R2. All games sits in the middle of the strip, centred on screen. */
enum class HomeFilter(override val label: String) : RowFilter {
    INSTALLED("Installed"),
    RECENT("Recently played"),
    ALL("All games"),
    FAVOURITES("Favourites"),
    UNPLAYED("Not played yet");

    override val key: String get() = name

    override fun matches(game: GameView): Boolean = when (this) {
        ALL -> true
        INSTALLED -> game.entry.installState == dev.odinportal.lumen.core.library.InstallState.INSTALLED
        RECENT -> game.entry.lastPlayedAtMillis != null
        FAVOURITES -> game.entry.isFavourite
        UNPLAYED -> game.entry.lastPlayedAtMillis == null && game.entry.totalPlayMillis == 0L
    }

    /** Recently played reads newest first whatever the view; the others keep the view's order. */
    override fun order(games: List<GameView>): List<GameView> =
        if (this == RECENT) games.sortedByDescending { it.entry.lastPlayedAtMillis ?: 0L } else games
}

/** The source tab the home starts on: [choice] (Settings > Start-up > Opens on), or [last] for Last used. */
internal fun startTabName(choice: String, last: String): String {
    val name = if (choice == HOME_START_LAST_USED) last else choice
    return SourceTab.entries.firstOrNull { it.name == name }?.name ?: name.takeIf { it.startsWith(PlatformTab.PREFIX) } ?: SourceTab.ALL.name
}

/** The filter the home's row starts with (Settings > Start-up > Starting filter); All games for anything unknown. */
internal fun startFilterKey(choice: String): String = (HomeFilter.entries.firstOrNull { it.name == choice } ?: HomeFilter.ALL).key

fun homeOrder(
    games: List<GameView>,
    order: SpotlightOrder = SpotlightOrder.LAST_PLAYED,
    /** Games the player moved (Selene's pinned games): first, in Spotlight's last-played order only. */
    pins: List<String> = emptyList(),
): List<GameView> {
    val sorted = when (order) {
        // the time Details shows (a Steam game's copies share it), never played last; ties keep the library's order.
        // The library's own order is by each copy's time, so a Steam game played from its other source came late.
        SpotlightOrder.LAST_PLAYED -> games.sortedByDescending { it.entry.lastPlayedAtMillis ?: Long.MIN_VALUE }
        SpotlightOrder.NAME -> games.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        SpotlightOrder.MOST_PLAYED -> games.sortedByDescending { it.entry.totalPlayMillis }
        SpotlightOrder.RECENTLY_ADDED -> games.sortedByDescending { it.entry.addedAtMillis }
    }
    val (favourites, rest) = sorted.partition { it.entry.isFavourite }
    return if (order == SpotlightOrder.LAST_PLAYED) pinnedFirst(favourites + rest, pins) { it.id } else favourites + rest
}

/** Format a release date for the details screen. */
internal fun releaseDay(date: String): String {
    val text = date.trim()
    DAY_FIRST.matchEntire(text)?.let { m -> return "${m.groupValues[1]} ${m.groupValues[2]} ${m.groupValues[3]}" }
    MONTH_FIRST.matchEntire(text)?.let { m -> return "${m.groupValues[2]} ${m.groupValues[1]} ${m.groupValues[3]}" }
    return text
}

private val DAY_FIRST = Regex("""(\d{1,2}) (\p{L}{3,9})\.?,? (\d{4})""")
private val MONTH_FIRST = Regex("""(\p{L}{3,9})\.? (\d{1,2}),? (\d{4})""")

internal fun releaseYear(date: String): String =
    Regex("\\b(19|20)\\d{2}\\b").find(date)?.value ?: date

/** Keeps the focused item [marginPx] clear of the list's edges. */
@OptIn(ExperimentalFoundationApi::class)
class MarginBringIntoViewSpec(
    private val marginPx: Float,
    private val animationSpec: AnimationSpec<Float>,
) : BringIntoViewSpec {
    @Deprecated("Kept for the scroll animation of focus moves")
    override val scrollAnimationSpec: AnimationSpec<Float> get() = animationSpec

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
        offset < marginPx -> offset - marginPx
        offset + size > containerSize - marginPx -> offset + size - (containerSize - marginPx)
        else -> 0f
    }
}

@Composable
fun HomeScreen(controller: ShellController, entry: BackStackEntry) {
    val deps = controller.deps
    val profileMenu = remember(controller) { ProfileMenu(controller) }
    // the profile lives in the menu (user, 2026-12-07: no avatar in the top bar): its item opens the profile menu
    val menu = remember(controller) { ControlCenter(controller, openProfileMenu = profileMenu::show) }
    val homePresses = controller.homePresses
    LaunchedEffect(homePresses) {
        if (homePresses > 0) {
            menu.close()
            profileMenu.close()
        }
    }
    val allGames by deps.library.games.collectAsStateWithLifecycle()
    // a kids' profile sees only the games it is allowed
    val kids = controller.profiles.activeKids
    val library = androidx.compose.runtime.remember(allGames, kids) { dev.odinportal.lumen.home.shell.KidsRules.visible(allGames, kids) }
    val metadata by deps.metadata.all.collectAsStateWithLifecycle()
    val gameNativeFolder by deps.libraryActions.gameNativeFolder.collectAsStateWithLifecycle()
    val droidDeckFolder by deps.libraryActions.droidDeckFolder.collectAsStateWithLifecycle()
    val romsFolder by deps.libraryActions.romsFolder.collectAsStateWithLifecycle()
    // an ES-DE ROMs folder on storage, offered when the ROMs have no folder yet
    val romsFound by produceState<String?>(null, romsFolder) { value = if (romsFolder == null) deps.libraryActions.suggestedRomsFolder() else null }
    val downloads by deps.mediaStorage.downloads.collectAsStateWithLifecycle()
    var installed by remember { mutableStateOf(deps.sourceApps.installedSources()) }
    OnResume { installed = deps.sourceApps.installedSources() }

    // a fresh install starts with downloads allowed (no question); only an older install that never answered is asked
    val askForMedia = downloads?.consent == MediaConsent.UNASKED && library.isNotEmpty()
    LaunchedEffect(askForMedia) {
        if (askForMedia) controller.askMediaDownloads(unasked = true)
    }

    val viewCache = remember { GameViewCache() }
    // a hidden Steam game is hidden in every source: its other copy (GameNative's or DroidDeck's) used to take its place
    // in All (device check 2026-12-05)
    val hidden by deps.libraryActions.hiddenGames.collectAsStateWithLifecycle()
    // Settings > Games > Hide games not installed
    val hideNotInstalled = deps.uiSettings.collectAsStateWithLifecycle().value.hideNotInstalled
    val visibleLibrary = remember(library, hidden, hideNotInstalled) { homeLibrary(withoutHiddenCopies(library, hidden), hideNotInstalled) }
    // games left off the home in Game options: in Search and collections still
    val offHome by deps.preferences.offHomeGames.collectAsStateWithLifecycle()
    val offHomeIds = remember(offHome, visibleLibrary) { offHomeWithCopies(offHome, visibleLibrary) }
    val views = remember(visibleLibrary, metadata) { viewCache.build(visibleLibrary, metadata) }
    val platforms by controller.platforms.all.collectAsStateWithLifecycle()
    val tabOrder by deps.preferences.tabOrder.collectAsStateWithLifecycle()
    val autoPlatforms = deps.uiSettings.collectAsStateWithLifecycle().value.autoPlatforms
    // apps pinned to Home (Apps > Pin to home): tiles in All, but not games
    val pinnedAppList by deps.preferences.pinnedApps.collectAsStateWithLifecycle()
    val pinnedApps = remember(pinnedAppList) { pinnedAppList.toSet() }
    val tabs: List<HomeTab> = remember(library, installed, platforms, tabOrder, autoPlatforms, pinnedApps) {
        orderedTabs(homeTabs(library, installed, platforms, autoPlatforms, pinnedApps), tabOrder)
    }
    // Settings > Start-up > Opens on: the chosen source, or the last one (a source not shown falls back to All)
    var tabName by rememberSaveable { mutableStateOf(startTabName(deps.preferences.homeStartTab.value, deps.preferences.lastHomeTab.value)) }
    val tab: HomeTab = tabs.firstOrNull { it.name == tabName } ?: SourceTab.ALL
    val collections by controller.collections.all.collectAsStateWithLifecycle()
    // the Emulators tab adds a filter per console after the built-in ones, before the collections
    val filters = remember(collections, tab, library) {
        val base = homeFilters(collections)
        if (tab == SourceTab.EMULATION) base.take(HomeFilter.entries.size) + systemFilters(library) + base.drop(HomeFilter.entries.size) else base
    }
    // Settings > Start-up > Starting filter
    var filterKey by rememberSaveable { mutableStateOf(startFilterKey(deps.preferences.homeStartFilter.value)) }
    // a collection removed while it was the filter: All games
    val filter = filters.firstOrNull { it.key == filterKey } ?: HomeFilter.ALL
    val filterIndex = filters.indexOf(filter)

    /** The filter's place now (quick L2 / R2 presses come before the recomposition that would update [filterIndex]). */
    fun currentFilterIndex(): Int = filters.indexOfFirst { it.key == filterKey }.coerceAtLeast(0)
    var filterFlash by remember { mutableIntStateOf(0) }
    // the side the last filter change went to (Selene's PlayFilterSwitch slides the new row in from it)
    var filterStep by remember { mutableIntStateOf(0) }
    val inTabCount = remember(views, tab, offHomeIds, pinnedApps) { views.count { tab.shows(it.entry, pinnedApps) && (tab != SourceTab.ALL || it.id !in offHomeIds) } }
    val spotlightOrder by deps.preferences.spotlightOrder.collectAsStateWithLifecycle()
    val gamePins by deps.preferences.gamePins.collectAsStateWithLifecycle()
    val cardOrder by deps.preferences.cardOrder.collectAsStateWithLifecycle()
    // a card or game being moved along Spotlight's row (Selene's Move): the row shows its order until A drops it or B
    // puts it back. Not saveable: leaving the home mid-move leaves everything where it was.
    var rowMove by remember { mutableStateOf<RowMove?>(null) }
    // a dropped move's order, kept until the saved order comes back from the preferences (a frame or two later), so the row
    // never shows the old order in between
    var droppedMove by remember { mutableStateOf<RowMove?>(null) }
    LaunchedEffect(gamePins, cardOrder) { droppedMove = null }
    // (collections too: a collection's filter stays the same row whatever it holds, but its games change)
    val rowGames = remember(views, tab, filter, collections, spotlightOrder, gamePins, offHomeIds, pinnedApps) {
        val inTab = views.filter { tab.shows(it.entry, pinnedApps) && filter.matches(it) && onHome(it.id, tab, filter, offHomeIds) }
        filter.order(homeOrder(if (oneCopyIn(tab)) oneCopyPerGame(inTab) else inTab, spotlightOrder, gamePins))
    }
    val arranging = rowMove ?: droppedMove
    val games = remember(rowGames, arranging) { arranging?.takeIf { !it.isCard }?.arrange(rowGames) { it.id } ?: rowGames }
    // the Spotlight cards' figures are for the whole library as All shows it, whatever the filter
    // (pinned apps aren't games: not in the figures)
    val everyGame = remember(views, offHomeIds, pinnedApps) { oneCopyPerGame(views.filter { it.id !in offHomeIds && it.id !in pinnedApps }) }

    // Selene's section cards lead Spotlight's row in All, whatever the filter (`HomeNav.cs` PassesRowFilter lets them through),
    // those Settings > Spotlight leave on.
    val uiSettings by deps.uiSettings.collectAsStateWithLifecycle()
    // in the order the player moved them to (Selene's card Move)
    val shownCards = if (tab == SourceTab.ALL && games.isNotEmpty()) {
        orderedCards(
            SpotlightCard.entries.filter {
                (it != SpotlightCard.STORE || (controller.deps.store != null && kids == null)) &&
                    (it != SpotlightCard.NEWS || (controller.deps.news != null && kids == null)) && it.shownBy(uiSettings.spotlight)
            },
            cardOrder,
        )
    } else {
        emptyList()
    }
    val spotlightCards = arranging?.takeIf { it.isCard }?.arrange(shownCards) { it.key } ?: shownCards
    val focus = rememberScreenFocus(entry)
    val focusManager = LocalFocusManager.current
    val selection = rememberSaveable { mutableStateOf<String?>(null) }
    val focusedTileIndex = remember { mutableIntStateOf(-1) }
    var libraryLoaded by rememberSaveable { mutableStateOf(false) }
    var userNavigated by rememberSaveable { mutableStateOf(false) }
    var contentFocusRequest by remember { mutableIntStateOf(0) }
    // the row starts again on the selected game (L1 / R1's source and L2 / R2's filter select the first; a game picked in search)
    var rowStart by remember { mutableIntStateOf(0) }
    // moves made before a new row's first game has focus, played from it once it has
    val heldMoves = remember { ArrayList<InputAction>() }
    var contentFocusPending by remember { mutableStateOf(false) }

    val pcState by deps.pcHosts.state.collectAsStateWithLifecycle()
    val pcFound by deps.pcHosts.found.collectAsStateWithLifecycle()
    // the empty Moonlight tab with no PC set up searches the network for one while it is the screen shown
    val searchForPcs = tab == SourceTab.MOONLIGHT && inTabCount == 0 && pcState.loaded && pcState.host == null && controller.navigator.current == entry
    androidx.compose.runtime.DisposableEffect(searchForPcs) {
        if (searchForPcs) deps.pcHosts.startDiscovery()
        onDispose { if (searchForPcs) deps.pcHosts.stopDiscovery() }
    }
    val emptyAction = if (games.isEmpty() && inTabCount > 0 && filter != HomeFilter.ALL) {
        filterEmptyAction(filter)
    } else {
        when (tab) {
            is SourceTab -> emptySourceAction(tab, controller, installed, SourceFolders(gameNativeFolder, droidDeckFolder, romsFolder, romsFound), pcState, pcFound)
            is PlatformTab -> EmptyAction("No games in ${tab.label} yet", "", null, null)
        }
    }

    fun selectedGame(): GameView? = games.firstOrNull { it.id == selection.value } ?: games.firstOrNull()
    val shownGame = selectedGame()
    LaunchedEffect(shownGame) { controller.homeGame = shownGame }
    dev.odinportal.lumen.home.ui.ArtPrefetch(games, selection.value)

    fun contentKey(game: GameView): String = HomeKeys.tile(game.id)

    fun contentCandidates(): List<String> =
        listOfNotNull(selectedGame()?.let(::contentKey)) + games.take(3).map(::contentKey) +
            listOfNotNull(HomeKeys.EMPTY_ACTION.takeIf { emptyAction != null })

    fun topCandidates(): List<String> = listOf(HomeKeys.tab(tab))

    val hasGames = games.isNotEmpty()
    // read here, not in the effect: an older run resuming in the frame before the recomposition that restarts it must not
    // take a newer request with the old row's candidates
    val focusRequest = contentFocusRequest
    LaunchedEffect(focus, hasGames, tab, focusRequest) {
        withFrameNanos { }
        withFrameNanos { }
        if (focusRequest > 0 && contentFocusPending) {
            // the row scrolls to the game first: give it the frames it takes to compose it
            var landed = focus.focusFirst(contentCandidates())
            var frames = 0
            while (!landed && hasGames && frames++ < CONTENT_FOCUS_FRAMES) {
                withFrameNanos { }
                landed = focus.focusFirst(contentCandidates())
            }
            contentFocusPending = false
            if (!landed) focus.focusFirst(contentCandidates() + topCandidates())
            withFrameNanos { }
            val moves = heldMoves.toList()
            heldMoves.clear()
            // only into the row they were meant for (not a menu, dialog or screen opened since)
            moves.forEach { if (!menu.open && controller.dialog == null && controller.navigator.current === entry) controller.onAction(it, isRepeat = false) }
            return@LaunchedEffect
        }
        // back on a card's picture: its card first (the pictures show only while the card or one of them has focus), then it
        val savedPicture = entry.focusKey?.takeIf { !focus.hasFocus }
        val pictureCard = SpotlightCard.ofPictureKey(savedPicture)
        if (savedPicture != null && pictureCard != null && focus.focus(HomeKeys.card(pictureCard.key))) {
            repeat(CONTENT_FOCUS_FRAMES) {
                withFrameNanos { }
                if (focus.focus(savedPicture)) return@LaunchedEffect
            }
            return@LaunchedEffect
        }
        if (hasGames && !libraryLoaded) {
            // Spotlight opens on the first game (or the saved/selected one); there is no Collection card any more (user, 2026-12-05)
            libraryLoaded = true
            if (!userNavigated && focus.focusFirst(contentCandidates())) return@LaunchedEffect
        }
        // the saved game or the selected one; if neither is drawn (the row was left scrolled elsewhere, e.g. after a game
        // was hidden), the row is brought back to the selected game before focus goes anywhere else (user, 2026-12-05)
        if (!focus.ensureFocus(contentCandidates())) {
            if (hasGames) {
                // as focusNewRow (declared below): the row scrolls to the selected game and focus waits for it
                rowStart++
                focus.focus(HomeKeys.HOLD)
                entry.focusKey = null
                contentFocusPending = true
                contentFocusRequest++
            } else {
                focus.focusFirst(topCandidates())
            }
        }
    }

    /**
     * Focus waits on [HomeKeys.HOLD] while the row is replaced, then lands on the new row's selected game once the row
     * has composed it. A focused tile removed from under it would otherwise hand focus to whatever Android finds nearest
     * (a game of the old row, or the source carousel hidden under the filter strip).
     */
    fun focusNewRow(fallbackKey: String? = null) {
        focus.focus(HomeKeys.HOLD)
        entry.focusKey = fallbackKey
        contentFocusPending = true
        contentFocusRequest++
    }

    /**
     * Focus on the row's selected game, or the row scrolled back to it first when it isn't drawn: never the sources hidden
     * under the filter strip while there are games (focus stranded there left the D-pad dead). [move] is replayed from the
     * game once it has focus.
     */
    fun bringRowToFocus(move: InputAction? = null): Boolean {
        if (focus.focusFirst(contentCandidates())) {
            move?.let { controller.onAction(it, isRepeat = false) }
            return true
        }
        if (!hasGames) return focus.focusFirst(topCandidates())
        rowStart++
        focusNewRow()
        move?.let { heldMoves += it }
        return true
    }

    // A new sort (the menu's Sort): the focused game moves along the row; the row scrolls to its new place and it keeps the
    // focus. Left behind off screen, the row stayed put with nothing focused (QA 2026-12-05).
    val rowOrder = spotlightOrder
    var sortedOrder by remember { mutableStateOf(rowOrder) }
    LaunchedEffect(rowOrder) {
        if (rowOrder == sortedOrder) return@LaunchedEffect
        sortedOrder = rowOrder
        val game = selectedGame() ?: return@LaunchedEffect
        val key = focus.focusedKey
        if (key != null && !HomeKeys.isGame(key)) return@LaunchedEffect
        rowStart++
        focusNewRow(contentKey(game))
    }

    // A game picked in search: shown in the row, in All with no filter if this tab or filter hides it.
    val wanted = controller.gameToShow
    LaunchedEffect(wanted, games) {
        val id = wanted ?: return@LaunchedEffect
        val game = games.firstOrNull { it.id == id }
        if (game == null) {
            if (tab != SourceTab.ALL || filter != HomeFilter.ALL) {
                tabName = SourceTab.ALL.name
                filterKey = HomeFilter.ALL.key
            } else {
                controller.gameShown()
            }
            return@LaunchedEffect
        }
        // the row scrolls to it (it may be far along, not composed yet) and focus lands on it
        selection.value = game.id
        focusedTileIndex.intValue = -1
        rowStart++
        focusNewRow(contentKey(game))
        controller.gameShown()
    }

    fun switchTab(target: HomeTab, keepTopFocus: Boolean) {
        if (target == tab) return
        controller.sounds.play(UiSound.MOVE)
        tabName = target.name
        deps.preferences.setLastHomeTab(target.name)
        selection.value = null
        focusedTileIndex.intValue = -1
        rowStart++
        if (keepTopFocus) {
            focus.focus(HomeKeys.tab(target))
        } else {
            focusNewRow()
        }
    }

    fun stepTab(step: Int, keepTopFocus: Boolean) {
        val index = tabs.indexOf(tab).coerceAtLeast(0)
        switchTab(tabs[Math.floorMod(index + step, tabs.size)], keepTopFocus)
    }

    val homeShown = controller.navigator.current === entry
    // back before the screen on top had covered the home (Details opened and left fast): the home was never rebuilt, so
    // nothing restores its focus, and when the leaving screen's focused element goes Android hands focus to the first
    // tile drawn. The saved game takes it back at once instead.
    val coveredWhileShown = remember { BooleanArray(1) }
    LaunchedEffect(homeShown) {
        if (!homeShown) {
            coveredWhileShown[0] = true
            return@LaunchedEffect
        }
        if (!coveredWhileShown[0]) return@LaunchedEffect
        coveredWhileShown[0] = false
        if (!focus.hasFocus && !contentFocusPending) entry.focusKey?.let { focus.focus(it) }
    }
    val songSource = selectedGame()
    val songGame = songSource?.let { SongGame(it.id, it.title, listOfNotNull(it.meta?.developer, it.meta?.publisher)) }
    LaunchedEffect(songGame) { controller.music.select(songGame) }
    /** L2 / R2 (or a tap on the filter strip): [target]'s row, gliding in from the side of [step]. */
    fun changeFilter(target: RowFilter, step: Int) {
        filterKey = target.key
        filterFlash++
        filterStep = step
        selection.value = null
        focusedTileIndex.intValue = -1
        rowStart++
        // the new row keeps the focus (it went up to the sources, where Left / Right then changed them)
        focusNewRow()
        controller.sounds.play(UiSound.MOVE)
    }

    /** [key]'s place in the row as it is without a move (cards first, then games); -1 when it isn't in the row. */
    fun restingIndexOf(key: String?): Int {
        val card = shownCards.indexOfFirst { HomeKeys.card(it.key) == key }
        if (card >= 0) return card
        val game = rowGames.indexOfFirst { HomeKeys.tile(it.id) == key }
        return if (game >= 0) shownCards.size + game else -1
    }

    /** Selene's Move: [move]'s card or game is picked up (it lowers a little); Left / Right carry it, A drops it, B puts it back. */
    fun startMove(move: RowMove) {
        droppedMove = null
        rowMove = move
        controller.sounds.play(UiSound.MOVE)
    }

    fun stepMove(step: Int) {
        val next = rowMove?.step(step) ?: return
        rowMove = next
        // the focused item didn't change, only its place: the row glides to keep it in the anchor slot
        focusedTileIndex.intValue = if (next.isCard) next.index else shownCards.size + next.index
        controller.sounds.play(UiSound.MOVE)
    }

    /** A drop keeps the new order (saved as Selene does: the cards' order, or the games pinned up to the move); else as it was. */
    fun endMove(drop: Boolean) {
        val move = rowMove ?: return
        rowMove = null
        if (drop && move.order != move.startOrder) {
            if (move.isCard) {
                val saved = savedCardOrder(move.order, cardOrderNow(deps))
                if (saved != cardOrderNow(deps)) droppedMove = move
                deps.preferences.setCardOrder(saved)
            } else {
                val saved = movedPins(move, gamePinsNow(deps))
                if (saved != gamePinsNow(deps)) droppedMove = move
                deps.preferences.setGamePins(saved)
            }
        } else {
            restingIndexOf(focus.focusedKey).takeIf { it >= 0 }?.let { focusedTileIndex.intValue = it }
        }
        controller.sounds.play(if (drop) UiSound.CONFIRM else UiSound.BACK)
    }

    // the moving item lost the focus (a tap elsewhere) or Home was pressed: the move is called off
    LaunchedEffect(rowMove != null) {
        if (rowMove == null) return@LaunchedEffect
        snapshotFlow { focus.focusedKey }.collect { key -> if (rowMove != null && key != rowMove?.focusKey) endMove(drop = false) }
    }
    LaunchedEffect(homePresses) { if (homePresses > 0) endMove(drop = false) }

    // Game options > Move: Spotlight's All row with no filter, the game focused, then picked up
    val toMove = controller.gameToMove
    LaunchedEffect(toMove, rowGames) {
        val id = toMove ?: return@LaunchedEffect
        if (tab != SourceTab.ALL || filter != HomeFilter.ALL) {
            tabName = SourceTab.ALL.name
            filterKey = HomeFilter.ALL.key
            return@LaunchedEffect
        }
        if (rowGames.none { it.id == id }) return@LaunchedEffect controller.gameMoveTaken()
        selection.value = id
        if (focus.focusedKey != HomeKeys.tile(id)) {
            focusedTileIndex.intValue = -1
            rowStart++
            focusNewRow(HomeKeys.tile(id))
            val landed = withTimeoutOrNull(MOVE_FOCUS_WAIT_MILLIS) { snapshotFlow { focus.focusedKey }.first { it == HomeKeys.tile(id) } }
            if (landed == null) return@LaunchedEffect controller.gameMoveTaken()
        }
        controller.gameMoveTaken()
        RowMove.game(id, rowGames.map { it.id })?.let(::startMove)
    }

    /** A drag along the row (touch): Left / Right from the row's game, taking the focus back to the row first. */
    fun rowStep(step: Int) {
        val move = if (step > 0) InputAction.RIGHT else InputAction.LEFT
        val key = focus.focusedKey
        if (key != null && (key.startsWith("tile:") || key.startsWith("card:"))) {
            controller.onAction(move, isRepeat = false)
        } else {
            bringRowToFocus(move)
        }
    }

    /** A drag across the top bar (touch): the next or previous filter, as R2 / L2. */
    fun filterStep(step: Int) = controller.onAction(if (step > 0) InputAction.NEXT_FILTER else InputAction.PREV_FILTER, isRepeat = false)

    ScreenInput(controller, entry) { action, isRepeat ->
        if (menu.open) return@ScreenInput menu.handle(action)
        if (profileMenu.open) return@ScreenInput profileMenu.handle(action)
        userNavigated = true
        // moving a card or game: only Left / Right, the drop and the cancel mean anything (Selene: no filters, no menu)
        if (rowMove != null) {
            when (action) {
                InputAction.LEFT, InputAction.RIGHT -> stepMove(if (action == InputAction.RIGHT) 1 else -1)
                InputAction.CONFIRM, InputAction.ALT -> if (!isRepeat) endMove(drop = true)
                InputAction.BACK -> if (!isRepeat) endMove(drop = false)
                else -> Unit
            }
            return@ScreenInput true
        }
        if (contentFocusPending && action.isMove) {
            heldMoves += action
            return@ScreenInput true
        }
        val key = focus.focusedKey
        when {
            action == InputAction.MENU -> { menu.show(); true }
            action == InputAction.SETTINGS -> { controller.navigate(Destination.Settings); true }
            // View opens Search; held, Surprise me (user, 2026-12-07: the layout lives in Settings, not on a button)
            action == InputAction.OPTIONS -> { if (!isRepeat) controller.navigate(Destination.Search); true }
            action == InputAction.SEARCH -> { if (!isRepeat) controller.navigate(Destination.Surprise); true }
            action == InputAction.PREV_FILTER || action == InputAction.NEXT_FILTER -> {
                val step = if (action == InputAction.NEXT_FILTER) 1 else -1
                changeFilter(filters[Math.floorMod(currentFilterIndex() + step, filters.size)], step)
                true
            }
            action == InputAction.PREV_TAB || action == InputAction.NEXT_TAB -> {
                if (!isRepeat) {
                    stepTab(if (action == InputAction.NEXT_TAB) 1 else -1, keepTopFocus = key?.startsWith("tab:") == true)
                }
                true
            }
            key == null -> if (action.isMove || action == InputAction.CONFIRM) bringRowToFocus() else false
            key == HomeKeys.HOLD -> bringRowToFocus()
            key.startsWith("tab:") -> when (action) {
                // sources change with L1 / R1 only, filters with L2 / R2 only: any direction or A takes the focus back down
                // to the row, so it is never stuck up here. Up stays, as from a game: an empty filter with
                // nothing to press leaves the focus here, unseen (QA 2026-12-05)
                InputAction.LEFT, InputAction.RIGHT, InputAction.DOWN, InputAction.CONFIRM, InputAction.BACK -> bringRowToFocus()
                InputAction.UP -> true
                else -> action.isMove
            }
            key == HomeKeys.EMPTY_ACTION || key == HomeKeys.EMPTY_SECONDARY -> when (action) {
                InputAction.UP -> true
                InputAction.RIGHT -> { if (key == HomeKeys.EMPTY_ACTION) focus.focus(HomeKeys.EMPTY_SECONDARY); true }
                InputAction.LEFT -> { focus.focus(HomeKeys.EMPTY_ACTION); true }
                InputAction.CONFIRM -> focus.activateFocused()
                InputAction.BACK -> true
                else -> action.isMove
            }
            key.startsWith("card:") -> {
                val at = spotlightCards.indexOfFirst { HomeKeys.card(it.key) == key }
                when (action) {
                    InputAction.LEFT -> spotlightCards.getOrNull(at - 1)?.let { focus.focus(HomeKeys.card(it.key)) }
                    InputAction.RIGHT -> {
                        val next = spotlightCards.getOrNull(at + 1)
                        if (next != null) focus.focus(HomeKeys.card(next.key)) else games.firstOrNull()?.let { focus.focus(HomeKeys.tile(it.id)) }
                    }
                    InputAction.CONFIRM -> focus.activateFocused()
                    // Selene: Y on a card is Move
                    InputAction.ALT -> if (!isRepeat) {
                        spotlightCards.getOrNull(at)?.let { RowMove.card(it.key, spotlightCards.map(SpotlightCard::key)) }?.let(::startMove)
                    }
                    InputAction.UP -> Unit
                    // Selene's CardShowcase: Down goes into the card's pictures
                    InputAction.DOWN -> spotlightCards.getOrNull(at)?.let { focus.focus(HomeKeys.pic(it, 0)) }
                    else -> Unit
                }
                true
            }
            key.startsWith("pic:") -> {
                val card = SpotlightCard.ofPictureKey(key)
                val index = key.substringAfterLast(':').toIntOrNull() ?: 0
                when (action) {
                    InputAction.LEFT, InputAction.RIGHT -> {
                        val next = index + if (action == InputAction.RIGHT) 1 else -1
                        if (card != null && next >= 0) focus.focus(HomeKeys.pic(card, next))
                        true
                    }
                    InputAction.UP, InputAction.BACK -> {
                        card?.let { focus.focus(HomeKeys.card(it.key)) }
                        true
                    }
                    InputAction.DOWN -> true
                    InputAction.CONFIRM -> focus.activateFocused()
                    else -> false
                }
            }
            key.startsWith("tile:") -> handleRowAction(
                action,
                key,
                games,
                HomeKeys::tile,
                focus,
                focusManager,
                controller,
                beforeFirst = spotlightCards.lastOrNull()?.let { card -> { focus.focus(HomeKeys.card(card.key)) } },
            ) {
                when (action) {
                    // the sources on top change with L1 / R1 only; Up stays
                    InputAction.UP -> true
                    InputAction.DOWN -> focus.focus(HomeKeys.PILL_PLAY)
                    InputAction.BACK -> true
                    else -> false
                }
            }
            key.startsWith("pill:") -> when (action) {
                InputAction.LEFT, InputAction.RIGHT -> {
                    val index = HomeKeys.PILLS.indexOf(key) + if (action == InputAction.RIGHT) 1 else -1
                    HomeKeys.PILLS.getOrNull(index)?.let(focus::focus)
                    true
                }
                InputAction.UP, InputAction.BACK -> focus.focusFirst(contentCandidates())
                InputAction.DOWN -> { focus.focus(HomeKeys.shot(0)); true }
                InputAction.CONFIRM -> focus.activateFocused()
                InputAction.INFO -> { selectedGame()?.let { controller.navigate(Destination.Details(it.id)) }; true }
                else -> action.isMove
            }
            key.startsWith("shot:") -> when (action) {
                InputAction.LEFT, InputAction.RIGHT -> {
                    val index = key.removePrefix("shot:").toInt() + if (action == InputAction.RIGHT) 1 else -1
                    if (index >= 0) focus.focus(HomeKeys.shot(index))
                    true
                }
                InputAction.UP, InputAction.BACK -> focus.focusFirst(contentCandidates())
                InputAction.CONFIRM -> focus.activateFocused()
                InputAction.INFO -> { selectedGame()?.let { controller.navigate(Destination.Details(it.id)) }; true }
                else -> action.isMove
            }
            else -> false
        }
    }

    HomeHints(controller, entry, focus, hasGames, emptyAction, menu, profileMenu, library, moving = rowMove != null)

    Box(Modifier.fillMaxSize()) {
        val motion = Lumen.motion
        Box(Modifier.fillMaxSize().panelBlurSource(dev.odinportal.lumen.home.ui.PANEL_SOURCE_SCREEN)) {
            SpotlightContent(controller, games, focus, selection, focusedTileIndex, spotlightCards, cardGames = everyGame, rowKey = filter.key, rowStep = filterStep, rowStart = rowStart, onRowStep = ::rowStep, movingKey = rowMove?.focusKey, onDrop = { endMove(drop = true) }) { card ->
                when (card) {
                    SpotlightCard.CAPTURES -> controller.navigate(Destination.Captures)
                    SpotlightCard.ACTIVITY -> controller.navigate(Destination.Activity)
                    SpotlightCard.SURPRISE -> controller.navigate(Destination.Surprise)
                    // Selene: the first time, the currency is asked before the Store opens
                    SpotlightCard.STORE -> {
                        val store = controller.deps.store
                        controller.navigate(if (store != null && store.chosenCountry == null) Destination.StoreCurrency else Destination.Store)
                    }
                    SpotlightCard.NEWS -> controller.navigate(Destination.News)
                }
            }
            if (!hasGames) {
                EmptySourceHero(
                    tab as? SourceTab ?: SourceTab.ALL,
                    emptyAction,
                    focus,
                    (tab as? SourceTab)?.source?.takeIf { it in installed }?.let(deps.sourceApps::packageName),
                    Modifier
                        .fillMaxSize()
                        .padding(
                            start = LumenSpacing.CONTENT_LEFT.su,
                            end = LumenSpacing.CONTENT_LEFT.su,
                            top = LumenSpacing.TOP_BAR_HEIGHT.su,
                            bottom = LumenSpacing.HINT_BAR_HEIGHT.su,
                        ),
                )
            }
        }
        Box(Modifier.lumenFocusable(focus, HomeKeys.HOLD))
        TopBar(
            // touch: a swipe across the top bar is L2 / R2 (one filter a swipe); the clock and battery do nothing
            modifier = Modifier.testTag(HOME_TOP_BAR_TAG).swipeSteps(horizontal = true, stepPx = Lumen.scale.px(FILTER_SWIPE_SU), fling = false, onStep = ::filterStep),
            center = {
                val stripShown = remember { Animatable(0f) }
                var lastStripTab by remember { mutableStateOf(tab.name) }
                // (keyed on the tab too: L1 / R1 right after L2 / R2 brings the sources back at once instead of waiting for
                // the filters to fade, user 2026-12-07)
                LaunchedEffect(filterFlash, tab.name) {
                    if (filterFlash == 0) return@LaunchedEffect
                    if (lastStripTab != tab.name) {
                        lastStripTab = tab.name
                        stripShown.snapTo(0f)
                        return@LaunchedEffect
                    }
                    stripShown.animateTo(1f, motion.fade(motion.fast))
                    kotlinx.coroutines.delay(FILTER_STRIP_HOLD_MILLIS)
                    stripShown.animateTo(0f, motion.fade(motion.exit))
                }
                Box(contentAlignment = Alignment.Center) {
                    Box(Modifier.graphicsLayer { alpha = 1f - stripShown.value }) {
                        SourceCarousel(
                            tabs = tabs,
                            selected = tab,
                            focus = focus,
                            logoPackage = { shown -> (shown as? SourceTab)?.source?.takeIf { it in installed }?.let(deps.sourceApps::packageName) },
                            // (only a tap picks here: A on a source goes back down to the row) the new row takes the focus
                            onPick = { switchTab(it, keepTopFocus = false) },
                            onFilterTap = { filterStep(1) },
                            filterLabel = filter.takeIf { it != HomeFilter.ALL }?.label,
                            logos = uiSettings.sourceLogos,
                        )
                    }
                    if (stripShown.value > 0f) {
                        HomeFilterTabs(filters, filterIndex, filterFlash, Modifier.graphicsLayer { alpha = stripShown.value }) { i ->
                            val now = currentFilterIndex()
                            if (i != now) changeFilter(filters[i], if (i > now) 1 else -1)
                        }
                    }
                }
            },
        )
        ProfileMenuOverlay(profileMenu)
        ControlCenterOverlay(menu)
    }
}

@Composable
private fun HomeHints(
    controller: ShellController,
    entry: BackStackEntry,
    focus: ScreenFocus,
    hasGames: Boolean,
    emptyAction: EmptyAction?,
    menu: ControlCenter,
    profileMenu: ProfileMenu,
    library: List<GameEntry>,
    moving: Boolean = false,
) {
    val key = focus.focusedKey
    val right = when {
        key == null || key == HomeKeys.HOLD || HomeKeys.isGame(key) ->
            if (hasGames) {
                val focusedId = key?.substringAfter(':')
                val running = focusedId != null && (focusedId == controller.runningGameId || controller.suspendedGames.any { it.gameId == focusedId })
                val install = !running && library.firstOrNull { it.id == focusedId }?.installState == InstallState.NOT_INSTALLED
                listOfNotNull(
                    // While running, Resume and Close game live on the focusable pills (press Up), so their hints are
                    // dropped here (user, 2026-12-08); Game options stays.
                    if (running) null else Hint(InputAction.INFO, "Details"),
                    Hint(InputAction.ALT, "Game options"),
                    if (running) null else Hint(InputAction.CONFIRM, if (library.firstOrNull { it.id == focusedId }?.hostOffline == true) PC_OFFLINE else if (install) "Install" else "Play"),
                )
            } else {
                emptyList()
            }
        key.startsWith("shot:") -> listOf(Hint(InputAction.CONFIRM, "View"))
        key.startsWith("pic:") -> listOf(Hint(InputAction.CONFIRM, "Open"))
        // Selene's card hints: "Y Move · A Open"
        key.startsWith("card:") -> listOf(Hint(InputAction.ALT, "Move"), Hint(InputAction.CONFIRM, "Open"))
        key.startsWith("tab:") -> listOf(Hint(InputAction.CONFIRM, "Browse"))
        key == HomeKeys.EMPTY_ACTION && emptyAction?.label != null -> listOf(Hint(InputAction.CONFIRM, emptyAction.label))
        key == HomeKeys.EMPTY_SECONDARY && emptyAction?.secondaryLabel != null ->
            listOf(Hint(InputAction.CONFIRM, emptyAction.secondaryLabel))
        else -> listOf(Hint(InputAction.CONFIRM, "Select"))
    }
    ScreenHints(
        controller,
        entry,
        when {
            menu.open -> menu.hints()
            profileMenu.open -> profileMenu.hints()
            // Selene's move hints: "A Drop · B Cancel"
            moving -> HintSet(left = emptyList(), right = listOf(Hint(InputAction.BACK, "Cancel"), Hint(InputAction.CONFIRM, "Drop")))
            else -> HintSet(
                left = listOf(
                    Hint(InputAction.OPTIONS, "Search", hold = "Hold: Surprise me"),
                    Hint(InputAction.MENU, "Menu", hold = "Hold: Settings"),
                ),
                right = right,
            )
        },
    )
}

/** Left/Right along a row of games; other actions go to [other]. A plays (resumes), X opens details (closes a running game), Y the game options. */
private fun handleRowAction(
    action: InputAction,
    key: String,
    games: List<GameView>,
    keyOf: (String) -> String,
    focus: ScreenFocus,
    focusManager: FocusManager,
    controller: ShellController,
    beforeFirst: (() -> Unit)? = null,
    other: () -> Boolean,
): Boolean {
    val index = games.indexOfFirst { keyOf(it.id) == key }
    val game = games.getOrNull(index)
    return when (action) {
        InputAction.LEFT, InputAction.RIGHT -> {
            val step = if (action == InputAction.RIGHT) 1 else -1
            val target = games.getOrNull(index + step)
            if (target == null && step < 0 && beforeFirst != null) {
                beforeFirst()
            } else if (target != null && !focus.focus(keyOf(target.id))) {
                focusManager.moveFocus(if (step > 0) FocusDirection.Right else FocusDirection.Left)
            }
            true
        }
        InputAction.CONFIRM -> focus.activateFocused()
        InputAction.INFO -> {
            when {
                game == null -> Unit
                controller.isRunning(game.entry) -> controller.closeGame(game.entry)
                else -> controller.navigate(Destination.Details(game.id))
            }
            true
        }
        InputAction.ALT -> {
            if (game != null) controller.navigate(Destination.GameOptions(game.id))
            true
        }
        else -> other()
    }
}

/** The setup steps offered by an empty source tab: a main one and an optional second one to its right. */
class EmptyAction(
    val title: String,
    val body: String,
    val label: String?,
    val run: (() -> Unit)?,
    val secondaryLabel: String? = null,
    val secondaryRun: (() -> Unit)? = null,
    /** Shown in place of the title and body when the source has a custom panel. */
    val panel: (@Composable (badge: @Composable () -> Unit, actions: @Composable () -> Unit) -> Unit)? = null,
    /** The Moonlight tab's PC card, when the panel shows one. */
    val pc: PcCardState? = null,
) {
    /** Two actions: both show as pills; one shows only in the bottom bar. */
    val hasSecondary: Boolean get() = secondaryLabel != null && secondaryRun != null
}

/** The library's folders as an empty tab needs them: each source's (null: none yet) and an ES-DE ROMs folder found. */
private class SourceFolders(val gameNative: String?, val droidDeck: String?, val roms: String?, val romsFound: String?)

/** What the system folder picker asks, said before it opens (it is the one step outside Lumen). */
internal const val PICKER_STEPS = "choose Use this folder, then Allow."

internal fun gameNativeExportStep(folder: String) =
    "In GameNative, open Settings > Interface > Frontend Sync and choose ${treeFolderLabel(folder)}."

/** DroidDeck 0.8.0: Frontend files is the unlabelled sync icon in the Games page header, its menu opens DroidDeck's own folder picker. */
internal fun droidDeckExportStep(folder: String) =
    "In DroidDeck's Games page, press the sync icon at the top right, then Sync all game files to folder, and pick ${treeFolderLabel(folder)}."

/**
 * A source that reads an export folder (GameNative, DroidDeck), empty.
 */
private fun exportSourceSetup(
    controller: ShellController,
    source: GameSource,
    folder: String?,
    appInstalled: Boolean,
    exportStep: (String) -> String,
    pickAnother: () -> Unit,
): EmptyAction {
    val title = "No ${source.label()} games yet"
    val pkg = controller.deps.sourceApps.packageName(source)?.takeIf { appInstalled }
    if (folder == null) return EmptyAction(title, "", "Set up", openGameSources(controller))
    return if (pkg != null) {
        EmptyAction(
            title,
            exportStep(folder),
            "Open ${source.label()}",
            { controller.openApp(pkg, source.label()) },
            secondaryLabel = "Choose another folder",
            secondaryRun = pickAnother,
        )
    } else {
        EmptyAction(title, exportStep(folder), "Choose another folder", pickAnother)
    }
}

/**
 * The empty Moonlight tab: Lumen adds the PC's games itself. No PC yet: the PC found on the network (A signs in to it)
 * or, none found yet, PC streaming (searching, or an address). A PC set up with no games yet: what it is doing (adding
 * games, offline, an error) and Sync now.
 */
internal fun moonlightSetup(controller: ShellController, pc: PcHostState, found: List<FoundHost>): EmptyAction {
    val openPcStreaming = { controller.navigate(Destination.PcStreaming) }
    val host = pc.host
    if (host == null) {
        val first = found.firstOrNull()
        if (first == null) {
            return pcHeroAction(
                "Play your PC games here", "Lumen finds your PC running Sunshine or Apollo and adds its games.",
                "Set up", openPcStreaming, card = PcCardState(null, "Sunshine or Apollo", lit = false),
            )
        }
        return pcHeroAction(
            "Found ${first.name}", "Sign in with its Sunshine or Apollo login.",
            "Sign in", { controller.navigate(Destination.PcStreamingLogin(first.address.text, first.name)) },
            secondaryLabel = if (found.size > 1) "Other PC" else "Enter address",
            secondaryRun = if (found.size > 1) openPcStreaming else { { controller.navigate(Destination.PcStreamingLogin(null, null)) } },
            card = PcCardState(first.name, first.address.text, lit = true),
        )
    }
    val syncNow = { controller.deps.pcHosts.syncNow() }
    return when {
        pc.syncing -> pcHeroAction(
            "Adding games from ${host.name}", "", "PC streaming", openPcStreaming,
            card = PcCardState(host.name, "Syncing…", lit = true, accent = true),
        )
        pc.reachable == false -> pcHeroAction(
            "${host.name} is offline", "Turn it on, then sync.", "Sync now", syncNow,
            secondaryLabel = "PC streaming", secondaryRun = openPcStreaming,
            card = PcCardState(host.name, PC_OFFLINE, lit = false, warning = true),
        )
        pc.error != null -> pcHeroAction(
            "No games from ${host.name}", pc.error.orEmpty(), "Sync now", syncNow,
            secondaryLabel = "PC streaming", secondaryRun = openPcStreaming,
            card = PcCardState(host.name, host.address, lit = true, warning = true),
        )
        else -> pcHeroAction(
            "No games on ${host.name} yet",
            "Add apps in Sunshine or Apollo, then sync.",
            "Sync now", syncNow,
            secondaryLabel = "PC streaming", secondaryRun = openPcStreaming,
            card = PcCardState(host.name, host.address, lit = true),
        )
    }
}

/** What the PC card beside the Moonlight tab's words shows. */
class PcCardState(val name: String?, val detail: String, val lit: Boolean, val accent: Boolean = false, val warning: Boolean = false)

private fun pcHeroAction(
    title: String,
    body: String,
    label: String,
    run: () -> Unit,
    secondaryLabel: String? = null,
    secondaryRun: (() -> Unit)? = null,
    card: PcCardState,
): EmptyAction = EmptyAction(
    title,
    body,
    label,
    run,
    secondaryLabel = secondaryLabel,
    secondaryRun = secondaryRun,
    pc = card,
    panel = { _, actions ->
        val colors = Lumen.colors
        val type = Lumen.typography
        HeroWithCard(
            card = { sizeSu ->
                val tone = when {
                    card.warning -> colors.warning
                    card.accent -> colors.accentInk
                    else -> colors.ink60
                }
                PcHeroCard(sizeSu, card.name, card.detail, tone, card.lit)
            },
            badge = null, // no Moonlight logo above the words (user, 2026-12-06)
            title = title,
            lines = { if (body.isNotEmpty()) LText(body, type.bodyLarge, maxLines = 2, color = colors.ink70) },
            status = null,
            actions = actions,
            hasActions = secondaryLabel != null && secondaryRun != null,
        )
    },
)

/** The one way to set up the library's folders: the Game sources screen. */
private fun openGameSources(controller: ShellController): () -> Unit = { controller.navigate(Destination.GameSources) }

private fun emptySourceAction(
    tab: SourceTab,
    controller: ShellController,
    installed: Set<GameSource>,
    folders: SourceFolders,
    pc: PcHostState,
    pcFound: List<FoundHost>,
): EmptyAction? {
    return when (tab) {
        SourceTab.ALL -> EmptyAction("No games yet", "", null, null)
        SourceTab.ANDROID -> EmptyAction("No Android games yet", "", null, null)
        SourceTab.GAMENATIVE -> exportSourceSetup(
            controller, GameSource.GAMENATIVE, folders.gameNative, GameSource.GAMENATIVE in installed,
            ::gameNativeExportStep, controller::pickGameNativeFolder,
        )
        SourceTab.DROIDDECK -> exportSourceSetup(
            controller, GameSource.DROIDDECK, folders.droidDeck, GameSource.DROIDDECK in installed,
            ::droidDeckExportStep, controller::pickDroidDeckFolder,
        )
        SourceTab.MOONLIGHT -> moonlightSetup(controller, pc, pcFound)
        SourceTab.EMULATION -> when {
            folders.roms != null -> EmptyAction(
                "No emulator games yet",
                "Put games in a folder per system in ${treeFolderLabel(folders.roms)} (nes, snes, gba, psx, psp...).",
                "Choose another folder",
                controller::pickRomsFolder,
            )
            folders.romsFound != null -> EmptyAction(
                "No emulator games yet",
                "Found ${treeFolderLabel(folders.romsFound)} on this device: $PICKER_STEPS",
                "Use ROMs folder",
                controller::pickRomsFolder,
            )
            else -> EmptyAction("No emulator games yet", "", "Set up", openGameSources(controller))
        }
    }
}

/** The selected game id, retained across trips to details. */
typealias Selection = MutableState<String?>

/** What an empty filter says (the tab has games, none of them this filter's). */
private fun filterEmptyAction(filter: RowFilter): EmptyAction = when (filter) {
    is CollectionFilter -> EmptyAction("Nothing in ${filter.label} yet", "Press Y on a game and choose Add to collection.", null, null)
    is SystemFilter -> EmptyAction("No ${filter.label} games here", "", null, null)
    HomeFilter.FAVOURITES -> EmptyAction("No favourites yet", "Press Y on a game and turn Favourite on.", null, null)
    HomeFilter.RECENT -> EmptyAction("Nothing played yet", "", null, null)
    HomeFilter.INSTALLED -> EmptyAction("Nothing installed here", "", null, null)
    HomeFilter.UNPLAYED -> EmptyAction("You've played them all", "", null, null)
    HomeFilter.ALL -> EmptyAction("No games yet", "", null, null)
}

/**
 * Selene's filter tabs (`RenderFilterTabs`): the five filters and the player's collections as Lumen's tabs (the chosen one
 * underlined, popping in at 0.86 → 1 over 200 ms), without Selene's L2 / R2 glyphs (user, 2026-12-05). They take the top
 * bar's middle for a moment when L2 / R2 changes the filter. With many collections only [MAX_FILTER_TABS] show, around
 * the chosen one (Selene's `visibletabs`).
 */
@Composable
private fun HomeFilterTabs(filters: List<RowFilter>, selected: Int, flash: Int, modifier: Modifier, onTap: (Int) -> Unit) {
    val shown = filterTabWindow(filters.size, selected)
    Row(modifier.testTag(HOME_FILTER_STRIP_TAG), verticalAlignment = Alignment.CenterVertically) {
        LumenTabs(filters.subList(shown.first, shown.last + 1).map { it.label }, selected - shown.first, flash = flash) { i -> onTap(i + shown.first) }
    }
}

/** The filters the strip shows: all of them up to [max], else [max] in a row with [selected] as near the middle as fits. */
internal fun filterTabWindow(count: Int, selected: Int, max: Int = MAX_FILTER_TABS): IntRange {
    if (count <= max) return 0 until count
    val start = (selected - max / 2).coerceIn(0, count - max)
    return start until start + max
}

private const val MAX_FILTER_TABS = 7

internal const val HOME_FILTER_STRIP_TAG = "home:filters"

private const val FILTER_STRIP_HOLD_MILLIS = 1_400L

/** How far a swipe across the top bar goes for one filter. */
private const val FILTER_SWIPE_SU = 160f

internal const val HOME_TOP_BAR_TAG = "home:topBar"

/**
 * How many frames a new row gets to compose its first game before focus falls back to the sources: about half a second
 * at 120 Hz. Ten frames was too short on the device for Collection's covers (focus fell back to the hidden sources).
 */
private const val CONTENT_FOCUS_FRAMES = 60

/** How long Game options' Move waits for the game to be focused in the All row before it gives up. */
private const val MOVE_FOCUS_WAIT_MILLIS = 2_000L

private fun gamePinsNow(deps: dev.odinportal.lumen.home.shell.ShellDependencies): List<String> = deps.preferences.gamePins.value

private fun cardOrderNow(deps: dev.odinportal.lumen.home.shell.ShellDependencies): List<String> = deps.preferences.cardOrder.value

/** [games] for the home: without those not installed when [hideNotInstalled] (Settings > Games). */
internal fun homeLibrary(games: List<GameEntry>, hideNotInstalled: Boolean): List<GameEntry> =
    if (hideNotInstalled) games.filter { it.installState != InstallState.NOT_INSTALLED } else games

/**
 * [offHome] with the other copies of those games: a game in several sources is one tile in All, and left off the home its
 * other copy no longer takes its place there.
 */
internal fun offHomeWithCopies(offHome: Collection<String>, games: List<GameEntry>): Set<String> {
    if (offHome.isEmpty()) return emptySet()
    val off = offHome.toSet()
    val ids = HashSet(off)
    for (group in GameCopies.groups(games)) {
        if (group.any { it.id in off }) group.mapTo(ids) { it.id }
    }
    return ids
}

/**
 * Whether [id] is in the home's row: a game left off the home (Game options > Show on home) is out of the All tab, but stays
 * in its own source tab and platform, in collections, and in Search.
 */
internal fun onHome(id: String, tab: HomeTab, filter: RowFilter, offHome: Set<String>): Boolean =
    tab != SourceTab.ALL || filter is CollectionFilter || id !in offHome

/**
 * [shown] in the order the player set ([saved], tab names; Settings > Home > Tab order). A tab not in [saved] (a new platform, a
 * source just installed) goes after the tab it follows as shipped.
 */
fun orderedTabs(shown: List<HomeTab>, saved: List<String>): List<HomeTab> {
    if (saved.isEmpty()) return shown
    val result = saved.distinct().mapNotNull { name -> shown.firstOrNull { it.name == name } }.toMutableList()
    shown.forEachIndexed { i, tab ->
        if (result.any { it.name == tab.name }) return@forEachIndexed
        val after = shown.subList(0, i).lastOrNull { prev -> result.any { it.name == prev.name } }
        result.add(if (after == null) 0 else result.indexOfFirst { it.name == after.name } + 1, tab)
    }
    return result
}
