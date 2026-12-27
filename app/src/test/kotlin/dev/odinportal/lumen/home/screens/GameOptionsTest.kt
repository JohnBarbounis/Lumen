package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextClearance
import dev.odinportal.lumen.core.settings.MediaConsent
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.core.metadata.ArtKind
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.sound.UiSound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class GameOptionsTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    private val native = fakeGame(1).copy(packageName = "com.example.game")
    private val pinned = fakeGame(2, GameSource.MOONLIGHT).copy(isManual = true)
    private val steam = fakeGame(3, GameSource.GAMENATIVE)
    private val rom = fakeGame(4, GameSource.EMULATION).copy(
        packageName = DUCK,
        launchExtras = mapOf(dev.odinportal.lumen.core.library.Emulation.EXTRA_SYSTEM to "psx"),
    )

    private var installedForPsx = listOf(DUCK, RETRO)
    private var extraGames = emptyList<dev.odinportal.lumen.core.library.GameEntry>()

    private fun start(
        gameId: String,
        downloads: MediaConsent = MediaConsent.ALLOWED,
        picturePicker: dev.odinportal.lumen.home.shell.PicturePicker = dev.odinportal.lumen.home.shell.NoPicturePicker,
    ) {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = listOf(native, pinned, steam, rom) + extraGames, scope = scope, picturePicker = picturePicker)
        shell.library.installedEmulatorsBySystem["psx"] = installedForPsx
        shell.mediaStorage.state.value = MediaDownloads(consent = downloads)
        shell.systemActions.uninstallable = setOf(native.packageName)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.runOnUiThread { controller.navigate(Destination.GameOptions(gameId)) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        if (!::router.isInitialized) return
        router.reset()
        scope.cancel()
    }

    private fun press(keyCode: Int, times: Int = 1) {
        repeat(times) {
            compose.runOnUiThread {
                router.onKeyDown(keyCode)
                router.onKeyUp(keyCode)
            }
            compose.waitForIdle()
        }
    }

    @Test
    fun uninstallAsksFirstThenOpensAndroidsUninstaller() {
        start(native.id)
        press(KeyEvent.KEYCODE_DPAD_DOWN, 10)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("Uninstall Game 1?", controller.dialog?.title)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf(native.packageName), shell.systemActions.uninstalled)
    }

    @Test
    fun keepItLeavesTheGameInstalled() {
        start(native.id)
        press(KeyEvent.KEYCODE_DPAD_DOWN, 10)
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue(shell.systemActions.uninstalled.isEmpty())
    }

    @Test
    fun aGameAddedByHandCanBeRemovedFromTheLibrary() {
        start(pinned.id)
        compose.onNodeWithText("Uninstall").assertDoesNotExist()
        press(KeyEvent.KEYCODE_DPAD_DOWN, 9)
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue(shell.library.all().single { it.id == pinned.id }.isRemoved)
        assertTrue(shell.library.games.value.none { it.id == pinned.id })
        assertEquals(Destination.Home, controller.navigator.current.destination)
    }

    @Test
    fun removeTakesAFoundGameOutOfTheListsKeepingItsFavouriteAndPlayTime() {
        start(native.id)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A) // Favourite on
        press(KeyEvent.KEYCODE_DPAD_DOWN, 7)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("Remove Game 1?", controller.dialog?.title)
        assertEquals("It stays installed, and Hidden games and apps in Settings brings it back.", controller.dialog?.body)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        val stored = shell.library.all().single { it.id == native.id }
        assertTrue(stored.isRemoved)
        assertTrue("its favourite stays", stored.isFavourite)
        assertTrue(shell.library.games.value.none { it.id == native.id })
        assertTrue(shell.library.hiddenGames.value.none { it.id == native.id })
        assertEquals(listOf(native.id), shell.library.removedGames.value.map { it.id })
        assertTrue("nothing is uninstalled", shell.systemActions.uninstalled.isEmpty())
    }

    @Test
    fun keepItLeavesTheGameInTheLibrary() {
        start(native.id)
        press(KeyEvent.KEYCODE_DPAD_DOWN, 8)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("Remove Game 1?", controller.dialog?.title)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue(shell.library.games.value.any { it.id == native.id })
        assertEquals(Destination.GameOptions(native.id), controller.navigator.current.destination)
    }

    @Test
    fun providerGamesCanBeRemovedButNotUninstalled() {
        start(steam.id)
        compose.onNodeWithText("Remove from library").assertExists()
        compose.onNodeWithText("Uninstall").assertDoesNotExist()
    }

    @Test
    fun aSwitchFlipsWithTheKeySoundOnly() {
        start(native.id)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        shell.sounds.played.clear()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf(UiSound.KEY), shell.sounds.played)
        assertTrue(shell.library.all().first { it.id == native.id }.isFavourite)
    }

    @Test
    fun artworkMenuOpensTheSpotlightArtworkPicker() {
        start(native.id)
        press(KeyEvent.KEYCODE_DPAD_DOWN, 7)
        press(KeyEvent.KEYCODE_BUTTON_A)
        ArtKind.entries.forEach { kind ->
            compose.onNodeWithText("${kind.label} from device").assertDoesNotExist()
            compose.onNodeWithText("Next ${kind.label.lowercase()} from SteamGridDB").assertDoesNotExist()
            compose.onNodeWithText("Choose ${kind.label.lowercase()}").assertExists()
        }
        press(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.ArtworkPicker(native.id, ArtKind.WIDE_GRID), controller.navigator.current.destination)
    }

    @Test
    fun artworkPickerRequiresDownloadsToBeAllowed() {
        start(native.id, MediaConsent.NOT_NOW)
        press(KeyEvent.KEYCODE_DPAD_DOWN, 7)
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.GameOptions(native.id), controller.navigator.current.destination)
        assertEquals("Artwork", controller.notice?.title)
    }

    @Test
    fun deviceArtworkCanChangeOneKindEvenWhenDownloadsAreOff() {
        val picker = object : dev.odinportal.lumen.home.shell.PicturePicker {
            override fun pickPicture(onPicked: (String) -> Unit): Boolean {
                onPicked("content://pictures/spotlight")
                return true
            }
        }
        start(native.id, MediaConsent.NOT_NOW, picker)
        press(KeyEvent.KEYCODE_DPAD_DOWN, 7)
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_DPAD_DOWN, ArtKind.entries.size)
        press(KeyEvent.KEYCODE_BUTTON_A)
        ArtKind.entries.forEach { compose.onNodeWithText(it.label).assertExists() }
        press(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf(Triple(native.id, ArtKind.WIDE_GRID, "content://pictures/spotlight")), shell.metadata.deviceArt)
        press(KeyEvent.KEYCODE_BUTTON_B)
        compose.onNodeWithText("Choose from device").assertExists()
    }

    @Test
    fun metadataSourceIsAbsentAndArtworkRemainsAccessible() {
        start(native.id)
        compose.onNodeWithTag(GAME_OPTIONS_CRUMBS_TAG).assertTextEquals("GAME OPTIONS")
        compose.onNodeWithText("Metadata source").assertDoesNotExist()
        press(KeyEvent.KEYCODE_DPAD_DOWN, 7)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithTag(GAME_OPTIONS_CRUMBS_TAG).assertTextEquals("GAME 1")
        compose.onNodeWithText("Choose cover").assertExists()
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(Destination.GameOptions(native.id), controller.navigator.current.destination)
        compose.onNodeWithTag(GAME_OPTIONS_CRUMBS_TAG).assertTextEquals("GAME OPTIONS")
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(Destination.Home, controller.navigator.current.destination)
    }

    @Test
    fun removedMetadataLevelRestoresTheMainMenu() {
        assertEquals(listOf(OptionLevel.MAIN), restoreOptionLevels(listOf("MAIN", "METADATA")))
        assertEquals(listOf(OptionLevel.MAIN), restoreOptionLevels(emptyList()))
        assertEquals(listOf(OptionLevel.MAIN, OptionLevel.ARTWORK), restoreOptionLevels(listOf("MAIN", "ARTWORK")))
    }

    @Test
    fun playWithChoosesTheEmulatorForThisRomAndSystemDefaultTakesItBack() {
        start(rom.id)
        compose.onNodeWithText("Play with…").assertExists()
        compose.onNodeWithText(SYSTEM_DEFAULT).assertExists() // the row's current value
        press(KeyEvent.KEYCODE_DPAD_DOWN) // Play, Play with…
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithTag(GAME_OPTIONS_CRUMBS_TAG).assertTextEquals("GAME 4")
        compose.onNodeWithText("DuckStation").assertExists()
        compose.onNodeWithText("RetroArch").assertExists()
        val refreshes = shell.library.refreshCount

        press(KeyEvent.KEYCODE_DPAD_DOWN, 2) // System default, DuckStation, RetroArch
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(RETRO, shell.library.emulators.value.games[rom.id])
        assertTrue(shell.library.refreshCount > refreshes)

        press(KeyEvent.KEYCODE_BUTTON_B)
        compose.onNodeWithText("RetroArch").assertExists() // Play with… says it

        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_DPAD_UP, 2)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(null, shell.library.emulators.value.games[rom.id])
    }

    /** Reddit, 2.0.0: one emulator for every game of a platform, set from a game's Play with…. */
    @Test
    fun useForAllMakesTheGamesEmulatorItsSystemsDefault() {
        start(rom.id)
        press(KeyEvent.KEYCODE_DPAD_DOWN) // Play, Play with…
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("Use for all PlayStation games").assertDoesNotExist() // nothing chosen for it yet
        press(KeyEvent.KEYCODE_DPAD_DOWN, 2) // System default, DuckStation, RetroArch
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(RETRO, shell.library.emulators.value.games[rom.id])

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText("Use for all PlayStation games").assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(RETRO, shell.library.emulators.value.systems["psx"])
        assertEquals("the game follows the default now", null, shell.library.emulators.value.games[rom.id])
        compose.onNodeWithText("Use for all PlayStation games").assertDoesNotExist()
    }

    @Test
    fun playWithIsOnlyForRomsWithMoreThanOneEmulator() {
        start(native.id)
        compose.onNodeWithText("Play with…").assertDoesNotExist()
    }

    /** Issue 18: a PC game pinned from Winlator plays there once Play with chose it, without asking where. */
    @Test
    fun playWithPicksThePcRunnerAndPlayStartsItsShortcut() {
        val winlator = fakeGame(5).copy(
            title = steam.title,
            packageName = "com.winlator.cmod",
            launchExtras = mapOf(dev.odinportal.lumen.core.library.PinnedShortcuts.EXTRA_SHORTCUT_ID to "game3"),
        )
        extraGames = listOf(winlator)
        start(steam.id)
        compose.onNodeWithText("Ask each time").assertExists()
        press(KeyEvent.KEYCODE_DPAD_DOWN) // Play, Play with…
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_DPAD_DOWN) // Ask each time, Winlator
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(mapOf(steam.id to "com.winlator.cmod"), shell.library.emulators.value.runners)

        compose.runOnUiThread { controller.launch(steam) }
        compose.waitForIdle()
        assertEquals(listOf(winlator.id), shell.launcher.launched.map { it.id })
    }

    @Test
    fun playWithNeedsASecondEmulatorInstalled() {
        installedForPsx = listOf(DUCK)
        start(rom.id)
        compose.onNodeWithText("Play with…").assertDoesNotExist()
    }

    @Test
    fun withoutMediaDownloadsThereIsNoMetadataSource() {
        start(native.id, downloads = MediaConsent.NOT_NOW)
        compose.onNodeWithText("Metadata source").assertDoesNotExist()
    }

    @Test
    fun addToCollectionIsAChecklistOfTheCollectionsThatPutsTheGameInAndTakesItOut() {
        start(native.id)
        val coop = controller.collections.create("Couch co-op")!!
        controller.collections.create("Finish next")
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_DOWN, 2) // Play, Favourite, Add to collection
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithTag(GAME_OPTIONS_CRUMBS_TAG).assertTextEquals("GAME 1")
        compose.onNodeWithText("Couch co-op").assertExists()
        compose.onNodeWithText("Finish next").assertExists()
        compose.onNodeWithText("New collection").assertExists()

        shell.sounds.played.clear()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf(UiSound.KEY), shell.sounds.played)
        assertTrue(controller.collections.get(coop.id)!!.holds(native.id))
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue(!controller.collections.get(coop.id)!!.holds(native.id))
    }

    @Test
    fun newCollectionFromAGameNamesItOnTheKeyboardAndPutsTheGameInIt() {
        start(native.id)
        press(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_BUTTON_A) // no collections yet: New collection is the only row
        assertEquals(Destination.CollectionName(gameId = native.id), controller.navigator.current.destination)
        compose.onNodeWithTag(COLLECTION_NAME_FIELD).performTextInput("  Couch   co-op ")
        press(KeyEvent.KEYCODE_BUTTON_START)

        val made = controller.collections.all.value.single()
        assertEquals("Couch co-op", made.name)
        assertEquals(listOf(native.id), made.gameIds)
        // back on the game's collections, the new one ticked
        assertEquals(Destination.GameOptions(native.id), controller.navigator.current.destination)
        compose.onNodeWithText("Couch co-op").assertExists()
        compose.onNodeWithText("New collection").assertExists()
    }

    @Test
    fun moveTakesTheGameBackToSpotlightPickedUp() {
        start(native.id)
        compose.onNodeWithText("Move").assertExists()
        press(KeyEvent.KEYCODE_DPAD_DOWN, 3)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.Home, controller.navigator.current.destination)
        assertNull("Spotlight took the move", controller.gameToMove)
        assertTrue("moving", compose.onAllNodesWithText("Drop", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun moveIsOnlyOfferedInTheLastPlayedOrder() {
        start(native.id)
        compose.runOnUiThread { shell.preferences.order.value = dev.odinportal.lumen.home.shell.SpotlightOrder.NAME }
        compose.runOnUiThread { controller.navigator.popToRoot(); controller.navigate(Destination.GameOptions(native.id)) }
        compose.waitForIdle()
        compose.onNodeWithText("Move").assertDoesNotExist()
    }

    @Test
    fun renameGivesTheGameItsOwnNameEverywhereAndEmptyGivesTheFoundNameBack() {
        start(native.id)
        press(KeyEvent.KEYCODE_DPAD_DOWN, 4)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.GameName(native.id), controller.navigator.current.destination)
        compose.onNodeWithTag(GAME_NAME_FIELD).performTextClearance()
        compose.onNodeWithTag(GAME_NAME_FIELD).performTextInput("  My Game ")
        press(KeyEvent.KEYCODE_BUTTON_START)

        assertEquals("My Game", shell.library.all().first { it.id == native.id }.title)
        assertEquals(Destination.GameOptions(native.id), controller.navigator.current.destination)
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("My Game", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())

        compose.runOnUiThread { controller.navigate(Destination.GameName(native.id)) }
        compose.waitForIdle()
        compose.onNodeWithTag(GAME_NAME_FIELD).performTextClearance()
        press(KeyEvent.KEYCODE_BUTTON_START)
        assertEquals(native.title, shell.library.all().first { it.id == native.id }.title)
    }

    @Test
    fun leavingTheNameWithBKeepsIt() {
        start(native.id)
        compose.runOnUiThread { controller.navigate(Destination.GameName(native.id)) }
        compose.waitForIdle()
        compose.onNodeWithTag(GAME_NAME_FIELD).performTextInput("x")
        press(KeyEvent.KEYCODE_BUTTON_B, 2)
        assertEquals(native.title, shell.library.all().first { it.id == native.id }.title)
    }

    @Test
    fun aBlankNameMakesNoCollection() {
        start(native.id)
        compose.runOnUiThread { controller.navigate(Destination.CollectionName(gameId = native.id)) }
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_BUTTON_START)
        assertTrue(controller.collections.all.value.isEmpty())
        assertEquals(Destination.GameOptions(native.id), controller.navigator.current.destination)
    }

    @Test
    fun crumbsNameTheGameAndTheLevelsWalkedThrough() {
        val main = listOf(OptionLevel.MAIN)
        assertEquals("GAME OPTIONS", optionCrumbs("Hades", main))
        assertEquals("Hades", optionTitle("Hades", main))
        val one = main + OptionLevel.ARTWORK
        assertEquals("HADES", optionCrumbs("Hades", one))
        assertEquals("Artwork", optionTitle("Hades", one))
        val two = one + OptionLevel.PLATFORM
        assertEquals("HADES  \u203A  ARTWORK", optionCrumbs("Hades", two))
    }

    private companion object {
        const val DUCK = "com.github.stenzek.duckstation"
        const val RETRO = "com.retroarch.aarch64"
    }
}
