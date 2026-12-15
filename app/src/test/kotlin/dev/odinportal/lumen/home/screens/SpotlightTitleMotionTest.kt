package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Section card titles stay at their resting position as the Spotlight row moves. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class SpotlightTitleMotionTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var router: InputRouter

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val shell = FakeShell(games = (1..20).map { fakeGame(it) }, scope = scope)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        shell.settings.state.value = shell.settings.state.value.copy(reducedMotion = false)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { shell.preferences.swapConfirmBack.value })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = false) }
        compose.waitForIdle()
        repeat(10) {
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            compose.mainClock.advanceTimeBy(1_000)
        }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        router.reset()
        scope.cancel()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
    }

    private fun titleLeft(): Float = compose.onNodeWithTag(SPOTLIGHT_TITLE_TAG).fetchSemanticsNode().boundsInRoot.left

    @Test
    fun aCardTitleMovesToItsRestingPositionWithoutSliding() {
        val first = titleLeft()
        compose.mainClock.autoAdvance = false
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        val xs = mutableListOf<Float>()
        repeat(75) {
            compose.mainClock.advanceTimeBy(8)
            xs += titleLeft()
        }
        val rest = xs.last()
        assertTrue("the title stays at its resting x: $xs", xs.all { kotlin.math.abs(it - rest) < 0.5f })
        assertTrue("the next card is further right", rest > first)
        compose.mainClock.autoAdvance = true
    }

    private fun titleInk(): Int {
        val pixels = compose.onNodeWithTag(SPOTLIGHT_TITLE_TAG).captureToImage().toPixelMap()
        var ink = 0
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val c = pixels[x, y]
            if (c.red > 0.3f && c.green > 0.3f && c.blue > 0.3f) ink++
        }
        return ink
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theCardTitleIsHiddenFromTheFrameFocusMovesUntilItsDelay() {
        assertTrue("the resting title is drawn", titleInk() > 20)
        compose.mainClock.autoAdvance = false
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        val inks = mutableListOf<Int>()
        repeat(14) {
            compose.mainClock.advanceTimeByFrame()
            inks += titleInk()
        }
        assertTrue("hidden for its 230 ms delay: $inks", inks.all { it == 0 })
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue("then drawn at rest", titleInk() > 20)
    }
}
