package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.ui.SettingsItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {
    private val items = listOf(
        SettingsItem.Toggle("oled_black", "OLED black", checked = false, onToggle = {}),
        SettingsItem.Toggle("reduced_motion", "Reduce motion", about = "Also on when Android's Remove animations is on.", checked = false, onToggle = {}),
        SettingsItem.Action("about", "About & credits", onActivate = {}),
        SettingsItem.Action(SettingsKeys.GAME_SOURCES, "Game sources", onActivate = {}),
    )

    @Test
    fun namesStartingWithTheWordsComeFirstAndEachSaysWhereItIs() {
        val hits = findSettings(items, "o")
        assertEquals("oled_black", hits.first().key)
        assertEquals("System · More", hits.first().where)
    }

    @Test
    fun everyWordMustBeInTheNameDescriptionGroupOrSection() {
        assertEquals(listOf("reduced_motion"), findSettings(items, "remove animations").map { it.key })
        assertEquals(listOf(SettingsKeys.GAME_SOURCES), findSettings(items, "emulators sources").map { it.key })
        assertTrue(findSettings(items, "   ").isEmpty())
        assertTrue(findSettings(items, "qq").isEmpty())
    }

    @Test
    fun changedGathersRowsUnderTheirGroupsInGroupOrder() {
        val rows = settingsRowsFor(SettingsGroup.CHANGED, items, setOf("oled_black", SettingsKeys.GAME_SOURCES))
        assertEquals(
            listOf("header:System", "oled_black", "header:Games and Emulators", SettingsKeys.GAME_SOURCES),
            rows.map { it.key },
        )
        assertTrue(settingsRowsFor(SettingsGroup.CHANGED, items, emptySet()).isEmpty())
        assertTrue(settingsRowsFor(SettingsGroup.SEARCH, items).isEmpty())
    }
}
