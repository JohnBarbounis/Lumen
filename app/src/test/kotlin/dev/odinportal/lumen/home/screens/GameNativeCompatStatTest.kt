package dev.odinportal.lumen.home.screens

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import dev.odinportal.lumen.core.library.CompatTone
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameNativeVerdict
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.home.fakes.FakeGameNativeCompat
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.theme.LumenColors
import dev.odinportal.lumen.home.ui.GameView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * GameNative's compatibility verdict in the stat rows (Spotlight, Collection, a game's page): only for a GameNative game
 * the list knows, with its label always written beside the coloured dot, and nothing at all otherwise.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class GameNativeCompatStatTest {
    @get:Rule
    val compose = createComposeRule()

    private var scope: CoroutineScope? = null

    @After
    fun tearDown() {
        scope?.cancel()
    }

    private val ballXPit = fakeGame(1, GameSource.GAMENATIVE).copy(
        id = "gamenative:STEAM:2062430",
        title = "BALL x PIT",
        lastPlayedAtMillis = System.currentTimeMillis() - 60_000L,
        totalPlayMillis = 3 * 3_600_000L,
    )
    private val listed = mapOf("STEAM_2062430" to GameNativeVerdict.WORKS)

    private fun start(game: GameEntry, verdicts: Map<String, GameNativeVerdict>, mode: HomeMode, details: Boolean = false): FakeGameNativeCompat {
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { scope = it }
        val compat = FakeGameNativeCompat(verdicts)
        val shell = FakeShell(games = listOf(game, fakeGame(2)), scope = testScope, gameNativeCompat = compat)
        shell.preferences.setHomeMode(mode)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        if (details) compose.runOnUiThread { controller.navigate(Destination.Details(game.id)) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_000L)
        compose.waitForIdle()
        return compat
    }

    private fun assertShown(label: String) {
        compose.onNodeWithText("COMPATIBILITY").assertIsDisplayed()
        compose.onNodeWithText(label).assertIsDisplayed()
        assertEquals(1, compose.onAllNodesWithTag(COMPAT_DOT_TAG, useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    private fun assertHidden() {
        assertTrue(compose.onAllNodesWithText("COMPATIBILITY").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithTag(COMPAT_DOT_TAG, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun spotlightShowsAKnownGameNativeVerdict() {
        val compat = start(ballXPit, listed, HomeMode.SPOTLIGHT)
        assertShown("Plays well")
        assertTrue("the list is asked for", compat.refreshes > 0)
    }

    @Test
    fun collectionShowsAKnownGameNativeVerdict() {
        start(ballXPit, mapOf("STEAM_2062430" to GameNativeVerdict.BROKEN), HomeMode.SHELF)
        assertShown("Broken")
    }

    @Test
    fun aGamesPageShowsAKnownGameNativeVerdict() {
        start(ballXPit, mapOf("STEAM_2062430" to GameNativeVerdict.FIRST_RUN_FRICTION), HomeMode.SPOTLIGHT, details = true)
        assertShown("Playable")
    }

    @Test
    fun aGameNativeGameTheListDoesNotKnowShowsNothing() {
        val compat = start(ballXPit, mapOf("STEAM_1" to GameNativeVerdict.WORKS), HomeMode.SPOTLIGHT)
        assertHidden()
        assertTrue(compat.refreshes > 0)
    }

    @Test
    fun otherSourcesShowNothingAndNeverAskForTheList() {
        // a DroidDeck copy of the same Steam game: the list is GameNative's
        val droidDeck = ballXPit.copy(id = "droiddeck:STEAM:2062430", source = GameSource.DROIDDECK)
        val compat = start(droidDeck, listed, HomeMode.SPOTLIGHT)
        assertHidden()
        assertEquals(0, compat.refreshes)
    }

    @Test
    fun anAndroidGameShowsNothing() {
        val android = ballXPit.copy(id = "android:com.example.ballxpit", source = GameSource.ANDROID_NATIVE)
        val compat = start(android, listed, HomeMode.SHELF)
        assertHidden()
        assertEquals(0, compat.refreshes)
    }

    @Test
    fun theStatListsGainTheVerdictOnlyWhenKnown() {
        val view = GameView(ballXPit, null)
        val captions = { stats: List<dev.odinportal.lumen.home.ui.Stat> -> stats.map { it.caption } }
        assertEquals(listOf("Playtime", "Last played", "Platform"), captions(spotlightStats(view, null, null)))
        assertEquals(listOf("Playtime", "Last played", "Platform", COMPAT_STAT_CAPTION), captions(spotlightStats(view, null, GameNativeVerdict.WORKS)))
        assertEquals(listOf("Playtime", "Last played", "Platform", "Released"), captions(libraryStats(view, null)))
        assertEquals(COMPAT_STAT_CAPTION, libraryStats(view, null, GameNativeVerdict.MIXED).last().caption)
        assertEquals("Mixed", libraryStats(view, null, GameNativeVerdict.MIXED).last().value)
        assertEquals(listOf("Playtime", "Last played", "Platform"), captions(detailsStats(view, null)))
        assertEquals("Likely broken", detailsStats(view, null, GameNativeVerdict.LIKELY_BROKEN).last().value)
        assertNull(compatibilityStat(null))
    }

    @Test
    fun eachToneHasItsThemeColour() {
        val colors = LumenColors.Vantablack
        assertEquals(colors.success, compatColor(CompatTone.GOOD, colors))
        assertEquals(colors.fixed.gold, compatColor(CompatTone.FAIR, colors))
        assertEquals(colors.warning, compatColor(CompatTone.BAD, colors))
        assertEquals(colors.ink60, compatColor(CompatTone.NEUTRAL, colors))
    }
}
