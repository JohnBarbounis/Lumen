package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.ui.label
import dev.odinportal.lumen.core.library.PcRunners
import dev.odinportal.lumen.home.shell.LocalInputDispatch
import dev.odinportal.lumen.home.shell.swipeSteps
import dev.odinportal.lumen.home.shell.tapToFocus
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.onSizeChanged
import dev.odinportal.lumen.home.ui.rememberEdgeFades
import dev.odinportal.lumen.home.ui.scrollShare
import dev.odinportal.lumen.home.ui.thinScrollbar
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.layout.ContentScale
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.roundToInt
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import dev.odinportal.lumen.home.ui.GlideLook
import dev.odinportal.lumen.home.ui.glideHost
import dev.odinportal.lumen.home.ui.glideTarget
import dev.odinportal.lumen.home.ui.rememberGlideHighlight
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.library.GameCopies
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.home.ui.LumenIconImage
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.ui.StatRow
import dev.odinportal.lumen.home.ui.Stat
import dev.odinportal.lumen.home.ui.SeleneTile
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.home.ui.ArtImage
import androidx.compose.ui.graphics.StrokeJoin
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.library.Integrations
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.ShellDialog
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.byName
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.PlayGlyph

private class GameOption(
    val label: String,
    val sub: String?,
    val icon: LumenIcon,
    val toggle: Boolean? = null,
    /** Opens another screen: Selene's chevron at the right. */
    val opens: Boolean = false,
    /** Removes something (Selene's Warn rows): the icon in quiet ink instead of the accent; it asks first. */
    val warn: Boolean = false,
    val run: () -> Unit,
)

/** Selene's game options levels (`GameOptionsScreen.Level`): the main list, and the lists its rows open. */
internal enum class OptionLevel(val title: String) {
    MAIN("Game options"),
    ARTWORK("Artwork"),
    METADATA("Metadata source"),
    EMULATOR("Play with"),
    RUNNER("Play with"),
    SOURCES("Play on"),
    COLLECTIONS("Collections and platform"),
    PLATFORM("Platform"),
    PLATFORM_ICON("Icon"),
}

/**
 * Selene's crumbs above the title (`GameOptionsScreen.Show`): "GAME OPTIONS" on the main list; deeper, the game's name
 * and the levels walked through to this one, joined by " › ", in capitals.
 */
internal fun optionCrumbs(gameTitle: String, levels: List<OptionLevel>): String =
    if (levels.size <= 1) OptionLevel.MAIN.title.uppercase()
    else (listOf(gameTitle) + levels.drop(1).dropLast(1).map { it.title }).joinToString("  ›  ").uppercase()

/** The title: the game's name on the main list, else the level's own title. */
internal fun optionTitle(gameTitle: String, levels: List<OptionLevel>): String =
    if (levels.size <= 1) gameTitle else levels.last().title

/**
 * Selene's game options (`GameOptionsScreen`, Y from a game on the home): its cover with the play time on the left, the
 * crumbs and the game's name over the options as glass rows on the right, over its art. Up/Down picks a row, A runs it
 * (a switch flips in place, a row with a chevron opens its level), B steps back a level, then leaves.
 */
