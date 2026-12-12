package dev.odinportal.lumen.home.shell

import android.app.Application
import android.os.Looper
import dev.odinportal.lumen.core.launch.LaunchResult
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.session.EndedSession
import dev.odinportal.lumen.core.session.OpenSession
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Now playing, Resume and the play session around a game Lumen started, as Lumen comes and goes. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RunningGameTest {
    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private val game1 = fakeGame(1).copy(packageName = "pkg.one")
    private val game2 = fakeGame(2).copy(packageName = "pkg.two")

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = listOf(game1, game2), scope = scope)
        controller = ShellController(shell.deps, startWithOnboarding = false)
    }

    @After
    fun tearDown() = scope.cancel()

    private fun idle(millis: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    /** The game is launched, then the player presses Home (Lumen as the home app gets the Home intent). */
    private fun launchThenBack(game: dev.odinportal.lumen.core.library.GameEntry = game1) {
        controller.launch(game)
        controller.onLumenPaused()
        shell.processes.clock += 60_000
        controller.onLumenIntent()
        controller.onLumenResumed()
        idle()
    }

    @Test
    fun aGameForceStoppedOutsideLumenIsNoLongerNowPlayingAndItsSessionEnds() {
        shell.processes.running["pkg.one"] = true
        launchThenBack()
        assertEquals("g1", controller.runningGameId)

        // force-stopped from recents' app info, or by `am force-stop`, while Lumen was away
        controller.onLumenPaused()
        shell.processes.running["pkg.one"] = false
        shell.sessionTracker.endedOnResume = listOf(EndedSession("g1", 600_000))
        shell.processes.clock += 60_000
        controller.onLumenResumed()
        idle()

        assertNull(controller.runningGameId)
        assertTrue("end" in shell.gamePause.calls)
        assertEquals("lumenResumed running=null", shell.sessionTracker.calls.last())
        assertEquals("g1", controller.sessionCard?.gameId)
        assertEquals(600_000L, controller.sessionCard?.playedMillis)
    }

    @Test
    fun aGameStillRunningKeepsItsSessionOpenWhileLumenIsInFront() {
        shell.processes.running["pkg.one"] = true
        launchThenBack()
        idle(5_000)

        assertEquals("g1", controller.runningGameId)
        assertEquals(listOf("lumenResumed running=g1"), shell.sessionTracker.calls)
        assertNull(controller.sessionCard)
    }

    @Test
    fun aGameThatDiedAMomentAfterLumenCameBackIsFoundOnTheSecondLook() {
        shell.processes.running["pkg.one"] = true
        launchThenBack()
        shell.processes.running["pkg.one"] = false
        idle(2_000)

        assertNull(controller.runningGameId)
        assertEquals("ended g1", shell.sessionTracker.calls.last())
    }

    @Test
    fun resumeChecksTheGameIsStillThereAndPlaysItAgainWithTheResumeIntentIfNot() {
        shell.processes.running["pkg.one"] = true
        launchThenBack()
        // gone while Lumen was in front (killed from recents, a crash Lumen didn't see)
        shell.processes.running["pkg.one"] = false

        controller.launch(game1)
        idle()

        assertEquals(listOf("ended g1"), shell.sessionTracker.calls.filter { it.startsWith("ended") })
        // never the clearing launch intent: a wrong guess only brings the game's task back
        assertEquals(listOf(game1), shell.launcher.launched)
        assertEquals(listOf(game1), shell.launcher.resumed)
        assertEquals("g1", controller.runningGameId)
    }

    @Test
    fun resumeComesBackThroughTheDissolveWithNoWindowAnimation() {
        shell.processes.running["pkg.one"] = true
        shell.gamePause.dissolves = true
        launchThenBack()

        controller.launch(game1)
        idle()

        assertTrue("dissolve pkg.one" in shell.gamePause.calls)
        assertEquals(listOf(game1), shell.launcher.quietResumes)
        assertEquals(listOf(game1), shell.launcher.resumed)
    }

    @Test
    fun resumeOfARunningGameBringsItBackWithoutANewSession() {
        shell.processes.running["pkg.one"] = true
        launchThenBack()

        controller.launch(game1)
        idle()

        assertEquals(listOf(game1), shell.launcher.resumed)
        assertTrue(shell.sessionTracker.calls.none { it.startsWith("ended") })
    }

    @Test
    fun returnRequestBringsTheUnpausedGameBackWithoutANewSession() {
        shell.processes.running["pkg.one"] = true
        launchThenBack()

        shell.gamePause.onResumeRequested()
        idle()

        assertEquals(listOf(game1), shell.launcher.resumed)
        assertEquals(listOf(game1), shell.launcher.launched)
        assertTrue(shell.sessionTracker.calls.none { it.startsWith("ended") })
    }

    /** GameNative restarts its launch on a new LAUNCH_GAME intent (device 2026-12-05): its open task is moved instead. */
    @Test
    fun aPausedGameNativeGameComesBackByItsTaskWithoutANewIntent() {
        val hosted = fakeGame(3, GameSource.GAMENATIVE).copy(packageName = dev.odinportal.lumen.core.library.Integrations.GAMENATIVE_PACKAGE)
        shell = FakeShell(games = listOf(game1, hosted), scope = scope)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        shell.processes.running[hosted.packageName] = true
        launchThenBack(hosted)
        shell.gamePause.mutablePaused.value = true
        shell.processes.taskIds[hosted.packageName] = 57

        controller.launch(hosted)
        idle()

        assertEquals(listOf(hosted to 57), shell.launcher.resumedTasks)
        assertTrue(shell.launcher.resumed.isEmpty())
        assertEquals(hosted.id, controller.runningGameId)
    }

    @Test
    fun aGameNativeGameWithoutAReadableTaskFallsBackToTheResumeIntent() {
        val hosted = fakeGame(3, GameSource.GAMENATIVE).copy(packageName = dev.odinportal.lumen.core.library.Integrations.GAMENATIVE_PACKAGE)
        shell = FakeShell(games = listOf(game1, hosted), scope = scope)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        shell.processes.running[hosted.packageName] = true
        launchThenBack(hosted)

        controller.launch(hosted)
        idle()

        assertEquals(listOf(hosted), shell.launcher.resumed)
        assertTrue(shell.launcher.resumedTasks.isEmpty())
    }

    /**
     * A GameNative game ended during a multi-slot switch keeps its process alive (its foreground service and native
     * children outlive the unfreeze). Relaunching it from the library moves its surviving task instead of a fresh
     * LAUNCH_GAME intent, which would hang GameNative on "Launching game..." (user, 2026-12-08).
     */
    @Test
    fun relaunchingAnEndedHostedGameWithALiveTaskMovesItInsteadOfRelaunching() {
        val hosted = fakeGame(3, GameSource.GAMENATIVE).copy(packageName = dev.odinportal.lumen.core.library.Integrations.GAMENATIVE_PACKAGE)
        shell = FakeShell(games = listOf(game1, hosted), scope = scope)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        shell.processes.running["pkg.one"] = true
        shell.processes.running[hosted.packageName] = true
        launchThenBack(hosted)
        shell.gamePause.mutablePaused.value = true

        // GameNative can't be suspended: launching another game ends it (but its process survives)
        controller.launch(game1)
        idle()
        assertEquals("g1", controller.runningGameId)

        // its task is still there; relaunch it from the library with game1 now paused behind Lumen
        shell.processes.taskIds[hosted.packageName] = 71
        shell.launcher.resumedTasks.clear()
        shell.launcher.launched.clear()
        shell.gamePause.mutablePaused.value = true

        controller.launch(hosted)
        idle()

        assertEquals(listOf(hosted to 71), shell.launcher.resumedTasks)
        assertTrue(shell.launcher.launched.isEmpty())
        assertEquals(hosted.id, controller.runningGameId)
    }

    @Test
    fun aPausedGameFoundGoneOnResumeIsPlayedAgain() {
        shell.processes.running["pkg.one"] = true
        launchThenBack()
        shell.gamePause.mutablePaused.value = true
        shell.gamePause.resumeResult = PauseResume.GONE

        controller.launch(game1)
        idle()

        assertTrue(shell.gamePause.calls.containsAll(listOf("resume", "end")))
        assertEquals("ended g1", shell.sessionTracker.calls.first { it.startsWith("ended") })
        assertEquals(listOf(game1), shell.launcher.resumed)
    }

    @Test
    fun aPausedGameThatStaysFrozenIsNotBroughtBack() {
        shell.processes.running["pkg.one"] = true
        launchThenBack()
        shell.gamePause.mutablePaused.value = true
        shell.gamePause.resumeResult = PauseResume.STILL_FROZEN

        controller.launch(game1)
        idle()

        assertTrue(shell.launcher.resumed.isEmpty())
        assertEquals("Couldn't resume", controller.notice?.body)
        assertEquals("g1", controller.runningGameId)
    }

    @Test
    fun aGameThatClosesRightAfterItsLaunchSaysSoInsteadOfASessionCard() {
        controller.launch(game1)
        controller.onLumenPaused()
        shell.processes.running["pkg.one"] = false
        shell.sessionTracker.endedOnResume = listOf(EndedSession("g1", 2_000))
        shell.processes.clock += 3_000
        controller.onLumenResumed()
        idle()

        assertNull(controller.runningGameId)
        assertEquals("Game 1", controller.notice?.title)
        assertNull(controller.sessionCard)
    }

    @Test
    fun withoutUsageAccessAQuickReturnIsNotCalledAFailedStart() {
        controller.launch(game1)
        controller.onLumenPaused()
        // Lumen can't tell (null): the game is no longer claimed as Now playing, but nothing says it failed
        shell.sessionTracker.endedOnResume = listOf(EndedSession("g1", 2_000))
        shell.processes.clock += 3_000
        controller.onLumenResumed()
        idle()

        assertNull(controller.runningGameId)
        assertNull(controller.notice)
        assertEquals("g1", controller.sessionCard?.gameId)
    }

    @Test
    fun aFailedResumeEndsTheGameAndItsSession() {
        shell.processes.running["pkg.one"] = true
        launchThenBack()
        shell.launcher.result = LaunchResult.Failed("gone")

        controller.launch(game1)
        idle()

        assertNull(controller.runningGameId)
        assertTrue("end" in shell.gamePause.calls)
        assertEquals("ended g1", shell.sessionTracker.calls.last())
    }

    /** Multi-slot Quick Resume: a different suspendable game is kept frozen in the background, not ended (see MultiSlotQuickResumeTest). */
    @Test
    fun launchingAnotherSuspendableGameKeepsThePausedOneSuspended() {
        shell.processes.running["pkg.one"] = true
        launchThenBack()
        shell.gamePause.mutablePaused.value = true
        shell.gamePause.calls.clear()

        controller.launch(game2)
        idle()

        // the paused game is detached (kept frozen), not ended
        assertEquals(listOf("detach", "watch pkg.two"), shell.gamePause.calls)
        assertEquals(listOf(game1, game2), shell.launcher.launched)
        assertEquals(listOf("g1"), controller.suspendedGames.map { it.gameId })
    }

    @Test
    fun aGameInTheSameAppAsAPausedOneThatStaysFrozenIsNotLaunched() {
        shell.processes.running["pkg.one"] = true
        launchThenBack()
        shell.gamePause.mutablePaused.value = true
        shell.gamePause.endResult = false
        val sameApp = game2.copy(packageName = "pkg.one")
        shell.library.replaceAll(listOf(game1, sameApp))

        controller.launch(sameApp)
        idle()

        assertEquals(listOf(game1), shell.launcher.launched)
        assertEquals("Game 2", controller.notice?.title)
    }

    @Test
    fun aGameStillRunningAfterLumenWasKilledIsNowPlayingAgain() {
        scope.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = listOf(game1, game2), scope = scope)
        shell.sessionTracker.open = OpenSession("g1", "pkg.one", GameSource.ANDROID_NATIVE.name, 500_000)
        shell.processes.running["pkg.one"] = true

        controller = ShellController(shell.deps, startWithOnboarding = false)
        controller.onLumenResumed()
        idle()

        assertEquals("g1", controller.runningGameId)
        assertEquals(listOf("watch pkg.one"), shell.gamePause.calls)
        // the open session is the running game's, so Lumen's return doesn't end it
        assertEquals(listOf("lumenResumed running=g1"), shell.sessionTracker.calls)
    }

    @Test
    fun aGameGoneWhileLumenWasDeadIsNotRestored() {
        scope.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = listOf(game1, game2), scope = scope)
        shell.sessionTracker.open = OpenSession("g1", "pkg.one", GameSource.ANDROID_NATIVE.name, 500_000)
        shell.processes.running["pkg.one"] = false

        controller = ShellController(shell.deps, startWithOnboarding = false)
        controller.onLumenResumed()
        idle()

        assertNull(controller.runningGameId)
        assertEquals(listOf("lumenResumed running=null"), shell.sessionTracker.calls)
    }
}
