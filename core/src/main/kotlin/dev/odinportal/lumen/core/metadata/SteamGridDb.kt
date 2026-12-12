package dev.odinportal.lumen.core.metadata

import org.json.JSONObject
import java.net.URLEncoder

data class SgdbImage(
    val url: String,
    val width: Int,
    val height: Int,
    val mime: String?,
    val score: Int,
    val language: String? = null,
    /** SteamGridDB's small copy, for a list of them. */
    val thumb: String? = null,
) {
    val english: Boolean get() = EnglishMedia.isEnglishImage(language)
}

/**
 * SteamGridDB API v2 with the user's own key (ADR-0015) or through the artwork server ([SgdbAccess]); [base] is the API
 * root either way. Only static, non-NSFW, non-humor, non-epilepsy art.
 */
object SteamGridDb {
    const val API_HOST = "www.steamgriddb.com"
    const val API = "https://$API_HOST/api/v2/"
    private const val FILTERS = "types=static&nsfw=false&humor=false&epilepsy=false"
    private val KEY_PATTERN = Regex("^[0-9a-fA-F]{32}$")

    /** A picture SteamGridDB's community made (its CDN), not a store's or IGDB's official art. */
    fun isCommunityArt(url: String): Boolean = url.contains("steamgriddb.com/", ignoreCase = true)

    fun isValidKey(key: String?): Boolean = key != null && KEY_PATTERN.matches(key.trim())

    fun authHeaders(key: String): Map<String, String> = mapOf("Authorization" to "Bearer ${key.trim()}")

    fun searchUrl(name: String, base: String = API) = base + "search/autocomplete/" + URLEncoder.encode(name, Charsets.UTF_8).replace("+", "%20")

    fun gridsUrl(gameId: Long, square: Boolean, base: String = API): String {
        val dimensions = if (square) "1024x1024,512x512" else "600x900"
        return base + "grids/game/$gameId?dimensions=$dimensions&$FILTERS"
    }

    fun wideGridsUrl(gameId: Long, base: String = API) =
        base + "grids/game/$gameId?dimensions=920x430,460x215&$FILTERS"

    fun heroesUrl(gameId: Long, base: String = API) = base + "heroes/game/$gameId?$FILTERS"

    fun logosUrl(gameId: Long, base: String = API) = base + "logos/game/$gameId?$FILTERS"

    fun steamGameUrl(appId: Int, base: String = API) = base + "games/steam/$appId"

    /** The game whose name is exactly the wanted one (normalized); the first hit is often a different game. */
    fun parseSearchExact(json: String, wanted: String): Long? {
        val want = exactKey(wanted)
        if (want.isEmpty()) return null
        return JSONObject(json).optJSONArray("data")?.objects()
            ?.firstOrNull { exactKey(it.optString("name")) == want }
            ?.optLong("id", 0)
            ?.takeIf { it > 0 }
    }

    fun parseGameId(json: String): Long? =
        JSONObject(json).optJSONObject("data")?.optLong("id", 0)?.takeIf { it > 0 }

    /**
     * English images only when there is one ([EnglishMedia]; another language's only when none is), most votes first;
     * on a tie a JPEG (key art) before a PNG (often the app icon), then the larger image.
     */
    fun parseImages(json: String): List<SgdbImage> = englishWhenThere(parseAllImages(json))

    private fun englishWhenThere(images: List<SgdbImage>): List<SgdbImage> =
        images.filter { it.english }.ifEmpty { images }

    private fun parseAllImages(json: String): List<SgdbImage> =
        JSONObject(json).optJSONArray("data")?.objects()
            ?.mapNotNull { item ->
                val url = item.optStringOrNull("url") ?: return@mapNotNull null
                SgdbImage(
                    url = url,
                    width = item.optInt("width"),
                    height = item.optInt("height"),
                    mime = item.optStringOrNull("mime"),
                    score = item.optInt("upvotes") - item.optInt("downvotes"),
                    language = item.optStringOrNull("language"),
                    thumb = item.optStringOrNull("thumb"),
                )
            }
            ?.sortedWith(
                compareByDescending<SgdbImage> { it.score }
                    .thenBy { if (it.mime == "image/jpeg") 0 else 1 }
                    .thenByDescending { it.width },
            )
            .orEmpty()

    /**
     * Heroes best first for a full-screen 1920x1080 background: those tall enough to fill it without being stretched first
     * (a 1920x620 hero cropped to 16:9 is blown up 1.7 times and looks soft), then the votes, then the biggest.
     */
    fun sharpestHeroesFirst(heroes: List<SgdbImage>): List<SgdbImage> =
        heroes.sortedWith(
            compareBy<SgdbImage> { if (it.height >= HERO_FILL_HEIGHT) 0 else 1 }
                .thenByDescending { it.score }
                .thenByDescending { it.height },
        )

    private const val HERO_FILL_HEIGHT = 1080

    private fun exactKey(name: String): String = TitleMatcher.compact(name)
}
