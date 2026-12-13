package dev.odinportal.lumen.core.pchost

import org.json.JSONObject
import java.io.IOException
import java.util.Base64

/** Why talking to the host failed, in words for the player. */
class PcHostException(val kind: Kind, message: String) : IOException(message) {
    enum class Kind { UNREACHABLE, NOT_A_HOST, LOGIN_REJECTED, NO_LOGIN_SET, FORBIDDEN, CERTIFICATE_CHANGED, BAD_ANSWER }
}

/**
 * The host's web API with its login. Sunshine (and Vibepollo) take HTTP Basic auth; upstream Apollo only a session cookie
 * from `POST /api/login`, tried when Basic is refused. The login is held in memory only and never logged.
 */
/** Vibepollo's link to the PC's Playnite library. */
data class PlayniteLink(val installed: Boolean, val updateAvailable: Boolean, val active: Boolean, val playniteFound: Boolean)

class HostClient(
    private val http: HostHttp,
    private val address: HostAddress,
    private val username: String,
    private val password: String,
    val pin: CertPin,
) {
    private var cookie: String? = null

    suspend fun apps(): HostApps {
        val response = call("GET", "/api/apps", null)
        return try {
            PcHostApi.parseApps(response.body)
        } catch (e: IllegalArgumentException) {
            throw PcHostException(PcHostException.Kind.BAD_ANSWER, "The PC's app list couldn't be read.")
        }
    }

    /** Adds one app. Throws [PcHostException] when the host refuses it. */
    suspend fun addApp(body: String) {
        val response = call("POST", "/api/apps", body)
        val refused = runCatching { JSONObject(response.body).optBoolean("status", true) == false }.getOrDefault(false)
        if (refused) throw PcHostException(PcHostException.Kind.BAD_ANSWER, "The PC didn't add the game.")
    }

    /**
     * Deletes the app with [uuid]: Apollo's (and its forks') `POST /api/apps/delete {"uuid"}`, which drops only the app with
     * exactly that uuid (Apollo src/confighttp.cpp deleteApp). Upstream Sunshine deletes by list position instead and has
     * no such route; it answers 404, thrown here like any refusal.
     */
    suspend fun deleteApp(uuid: String) {
        val response = call("POST", "/api/apps/delete", JSONObject().put("uuid", uuid).toString())
        val refused = runCatching { JSONObject(response.body).optBoolean("status", true) == false }.getOrDefault(false)
        if (refused) throw PcHostException(PcHostException.Kind.BAD_ANSWER, "The PC didn't remove the game.")
    }

    /**
     * The app the host is running now (Apollo's and its forks' `GET /api/session/status`: `appRunning`, `appName`), or
     * null when none is or the host doesn't say.
     */
    suspend fun runningApp(): String? {
        val response = call("GET", "/api/session/status", null)
        val json = runCatching { JSONObject(response.body) }.getOrNull() ?: return null
        if (!json.optBoolean("appRunning", false)) return null
        return json.optString("appName").takeIf { it.isNotBlank() }
    }

    /**
     * A folder on the PC through Vibepollo's file browser (`GET /api/browse?type=file`: folders and every file); "" lists
     * the drives. Null when the host has no browser (Apollo, Sunshine) or the folder isn't there: the browser answers a
     * missing folder with the nearest one that exists, which is checked.
     */
    suspend fun browse(path: String): List<PcFile>? {
        val response = try {
            call("GET", "/api/browse?type=file&path=" + java.net.URLEncoder.encode(path, "UTF-8").replace("+", "%20"), null)
        } catch (e: PcHostException) {
            if (e.kind == PcHostException.Kind.BAD_ANSWER) return null
            throw e
        }
        val json = runCatching { JSONObject(response.body) }.getOrNull() ?: return null
        val answered = json.optString("path")
        if (!answered.trimEnd('\\').equals(path.trimEnd('\\'), ignoreCase = true)) return null
        val entries = json.optJSONArray("entries") ?: return emptyList()
        return (0 until entries.length()).mapNotNull { i ->
            val entry = entries.optJSONObject(i) ?: return@mapNotNull null
            val name = entry.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val at = entry.optString("path").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            PcFile(name, at, entry.optString("type") == "directory")
        }
    }

    /**
     * Vibepollo's Playnite link (`GET /api/playnite/status`), or null when the host has none. [PlayniteLink.installed]:
     * its plugin is in Playnite; [PlayniteLink.active]: Playnite is running with it.
     */
    suspend fun playnite(): PlayniteLink? {
        val response = try {
            call("GET", "/api/playnite/status", null)
        } catch (e: PcHostException) {
            if (e.kind == PcHostException.Kind.BAD_ANSWER) return null
            throw e
        }
        val json = runCatching { JSONObject(response.body) }.getOrNull() ?: return null
        if (!json.has("installed")) return null
        return PlayniteLink(
            installed = json.optBoolean("installed"),
            updateAvailable = json.optBoolean("update_available"),
            active = json.optBoolean("active"),
            playniteFound = json.optString("extensions_dir").isNotBlank(),
        )
    }

    /** Puts Vibepollo's plugin into Playnite (`POST /api/playnite/install`); Playnite picks it up when it next starts. */
    suspend fun installPlaynitePlugin() {
        call("POST", "/api/playnite/install", JSONObject().put("restart", false).toString())
    }

    /** Changes only the given settings (`PATCH /api/config`, Vibepollo's partial save). */
    suspend fun changeSettings(settings: JSONObject) {
        call("PATCH", "/api/config", settings.toString())
    }

    /** Ends the running app's session (`POST /api/apps/close`); a detached app's game keeps running on the PC. */
    suspend fun closeApp() {
        call("POST", "/api/apps/close", "{}")
    }

    private suspend fun call(method: String, path: String, body: String?): HostResponse {
        var response = send(method, path, body)
        if (response.status == 401 && cookie == null && login()) response = send(method, path, body)
        check(response)
        return response
    }

    private suspend fun send(method: String, path: String, body: String?): HostResponse {
        val headers = buildMap {
            val session = cookie
            if (session != null) {
                put("Cookie", session)
            } else {
                put("Authorization", "Basic " + Base64.getEncoder().encodeToString("$username:$password".toByteArray(Charsets.UTF_8)))
            }
        }
        return try {
            http.request(address, method, path, headers, body, pin)
        } catch (e: HostCertificateChangedException) {
            throw PcHostException(PcHostException.Kind.CERTIFICATE_CHANGED, "The PC's certificate changed.")
        } catch (e: IOException) {
            throw PcHostException(PcHostException.Kind.UNREACHABLE, "The PC's web page didn't answer.")
        }
    }

    /** Upstream Apollo's login: a session cookie for the rest of this client's calls. */
    private suspend fun login(): Boolean {
        val body = JSONObject().put("username", username).put("password", password).toString()
        val response = try {
            http.request(address, "POST", "/api/login", emptyMap(), body, pin)
        } catch (e: IOException) {
            return false
        }
        if (response.status !in 200..299) return false
        val value = response.setCookie?.split(';')?.firstOrNull()?.trim()?.takeIf { it.startsWith("auth=") && it.length > 5 } ?: return false
        cookie = value
        return true
    }

    private fun check(response: HostResponse) {
        when (response.status) {
            in 200..299 -> Unit
            401 -> throw PcHostException(PcHostException.Kind.LOGIN_REJECTED, "Wrong username or password.")
            403 -> throw PcHostException(PcHostException.Kind.FORBIDDEN, "The PC only allows its web page from its own network.")
            301, 302, 303, 307, 308 -> throw PcHostException(PcHostException.Kind.NO_LOGIN_SET, "Set a username and password on the PC's web page first.")
            else -> throw PcHostException(PcHostException.Kind.BAD_ANSWER, "The PC answered ${response.status}.")
        }
    }
}
