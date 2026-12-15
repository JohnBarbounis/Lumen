package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import dev.odinportal.lumen.home.theme.LumenSpacing

/**
 * Spotlight with only two games (All · Installed): the focused game rests in the anchor slot as in a long row.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class SpotlightShortRowTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var router: InputRouter

    private fun start() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val shell = FakeShell(games = listOf(fakeGame(1), fakeGame(2).copy(title = "Honkai: Star Rail")), scope = scope)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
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
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    private fun x(tag: String): Float = compose.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot.x

    @Test
    fun theLastOfTwoGamesRestsInTheAnchorSlotWithoutADuplicateTitle() {
        start()
        // the cards at the start of the row: with the third one focused the row is unscrolled and it rests in the anchor slot
        repeat(12) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
        val cardTags = compose.onAllNodes(SemanticsMatcher("a card") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("card:") == true })
            .fetchSemanticsNodes().sortedBy { it.positionInRoot.x }.map { it.config[SemanticsProperties.TestTag] }
        assertTrue("at least three cards: $cardTags", cardTags.size >= LumenSpacing.SPOTLIGHT_ANCHOR_SLOT + 1)
        repeat(LumenSpacing.SPOTLIGHT_ANCHOR_SLOT) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        val slotTag = cardTags[LumenSpacing.SPOTLIGHT_ANCHOR_SLOT]
        compose.onNodeWithTag(slotTag).assertIsFocused()
        val slotX = x(slotTag)
        compose.onNodeWithTag(SPOTLIGHT_TITLE_TAG).assertExists()

        repeat(cardTags.size - LumenSpacing.SPOTLIGHT_ANCHOR_SLOT + 1) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        compose.onNodeWithTag(HomeKeys.tile("g2")).assertIsFocused()
        assertEquals("the last game rests in the anchor slot", slotX, x(HomeKeys.tile("g2")), 2f)
        compose.onNodeWithTag(SPOTLIGHT_TITLE_TAG).assertDoesNotExist()
        compose.onNodeWithTag(HomeKeys.SPOTLIGHT_NAME).assertExists()
    }
}
