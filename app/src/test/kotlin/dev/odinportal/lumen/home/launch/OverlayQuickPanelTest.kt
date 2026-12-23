package dev.odinportal.lumen.home.launch

import android.accessibilityservice.AccessibilityService
import android.app.Application
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.fakes.FakeShellPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The quick panel's real window, as the service adds it over a game. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class OverlayQuickPanelTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @After
    fun tearDown() = scope.cancel()

    class BareService : AccessibilityService() {
        override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
        override fun onInterrupt() = Unit
    }

    private object NoHost : GameKeys.Host {
        override fun hasGame() = true
        override fun isPaused() = false
        override fun front() = GameKeys.Front.GAME
        override fun enterLumen() = Unit
        override fun requestResume() = Unit
        override fun sendSystemHome() = Unit
        override fun openPanel() = false
        override fun schedule(delayMillis: Long) = Unit
        override fun cancelSchedule() = Unit
    }

    @Test
    fun thePanelOpensInItsOwnWindowWithoutCrashing() {
        // seen on the device (2026-12-06): "ViewTreeLifecycleOwner not found from OverlayQuickPanel$PanelRoot" as it opened
        val service = Robolectric.buildService(BareService::class.java).create().get()
        val panel = OverlayQuickPanel(
            service = service,
            scope = scope,
            uiSettings = MutableStateFlow(UiSettings()),
            swapConfirmBack = { false },
            controls = FakeQuickControls(),
            keys = GameKeys({ 0L }, NoHost),
        )

        assertTrue(panel.show("Desktop"))
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(panel.isShown)
        panel.close(immediately = true)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun discordSharingReadsCurrentSettingsEvenWhenAnotherQuickSettingIsPending() {
        val service = Robolectric.buildService(BareService::class.java).create().get()
        val settings = MutableStateFlow(UiSettings())
        val lumen = AndroidQuickLumen(
            service, scope = scope, shell = FakeShellPreferences(), ui = settings,
            writeUi = { transform -> settings.value = transform(settings.value) },
        )

        lumen.setReducedMotion(true)
        shadowOf(Looper.getMainLooper()).idle()
        settings.value = settings.value.copy(discordRichPresence = true)
        assertTrue(lumen.discordRichPresence())

        lumen.setDiscordRichPresence(false)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(settings.value.discordRichPresence)
        settings.value = settings.value.copy(discordRichPresence = true)
        assertTrue(lumen.discordRichPresence())
    }
}
