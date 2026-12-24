package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.ui.SPOTLIGHT_ARTWORK_HEIGHT
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class SpotlightRowMotionTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = (1..20).map { fakeGame(it) }, scope = scope)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        shell.settings.state.value = shell.settings.state.value.copy(reducedMotion = false)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { shell.preferences.swapConfirmBack.value })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = false) }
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

    private fun left(tag: String): Float = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.left

    @Test
    fun rowEndsCloseToTheButtonGuide() {
        for (height in listOf(864f, 1080f)) {
            val layout = spotlightLayout(1920f, height, bottomRow = true)
            val gap = height - LumenSpacing.HINT_BAR_HEIGHT - (layout.rowTop + SPOTLIGHT_ARTWORK_HEIGHT)
            assertTrue("the row stays close to the button guide: $gap", gap in 5f..15f)
        }
    }

    @Test
    fun rowSitsBelowActionsAndDpadMovesBetweenThem() {
        compose.runOnUiThread {
            shell.settings.state.value = shell.settings.state.value.copy(
                spotlight = shell.settings.state.value.spotlight.copy(bottomRow = true),
            )
        }
        compose.waitForIdle()
        val row = compose.onNodeWithTag("tile:g1").fetchSemanticsNode().boundsInRoot
        val play = compose.onNodeWithTag(HomeKeys.PILL_PLAY).fetchSemanticsNode().boundsInRoot
        assertTrue("the game row is below the actions", row.top > play.bottom)
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(HomeKeys.PILL_PLAY).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("tile:g1").assertIsFocused()
    }

    @Test
    fun rowStartsAboveActionsAndDpadMovesBetweenThem() {
        val row = compose.onNodeWithTag("tile:g1").fetchSemanticsNode().boundsInRoot
        val play = compose.onNodeWithTag(HomeKeys.PILL_PLAY).fetchSemanticsNode().boundsInRoot
        assertTrue("the game row is above the actions", row.bottom < play.top)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(HomeKeys.PILL_PLAY).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag("tile:g1").assertIsFocused()
    }

    @Test
    fun screenshotsDoNotAppearOrReceiveFocusOnHome() {
        compose.runOnUiThread {
            shell.metadata.state.value = mapOf(
                "g1" to GameMetadata(gameId = "g1", screenshotUris = listOf("file:///missing-shot.png")),
            )
        }
        compose.waitForIdle()
        compose.onNodeWithTag("shot:0").assertDoesNotExist()
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag("tile:g1").assertIsFocused()
    }

    @Test
    fun selectedTileGrowsGently() {
        val selected = compose.onNodeWithTag("tile:g1").fetchSemanticsNode().boundsInRoot
        val neighbour = compose.onNodeWithTag("tile:g2").fetchSemanticsNode().boundsInRoot
        val growth = selected.width / neighbour.width
        assertTrue("the focused tile remains distinct without dominating the row: $growth", growth in 1.1f..1.27f)
    }

    @Test
    fun expandedArtworkLeavesSpaceBeforeTheNextTile() {
        compose.runOnUiThread {
            shell.metadata.state.value = mapOf("g2" to GameMetadata(gameId = "g2", wideGridUri = "file:///missing-wide.png"))
        }
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.waitForIdle()
        val art = compose.onNodeWithTag(expandedArtworkTag("g2")).fetchSemanticsNode().boundsInRoot
        val next = compose.onNodeWithTag("tile:g3").fetchSemanticsNode().boundsInRoot
        assertTrue("wide artwork should have breathing room before its neighbour", (next.left - art.right) / art.width > 0.05f)
    }

    @Test
    fun artworkGrowsAsTheNewGameReceivesFocus() {
        compose.runOnUiThread {
            shell.metadata.state.value = mapOf("g2" to GameMetadata(gameId = "g2", wideGridUri = "file:///missing-wide.png"))
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeBy(80)
        compose.onNodeWithTag("tile:g2").assertIsFocused()
        val openingWidth = compose.onNodeWithTag(expandedArtworkTag("g2")).fetchSemanticsNode().boundsInRoot.width
        compose.mainClock.advanceTimeBy(400)
        val openWidth = compose.onNodeWithTag(expandedArtworkTag("g2")).fetchSemanticsNode().boundsInRoot.width
        assertTrue("the artwork continues to grow after focus lands", openWidth > openingWidth * 1.1f)
    }

    @Test
    fun returnOriginTracksTheCurrentlySelectedExpandedArtwork() {
        compose.runOnUiThread {
            shell.metadata.state.value = mapOf("g2" to GameMetadata(gameId = "g2", wideGridUri = "file:///missing-wide.png"))
        }
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.waitForIdle()
        compose.onNodeWithTag("tile:g2").assertIsFocused()
        val wideOrigin = controller.spotlightOrigin("g2")
        assertTrue("selected expanded artwork should be the return origin", wideOrigin?.wide == true)
        assertTrue(wideOrigin!!.widthPx > wideOrigin.heightPx)

        press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.waitForIdle()
        compose.onNodeWithTag("tile:g1").assertIsFocused()
        assertTrue("a game without expanded artwork returns to its tile", controller.spotlightOrigin("g1")?.wide == false)
    }

    /**
     * Selene's Right in the row: the row glides one tile so the newly focused tile ends exactly where the last one
     * rested, moving left only (no overshoot, no correction slide back), while the tile before it slides with the row.
     */
    @Test
    fun rightGlidesTheRowOneTileWithoutOvershoot() {
        // walk past the anchor slot so the row scrolls
        repeat(5) {
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.mainClock.advanceTimeBy(1_000)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("tile:g6").assertIsFocused()
        val slot = left("tile:g6")
        compose.mainClock.autoAdvance = false
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        val next = mutableListOf<Float>()
        val before = mutableListOf<Float>()
        repeat(60) {
            compose.mainClock.advanceTimeBy(8)
            next += left("tile:g7")
            before += left("tile:g6")
        }
        compose.onNodeWithTag("tile:g7").assertIsFocused()
        next.zipWithNext().forEach { (a, b) -> assertTrue("the focused tile only moves left: $next", b <= a + 0.5f) }
        before.zipWithNext().forEach { (a, b) -> assertTrue("the row only moves left: $before", b <= a + 0.5f) }
        assertTrue("it never passes its slot: $next", next.all { it >= slot - 0.5f })
        assertEquals("it rests in the slot the last tile had", slot, next.last(), 1f)
        assertTrue("it has settled by 480 ms: $next", abs(next.last() - slot) < 1f)
    }
}
