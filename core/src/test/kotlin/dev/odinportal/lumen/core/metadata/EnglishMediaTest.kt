package dev.odinportal.lumen.core.metadata

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** English-language artwork is preferred when available. */
@RunWith(RobolectricTestRunner::class)
class EnglishMediaTest {
    @Test
    fun steamGridDbArtInEnglishComesFirstAndAloneWhenThere() {
        fun image(url: String, up: Int, language: String?) = JSONObject()
            .put("url", url).put("width", 600).put("height", 900).put("mime", "image/png").put("upvotes", up).put("downvotes", 0)
            .apply { if (language != null) put("language", language) }
        val withEnglish = JSONObject().put("data", JSONArray().put(image("ja", 30, "ja")).put(image("en", 5, "en")).put(image("none", 2, null)))
        val onlyJapanese = JSONObject().put("data", JSONArray().put(image("ja", 30, "ja")))

        assertEquals(listOf("en", "none"), SteamGridDb.parseImages(withEnglish.toString()).map { it.url })
        assertEquals(listOf("ja"), SteamGridDb.parseImages(onlyJapanese.toString()).map { it.url })
    }
}
