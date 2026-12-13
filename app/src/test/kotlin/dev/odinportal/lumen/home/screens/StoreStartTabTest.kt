package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.shell.BatterySaver
import dev.odinportal.lumen.home.display.RefreshPolicy
import dev.odinportal.lumen.home.shell.SettingsBackup
import dev.odinportal.lumen.home.shell.ShellPreferenceDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Selene's "Store opens on" (`SeleneCore.cs`): the Store starts on the chosen store tab. */
@RunWith(RobolectricTestRunner::class)
class StoreStartTabTest {
    @Test
    fun theStoreOpensOnTheChosenTabThenRemembersWhereThePlayerWas() {
        val spot = StoreSpot()
        assertEquals("first open: the chosen tab", 2, spot.open(2))
        spot.tab = 4
        spot.row = 3
        assertEquals("back from a game's page: where the player was", 4, spot.open(2))
        assertEquals(3, spot.row)
    }

    @Test
    fun aNewChoiceInSettingsStartsTheStoreThereAgain() {
        val spot = StoreSpot()
        spot.open(0)
        spot.tab = 3
        spot.row = 2
        assertEquals(1, spot.open(1))
        assertEquals("from the top", 0, spot.row)
    }

    @Test
    fun anOutOfRangeChoiceStaysOnATab() {
        assertEquals(STORE_TABS.lastIndex, StoreSpot().open(99))
        assertEquals(0, StoreSpot().open(-1))
    }

    @Test
    fun itSitsInTheStoreGroupShowsInChangedAndIsBackedUp() {
        assertEquals(SettingsGroup.STORE, settingsGroupOf(SettingsKeys.STORE_START_TAB))
        assertEquals(null, settingsSectionOf(SettingsKeys.STORE_START_TAB))
        val d = ShellPreferenceDefaults
        fun changed(tab: Int?) = changedSettings(
            UiSettings(), null, d.SWAP_CONFIRM_BACK, d.INTERFACE_SOUNDS, d.SOUND_VOLUME,
            d.MUSIC_VOLUME, d.SPOTLIGHT_ORDER, BatterySaver.WHEN_LOW, RefreshPolicy.DYNAMIC, d.HOME_MODE,
            storeStartTab = tab,
        )
        assertFalse(SettingsKeys.STORE_START_TAB in changed(0))
        assertTrue(SettingsKeys.STORE_START_TAB in changed(3))
        assertFalse("no Store, no row", SettingsKeys.STORE_START_TAB in changed(null))

        val json = """{"lumenBackup":1,"shell":{"storeStartTab":3}}"""
        val base = SettingsBackup(
            swapConfirmBack = false, homeMode = d.HOME_MODE, interfaceSounds = true, soundVolume = 80,
            gameSongs = true, musicVolume = 50, spotlightOrder = d.SPOTLIGHT_ORDER,
            batterySaver = BatterySaver.WHEN_LOW, refreshPolicy = RefreshPolicy.DYNAMIC, ui = UiSettings(), downloads = null,
            favourites = emptySet(), hidden = emptySet(),
        )
        assertEquals(base.copy(storeStartTab = 4), SettingsBackup.fromJson(base.copy(storeStartTab = 4).toJson(), base))
        assertEquals(3, SettingsBackup.fromJson(json, base).storeStartTab)
        assertEquals("an older backup keeps the current choice", 5, SettingsBackup.fromJson("""{"lumenBackup":1,"shell":{}}""", base.copy(storeStartTab = 5)).storeStartTab)
    }
}
