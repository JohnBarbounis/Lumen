package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.CollectionOrder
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * QA 2026-12-05: a new Sort from the menu moved the focused game far along the row; the row stayed where it was, no cover
 * had focus and Right then jumped to an unrelated game. The row must follow the focused game to its new place.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class CollectionSortFocusTest(private val motion: Boolean) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "motion={0}")
        fun cases() = listOf(arrayOf<Any>(true), arrayOf<Any>(false))
    }

    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    /** Game 01..30 by name; played in order, so Last played is Game 30 .. Game 01. */
    private val games = (1..30).map { i ->
        fakeGame(i).copy(title = "Game %02d".format(i), lastPlayedAtMillis = 1_000L * i, totalPlayMillis = 60_000L)
    }

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = games, scope = scope)
        shell.preferences.setHomeMode(HomeMode.SHELF)
        shell.settings.state.value = shell.settings.state.value.copy(reducedMotion = !motion)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = !motion) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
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

    private fun focused(): String? = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
        .firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    private fun assertFocusedOnScreen(id: Int, what: String) {
        val key = HomeKeys.cover("g$id")
        assertEquals(what, key, focused())
        val node = compose.onNodeWithTag(key, useUnmergedTree = true).fetchSemanticsNode()
        val left = node.positionInRoot.x
        val right = left + node.size.width
        val root = compose.onRoot().fetchSemanticsNode().size
        assertTrue("$key is on screen: $left..$right in 0..${root.width}", left >= -1f && right <= root.width + 1f && node.size.width > 0)
    }

    /** The order [steps] along (the Library's sort menu sets it; the quick menu has no Sort any more). */
    private fun sortBy(steps: Int) {
        compose.runOnUiThread {
            val now = shell.preferences.collectionOrder.value
            shell.preferences.setCollectionOrder(CollectionOrder.entries[(now.ordinal + steps) % CollectionOrder.entries.size])
        }
        compose.waitForIdle()
    }

    @Test
    fun aNewSortScrollsTheRowToTheFocusedGameAndKeepsItFocused() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 27)
        assertFocusedOnScreen(28, "walked to Game 28")

        sortBy(1)
        assertEquals(CollectionOrder.LAST_PLAYED, shell.preferences.collectionOrder.value)
        assertFocusedOnScreen(28, "Game 28 keeps the focus at its new place, third in Last played")

        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocusedOnScreen(27, "Right goes on to the next game in the new order")
        press(KeyEvent.KEYCODE_DPAD_LEFT, 2)
        assertFocusedOnScreen(29, "Left goes back along the new order")
    }

    @Test
    fun aSortThatSendsTheFocusedGameFarAlongFollowsItThere() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 2)
        assertFocusedOnScreen(3, "Game 03")
        sortBy(1) // Last played: Game 03 is third from the end
        assertFocusedOnScreen(3, "the row follows Game 03 to the far end")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocusedOnScreen(2, "and goes on from there")
    }

    /** Start > Lumen settings, [change] there, then B until home (as on the device). */
    private fun settingsRoundTrip(change: () -> Unit) {
        press(KeyEvent.KEYCODE_BUTTON_START)
        val menu = ControlCenter(controller)
        val items = menu.items().map { it.key }
        val offset = items.indexOf("settings") - menu.openIndex(menu.items())
        press(if (offset < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT, kotlin.math.abs(offset))
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.Settings, controller.navigator.current.destination)
        change()
        compose.waitForIdle()
        repeat(4) { if (controller.navigator.current.destination != Destination.Home) press(KeyEvent.KEYCODE_BUTTON_B) }
        compose.waitForIdle()
    }

    private fun toggleHighContrast() {
        compose.showSettingsRow(SettingsKeys.HIGH_CONTRAST)
        compose.onNodeWithTag(SettingsKeys.HIGH_CONTRAST).performClick()
        compose.waitForIdle()
    }

    @Test
    fun aSettingsRoundTripKeepsTheFocusedGame() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 12)
        assertFocusedOnScreen(13, "walked to Game 13")
        settingsRoundTrip {}
        assertEquals(Destination.Home, controller.navigator.current.destination)
        assertFocusedOnScreen(13, "back on Game 13")
    }

    @Test
    fun highContrastKeepsTheFocusedGame() {
        // QA 2026-12-05: turning High contrast on and coming back sent the row back to its first game
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 12)
        assertFocusedOnScreen(13, "walked to Game 13")
        settingsRoundTrip { toggleHighContrast() }
        assertTrue(shell.settings.state.value.highContrast)
        assertEquals(Destination.Home, controller.navigator.current.destination)
        assertFocusedOnScreen(13, "back on Game 13 with High contrast on")
        settingsRoundTrip { toggleHighContrast() }
        assertFocusedOnScreen(13, "and with it off again")
    }
}
