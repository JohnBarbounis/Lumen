package dev.odinportal.lumen.core.metadata

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** The provider answered "not here" (404/403/410): a definite miss, not a transient failure. */
class HttpNotFoundException(val url: String, val code: Int) : IOException("HTTP $code for ${redactUrl(url)}")

class HttpStatusException(val url: String, val code: Int) : IOException("HTTP $code for ${redactUrl(url)}")

interface MetadataHttp {
    /** Returns the body, throws [HttpNotFoundException] for a miss and [IOException] for anything transient. */
    suspend fun get(url: String, headers: Map<String, String> = emptyMap(), maxBytes: Int = MAX_JSON_BYTES): ByteArray

    /** POSTs [body] as [contentType]; the same contract as [get]. */
    suspend fun post(
        url: String,
        body: ByteArray,
        contentType: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = MAX_JSON_BYTES,
    ): ByteArray

    companion object {
        const val MAX_JSON_BYTES = 2 * 1024 * 1024
        const val MAX_PAGE_BYTES = 4 * 1024 * 1024
        const val MAX_IMAGE_BYTES = 20 * 1024 * 1024
    }
}

internal fun redactUrl(url: String): String = url.substringBefore('?')

/**
 * Platform [HttpURLConnection] client (ADR-0008): HTTPS only, a host allowlist, no cookies, size caps, per-host minimum
 * spacing between requests, and backoff on 429/503 honouring `Retry-After` (other failures, 5xx included, back off
 * exponentially). The connection itself always runs on [Dispatchers.IO], whatever the caller's dispatcher: Android
 * throws `NetworkOnMainThreadException` for a connection made on the main thread (issue 3: RetroAchievements sign-in).
 */