@Composable
fun GameOptionsScreen(controller: ShellController, entry: BackStackEntry, gameId: String, playWith: Boolean = false, playOn: Boolean = false) {
    val deps = controller.deps
    val games by deps.library.games.collectAsStateWithLifecycle()
    val hidden by deps.libraryActions.hiddenGames.collectAsStateWithLifecycle()
    val game = games.firstOrNull { it.id == gameId } ?: hidden.firstOrNull { it.id == gameId }
    val emulatorChoices by deps.libraryActions.emulatorChoices.collectAsStateWithLifecycle()
    val offHome by deps.preferences.offHomeGames.collectAsStateWithLifecycle()
    val userArt by deps.metadata.userArt.collectAsStateWithLifecycle()

    LaunchedEffect(game == null) {
        if (game == null && controller.navigator.current == entry) controller.navigator.back()
    }
    if (game == null) return

    val collections by controller.collections.all.collectAsStateWithLifecycle()
    val platforms by controller.platforms.all.collectAsStateWithLifecycle()
    // kept while New collection's name is typed (back from it lands on the collections again)
    val levels = androidx.compose.runtime.saveable.rememberSaveable(
        saver = androidx.compose.runtime.saveable.listSaver(
            save = { list -> list.map { it.name } },
            restore = { names -> mutableStateListOf(*names.map(OptionLevel::valueOf).toTypedArray()) },
        ),
    ) {
        when {
            playOn -> mutableStateListOf(OptionLevel.MAIN, OptionLevel.SOURCES)
            playWith && game.source == GameSource.EMULATION -> mutableStateListOf(OptionLevel.MAIN, OptionLevel.EMULATOR)
            else -> mutableStateListOf(OptionLevel.MAIN)
        }
    }
    // each level keeps its own row, as Selene's Level.Index does (back from a level lands on the row that opened it)
    val indices = remember { mutableStateMapOf<OptionLevel, Int>() }
    val level = levels.last()
    val options = when (level) {
        OptionLevel.MAIN -> GameCopies.copiesOf(game, games).let { copies ->
            gameOptions(controller, game, emulatorChoices.games[game.id], copies.any { it.id in offHome }, copies.size) { levels.add(it) }
        }
        OptionLevel.ARTWORK -> artworkOptions(controller, game, userArt[game.id].orEmpty())
        OptionLevel.METADATA -> metadataOptions(controller, game)
        OptionLevel.EMULATOR -> emulatorOptions(controller, game, emulatorChoices.games[game.id])
        OptionLevel.RUNNER -> emulatorChoices.runners.let { runnerOptions(controller, game, games) }
        OptionLevel.SOURCES -> sourceOptions(controller, game, games)
        OptionLevel.COLLECTIONS -> collectionOptions(controller, game, collections) + platformOptions(controller, game, platforms) { levels.add(it) }
        OptionLevel.PLATFORM -> platformOptions(controller, game, platforms) { levels.add(it) }
        OptionLevel.PLATFORM_ICON -> platformIconOptions(controller, game, platforms)
    }
    val index = (indices[level] ?: 0).coerceIn(0, options.lastIndex)

    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.UP, InputAction.DOWN -> {
                val next = (index + if (action == InputAction.DOWN) 1 else -1).coerceIn(0, options.lastIndex)
                if (next != index) {
                    indices[level] = next
                    controller.sounds.play(UiSound.MOVE)
                }
                true
            }
            InputAction.BACK -> if (levels.size > 1) {
                controller.sounds.play(UiSound.BACK)
                levels.removeAt(levels.lastIndex)
                true
            } else {
                false
            }
            InputAction.CONFIRM -> {
                // Selene: a switch flips with the Key sound, anything else confirms
                controller.sounds.play(if (options[index].toggle != null) UiSound.KEY else UiSound.CONFIRM)
                options[index].run()
                true
            }
            else -> action.isMove
        }
    }
    ScreenHints(
        controller,
        entry,
        HintSet(left = listOf(Hint(InputAction.BACK, "Back")), right = listOf(Hint(InputAction.CONFIRM, "Select"))),
    )

    val colors = Lumen.colors
    val type = Lumen.typography
    val metadata by deps.metadata.all.collectAsStateWithLifecycle()
    val view = GameView(game, metadata[game.id])
    // Selene's original game options: the cover on the left, the options as glass rows on the right, over the game's art
    Box(Modifier.fillMaxSize()) {
        val hero = view.heroArt
        if (hero != null) ArtImage(hero, Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f })
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to colors.scrimAt(0.95f), 0.55f to colors.scrimAt(0.8f), 1f to colors.scrimAt(0.55f))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to colors.scrimAt(0.85f))))
        // Selene's 1240-su frame and 300-su cover, narrowed on a 4:3 or near-square panel so both stay on screen
        val scale = Lumen.scale
        val cover = scale.byWidth(COVER_NARROW_SU, COVER_SU)
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 90.su, bottom = 110.su)
                .width(minOf(FRAME_SU, scale.viewWidthSu - 2 * scale.byWidth(FRAME_MARGIN_NARROW_SU, FRAME_MARGIN_SU)).su)
                .fillMaxHeight(),
        ) {
            // the cover and its figures centred down the side, level with the list (user 2026-12-07)
            Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.Center) { Rising(delayMillis = 0, fromSu = 14f, millis = 300) {
                Column(Modifier.width(cover.su)) {
                    SeleneTile(cover, cover * 1.5f, 18f, focused = false) {
                        dev.odinportal.lumen.home.ui.ArtOrGeneratedCover(view, view.coverArt ?: view.tileArt, Modifier.fillMaxSize(), 600, 900)
                    }
                    StatRow(
                        listOf(
                            Stat("Playtime", formatPlaytime(game.totalPlayMillis)),
                            Stat("Last played", formatLastPlayed(game.lastPlayedAtMillis)),
                        ),
                        Modifier.align(Alignment.CenterHorizontally).padding(top = 22.su),
                        stackWhenNarrow = true,
                    )
                }
            } }
            Column(Modifier.padding(start = scale.byWidth(COVER_GAP_NARROW_SU, COVER_GAP_SU).su).weight(1f)) {
                // each level comes in as Selene's Show(true): the title rises, then the rows one after another
                key(levels.size, level) {
                    Rising(delayMillis = 0, fromSu = 10f, millis = 240) {
                        Column {
                            LText(
                                optionCrumbs(game.title, levels),
                                type.captionStrong,
                                Modifier.padding(start = 8.su, bottom = 4.su).testTag(GAME_OPTIONS_CRUMBS_TAG),
                                color = colors.inkAt(0.5f),
                            )
                            val logo = view.logoArt.takeIf { levels.size <= 1 }
                            val title = @Composable {
                                LText(optionTitle(game.title, levels), type.screenTitle, Modifier.padding(start = 6.su, bottom = 20.su), maxLines = 1)
                            }
                            if (logo != null) {
                                // on the main list the game's own logo, its slot kept so the rows don't move when it loads
                                dev.odinportal.lumen.home.ui.GameLogo(
                                    logo,
                                    Modifier.padding(start = 6.su, bottom = 18.su).height(LOGO_HEIGHT_SU.su).width(LOGO_WIDTH_SU.su),
                                    fallback = title,
                                )
                            } else {
                                title()
                            }
                        }
                    }
                }
                // the list takes the height down to the hint bar (Selene's 680 left a few su short on the device, so seven rows
                // that fit scrolled, the first half under the title: QA 2026-12-05) and scrolls a whole row at a time to keep
                // the chosen row in view, never leaving a row cut off at its top
                // touch: a tap focuses a row (the next tap is A), a drag steps the focus as Up / Down
                val dispatch = LocalInputDispatch.current
                val scroll = rememberScrollState()
                // each row's top and bottom in the list (px), and the room added after the last row so a scroll can end on a row's top
                val spans = remember(levels.size, level) { HashMap<Int, IntRange>() }
                var tail by remember(levels.size, level) { mutableIntStateOf(0) }
                LaunchedEffect(levels.size, level, index) {
                    withFrameNanos { }
                    val ranges = options.indices.map { spans[it] ?: return@LaunchedEffect }
                    val target = optionScrollTarget(ranges, index, scroll.value, scroll.viewportSize)
                    if (target > scroll.maxValue) {
                        tail += target - scroll.maxValue
                        withFrameNanos { }
                    }
                    scroll.animateScrollTo(target.coerceAtMost(scroll.maxValue))
                }
                // the PS5's focus: one outline gliding from row to row (drawn outside the scroll's clip)
                val focusGlide = rememberGlideHighlight()
                // more options below or above: the list fades there, giving way for the focused row, and a thin scrollbar
                // shows where it is (user, 2026-12-07)
                val fadePx = Lumen.scale.px(OPTIONS_FADE_SU)
                val fades = rememberEdgeFades(focusGlide, fadePx) { scroll.value }
                Column(
                    Modifier.weight(1f, fill = false).testTag(GAME_OPTIONS_LIST_TAG)
                        .swipeSteps(horizontal = false, stepPx = Lumen.scale.px(OPTION_STEP_SU)) { dispatch(if (it > 0) InputAction.DOWN else InputAction.UP) }
                        // the track ends at the last row's foot, not at the room left after it (user 2026-12-07)
                        .thinScrollbar(contentEndPx = { spans[options.lastIndex]?.let { (it.last + 1 - scroll.value).toFloat() } }) { scrollShare(scroll) }
                        .onSizeChanged { fades.heightPx = it.height.toFloat() }
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            val bottomStart = size.height - fadePx + fades.bottom.value
                            if (scroll.canScrollForward && bottomStart < size.height) {
                                drawRect(Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = bottomStart, endY = size.height), blendMode = BlendMode.DstIn)
                            }
                            val topEnd = fadePx - fades.top.value
                            if (scroll.canScrollBackward && topEnd > 0f) {
                                drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = 0f, endY = topEnd), blendMode = BlendMode.DstIn)
                            }
                        }
                        .glideHost(focusGlide)
                        .verticalScroll(scroll, enabled = false),
                    verticalArrangement = Arrangement.spacedBy(8.su),
                ) {
                    key(levels.size, level) {
                        options.forEachIndexed { i, option ->
                            val glideKey = "${levels.size}:$level:$i"
                            Box(
                                Modifier
                                    .onPlaced { spans[i] = it.positionInParent().y.roundToInt().let { top -> top until top + it.size.height } }
                                    .testTag("$GAME_OPTION_TAG:$i")
                                    .tapToFocus(i == index, onFocus = { indices[level] = i }),
                            ) {
                                if (i < OPTIONS_RISING_ROWS) {
                                    // the outline reports from inside the rise, live, and fades in with the row: never there
                                    // before the row is (user, 2026-12-07)
                                    val rise = remember { Animatable(0f) }
                                    val look = remember(rise) { GlideLook(live = true, alpha = { rise.value }) }
                                    Rising(delayMillis = 30 + i * 35, fromSu = 12f, millis = 260, progress = rise) {
                                        Box(Modifier.glideTarget(focusGlide, glideKey, i == index, look)) { OptionRow(option, focused = i == index) }
                                    }
                                } else {
                                    Box(Modifier.glideTarget(focusGlide, glideKey, i == index)) { OptionRow(option, focused = i == index) }
                                }
                            }
                        }
                        if (tail > 0) Spacer(Modifier.height(with(LocalDensity.current) { tail.toDp() }))
                    }
                }
            }
        }
    }
}

