package dev.odinportal.lumen.home

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.Profile
import dev.odinportal.lumen.home.shell.ProfileBook
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The home layout choice survives the rename (user, 2026-12-07: today's Library became Shelf, the new grid is Library):
 * a stored "LIBRARY" still opens Shelf, the choice survives a restart, and older builds only ever read values they know.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HomeLayoutPreferenceTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val file get() = context.getSharedPreferences(SharedPrefsShellPreferences.FILE_NAME, Context.MODE_PRIVATE)

    @Before
    fun clear() {
        file.edit().clear().commit()
    }

    @Test
    fun nothingStoredOpensSpotlight() {
        assertEquals(HomeMode.SPOTLIGHT, SharedPrefsShellPreferences(context).homeMode.value)
    }

    @Test
    fun theOldLibraryChoiceOpensShelf() {
        file.edit().putString("home_mode", "LIBRARY").commit()
        assertEquals(HomeMode.SHELF, SharedPrefsShellPreferences(context).homeMode.value)
        assertEquals("View still switches to it", HomeMode.SHELF, SharedPrefsShellPreferences(context).otherHomeMode)
    }

    @Test
    fun theOldSpotlightChoiceStaysSpotlight() {
        file.edit().putString("home_mode", "SPOTLIGHT").commit()
        assertEquals(HomeMode.SPOTLIGHT, SharedPrefsShellPreferences(context).homeMode.value)
    }

    @Test
    fun everyLayoutSurvivesARestart() {
        for (mode in HomeMode.entries) {
            SharedPrefsShellPreferences(context).setHomeMode(mode)
            assertEquals(mode, SharedPrefsShellPreferences(context).homeMode.value)
        }
    }

    /** Older builds read only "home_mode" and stop on a value they don't know: the grid leaves Spotlight there. */
    @Test
    fun theOldKeyOnlyEverHoldsWhatOlderBuildsKnow() {
        val prefs = SharedPrefsShellPreferences(context)
        prefs.setHomeMode(HomeMode.LIBRARY)
        assertEquals("SPOTLIGHT", file.getString("home_mode", null))
        prefs.setHomeMode(HomeMode.SHELF)
        assertEquals("LIBRARY", file.getString("home_mode", null))
    }

    @Test
    fun viewRemembersTheLastOtherLayoutAcrossARestart() {
        val prefs = SharedPrefsShellPreferences(context)
        prefs.setHomeMode(HomeMode.LIBRARY)
        prefs.setHomeMode(HomeMode.SPOTLIGHT)
        assertEquals(HomeMode.LIBRARY, SharedPrefsShellPreferences(context).otherHomeMode)
    }

    @Test
    fun storageIdsKeepTheOldNameForShelf() {
        assertEquals(HomeMode.SHELF, HomeMode.fromStorage("LIBRARY"))
        assertEquals(HomeMode.SPOTLIGHT, HomeMode.fromStorage("SPOTLIGHT"))
        assertEquals(HomeMode.LIBRARY, HomeMode.fromStorage("GAME_LIBRARY"))
        assertEquals(HomeMode.ART_BOOK, HomeMode.fromStorage("ART_BOOK"))
        assertEquals(null, HomeMode.fromStorage("NOT_A_LAYOUT"))
        assertEquals("ids are unique", HomeMode.entries.size, HomeMode.entries.map { it.storageId }.toSet().size)
    }

    @Test
    fun aProfileSavedWithTheOldLibraryKeepsShelf() {
        val shelf = Profile("p", "Alex", emptySet(), HomeMode.SHELF)
        val json = ProfileBook(listOf(shelf), activeId = "p").toJson()
        // what builds before the rename wrote for the same profile
        assertEquals(true, json.contains("\"home\":\"LIBRARY\""))
        assertEquals(HomeMode.SHELF, ProfileBook.fromJson(json).profiles.single().homeMode)
        val grid = ProfileBook(listOf(shelf.copy(homeMode = HomeMode.LIBRARY)), activeId = "p").toJson()
        assertEquals(HomeMode.LIBRARY, ProfileBook.fromJson(grid).profiles.single().homeMode)
    }
}
