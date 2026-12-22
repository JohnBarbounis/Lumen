package dev.odinportal.lumen.home.shell

import android.app.Application
import android.os.Looper
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.Integrations
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.privileged.PackageRunState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * Regression (user, 2026-12-06): Ball x Pit from GameNative right after a reboot. GameNative failed to set up its runtime
 * ("Failed to extract shared component wowbox64") and finished itself 12.7 s after the launch, with Lumen's loading screen
 * still up; Lumen went back to the home with no word (the 8 s "closed at once" window had passed). A launch that ends
 * while the loading screen still hides it now says so once, and the try isn't counted as play.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LaunchClosedEarlyTest {
    private class FakeCover : LaunchCoverPort {
        var up = false
        var revealed = false
        var startImmediately = true
        private var start: (() -> Boolean)? = null
        private var cancel: ((Boolean) -> Unit)? = null
        private var started = false
        override fun canCoverGames(): Boolean = true
        override fun isTurnedOn(): Boolean = true
        override fun show(game: GameView, launch: () -> Boolean, onCancel: (Boolean) -> Unit, onShowing: () -> Unit) {
            up = true
            revealed = false
            start = launch
            cancel = onCancel
            if (startImmediately) startGame()
        }
        fun startGame() {
            if (!up) return
            started = start?.invoke() == true
            if (!started) up = false
        }
        fun cancel() {
            if (!up) return
            up = false
            cancel?.invoke(started)
        }
        override fun dismissNow() {
            up = false
        }
        override fun covering(): Boolean = up && !revealed
        override fun openWatchSettings(): Boolean = false
    }

    private class FakeCloser : GameCloserPort {
        val closed = mutableListOf<String>()
        var result = true
        var available = true
        override fun canClose() = available
        override fun close(game: GameView, packageName: String, onDone: (Boolean) -> Unit) {
            closed += packageName
            onDone(result)
        }
    }

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private val cover = FakeCover()
    private val closer = FakeCloser()
    private val app = fakeGame(1).copy(packageName = "pkg.one")
    private val ballXPit = fakeGame(2, GameSource.GAMENATIVE).copy(title = "Ball x Pit", packageName = Integrations.GAMENATIVE_PACKAGE)

    private val gameNativeLaunching = PackageRunState(hasTask = true, hasAppProcess = true, hasChildProcess = false)
    private val gameNativeFinished = PackageRunState(hasTask = false, hasAppProcess = true, hasChildProcess = false)
    private val gone = PackageRunState(hasTask = false, hasAppProcess = false, hasChildProcess = false)

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = listOf(app, ballXPit), scope = scope, launchCover = cover, closer = closer)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        shell.processes.running["pkg.one"] = true
        shell.processes.running[Integrations.GAMENATIVE_PACKAGE] = true
        shell.sessionTracker.playedWhenEnded = 12_000
        // the accessibility service saw the game's window go straight to Lumen
        shell.frontSignals.seen = GameDeparture(homeSent = false, leftTo = LeftTo.LUMEN)
    }

    @After
    fun tearDown() = scope.cancel()

    private fun idle(millis: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    private fun launch(game: GameEntry, thenMillis: Long) {
        controller.launch(game)
        idle()
        controller.onLumenPaused()
        controller.onLumenStopped()
        shell.processes.clock += thenMillis
    }

    private fun back(home: Boolean = false) {
        if (home) controller.onLumenIntent()
        controller.onLumenResumed()
        idle()
    }

    private fun failedCalls() = shell.sessionTracker.calls.filter { it.startsWith("launchFailed") }

    @Test
    fun quickPanelCloseUsesTheHomeScreenCloser() {
        launch(app, thenMillis = 60_000)
        shell.gamePause.onCloseRequested()
        idle()

        assertEquals(listOf(app.packageName), closer.closed)
        assertNull(controller.runningGameId)
    }

    @Test
    fun quickPanelCloseReportsFailureAndKeepsTheGame() {
        launch(app, thenMillis = 60_000)
        closer.result = false
        shell.gamePause.onCloseRequested()
        idle()

        assertEquals(listOf(app.packageName), closer.closed)
        assertEquals(app.id, controller.runningGameId)
        assertEquals("Close it from Recents", controller.notice?.body)
    }

    @Test
    fun cancelBeforeLaunchDoesNotStartOrCloseTheGame() {
        cover.startImmediately = false
        controller.launch(app)
        idle()
        cover.cancel()
        cover.startGame()
        assertTrue(shell.launcher.launched.isEmpty())
        assertTrue(closer.closed.isEmpty())
        assertNull(controller.runningGameId)
    }

    @Test
    fun cancellingAStartedLaunchClosesThatGameOnce() {
        controller.launch(app)
        idle()
        assertEquals(app.id, controller.runningGameId)
        cover.cancel()
        cover.cancel()
        idle()
        assertEquals(listOf(app.packageName), closer.closed)
        assertNull(controller.runningGameId)
    }

    @Test
    fun failedCancellationReportsThatTheGameNeedsClosing() {
        closer.result = false
        controller.launch(app)
        idle()
        cover.cancel()
        idle()
        assertEquals(listOf(app.packageName), closer.closed)
        assertEquals(app.id, controller.runningGameId)
        assertEquals("Close it from Recents", controller.notice?.body)
    }

    @Test
    fun losingTheClosingServiceDoesNotClaimTheGameWasClosed() {
        controller.launch(app)
        idle()
        closer.available = false
        cover.cancel()
        idle()
        assertTrue(closer.closed.isEmpty())
        assertEquals(app.id, controller.runningGameId)
        assertEquals("Close it from Recents", controller.notice?.body)
    }

    @Test
    fun gameNativeFinishingBehindTheLoadingScreenSaysTheGameClosedBeforeItStarted() {
        shell.processes.runStates[Integrations.GAMENATIVE_PACKAGE] = gameNativeLaunching
        val launchedAt = shell.processes.clock
        launch(ballXPit, thenMillis = 12_700)
        // Lumen's first look still sees GameNative's finishing task, then it is gone
        back()
        assertEquals("g2", controller.runningGameId)
        shell.processes.runStates[Integrations.GAMENATIVE_PACKAGE] = gameNativeFinished
        shell.processes.clock += 1_500
        idle(1_500)

        assertNull(controller.runningGameId)
        assertEquals("Ball x Pit", controller.notice?.title)
        assertEquals("GameNative closed it", controller.notice?.body)
        assertNull("no session card for a try that never played", controller.sessionCard)
        assertEquals(listOf("launchFailed g2 since ${launchedAt - 2_000}"), failedCalls())
    }

    @Test
    fun oneNoticeOnly() {
        shell.processes.runStates["pkg.one"] = gone
        launch(app, thenMillis = 20_000)
        back()
        val first = controller.notice
        idle(20_000)

        assertEquals("Game 1", first?.title)
        assertEquals("Closed before it started", first?.body)
        assertEquals(1, failedCalls().size)
    }

    @Test
    fun aGameThatShowedAndThenEndedIsAnOrdinaryEnd() {
        shell.processes.runStates["pkg.one"] = gone
        controller.launch(app)
        idle()
        cover.revealed = true
        controller.onLumenPaused()
        shell.processes.clock += 20_000
        back()

        assertNull(controller.runningGameId)
        assertNull(controller.notice)
        assertTrue(failedCalls().isEmpty())
    }

    @Test
    fun homeWhileTheLoadingScreenIsUpIsThePlayersDoing() {
        shell.processes.runStates["pkg.one"] = gone
        launch(app, thenMillis = 20_000)
        shell.frontSignals.seen = GameDeparture(homeSent = true, leftTo = LeftTo.LUMEN)
        back(home = true)

        assertNull(controller.runningGameId)
        assertNull(controller.notice)
    }

    @Test
    fun anEndFoundLongAfterTheReturnIsNotCalledAFailedStart() {
        shell.processes.runStates[Integrations.GAMENATIVE_PACKAGE] = gameNativeLaunching
        launch(ballXPit, thenMillis = 12_700)
        back()
        // GameNative still on its way for a while, then it ends much later
        shell.processes.clock += 60_000
        idle(60_000)
        shell.processes.runStates[Integrations.GAMENATIVE_PACKAGE] = gameNativeFinished
        shell.processes.clock += 5_000
        idle(5_000)

        assertNull(controller.runningGameId)
        assertFalse(controller.notice?.body.orEmpty().contains("closed"))
    }

    /** Without proof the app went (no Shizuku, no usage evidence), a guess is still never a failure notice. */
    @Test
    fun withoutProofNothingIsClaimed() {
        launch(ballXPit, thenMillis = 12_700)
        back()

        assertNull(controller.runningGameId)
        assertNull(controller.notice)
    }
}
