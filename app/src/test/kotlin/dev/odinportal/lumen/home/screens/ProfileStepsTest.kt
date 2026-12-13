package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ProfileManager
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class ProfileStepsTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val shell = FakeShell(games = listOf(fakeGame(1)), scope = scope)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.runOnUiThread { controller.navigate(Destination.ProfileEdit(null)) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        router.reset()
        scope.cancel()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    @Test
    fun theNameStepAsksSeleneQuestion() {
        compose.onNodeWithText("What should we call you?").assertExists()
    }

    @Test
    fun namingSomeoneSavesNothingAndBGoesBackOneStepAtATime() {
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_BUTTON_START)
        assertEquals(Destination.AvatarPicker(ProfileManager.DRAFT_ID), controller.navigator.current.destination)
        assertTrue("not created before the last step", controller.profiles.book.profiles.isEmpty())
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(Destination.ProfileEdit(null), controller.navigator.current.destination)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(Destination.Home, controller.navigator.current.destination)
        assertNull("B out of the first step drops them", controller.profiles.draft)
        assertTrue(controller.profiles.book.profiles.isEmpty())
    }

    @Test
    fun editingANameTypesAfterIt() {
        // QA 2026-12-05: the cursor opened before the name, so typing went in front of it
        press(KeyEvent.KEYCODE_BUTTON_B)
        press(KeyEvent.KEYCODE_BUTTON_B)
        compose.runOnUiThread { kotlinx.coroutines.runBlocking { controller.profiles.add("Ana") } }
        val ana = controller.profiles.book.profiles.first { it.name == "Ana" }
        compose.runOnUiThread { controller.navigate(Destination.ProfileEdit(ana.id)) }
        compose.waitForIdle()
        compose.onNodeWithTag(PROFILE_NAME_FIELD).performTextInput("bel")
        press(KeyEvent.KEYCODE_BUTTON_START)
        assertEquals("Anabel", controller.profiles.book.profiles.first { it.id == ana.id }.name)
    }

    /** QA 2026-12-05: editing someone with a picture showed their initial instead of it on the name step. */
    @Test
    fun editingSomeoneShowsTheirPictureNotTheirInitial() {
        press(KeyEvent.KEYCODE_BUTTON_B)
        press(KeyEvent.KEYCODE_BUTTON_B)
        compose.runOnUiThread { kotlinx.coroutines.runBlocking { controller.profiles.add("Player 1") } }
        val player = controller.profiles.book.profiles.first { it.name == "Player 1" }
        compose.runOnUiThread { controller.profiles.setAvatar(player.id, "avatars/cat.gif") }
        compose.runOnUiThread { controller.navigate(Destination.ProfileEdit(player.id)) }
        compose.waitForIdle()
        compose.onNodeWithText("What should we call you?").assertExists()
        compose.onNodeWithText("P").assertDoesNotExist()
    }
}
