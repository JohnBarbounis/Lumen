package dev.odinportal.lumen.home.shell

import android.app.Application
import android.os.Looper
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.privileged.PrivilegedState
import dev.odinportal.lumen.privileged.ServiceInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * D-4: Lumen turns its accessibility service on by itself through Shizuku whenever it finds it off (a reinstall too),
 * once per chance, unless the loading screen is off in Lumen's Settings; it asks (D-3) once per start only when it can't
 * and the service was on before.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ServiceLostPromptTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cover = FakeCover()
    private val game = fakeGame(1).copy(packageName = "pkg.one")
    private val shell = FakeShell(games = listOf(game), scope = scope, launchCover = cover)

    @After
    fun tearDown() = scope.cancel()

    private fun answer(action: InputAction) {
        val controller = controller
        // the question ignores A for its first moments (it opened on its own)
        shell.now += 1_000
        controller.onAction(action, isRepeat = false)
        idle(10)
    }

    private fun idle(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    private val controller by lazy { ShellController(shell.deps, startWithOnboarding = false) }

    /** A cold start: Android resumes Lumen before its first frame, which starts the privileged backend. */
    private fun start() {
        controller.onLumenResumed()
        controller.onFirstFrame()
    }

    @Test
    fun lumenAsksOnceWhenItComesBackAndTurnOnOpensTheServiceSettings() {
        cover.on = false
        start()
        assertEquals("Lumen loading screen is off", controller.dialog?.title)

        answer(InputAction.CONFIRM)
        assertNull(controller.dialog)
        assertEquals(1, cover.settingsOpened)

        controller.onLumenPaused()
        controller.onLumenResumed()
        assertNull(controller.dialog)
    }

    @Test
    fun notNowBeforeALaunchStartsTheGameAndIsNotAskedAgain() {
        cover.on = false
        controller.launch(game)
        assertEquals("Lumen loading screen is off", controller.dialog?.title)
        assertTrue(shell.launcher.launched.isEmpty())

        answer(InputAction.BACK)
        assertEquals(listOf(game), shell.launcher.launched)
        assertNull(controller.dialog)
        controller.onLumenResumed()
        assertNull(controller.dialog)
    }

    @Test
    fun turnedBackOnThroughShizukuNothingIsAsked() {
        cover.on = false
        cover.backend = ServiceTurnOn.ON
        start()
        assertNull(controller.dialog)
        assertEquals(1, cover.turnOnCalls)

        // on again: nothing more to do
        controller.onLumenPaused()
        controller.onLumenResumed()
        assertEquals(1, cover.turnOnCalls)
        assertEquals(0, cover.settingsOpened)
    }

    @Test
    fun aLaunchFindingTheServiceOffStartsTheGameOnceItIsBack() {
        cover.on = false
        cover.backend = ServiceTurnOn.ON
        controller.launch(game)
        assertNull(controller.dialog)
        assertEquals(1, cover.turnOnCalls)
        assertEquals(listOf(game), shell.launcher.launched)
    }

    @Test
    fun withoutShizukuTheQuestionComesOnce() {
        cover.on = false
        start()
        assertEquals(1, cover.turnOnCalls)
        assertEquals("Lumen loading screen is off", controller.dialog?.title)
    }

    @Test
    fun nothingIsAskedWhileTheServiceIsOn() {
        start()
        controller.launch(game)
        assertNull(controller.dialog)
        assertEquals(listOf(game), shell.launcher.launched)
        assertEquals(0, cover.turnOnCalls)
    }

    @Test
    fun afterAReinstallShizukuTurnsItOnWithoutAQuestion() {
        // a reinstall: Android dropped the service and Lumen has no memory of it being on
        cover.on = false
        cover.wasOn = false
        cover.backend = ServiceTurnOn.ON
        controller.onLumenResumed()
        assertEquals("nothing is tried before the first frame starts the backend", 0, cover.turnOnCalls)
        controller.onFirstFrame()
        assertEquals(1, cover.turnOnCalls)
        assertTrue(cover.on)
        assertNull(controller.dialog)
        assertEquals(1, controller.loadingScreenChecks.value)
    }

    @Test
    fun anOldDisabledPreferenceDoesNotPreventTheServiceFromStarting() {
        shell.preferences.setLoadingScreen(false)
        cover.on = false
        cover.backend = ServiceTurnOn.ON
        start()
        controller.onLumenPaused()
        controller.onLumenResumed()
        shell.privileged.mutableState.value = PrivilegedState.Connected(ServiceInfo(2000, 1, "shizuku", 1))
        controller.launch(game)
        assertEquals(1, cover.turnOnCalls)
        assertTrue(cover.on)
        assertNull(controller.dialog)
        assertEquals(listOf(game), shell.launcher.launched)
    }

    @Test
    fun anOldDisabledPreferenceDoesNotSuppressTheCover() {
        shell.preferences.setLoadingScreen(false)
        start()
        controller.launch(game)
        assertEquals(1, cover.shown)
        assertEquals(listOf(game), shell.launcher.launched)
    }

    @Test
    fun withNoBackendAfterAReinstallNothingIsAskedAndTheGameStarts() {
        cover.on = false
        cover.wasOn = false
        cover.mayItself = false
        start()
        controller.launch(game)
        assertEquals(0, cover.turnOnCalls)
        assertNull(controller.dialog)
        assertEquals(listOf(game), shell.launcher.launched)
    }

    @Test
    fun aBackendThatCantIsTriedOncePerChance() {
        cover.on = false
        cover.wasOn = false
        start()
        assertEquals(1, cover.turnOnCalls)
        // the same resume: a launch doesn't try again, and starts at once
        controller.launch(game)
        assertEquals(1, cover.turnOnCalls)
        assertEquals(listOf(game), shell.launcher.launched)
        // a new resume is a new chance
        controller.onLumenPaused()
        controller.onLumenResumed()
        assertEquals(2, cover.turnOnCalls)
        controller.onLumenResumed()
        assertEquals(3, cover.turnOnCalls)
        // Shizuku connecting is one too
        shell.privileged.mutableState.value = PrivilegedState.Connected(ServiceInfo(2000, 1, "shizuku", 1))
        assertEquals(4, cover.turnOnCalls)
        assertNull(controller.dialog)
    }

    @Test
    fun afterAReinstallWithLumenNotAllowedInShizukuItAsksOncePerStart() {
        // a reinstall: no memory of the service being on, and Shizuku hasn't allowed Lumen
        cover.on = false
        cover.wasOn = false
        cover.backend = ServiceTurnOn.NEEDS_SHIZUKU_PERMISSION
        start()
        assertEquals("Allow", controller.dialog?.yesLabel)
        answer(InputAction.BACK)
        assertNull(controller.dialog)
        // another resume tries again but doesn't ask again
        controller.onLumenPaused()
        controller.onLumenResumed()
        assertNull(controller.dialog)
        controller.launch(game)
        assertEquals(listOf(game), shell.launcher.launched)
    }

    @Test
    fun withShizukuWaitingForPermissionTheQuestionAsksForItThenItTurnsOnItself() {
        cover.on = false
        cover.backend = ServiceTurnOn.NEEDS_SHIZUKU_PERMISSION
        start()
        val dialog = controller.dialog
        assertEquals("Lumen loading screen is off", dialog?.title)
        assertEquals("Allow", dialog?.yesLabel)

        answer(InputAction.CONFIRM)
        assertEquals(1, cover.permissionAsks)
        assertEquals(0, cover.settingsOpened)
        // the player allows Lumen in Shizuku
        cover.backend = ServiceTurnOn.ON
        idle(2_000)
        assertTrue(cover.on)
        assertEquals(1, controller.loadingScreenChecks.value)
    }

    @Test
    fun turnOnFromSetupGoesThroughShizukuFirst() {
        cover.on = false
        cover.backend = ServiceTurnOn.ON
        shell.preferences.setLoadingScreen(false)
        controller.turnOnLoadingScreen()
        assertTrue(shell.preferences.loadingScreen.value)
        assertTrue(cover.on)
        assertEquals(0, cover.settingsOpened)

        // no backend at all: Android's accessibility settings, as before
        val other = FakeCover().apply { on = false; mayItself = false }
        val shell2 = FakeShell(games = listOf(game), scope = scope, launchCover = other)
        ShellController(shell2.deps, startWithOnboarding = false).turnOnLoadingScreen()
        assertEquals(1, other.settingsOpened)
        assertEquals(0, other.turnOnCalls)
    }

    private class FakeCover : LaunchCoverPort {
        var on = true
        var wasOn = true
        var asked = false
        var mayItself = true
        var backend = ServiceTurnOn.NO_BACKEND
        var settingsOpened = 0
        var turnOnCalls = 0
        var permissionAsks = 0
        var shown = 0
        override fun canCoverGames(): Boolean = on
        override fun isTurnedOn(): Boolean = on
        override fun show(game: GameView, launch: () -> Boolean, onCancel: (Boolean) -> Unit, onShowing: () -> Unit) {
            shown++
            launch()
        }
        override fun dismissNow() = Unit
        override fun openWatchSettings(): Boolean {
            settingsOpened++
            return true
        }
        override fun serviceLost(): Boolean = !on && wasOn && !asked
        override fun serviceLostAsked() {
            asked = true
        }
        override fun mayTurnOnItself(): Boolean = mayItself
        override suspend fun turnOn(): ServiceTurnOn {
            turnOnCalls++
            if (backend == ServiceTurnOn.ON) on = true
            return backend
        }
        override fun askShizukuPermission() {
            permissionAsks++
        }
    }
}
