package dev.odinportal.lumen.home.launch

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import dev.odinportal.lumen.home.ui.CLOSING_COLLAPSE_MS
import dev.odinportal.lumen.home.ui.CLOSING_RETURN_ART_TAG
import dev.odinportal.lumen.home.ui.CLOSING_SCREEN_TAG
import dev.odinportal.lumen.home.ui.ClosingScreenHost
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.shell.LaunchCoverPort
import dev.odinportal.lumen.home.shell.LaunchOrigin
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.theme.LumenTheme
import dev.odinportal.lumen.home.ui.GameView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w800dp-h450dp")
class LaunchExpansionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun launchCoverExpandsFromOriginBoundsToFullScreen() {
        compose.mainClock.autoAdvance = false
        val game = GameView(fakeGame(1, GameSource.ANDROID_NATIVE), null)
        val origin = LaunchOrigin(
            leftPx = 120f,
            topPx = 180f,
            widthPx = 200f,
            heightPx = 200f,
            cornerPx = 14f,
            wide = false,
        )
        var density = 1f
        compose.setContent {
            density = LocalDensity.current.density
            LumenTheme(settings = UiSettings(), reducedMotion = false) {
                Box(Modifier.size(800.dp, 450.dp)) {
                    LaunchCover(
                        game = game,
                        fadeIn = true,
                        revealing = false,
                        reducedMotion = false,
                        origin = origin,
                        onBlack = {},
                    )
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        val startBounds = compose.onNodeWithTag(LAUNCH_EXPANDING_TILE_TAG).getBoundsInRoot()
        assertEquals(origin.widthPx / density, startBounds.right.value - startBounds.left.value, 2f)
        assertEquals(origin.heightPx / density, startBounds.bottom.value - startBounds.top.value, 2f)

        compose.mainClock.advanceTimeBy(180L)
        val quarterBounds = compose.onNodeWithTag(LAUNCH_EXPANDING_TILE_TAG).getBoundsInRoot()
        val fraction = (quarterBounds.width.value - origin.widthPx / density) / (800f - origin.widthPx / density)
        assertEquals("opening follows the reverse of the closing ease at 180 ms", 0.146f, fraction, 0.04f)

        compose.mainClock.advanceTimeBy(LaunchCoverTiming.EXPAND_MS.toLong() + 32L)
        val endBounds = compose.onNodeWithTag(LAUNCH_EXPANDING_TILE_TAG).getBoundsInRoot()
        assertEquals(800f, endBounds.right.value - endBounds.left.value, 2f)
        assertEquals(450f, endBounds.bottom.value - endBounds.top.value, 2f)
        assertEquals(0f, endBounds.left.value, 2f)
        assertEquals(0f, endBounds.top.value, 2f)
    }

    @Test
    fun reducedMotionSkipsTileExpansion() {
        val game = GameView(fakeGame(2, GameSource.ANDROID_NATIVE), null)
        val origin = LaunchOrigin(100f, 100f, 200f, 200f, 14f, wide = false)
        compose.setContent {
            LumenTheme(settings = UiSettings(reducedMotion = true), reducedMotion = true) {
                Box(Modifier.size(800.dp, 450.dp)) {
                    LaunchCover(
                        game = game,
                        fadeIn = true,
                        revealing = false,
                        reducedMotion = true,
                        origin = origin,
                        onBlack = {},
                    )
                }
            }
        }
        compose.onNodeWithTag(LAUNCH_EXPANDING_TILE_TAG).assertDoesNotExist()
    }

    @Test
    fun controllerPassesOriginToOverlayCover() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        try {
            var capturedOrigin: LaunchOrigin? = null
            val cover = object : LaunchCoverPort {
                override fun canCoverGames() = true
                override fun isTurnedOn() = true
                override fun show(game: GameView, launch: () -> Boolean, onCancel: (Boolean) -> Unit, onShowing: () -> Unit) {
                    launch()
                }
                override fun show(
                    game: GameView,
                    origin: LaunchOrigin?,
                    launch: () -> Boolean,
                    onCancel: (Boolean) -> Unit,
                    onShowing: () -> Unit,
                ) {
                    capturedOrigin = origin
                    launch()
                }
                override fun dismissNow() = Unit
                override fun openWatchSettings() = false
            }
            val game = fakeGame(1, GameSource.ANDROID_NATIVE)
            val shell = FakeShell(games = listOf(game), scope = scope, launchCover = cover)
            val controller = ShellController(shell.deps, startWithOnboarding = false)
            val origin = LaunchOrigin(50f, 80f, 220f, 220f, 14f, wide = false)

            controller.launch(game, origin = origin)
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals(origin, capturedOrigin)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun inAppFallbackWaitsForExpansionBeforeStartingGame() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        try {
            val game = fakeGame(1, GameSource.ANDROID_NATIVE)
            val shell = FakeShell(games = listOf(game), scope = scope)
            shell.settings.state.value = UiSettings(reducedMotion = false)
            val controller = ShellController(shell.deps, startWithOnboarding = false)
            val origin = LaunchOrigin(50f, 80f, 220f, 220f, 14f, wide = false)

            controller.launch(game, origin = origin)
            shadowOf(Looper.getMainLooper()).idle()

            assertNotNull(controller.launchingGame)
            assertEquals(origin, controller.launchingOrigin)
            assertTrue(shell.launcher.launched.isEmpty())

            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(LaunchCoverTiming.EXPAND_MS.toLong() + 50L))

            assertEquals(listOf(game), shell.launcher.launched)
            controller.onLumenResumed()
            assertNull(controller.launchingGame)
            assertNull(controller.launchingOrigin)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun closingScreenCollapsesWhenDismissed() {
        compose.mainClock.autoAdvance = false
        val game = GameView(fakeGame(3, GameSource.ANDROID_NATIVE), null)
        val origin = LaunchOrigin(leftPx = 120f, topPx = 180f, widthPx = 300f, heightPx = 150f, cornerPx = 14f, wide = true)
        var closing by mutableStateOf<GameView?>(game)
        var density = 1f
        compose.setContent {
            density = LocalDensity.current.density
            LumenTheme(settings = UiSettings(), reducedMotion = false) {
                Box(Modifier.size(800.dp, 450.dp)) {
                    ClosingScreenHost(closing, origin = { origin })
                }
            }
        }
        compose.mainClock.advanceTimeBy(360L)
        compose.onNodeWithTag(CLOSING_SCREEN_TAG).assertExists()

        closing = null
        compose.mainClock.advanceTimeBy(180L)
        val bounds = compose.onNodeWithTag(CLOSING_RETURN_ART_TAG).getBoundsInRoot()
        val width = bounds.right.value - bounds.left.value
        val height = bounds.bottom.value - bounds.top.value
        val fraction = (800f - width) / (800f - origin.widthPx / density)
        assertEquals("closing matches the opening ease at 180 ms", 0.146f, fraction, 0.04f)
        assertTrue("artwork is moving towards the wide origin", width > origin.widthPx / density && width < 800f)
        assertTrue("artwork is shrinking vertically", height > origin.heightPx / density && height < 450f)

        compose.mainClock.advanceTimeBy(CLOSING_COLLAPSE_MS.toLong())
        compose.onNodeWithTag(CLOSING_SCREEN_TAG).assertDoesNotExist()
    }
}
