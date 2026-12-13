package dev.odinportal.lumen.home.ui

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import dev.odinportal.lumen.core.library.GameArtwork
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.theme.LumenTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The home's background (Spotlight, Shelf, the Library grid, Details): a new game's picture comes in over the last one,
 * which stays until it is covered, never a dip to black.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class BackgroundStageTest {
    @get:Rule
    val compose = createComposeRule()

    // no art files in tests: the generated colours, shown at once (as a decoded picture would be)
    private fun game(i: Int) = GameView(fakeGame(i).copy(artwork = GameArtwork()), null)

    private fun layers(id: String?) = compose.onAllNodesWithTag(backgroundStageTag(id)).fetchSemanticsNodes().size

    @Test
    fun aNewGamesPictureComesInOverTheOldOneWhichStaysUntilCovered() {
        val shown = mutableStateOf<GameView?>(game(1))
        compose.setContent {
            LumenTheme(UiSettings(reducedMotion = false), reducedMotion = false) {
                BackgroundStage(shown.value, crossfadeMillis = 380)
            }
        }
        compose.waitForIdle()
        assertEquals(1, layers("g1"))
        assertEquals("g1", BackdropProgress.loaded)

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            shown.value = game(2)
            Snapshot.sendApplyNotifications()
        }
        var both = 0
        repeat(30) { frame ->
            compose.mainClock.advanceTimeBy(16)
            val old = layers("g1")
            val new = layers("g2")
            assertTrue("a picture on every frame ($frame)", old + new >= 1)
            assertTrue("the old one isn't dropped before the new one is there ($frame)", new == 1 || old == 1)
            if (old == 1 && new == 1) both++
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue("both while the new one came in: $both frames", both >= 5)
        assertEquals(0, layers("g1"))
        assertEquals(1, layers("g2"))
        assertEquals("g2", BackdropProgress.loaded)
    }

    @Test
    fun theSameGameWithNewDetailsKeepsItsPictureAndNoGameFadesItAway() {
        val shown = mutableStateOf<GameView?>(game(1))
        compose.setContent {
            LumenTheme(UiSettings(reducedMotion = false), reducedMotion = false) {
                BackgroundStage(shown.value, crossfadeMillis = 380)
            }
        }
        compose.waitForIdle()
        // a play-time update makes a new GameView for the same game and picture: no new layer, no fade
        compose.runOnUiThread { shown.value = shown.value!!.copy(entry = shown.value!!.entry.copy(totalPlayMillis = 60_000L)) }
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(32)
        assertEquals(1, layers("g1"))
        assertEquals(0, layers(null))
        compose.mainClock.autoAdvance = true

        compose.runOnUiThread { shown.value = null }
        compose.waitForIdle()
        assertEquals(0, layers("g1"))
    }
}
