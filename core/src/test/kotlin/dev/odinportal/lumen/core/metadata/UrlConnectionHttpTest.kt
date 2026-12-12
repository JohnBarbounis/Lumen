package dev.odinportal.lumen.core.metadata

import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class UrlConnectionHttpTest {
    /** Answers 200 with [body]; records the thread the request was made on. */
    private class RecordingConnection(url: URL, private val body: ByteArray, private val onRequest: () -> Unit) : HttpURLConnection(url) {
        override fun connect() = onRequest()
        override fun getResponseCode(): Int {
            onRequest()
            return 200
        }
        override fun getInputStream(): InputStream = ByteArrayInputStream(body)
        override fun disconnect() = Unit
        override fun usingProxy() = false
    }

    @Test
    fun onlyDiscordAvatarCdnIsAllowedForDiscordImages() {
        assertTrue(UrlConnectionHttp.isAllowedHost("cdn.discordapp.com"))
        assertFalse(UrlConnectionHttp.isAllowedHost("discordapp.com"))
    }

    @Test
    fun aCallFromTheMainThreadMakesItsRequestOffIt() {
        // GitHub #3: RetroAchievements sign-in called this from the main thread (NetworkOnMainThreadException)
        var requestedOn: Thread? = null
        val http = UrlConnectionHttp("test", openConnection = { url ->
            RecordingConnection(url, "{}".toByteArray()) { requestedOn = Thread.currentThread() }
        })
        var mainThread: Thread? = null
        val main = Executors.newSingleThreadExecutor { task -> Thread(task, "main").also { mainThread = it } }.asCoroutineDispatcher()
        val body = main.use { dispatcher ->
            runBlocking(dispatcher) { http.get("https://retroachievements.org/API/API_GetUserProfile.php?u=a&y=b") }
        }
        assertEquals("{}", String(body))
        assertNotNull(requestedOn)
        assertNotNull(mainThread)
        assertNotEquals(mainThread, requestedOn)
    }
}
