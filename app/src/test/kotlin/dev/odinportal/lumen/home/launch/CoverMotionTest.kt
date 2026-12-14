package dev.odinportal.lumen.home.launch

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.theme.LumenTheme
import dev.odinportal.lumen.home.ui.hintTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/** The launch cover's art never comes to rest (it looked frozen once its zoom reached the top), and reduced motion holds it still. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CoverMotionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun cancelHintCanBeTappedAndUsesTheBackButton() {
        var cancels = 0
        compose.setContent {
            LumenTheme(settings = dev.odinportal.lumen.core.settings.UiSettings(), reducedMotion = true) {
                LaunchCancelHint(swapped = false, onCancel = { cancels++ })
            }
        }
        compose.onNodeWithText("Cancel").assertExists()
        compose.onNodeWithTag(hintTag(InputAction.BACK)).performTouchInput { click() }
        assertEquals(1, cancels)
    }

    @Test
    fun coverPassesTouchesOutsideItsCancelableHint() {
        val flags = launchCoverWindowParams().flags
        assertTrue(flags and android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        val manager = context.getSystemService(android.view.WindowManager::class.java)
        var cancels = 0
        val target = CoverCancelTouchTarget(context, manager) { cancels++ }
        target.show(android.graphics.Rect(700, 400, 800, 450))
        val params = target.view.layoutParams as android.view.WindowManager.LayoutParams
        assertEquals(700, params.x)
        assertEquals(400, params.y)
        assertEquals(100, params.width)
        assertEquals(50, params.height)
        assertEquals(0, params.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        target.view.performClick()
        assertEquals(1, cancels)
        target.show(android.graphics.Rect(650, 400, 800, 450))
        assertEquals(150, target.view.layoutParams.width)
        target.remove()
        target.remove()
        assertTrue(!target.view.isAttachedToWindow)
    }

    @Test
    fun theDriftNeverStandsStill() {
        // over three full swings, every 100 ms moves the zoom or the pan visibly
        val step = 100f
        var t = 0f
        while (t < 3 * CoverDrift.PERIOD_MS) {
            val moved = abs(CoverDrift.scale(t + step) - CoverDrift.scale(t)) * 1920 +
                abs(CoverDrift.pan(t + step) - CoverDrift.pan(t)) * 1920
            assertTrue("still at $t ms", moved > 0.05f)
            t += step
        }
    }

    @Test
    fun theDriftKeepsWithinSelenesZoomAndNeverShowsTheArtsEdge() {
        var t = 0f
        while (t < CoverDrift.PERIOD_MS) {
            val zoom = CoverDrift.scale(t)
            assertTrue(zoom in 1f..1.1001f)
            // the pan stays within the overscan the zoom gives on each side
            assertTrue("edge shows at $t ms", abs(CoverDrift.pan(t)) <= (zoom - 1f) / 2f)
            t += 50f
        }
        assertEquals("seamless when the swing starts over", CoverDrift.scale(0f), CoverDrift.scale(CoverDrift.PERIOD_MS.toFloat()), 1e-4f)
    }

    @Test
    fun theCoverKeepsMovingPastTheOldEndOfItsDrift() {
        compose.mainClock.autoAdvance = false
        lateinit var motion: CoverMotion
        compose.setContent { motion = rememberCoverMotion(reducedMotion = false) }
        compose.mainClock.advanceTimeBy(LaunchCoverTiming.ART_DRIFT_MS + 1_000L)
        val zoom = motion.zoom
        val pan = motion.pan
        val pulse = motion.pulse
        compose.mainClock.advanceTimeBy(700L)
        assertNotEquals(zoom, motion.zoom)
        assertNotEquals(pan, motion.pan)
        assertEquals("the logo stays steady (user, 2026-12-07)", 1f, motion.pulse)
        assertEquals(pulse, motion.pulse)
        compose.mainClock.advanceTimeBy(3L * CoverDrift.PERIOD_MS)
        val later = motion.zoom
        compose.mainClock.advanceTimeBy(700L)
        assertNotEquals("still drifting minutes later", later, motion.zoom)
    }

    @Test
    fun reducedMotionHoldsTheCoverStill() {
        compose.mainClock.autoAdvance = false
        lateinit var motion: CoverMotion
        compose.setContent { motion = rememberCoverMotion(reducedMotion = true) }
        for (i in 0 until 5) {
            compose.mainClock.advanceTimeBy(9_000L)
            assertEquals(1f, motion.zoom)
            assertEquals(0f, motion.pan)
            assertEquals(1f, motion.pulse)
        }
    }
}
