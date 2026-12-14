package dev.odinportal.lumen.core.saves

import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameIds
import dev.odinportal.lumen.core.library.GameSource
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale

/** Identifies games independently of their local database row, ROM path and displayed title. */
object CloudGameKey {
    @Throws(IOException::class)
    fun of(game: GameEntry, openRom: () -> InputStream): String {
        val identity = when (game.source) {
            GameSource.ANDROID_NATIVE -> {
                if (game.packageName.isBlank() || game.id != GameIds.android(game.packageName)) {
                    throw IOException("This app shortcut has no stable cloud identity")
                }
                "android:${game.packageName}"
            }
            GameSource.GAMENATIVE, GameSource.DROIDDECK -> {
                val prefix = if (game.source == GameSource.GAMENATIVE) "gamenative:" else "droiddeck:"
                val parts = game.id.removePrefix(prefix).split(':')
                if (!game.id.startsWith(prefix) || parts.size != 2 || parts.any { it.isBlank() }) {
                    throw IOException("This game has no stable cloud identity")
                }
                "$prefix${parts[0].lowercase(Locale.ROOT)}:${parts[1]}"
            }
            GameSource.EMULATION -> {
                val system = game.launchExtras[Emulation.EXTRA_SYSTEM]?.takeIf { it.matches(Regex("[a-z0-9_]+")) }
                    ?: throw IOException("This game has no stable system ID")
                val document = game.launchExtras[Emulation.EXTRA_DOCUMENT_ID] ?: throw IOException("ROM not available")
                val extension = document.substringAfterLast('.', "").lowercase(Locale.ROOT)
                if (extension.isBlank() || extension in MULTIFILE_EXTENSIONS) {
                    throw IOException("This ROM needs a different cloud identity")
                }
                val digest = MessageDigest.getInstance("SHA-256")
                openRom().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                }
                "rom:$system:${hex(digest.digest())}"
            }
            GameSource.MOONLIGHT -> throw IOException("Streaming saves are on the host")
        }
        return hex(MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8)))
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private val MULTIFILE_EXTENSIONS = setOf("cue", "m3u", "gdi", "ccd", "desktop", "nutshell", "ps3")
}
