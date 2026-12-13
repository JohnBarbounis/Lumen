package dev.odinportal.lumen.home.screens

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.pchost.PcHostState
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.GlideHighlight
import dev.odinportal.lumen.home.ui.glideHost
import dev.odinportal.lumen.home.ui.glideTarget
import dev.odinportal.lumen.home.ui.rememberGlideHighlight
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.ui.LumenIconImage

object GameSourcesKeys {
    const val ACCESS = "access"
    const val GAMENATIVE = "gamenative"
    const val DROIDDECK = "droiddeck"
    const val SHORTCUTS = "shortcuts"
    const val ROMS = "roms"
    const val PC = "pc"
    const val ROMM = "romm"
    const val ROMS_EXTRA_PREFIX = "roms:"
    fun extraRoms(folder: String) = ROMS_EXTRA_PREFIX + folder
    const val ADD_ROMS = "add_roms"
    fun card(key: String) = "sources:card:$key"
    fun button(id: String) = "sources:button:$id"
    const val PRIMARY = "primary"
    const val CHOOSE = "choose"
    const val CLEAR = "clear"
}

/** Where the picker's two buttons are, said before it opens. */
internal const val FOLDER_ACCESS_STEP = "Choose Use this folder, then Allow."

/** GameNative's card with no folder: Lumen finds its installed games itself; the folder only makes it exact. */
internal const val GAMENATIVE_SYNC_OPTIONAL = "Lumen finds the games you install in GameNative by itself."

/** GameNative without discovered games needs its Frontend Sync folder. */
internal const val GAMENATIVE_NEEDS_SYNC = "Allow folder access to use GameNative's Frontend Sync."

internal const val ROMS_LAYOUT = "One folder per system inside (nes, snes, gba, psx…), or Bannerlator's exported .desktop shortcuts."

/** A source's folder, to choose or clear by hand from its panel. */
private class FolderRow(val key: String, val label: String, val folder: String?, val choose: () -> Unit, val clear: () -> Unit)

/** One of the panel's buttons. */
private class PaneButton(val id: String, val label: String, val run: () -> Unit)

/** The list's groups, in order: each source sits under one heading. */
private val SOURCE_GROUPS = listOf(
    "Storage" to listOf(GameSourcesKeys.ACCESS),
    "Apps" to listOf(GameSourcesKeys.GAMENATIVE, GameSourcesKeys.DROIDDECK, GameSourcesKeys.SHORTCUTS),
    "Emulators" to listOf(GameSourcesKeys.ROMS, GameSourcesKeys.ROMM),
    "Streaming" to listOf(GameSourcesKeys.PC),
)

/**
 * Game sources: everything the library reads from, in one place. A list on the left, grouped (storage, apps,
 * emulators, streaming), each source with its logo drawn as the home's filters draw them and its status; the panel on
 * the right shows the focused one: what it needs, its folder, and its buttons. Up and Down move in the list, A does
 * the source's main action; Right goes into the panel's buttons (the folder by hand), Left comes back. Coming back to
 * Lumen (from the picker or the app) checks again at once.
 */
