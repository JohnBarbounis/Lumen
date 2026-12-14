package dev.odinportal.lumen.core.saves

import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.UUID

data class DriveSaveVersion(val fileId: String, val createdAt: Instant)

/** Immutable single-file versions in the signed-in user's Google Drive app-data folder. */
class DriveSaveStorage(
    private val accessToken: String,
    private val transport: DriveSaveTransport = DriveSaveHttpTransport,
) {
    init {
        require(accessToken.isNotBlank()) { "Google Drive authorization is required" }
    }

    @Throws(IOException::class)
    fun list(gameKey: String): List<DriveSaveVersion> {
        val name = fileName(gameKey)
        val versions = mutableListOf<DriveSaveVersion>()
        val fileIds = mutableSetOf<String>()
        val tokens = mutableSetOf<String>()
        var pageToken: String? = null
        do {
            val parameters = linkedMapOf(
                "spaces" to "appDataFolder",
                "q" to "name = '$name' and trashed = false",
                "pageSize" to "100",
                "fields" to "nextPageToken,incompleteSearch,files(id,name,createdTime)",
            )
            pageToken?.let { parameters["pageToken"] = it }
            val body = transport.execute(DriveSaveRequest("GET", "$FILES?${query(parameters)}", accessToken))
            val page = parseObject(body)
            try {
                if (page.has("incompleteSearch")) {
                    if (page.get("incompleteSearch") !is Boolean) throw IOException("Invalid Google Drive listing status")
                    if (page.getBoolean("incompleteSearch")) throw IOException("Google Drive returned an incomplete listing")
                }
                val items = page.getJSONArray("files")
                for (i in 0 until items.length()) {
                    val item = items.getJSONObject(i)
                    if (item.getString("name") != name) throw IOException("Unexpected Google Drive file")
                    val id = item.getString("id")
                    if (!validFileId(id) || !fileIds.add(id)) throw IOException("Invalid Google Drive file ID")
                    val createdAt = try {
                        Instant.parse(item.getString("createdTime"))
                    } catch (e: DateTimeParseException) {
                        throw IOException("Invalid Google Drive creation time", e)
                    }
                    versions.add(DriveSaveVersion(id, createdAt))
                }
                pageToken = if (page.has("nextPageToken") && !page.isNull("nextPageToken")) {
                    page.getString("nextPageToken").also {
                        if (it.isBlank() || !tokens.add(it)) throw IOException("Invalid Google Drive page token")
                    }
                } else {
                    null
                }
            } catch (e: JSONException) {
                throw IOException("Invalid Google Drive response", e)
            }
        } while (pageToken != null)
        return versions.sortedWith(compareByDescending<DriveSaveVersion> { it.createdAt }.thenBy { it.fileId })
    }

    /**
     * Creates a new version, never overwriting an existing cloud file. A failed request may have reached Drive;
     * callers must not automatically retry without showing the outcome.
     */
    @Throws(IOException::class)
    fun upload(gameKey: String, contents: ByteArray): String {
        require(contents.size <= MAX_UPLOAD_BYTES) { "Save exceeds the multipart upload limit" }
        val name = fileName(gameKey)
        val boundary = "lumen-${UUID.randomUUID()}"
        val metadata = JSONObject()
            .put("name", name)
            .put("parents", org.json.JSONArray().put("appDataFolder"))
            .put("mimeType", "application/octet-stream")
            .toString()
        val body = ByteArrayOutputStream().apply {
            write("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n".toByteArray(Charsets.UTF_8))
            write(metadata.toByteArray(Charsets.UTF_8))
            write("\r\n--$boundary\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray(Charsets.UTF_8))
            write(contents)
            write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
        }.toByteArray()
        val response = transport.execute(
            DriveSaveRequest(
                method = "POST",
                url = "$UPLOAD?uploadType=multipart&fields=id",
                accessToken = accessToken,
                contentType = "multipart/related; boundary=$boundary",
                body = body,
            ),
        )
        val id = try {
            parseObject(response).getString("id")
        } catch (e: JSONException) {
            throw IOException("Invalid Google Drive upload response", e)
        }
        if (!validFileId(id)) throw IOException("Invalid Google Drive file ID")
        return id
    }

    @Throws(IOException::class)
    fun download(fileId: String): ByteArray {
        require(validFileId(fileId)) { "Invalid Google Drive file ID" }
        return transport.execute(DriveSaveRequest("GET", "$FILES/$fileId?alt=media", accessToken))
    }

    private fun fileName(gameKey: String): String {
        require(gameKey.matches(Regex("[0-9a-f]{64}"))) { "A stable SHA-256 game key is required" }
        return "lumen-save-v1-$gameKey"
    }

    private fun parseObject(bytes: ByteArray): JSONObject = try {
        JSONObject(String(bytes, Charsets.UTF_8))
    } catch (e: JSONException) {
        throw IOException("Invalid Google Drive response", e)
    }

    private fun validFileId(id: String): Boolean = id.matches(Regex("[A-Za-z0-9_-]{1,256}"))

    private fun query(parameters: Map<String, String>): String =
        parameters.entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        /** Drive recommends multipart uploads for files no larger than 5 MB. */
        const val MAX_UPLOAD_BYTES = 5 * 1024 * 1024
        private const val FILES = "https://www.googleapis.com/drive/v3/files"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
    }
}

class DriveSaveRequest(
    val method: String,
    val url: String,
    val accessToken: String,
    val contentType: String? = null,
    val body: ByteArray? = null,
)

fun interface DriveSaveTransport {
    @Throws(IOException::class)
    fun execute(request: DriveSaveRequest): ByteArray
}

private object DriveSaveHttpTransport : DriveSaveTransport {
    override fun execute(request: DriveSaveRequest): ByteArray {
        val connection = URL(request.url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = request.method
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Authorization", "Bearer ${request.accessToken}")
            request.body?.let { body ->
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", requireNotNull(request.contentType))
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("Google Drive request failed ($status)")
            return connection.inputStream.use {
                val bytes = it.readNBytes(DriveSaveStorage.MAX_UPLOAD_BYTES + 1)
                if (bytes.size > DriveSaveStorage.MAX_UPLOAD_BYTES) throw IOException("Google Drive response is too large")
                bytes
            }
        } finally {
            connection.disconnect()
        }
    }
}