/**
 * Where the options list scrolls to (px) to show row [index] whole, from [current], given each row's span in the list and
 * the list's [viewport] height. Up puts the row at the top; Down goes as little as it can past whole rows, so the top row
 * is never cut off (the target can pass the end of the rows: the list adds room after them).
 */
internal fun optionScrollTarget(rows: List<IntRange>, index: Int, current: Int, viewport: Int): Int {
    val row = rows[index]
    return when {
        row.first < current -> row.first
        row.last + 1 > current + viewport -> {
            val least = row.last + 1 - viewport
            rows.firstOrNull { it.first >= least && it.first <= row.first }?.first ?: least
        }
        else -> current
    }.coerceAtLeast(0)
}

internal const val GAME_OPTIONS_CRUMBS_TAG = "gameoptions:crumbs"
internal const val GAME_OPTION_TAG = "gameoption"
internal const val GAME_OPTIONS_LIST_TAG = "gameoptions:list"

/** A drag this long steps one row. */
private const val OPTION_STEP_SU = 80f

/** Selene rises the first ten rows of a level (`Ui.Rise` for i < 10). */
private const val OPTIONS_RISING_ROWS = 10

/** The installed emulators that can play [game] (a ROM), best first; empty for any other game. */
private fun emulatorsFor(controller: ShellController, game: GameEntry): List<String> {
    if (game.source != GameSource.EMULATION) return emptyList()
    val system = game.launchExtras[Emulation.EXTRA_SYSTEM] ?: return emptyList()
    return controller.deps.libraryActions.installedEmulators(system, Emulation.fileNameOf(game.launchExtras[Emulation.EXTRA_DOCUMENT_ID]))
}

