package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.ui.SystemShape
import dev.odinportal.lumen.home.ui.guessPlatformShape
import dev.odinportal.lumen.home.ui.platformShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Platforms of the player's own get a console icon (user, 2026-12-07), and Emulators a filter per console. */
class PlatformLookTest {
    @Test
    fun aPlatformsIconIsGuessedFromItsNameUntilOneIsPicked() {
        assertEquals(SystemShape.HANDHELD_WIDE, guessPlatformShape("Switch Ports"))
        assertEquals(SystemShape.DISC, guessPlatformShape("PS4"))
        assertEquals(SystemShape.PAD_ROUND, guessPlatformShape("PlayStation 2"))
        assertEquals(SystemShape.PAD_ROUND, guessPlatformShape("PS2"))
        assertEquals(SystemShape.MONITOR, guessPlatformShape("PC recomps"))
        assertEquals(SystemShape.CLAMSHELL, guessPlatformShape("3DS"))
        assertEquals(SystemShape.PAD_ROUND, guessPlatformShape("Favourite stuff"))
        assertEquals(SystemShape.JOYSTICK, platformShape("PS4", "JOYSTICK"))
    }

    @Test
    fun emulatorsGetAFilterPerConsoleOnceThereAreTwo() {
        fun rom(n: Int, system: String) = fakeGame(n, GameSource.EMULATION).copy(launchExtras = mapOf(Emulation.EXTRA_SYSTEM to system))
        assertTrue(systemFilters(listOf(rom(1, "nes"), rom(2, "nes"))).isEmpty())
        val filters = systemFilters(listOf(rom(1, "gbc"), rom(2, "nes"), rom(3, "nes")))
        assertEquals(listOf("system:nes", "system:gbc"), filters.map { it.key })
    }
}
