package dev.odinportal.lumen.core.steam

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File

data class OwnedSteamGame(val appId: Int, val name: String, val playtimeForeverMinutes: Int, val lastPlayedEpochSeconds: Long)

class OwnedGamesSnapshot(val steamId: String, val fetchedAtMillis: Long, val games: List<OwnedSteamGame>)

/** Reads the old local game list so existing GameNative and DroidDeck entries can still be identified. */
class FileOwnedGamesCache(private val file: File) {
    suspend fun read(): OwnedGamesSnapshot? = withContext(Dispatchers.IO) {
        if (!file.exists()) null else decode(file.readText())
    }

    companion object {
        fun decode(text: String): OwnedGamesSnapshot? = try {
            val json = JSONObject(text)
            val steamId = json.optString("steamid")
            val games = json.optJSONArray("games")
            if (steamId.isEmpty() || games == null) {
                null
            } else {
                val byId = LinkedHashMap<Int, OwnedSteamGame>()
                for (i in 0 until minOf(games.length(), 50_000)) {
                    val game = games.optJSONObject(i) ?: continue
                    val id = game.optLong("appid", 0L)
                    if (id !in 1..Int.MAX_VALUE) continue
                    val name = game.optString("name").filterNot { it.isISOControl() }.trim().take(200).trim()
                        .ifEmpty { "Steam app $id" }
                    byId.putIfAbsent(
                        id.toInt(),
                        OwnedSteamGame(
                            id.toInt(),
                            name,
                            game.optLong("playtime_forever", 0L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                            game.optLong("rtime_last_played", 0L).coerceAtLeast(0L),
                        ),
                    )
                }
                OwnedGamesSnapshot(steamId, json.optLong("fetched_at", 0L), byId.values.toList())
            }
        } catch (_: JSONException) {
            null
        }
    }
}