private fun gameOptions(controller: ShellController, game: GameEntry, emulatorChoice: String?, offHome: Boolean, copies: Int, open: (OptionLevel) -> Unit): List<GameOption> = buildList {
    val back = { if (controller.navigator.current.destination is Destination.GameOptions) controller.navigator.back() }
    if (controller.isRunning(game)) {
        add(GameOption("Resume", null, LumenIcon.PLAY) { back(); controller.launch(game, askSource = false) })
        add(GameOption("Close game", "Unsaved progress is lost.", LumenIcon.CLOSE) { back(); controller.closeGame(game) })
    } else if (game.installState == InstallState.NOT_INSTALLED) {
        add(GameOption("Install", "Opens ${game.source.label()} to install it.", LumenIcon.INSTALL) { back(); controller.launch(game, askSource = false) })
    } else {
        add(GameOption("Play", null, LumenIcon.PLAY) { back(); controller.launch(game, askSource = false) })
    }
    // PULSE owns CPU, GPU and fan on the device (Lumen only observes it): per-game performance is set there
    if (controller.deps.systemActions.hasApp(Integrations.PULSE_PACKAGE)) {
        add(GameOption("Performance in PULSE", "CPU, GPU and fan profile for this game.", LumenIcon.PERFORMANCE) {
            back()
            controller.openPulse()
        })
    }
    if (achievementAppIdOf(game.id, controller.deps.metadata.all.value[game.id]) != null) {
        add(GameOption("Achievements", null, LumenIcon.ACHIEVEMENTS, opens = true) {
            controller.navigate(Destination.Achievements(game.id))
        })
    }
    // a ROM with more than one emulator installed for its system: which one plays it
    val emulators = emulatorsFor(controller, game)
    if (emulators.size > 1) {
        val current = emulatorChoice?.takeIf { it in emulators }?.let { Emulation.emulatorLabel(it, emulators) } ?: SYSTEM_DEFAULT
        add(GameOption("Play with…", current, LumenIcon.EMULATION, opens = true) { open(OptionLevel.EMULATOR) })
    }
    // a PC game pinned from Winlator or GameHub: which runner Play starts it in (issue 18)
    val runnerCopies = GameCopies.copiesOf(game, controller.deps.library.games.value).filter { PcRunners.runnerOf(it) != null }
    if (runnerCopies.isNotEmpty()) {
        val current = controller.runnerCopy(game)?.let(PcRunners::runnerOf)?.let(PcRunners::name) ?: ASK_EACH_TIME
        add(GameOption("Play with…", current, LumenIcon.PLAY, opens = true) { open(OptionLevel.RUNNER) })
    }
    // a game in more than one source: which one starts it
    if (copies > 1) add(GameOption("Play on…", null, LumenIcon.PLAY, opens = true) { open(OptionLevel.SOURCES) })
    add(GameOption("Favourite", null, LumenIcon.FAVOURITE, toggle = game.isFavourite) {
        controller.setFavourite(game, !game.isFavourite, sound = null)
    })
    // collections, and the player's own platforms ("PS4" for the recomps: a tab of its own on the home), on one level so the
    // list keeps the rows it was laid out for (an eleventh was cut on 720p and 4:3 screens)
    val platform = controller.platforms.all.value.firstOrNull { it.holds(game.id) }
    add(GameOption("Add to collection", platform?.let { "Platform: ${it.name}" }, LumenIcon.COLLECTION, opens = true) { open(OptionLevel.COLLECTIONS) })
    // Selene's "Move": only in Spotlight's last-played order, where the player's own order applies
    if (!game.isHidden && controller.canMoveGamesOnHome()) {
        add(GameOption("Move", "Change its place on Spotlight.", LumenIcon.SORT) { controller.moveGameOnHome(game.id) })
    }
    add(GameOption("Rename", null, LumenIcon.EDIT, opens = true) { controller.navigate(Destination.GameName(game.id)) })
    add(GameOption("Hidden", "Hidden games and apps stay out of your lists.", LumenIcon.HIDDEN, toggle = game.isHidden) {
        controller.setHidden(game, !game.isHidden, sound = null)
    })
    if (game.id in controller.deps.preferences.pinnedApps.value) {
        // an app pinned from Apps: on the home only for that, so it comes off it here too
        add(GameOption(UNPIN_FROM_HOME, null, LumenIcon.HOME) { back(); controller.unpinAppFromHome(game.id, game.title, game.packageName) })
    } else if (!game.isHidden) {
        add(GameOption("Show on home", "Off: out of All, still in its own tab.", LumenIcon.HOME, toggle = !offHome) {
            controller.setShownOnHome(game, offHome)
        })
    }
    // Selene's Metadata source level; Lumen can fetch a game's art and screenshots again (with media downloads on)
    if (controller.deps.mediaStorage.downloads.value?.allowed == true) {
        add(GameOption("Metadata source", null, LumenIcon.REFRESH, opens = true) { open(OptionLevel.METADATA) })
    }
    add(GameOption("Artwork", null, LumenIcon.COLLECTION, opens = true) { open(OptionLevel.ARTWORK) })
    // Selene's last two rows, each asking first. Remove takes any game out of the lists (a rescan doesn't bring it back;
    // Settings > Hidden games does); Android's own games uninstall through Android.
    add(GameOption("Remove from library", null, LumenIcon.CLOSE, warn = true) { askRemove(controller, game) })
    if (canUninstall(controller, game)) {
        add(GameOption("Uninstall", null, LumenIcon.DELETE, warn = true) { askUninstall(controller, game) })
    }
}

