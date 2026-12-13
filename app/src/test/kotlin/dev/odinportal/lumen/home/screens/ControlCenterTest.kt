package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import dev.odinportal.lumen.home.fakes.FakeDeviceControls
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.sound.UiSound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class ControlCenterTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    private fun start(controls: FakeDeviceControls = FakeDeviceControls()) {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = (1..3).map { fakeGame(it) }, scope = scope, deviceControls = controls)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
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
    fun theMenuOpensOnAppsInTheMiddleWithSettingsOnTheLeft() {
        start()
        press(KeyEvent.KEYCODE_BUTTON_START)
        compose.onNodeWithText("Achievements").assertExists()
        compose.onNodeWithText("Search").assertDoesNotExist()
        compose.onNodeWithText("Power").assertDoesNotExist()
        val menu = ControlCenter(controller)
        assertEquals(listOf("settings", "apps", "achievements"), menu.items().map { it.key })
        assertEquals(1, menu.openIndex(menu.items()))
        val rootBounds = compose.onRoot().getUnclippedBoundsInRoot()
        val settingsBounds = compose.onNodeWithTag(menuItemTag("settings")).getUnclippedBoundsInRoot()
        val appsBounds = compose.onNodeWithTag(menuItemTag("apps")).getUnclippedBoundsInRoot()
        val achievementsBounds = compose.onNodeWithTag(menuItemTag("achievements")).getUnclippedBoundsInRoot()
        val rootCenter = (rootBounds.left.value + rootBounds.right.value) / 2f
        val appsCenter = (appsBounds.left.value + appsBounds.right.value) / 2f
        assertEquals(rootCenter, appsCenter, 1f)
        assertTrue(settingsBounds.right <= appsBounds.left)
        assertTrue(appsBounds.right <= achievementsBounds.left)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.Apps, controller.navigator.current.destination)
    }

    @Test
    fun leftAndRightFromAppsOpenSettingsAndAchievements() {
        start()
        press(KeyEvent.KEYCODE_BUTTON_START)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.Settings, controller.navigator.current.destination)
        compose.runOnUiThread { controller.goHome() }
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_BUTTON_START)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.AchievementsHub, controller.navigator.current.destination)
    }

    /** User, 2026-12-07: the layout is chosen in Settings > Home Screen > Layout only, never from the menu. */
    @Test
    fun theMenuHasNoLayoutItemInAnyLayout() {
        start()
        for (mode in HomeMode.entries) {
            compose.runOnUiThread { controller.setHomeMode(mode) }
            compose.waitForIdle()
            assertTrue("$mode", ControlCenter(controller).items().none { it.key == LAYOUT_ITEM })
        }
        press(KeyEvent.KEYCODE_BUTTON_START)
        compose.onNodeWithText("Layout").assertDoesNotExist()
    }

    @Test
    fun editProfileWithoutAProfileOpensWhosPlaying() {
        start()
        press(KeyEvent.KEYCODE_BUTTON_START)
        press(KeyEvent.KEYCODE_DPAD_LEFT, 3)
        compose.onNodeWithText("Edit profile").assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue(controller.navigator.current.destination is Destination.Who)
    }

    /** Choosing a menu item plays only the screen's sound, without an extra menu Confirm. */
    @Test
    fun eachMenuItemPlaysExactlyOneSound() {
        start()
        shell.systemActions.apps = (1..12).map { dev.odinportal.lumen.home.shell.InstalledApp("App $it", "pkg.app$it") }
        // The menu opens on Apps; each screen opens with Confirm.
        val expected = linkedMapOf(
            -1 to UiSound.CONFIRM, // Lumen settings
            0 to UiSound.CONFIRM, // Apps
            1 to UiSound.CONFIRM, // Achievements
        )
        for ((offset, sound) in expected) {
            compose.runOnUiThread { controller.goHome() }
            compose.waitForIdle()
            press(KeyEvent.KEYCODE_BUTTON_START)
            val key = if (offset < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            repeat(kotlin.math.abs(offset)) { press(key) }
            shell.sounds.played.clear()
            shell.now += 1_000
            press(KeyEvent.KEYCODE_BUTTON_A)
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
            assertEquals("item at $offset", listOf(sound), shell.sounds.played)
        }
    }

    /** Who's playing opens a profile's steps (Y) or a new one's (A on Add) with one sound: Confirm, as every screen (user, 2026-12-07). */
    @Test
    fun profileStepsFromWhosPlayingPlayOneSound() {
        start()
        compose.runOnUiThread { controller.navigate(Destination.Who()) }
        compose.waitForIdle()
        shell.sounds.played.clear()
        shell.now += 1_000
        press(KeyEvent.KEYCODE_BUTTON_Y)
        assertTrue(controller.navigator.current.destination is Destination.ProfileEdit)
        assertEquals(listOf(UiSound.CONFIRM), shell.sounds.played)

        press(KeyEvent.KEYCODE_BUTTON_B)
        press(KeyEvent.KEYCODE_DPAD_RIGHT) // Add
        shell.sounds.played.clear()
        shell.now += 1_000
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.ProfileEdit(null), controller.navigator.current.destination)
        assertEquals(listOf(UiSound.CONFIRM), shell.sounds.played)
    }

    @Test
    fun theHomeButtonFromAnotherScreenAnswersItsQuestionAsB() {
        start()
        compose.runOnUiThread { controller.navigate(Destination.Settings) }
        compose.waitForIdle()
        var answered: Boolean? = null
        compose.runOnUiThread {
            controller.openDialog(
                dev.odinportal.lumen.home.shell.ShellDialog(
                    icon = dev.odinportal.lumen.home.ui.LumenIcon.ERROR,
                    title = "Reset?",
                    body = "",
                    yesLabel = "Reset",
                    noLabel = "Cancel",
                    warning = true,
                    widthSu = dev.odinportal.lumen.home.shell.ShellDialog.WIDTH,
                    onYes = { answered = true },
                    onNo = { answered = false },
                ),
            )
            controller.goHome()
        }
        compose.waitForIdle()
        assertEquals(false, answered)
        assertNull(controller.dialog)
        assertEquals(Destination.Home, controller.navigator.current.destination)
    }
}
