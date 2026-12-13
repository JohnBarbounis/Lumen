package dev.odinportal.lumen.core.metadata

import android.net.Uri
import dev.odinportal.lumen.core.db.MetadataEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MetadataMappingTest {
    @Test
    fun artWithEveryFilePresentIsNotMissing() {
        val dir = Files.createTempDirectory("art").toFile()
        try {
            val row = artRow(dir)
            assertEquals(5, MetadataMapping.artFiles(row).size)
            assertFalse(MetadataMapping.hasMissingArt(row))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aMissingFileOrFolderIsMissingArt() {
        val dir = Files.createTempDirectory("art").toFile()
        try {
            val row = artRow(dir)
            File(dir, "shot_0.webp").delete()
            assertTrue("one lost screenshot", MetadataMapping.hasMissingArt(row))
            dir.deleteRecursively()
            assertTrue("the whole folder gone", MetadataMapping.hasMissingArt(row))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun onlyLocalFilesAreChecked() {
        val row = MetadataMapping.toEntity(
            GameMetadata(gameId = "android:a", coverUri = "content://provider/cover", logoUri = "android.resource://p/1", fetchedAtMillis = 9),
            artBytes = 0,
        )
        assertTrue(MetadataMapping.artFiles(row).isEmpty())
        assertFalse(MetadataMapping.hasMissingArt(row))
    }

    @Test
    fun forgottenArtKeepsTheDetailsAndIsDueAgain() {
        val dir = Files.createTempDirectory("art").toFile()
        try {
            val row = artRow(dir).copy(developer = "ATLUS", dominantColor = 1, heroBrightness = 0.5f)
            val cleared = MetadataMapping.withoutArt(row)

            assertTrue(MetadataMapping.artFiles(cleared).isEmpty())
            assertEquals("ATLUS", cleared.developer)
            assertEquals(null, cleared.dominantColor)
            assertEquals(0L, cleared.artBytes)
            assertEquals(IngestPolicy.ART_PENDING_FETCHED_AT, cleared.fetchedAtMillis)
            assertTrue(IngestPolicy.isDue(cleared, now = 10, artWanted = true))
        } finally {
            dir.deleteRecursively()
        }
    }

    /** A row whose cover, hero, logo, screenshot thumb and full image exist in [dir]. */
    private fun artRow(dir: File): MetadataEntity {
        fun file(name: String): File = File(dir, name).apply { writeBytes(byteArrayOf(1)) }
        fun uri(name: String): String = Uri.fromFile(file(name)).toString()
        val metadata = GameMetadata(
            gameId = "gamenative:STEAM:1",
            coverUri = uri("cover.webp"),
            heroUri = uri("hero.webp"),
            logoUri = uri("logo.webp"),
            screenshotUris = listOf(uri("shot_0.webp")),
            screenshotFullUris = listOf(uri("shot_0_full.webp")),
            source = MetadataProviders.STEAM,
            fetchedAtMillis = 9,
        )
        return MetadataMapping.toEntity(metadata, artBytes = 5)
    }
}
