package dev.odinportal.lumen.home.screens

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onRoot
import dev.odinportal.lumen.home.shell.NoticeKind
import dev.odinportal.lumen.home.ui.NOTICE_TAG
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.KidsSettings
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.MemoryPinStore
import dev.odinportal.lumen.home.shell.MemoryProfileStore
import dev.odinportal.lumen.home.shell.ParentalPin
import dev.odinportal.lumen.home.shell.Profile
import dev.odinportal.lumen.home.shell.ProfileBook
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A kids' profile's long Allowed games list (QA 2026-12-05): from the bottom, Up walks every row back to the Kids' profile
 * toggle, also past rows the list had already let go of (it stopped at the top row on screen).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class KidsProfileScrollTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var router: InputRouter
    private lateinit var controller: ShellController
    private val games = (10..49).map { fakeGame(it) }

    private fun start() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val profiles = MemoryProfileStore().apply {
            write(
                ProfileBook(
                    listOf(
                        Profile("parent", "Parent", emptySet(), HomeMode.SPOTLIGHT),
                        Profile("kid", "Kid", emptySet(), HomeMode.SPOTLIGHT, kids = KidsSettings()),
                    ),
                    activeId = "parent",
                    askAtStart = false,
                ),
            )
        }
        val shell = FakeShell(games = games, scope = scope, profileStore = profiles, parentalPin = MemoryPinStore(ParentalPin.hash("2580")))
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
        compose.runOnUiThread { controller.navigate(Destination.KidsProfile("kid")) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        router.reset()
        scope.cancel()
    }

    private fun press(keyCode: Int, times: Int = 1) = repeat(times) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    @Test
    fun upFromTheBottomWalksBackToTheToggle() {
        start()
        compose.onNodeWithTag(KidsProfileKeys.KIDS).assertIsFocused()
        // the toggle, Daily play time, Change PIN, then the 40 games
        press(KeyEvent.KEYCODE_DPAD_DOWN, 2 + games.size)
        compose.onNodeWithTag(KidsProfileKeys.game("g49")).assertIsFocused()

        press(KeyEvent.KEYCODE_DPAD_UP, games.size - 1)
        compose.onNodeWithTag(KidsProfileKeys.game("g10")).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_UP, 2)
        compose.onNodeWithTag(KidsProfileKeys.LIMIT).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(KidsProfileKeys.KIDS).assertIsFocused()
        // the top stays the top
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(KidsProfileKeys.KIDS).assertIsFocused()
    }

    @Test
    fun heldUpWalksBackToTheToggle() {
        start()
        press(KeyEvent.KEYCODE_DPAD_DOWN, 2 + games.size)
        // a held Up: the repeats come without the list settling in between
        compose.runOnUiThread {
            repeat(games.size + 2) {
                router.onKeyDown(KeyEvent.KEYCODE_DPAD_UP)
                router.onKeyUp(KeyEvent.KEYCODE_DPAD_UP)
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag(KidsProfileKeys.KIDS).assertIsFocused()
    }

}
