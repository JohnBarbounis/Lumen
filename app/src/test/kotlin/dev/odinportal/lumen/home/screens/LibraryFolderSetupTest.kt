package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Lumen's library folder: one picker confirmation for GameNative, DroidDeck and ROMs, and the steps on each empty tab. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class LibraryFolderSetupTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private var router: InputRouter? = null

    private val lumen = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FLumen"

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
        installed: Set<GameSource> = emptySet(),
        prepare: FakeShell.() -> Unit = {},
        destination: Destination? = null,
    ) {
        shell = FakeShell(games = listOf(fakeGame(1)), scope = scope, sourceApps = FakeSourceApps(installed))
        shell.prepare()
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false }).also { it.sink = controller }
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        destination?.let { compose.runOnUiThread { controller.navigate(it) } }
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

    @Test
    fun aGrantedLibraryFolderIsUsedWithoutThePicker() {
        start(installed = setOf(GameSource.DROIDDECK), prepare = { library.library.value = lumen })
        press(KeyEvent.KEYCODE_BUTTON_L1)
        compose.onNodeWithTag(HomeKeys.EMPTY_ACTION).assertIsFocused()
        // the empty tab's Set up is the Game sources screen, focused on the card that needs something: DroidDeck
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.GameSources, controller.navigator.current.destination)
        compose.onNodeWithTag(GameSourcesKeys.card(GameSourcesKeys.DROIDDECK)).assertIsSelected()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(0, shell.folderPicker.opened)
        assertEquals("$lumen/document/droiddeck", shell.library.droidDeck.value)
    }

    @Test
    fun anEmptyGameNativeTabOpensFolderSetup() {
        start(installed = setOf(GameSource.GAMENATIVE))
        press(KeyEvent.KEYCODE_BUTTON_L1)
        compose.onNodeWithTag(HomeKeys.EMPTY_ACTION).assertIsFocused()
        compose.onAllNodesWithText("Set up").onFirst().assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.GameSources, controller.navigator.current.destination)
        assertEquals(0, shell.folderPicker.opened)
        assertEquals(null, shell.library.folder.value)
    }

    @Test
    fun anEmptyGameNativeFolderSaysWhatToSetInGameNative() {
        val folder = "$lumen/document/primary%3ADocuments%2FLumen%2Fgamenative"
        start(installed = setOf(GameSource.GAMENATIVE), prepare = { library.folder.value = folder })
        press(KeyEvent.KEYCODE_BUTTON_L1)
        compose.onNodeWithText("In GameNative, open Settings > Interface > Frontend Sync and choose Documents/Lumen/gamenative.").assertExists()
        compose.onNodeWithTag(HomeKeys.EMPTY_ACTION).assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf("test.gamenative"), shell.systemActions.openedApps)

        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(HomeKeys.EMPTY_SECONDARY).assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("another folder starts at the current one", 1, shell.folderPicker.opened)
        assertEquals(
            "content://com.android.externalstorage.documents/document/primary%3ADocuments%2FLumen%2Fgamenative",
            shell.folderPicker.initialUris.single(),
        )
    }

    @Test
    fun anEmptyDroidDeckFolderSaysWhereItsExportIs() {
        start(installed = setOf(GameSource.DROIDDECK), prepare = { library.droidDeck.value = "$lumen/document/primary%3ADocuments%2FLumen%2Fdroiddeck" })
        press(KeyEvent.KEYCODE_BUTTON_L1)
        compose.onNodeWithText("In DroidDeck's Games page, press the sync icon at the top right, then Sync all game files to folder, and pick Documents/Lumen/droiddeck.").assertExists()
        compose.onAllNodesWithText("Open DroidDeck").onFirst().assertExists()
    }

    @Test
    fun anEsDeRomsFolderOnTheDeviceIsOfferedFirst() {
        val found = "content://com.android.externalstorage.documents/document/primary%3AROMs"
        start(installed = setOf(GameSource.EMULATION), prepare = { library.suggestedRoms = found })
        press(KeyEvent.KEYCODE_BUTTON_R1)
        compose.onNodeWithText("Found ROMs on this device: $PICKER_STEPS").assertExists()
        compose.onNodeWithTag(HomeKeys.EMPTY_ACTION).assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf(found), shell.folderPicker.initialUris)
    }

    @Test
    fun withoutRomsAnywhereTheLibraryFolderHoldsThem() {
        start(installed = setOf(GameSource.EMULATION))
        shell.folderPicker.result = lumen
        press(KeyEvent.KEYCODE_BUTTON_R1)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.GameSources, controller.navigator.current.destination)
        // nothing needs the player (no GameNative or DroidDeck): focus starts on folder access, which makes the ROMs folder
        compose.onNodeWithTag(GameSourcesKeys.card(GameSourcesKeys.ACCESS)).assertIsSelected()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("$lumen/document/roms", shell.library.roms.value)
    }

    @Test
    fun folderNamesReadTheFolderInsideTheTree() {
        assertEquals("Documents/Lumen/gamenative", treeFolderLabel("$lumen/document/primary%3ADocuments%2FLumen%2Fgamenative"))
        assertEquals("Documents/Lumen", treeFolderLabel(lumen))
        assertEquals("ROMs", treeFolderLabel("content://com.android.externalstorage.documents/document/primary%3AROMs"))
    }

    @Test
    fun setupCheckOpensGameSourcesAndTurnsSetOnceConnected() {
        start(installed = setOf(GameSource.DROIDDECK), destination = Destination.SetupCheck)
        shell.folderPicker.result = lumen
        compose.onNodeWithTag(SetupKeys.card("folders")).assertExists()
        compose.onAllNodesWithText("NOT SET").onFirst().assertExists()
        // first focus is the first card that needs something: Game sources
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.GameSources, controller.navigator.current.destination)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(lumen, shell.library.library.value)
        // DroidDeck exports: the source is connected, and back on the setup check the card is set
        compose.runOnUiThread { shell.library.replaceAll(listOf(fakeGame(1), fakeGame(2, GameSource.DROIDDECK))) }
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(Destination.SetupCheck, controller.navigator.current.destination)
        compose.onNodeWithText("✓ SET").assertExists()
    }

    /** QA 2026-12-05: GameNative connected and DroidDeck not exporting yet: the sources work, and the card says so. */
    @Test
    fun setupCheckSaysSetWithOneAppConnectedAndTheOtherNotExporting() {
        start(installed = setOf(GameSource.GAMENATIVE, GameSource.DROIDDECK), destination = Destination.SetupCheck, prepare = {
            library.library.value = lumen
            library.folder.value = "$lumen/document/gamenative"
            library.droidDeck.value = "$lumen/document/droiddeck"
            library.replaceAll(listOf(fakeGame(1), fakeGame(2, GameSource.GAMENATIVE)))
        })
        compose.onNodeWithTag(SetupKeys.card("folders")).assertExists()
        compose.onNodeWithText("✓ SET").assertExists()
    }

    @Test
    fun setupCheckNeedsFolderForGameNative() {
        start(installed = setOf(GameSource.GAMENATIVE), destination = Destination.SetupCheck)
        compose.onNodeWithTag(SetupKeys.card("folders")).assertExists()
        compose.onAllNodesWithText("NOT SET").onFirst().assertExists()
    }
}
