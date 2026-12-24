package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * L2 / R2 (the row's filter) and L1 / R1 (the source) replace the home row. Whatever was focused and however far the row
 * was scrolled, focus must land on the new row's first game, on screen, and the D-pad must go on from there: never lost,
 * never on the (hidden) source carousel, never on a game of the old row.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class HomeFilterFocusTest(private val mode: HomeMode, private val motion: Boolean) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} motion={1}")
        fun cases() = listOf(
            arrayOf<Any>(HomeMode.SPOTLIGHT, true),
            arrayOf<Any>(HomeMode.SPOTLIGHT, false),
        )
    }

    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    private val unplayed = setOf(15, 16, 29, 30)
    private val favourites = setOf(10, 12)

    /**
     * g01..g20 Android, g21..g30 GameNative (tabs: GameNative, All, Android). Filters on All: Recently played starts at
     * g28, Not played yet is g15 g16 g29 g30, Favourites g10 g12 (none in GameNative's tab).
     */
    private val games = (1..30).map { i ->
        fakeGame(i, if (i <= 20) GameSource.ANDROID_NATIVE else GameSource.GAMENATIVE).copy(
            title = "Game %02d".format(i),
            lastPlayedAtMillis = if (i in unplayed) null else 1_000L * i,
            totalPlayMillis = if (i in unplayed) 0L else 60_000L,
            isFavourite = i in favourites,
            installState = if (i in setOf(5, 15, 27)) InstallState.NOT_INSTALLED else InstallState.INSTALLED,
        )
    }

    private fun key(id: Int) = HomeKeys.tile("g$id")

    /** The first game of All with no filter: favourites lead Spotlight's row, Collection is alphabetical. */
    private val firstOfAll = if (mode == HomeMode.SPOTLIGHT) 10 else 1

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = games, scope = scope)
        shell.preferences.setHomeMode(mode)
        // the row in the games' order here (by name: the fake library keeps the order given, unlike the real one)
        shell.preferences.setSpotlightOrder(dev.odinportal.lumen.home.shell.SpotlightOrder.NAME)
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

    private fun press(keyCode: Int, idle: Boolean = true) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        if (idle) compose.waitForIdle()
    }

    private fun focused(): String? = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
        .firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    private fun assertFocused(expected: String, what: String) {
        assertEquals(what, expected, focused())
        // on screen, not kept composed off the row's edge
        val bounds = compose.onNodeWithTag(expected, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("$expected is on screen: $bounds in $root", bounds.left >= root.left - 1f && bounds.right <= root.right + 1f && bounds.width > 0f)
    }

    /** Walks Right along the row until [id] has focus. */
    private fun walkTo(id: Int) {
        repeat(40) {
            if (focused() == key(id)) return
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
        }
        assertEquals("walked to g$id", key(id), focused())
    }

    @Test
    fun aFilterThatDropsTheFocusedGameLandsOnTheNewRowsFirstGame() {
        walkTo(15)
        press(KeyEvent.KEYCODE_BUTTON_L2) // All games -> Recently played (g15 was never played)
        assertFocused(key(28), "Recently played starts at g28")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocused(key(27), "Right goes on along the new row")
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertFocused(key(28), "Left comes back")
    }

    @Test
    fun aFilterThatKeepsTheFocusedGameStillStartsAtTheNewRowsFirstGame() {
        walkTo(18)
        press(KeyEvent.KEYCODE_BUTTON_L2) // Recently played: g18 is in it, far along
        assertFocused(key(28), "the new row starts at its first game")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocused(key(27), "Right goes on along the new row")
    }

    @Test
    fun everyDirectionWorksRightAfterAFilterChange() {
        walkTo(18)
        press(KeyEvent.KEYCODE_BUTTON_L2)
        assertFocused(key(28), "first game")
        if (mode == HomeMode.SPOTLIGHT) {
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            assertFocused(HomeKeys.PILL_PLAY, "Down goes to the game's buttons")
            press(KeyEvent.KEYCODE_DPAD_UP)
        } else {
            press(KeyEvent.KEYCODE_DPAD_UP)
            assertFocused(key(28), "Up stays in the row (the sources change with L1 / R1)")
            press(KeyEvent.KEYCODE_DPAD_DOWN)
        }
        assertFocused(key(28), "back on the first game")
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        if (mode == HomeMode.SPOTLIGHT) {
            assertFocused(HomeKeys.card(SpotlightCard.SURPRISE.key), "Left of the first game: the last section card")
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
        }
        assertFocused(key(28), "first game")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocused(key(27), "Right")
    }

    @Test
    fun theButtonsActOnTheFocusedGameAfterAFilterChange() {
        walkTo(18)
        press(KeyEvent.KEYCODE_BUTTON_L2)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("A plays the focused first game", listOf("g28"), shell.launcher.launched.map { it.id })
    }

    @Test
    fun quickFilterPressesThenTheDpadLandInTheLastRow() {
        walkTo(18)
        // All games -> Favourites -> Not played yet, and Right, faster than a frame
        press(KeyEvent.KEYCODE_BUTTON_R2, idle = false)
        press(KeyEvent.KEYCODE_BUTTON_R2, idle = false)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, idle = false)
        compose.waitForIdle()
        assertFocused(key(16), "Right after the quick switches: the second game of Not played yet")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocused(key(29), "and on")
    }

    @Test
    fun quickFilterPressesThenTheDpadAfterTheyLand() {
        walkTo(18)
        repeat(3) { press(KeyEvent.KEYCODE_BUTTON_R2, idle = false) } // -> Favourites -> Not played yet -> Installed
        compose.waitForIdle()
        assertFocused(key(firstOfAll), "Installed starts where All does")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocused(key(if (mode == HomeMode.SPOTLIGHT) 12 else 2), "Right")
    }

    @Test
    fun theShouldersChangeTheSourceAndTheDpadGoesOnInTheNewRow() {
        walkTo(18)
        press(KeyEvent.KEYCODE_BUTTON_R1) // All -> Android (g01..g20)
        assertFocused(key(firstOfAll), "Android starts at its first game")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocused(key(if (mode == HomeMode.SPOTLIGHT) 12 else 2), "Right")
        press(KeyEvent.KEYCODE_BUTTON_L1) // back to All
        assertFocused(key(firstOfAll), "All starts at its first game")
        walkTo(25)
        press(KeyEvent.KEYCODE_BUTTON_L1) // All -> GameNative (g21..g30)
        assertFocused(key(21), "GameNative starts at its first game")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocused(key(22), "Right")
    }

    @Test
    fun quickShoulderPressesThenTheDpad() {
        walkTo(18)
        press(KeyEvent.KEYCODE_BUTTON_L1, idle = false) // -> GameNative
        press(KeyEvent.KEYCODE_DPAD_RIGHT, idle = false)
        compose.waitForIdle()
        assertFocused(key(22), "the second GameNative game")
    }

    @Test
    fun anEmptyFilterAndBack() {
        press(KeyEvent.KEYCODE_BUTTON_L1) // GameNative: no favourites
        walkTo(26)
        press(KeyEvent.KEYCODE_BUTTON_R2) // -> Favourites: empty
        compose.onNodeWithTag(key(26)).assertDoesNotExist()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_L2) // -> All games
        assertFocused(key(21), "back in a full row: its first game")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocused(key(22), "Right")
    }






    @Test
    fun backFromDetailsRestoresAGameFarAlongTheRow() {
        walkTo(25)
        press(KeyEvent.KEYCODE_BUTTON_X)
        compose.onNodeWithTag(key(25)).assertDoesNotExist()
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertFocused(key(25), "back on the game Details opened from")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocused(key(26), "Right")
    }

    @Test
    fun backFromDetailsAfterAFilterChangeKeepsTheFilteredRow() {
        walkTo(18)
        press(KeyEvent.KEYCODE_BUTTON_L2) // Recently played
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_X)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertFocused(key(27), "back on g27 in Recently played")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocused(key(26), "Right goes on in Recently played")
    }

    private fun showOnHome(id: Int) {
        compose.runOnUiThread { controller.showGameOnHome("g$id") }
        compose.waitForIdle()
    }

    @Test
    fun aGamePickedInSearchIsFocusedOnTheHomeHoweverFarAlong() {
        compose.runOnUiThread { controller.navigate(dev.odinportal.lumen.home.shell.Destination.Search) }
        compose.waitForIdle()
        showOnHome(25)
        assertFocused(key(25), "the picked game")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocused(key(26), "Right")
    }

    @Test
    fun aGamePickedOnTheHomeItselfIsFocused() {
        showOnHome(25) // a Spotlight card's picture, from the home
        assertFocused(key(25), "the picked game")
        showOnHome(2)
        assertFocused(key(2), "back near the start")
    }

    @Test
    fun aGameTheFilterHidesIsShownInAllGames() {
        press(KeyEvent.KEYCODE_BUTTON_R2) // Favourites: g10 g12
        compose.runOnUiThread { controller.navigate(dev.odinportal.lumen.home.shell.Destination.Search) }
        compose.waitForIdle()
        showOnHome(25)
        assertFocused(key(25), "the picked game, in All games")
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertFocused(key(24), "Left goes on in All games")
    }
}
