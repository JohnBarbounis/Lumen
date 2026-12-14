package dev.odinportal.lumen.home.screens

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.theme.BatteryDigits
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenTheme
import dev.odinportal.lumen.home.theme.NotoSans
import dev.odinportal.lumen.home.theme.PixelifySans
import dev.odinportal.lumen.home.theme.forLogoFallback
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.BATTERY_NUB_GAP
import dev.odinportal.lumen.home.ui.BATTERY_NUB_WIDTH
import dev.odinportal.lumen.home.ui.PillBattery
import dev.odinportal.lumen.home.ui.SYSTEM_ICON_TAG
import dev.odinportal.lumen.home.ui.StatRow
import dev.odinportal.lumen.home.ui.SystemShape
import dev.odinportal.lumen.home.ui.batteryTextStyle
import dev.odinportal.lumen.home.ui.systemBadge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * User, 2026-12-06: a ROM without a logo shows its name in a retro face (Pixelify Sans) on Spotlight, Collection and
 * Details; its Platform stat shows the system's icon; the battery's level is in Nunito's rounded digits.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RetroTitleAndSystemIconTest {
    @get:Rule
    val compose = createComposeRule()

    private var scope: CoroutineScope? = null

    @After
    fun tearDown() {
        scope?.cancel()
    }

    private fun rom(title: String, system: String = "nds"): GameEntry =
        fakeGame(1, GameSource.EMULATION).copy(title = title, launchExtras = mapOf(Emulation.EXTRA_SYSTEM to system))

    private fun start(game: GameEntry, mode: HomeMode): ShellController {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { scope = it }
        val shell = FakeShell(games = listOf(game), scope = scope)
        shell.preferences.setHomeMode(mode)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
        return controller
    }

    private fun layout(tag: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        return layouts.single()
    }

    private fun shot(name: String) {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File("build/screenshots").mkdirs()
        File("build/screenshots/$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun onlyEmulatorGamesGetTheRetroFace() {
        val base = TextStyle(fontFamily = NotoSans)
        assertEquals(PixelifySans, base.forLogoFallback(GameSource.EMULATION).fontFamily)
        GameSource.entries.filter { it != GameSource.EMULATION }.forEach {
            assertEquals(it.name, NotoSans, base.forLogoFallback(it).fontFamily)
        }
    }

    @Test
    fun aRomWithoutALogoShowsItsNameInTheRetroFaceOnSpotlight() {
        start(rom("Pokémon Émeraude", system = "gba"), HomeMode.SPOTLIGHT)
        val name = layout(HomeKeys.SPOTLIGHT_NAME)
        assertEquals(PixelifySans, name.layoutInput.style.fontFamily)
        // (Spotlight's layout result reports an overflow for any name, Noto Sans too: check the line itself)
        assertEquals(1, name.lineCount)
        assertFalse("the name isn't cut off", name.isLineEllipsized(0))
        assertTrue(name.size.height <= name.layoutInput.constraints.maxHeight)
        shot("retro-spotlight-2x")
    }

    @Test
    fun anAndroidGameKeepsNotoSans() {
        start(fakeGame(1).copy(title = "Pokémon Émeraude"), HomeMode.SPOTLIGHT)
        val n = layout(HomeKeys.SPOTLIGHT_NAME)
        assertEquals(NotoSans, n.layoutInput.style.fontFamily)
    }


    @Test
    fun aLongRomNameFitsTwoLinesOnTheGamePage() {
        val controller = start(rom("Pokémon Mystery Dungeon: Explorers of Sky", system = "gba"), HomeMode.SPOTLIGHT)
        compose.runOnUiThread { controller.navigate(Destination.Details("g1")) }
        compose.waitForIdle()
        val details = layout(DetailsKeys.TITLE)
        assertEquals(PixelifySans, details.layoutInput.style.fontFamily)
        assertFalse(details.hasVisualOverflow)
        assertTrue(details.lineCount <= 2)
        shot("retro-details-2x")
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-mdpi")
    fun romHeroAt1x() {
        start(rom("Pokémon Émeraude", system = "gba"), HomeMode.SPOTLIGHT)
        assertEquals(PixelifySans, layout(HomeKeys.SPOTLIGHT_NAME).layoutInput.style.fontFamily)
        shot("retro-spotlight-1x")
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-xxhdpi")
    fun romHeroAt3x() {
        start(rom("Pokémon Émeraude", system = "gba"), HomeMode.SPOTLIGHT)
        assertEquals(PixelifySans, layout(HomeKeys.SPOTLIGHT_NAME).layoutInput.style.fontFamily)
        shot("retro-spotlight-3x")
    }

    @Test
    fun knownSystemsMapAndUnknownOnesFallBack() {
        val expected = mapOf(
            "windows" to "Windows PC", "nes" to "Nintendo Entertainment System", "snes" to "Super Nintendo", "gb" to "Game Boy", "gbc" to "Game Boy Color",
            "gba" to "Game Boy Advance", "n64" to "Nintendo 64", "nds" to "Nintendo DS", "psx" to "PlayStation",
            "ps2" to "PlayStation 2", "ps3" to "PlayStation 3", "psp" to "PlayStation Portable", "megadrive" to "Mega Drive / Genesis",
            "saturn" to "Sega Saturn", "dreamcast" to "Dreamcast", "arcade" to "Arcade",
        )
        expected.forEach { (id, name) -> assertEquals(id, name, systemBadge(id)?.fullName) }
        assertEquals("GBC", systemBadge("GBC")?.short)
        assertEquals(SystemShape.HANDHELD_TALL, systemBadge("gb")?.shape)
        assertEquals(SystemShape.DISC, systemBadge("psx")?.shape)
        // every system Lumen scans has an icon
        Emulation.systems.forEach { assertTrue("${it.id} has a badge", systemBadge(it.id) != null) }
        assertNull(systemBadge("vectrex"))
        assertNull(systemBadge(null))

        assertEquals("Game Boy Color", sourceStat("Platform", GameSource.EMULATION, null, "gbc").value)
        assertEquals("Emulators", sourceStat("Platform", GameSource.EMULATION, null, "vectrex").value)
        assertEquals("Emulators", sourceStat("Platform", GameSource.EMULATION, null, null).value)
        // a system id only counts for a ROM
        assertNotEquals("Game Boy Color", sourceStat("Platform", GameSource.ANDROID_NATIVE, null, "gbc").value)
    }


    @Test
    fun anUnknownSystemKeepsTheGenericGlyph() {
        start(rom("Some Game", system = "vectrex"), HomeMode.SPOTLIGHT)
        assertTrue(compose.onAllNodesWithTag(SYSTEM_ICON_TAG, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun theBatteryUsesNunitoDigits() {
        val style = batteryTextStyle(16.5f.sp)
        assertEquals(BatteryDigits, style.fontFamily)
        assertEquals("tnum", style.fontFeatureSettings)
        var inter = 0
        var fallback = 0
        var bodyPx = 0f
        compose.setContent {
            LumenTheme(UiSettings(reducedMotion = true), reducedMotion = true) {
                val measurer = rememberTextMeasurer()
                val size = Lumen.scale.sp(16.5f)
                inter = measurer.measure("100", batteryTextStyle(size)).size.width
                fallback = measurer.measure("100", batteryTextStyle(size).copy(fontFamily = FontFamily.Default)).size.width
                // the pill's body: 57 su less the nub and its gap (27 su tall)
                bodyPx = with(Lumen.scale) { px(57f) - px(27f) * (BATTERY_NUB_WIDTH + BATTERY_NUB_GAP) }
            }
        }
        compose.waitForIdle()
        assertNotEquals("Nunito is the font drawn, not the system's", fallback, inter)
        assertTrue("\"100\" ($inter px) fits the pill ($bodyPx px) with room either side", inter < bodyPx * 0.75f)
    }

    private fun lookSheet(name: String) {
        compose.setContent {
            LumenTheme(UiSettings(reducedMotion = true), reducedMotion = true) {
                Column(Modifier.testTag("sheet").background(Color(0xFF14161C)).padding(16.dp)) {
                    Box(Modifier.padding(8.dp)) { PillBattery(100, charging = false, saver = false, showPercent = true) }
                    Box(Modifier.padding(8.dp)) { PillBattery(64, charging = true, saver = false, showPercent = true) }
                    Box(Modifier.padding(8.dp)) { PillBattery(18, charging = false, saver = false, showPercent = true) }
                    Box(Modifier.padding(8.dp)) { PillBattery(62, charging = false, saver = false, showPercent = true) }
                    listOf("nes", "snes", "gbc", "gba", "nds", "psx", "megadrive", "arcade", "wii").chunked(3).forEach { ids ->
                        Box(Modifier.padding(top = 12.su)) {
                            StatRow(ids.map { sourceStat("Platform", GameSource.EMULATION, null, it) })
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val bitmap = compose.onNodeWithTag("sheet").captureToImage().asAndroidBitmap()
        File("build/screenshots").mkdirs()
        File("build/screenshots/$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-mdpi")
    fun batteryAndPlatformAt1x() = lookSheet("battery-platform-1x")

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-xxhdpi")
    fun batteryAndPlatformAt3x() = lookSheet("battery-platform-3x")
}
