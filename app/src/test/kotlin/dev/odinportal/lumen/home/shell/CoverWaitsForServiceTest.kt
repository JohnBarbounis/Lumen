package dev.odinportal.lumen.home.shell

import android.app.Application
import android.os.Looper
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.ui.GameView
import kotlinx.coroutines.CompletableDeferred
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

/**
 * Regression (user, 2026-12-07): a PC game played right after Lumen started showed Moonlight's own loading before Lumen's.
 * The loading-screen service was on but Android hadn't bound it yet, so the game opened with no cover; Play now waits a
 * moment for it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CoverWaitsForServiceTest {
    private class SlowCover : LaunchCoverPort {
        var bound = false
        val binds = CompletableDeferred<Boolean>()
        val shown = mutableListOf<String>()
        override fun canCoverGames(): Boolean = bound
        override fun isTurnedOn(): Boolean = true
        override suspend fun awaitCover(): Boolean = binds.await()
        override fun show(game: GameView, launch: () -> Boolean, onCancel: (Boolean) -> Unit, onShowing: () -> Unit) {
            shown += game.entry.id
            launch()
        }
        override fun dismissNow() = Unit
        override fun openWatchSettings(): Boolean = false
    }

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private val cover = SlowCover()
    private val pcGame = fakeGame(1, GameSource.MOONLIGHT).copy(packageName = "com.limelight")

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = listOf(pcGame), scope = scope, launchCover = cover)
        controller = ShellController(shell.deps, startWithOnboarding = false)
    }

    @After
    fun tearDown() = scope.cancel()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun aGamePlayedBeforeTheServiceIsBoundWaitsForItsCover() {
        controller.launch(pcGame)
        idle()
        assertEquals("nothing opens while the service binds", emptyList<String>(), shell.launcher.launched.map { it.id })

        controller.launch(pcGame)
        cover.bound = true
        cover.binds.complete(true)
        idle()

        assertEquals("the game opens once, behind the cover", listOf(pcGame.id), cover.shown)
        assertEquals(1, shell.launcher.launched.size)
        assertNull(controller.launchingGame)
    }

    @Test
    fun anOldDisabledPreferenceStillWaitsForTheCover() {
        shell.preferences.setLoadingScreen(false)
        controller.launch(pcGame)
        idle()
        assertEquals(emptyList<String>(), shell.launcher.launched.map { it.id })
        cover.bound = true
        cover.binds.complete(true)
        idle()
        assertEquals(listOf(pcGame.id), cover.shown)
    }
}