@Composable
fun GameSourcesScreen(controller: ShellController, entry: BackStackEntry) {
    val deps = controller.deps
    val actions = deps.libraryActions
    var installed by remember { mutableStateOf(deps.sourceApps.installedSources()) }
    var checks by remember { mutableIntStateOf(0) }
    val library by actions.libraryFolder.collectAsStateWithLifecycle()
    val gameNativeFolder by actions.gameNativeFolder.collectAsStateWithLifecycle()
    val droidDeckFolder by actions.droidDeckFolder.collectAsStateWithLifecycle()
    val romsFolder by actions.romsFolder.collectAsStateWithLifecycle()
    val extraRomsFolders by actions.extraRomsFolders.collectAsStateWithLifecycle()
    val games by deps.library.games.collectAsStateWithLifecycle()
    val hidden by actions.hiddenGames.collectAsStateWithLifecycle()
    val pc by deps.pcHosts.state.collectAsStateWithLifecycle()
    val lastRefresh by actions.lastRefresh.collectAsStateWithLifecycle()
    var lumenIsHome by remember { mutableStateOf(deps.homeAlias.isHome()) }
    val romsFound by produceState<String?>(null, romsFolder, checks) {
        value = if (romsFolder == null) runCatching { actions.suggestedRomsFolder() }.getOrNull() else null
    }
    OnResume {
        installed = deps.sourceApps.installedSources()
        lumenIsHome = deps.homeAlias.isHome()
        checks++
        // the export may have been turned on in the app just now
        controller.refreshLibrary()
    }
    val folders = StoredFolders(library, gameNativeFolder, droidDeckFolder, romsFolder, extraRomsFolders)
    val droidDeckProblem = droidDeckFolderProblem(lastRefresh)
    val status = remember(installed, folders, games, hidden, romsFound, checks, droidDeckProblem) {
        gameSourcesStatus(installed, folders, actions::hasAccess, games + hidden, romsFound, droidDeckProblem)
    }
    val shortcuts = remember(lumenIsHome, games, hidden) { shortcutsState(lumenIsHome, games + hidden) }

    val romm by deps.romm.state.collectAsStateWithLifecycle()
    val all = gameSourceCards(controller, status, folders) + shortcutsCard(controller, shortcuts) + pcCard(controller, pc, GameSource.MOONLIGHT in installed) + rommCard(controller, romm)
    val facts = mapOf(GameSourcesKeys.PC to pcFacts(pc, GameSource.MOONLIGHT in installed), GameSourcesKeys.ROMM to rommFacts(romm))
    // the other ROMs folders sit under the ROMs folder
    val sourceGroups = SOURCE_GROUPS.map { (title, keys) ->
        title to keys.flatMap { key -> if (key == GameSourcesKeys.ROMS) listOf(key) + extraRomsFolders.map(GameSourcesKeys::extraRoms) else listOf(key) }
    }
    val groups = sourceGroups.mapNotNull { (title, keys) ->
        keys.mapNotNull { key -> all.firstOrNull { it.key == key } }.takeIf { it.isNotEmpty() }?.let { title to it }
    }
    val cards = groups.flatMap { it.second }
    val rows = folderRows(controller, installed, folders)

    var index by rememberSaveable { mutableIntStateOf(cards.indexOfFirst { !it.ready && !it.optional }.coerceAtLeast(0)) }
    index = index.coerceIn(0, cards.lastIndex)
    // -1: the focus is in the list; otherwise on that button of the panel
    var button by rememberSaveable { mutableIntStateOf(-1) }
    val card = cards[index]
    val buttons = paneButtons(card, rows.firstOrNull { it.key == card.key }) +
        listOfNotNull(PaneButton(GameSourcesKeys.ADD_ROMS, "Add another folder", controller::addRomsFolder).takeIf { card.key == GameSourcesKeys.ROMS && romsFolder != null })
    button = button.coerceAtMost(buttons.lastIndex)

    fun moveTo(next: Int) {
        if (next == index) return
        index = next
        button = -1
        controller.sounds.play(UiSound.MOVE)
    }

    fun focusButton(next: Int) {
        if (next == button) return
        button = next
        controller.sounds.play(UiSound.MOVE)
    }

    ScreenInput(controller, entry) { action, isRepeat ->
        val inList = button < 0
        when (action) {
            InputAction.UP -> {
                if (inList) moveTo((index - 1).coerceAtLeast(0)) else focusButton((button - 1).coerceAtLeast(0))
                true
            }
            InputAction.DOWN -> {
                if (inList) moveTo((index + 1).coerceAtMost(cards.lastIndex)) else focusButton((button + 1).coerceAtMost(buttons.lastIndex))
                true
            }
            InputAction.RIGHT -> {
                if (inList) focusButton(0)
                true
            }
            InputAction.LEFT -> {
                if (!inList) focusButton(-1)
                true
            }
            InputAction.CONFIRM -> {
                if (!isRepeat) (if (inList) card.run else buttons[button].run)()
                true
            }
            else -> false
        }
    }
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, "Back")),
            right = listOf(Hint(InputAction.CONFIRM, if (button < 0) card.action else buttons[button].label)),
        ),
    )

    val colors = Lumen.colors
    Box(Modifier.fillMaxSize().background(colors.scrimAt(0.62f))) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = 56.su, bottom = (LumenSpacing.HINT_BAR_HEIGHT + LumenSpacing.S26).su),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LText("Game sources", Lumen.typography.title)
            // the list and the panel share the width between equal margins (user, 2026-12-07: symmetrical)
            Row(
                Modifier.padding(top = 28.su).weight(1f).fillMaxWidth().padding(horizontal = SIDE_SU.su),
                horizontalArrangement = Arrangement.spacedBy(36.su),
            ) {
                // the PS5's focus: one outline gliding from source to source
                val focusGlide = rememberGlideHighlight()
                // the list scrolls when the sources don't all fit (the last one was squashed to a line, QA 2026-12-07);
                // the focused row is brought into view by its focus
                Column(
                    Modifier
                        .weight(LIST_SU)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .glideHost(focusGlide)
                        .padding(vertical = 6.su),
                ) {
                    groups.forEachIndexed { g, (title, items) ->
                        LText(
                            title.uppercase(),
                            Lumen.typography.microCaps,
                            Modifier.padding(start = 6.su, top = if (g == 0) 0.su else 12.su, bottom = 6.su),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.su)) {
                            items.forEach { item ->
                                val i = cards.indexOf(item)
                                SourceListRow(item, focused = i == index && button < 0, current = i == index, glide = focusGlide) {
                                    // touch: a tap selects the source, a tap on the selected one does what A does
                                    if (index == i) item.run() else moveTo(i)
                                }
                            }
                        }
                    }
                }
                SourcePane(card, rows.firstOrNull { it.key == card.key }, buttons, focusedButton = button, refresh = checks, facts = facts[card.key].orEmpty(), modifier = Modifier.weight(PANE_SU)) { i ->
                    if (button == i) buttons[i].run() else focusButton(i)
                }
            }
        }
    }
}