/** Selene's `MetadataLevel`, as far as Lumen goes: fetch this game's screenshots (and art) again. */
private fun metadataOptions(controller: ShellController, game: GameEntry): List<GameOption> = listOf(
    GameOption("Refresh screenshots", "Fetch this game's screenshots again.", LumenIcon.REFRESH) {
        controller.deps.metadata.requestIngest(listOf(game.id), force = true)
        controller.showNotice(game.title, "Getting new screenshots", dev.odinportal.lumen.home.shell.NoticeKind.INFO, art = controller.tileArtOf(game))
    },
    // Selene's Next square art: the next of SteamGridDB's square pictures for the tile
    GameOption("Next square art", "Show another of SteamGridDB's square pictures on its tile.", LumenIcon.REFRESH) {
        controller.deps.metadata.nextSquareArt(game.id)
        controller.showNotice(game.title, "Getting new square art", dev.odinportal.lumen.home.shell.NoticeKind.INFO, art = controller.tileArtOf(game))
    },
)

internal const val SYSTEM_DEFAULT = "System default"
internal const val PIN_TO_HOME = "Pin to home"
internal const val UNPIN_FROM_HOME = "Unpin from home"
internal const val ASK_EACH_TIME = "Ask each time"

/** Play with for a PC game: Ask each time, then each runner it's pinned from; the one chosen is switched on. */
private fun runnerOptions(controller: ShellController, game: GameEntry, library: List<GameEntry>): List<GameOption> {
    val chosen = controller.runnerCopy(game)?.let(PcRunners::runnerOf)
    val runners = GameCopies.copiesOf(game, library).mapNotNull(PcRunners::runnerOf)
    return listOf(
        GameOption(ASK_EACH_TIME, null, LumenIcon.PLAY, toggle = chosen == null) {
            if (chosen != null) controller.setGameRunner(game, null)
        },
    ) + runners.map { pkg ->
        GameOption(PcRunners.name(pkg).orEmpty(), null, LumenIcon.PLAY, toggle = chosen == pkg) {
            if (chosen != pkg) controller.setGameRunner(game, pkg)
        }
    }
}