class UrlConnectionHttp(
    private val userAgent: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    /** Hosts allowed besides [ALLOWED_HOSTS]: the artwork server ([ArtServer]) and the game-info relay ([GameInfoRelay]). */
    private val extraHosts: () -> Set<String> = { emptySet() },
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) : MetadataHttp {
    private val lastRequestAt = mutableMapOf<String, Long>()
    private val spacingLock = Mutex()

    override suspend fun get(url: String, headers: Map<String, String>, maxBytes: Int): ByteArray =
        request(url, null, headers, maxBytes)

    override suspend fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String>, maxBytes: Int): ByteArray =
        request(url, body, headers + ("Content-Type" to contentType), maxBytes)

    private suspend fun request(url: String, body: ByteArray?, headers: Map<String, String>, maxBytes: Int): ByteArray {
        val parsed = URL(url)
        require(parsed.protocol == "https") { "Only HTTPS is allowed: ${redactUrl(url)}" }
        val host = parsed.host.lowercase()
        require(allows(host)) { "Host not allowed: $host" }

        val retries = maxRetriesFor(host)
        var attempt = 0
        while (true) {
            awaitSpacing(host)
            val result = try {
                withContext(Dispatchers.IO) { fetchOnce(parsed, body, headers, maxBytes) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpNotFoundException) {
                throw e
            } catch (e: IOException) {
                if (attempt >= retries) throw e
                FetchResult.Retry(backoffMillis(attempt))
            }
            when (result) {
                is FetchResult.Body -> return result.bytes
                is FetchResult.Retry -> {
                    if (attempt >= retries) throw HttpStatusException(url, 429)
                    sleep(result.waitMillis)
                    attempt++
                }
            }
        }
    }

    private sealed interface FetchResult {
        class Body(val bytes: ByteArray) : FetchResult
        class Retry(val waitMillis: Long) : FetchResult
    }

    private fun fetchOnce(url: URL, body: ByteArray?, headers: Map<String, String>, maxBytes: Int): FetchResult {
        val connection = openConnection(url)
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = true
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Accept-Encoding", "identity")
            headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            when {
                code == 429 || code == 503 -> return FetchResult.Retry(retryAfterMillis(connection) ?: DEFAULT_RETRY_MS)
                code == 404 || code == 403 || code == 410 -> throw HttpNotFoundException(url.toString(), code)
                code !in 200..299 -> throw HttpStatusException(url.toString(), code)
            }
            if (connection.url.protocol != "https" || !allows(connection.url.host.lowercase())) {
                throw IOException("Redirected off the allowlist: ${connection.url.host}")
            }
            val declared = connection.contentLengthLong
            if (declared > maxBytes) throw IOException("Response too large ($declared bytes) for ${redactUrl(url.toString())}")
            return FetchResult.Body(connection.inputStream.use { readCapped(it, maxBytes) })
        } finally {
            connection.disconnect()
        }
    }

    private fun readCapped(stream: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            if (out.size() + read > maxBytes) throw IOException("Response exceeds $maxBytes bytes")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun retryAfterMillis(connection: HttpURLConnection): Long? =
        connection.getHeaderField("Retry-After")?.trim()?.toLongOrNull()?.coerceIn(1, MAX_RETRY_AFTER_S)?.times(1000)

    private fun allows(host: String): Boolean = isAllowedHost(host) || host in extraHosts()

    private suspend fun awaitSpacing(host: String) {
        val spacing = if (host !in ALLOWED_HOSTS && host in extraHosts()) ART_SERVER_SPACING_MS else spacingFor(host)
        if (spacing <= 0) return
        val wait = spacingLock.withLock {
            val now = clock()
            val next = (lastRequestAt[host] ?: 0L) + spacing
            val start = maxOf(now, next)
            lastRequestAt[host] = start
            start - now
        }
        if (wait > 0) sleep(wait)
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 20_000
        private const val MAX_RETRIES = 3
        private const val DEFAULT_RETRY_MS = 30_000L
        private const val MAX_RETRY_AFTER_S = 300L

        /** The artwork server is paced like SteamGridDB itself, and the game-info relay the same. */
        private const val ART_SERVER_SPACING_MS = 1_000L

        val ALLOWED_HOSTS = setOf(
            SteamStore.STORE_HOST,
            SteamStore.API_HOST,
            SteamStore.CDN_HOST,
            "cdn.discordapp.com",
            "cdn.akamai.steamstatic.com",
            "steamcdn-a.akamaihd.net",
            "cdn.cloudflare.steamstatic.com",
            "shared.cloudflare.steamstatic.com",
            "shared.fastly.steamstatic.com",
            "cdn.fastly.steamstatic.com",
            SteamGridDb.API_HOST,
            "cdn2.steamgriddb.com",
            Igdb.IMAGE_HOST,
            Igdb.RAWG_IMAGE_HOST,
            YouTubeTrailers.SEARCH_HOST,
            YouTubeTrailers.THUMBNAIL_HOST,
            SteamAppInfo.HOST,
            dev.odinportal.lumen.core.retro.RetroAchievementsApi.HOST,
            dev.odinportal.lumen.core.retro.RetroAchievementsApi.MEDIA_HOST,
        ) + dev.odinportal.lumen.core.store.StoreFeeds.HOSTS + dev.odinportal.lumen.core.news.NewsFeed.HOSTS

        fun isAllowedHost(host: String): Boolean = host in ALLOWED_HOSTS

        /** Steam storefront: about one request per 1.5 s; the CDNs are not throttled. */
        fun spacingFor(host: String): Long = when (host) {
            SteamStore.STORE_HOST -> 1_500
            SteamStore.API_HOST -> 500
            SteamGridDb.API_HOST -> 1_000
            YouTubeTrailers.SEARCH_HOST -> 3_000
            SteamAppInfo.HOST -> 1_000
            dev.odinportal.lumen.core.retro.RetroAchievementsApi.HOST -> 500
            dev.odinportal.lumen.core.store.StoreFeeds.CHEAPSHARK -> 1_000
            else -> 0
        }

        /** A fallback source answers at once or not at all: no retry, so a rate limit never holds up the ingest. */
        fun maxRetriesFor(host: String): Int = when (host) {
            SteamAppInfo.HOST -> 0
            // a page waits on it: one retry, then a short message
            dev.odinportal.lumen.core.retro.RetroAchievementsApi.HOST -> 1
            else -> MAX_RETRIES
        }

        fun backoffMillis(attempt: Int): Long = 2_000L shl attempt.coerceIn(0, 6)
    }
}
