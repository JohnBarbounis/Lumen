package dev.odinportal.lumen.core.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SteamStoreTest {
    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader!!.getResource("steam/$name")) { "missing fixture $name" }.readText()

    @Test
    fun appDetailsOfPersona5RoyalAreParsed() {
        val details = SteamStore.parseAppDetails(1687950, fixture("appdetails-1687950.json"))!!

        assertEquals("Persona 5 Royal", details.name)
        assertEquals("game", details.type)
        assertEquals("ATLUS", details.developer)
        assertEquals("SEGA", details.publisher)
        assertEquals("20 Oct, 2022", details.releaseDate)
        assertEquals(listOf("RPG"), details.genres)
        assertTrue(details.description!!.startsWith("Lead the Phantom Thieves of Hearts"))
        assertEquals(6, details.screenshots.size)
        assertTrue(details.screenshots.all { it.startsWith("https://") && ".1920x1080.jpg" in it })
        assertTrue(details.headerUrl!!.startsWith("https://"))
    }

    @Test
    fun shortDescriptionHtmlAndEntitiesAreStripped() {
        val details = SteamStore.parseAppDetails(413150, fixture("appdetails-legacy-movies.json"))!!

        assertEquals(
            "You've inherited your grandfather's old farm plot in Stardew Valley. Armed with hand-me-down tools & a few coins, " +
                "you set out to begin your new life.",
            details.description,
        )
        assertEquals("ConcernedApe", details.developer)
        assertEquals(listOf("Indie", "RPG", "Simulation"), details.genres)
    }

    @Test
    fun unsuccessfulAppDetailsIsNull() {
        assertNull(SteamStore.parseAppDetails(1, """{"1":{"success":false}}"""))
        assertNull(SteamStore.parseAppDetails(1, """{}"""))
    }

    @Test
    fun searchResultsAreCandidates() {
        val candidates = SteamStore.parseSearch(fixture("storesearch-persona-5-royal.json"))

        assertEquals(6, candidates.size)
        assertEquals(TitleMatcher.Candidate("1687950", "Persona 5 Royal"), candidates.first())
        assertEquals("1687950", TitleMatcher.select("Persona 5 Royal", candidates))
    }

    @Test
    fun storeAssetsGiveCdnUrlsBeforePlainNames() {
        val assets = SteamStore.parseAssets(fixture("getitems-1687950.json"))!!
        val covers = SteamStore.assetCandidates(
            1687950, assets, listOf("library_capsule_2x", "library_capsule"), listOf("library_600x900_2x.jpg", "library_600x900.jpg"),
        )

        assertEquals(
            listOf(
                "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1687950/library_600x900_2x.jpg?t=1783356822",
                "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1687950/library_600x900.jpg?t=1783356822",
                "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1687950/library_600x900_2x.jpg",
                "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1687950/library_600x900.jpg",
            ),
            covers,
        )
        assertEquals(
            listOf("https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1687950/logo.png"),
            SteamStore.assetCandidates(1687950, assets, listOf("library_logo"), listOf("logo.png")),
        )
    }

    @Test
    fun requestUrlsAreEncoded() {
        assertEquals(
            "https://store.steampowered.com/api/storesearch/?term=Hades%20II%3A%20Test&l=english&cc=US",
            SteamStore.searchUrl("Hades II: Test"),
        )
        assertEquals("https://store.steampowered.com/api/appdetails?appids=1687950&l=english", SteamStore.appDetailsUrl(1687950))
        assertTrue(SteamStore.getItemsUrl(10).startsWith("https://api.steampowered.com/IStoreBrowseService/GetItems/v1/?input_json=%7B"))
    }
}
