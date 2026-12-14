package dev.odinportal.lumen.home.screens

import android.app.Application
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.fakes.FakeMetadataRepository
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import dev.odinportal.lumen.home.shell.Destination
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.robolectric.annotation.GraphicsMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Spotlight shows the game's name in Selene's hero font when it has no logo, or when its logo file can't be read. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class LogoFallbackTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun start(metadata: Map<String, GameMetadata>, title: String = "Game 1"): ShellController {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val games = listOf(fakeGame(1).copy(title = title), fakeGame(2))
        val shell = FakeShell(games = games, scope = scope, metadata = FakeMetadataRepository(metadata))
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
        return controller
    }

    @Test
    fun aGameWithoutALogoShowsItsName() {
        start(emptyMap())
        compose.onNodeWithTag(HomeKeys.SPOTLIGHT_NAME).assertTextEquals("Game 1")
    }

    @Test
    fun aLogoThatCantBeReadShowsTheNameInstead() {
        start(mapOf("g1" to GameMetadata(gameId = "g1", logoUri = "file:///nowhere/g1/logo.webp")))
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithTag(HomeKeys.SPOTLIGHT_NAME).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(HomeKeys.SPOTLIGHT_NAME).assertTextEquals("Game 1")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w960dp-h540dp-land-xhdpi") // the device's 1920 x 1080
    fun aLongNameWithoutALogoFitsTwoLinesOnTheGamePage() {
        // Selene lets the name in place of the logo run 1100 wide (GameDetails.xaml); in the logo's 680 this one is cut
        val controller = start(emptyMap(), title = "Ori and the Blind Forest: Definitive Edition")
        compose.runOnUiThread { controller.navigate(Destination.Details("g1")) }
        compose.waitForIdle()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(DetailsKeys.TITLE).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        assertFalse("the name isn't cut off", layouts.single().hasVisualOverflow)
        assertEquals(2, layouts.single().lineCount)
    }

}
