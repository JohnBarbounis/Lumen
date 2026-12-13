package dev.odinportal.lumen.home.theme

import android.app.Application
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.display.RefreshPolicy
import dev.odinportal.lumen.home.screens.SettingsGroup
import dev.odinportal.lumen.home.screens.SettingsKeys
import dev.odinportal.lumen.home.screens.changedSettings
import dev.odinportal.lumen.home.screens.settingsGroupOf
import dev.odinportal.lumen.home.screens.settingsSectionOf
import dev.odinportal.lumen.home.shell.BatterySaver
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.SettingsBackup
import dev.odinportal.lumen.home.shell.ShellPreferenceDefaults
import dev.odinportal.lumen.home.shell.SpotlightOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse

import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings > Look > High contrast: the theme's tokens change with it, so every screen picks it up. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class HighContrastTest {
    @get:Rule
    val compose = createComposeRule()

    private val palette = LumenColors.Vantablack
    private val high = palette.withHighContrast()

    @Test
    fun inkIsPureWhiteAndSecondaryInkBrighter() {
        assertEquals(Color.White, high.ink)
        assertEquals(0.965f, high.ink90.alpha, 0.005f)
        assertTrue(high.ink60.alpha > palette.ink60.alpha + 0.2f)
        assertTrue(high.ink55.alpha > palette.ink55.alpha)
        assertTrue(high.ink10.alpha > palette.ink10.alpha)
        assertTrue(high.inkAt(0.5f).alpha > palette.inkAt(0.5f).alpha)
        // brighter all the way up and never past opaque
        var last = 0f
        for (step in 0..100) {
            val a = high.inkAt(step / 100f).alpha
            assertTrue(a >= last && a <= 1f && a >= step / 100f - 0.004f)
            last = a
        }
    }

    @Test
    fun shadesAndGlassBehindTextAreOpaque() {
        assertEquals(1f, high.scrim65.alpha, 0f)
        assertEquals(1f, high.scrimAt(0.6f).alpha, 0f)
        assertEquals(1f, high.glass70.alpha, 0f)
        assertEquals(1f, high.glassAt(0.86f).alpha, 0f)
        assertEquals(0f, high.scrimAt(0f).alpha, 0f)
        assertEquals(0.7f, high.scrimAt(0.35f).alpha, 0.005f)
        assertEquals(1f, high.artShadeShare(0f), 0f)
        assertEquals(0.4f, palette.artShadeShare(0.4f), 0f)
        assertEquals(1f, high.overlay.alpha, 0f)
        // the art shades' brushes are built from the same shades
        assertTrue(LumenBrushes(high, false).ringSweepColors.all { it == Color.White })
    }

    @Test
    fun focusIsWhiteAndItsRingThicker() {
        assertEquals(Color.White, high.focus)
        assertEquals(Color.Black, high.onFocus)
        val scale = LumenScale(2f, 2f, 1920f, 1080f, 1f)
        val normal = LumenStrokes(scale)
        val thick = LumenStrokes(scale, highContrast = true)
        assertTrue(thick.focusRingPx > normal.focusRingPx)
        assertTrue(thick.focusBorderPx > normal.focusBorderPx)
        assertEquals(normal.hairlinePx, thick.hairlinePx, 0f)
    }

    @Test
    fun tileRingsUseTheFocusTokensInHighContrast() {
        // QA 2026-12-05: Who's playing?'s profile rings stayed thin and in each profile's accent
        val scale = LumenScale(2f, 2f, 1920f, 1080f, 1f)
        val accent = Color(0xFF336699)
        val thin = scale.px(3f * 0.8f)
        assertEquals(accent to thin, dev.odinportal.lumen.home.ui.tileRing(palette, LumenStrokes(scale), accent, thin))
        val thick = LumenStrokes(scale, highContrast = true)
        assertEquals(Color.White to thick.focusRingPx, dev.odinportal.lumen.home.ui.tileRing(high, thick, accent, thin))
        assertEquals(Color.White to thick.focusRingPx, dev.odinportal.lumen.home.ui.tileRing(high, thick, null, thin))
    }

    @Test
    fun offLeavesThePaletteAsItIs() {
        assertFalse(palette.highContrast)
        assertSame(high, high.withHighContrast())
        assertEquals(palette.inkAt(0.6f), palette.ink.copy(alpha = 0.6f))
        assertEquals(palette.scrimAt(0.6f), palette.scrim.copy(alpha = 0.6f))
    }

    @Test
    fun theThemeProvidesTheHighContrastTokens() {
        var colors: LumenColors? = null
        var strokes: LumenStrokes? = null
        var scale: LumenScale? = null
        compose.setContent {
            LumenTheme(UiSettings(highContrast = true), reducedMotion = true) {
                colors = Lumen.colors
                strokes = Lumen.strokes
                scale = Lumen.scale
            }
        }
        compose.waitForIdle()
        val provided = checkNotNull(colors)
        assertTrue(provided.highContrast)
        assertEquals(Color.White, provided.ink)
        assertEquals(1f, provided.scrim65.alpha, 0f)
        assertTrue(checkNotNull(strokes).focusRingPx > LumenStrokes(checkNotNull(scale)).focusRingPx)
    }

    @Test
    fun theSettingRoundTripsThroughABackupAndCountsAsChanged() {
        val backup = SettingsBackup(
            swapConfirmBack = false, homeMode = HomeMode.SPOTLIGHT, interfaceSounds = true, soundVolume = 80,
            gameSongs = true, musicVolume = 50, spotlightOrder = SpotlightOrder.LAST_PLAYED,
            batterySaver = BatterySaver.WHEN_LOW, refreshPolicy = RefreshPolicy.DYNAMIC, ui = UiSettings(), downloads = MediaDownloads(),
            favourites = emptySet(), hidden = emptySet(),
        )
        val on = backup.copy(ui = UiSettings(highContrast = true))
        assertTrue(SettingsBackup.fromJson(on.toJson(), backup).ui.highContrast)
        assertFalse(SettingsBackup.fromJson(backup.toJson(), on).ui.highContrast)
        // a backup from before the setting keeps what is set now
        assertTrue(SettingsBackup.fromJson("""{"lumenBackup":1,"ui":{"oledBlack":true}}""", on).ui.highContrast)

        val d = ShellPreferenceDefaults
        fun changed(ui: UiSettings) = changedSettings(
            ui, null, d.SWAP_CONFIRM_BACK, d.INTERFACE_SOUNDS, d.SOUND_VOLUME,
            d.MUSIC_VOLUME, d.SPOTLIGHT_ORDER, d.BATTERY_SAVER, d.REFRESH_POLICY, d.HOME_MODE,
        )
        assertEquals(setOf(SettingsKeys.HIGH_CONTRAST), changed(UiSettings(highContrast = true)))
        assertTrue(changed(UiSettings()).isEmpty())
        assertEquals(SettingsGroup.ACCESSIBILITY, settingsGroupOf(SettingsKeys.HIGH_CONTRAST))
        assertEquals("Display", settingsSectionOf(SettingsKeys.HIGH_CONTRAST))
    }
}
