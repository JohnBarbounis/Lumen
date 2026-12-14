package dev.odinportal.lumen.core.steam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FileOwnedGamesCacheTest {
    @Test
    fun oldOwnedGamesRemainUsableWithoutAnAccount() {
        val snapshot = FileOwnedGamesCache.decode(
            """{"steamid":"123","fetched_at":42,"games":[
                {"appid":400,"name":" Portal ","playtime_forever":7,"rtime_last_played":8},
                {"appid":400,"name":"duplicate"},
                {"appid":0,"name":"invalid"},
                {"appid":620,"name":"","playtime_forever":-1,"rtime_last_played":-3}
            ]}""",
        )!!
        assertEquals(42L, snapshot.fetchedAtMillis)
        assertEquals(
            listOf(OwnedSteamGame(400, "Portal", 7, 8), OwnedSteamGame(620, "Steam app 620", 0, 0)),
            snapshot.games,
        )
    }

    @Test
    fun rejectsMalformedOrIncompleteCache() {
        assertNull(FileOwnedGamesCache.decode("{"))
        assertNull(FileOwnedGamesCache.decode("""{"steamid":"123"}"""))
        assertNull(FileOwnedGamesCache.decode("""{"steamid":"","games":[]}"""))
    }
}