/** The panel's buttons: the source's main action, then its folder by hand (choose, and clear once set). */
private fun paneButtons(card: SetupItem, row: FolderRow?): List<PaneButton> = buildList {
    add(PaneButton(GameSourcesKeys.PRIMARY, card.action, card.run))
    if (row != null) {
        // the main action already opens the picker for this folder: no second Choose
        if (card.action !in FOLDER_ACTIONS) add(PaneButton(GameSourcesKeys.CHOOSE, chooseFolderLabel(row), row.choose))
        if (row.folder != null) add(PaneButton(GameSourcesKeys.CLEAR, "Clear folder", row.clear))
    }
}

private val FOLDER_ACTIONS = setOf("Change folder", "Choose folder", "Choose ROMs folder")

/** GameNative's folder is the one its Frontend Sync writes: named so, as in GameNative's settings. */
private fun chooseFolderLabel(row: FolderRow): String = when {
    row.key == GameSourcesKeys.GAMENATIVE -> if (row.folder == null) "Choose Frontend Sync folder" else "Change Frontend Sync folder"
    row.folder == null -> "Choose folder"
    else -> "Change folder"
}

/** A source in the list, styled as a Settings row: its logo, its name, and its status on the right. */
@Composable
private fun SourceListRow(item: SetupItem, focused: Boolean, current: Boolean, glide: GlideHighlight, onTap: () -> Unit) {
    val colors = Lumen.colors
    val shapes = Lumen.shapes
    val tone = setupTone(item)
    // the selected source scrolls fully into view with its outline (user, 2026-12-07: PC streaming was cut off at the
    // bottom; nothing scrolled the list for the D-pad)
    val inView = remember { BringIntoViewRequester() }
    val sizePx = remember { mutableStateOf(IntSize.Zero) }
    val marginPx = Lumen.scale.px(ROW_VIEW_MARGIN_SU)
    LaunchedEffect(current, sizePx.value) {
        val size = sizePx.value
        if (current && size != IntSize.Zero) {
            inView.bringIntoView(Rect(-marginPx, -marginPx, size.width + marginPx, size.height + marginPx))
        }
    }
    Row(
        Modifier
            .bringIntoViewRequester(inView)
            .onSizeChanged { sizePx.value = it }
            .pointerInput(item.key, onTap) { detectTapGestures { onTap() } }
            .fillMaxWidth()
            .height(ROW_SU.su)
            .background(if (current) colors.glass88 else colors.glass45, shapes.settingsRow)
            .glideTarget(glide, item.key, focused)
            .testTag(GameSourcesKeys.card(item.key))
            .semantics { selected = current }
            .padding(start = 20.su, end = 22.su),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SourceLogo(item, ROW_LOGO_SU, if (current) colors.ink else colors.ink85)
        Spacer(Modifier.width(18.su))
        LText(item.title, Lumen.typography.bodyStrong, Modifier.weight(1f), maxLines = 1)
        Spacer(Modifier.width(14.su))
        Box(Modifier.size(8.su).background(tone, CircleShape))
        Spacer(Modifier.width(8.su))
        LText(if (item.ready) item.readyWord else item.missingWord, Lumen.typography.label, maxLines = 1, color = tone)
    }
}

