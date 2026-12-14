package dev.odinportal.lumen.home.screens

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A 120-character title stays on screen everywhere a game's name is shown (it ellipsizes or wraps, never runs off). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class LongTitleTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController

    private fun start(mode: HomeMode, destination: Destination? = null) {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = listOf(fakeGame(1).copy(title = LONG)) + (2..3).map { fakeGame(it) }, scope = scope)
        shell.preferences.setHomeMode(mode)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        destination?.let(controller::navigate)
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun assertTitleOnScreen(where: String) {
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val nodes = compose.onAllNodesWithText(LONG.take(40), substring = true).fetchSemanticsNodes()
        assertTrue("$where shows the title", nodes.isNotEmpty())
        nodes.forEach { node ->
            val box = node.boundsInRoot
            assertTrue("$where: the title runs off screen ($box, screen $root)", box.left >= root.left - 1f && box.right <= root.right + 1f)
        }
    }

    @Test
    fun spotlight() {
        start(HomeMode.SPOTLIGHT)
        assertTitleOnScreen("Spotlight")
    }

    @Test
    fun details() {
        start(HomeMode.SPOTLIGHT, Destination.Details("g1"))
        assertTitleOnScreen("Details")
    }

    @Test
    fun gameOptions() {
        start(HomeMode.SPOTLIGHT, Destination.GameOptions("g1"))
        assertTitleOnScreen("Game options")
    }

    private companion object {
        val LONG = "The Extraordinarily Long Adventures of a Very Small Squirrel Who Wanted to See the Whole Wide World " +
            "Before Winter Came 2"
    }
}
