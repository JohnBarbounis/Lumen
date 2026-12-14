package dev.odinportal.lumen.home.screens

import androidx.compose.ui.test.click
import dev.odinportal.lumen.home.ui.sliderTag
import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import dev.odinportal.lumen.core.settings.TextSize
import dev.odinportal.lumen.home.fakes.FakeMetadataRepository
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.InstalledApp
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.ShellDialog
import dev.odinportal.lumen.home.shell.flingSteps
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.ui.NOTICE_TAG
import dev.odinportal.lumen.home.ui.DIALOG_CARD_TAG
import dev.odinportal.lumen.home.ui.hintTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Touch and mouse stand in for the controller (user, 2026-12-05: "access the settings, collection, anything with just
 * touch"): hints are their buttons, a tap focuses then activates, a drag steps the focus, a swipe flips the viewer, a tap
 * outside a menu or a question is B, and the system Back is B everywhere.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class TouchTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    private fun start(mode: HomeMode = HomeMode.SPOTLIGHT, prepare: FakeShell.() -> Unit = {}) {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val shots = (1..3).map { "/data/shots/$it.jpg" }
        val metadata = FakeMetadataRepository(mapOf("g1" to GameMetadata(gameId = "g1", screenshotUris = shots)))
        shell = FakeShell(games = (1..8).map { fakeGame(it) }, scope = scope, metadata = metadata)
        shell.preferences.setHomeMode(mode)
        shell.prepare()
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        if (!::router.isInitialized) return
        router.reset()
        scope.cancel()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    private fun navigate(destination: Destination) {
        compose.runOnUiThread { controller.navigate(destination) }
        compose.waitForIdle()
    }

    private val current get() = controller.navigator.current.destination

    // ---- the hint bar ----

    @Test
    fun aTapOnAHintIsItsButton() {
        start()
        compose.onNodeWithTag(hintTag(InputAction.MENU)).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(menuItemTag("achievements")).assertExists()
        // the menu's own hint: B closes it
        compose.onNodeWithTag(hintTag(InputAction.BACK)).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(menuItemTag("achievements")).assertDoesNotExist()
    }

    @Test
    fun aLongPressOnAHoldHintIsTheHeldButton() {
        start()
        compose.onNodeWithTag(hintTag(InputAction.MENU)).performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(Destination.Settings, current)
        press(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithTag(hintTag(InputAction.OPTIONS)).performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(Destination.Surprise, current)
    }

    @Test
    fun aTapOnTheViewHintOpensSearchAndLeavesTheLayout() {
        start()
        compose.onNodeWithTag(hintTag(InputAction.OPTIONS)).performClick()
        compose.waitForIdle()
        assertEquals(Destination.Search, current)
        assertEquals(HomeMode.SPOTLIGHT, shell.preferences.homeMode.value)
    }

    // ---- home ----

    @Test
    fun aTapFocusesATileAndATapOnTheFocusedOnePlaysIt() {
        start()
        compose.onNodeWithTag("tile:g2").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("tile:g2").assertIsFocused()
        assertTrue("the first tap only focuses", shell.launcher.launched.isEmpty())
        compose.onNodeWithTag("tile:g2").performClick()
        compose.waitForIdle()
        assertEquals(listOf("g2"), shell.launcher.launched.map { it.id })
    }

    @Test
    fun aDragAlongTheRowStepsTheFocusAndBack() {
        start()
        // Spotlight opens on the first game
        compose.onNodeWithTag("tile:g1").assertIsFocused()
        // slow (no fling): the focus follows the finger a tile at a time, the controller's way
        compose.onNodeWithTag(SPOTLIGHT_ROW_TAG).performTouchInput {
            swipe(Offset(width * 0.9f, centerY), Offset(width * 0.1f, centerY), durationMillis = 4_000)
        }
        compose.waitForIdle()
        val after = focusedTile()
        assertTrue("moved right along the row ($after)", after >= 2)
        compose.onNodeWithTag(SPOTLIGHT_ROW_TAG).performTouchInput {
            swipe(Offset(width * 0.1f, centerY), Offset(width * 0.9f, centerY), durationMillis = 4_000)
        }
        compose.waitForIdle()
        assertTrue("back left", focusedTile() < after)
        assertTrue("a drag never plays", shell.launcher.launched.isEmpty())
    }


    @Test
    fun aSwipeAcrossTheTopBarChangesTheFilter() {
        start()
        compose.onNodeWithTag(HOME_TOP_BAR_TAG).performTouchInput {
            swipe(Offset(width * 0.7f, centerY), Offset(width * 0.3f, centerY), durationMillis = 400)
        }
        compose.waitForIdle()
        // the filter strip names the next filter, and the row keeps a game focused
        compose.onAllNodesWithText(HomeFilter.entries[1].label).fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
    }

    private fun focusedTile(): Int =
        (1..8).firstOrNull { runCatching { compose.onNodeWithTag("tile:g$it").assertIsFocused() }.isSuccess } ?: -1

    // ---- the start menu ----

    @Test
    fun aTapOnAMenuItemOpensItAndATapOutsideCloses() {
        start()
        press(KeyEvent.KEYCODE_BUTTON_START)
        compose.onNodeWithTag(menuItemTag("achievements")).assertExists()
        compose.onRoot().performTouchInput { click(Offset(width / 2f, height * 0.25f)) }
        compose.waitForIdle()
        compose.onNodeWithTag(menuItemTag("achievements")).assertDoesNotExist()
        assertEquals(Destination.Home, current)
        press(KeyEvent.KEYCODE_BUTTON_START)
        compose.onNodeWithTag(menuItemTag("apps")).performClick()
        compose.waitForIdle()
        assertEquals(Destination.Apps, current)
    }

    // ---- settings ----

    @Test
    fun aTapOnASettingsGroupOpensItsRows() {
        // the regrouped Settings: a tap only chose the group, its rows' page stayed hidden and took no taps
        start()
        navigate(Destination.Settings)
        compose.onNodeWithTag(SettingsGroup.ACCESSIBILITY.key).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("text_size").assertIsFocused()
    }

    @Test
    fun aTapFlipsASettingsSwitch() {
        start()
        navigate(Destination.Settings)
        compose.showSettingsRow("reduced_motion")
        val before = controller.deps.uiSettings.value.reducedMotion
        compose.onNodeWithTag("reduced_motion").performClick()
        compose.waitForIdle()
        assertEquals(!before, controller.deps.uiSettings.value.reducedMotion)
    }

    @Test
    fun aSettingsSliderFollowsTheFinger() {
        start()
        navigate(Destination.Settings)
        compose.showSettingsRow("text_size")
        compose.onNodeWithTag(sliderTag("text_size")).performTouchInput { click(Offset(1f, centerY)) }
        compose.waitForIdle()
        assertEquals(TextSize.entries.first(), controller.deps.uiSettings.value.textSize)
        compose.onNodeWithTag(sliderTag("text_size")).performTouchInput {
            swipe(Offset(1f, centerY), Offset(width - 1f, centerY), durationMillis = 300)
        }
        compose.waitForIdle()
        assertEquals(TextSize.entries.last(), controller.deps.uiSettings.value.textSize)
    }

    // ---- dialogs and notices ----

    @Test
    fun aTapOutsideAQuestionIsTheSafeAnswer() {
        start()
        var answer: Boolean? = null
        compose.runOnUiThread {
            controller.openDialog(
                ShellDialog(
                    icon = LumenIcon.PERSON,
                    title = "Remove?",
                    body = "",
                    yesLabel = "Remove",
                    noLabel = "Keep",
                    warning = true,
                    widthSu = ShellDialog.WIDTH,
                    onYes = { answer = true },
                    onNo = { answer = false },
                ),
            )
        }
        compose.waitForIdle()
        // on the card itself nothing happens
        compose.onNodeWithTag(DIALOG_CARD_TAG).performTouchInput { click(Offset(width / 2f, 4f)) }
        compose.waitForIdle()
        assertNull(answer)
        compose.onRoot().performTouchInput { click(Offset(8f, 8f)) }
        compose.waitForIdle()
        assertEquals(false, answer)
        assertNull(controller.dialog)
    }

    @Test
    fun aTapDismissesANotice() {
        start()
        compose.runOnUiThread { controller.showNotice("Saved", "") }
        compose.waitForIdle()
        compose.onNodeWithTag(NOTICE_TAG).performClick()
        compose.waitForIdle()
        assertNull(controller.notice)
    }

    // ---- the viewer ----

    @Test
    fun theViewerSwipesBetweenPicturesAndATapHidesTheCount() {
        start()
        navigate(Destination.Details("g1"))
        navigate(Destination.Viewer("g1", 0))
        compose.onNodeWithText("1 / 3").assertExists()
        compose.onNodeWithTag(VIEWER_TAG).performTouchInput {
            swipe(Offset(width * 0.7f, centerY), Offset(width * 0.3f, centerY), durationMillis = 300)
        }
        compose.waitForIdle()
        compose.onNodeWithText("2 / 3").assertExists()
        compose.onNodeWithTag(VIEWER_TAG).performTouchInput {
            swipe(Offset(width * 0.3f, centerY), Offset(width * 0.7f, centerY), durationMillis = 300)
        }
        compose.waitForIdle()
        compose.onNodeWithText("1 / 3").assertExists()
        compose.onNodeWithTag(VIEWER_TAG).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("1 / 3").assertDoesNotExist()
        compose.onNodeWithTag(VIEWER_TAG).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("1 / 3").assertExists()
        assertTrue("still in the viewer", current is Destination.Viewer)
    }

    // ---- apps ----

    @Test
    fun anAppTileFocusesThenOpens() {
        start { systemActions.apps = (1..8).map { InstalledApp("App $it", "pkg.app$it") } }
        navigate(Destination.Apps)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("App 1").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(appTileTag("pkg.app3")).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("App 3").assertExists()
        assertTrue(shell.systemActions.openedApps.isEmpty())
        compose.onNodeWithTag(appTileTag("pkg.app3")).performClick()
        compose.waitForIdle()
        assertEquals(listOf("pkg.app3"), shell.systemActions.openedApps)
    }

    // ---- back ----

    @Test
    fun theSystemBackIsB() {
        start()
        navigate(Destination.Settings)
        // the system Back (button or gesture) arrives as KEYCODE_BACK
        press(KeyEvent.KEYCODE_BACK)
        assertEquals(Destination.Home, current)
        press(KeyEvent.KEYCODE_BUTTON_START)
        compose.onNodeWithTag(menuItemTag("achievements")).assertExists()
        press(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithTag(menuItemTag("achievements")).assertDoesNotExist()
        assertEquals(Destination.Home, current)
    }

    @Test
    fun aFlingGoesOnAFewStepsAndASlowDragNone() {
        assertEquals(0, flingSteps(100f, 200f))
        assertTrue(flingSteps(-4_000f, 200f) > 0)
        assertTrue(flingSteps(4_000f, 200f) < 0)
        assertFalse(flingSteps(1_000_000f, 10f) > 12)
    }
}
