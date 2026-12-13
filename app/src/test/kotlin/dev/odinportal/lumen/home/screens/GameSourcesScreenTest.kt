package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.FakeSourceApps
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Game sources: one screen for folder access, GameNative, DroidDeck and ROMs, driven with the controller. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class GameSourcesScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private var router: InputRouter? = null

    private val lumen = "content://com.android.externalstorage.documents/tree/primary%3ALumen"
    private val gameNativeFolder = "$lumen/document/primary%3ALumen%2Fgamenative"

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    @After
    fun tearDown() {
        router?.reset()
        scope.cancel()
    }

    private fun start(
        installed: Set<GameSource> = setOf(GameSource.GAMENATIVE),
        destination: Destination = Destination.GameSources,
        prepare: FakeShell.() -> Unit = {},
    ) {
        shell = FakeShell(games = listOf(fakeGame(1)), scope = scope, sourceApps = FakeSourceApps(installed))
        shell.prepare()
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false }).also { it.sink = controller }
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.runOnUiThread { controller.navigate(destination) }
        compose.waitForIdle()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            val active = checkNotNull(router)
            active.onKeyDown(keyCode)
            active.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    /** A status the focused card's chip and the panel under the cards both show. */
    private fun shown(text: String) = compose.onAllNodesWithText(text).onFirst().assertExists()

    private fun notShown(text: String) = compose.onAllNodesWithText(text).assertCountEquals(0)

    private fun card(key: String) = compose.onNodeWithTag(GameSourcesKeys.card(key))

    /** Leaving Lumen (the picker, GameNative) and coming back. */
    private fun leaveAndComeBack() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
    }

    @Test
    fun settingsShowsOneRowThatSummarisesAndOpensTheScreen() {
        start(destination = Destination.Settings)
        compose.showSettingsRow(SettingsKeys.GAME_SOURCES)
        // the row, under the Game sources heading of the same name
        compose.onNode(hasText("Game sources") and hasAnyAncestor(hasTestTag(SettingsKeys.GAME_SOURCES))).assertExists()
        compose.onNodeWithText(GameSourcesStatus.SET_UP).assertExists()
        compose.onNodeWithText("Library folder").assertDoesNotExist()
        compose.onNodeWithText("GameNative folder").assertDoesNotExist()

        compose.runOnUiThread {
            shell.library.folder.value = gameNativeFolder
            shell.library.replaceAll((1..3).map { fakeGame(it, GameSource.GAMENATIVE) })
        }
        compose.waitForIdle()
        compose.onNodeWithText("GameNative · 3 games").assertExists()

        compose.onNodeWithTag(SettingsKeys.GAME_SOURCES).performClick()
        compose.waitForIdle()
        assertEquals(Destination.GameSources, controller.navigator.current.destination)
    }

    @Test
    fun aRowPerInstalledSourceInGroupsAndFocusStartsOnTheFirstThatNeedsSomething() {
        start(installed = setOf(GameSource.GAMENATIVE))
        card(GameSourcesKeys.ACCESS).assertExists()
        card(GameSourcesKeys.GAMENATIVE).assertExists()
        card(GameSourcesKeys.DROIDDECK).assertDoesNotExist()
        card(GameSourcesKeys.ROMS).assertExists()
        card(GameSourcesKeys.ACCESS).assertIsSelected()
        shown("STORAGE")
        shown("APPS")
        shown("NOT ALLOWED")
        compose.onNodeWithText(FOLDER_ACCESS_STEP).assertExists()

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        card(GameSourcesKeys.GAMENATIVE).assertIsSelected()
        shown("NEEDS FOLDER ACCESS")
        compose.onNodeWithText(GAMENATIVE_NEEDS_SYNC).assertExists()
        shell.folderPicker.result = lumen
        press(KeyEvent.KEYCODE_BUTTON_A)
        shown("NOT EXPORTING YET")
        // other apps' home screen shortcuts, then emulators: ROMs then the RomM server; streaming last
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        card(GameSourcesKeys.SHORTCUTS).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        card(GameSourcesKeys.ROMS).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        card(GameSourcesKeys.ROMM).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        card(GameSourcesKeys.PC).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        card(GameSourcesKeys.PC).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_UP)
        card(GameSourcesKeys.ROMM).assertIsSelected()
    }

    /** Touch: a tap selects a card (QA 2026-12-07: taps did nothing), a tap on the selected one acts like A. */
    @Test
    fun aTapSelectsACardAndATapOnTheSelectedOneActs() {
        start(installed = setOf(GameSource.GAMENATIVE, GameSource.DROIDDECK))
        shell.folderPicker.result = lumen
        card(GameSourcesKeys.GAMENATIVE).performClick()
        compose.waitForIdle()
        card(GameSourcesKeys.GAMENATIVE).assertIsSelected()
        card(GameSourcesKeys.ACCESS).performClick()
        compose.waitForIdle()
        card(GameSourcesKeys.ACCESS).assertIsSelected()
        assertEquals("selecting opens nothing", emptyList<Any?>(), shell.folderPicker.initialUris)
        card(GameSourcesKeys.ACCESS).performClick()
        compose.waitForIdle()
        assertEquals(lumen, shell.library.library.value)
    }

    @Test
    fun allowingFolderAccessThenTurningOnTheExportConnectsGameNative() {
        start(installed = setOf(GameSource.GAMENATIVE, GameSource.DROIDDECK))
        shell.folderPicker.result = lumen
        card(GameSourcesKeys.ACCESS).assertIsSelected()
        press(KeyEvent.KEYCODE_BUTTON_A)
        // the picker opens on the folder Lumen made ready; Lumen gives each source its folder in it
        assertEquals(listOf(shell.library.suggestedLibrary), shell.folderPicker.initialUris)
        assertEquals(lumen, shell.library.library.value)
        compose.onNodeWithText("ALLOWED").assertExists()

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        card(GameSourcesKeys.GAMENATIVE).assertIsSelected()
        shown("NOT EXPORTING YET")
        compose.onNodeWithText(gameNativeExportStep(shell.library.folder.value!!)).assertExists()

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText(droidDeckExportStep(shell.library.droidDeck.value!!)).assertExists()
        press(KeyEvent.KEYCODE_DPAD_UP)

        // the player turns Frontend Sync on in GameNative and comes back: Lumen rescans and the card flips
        val refreshes = shell.library.refreshCount
        compose.runOnUiThread { shell.library.replaceAll(listOf(fakeGame(1)) + (2..22).map { fakeGame(it, GameSource.GAMENATIVE) }) }
        leaveAndComeBack()
        assertTrue("coming back rescans", shell.library.refreshCount > refreshes)
        compose.onNodeWithText("AUTOMATIC · 21 GAMES").assertExists()
    }

    @Test
    fun aFolderLumenLostAccessToAsksForItAgainAndRecoversOnReturn() {
        start(prepare = {
            library.library.value = lumen
            library.folder.value = gameNativeFolder
            library.lostAccess += gameNativeFolder
        })
        card(GameSourcesKeys.GAMENATIVE).assertIsSelected()
        shown("ACCESS LOST")
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(
            "the picker opens on the folder to allow again",
            "content://com.android.externalstorage.documents/document/primary%3ALumen%2Fgamenative",
            shell.folderPicker.initialUris.single(),
        )
        shell.library.lostAccess.clear()
        leaveAndComeBack()
        notShown("ACCESS LOST")
        shown("NOT EXPORTING YET")
    }

    @Test
    fun romsFoundOnTheDeviceAreOfferedAndCountedOnceSet() {
        val found = "content://com.android.externalstorage.documents/document/primary%3AROMs"
        val roms = "content://com.android.externalstorage.documents/tree/primary%3AROMs"
        start(installed = emptySet(), prepare = { library.suggestedRoms = found })
        shell.folderPicker.result = roms
        // past Shortcuts, the one app card shown whatever is installed
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        card(GameSourcesKeys.ROMS).assertIsSelected()
        shown("FOUND")
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf(found), shell.folderPicker.initialUris)
        assertEquals(roms, shell.library.roms.value)
        shown("NO GAMES YET")

        compose.runOnUiThread {
            shell.library.replaceAll(
                listOf(
                    fakeGame(1, GameSource.EMULATION).copy(launchExtras = mapOf("system" to "nes")),
                    fakeGame(2, GameSource.EMULATION).copy(launchExtras = mapOf("system" to "nes")),
                    fakeGame(3, GameSource.EMULATION).copy(launchExtras = mapOf("system" to "psx")),
                ),
            )
        }
        compose.waitForIdle()
        compose.onNodeWithText("2 SYSTEMS · 3 GAMES").assertExists()
    }

    /** Reddit, 2.0.0: more than one ROM folder, added from the ROMs panel and removed from its own card. */
    @Test
    fun anotherRomsFolderIsAddedFromTheRomsPanelAndRemovedFromItsCard() {
        val roms = "content://com.android.externalstorage.documents/tree/primary%3AROMs"
        val switch = "content://com.android.externalstorage.documents/tree/primary%3AGames%2FSwitch"
        start(installed = emptySet(), prepare = { library.roms.value = roms })
        // past Shortcuts, the one app card shown whatever is installed
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        card(GameSourcesKeys.ROMS).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(GameSourcesKeys.button(GameSourcesKeys.ADD_ROMS)).assertIsSelected()
        shell.folderPicker.result = switch
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf(switch), shell.library.extraRoms.value)
        assertEquals(roms, shell.library.roms.value)

        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        card(GameSourcesKeys.extraRoms(switch)).assertIsSelected()
        shown("Games/Switch")
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(emptyList<String>(), shell.library.extraRoms.value)
        card(GameSourcesKeys.extraRoms(switch)).assertDoesNotExist()
    }

    /** Each source's folder by hand, from its panel: Right goes to the buttons, Left back to the list. */
    @Test
    fun thePanelChoosesOrClearsTheSourcesFolderByHand() {
        start(prepare = { library.library.value = lumen })
        card(GameSourcesKeys.GAMENATIVE).assertIsSelected()
        compose.onNodeWithText("Not set").assertExists()
        compose.onNodeWithTag(GameSourcesKeys.button(GameSourcesKeys.CLEAR)).assertDoesNotExist()

        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(GameSourcesKeys.button(GameSourcesKeys.PRIMARY)).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(GameSourcesKeys.button(GameSourcesKeys.CHOOSE)).assertIsSelected()

        // cancelling the picker changes nothing
        shell.folderPicker.result = null
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(1, shell.folderPicker.opened)
        assertNull(shell.library.folder.value)

        val picked = "content://com.android.externalstorage.documents/tree/primary%3AGameNative%2FFrontend"
        shell.folderPicker.result = picked
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(picked, shell.library.folder.value)
        compose.onNodeWithText("GameNative/Frontend").assertExists()

        // Clear appears once a folder is set
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(GameSourcesKeys.button(GameSourcesKeys.CLEAR)).assertIsSelected()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertNull(shell.library.folder.value)

        // Left goes back to the list, on the same source
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        card(GameSourcesKeys.GAMENATIVE).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_UP)
        card(GameSourcesKeys.ACCESS).assertIsSelected()
    }

    /** Reddit, 2026-12-08: "Can't manage to connect GameNative. No front end sync option shows up." */
    @Test
    fun gameNativeWithoutGamesLeadsToItsFrontendSyncFolder() {
        start()
        shell.folderPicker.result = lumen
        card(GameSourcesKeys.ACCESS).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        card(GameSourcesKeys.GAMENATIVE).assertIsSelected()
        shown("NEEDS FOLDER ACCESS")
        compose.onNodeWithText(GAMENATIVE_NEEDS_SYNC).assertExists()
        // the folder by hand is named as GameNative names it
        compose.onNodeWithText("Choose Frontend Sync folder").assertExists()

        // A makes the library folder, GameNative's sync folder in it; the card then says where to point Frontend Sync
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.waitForIdle()
        shown("NOT EXPORTING YET")
        compose.onNodeWithText(gameNativeExportStep(shell.library.folder.value!!)).assertExists()
    }

    /** Reddit, 2026-12-08: Winlator and GameHub shortcuts made while another launcher was home never reach Lumen. */
    @Test
    fun shortcutsSayLumenMustBeHomeAndAMakesItHome() {
        start()
        val alias = shell.deps.homeAlias
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        card(GameSourcesKeys.SHORTCUTS).assertIsSelected()
        shown("LUMEN ISN'T HOME")
        compose.onNodeWithText(SHORTCUTS_NEED_HOME).assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue("A lists Lumen among the home apps", alias.isEnabled())

        // back from Android's home settings with Lumen as home: shortcuts arrive, and they count
        compose.runOnUiThread {
            shell.library.replaceAll(
                listOf(fakeGame(1), fakeGame(2).copy(launchExtras = mapOf(dev.odinportal.lumen.core.library.PinnedShortcuts.EXTRA_SHORTCUT_ID to "uuid-2"))),
            )
        }
        leaveAndComeBack()
        shown("1 GAME")
        compose.onNodeWithText(SHORTCUTS_READY).assertExists()
    }

    @Test
    fun noPickerSaysSo() {
        start(prepare = { library.library.value = lumen })
        shell.folderPicker.available = false
        // Folder access is already allowed, so the missing GameNative export is focused.
        press(KeyEvent.KEYCODE_DPAD_UP)
        card(GameSourcesKeys.ACCESS).assertIsSelected()
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("No folder picker").assertExists()
    }

    @Test
    fun backLeavesTheScreen() {
        start(destination = Destination.Settings)
        compose.runOnUiThread { controller.navigate(Destination.GameSources) }
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(Destination.Settings, controller.navigator.current.destination)
    }
}
