package dev.odinportal.lumen.core.saves

import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

class CloudGameKeyTest {
    private fun game(id: String, source: GameSource, extras: Map<String, String> = emptyMap()) = GameEntry(
        id = id,
        title = "Game",
        packageName = "com.example.game",
        component = null,
        source = source,
        lastPlayedAtMillis = null,
        totalPlayMillis = 0,
        launchExtras = extras,
    )

    @Test
    fun androidGameIdentityUsesPackageNotTitle() {
        val first = game("android:com.example.game", GameSource.ANDROID_NATIVE)
        assertEquals(CloudGameKey.of(first) { error("No ROM") }, CloudGameKey.of(first.copy(title = "Other")) { error("No ROM") })
        assertThrows(IOException::class.java) {
            CloudGameKey.of(first.copy(id = "shortcut:com.example.game:one")) { error("No ROM") }
        }
    }

    @Test
    fun romIdentityUsesSystemAndBytesNotThePath() {
        val extras = mapOf(Emulation.EXTRA_SYSTEM to "snes", Emulation.EXTRA_DOCUMENT_ID to "one/game.sfc")
        val first = game("rom:snes:one/game.sfc", GameSource.EMULATION, extras)
        val moved = first.copy(id = "rom:snes:two/renamed.sfc", launchExtras = extras + (Emulation.EXTRA_DOCUMENT_ID to "two/renamed.sfc"))
        fun key(entry: GameEntry, bytes: String) = CloudGameKey.of(entry) { ByteArrayInputStream(bytes.toByteArray()) }
        assertEquals(key(first, "rom"), key(moved, "rom"))
        assertNotEquals(key(first, "rom"), key(moved, "different"))
        assertNotEquals(key(first, "rom"), key(moved.copy(launchExtras = moved.launchExtras + (Emulation.EXTRA_SYSTEM to "nes")), "rom"))
    }

    @Test
    fun unsupportedMultiFileRomsAreNotMatchedByTheirNames() {
        val entry = game("rom:psx:game.cue", GameSource.EMULATION, mapOf(
            Emulation.EXTRA_SYSTEM to "psx",
            Emulation.EXTRA_DOCUMENT_ID to "game.cue",
        ))
        assertThrows(IOException::class.java) { CloudGameKey.of(entry) { error("Must not read a cue") } }
    }
}
