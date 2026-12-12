package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.core.metadata.Trailer
import dev.odinportal.lumen.home.fakes.FakeMetadataRepository
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.FakeTrailerPlayers
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.media.TrailerPolicy
import dev.odinportal.lumen.home.media.TrailerState
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class SpotlightTrailerCardTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter
    private lateinit var shell: FakeShell
    private lateinit var metadata: FakeMetadataRepository

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        // The first game has no trailer: its wide grid must still expand.
        val trailers = (1..4).associate { i ->
            "g$i" to GameMetadata(
                gameId = "g$i",
                wideGridUri = "file:///test/g$i.webp",
                trailers = if (i == 1) emptyList() else listOf(Trailer("Trailer", null, "https://example.test/g$i.mpd", null, null)),
            )
        }
        metadata = FakeMetadataRepository(trailers)
        shell = FakeShell(
            // (g2 and g3 have been played: L2's Recently played row starts on g2, in the tile g1 had in All)
            games = (1..4).map { fakeGame(it).let { g -> if (it == 2 || it == 3) g.copy(lastPlayedAtMillis = 5_000L - it) else g } },
            scope = scope,
            metadata = metadata,
            trailerPolicy = TrailerPolicy(delayMillis = 0L),
            trailerPlayers = FakeTrailerPlayers(autoFirstFrame = true),
        )
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        // the row g1..g4 (by name: Last played would put the played g2 and g3 first)
        shell.preferences.setSpotlightOrder(dev.odinportal.lumen.home.shell.SpotlightOrder.NAME)
        // (trailers autoplay only with full motion)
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
        compose.waitForIdle()
    }

    private fun playingGame(): String? = (controller.trailers.state as? TrailerState.Playing)?.request?.gameId

    @Test
    fun artworkExpandsImmediatelyForEachGameWithoutStartingATrailer() {
        compose.onNodeWithTag("tile:g1").assertIsFocused()
        compose.onNodeWithTag(expandedArtworkTag("g1")).assertExists()
        val tile = compose.onNodeWithTag("tile:g1").fetchSemanticsNode().boundsInRoot
        val artwork = compose.onNodeWithTag(expandedArtworkTag("g1")).fetchSemanticsNode().boundsInRoot
        assertTrue("the selected artwork is larger than the focused tile", artwork.width > tile.width * 1.15f)
        assertEquals("the artwork keeps the wide grid's proportions", 920f / 430f, artwork.width / artwork.height, 0.02f)
        val nextTile = compose.onNodeWithTag("tile:g2").fetchSemanticsNode().boundsInRoot
        assertTrue("the next tile clears the wide artwork", nextTile.left >= artwork.right)
        assertNull(playingGame())

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(HomeKeys.PILL_PLAY).assertIsFocused()
        compose.onNodeWithTag(expandedArtworkTag("g1")).assertDoesNotExist()

        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag("tile:g1").assertIsFocused()
        compose.onNodeWithTag(expandedArtworkTag("g1")).assertExists()

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            router.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT)
            router.onKeyUp(KeyEvent.KEYCODE_DPAD_RIGHT)
        }
        compose.mainClock.advanceTimeBy(16)
        compose.onNodeWithTag("tile:g2").assertIsFocused()
        compose.onNodeWithTag(expandedArtworkTag("g2")).assertExists()
        compose.onNodeWithTag(expandedArtworkTag("g1")).assertExists()
        assertNull(playingGame())
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithTag(expandedArtworkTag("g1")).assertDoesNotExist()
    }

    @Test
    fun fadingArtworkFollowsItsTileOnALeftMove() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag(expandedArtworkTag("g2")).assertExists()

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            router.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT)
            router.onKeyUp(KeyEvent.KEYCODE_DPAD_LEFT)
        }
        var closingFrames = 0
        var lastTileLeft = 0f
        repeat(40) { frame ->
            compose.mainClock.advanceTimeByFrame()
            val tileLeft = compose.onNodeWithTag("tile:g2").fetchSemanticsNode().boundsInRoot.left
            lastTileLeft = tileLeft
            val card = compose.onAllNodesWithTag(expandedArtworkTag("g2")).fetchSemanticsNodes().singleOrNull() ?: return@repeat
            closingFrames++
            assertEquals("the closing card's left edge on its tile at frame $frame", tileLeft, card.boundsInRoot.left, 1f)
            // a game without art shows the same fallback face as its tile, never an empty glass card
            assertTrue(
                "the tile's face in the closing card at frame $frame",
                compose.onAllNodes(hasText("Game 2") and hasAnyAncestor(hasTestTag(expandedArtworkTag("g2")))).fetchSemanticsNodes().isNotEmpty(),
            )
        }
        assertTrue("the artwork faded over several frames ($closingFrames)", closingFrames >= 5)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithTag("tile:g1").assertIsFocused()
        assertEquals("the tile came to rest where the card ended", lastTileLeft, compose.onNodeWithTag("tile:g2").fetchSemanticsNode().boundsInRoot.left, 1f)
    }

    @Test
    fun aFilterChangeDoesNotLeaveArtworkOnTheWrongRow() {
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag(expandedArtworkTag("g1")).assertExists()

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            router.onKeyDown(KeyEvent.KEYCODE_BUTTON_L2) // All games -> Recently played
            router.onKeyUp(KeyEvent.KEYCODE_BUTTON_L2)
        }
        var newRowFrames = 0
        repeat(20) { frame ->
            compose.mainClock.advanceTimeByFrame()
            // (from the first frame the new row is composed in: g1 isn't in Recently played)
            if (compose.onAllNodesWithTag("tile:g1").fetchSemanticsNodes().isNotEmpty()) return@repeat
            newRowFrames++
            val cards = compose.onAllNodesWithTag(expandedArtworkTag("g1")).fetchSemanticsNodes().size
            assertEquals("g1's card on the new row at frame $frame", 0, cards)
        }
        assertTrue("the new row showed", newRowFrames > 10)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithTag("tile:g2").assertIsFocused()
    }

    @Test
    fun theArtworkOptionCanBeChangedWithoutEnablingTrailers() {
        compose.onNodeWithTag(expandedArtworkTag("g1")).assertExists()
        compose.runOnUiThread {
            shell.settings.state.value = shell.settings.state.value.let { it.copy(spotlight = it.spotlight.copy(expandedArtwork = false)) }
        }
        compose.waitForIdle()
        compose.onNodeWithTag(expandedArtworkTag("g1")).assertDoesNotExist()
        assertNull(playingGame())
        compose.runOnUiThread {
            shell.settings.state.value = shell.settings.state.value.let { it.copy(spotlight = it.spotlight.copy(expandedArtwork = true)) }
        }
        compose.waitForIdle()
        compose.onNodeWithTag(expandedArtworkTag("g1")).assertExists()
        assertNull(playingGame())
    }

    @Test
    fun rapidSelectionShowsTheLatestArtworkWithoutWaiting() {
        compose.mainClock.autoAdvance = false
        repeat(3) {
            compose.runOnUiThread {
                router.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT)
                router.onKeyUp(KeyEvent.KEYCODE_DPAD_RIGHT)
            }
            compose.mainClock.advanceTimeBy(16)
        }
        compose.onNodeWithTag("tile:g4").assertIsFocused()
        compose.onNodeWithTag(expandedArtworkTag("g4")).assertExists()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag(expandedArtworkTag("g1")).assertDoesNotExist()
        compose.onNodeWithTag(expandedArtworkTag("g2")).assertDoesNotExist()
        compose.onNodeWithTag(expandedArtworkTag("g3")).assertDoesNotExist()
        assertNull(playingGame())
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun gameWithoutWideGridKeepsItsNormalTile() {
        compose.runOnUiThread {
            metadata.state.value = metadata.state.value.toMutableMap().apply {
                this["g2"] = getValue("g2").copy(wideGridUri = null)
            }
        }
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag("tile:g2").assertIsFocused()
        compose.onNodeWithTag(expandedArtworkTag("g2")).assertDoesNotExist()
        compose.onNodeWithTag(expandedArtworkTag("g1")).assertDoesNotExist()
    }
}
