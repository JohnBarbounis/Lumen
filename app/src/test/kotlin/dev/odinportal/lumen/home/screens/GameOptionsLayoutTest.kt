package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.settings.MediaConsent
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.core.library.Integrations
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

/**
 * Game options at the device's 1920 x 1080 (QA 2026-12-05): the eight rows of a Steam game not installed fit, so none is
 * ever cut off under the title; a longer list scrolls a whole row at a time, never leaving one half shown at its top.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w840dp-h480dp-land-369dpi")
class GameOptionsLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var router: InputRouter

    private fun start(manual: Boolean = false) {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val game = fakeGame(1, GameSource.GAMENATIVE).copy(id = "gamenative:STEAM:620", installState = InstallState.NOT_INSTALLED, isManual = manual)
        val shell = FakeShell(games = listOf(game), scope = scope)
        shell.systemActions.packages = setOf(Integrations.PULSE_PACKAGE)
        shell.mediaStorage.state.value = MediaDownloads(consent = MediaConsent.ALLOWED)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.runOnUiThread { controller.navigate(Destination.GameOptions(game.id)) }
        settle()
    }

    @After
    fun tearDown() {
        if (!::router.isInitialized) return
        router.reset()
        scope.cancel()
    }

    private fun settle() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_500L)
        compose.waitForIdle()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        settle()
    }

    private fun rows(): List<SemanticsNode> {
        val matcher = SemanticsMatcher("an option row") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("$GAME_OPTION_TAG:") == true }
        return compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes()
            .sortedBy { it.config[SemanticsProperties.TestTag].substringAfterLast(':').toInt() }
    }

    /** No row is cut off under the title: each starts in the list or is out of it above ([allShown]: every row whole). */
    private fun assertNoRowCut(what: String, allShown: Boolean) {
        val list = compose.onNodeWithTag(GAME_OPTIONS_LIST_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val top = list.positionInRoot.y
        val bottom = top + list.size.height
        rows().forEachIndexed { i, row ->
            val rowTop = row.positionInRoot.y
            val rowBottom = rowTop + row.size.height
            if (allShown) assertTrue("$what: row $i ($rowTop..$rowBottom) is whole in the list ($top..$bottom)", rowTop >= top - 0.5f && rowBottom <= bottom + 0.5f)
            // (the next row may show in part at the bottom, as in any list that scrolls)
            else assertTrue("$what: row $i ($rowTop..$rowBottom) is not cut off at the list's top ($top)", rowTop >= top - 0.5f || rowBottom <= top + 0.5f)
        }
    }

    private fun rowWhole(i: Int): Boolean {
        val list = compose.onNodeWithTag(GAME_OPTIONS_LIST_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val row = rows()[i]
        return row.positionInRoot.y >= list.positionInRoot.y - 0.5f &&
            row.positionInRoot.y + row.size.height <= list.positionInRoot.y + list.size.height + 0.5f
    }

    @Test
    fun nineRowsUseTheHeightAndNoneIsCutUnderTheTitle() {
        start()
        assertEquals(10, rows().size)
        // the list takes the room down to the hint bar, not just Selene's 680: on the device its rows fit in it
        val perSu = compose.onRoot().fetchSemanticsNode().size.height / 1080f
        val list = compose.onNodeWithTag(GAME_OPTIONS_LIST_TAG, useUnmergedTree = true).fetchSemanticsNode()
        assertTrue("the list is ${list.size.height} px high", list.size.height > 680f * perSu)
        assertNoRowCut("first row", allShown = false)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("on the second row, the first is whole", rowWhole(0))
        assertNoRowCut("second row", allShown = false)
        for (step in 2..8) {
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            assertTrue(rowWhole(step))
            assertNoRowCut("row $step", allShown = false)
        }
        repeat(8) { press(KeyEvent.KEYCODE_DPAD_UP) }
        assertTrue(rowWhole(0))
        assertNoRowCut("back on the first row", allShown = false)
    }

    @Test
    fun theScrollStopsOnWholeRows() {
        // rows 100 high, 8 apart, a 330 view
        val rows = (0 until 6).map { i -> (i * 108) until (i * 108 + 100) }
        assertEquals("in view: no scroll", 0, optionScrollTarget(rows, 2, 0, 330))
        assertEquals("down to row 3: on to row 1's top", 108, optionScrollTarget(rows, 3, 0, 330))
        assertEquals("down to the last row: row 3's top, past the rows' end", 324, optionScrollTarget(rows, 5, 216, 330))
        assertEquals("up above the view: the row at the top", 108, optionScrollTarget(rows, 1, 324, 330))
    }

    @Test
    fun aLongerListScrollsAWholeRowAtATime() {
        start(manual = true)
        val n = rows().size
        for (step in 1 until n) {
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            assertTrue(rowWhole(step))
            assertNoRowCut("down to row $step", allShown = false)
        }
        for (step in n - 2 downTo 0) {
            press(KeyEvent.KEYCODE_DPAD_UP)
            assertTrue(rowWhole(step))
            assertNoRowCut("up to row $step", allShown = false)
        }
    }
}
