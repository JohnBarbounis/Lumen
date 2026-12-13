package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import dev.odinportal.lumen.core.library.GameArtwork
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.theme.LumenColors
import dev.odinportal.lumen.home.ui.GlideTargetKey
import dev.odinportal.lumen.home.ui.SPOTLIGHT_CARD_FACE_TAG
import dev.odinportal.lumen.home.ui.SPOTLIGHT_CARD_FILL_ALPHA
import dev.odinportal.lumen.home.ui.spotlightCardFill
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Spotlight's row takes the PS5's gliding outline (A3), and its section cards are see-through (A12). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class SpotlightGlideTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val games = (1..8).map { fakeGame(it).copy(artwork = GameArtwork(coverUri = "file:///missing/g$it.png")) }
        val shell = FakeShell(games = games, scope = scope)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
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
        compose.waitForIdle()
    }

    /** The focused item's tag and the key it reports to a gliding outline (null: it has none). */
    private fun focusedGlide(): Pair<String?, Any?> {
        val node = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes().single()
        return node.config.getOrNull(SemanticsProperties.TestTag) to node.config.getOrNull(GlideTargetKey)
    }

    @Test
    fun theFocusedGameTileReportsToTheRowsOutline() {
        val (tag, key) = focusedGlide()
        assertTrue("a game tile has the focus: $tag", tag?.startsWith("tile:") == true)
        assertEquals(tag, key)
    }

    @Test
    fun theOutlineGoesWithTheFocusAlongTheRowAndOntoTheCards() {
        val seen = mutableSetOf<String>()
        fun check() {
            val (tag, key) = focusedGlide()
            assertEquals("$tag reports to the outline", tag, key)
            tag?.let { seen += it }
        }
        repeat(2) {
            check()
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
        }
        repeat(8) {
            check()
            press(KeyEvent.KEYCODE_DPAD_LEFT)
        }
        assertTrue("reached a section card: $seen", seen.any { SpotlightCard.ofKey(it) != null })
        assertTrue("passed game tiles: $seen", seen.count { it.startsWith("tile:") } >= 2)
    }

    @Test
    fun everyItemInTheRowHasTheOutline() {
        val glideNodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(GlideTargetKey), useUnmergedTree = true).fetchSemanticsNodes()
        val keys = glideNodes.mapNotNull { it.config.getOrNull(GlideTargetKey) as? String }
        assertTrue("game tiles: $keys", keys.count { it.startsWith("tile:") } >= 2)
        assertTrue("section cards: $keys", keys.any { SpotlightCard.ofKey(it) != null })
    }

    @Test
    fun theSectionCardsAreSeeThrough() {
        assertTrue(compose.onAllNodesWithTag(SPOTLIGHT_CARD_FACE_TAG, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        val fill = spotlightCardFill(LumenColors.Vantablack)
        assertEquals(Color.Black.copy(alpha = SPOTLIGHT_CARD_FILL_ALPHA), fill)
        assertTrue("the backdrop shows through: ${fill.alpha}", fill.alpha in 0.35f..0.45f)
    }
}
