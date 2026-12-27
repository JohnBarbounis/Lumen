package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.odinportal.lumen.core.metadata.ArtChoice
import dev.odinportal.lumen.core.metadata.ArtKind
import dev.odinportal.lumen.home.fakes.FakeShell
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Reddit: choose a game's art from SteamGridDB's pictures instead of going through them one by one with Next. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class ArtworkPickerTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    private val game = fakeGame(1)
    private val choices = (0 until 8).map { ArtChoice(it, "https://cdn2.steamgriddb.com/grid/$it.png", "file:///none/$it.png", 600, 900) }

    private fun start(kind: ArtKind, available: List<ArtChoice> = choices) {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = listOf(game), scope = scope)
        shell.metadata.artChoices = available
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.runOnUiThread {
            controller.navigate(Destination.GameOptions(game.id))
            controller.navigate(Destination.ArtworkPicker(game.id, kind))
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(500)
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
    fun theDpadMovesThroughTheGridAndAKeepsThatPictureAndGoesBack() {
        start(ArtKind.COVER)
        // covers six to a row: Down lands on the seventh, Right on the eighth
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.waitForIdle()
        assertEquals(listOf(Triple(game.id, ArtKind.COVER, choices[7])), shell.metadata.usedArt)
        assertEquals(Destination.GameOptions(game.id), controller.navigator.current.destination)
    }

    @Test
    fun aBackgroundGridIsThreeToARow() {
        start(ArtKind.BACKGROUND)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.waitForIdle()
        assertEquals(listOf(choices[3]), shell.metadata.usedArt.map { it.third })
    }

    @Test
    fun aSpotlightArtworkGridIsThreeToARow() {
        start(ArtKind.WIDE_GRID)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.waitForIdle()
        assertEquals(listOf(Triple(game.id, ArtKind.WIDE_GRID, choices[3])), shell.metadata.usedArt)
    }

    @Test
    fun bGoesBackWithoutChangingAnything() {
        start(ArtKind.TILE)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertTrue(shell.metadata.usedArt.isEmpty())
        assertEquals(Destination.GameOptions(game.id), controller.navigator.current.destination)
    }

    @Test
    fun aGameWithNoLogoSaysSo() {
        start(ArtKind.LOGO, available = emptyList())
        compose.onNodeWithText("No logo found.").assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue(shell.metadata.usedArt.isEmpty())
    }

    @Test
    fun missingSpotlightArtworkDoesNotNameOnlySteamGridDb() {
        start(ArtKind.WIDE_GRID, available = emptyList())
        compose.onNodeWithText("No spotlight artwork found.").assertExists()
    }
}
