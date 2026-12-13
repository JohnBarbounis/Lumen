package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.retro.GameAchievement
import dev.odinportal.lumen.core.retro.GameAchievements
import dev.odinportal.lumen.core.retro.AchievementInfo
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Selene's Collection achievements block (`Main.xaml:192-268`). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class LibraryAchievementsTest {
    @get:Rule
    val compose = createComposeRule()

    private var scope: CoroutineScope? = null
    private lateinit var router: InputRouter

    private val rom = dev.odinportal.lumen.home.fakes.fakeRom(1, "A ROM")

    private fun achievement(name: String, unlocked: Boolean) =
        GameAchievement(AchievementInfo(name, name, "", null, null, false, 50.0), unlocked, 0L)

    private fun set(gameId: String, unlocked: Int, total: Int) =
        AchievementSet(gameId, 1, "t", List(total) { achievement("a$it", it < unlocked) })

    @After
    fun tearDown() {
        if (scope != null) router.reset()
        scope?.cancel()
    }

    private fun start(retro: dev.odinportal.lumen.home.fakes.FakeRetroAchievements) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { this.scope = it }
        val shell = FakeShell(games = listOf(rom, fakeGame(2)), scope = scope, retro = retro)
        shell.preferences.setHomeMode(HomeMode.SHELF)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    @Test
    fun theCountRoundsItsPercentAndKnowsWhenItIsComplete() {
        val partial = libraryAchievements(listOf(set("g", 1, 3)), "g")!!
        assertEquals(1, partial.unlocked)
        assertEquals(3, partial.total)
        assertEquals("33%", partial.percentText)
        assertFalse(partial.complete)
        val done = libraryAchievements(listOf(set("g", 4, 4)), "g")!!
        assertEquals("100%", done.percentText)
        assertEquals(1f, done.share)
        assertTrue(done.complete)
        assertEquals("67%", LibraryAchievementCount(2, 3).percentText)
    }

    @Test
    fun noDataHidesTheBlock() {
        assertNull(libraryAchievements(emptyList(), "g"))
        assertNull(libraryAchievements(listOf(set("other", 1, 2)), "g"))
        assertNull(libraryAchievements(listOf(set("g", 0, 0)), "g"))
        assertNull(libraryAchievements(listOf(set("g", 1, 2)), null))
    }

    @Test
    fun aRomShowsItsAchievementsAndAGameWithoutNone() {
        val set = GameAchievements(listOf(achievement("a", true), achievement("b", false)), playerKnown = true, playerError = null)
        start(dev.odinportal.lumen.home.fakes.fakeRetroWith(rom, set))
        compose.onNodeWithTag("cover:${rom.id}").assertIsFocused()
        compose.onNodeWithTag(LIBRARY_ACHIEVEMENTS_TAG).assertExists()
        compose.onNodeWithText("ACHIEVEMENTS").assertExists()
        compose.onNodeWithText(" / 2").assertExists()
        compose.onNodeWithText("50%").assertExists()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag("cover:g2").assertIsFocused()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        compose.onNodeWithTag(LIBRARY_ACHIEVEMENTS_TAG).assertDoesNotExist()
    }

    @Test
    fun signedOutThereIsNoBlock() {
        start(dev.odinportal.lumen.home.fakes.FakeRetroAchievements())
        compose.onNodeWithTag(LIBRARY_ACHIEVEMENTS_TAG).assertDoesNotExist()
    }
}

class LibraryEdgeFadeTest {
    @Test
    fun theFadeCoversTwoHundredAtEachEdgeOfAWideRow() {
        assertEquals(0.1f, rowEdgeFadeStop(2000f, 200f)!!, 1e-6f)
        assertEquals(200f / 1536f, rowEdgeFadeStop(1536f, 200f)!!, 1e-6f)
    }

    @Test
    fun aNarrowRowHasNoFade() {
        assertNull(rowEdgeFadeStop(600f, 200f))
        assertNull(rowEdgeFadeStop(0f, 200f))
    }
}