/**
 * Play with: the system's default, then each installed emulator; the one chosen is switched on. With one chosen, Use for
 * all makes it the system's default (Settings > Emulators) and this game follows it.
 */
private fun emulatorOptions(controller: ShellController, game: GameEntry, emulatorChoice: String?): List<GameOption> {
    val emulators = emulatorsFor(controller, game)
    val chosen = emulatorChoice?.takeIf { it in emulators }
    val systemName = game.launchExtras[Emulation.EXTRA_SYSTEM]?.let(Emulation::system)?.name
    val forAll = if (chosen != null && systemName != null) {
        listOf(GameOption("Use for all $systemName games", Emulation.emulatorLabel(chosen, emulators), LumenIcon.EMULATION) {
            controller.useGameEmulatorForSystem(game, chosen)
        })
    } else {
        emptyList()
    }
    return listOf(
        GameOption(SYSTEM_DEFAULT, null, LumenIcon.EMULATION, toggle = chosen == null) {
            if (chosen != null) controller.setGameEmulator(game, null)
        },
    ) + emulators.map { pkg ->
        GameOption(Emulation.emulatorLabel(pkg, emulators), null, LumenIcon.EMULATION, toggle = chosen == pkg) {
            if (chosen != pkg) controller.setGameEmulator(game, pkg)
        }
    } + forAll
}
/** A checklist of the player's collections (A puts the game in or takes it out), then New collection. */
private fun collectionOptions(controller: ShellController, game: GameEntry, collections: List<dev.odinportal.lumen.home.shell.GameCollection>): List<GameOption> =
    collections.byName().map { collection ->
        GameOption(collection.name, null, LumenIcon.COLLECTION, toggle = collection.holds(game.id)) {
            controller.collections.toggle(collection.id, game.id)
        }
    } + GameOption("New collection", null, LumenIcon.EDIT, opens = true) {
        controller.navigate(Destination.CollectionName(gameId = game.id))
    }

/** The player's platforms, the game's switched on (one at most), then a new one named on the next screen. */
private fun platformOptions(
    controller: ShellController,
    game: GameEntry,
    platforms: List<dev.odinportal.lumen.home.shell.GameCollection>,
    open: (OptionLevel) -> Unit,
): List<GameOption> = buildList {
    platforms.byName().forEach { platform ->
        val holds = platform.holds(game.id)
        add(GameOption(platform.name, "Platform: a tab of its own. A game is in one at most.", LumenIcon.COLLECTION, toggle = holds) {
            controller.setPlatform(game.id, if (holds) null else platform.id)
        })
    }
    // the icon of the game's platform, shown on its tab and its Platform stat
    platforms.firstOrNull { it.holds(game.id) }?.let { platform ->
        val shape = dev.odinportal.lumen.home.ui.platformShape(platform.name, platform.icon)
        add(GameOption("Icon for ${platform.name}", shape.label, LumenIcon.EDIT, opens = true) { open(OptionLevel.PLATFORM_ICON) })
    }
    add(GameOption("New platform", "A tab of its own on the home.", LumenIcon.EDIT, opens = true) {
        controller.navigate(Destination.CollectionName(gameId = game.id, platform = true))
    })
}

