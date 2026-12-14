package dev.odinportal.lumen.home.shell

import android.app.Application
import android.os.Looper
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** The shell's part in telling which GameNative games are installed: launches, Install, and the one-time scan. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class GameNativeDetectionShellTest {
    private class FakeDetection : GameNativeDetection {
        val calls = mutableListOf<String>()
        var due = false
        var can = true
        var finish: ((Int?) -> Unit)? = null
        override fun launched(game: GameEntry) {
            calls += "launched ${game.id}"
        }
        override fun installRequested(game: GameEntry) {
            calls += "install ${game.id}"
        }
        override fun autoScanDue(): Boolean = due
        override fun canScan(): Boolean = can
        override fun scan(onDone: (Int?) -> Unit): Boolean {
            calls += "scan"
            finish = onDone
            return true
        }
    }

    /** A cover that shows the game at once (the service saw it on screen). */
    private class RevealingCover : LaunchCoverPort {
        override fun canCoverGames(): Boolean = true
        override fun isTurnedOn(): Boolean = true
        override fun show(game: GameView, launch: () -> Boolean, onCancel: (Boolean) -> Unit, onShowing: () -> Unit) {
            if (launch()) onShowing()
        }
        override fun dismissNow() = Unit
        override fun openWatchSettings(): Boolean = false
    }

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private val detection = FakeDetection()
    private val steamExtras = mapOf(Integrations.GAMENATIVE_EXTRA_APP_ID to "620", Integrations.GAMENATIVE_EXTRA_GAME_SOURCE to "STEAM")
    private val portal = fakeGame(1, GameSource.GAMENATIVE).copy(title = "Portal 2", packageName = Integrations.GAMENATIVE_PACKAGE, launchExtras = steamExtras)
    private val hades = fakeGame(2, GameSource.GAMENATIVE).copy(
        title = "Hades",
        packageName = Integrations.GAMENATIVE_PACKAGE,
        installState = InstallState.NOT_INSTALLED,
        launchExtras = steamExtras + (Integrations.GAMENATIVE_EXTRA_APP_ID to "1145360"),
    )

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = listOf(portal, hades), scope = scope, launchCover = RevealingCover(), gameNativeDetection = detection)
        controller = ShellController(shell.deps, startWithOnboarding = false)
    }

    @After
    fun tearDown() = scope.cancel()

    private fun idle(millis: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    @Test
    fun aGameNativeGameOnScreenThroughLumenCountsAsInstalled() {
        controller.launch(portal)
        idle()
        assertEquals(listOf("launched g1"), detection.calls)
    }

    @Test
    fun installOnANotInstalledGameIsRememberedForItsDownload() {
        controller.launch(hades)
        idle()
        assertEquals(listOf("install g2"), detection.calls)
        assertEquals(listOf("test.gamenative"), shell.systemActions.openedApps)
    }

    @Test
    fun theFirstScanRunsAMomentAfterLumenComesBackWithNothingElseGoingOn() {
        detection.due = true
        controller.onLumenResumed()
        idle(1_000)
        assertEquals(emptyList<String>(), detection.calls)
        idle(2_000)
        assertEquals(listOf("scan"), detection.calls)
        // while it runs, Lumen coming back doesn't start another
        controller.onLumenPaused()
        controller.onLumenResumed()
        idle(3_000)
        assertEquals(listOf("scan"), detection.calls)
    }

    @Test
    fun noScanWhileGameNativeRunsAGameOfItsOwn() {
        detection.due = true
        shell.processes.runStates[Integrations.GAMENATIVE_PACKAGE] = PackageRunState(hasTask = true, hasAppProcess = true, hasChildProcess = true)
        controller.onLumenResumed()
        idle(3_000)
        assertEquals(emptyList<String>(), detection.calls)
    }

    @Test
    fun noScanWithADialogUp() {
        detection.due = true
        controller.onLumenResumed()
        controller.openDialog(
            ShellDialog(
                icon = dev.odinportal.lumen.home.ui.LumenIcon.ACCESSIBILITY, title = "Something", body = "", yesLabel = "OK", noLabel = "Cancel",
                warning = false, widthSu = ShellDialog.WIDTH, onYes = {}, onNo = {},
            ),
        )
        idle(3_000)
        assertEquals(emptyList<String>(), detection.calls)
    }

    @Test
    fun rescanSaysWhatItFoundOrWhyItCouldnt() {
        detection.can = false
        controller.rescanGameNative()
        assertEquals("GameNative", controller.notice?.title)
        assertEquals("Needs accessibility service", controller.notice?.body)
        // the next notice waits for this one to go
        controller.dismissNotice()
        idle(ShellController.NOTICE_GAP_MILLIS)

        detection.can = true
        controller.rescanGameNative()
        idle()
        assertEquals("scan", detection.calls.last())
        detection.finish!!(3)
        assertEquals("GameNative", controller.notice?.title)
        assertEquals("3 games installed", controller.notice?.body)
        controller.dismissNotice()
        idle(ShellController.NOTICE_GAP_MILLIS)

        controller.rescanGameNative()
        idle()
        detection.finish!!(null)
        assertEquals("GameNative", controller.notice?.title)
        assertNull(controller.dialog)
    }
}
