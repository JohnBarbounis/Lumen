package dev.odinportal.lumen.home.screens

import android.app.Application
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.core.settings.SourceLogos
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.display.RefreshPolicy
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.shell.BatterySaver
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.SettingsBackup
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.ShellPreferenceDefaults
import dev.odinportal.lumen.home.shell.SpotlightOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Home Screen > Top bar > Source logos and the soundtrack setting.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class TopBarChoicesTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @After
    fun tearDown() = scope.cancel()

    private val d = ShellPreferenceDefaults

    private fun changed(ui: UiSettings = UiSettings()): Set<String> =
        changedSettings(
            ui, null, d.SWAP_CONFIRM_BACK, d.INTERFACE_SOUNDS, d.SOUND_VOLUME,
            d.MUSIC_VOLUME, d.SPOTLIGHT_ORDER, d.BATTERY_SAVER, d.REFRESH_POLICY, d.HOME_MODE,
        )

    @Test
    fun sourceLogosSitUnderTopBarAndCountAsChanged() {
        assertEquals(SettingsGroup.START_UP, settingsGroupOf(SettingsKeys.SOURCE_LOGOS))
        assertEquals("Top bar", settingsSectionOf(SettingsKeys.SOURCE_LOGOS))
        assertEquals(SourceLogos.ALWAYS, UiSettings().sourceLogos)
        assertEquals(setOf(SettingsKeys.SOURCE_LOGOS), changed(UiSettings(sourceLogos = SourceLogos.HIDDEN)))
    }

    @Test
    fun sourceLogosShowAlwaysWithTheNameOrNever() {
        assertEquals(1f, sourceLogosAlpha(SourceLogos.ALWAYS, nameShown = 0f))
        assertEquals(0f, sourceLogosAlpha(SourceLogos.WITH_NAME, nameShown = 0f))
        assertEquals(0.5f, sourceLogosAlpha(SourceLogos.WITH_NAME, nameShown = 0.5f))
        assertEquals(1f, sourceLogosAlpha(SourceLogos.WITH_NAME, nameShown = 1f))
        assertEquals(0f, sourceLogosAlpha(SourceLogos.HIDDEN, nameShown = 1f))
    }

    @Test
    fun sourceLogosRoundTripThroughABackupAndReset() {
        val backup = SettingsBackup(
            swapConfirmBack = false, homeMode = HomeMode.SPOTLIGHT, interfaceSounds = true, soundVolume = 80,
            gameSongs = true, musicVolume = 50, spotlightOrder = SpotlightOrder.LAST_PLAYED,
            batterySaver = BatterySaver.WHEN_LOW, refreshPolicy = RefreshPolicy.DYNAMIC, ui = UiSettings(), downloads = MediaDownloads(),
            favourites = emptySet(), hidden = emptySet(),
        )
        val hidden = backup.copy(ui = UiSettings(sourceLogos = SourceLogos.WITH_NAME))
        assertEquals(SourceLogos.WITH_NAME, SettingsBackup.fromJson(hidden.toJson(), backup).ui.sourceLogos)
        // a backup from before the setting keeps what is set now
        assertEquals(SourceLogos.WITH_NAME, SettingsBackup.fromJson("""{"lumenBackup":1,"ui":{"oledBlack":true}}""", hidden).ui.sourceLogos)

        val shell = FakeShell(games = listOf(fakeGame(1)), scope = scope)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
        shell.settings.state.value = UiSettings(sourceLogos = SourceLogos.HIDDEN)
        resetLumenSettings(controller)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(SourceLogos.ALWAYS, shell.settings.state.value.sourceLogos)
    }
}
