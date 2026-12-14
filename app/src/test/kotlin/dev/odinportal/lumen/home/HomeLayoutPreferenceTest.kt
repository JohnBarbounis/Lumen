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
    fun retiredLayoutsOpenSpotlightWithoutDeletingSavedPreferences() {
        for (id in listOf("LIBRARY", "GAME_LIBRARY", "ART_BOOK")) {
            file.edit().putString("home_mode", id).putString("home_layout", id).commit()
            val preferences = SharedPrefsShellPreferences(context)
            assertEquals(HomeMode.SPOTLIGHT, preferences.homeMode.value)
            preferences.setHomeMode(HomeMode.fromStorage(id)!!)
            assertEquals(HomeMode.SPOTLIGHT, preferences.homeMode.value)
            assertEquals(id, file.getString("home_layout", null))
        }
    }

    @Test
    fun oldProfileLayoutsRemainReadable() {
        for (mode in HomeMode.entries) {
            val profile = Profile("p", "Alex", emptySet(), mode)
            val restored = ProfileBook.fromJson(ProfileBook(listOf(profile), activeId = "p").toJson())
            assertEquals("Alex", restored.profiles.single().name)
            assertEquals(mode, restored.profiles.single().homeMode)
        }
    }
}
