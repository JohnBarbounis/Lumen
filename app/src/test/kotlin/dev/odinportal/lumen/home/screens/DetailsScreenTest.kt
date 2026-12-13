package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.home.fakes.FakeMetadataRepository
import dev.odinportal.lumen.home.fakes.FakeShell
import androidx.compose.ui.test.onNodeWithText
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.detailsSwitch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class DetailsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    private val steamGame = fakeGame(1, GameSource.GAMENATIVE).copy(id = "gamenative:STEAM:620")

    private fun start(gameId: String, metadata: Map<String, GameMetadata> = emptyMap()) {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val shell = FakeShell(games = listOf(steamGame, fakeGame(2)), scope = scope, metadata = FakeMetadataRepository(metadata))
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.runOnUiThread { controller.navigate(Destination.Details(gameId)) }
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
        compose.waitForIdle()
    }

    @Test
    fun steamGamesDoNotShowAchievements() {
        start(steamGame.id)
        compose.onNodeWithTag(DetailsKeys.ACHIEVEMENTS_STAT).assertDoesNotExist()
        press(KeyEvent.KEYCODE_BUTTON_Y)
        assertEquals(Destination.Details(steamGame.id), controller.navigator.current.destination)
    }

    @Test
    fun withoutAchievementsThereIsNoStatAndYDoesNothing() {
        start("g2")
        compose.onNodeWithTag(DetailsKeys.ACHIEVEMENTS_STAT).assertDoesNotExist()
        press(KeyEvent.KEYCODE_BUTTON_Y)
        assertEquals(Destination.Details("g2"), controller.navigator.current.destination)
    }

    /** User, 2026-12-05: the screenshots band ends at the same margin it starts at, no shot sticking out on the right. */
    @Test
    fun theScreenshotsBandHasEqualMarginsAndWholeShots() {
        val shots = (1..8).map { "/art/shot$it.jpg" }
        start("g2", mapOf("g2" to GameMetadata("g2", screenshotUris = shots)))
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val drawn = (0 until 8).mapNotNull { i ->
            // unclipped: where the shot really is, not the part the row lets show
            compose.onAllNodesWithTag(DetailsKeys.media(i)).fetchSemanticsNodes().firstOrNull()?.let { node ->
                androidx.compose.ui.geometry.Rect(node.positionInRoot, androidx.compose.ui.geometry.Size(node.size.width.toFloat(), node.size.height.toFloat()))
            }
        }
        val first = drawn.first()
        val lastWhole = drawn.filter { it.right <= root.right }.last()
        val leftGap = first.left - root.left
        val rightGap = root.right - lastWhole.right
        assertEquals("left $leftGap vs right $rightGap", leftGap, rightGap, 3f)
    }

    /** QA 2026-12-05: with no captures band, "Your activity" starts at the left margin like Screenshots, not mid-screen. */
    @Test
    fun yourActivityStartsAtTheLeftMarginWithoutCaptures() {
        start("g2", mapOf("g2" to GameMetadata("g2", screenshotUris = listOf("/art/shot1.jpg"))))
        val activity = compose.onNodeWithTag(DetailsKeys.ACTIVITY).fetchSemanticsNode().positionInRoot.x
        val screenshots = compose.onNodeWithText("Screenshots").fetchSemanticsNode().positionInRoot.x
        assertEquals(screenshots, activity, 1f)
    }

    @Test
    fun onlyOpeningAndClosingTheGamePageUseItsOwnFade() {
        assertEquals(true, detailsSwitch(Destination.Home, Destination.Details("g1"), forward = true))
        assertEquals(false, detailsSwitch(Destination.Details("g1"), Destination.Home, forward = false))
        assertNull(detailsSwitch(Destination.Details("g1"), Destination.GameOptions("g1"), forward = true))
        assertNull(detailsSwitch(Destination.GameOptions("g1"), Destination.Details("g1"), forward = false))
    }

    @Test
    fun theCriticsAndPlayersScoresShowBesideTheDeveloper() {
        start("g2", mapOf("g2" to GameMetadata("g2", developer = "Studio", criticScore = 88, communityScore = 71)))
        compose.onNodeWithText("Studio").assertExists()
        compose.onNodeWithTag("details:score:Critics").assertExists()
        compose.onNodeWithTag("details:score:Players").assertExists()
        compose.onNodeWithText(" 88").assertExists()
        compose.onNodeWithText(" 71").assertExists()
    }

    @Test
    fun anUnknownScoreHasNoChip() {
        start("g2", mapOf("g2" to GameMetadata("g2", criticScore = 90)))
        compose.onNodeWithTag("details:score:Critics").assertExists()
        compose.onNodeWithTag("details:score:Players").assertDoesNotExist()
    }

    @Test
    fun scoreChipsKeepSelenesOrderAndSkipUnknownScores() {
        assertEquals(listOf("Critics" to 80, "Players" to 70), scoreChips(80, 70))
        assertEquals(listOf("Players" to 70), scoreChips(null, 70))
        assertEquals(emptyList<Pair<String, Int>>(), scoreChips(null, null))
    }
}
