package dev.odinportal.lumen.core.retro

import dev.odinportal.lumen.core.metadata.HttpNotFoundException
import dev.odinportal.lumen.core.metadata.HttpStatusException
import dev.odinportal.lumen.core.metadata.MetadataHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** A RetroAchievements failure with a short message for the player (never the key). */
class RaException(message: String) : IOException(message)

/** One game of a console's list (`API_GetGameList.php`): its id, title and the ROM hashes RA accepts for it. */
data class RaGame(val id: Int, val title: String, val hashes: Set<String>, val numAchievements: Int)

/** A game's achievements with the player's unlocks (`API_GetGameInfoAndUserProgress.php`). */
data class RaGameProgress(val id: Int, val title: String, val achievements: GameAchievements)

/**
 * RetroAchievements' Web API (api-docs.retroachievements.org): `y` is the player's Web API key, `u` the username. Every
 * call reads only; the key goes in the query string, which Lumen's HTTP errors never print. Calls are made from the main
 * thread (sign-in, the Details page): the request and the reading of the answer (a console's list runs to megabytes) run
 * on [Dispatchers.Default].
 */
class RetroAchievementsApi(private val http: MetadataHttp) {
    /** The account's username as RetroAchievements spells it; throws [RaException] when the username or key is wrong. */
    suspend fun profile(username: String, key: String): String = withContext(Dispatchers.Default) {
        val text = call("API_GetUserProfile.php", mapOf("u" to username), key)
        parseProfile(text) ?: throw RaException(WRONG_ACCOUNT)
    }

    /** [consoleId]'s games that have achievements, with their hashes. */
    suspend fun gameList(consoleId: Int, key: String): List<RaGame> = withContext(Dispatchers.Default) {
        parseGameList(call("API_GetGameList.php", mapOf("i" to consoleId.toString(), "f" to "1", "h" to "1"), key, GAME_LIST_MAX_BYTES))
    }

    suspend fun gameProgress(gameId: Int, username: String, key: String): RaGameProgress = withContext(Dispatchers.Default) {
        parseProgress(call("API_GetGameInfoAndUserProgress.php", mapOf("g" to gameId.toString(), "u" to username), key))
    }

    private suspend fun call(endpoint: String, params: Map<String, String>, key: String, maxBytes: Int = MetadataHttp.MAX_PAGE_BYTES): String {
        val query = (params + ("y" to key)).entries.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        val bytes = try {
            http.get("https://$HOST/API/$endpoint?$query", maxBytes = maxBytes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpNotFoundException) {
            throw RaException(WRONG_ACCOUNT)
        } catch (e: HttpStatusException) {
            throw RaException(
                when (e.code) {
                    401, 422 -> WRONG_ACCOUNT
                    429 -> BUSY
                    else -> "RetroAchievements couldn't be read (HTTP ${e.code})."
                },
            )
        } catch (e: IOException) {
            throw RaException(UNREACHABLE)
        }
        return String(bytes, Charsets.UTF_8)
    }

    companion object {
        const val HOST = "retroachievements.org"
        const val MEDIA_HOST = "media.retroachievements.org"
        const val WRONG_ACCOUNT = "RetroAchievements didn't accept that username and key."
        const val BUSY = "RetroAchievements is busy. Try again in a minute."
        const val UNREACHABLE = "Can't reach RetroAchievements."
        private const val BAD_ANSWER = "RetroAchievements sent something Lumen can't read."

        /** Some consoles' lists with hashes run to megabytes. */
        const val GAME_LIST_MAX_BYTES = 24 * 1024 * 1024

        fun badgeUrl(badgeName: String): String = "https://$MEDIA_HOST/Badge/$badgeName.png"

        /** The username from a profile, or null when RetroAchievements doesn't know the user. */
        fun parseProfile(text: String): String? = try {
            val json = JSONObject(text)
            json.optString("User").takeIf { it.isNotEmpty() && !json.has("error") }
        } catch (_: JSONException) {
            throw RaException(BAD_ANSWER)
        }

        fun parseGameList(text: String): List<RaGame> = try {
            val array = JSONArray(text)
            (0 until array.length()).mapNotNull { i ->
                val game = array.optJSONObject(i) ?: return@mapNotNull null
                val id = game.optInt("ID", 0)
                if (id <= 0) return@mapNotNull null
                val hashes = game.optJSONArray("Hashes")?.let { list ->
                    (0 until list.length()).mapNotNull { list.optString(it).lowercase().takeIf { h -> h.length == 32 } }.toSet()
                }.orEmpty()
                RaGame(id, game.optString("Title"), hashes, game.optInt("NumAchievements", 0))
            }
        } catch (_: JSONException) {
            throw RaException(BAD_ANSWER)
        }

        fun parseProgress(text: String): RaGameProgress = try {
            val json = JSONObject(text)
            val players = json.optInt("NumDistinctPlayers", 0).takeIf { it > 0 }
                ?: json.optInt("NumDistinctPlayersCasual", 0)
            // PHP sends an empty list as [] rather than {}
            val achievements = json.optJSONObject("Achievements")
            val items = achievements?.keys()?.asSequence()?.mapNotNull { key -> achievements.optJSONObject(key) }?.toList().orEmpty()
                .sortedWith(compareBy<JSONObject> { it.optInt("DisplayOrder", 0) }.thenBy { it.optInt("ID", 0) })
                .map { a ->
                    val earned = date(a.optString("DateEarned"))
                    val hardcore = date(a.optString("DateEarnedHardcore"))
                    val awarded = a.optInt("NumAwarded", 0)
                    GameAchievement(
                        info = AchievementInfo(
                            apiName = a.optInt("ID", 0).toString(),
                            name = a.optString("Title"),
                            description = a.optString("Description"),
                            iconUrl = a.optString("BadgeName").takeIf { it.isNotEmpty() }?.let(::badgeUrl),
                            iconGrayUrl = null,
                            hidden = false,
                            percent = if (players > 0) awarded * 100.0 / players else null,
                            points = a.optInt("Points", 0),
                        ),
                        unlocked = earned != null || hardcore != null,
                        unlockedAtSeconds = hardcore ?: earned ?: 0L,
                        hardcore = hardcore != null,
                    )
                }
            RaGameProgress(json.optInt("ID", 0), json.optString("Title"), GameAchievements(items, playerKnown = true, playerError = null))
        } catch (_: JSONException) {
            throw RaException(BAD_ANSWER)
        }

        /** RetroAchievements' `yyyy-MM-dd HH:mm:ss` (UTC) in epoch seconds; null when absent. */
        private fun date(text: String): Long? {
            if (text.isEmpty() || text == "null") return null
            return try {
                val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                format.parse(text)?.time?.div(1000)
            } catch (_: ParseException) {
                0L
            }
        }
    }
}
