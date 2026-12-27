package dev.odinportal.lumen.home.screens

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.display.RefreshPolicy
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.shell.BatteryInfo
import dev.odinportal.lumen.home.shell.BatterySaver
import dev.odinportal.lumen.home.shell.WifiSignal
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.SettingsBackup
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.ShellPreferenceDefaults
import dev.odinportal.lumen.home.shell.SpotlightOrder
import dev.odinportal.lumen.home.theme.LumenTheme
import dev.odinportal.lumen.home.ui.ChromeState
import dev.odinportal.lumen.home.ui.LocalBattery
import dev.odinportal.lumen.home.ui.LocalChrome
import dev.odinportal.lumen.home.ui.LocalClockText
import dev.odinportal.lumen.home.ui.TOP_BAR_BATTERY_TAG
import dev.odinportal.lumen.home.ui.TOP_BAR_WIFI_TAG
import dev.odinportal.lumen.home.ui.TopBar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Settings > Home Screen > Top bar > Clock and Battery: each can be hidden, is kept, backed up and reset. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class TopBarItemsSettingsTest {
    @get:Rule
    val compose = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @After
    fun tearDown() = scope.cancel()

    private fun changed(ui: UiSettings): Set<String> {
        val d = ShellPreferenceDefaults
        return changedSettings(
            ui, null, d.SWAP_CONFIRM_BACK, d.INTERFACE_SOUNDS, d.SOUND_VOLUME,
            d.MUSIC_VOLUME, d.SPOTLIGHT_ORDER, d.BATTERY_SAVER, d.REFRESH_POLICY, d.HOME_MODE,
        )
    }

    @Test
    fun theRowsSitInThemeAndDisplayUnderTopBar() {
        for (key in listOf(SettingsKeys.TOP_BAR_CLOCK, SettingsKeys.TOP_BAR_BATTERY)) {
            assertEquals(SettingsGroup.START_UP, settingsGroupOf(key))
            assertEquals("Top bar", settingsSectionOf(key))
        }
    }

    @Test
    fun bothShowAsLumenShipsAndHiddenTheyCountAsChanged() {
        assertTrue(UiSettings().topBarClock)
        assertTrue(UiSettings().topBarBattery)
        assertTrue(changed(UiSettings()).isEmpty())
        assertEquals(setOf(SettingsKeys.TOP_BAR_CLOCK), changed(UiSettings(topBarClock = false)))
        assertEquals(setOf(SettingsKeys.TOP_BAR_BATTERY), changed(UiSettings(topBarBattery = false)))
    }

    @Test
    fun theyRoundTripThroughABackup() {
        val backup = SettingsBackup(
            swapConfirmBack = false, homeMode = HomeMode.SPOTLIGHT, interfaceSounds = true, soundVolume = 80,
            gameSongs = true, musicVolume = 50, spotlightOrder = SpotlightOrder.LAST_PLAYED,
            batterySaver = BatterySaver.WHEN_LOW, refreshPolicy = RefreshPolicy.DYNAMIC, ui = UiSettings(), downloads = MediaDownloads(),
            favourites = emptySet(), hidden = emptySet(),
        )
        val hidden = backup.copy(ui = UiSettings(topBarClock = false, topBarBattery = false))
        val restored = SettingsBackup.fromJson(hidden.toJson(), backup).ui
        assertFalse(restored.topBarClock)
        assertFalse(restored.topBarBattery)
        assertTrue(SettingsBackup.fromJson(backup.toJson(), hidden).ui.topBarClock)
        // a backup from before the settings keeps what is set now
        assertFalse(SettingsBackup.fromJson("""{"lumenBackup":1,"ui":{"oledBlack":true}}""", hidden).ui.topBarBattery)
    }

    @Test
    fun resetShowsThemAgain() {
        val shell = FakeShell(games = listOf(fakeGame(1)), scope = scope)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
        shell.settings.state.value = UiSettings(topBarClock = false, topBarBattery = false)
        resetLumenSettings(controller)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(shell.settings.state.value.topBarClock)
        assertTrue(shell.settings.state.value.topBarBattery)
    }

    @Test
    fun theTopBarLeavesOutWhatIsHidden() {
        val chrome = mutableStateOf(ChromeState())
        val clock = mutableStateOf("12:34")
        val battery = mutableStateOf(BatteryInfo(57, charging = false))
        compose.setContent {
            LumenTheme(UiSettings(), reducedMotion = true) {
                CompositionLocalProvider(
                    LocalChrome provides chrome.value,
                    LocalClockText provides clock,
                    LocalBattery provides battery,
                ) {
                    TopBar()
                }
            }
        }
        compose.onNodeWithText("12:34").assertExists()
        compose.onNodeWithTag(TOP_BAR_BATTERY_TAG).assertExists()

        chrome.value = ChromeState(clock = false)
        compose.onNodeWithText("12:34").assertDoesNotExist()
        compose.onNodeWithTag(TOP_BAR_BATTERY_TAG).assertExists()

        chrome.value = ChromeState(battery = false)
        compose.onNodeWithText("12:34").assertExists()
        compose.onNodeWithTag(TOP_BAR_BATTERY_TAG).assertDoesNotExist()
    }

    @Test
    fun wifiIsShownOnlyWhenConnectedAndDoesNotDependOnBatterySetting() {
        val signal = mutableStateOf<WifiSignal?>(null)
        val chrome = mutableStateOf(ChromeState())
        compose.setContent {
            LumenTheme(UiSettings(), reducedMotion = true) {
                CompositionLocalProvider(LocalChrome provides chrome.value) {
                    TopBar(wifiSignal = signal.value)
                }
            }
        }
        compose.onNodeWithTag(TOP_BAR_WIFI_TAG).assertDoesNotExist()
        signal.value = WifiSignal(1, 4)
        compose.onNodeWithTag(TOP_BAR_WIFI_TAG).assertExists()
        compose.onNodeWithContentDescription("Wi-Fi signal 1 of 4").assertExists()
        signal.value = WifiSignal(4, 4)
        compose.onNodeWithContentDescription("Wi-Fi signal 4 of 4").assertExists()
        chrome.value = ChromeState(battery = false)
        compose.onNodeWithTag(TOP_BAR_WIFI_TAG).assertExists()
        signal.value = WifiSignal(null, 4)
        compose.onNodeWithContentDescription("Wi-Fi connected").assertExists()
        signal.value = null
        compose.onNodeWithTag(TOP_BAR_WIFI_TAG).assertDoesNotExist()
    }
}