/** The console icons for the game's platform, the one it shows switched on. */
private fun platformIconOptions(controller: ShellController, game: GameEntry, platforms: List<dev.odinportal.lumen.home.shell.GameCollection>): List<GameOption> {
    val platform = platforms.firstOrNull { it.holds(game.id) } ?: return emptyList()
    val current = dev.odinportal.lumen.home.ui.platformShape(platform.name, platform.icon)
    return dev.odinportal.lumen.home.ui.SystemShape.entries.map { shape ->
        GameOption(shape.label, null, LumenIcon.COLLECTION, toggle = shape == current) {
            controller.platforms.setIcon(platform.id, shape.name)
        }
    }
}

internal fun canUninstall(controller: ShellController, game: GameEntry): Boolean =
    // (a shortcut's app is another thing: uninstalling it would take more than this game)
    dev.odinportal.lumen.core.library.PinnedShortcuts.shortcutId(game.launchExtras) == null &&
    game.source == GameSource.ANDROID_NATIVE && game.installState == InstallState.INSTALLED &&
        game.packageName.isNotBlank() && controller.deps.systemActions.canUninstall(game.packageName)

/** Selene's `AskRemove`: Keep it is the safe answer; once removed, back to the home (the game's pages are gone). */
private fun askRemove(controller: ShellController, game: GameEntry) {
    controller.openDialog(
        ShellDialog(
            icon = LumenIcon.DELETE,
            title = "Remove ${game.title}?",
            body = removeBody(game),
            yesLabel = "Remove",
            noLabel = "Keep it",
            warning = true,
            widthSu = ShellDialog.WIDTH,
            onYes = {
                controller.removeFromLibrary(game)
                controller.navigator.popToRoot()
            },
            onNo = { controller.sounds.play(UiSound.BACK) },
        ),
    )
}

/**
 * Selene's "It leaves your library. The game itself stays installed; a library update may bring it back.", as Lumen
 * does it: a rescan doesn't, Hidden games does.
 */
internal fun removeBody(game: GameEntry): String =
    if (game.installState == InstallState.INSTALLED) "It stays installed, and Hidden games and apps in Settings brings it back."
    else "Hidden games and apps in Settings brings it back."

/** Selene's `AskUninstall`, then Android's own uninstall confirmation; the library drops the game once it's gone. */
private fun askUninstall(controller: ShellController, game: GameEntry) {
    controller.openDialog(
        ShellDialog(
            icon = LumenIcon.DELETE,
            title = "Uninstall ${game.title}?",
            body = "The app and its data are deleted.",
            yesLabel = "Uninstall",
            noLabel = "Keep it",
            warning = true,
            widthSu = ShellDialog.WIDTH,
            onYes = {
                if (!controller.deps.systemActions.uninstallApp(game.packageName)) {
                    controller.showNotice(game.title, "Couldn't uninstall", art = controller.tileArtOf(game))
                }
            },
            onNo = { controller.sounds.play(UiSound.BACK) },
        ),
    )
}

/** Selene's `Ui.Rise`: fades in while rising [fromSu] over [millis], after [delayMillis]. */
@Composable
internal fun Rising(
    delayMillis: Int,
    fromSu: Float,
    millis: Int,
    progress: Animatable<Float, AnimationVector1D> = remember { Animatable(0f) },
    content: @Composable () -> Unit,
) {
    val scale = Lumen.scale
    val reduced = Lumen.motion.reduced
    LaunchedEffect(Unit) {
        if (reduced) progress.snapTo(1f) else progress.animateTo(1f, tween(millis, delayMillis, LumenEasing.CubicOut))
    }
    Box(
        Modifier.graphicsLayer {
            // alpha applied to each draw, not through an offscreen layer: a layer clips to this box, cutting off a focus
            // ring or a grown tile that reaches past it while the fade runs
            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
            alpha = progress.value
            translationY = scale.px(fromSu) * (1f - progress.value)
        },
    ) { content() }
}

