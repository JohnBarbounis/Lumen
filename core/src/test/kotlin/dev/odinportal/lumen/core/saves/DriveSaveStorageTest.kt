package dev.odinportal.lumen.core.saves

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DriveSaveStorageTest {
    private val key = "a".repeat(64)
    private val token = "private-access-token"

    @Test
    fun listsEveryPageAndOrdersVersionsByDriveCreationTime() {
        val requests = mutableListOf<DriveSaveRequest>()
        val storage = DriveSaveStorage(token) { request ->
            requests += request
            if (requests.size == 1) {
                """{"nextPageToken":"next","files":[{"id":"older","name":"lumen-save-v1-$key","createdTime":"2026-01-01T00:00:00Z"}]}""".toByteArray()
            } else {
                """{"files":[{"id":"newer","name":"lumen-save-v1-$key","createdTime":"2026-01-02T00:00:00Z"}]}""".toByteArray()
            }
        }
        assertEquals(listOf("newer", "older"), storage.list(key).map { it.fileId })
        assertTrue(requests.first().url.contains("spaces=appDataFolder"))
        assertTrue(requests.last().url.contains("pageToken=next"))
        assertFalse(requests.first().toString().contains(token))
        assertFalse(requests.first().url.contains(token))
    }

    @Test
    fun refusesIncompleteOrRepeatedPages() {
        val incomplete = DriveSaveStorage(token) {
            """{"incompleteSearch":true,"files":[]}""".toByteArray()
        }
        assertThrows(IOException::class.java) { incomplete.list(key) }

        val repeated = DriveSaveStorage(token) {
            """{"nextPageToken":"again","files":[]}""".toByteArray()
        }
        assertThrows(IOException::class.java) { repeated.list(key) }
    }

    @Test
    fun uploadsANewFileToAppDataAndDownloadsItsContent() {
        val contents = byteArrayOf(1, 0, -1, 3)
        var upload: DriveSaveRequest? = null
        val storage = DriveSaveStorage(token) { request ->
            if (request.method == "POST") {
                upload = request
                """{"id":"file-123"}""".toByteArray()
            } else {
                contents
            }
        }
        assertEquals("file-123", storage.upload(key, contents))
        val sent = requireNotNull(upload)
        assertTrue(sent.url.contains("uploadType=multipart"))
        assertTrue(requireNotNull(sent.contentType).startsWith("multipart/related;"))
        val body = requireNotNull(sent.body)
        assertTrue(String(body, Charsets.ISO_8859_1).contains(""""parents":["appDataFolder"]"""))
        assertTrue(body.toList().windowed(contents.size).any { it == contents.toList() })
        assertArrayEquals(contents, storage.download("file-123"))
    }

    @Test
    fun rejectsInvalidIdentifiersAndOversizedSaves() {
        val storage = DriveSaveStorage(token) { throw AssertionError("Unexpected request") }
        assertThrows(IllegalArgumentException::class.java) { storage.list("../other") }
        assertThrows(IllegalArgumentException::class.java) { storage.download("../other") }
        assertThrows(IllegalArgumentException::class.java) { storage.upload(key, ByteArray(DriveSaveStorage.MAX_UPLOAD_BYTES + 1)) }
    }
}
