package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.onAllNodesWithText
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

/** Player-like sequences on the home (with motion on): menus, child screens and Back, fast, must leave focus where it was. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class HomeFocusSequencesTest(private val mode: HomeMode) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases() = listOf(arrayOf<Any>(HomeMode.SPOTLIGHT), arrayOf<Any>(HomeMode.SHELF))
    }

    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = (1..20).map { fakeGame(it).copy(title = "Game %02d".format(it)) }, scope = scope)
        shell.preferences.setHomeMode(mode)
        shell.settings.state.value = shell.settings.state.value.copy(reducedMotion = false)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = false) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        router.reset()
        scope.cancel()
    }

    private fun press(keyCode: Int, idle: Boolean = true) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        if (idle) compose.waitForIdle()
    }

    /** A press, then a few frames: faster than any transition finishes. */
    private fun quick(keyCode: Int) {
        press(keyCode, idle = false)
        compose.mainClock.advanceTimeBy(48)
    }

    /** Flips Spotlight and the Shelf in Settings > Home Screen > Layout and comes straight back, without waiting for the fade. */
    private fun quickFlipLayout() {
        compose.runOnUiThread {
            controller.navigate(Destination.Settings)
            val now = shell.preferences.homeMode.value
            controller.setHomeMode(if (now == HomeMode.SPOTLIGHT) HomeMode.SHELF else HomeMode.SPOTLIGHT)
        }
        compose.mainClock.advanceTimeBy(48)
        quick(KeyEvent.KEYCODE_BUTTON_B)
    }

    private fun open(destination: Destination) {
        compose.runOnUiThread { controller.onAction(if (destination == Destination.Search) InputAction.OPTIONS else InputAction.SETTINGS, false) }
        compose.waitForIdle()
    }

    private fun focused(): String? = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
        .firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    private fun key(id: Int) = if (mode == HomeMode.SPOTLIGHT) HomeKeys.tile("g$id") else HomeKeys.cover("g$id")

    private fun walkTo(id: Int) {
        repeat(30) {
            if (focused() == key(id)) return
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
        }
        assertEquals(key(id), focused())
    }

    @Test
    fun theMenuOpenedAndClosedOverAndOverLeavesFocusOnTheGame() {
        walkTo(12)
        repeat(4) {
            quick(KeyEvent.KEYCODE_BUTTON_START)
            quick(KeyEvent.KEYCODE_BUTTON_B)
        }
        compose.waitForIdle()
        assertEquals(key(12), focused())
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(key(13), focused())
    }

    @Test
    fun detailsOpenedAndLeftFastComesBackToTheGame() {
        walkTo(12)
        repeat(3) {
            quick(KeyEvent.KEYCODE_BUTTON_X)
            quick(KeyEvent.KEYCODE_BUTTON_B)
        }
        compose.waitForIdle()
        assertEquals(Destination.Home, controller.navigator.current.destination)
        assertEquals(key(12), focused())
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(key(13), focused())
    }

    @Test
    fun gameOptionsAndBackComesBackToTheGame() {
        walkTo(12)
        press(KeyEvent.KEYCODE_BUTTON_Y)
        assertEquals(Destination.GameOptions("g12"), controller.navigator.current.destination)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(key(12), focused())
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(key(11), focused())
    }

    @Test
    fun settingsAndSearchAndBackComeBackToTheGame() {
        walkTo(12)
        open(Destination.Settings) // Start held
        assertEquals(Destination.Settings, controller.navigator.current.destination)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(key(12), focused())
        open(Destination.Search) // View
        assertEquals(Destination.Search, controller.navigator.current.destination)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(key(12), focused())
    }

    @Test
    fun aModeSwitchFasterThanItsFadeKeepsTheGame() {
        walkTo(12)
        repeat(3) { quickFlipLayout() }
        compose.waitForIdle()
        val other = if (mode == HomeMode.SPOTLIGHT) HomeKeys.cover("g12") else HomeKeys.tile("g12")
        assertEquals(other, focused())
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(if (mode == HomeMode.SPOTLIGHT) HomeKeys.cover("g13") else HomeKeys.tile("g13"), focused())
    }

    @Test
    fun aMoveHeldForTheNewRowNeverReachesAMenuOpenedMeanwhile() {
        walkTo(12)
        press(KeyEvent.KEYCODE_BUTTON_L1, idle = false) // -> Android: a new row
        press(KeyEvent.KEYCODE_DPAD_RIGHT, idle = false) // held for the new row
        press(KeyEvent.KEYCODE_BUTTON_START, idle = false)
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_BUTTON_A) // Right didn't move the menu from Apps to Achievements.
        assertEquals(Destination.Apps, controller.navigator.current.destination)
    }

    private fun settle() {
        repeat(4) {
            compose.runOnUiThread { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)) }
            compose.mainClock.advanceTimeBy(200)
            compose.waitForIdle()
        }
    }

    /** User, 2026-12-05: hiding a game from Game options froze Lumen (no move worked afterwards). */
    @Test
    fun hidingTheFocusedGameLeavesTheHomeUsable() {
        shell.library.hiddenLagMillis = 300 // the hidden list arrives after the visible one, as from Room
        walkTo(5)
        press(KeyEvent.KEYCODE_BUTTON_Y) // Game options
        compose.waitForIdle()
        repeat(5) { press(KeyEvent.KEYCODE_DPAD_DOWN) } // Play, Favourite, Add to collection, Move, Rename, Hidden
        press(KeyEvent.KEYCODE_BUTTON_A)
        settle()
        press(KeyEvent.KEYCODE_BUTTON_B)
        settle()
        assertEquals(Destination.Home, controller.navigator.current.destination)
        assertTrue("g5 is hidden", shell.library.hiddenGames.value.any { it.id == "g5" })
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        val now = focused()
        assertTrue("a game has focus and the D-pad moves it: $now", now != null && now != key(5))
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue("Left moves too", focused() != now)
    }


    /**
     * User, 2026-12-05 (seen on the device): hiding a game far along the row left the row scrolled there while focus asked
     * for the first games, which weren't drawn; focus fell to the hidden sources and nothing moved.
     */
    @Test
    fun hidingAGameFarAlongTheRowStillLeavesAMovableFocus() {
        walkTo(17)
        press(KeyEvent.KEYCODE_BUTTON_Y) // Game options
        repeat(5) { press(KeyEvent.KEYCODE_DPAD_DOWN) } // Play, Favourite, Add to collection, Move, Rename, Hidden
        press(KeyEvent.KEYCODE_BUTTON_A)
        settle()
        press(KeyEvent.KEYCODE_BUTTON_B)
        settle()
        assertEquals(Destination.Home, controller.navigator.current.destination)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        settle()
        val first = focused()
        assertTrue("a game has focus after the first press: $first", first != null && first.startsWith(if (mode == HomeMode.SPOTLIGHT) "tile:" else "cover:"))
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        settle()
        assertTrue("and Right moves it", focused() != first)
    }

}