/** The focused source in full: its logo large, name and status, what it needs, its folder, and its buttons. */
@Composable
private fun SourcePane(
    item: SetupItem,
    row: FolderRow?,
    buttons: List<PaneButton>,
    focusedButton: Int,
    refresh: Any?,
    facts: List<Pair<String, String>> = emptyList(),
    modifier: Modifier = Modifier,
    onTap: (Int) -> Unit,
) {
    val colors = Lumen.colors
    val type = Lumen.typography
    Column(
        modifier
            .fillMaxHeight()
            .background(colors.glass70, Lumen.shapes.dialog)
            .border(Lumen.strokes.hairline, colors.ink10, Lumen.shapes.dialog)
            .padding(40.su),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SourceLogo(item, PANE_LOGO_SU, colors.ink)
            Spacer(Modifier.width(28.su))
            Column(verticalArrangement = Arrangement.spacedBy(10.su)) {
                LText(item.title, type.headline, maxLines = 1)
                SetupChip(item, large = true)
            }
        }
        LText(item.about, type.body, Modifier.padding(top = 30.su), color = colors.ink85, maxLines = 3)
        if (row != null) {
            LText("FOLDER", type.microCaps, Modifier.padding(top = 28.su))
            LText(
                row.folder?.let(::treeFolderLabel) ?: "Not set",
                type.label,
                Modifier.padding(top = 6.su),
                maxLines = 1,
                color = if (row.folder == null) colors.ink60 else colors.ink,
            )
        }
        // the source's facts (PC streaming, RomM): a caption over each value, two to a line
        if (facts.isNotEmpty()) {
            Column(Modifier.padding(top = 30.su), verticalArrangement = Arrangement.spacedBy(22.su)) {
                facts.chunked(2).forEach { line ->
                    Row {
                        line.forEach { (caption, value) ->
                            Column(Modifier.weight(1f).testTag("sources:fact:$caption")) {
                                LText(caption.uppercase(), type.microCaps, color = colors.ink60)
                                LText(value, type.bodyStrong, Modifier.padding(top = 4.su), maxLines = 1)
                            }
                        }
                        if (line.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Column(verticalArrangement = Arrangement.spacedBy(10.su)) {
            buttons.forEachIndexed { i, b ->
                val focused = i == focusedButton
                Box(
                    Modifier
                        .pointerInput(b.id, item.key) { detectTapGestures { onTap(i) } }
                        .fillMaxWidth()
                        .height(58.su)
                        .background(if (focused) colors.ink else colors.ink10, Lumen.shapes.pill)
                        .testTag(GameSourcesKeys.button(b.id))
                        .semantics { selected = focused },
                    contentAlignment = Alignment.Center,
                ) {
                    LText(b.label, type.bodyStrong, maxLines = 1, color = if (focused) colors.onFocus else colors.ink)
                }
            }
        }
    }
}

/**
 * A source's logo, drawn as the home's filters draw theirs (a white silhouette tinted [color]): the app's own for
 * GameNative, DroidDeck and the streaming app, the Emulators glyph for ROMs, a symbol for folder access and RomM.
 */
@Composable
private fun SourceLogo(item: SetupItem, sizeSu: Float, color: Color) {
    Box(Modifier.size(sizeSu.su), contentAlignment = Alignment.Center) {
        val tab = when (item.key) {
            GameSourcesKeys.GAMENATIVE -> SourceTab.GAMENATIVE
            GameSourcesKeys.DROIDDECK -> SourceTab.DROIDDECK
            GameSourcesKeys.PC -> SourceTab.MOONLIGHT
            GameSourcesKeys.ROMS -> SourceTab.EMULATION
            else -> SourceTab.EMULATION.takeIf { item.key.startsWith(GameSourcesKeys.ROMS_EXTRA_PREFIX) }
        }
        if (tab != null) {
            SourceLogoGlyph(tab, item.iconPackage, color, sizeSu * LOGO_FIT)
        } else {
            val icon = when (item.key) {
                GameSourcesKeys.ACCESS -> LumenIcon.FOLDER
                GameSourcesKeys.SHORTCUTS -> LumenIcon.HOME
                else -> LumenIcon.DOWNLOADING
            }
            LumenIconImage(icon, color, Modifier.size(sizeSu.su))
        }
    }
}

private const val LIST_SU = 600f
private const val PANE_SU = 780f
private const val SIDE_SU = 96f

/** PC streaming's facts for its panel: the PC, its address, whether it answers, its games and the app that streams. */
internal fun pcFacts(pc: PcHostState, moonlight: Boolean): List<Pair<String, String>> {
    val host = pc.host ?: return emptyList()
    val status = when {
        pc.syncing -> "Syncing"
        pc.reachable == true -> "Online"
        pc.reachable == false -> "Offline"
        else -> "Checking"
    }
    return listOf(
        "PC" to host.name,
        "Address" to host.address,
        "Status" to status,
        "Games" to (pc.games?.toString() ?: "Not synced"),
        "Streams with" to if (moonlight) "Moonlight" else "Not installed",
    )
}

/** RomM's facts for its panel. */
internal fun rommFacts(romm: dev.odinportal.lumen.core.romm.RomMState): List<Pair<String, String>> {
    val address = romm.address ?: return emptyList()
    return listOf(
        "Server" to address,
        "Status" to if (romm.error != null) "Not answering" else "Connected",
        "Games" to (romm.games?.toString() ?: "Not synced"),
    )
}
private const val ROW_SU = 62f
private const val ROW_LOGO_SU = 34f
private const val PANE_LOGO_SU = 88f

/** The app logos fill less of their square than a symbol: a touch larger so they look as big. */
private const val LOGO_FIT = 1.05f

/** The cards: folder access, then GameNative and DroidDeck when installed, then ROMs. */
private fun gameSourceCards(controller: ShellController, status: GameSourcesStatus, folders: StoredFolders): List<SetupItem> = buildList {
    add(
        SetupItem(
            key = GameSourcesKeys.ACCESS,
            title = "Folder access",
            icon = SetupIcon.FOLDER,
            about = folders.library?.takeIf { status.accessAllowed }?.let(::treeFolderLabel) ?: FOLDER_ACCESS_STEP,
            ready = status.accessAllowed,
            optional = !status.accessNeeded,
            readyWord = "Allowed",
            missingWord = if (status.accessNeeded) "Not allowed" else "Optional",
            action = if (status.accessAllowed) "Change folder" else "Allow",
            run = if (status.accessAllowed) controller::pickLibraryFolder else controller::setUpLibraryFolder,
        ),
    )
    status.gameNative?.let { add(exportCard(controller, GameSource.GAMENATIVE, it, ::gameNativeExportStep, controller::pickGameNativeFolder)) }
    status.droidDeck?.let { add(exportCard(controller, GameSource.DROIDDECK, it, ::droidDeckExportStep, controller::pickDroidDeckFolder)) }
    add(romsCard(controller, status.roms))
    folders.extraRoms.zip(status.extraRoms).forEach { (folder, state) -> add(extraRomsCard(controller, folder, state)) }
}

/** Another folder read for ROMs: its games, and A stops reading it. */
private fun extraRomsCard(controller: ShellController, folder: String, state: RomsState): SetupItem {
    val status = when (state) {
        RomsState.AccessLost -> "Access lost"
        is RomsState.Connected -> "${systemsLabel(state.systems)} · ${gamesLabel(state.games)}"
        else -> "No games yet"
    }
    return SetupItem(
        key = GameSourcesKeys.extraRoms(folder),
        title = treeFolderLabel(folder),
        icon = SetupIcon.ROMS,
        about = if (state == RomsState.AccessLost) "Lumen lost access to it. Remove it, then add it again." else ROMS_EXTRA_ABOUT,
        ready = state is RomsState.Connected,
        optional = state != RomsState.AccessLost,
        readyWord = status,
        missingWord = status,
        action = "Remove folder",
        run = { controller.removeRomsFolder(folder) },
    )
}

internal const val ROMS_EXTRA_ABOUT = "Read with the ROMs folder: a system folder, or Bannerlator's exported .desktop shortcuts."

private fun exportCard(
    controller: ShellController,
    source: GameSource,
    state: ExportState,
    exportStep: (String) -> String,
    pickFolder: () -> Unit,
): SetupItem {
    val name = if (source == GameSource.GAMENATIVE) "GameNative" else "DroidDeck"
    val key = if (source == GameSource.GAMENATIVE) GameSourcesKeys.GAMENATIVE else GameSourcesKeys.DROIDDECK
    val pkg = controller.deps.sourceApps.packageName(source)
    val openApp = {
        if (pkg != null) controller.openApp(pkg, name)
    }
    // The folder is optional when GameNative's games are already discovered.
    val optionalFolder = source == GameSource.GAMENATIVE && state is ExportState.Automatic
    fun item(about: String, ready: Boolean, status: String, action: String, run: () -> Unit) = SetupItem(
        key = key,
        title = name,
        icon = if (source == GameSource.GAMENATIVE) SetupIcon.GAMENATIVE else SetupIcon.DROIDDECK,
        about = about,
        ready = ready,
        optional = optionalFolder,
        readyWord = status,
        missingWord = status,
        action = action,
        run = run,
        iconPackage = pkg,
    )
    return when (state) {
        ExportState.NeedsAccess -> item(
            if (source == GameSource.GAMENATIVE) GAMENATIVE_NEEDS_SYNC else "Allow folder access first.",
            false,
            "Needs folder access",
            "Allow",
            controller::setUpLibraryFolder,
        )
        ExportState.AccessLost -> item(FOLDER_ACCESS_STEP, false, "Access lost", "Choose folder", pickFolder)
        is ExportState.NotExporting -> item(exportStep(state.folder), false, "Not exporting yet", "Open $name", openApp)
        is ExportState.WrongFolder -> item(state.reason, false, "Wrong folder", "Change folder", pickFolder)
        is ExportState.Connected -> item(treeFolderLabel(state.folder), true, "Connected · ${gamesLabel(state.games)}", "Open $name", openApp)
        is ExportState.Automatic -> item(
            GAMENATIVE_SYNC_OPTIONAL,
            true,
            if (state.games > 0) "Automatic · ${gamesLabel(state.games)}" else "Automatic",
            "Rescan",
            controller::rescanGameNative,
        )
    }
}

private fun romsCard(controller: ShellController, state: RomsState): SetupItem {
    fun item(about: String, ready: Boolean, optional: Boolean, status: String, action: String) = SetupItem(
        key = GameSourcesKeys.ROMS,
        title = "ROMs",
        icon = SetupIcon.ROMS,
        about = about,
        ready = ready,
        optional = optional,
        readyWord = status,
        missingWord = status,
        action = action,
        run = controller::pickRomsFolder,
    )
    return when (state) {
        RomsState.NotSet -> item(ROMS_LAYOUT, false, true, "Optional", "Choose ROMs folder")
        is RomsState.Found -> item("Found ${treeFolderLabel(state.folder)} on this device: ${PICKER_STEPS}", false, true, "Found", "Use this folder")
        RomsState.AccessLost -> item(FOLDER_ACCESS_STEP, false, false, "Access lost", "Choose folder")
        is RomsState.Empty -> item(
            "Put games in a folder per system in ${treeFolderLabel(state.folder)} (nes, snes, gba, psx…).",
            false,
            true,
            "No games yet",
            "Change folder",
        )
        is RomsState.Connected -> item(
            treeFolderLabel(state.folder),
            true,
            false,
            "${systemsLabel(state.systems)} · ${gamesLabel(state.games)}",
            "Change folder",
        )
    }
}

/**
 * Another app's Add to home screen shortcut (Winlator, GameHub, Peanuts Native) reaches Lumen only while it is the home
 * app; one added before then stays with the launcher it went to. Lumen not home: A makes it home. Home: A rescans.
 */
private fun shortcutsCard(controller: ShellController, state: ShortcutsState): SetupItem {
    val status = when {
        !state.lumenIsHome -> "Lumen isn't home"
        state.games > 0 -> gamesLabel(state.games)
        else -> "Ready"
    }
    return SetupItem(
        key = GameSourcesKeys.SHORTCUTS,
        title = "Shortcuts",
        icon = SetupIcon.FOLDER,
        about = if (state.lumenIsHome) SHORTCUTS_READY else SHORTCUTS_NEED_HOME,
        ready = state.lumenIsHome,
        optional = true,
        readyWord = status,
        missingWord = status,
        action = if (state.lumenIsHome) "Rescan" else "Use Lumen as home",
        run = if (state.lumenIsHome) {
            { controller.sounds.play(UiSound.CONFIRM); controller.refreshLibrary() }
        } else {
            {
                controller.deps.homeAlias.setEnabled(true)
                controller.openSystemScreen(controller.deps.systemActions::openHomeSettings)
            }
        },
    )
}

internal const val SHORTCUTS_NEED_HOME = "Make Lumen your home app, then add the shortcut again in its app (Winlator, GameHub…)."
internal const val SHORTCUTS_READY = "Add to home screen in an app (Winlator, GameHub…) adds the game to Android."

/** PC streaming: the Sunshine or Apollo host's games through Moonlight (its icon when installed); A opens its screen. */
private fun pcCard(controller: ShellController, pc: PcHostState, moonlight: Boolean): SetupItem {
    val host = pc.host
    val status = when {
        host == null -> "Optional"
        pc.reachable == false -> PC_OFFLINE
        else -> pc.games?.let { "${host.name} · ${gamesLabel(it)}" } ?: host.name
    }
    return SetupItem(
        key = GameSourcesKeys.PC,
        title = "PC streaming",
        icon = SetupIcon.PC,
        about = host?.address ?: PC_STREAMING_ABOUT,
        ready = host != null && pc.reachable != false,
        optional = host == null,
        readyWord = status,
        missingWord = status,
        action = if (host == null) "Set up" else "Open",
        run = { controller.navigate(Destination.PcStreaming) },
        iconPackage = controller.deps.sourceApps.packageName(GameSource.MOONLIGHT)?.takeIf { moonlight },
    )
}

/** RomM: a self-hosted ROM library; its games show in Emulators and download into the ROMs folder. A opens its login. */
private fun rommCard(controller: ShellController, romm: dev.odinportal.lumen.core.romm.RomMState): SetupItem {
    val address = romm.address
    val status = when {
        address == null -> "Optional"
        romm.error != null -> "Not answering"
        else -> romm.games?.let { gamesLabel(it) } ?: "Connected"
    }
    return SetupItem(
        key = GameSourcesKeys.ROMM,
        title = "RomM server",
        icon = SetupIcon.ROMS,
        about = address ?: "Your RomM library: its games show in Emulators and download into the ROMs folder.",
        ready = address != null && romm.error == null,
        optional = address == null,
        readyWord = status,
        missingWord = status,
        action = if (address == null) "Set up" else "Change",
        run = { controller.navigate(Destination.RomMLogin) },
    )
}

/** Advanced: the library folder and each source's folder, by hand (GameNative's and DroidDeck's when installed or set). */
private fun folderRows(controller: ShellController, installed: Set<GameSource>, folders: StoredFolders): List<FolderRow> = listOfNotNull(
    FolderRow(GameSourcesKeys.ACCESS, "Library folder", folders.library, controller::pickLibraryFolder, controller::clearLibraryFolder),
    FolderRow(GameSourcesKeys.GAMENATIVE, "GameNative folder", folders.gameNative, controller::pickGameNativeFolder, controller::clearGameNativeFolder)
        .takeIf { GameSource.GAMENATIVE in installed || folders.gameNative != null },
    FolderRow(GameSourcesKeys.DROIDDECK, "DroidDeck folder", folders.droidDeck, controller::pickDroidDeckFolder, controller::clearDroidDeckFolder)
        .takeIf { GameSource.DROIDDECK in installed || folders.droidDeck != null },
    FolderRow(GameSourcesKeys.ROMS, "ROMs folder", folders.roms, controller::pickRomsFolder, controller::clearRomsFolder),
)

/** Room kept around the selected source when it scrolls into view: the focus outline and a little of the next row. */
private const val ROW_VIEW_MARGIN_SU = 14f