@Composable
private fun OptionRow(option: GameOption, focused: Boolean) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val shape = Lumen.shapes.settingsRow
    val vertical = if (option.sub != null) 15f else 17f
    Row(
        Modifier
            .fillMaxWidth()
            // the outline is the list's gliding one
            .background(colors.glassAt(if (focused) 0.95f else 0.72f), shape)
            .padding(start = 22.su, end = 24.su, top = vertical.su, bottom = vertical.su),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(34.su), contentAlignment = Alignment.Center) {
            OptionGlyph(option.icon, if (option.warn) colors.inkAt(0.75f) else colors.accent)
        }
        Spacer(Modifier.width(16.su))
        Column(Modifier.weight(1f)) {
            LText(option.label, type.bodyStrong, maxLines = 1)
            if (option.sub != null) {
                LText(option.sub, type.caption, Modifier.padding(top = 3.su), maxLines = 1)
            }
        }
        if (option.toggle != null) {
            Spacer(Modifier.width(24.su))
            OptionToggle(option.toggle)
        }
        if (option.opens) {
            Spacer(Modifier.width(24.su))
            dev.odinportal.lumen.home.ui.ChevronGlyph(colors.inkAt(0.5f))
        }
    }
}

/** Selene's switch: a 56 × 30 track, a 22 white knob sliding 26 su in 160 ms. */
@Composable
private fun OptionToggle(on: Boolean) {
    val colors = Lumen.colors
    val scale = Lumen.scale
    val knob by animateFloatAsState(if (on) 1f else 0f, tween(160, easing = LumenEasing.CubicOut), label = "optionToggle")
    Box(
        Modifier
            .size(56.su, 30.su)
            .background(if (on) colors.accent else colors.inkAt(0.18f), RoundedCornerShape(15.su)),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .padding(start = 4.su)
                .graphicsLayer { translationX = scale.px(26f) * knob }
                .size(22.su)
                .background(Color.White, RoundedCornerShape(11.su)),
        )
    }
}

@Composable
private fun OptionGlyph(icon: LumenIcon, color: Color) {
    LumenIconImage(icon, color, Modifier.size(28.su))
}

private const val FRAME_SU = 1240f
private const val FRAME_MARGIN_SU = 148f
private const val FRAME_MARGIN_NARROW_SU = 40f
private const val COVER_SU = 300f
private const val COVER_NARROW_SU = 220f
private const val COVER_GAP_SU = 56f
private const val COVER_GAP_NARROW_SU = 40f

/** How deep the options list fades where more options are. */
private const val OPTIONS_FADE_SU = 64f

/** The game's logo in place of its name on the main list: at most this tall and wide. */
private const val LOGO_HEIGHT_SU = 96f
private const val LOGO_WIDTH_SU = 480f

/** Play on: each source the game is in, the best place to play first; A starts that copy. */
private fun sourceOptions(controller: ShellController, game: GameEntry, library: List<GameEntry>): List<GameOption> =
    GameCopies.copiesOf(game, library).map { copy ->
        val note = when {
            copy.installState == InstallState.NOT_INSTALLED -> "Not installed"
            copy.hostOffline -> "PC is off"
            else -> null
        }
        GameOption(PcRunners.runnerOf(copy)?.let(PcRunners::name) ?: copy.source.label(), note, LumenIcon.PLAY) {
            controller.navigator.back()
            controller.launch(copy, askSource = false)
        }
    }

/**
 * Artwork: a picture of the player's own for the cover, tile, Spotlight artwork, background or logo, or one of SteamGridDB's
 * chosen from a grid or the next of them (with media downloads on); [chosen] are the kinds already the player's. Use
 * automatic art gives them all up.
 */
private fun artworkOptions(controller: ShellController, game: GameEntry, chosen: Set<dev.odinportal.lumen.core.metadata.ArtKind>): List<GameOption> = buildList {
    val online = controller.deps.mediaStorage.downloads.value?.allowed == true
    dev.odinportal.lumen.core.metadata.ArtKind.entries.forEach { kind ->
        add(GameOption("${kind.label} from device", if (kind in chosen) "Your picture" else null, LumenIcon.FOLDER) { controller.chooseGameArt(game, kind) })
    }
    if (online) {
        dev.odinportal.lumen.core.metadata.ArtKind.entries.forEach { kind ->
            add(GameOption("Choose ${kind.label.lowercase()} from SteamGridDB", null, LumenIcon.APPS, opens = true) {
                controller.navigate(Destination.ArtworkPicker(game.id, kind))
            })
        }
        dev.odinportal.lumen.core.metadata.ArtKind.entries.forEach { kind ->
            add(GameOption("Next ${kind.label.lowercase()} from SteamGridDB", null, LumenIcon.REFRESH) { controller.nextProviderArt(game, kind) })
        }
    }
    if (chosen.isNotEmpty()) {
        add(GameOption("Use automatic art", "Gives up your pictures for this game.", LumenIcon.CLOSE, warn = true) { controller.useAutomaticArt(game) })
    }
}
