package dev.odinportal.lumen.core.metadata

import dev.odinportal.lumen.core.db.GameEntity
import dev.odinportal.lumen.core.db.MetadataStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IngestPolicyTest {
    @Test
    fun steamAppIdComesFromGameNativeAndDroidDeckSteamEntries() {
        assertEquals(1687950, IngestPolicy.steamAppIdOf(game("GAMENATIVE", mapOf("app_id" to "1687950", "game_source" to "STEAM"))))
        assertNull(IngestPolicy.steamAppIdOf(game("GAMENATIVE", mapOf("app_id" to "77", "game_source" to "GOG"))))
        assertEquals(413150, IngestPolicy.steamAppIdOf(game("DROIDDECK", mapOf("app_id" to "413150", "game_source" to "STEAM"))))
        assertNull(IngestPolicy.steamAppIdOf(game("DROIDDECK", mapOf("app_id" to "3000000000", "game_source" to "STEAM"))))
        assertNull(IngestPolicy.steamAppIdOf(game("MOONLIGHT", mapOf("AppId" to "1"))))
        assertNull(IngestPolicy.steamAppIdOf(game("ANDROID_NATIVE", emptyMap())))
    }

    @Test
    fun streamingHostAppsAreNotLookedUpAndOldStoreDataForThemIsStale() {
        assertTrue(IngestPolicy.isStreamHostApp("MOONLIGHT", "Desktop"))
        assertTrue(IngestPolicy.isStreamHostApp("MOONLIGHT", " steam  Big Picture "))
        assertTrue(IngestPolicy.isStreamHostApp("MOONLIGHT", "Sleep PC"))
        assertFalse("a real game streamed from the PC", IngestPolicy.isStreamHostApp("MOONLIGHT", "Hades"))
        assertFalse("only Moonlight's host apps", IngestPolicy.isStreamHostApp("ANDROID_NATIVE", "Desktop"))

        val igdbRow = MetadataMapping.statusRow("m", MetadataStatus.OK, 0, 1).copy(source = MetadataProviders.IGDB)
        assertTrue(IngestPolicy.isStaleStreamHostApp("MOONLIGHT", "Desktop", igdbRow))
        assertFalse(IngestPolicy.isStaleStreamHostApp("MOONLIGHT", "Desktop", igdbRow.copy(source = MetadataProviders.LOCAL)))
        assertFalse(IngestPolicy.isStaleStreamHostApp("MOONLIGHT", "Desktop", null))
        assertFalse(IngestPolicy.isStaleStreamHostApp("MOONLIGHT", "Hades", igdbRow))
    }

    @Test
    fun onlyNeverFetchedOrExpiredGamesAreDue() {
        val now = 100L * 24 * 60 * 60 * 1000
        assertTrue(IngestPolicy.isDue(null, now, artWanted = true))
        assertFalse(IngestPolicy.isDue(MetadataMapping.statusRow("a", MetadataStatus.OK, 0, now - 1), now, artWanted = true))
        assertFalse(IngestPolicy.isDue(MetadataMapping.statusRow("a", MetadataStatus.NOT_FOUND, 0, now - 1_000), now, artWanted = true))
        assertTrue(IngestPolicy.isDue(MetadataMapping.statusRow("a", MetadataStatus.NOT_FOUND, 0, now - IngestPolicy.NOT_FOUND_RETRY_MS), now, artWanted = true))
        assertFalse(IngestPolicy.isDue(MetadataMapping.statusRow("a", MetadataStatus.ERROR, 1, now - 60_000), now, artWanted = true))
        assertTrue(IngestPolicy.isDue(MetadataMapping.statusRow("a", MetadataStatus.ERROR, 1, now - IngestPolicy.errorBackoff(1)), now, artWanted = true))
        val iconOnly = MetadataMapping.statusRow("a", MetadataStatus.OK, 0, now - 1_000).copy(source = MetadataProviders.LOCAL)
        assertFalse(IngestPolicy.isDue(iconOnly, now, artWanted = true))
        assertTrue(IngestPolicy.isDue(iconOnly.copy(fetchedAtMillis = now - IngestPolicy.NOT_FOUND_RETRY_MS), now, artWanted = true))
        val matched = MetadataMapping.statusRow("a", MetadataStatus.OK, 0, 1).copy(source = MetadataProviders.IGDB)
        assertFalse(IngestPolicy.isDue(matched, now, artWanted = true))
        val evicted = MetadataMapping.statusRow("a", MetadataStatus.NOT_FOUND, 0, 0).copy(artEvicted = true)
        assertFalse(IngestPolicy.isDue(evicted, now, artWanted = true))
    }

    @Test
    fun aGameStoredWithoutArtIsDueOnlyOnceArtIsWanted() {
        val now = 100L * 24 * 60 * 60 * 1000
        val withoutArt = MetadataMapping.statusRow("a", MetadataStatus.OK, 0, IngestPolicy.ART_PENDING_FETCHED_AT)
            .copy(source = MetadataProviders.STEAM)

        assertFalse(IngestPolicy.isDue(withoutArt, now, artWanted = false))
        assertTrue(IngestPolicy.isDue(withoutArt, now, artWanted = true))
        assertFalse("evicted art is not fetched back", IngestPolicy.isDue(withoutArt.copy(artEvicted = true), now, artWanted = true))
    }

    @Test
    fun evictedArtComesBackOnlyWithRoomAndArtWanted() {
        val now = 100L * 24 * 60 * 60 * 1000
        val evicted = MetadataMapping.statusRow("a", MetadataStatus.OK, 0, now - 1).copy(source = MetadataProviders.STEAM, artEvicted = true)

        assertFalse(IngestPolicy.isDue(evicted, now, artWanted = true, roomForEvicted = false))
        assertTrue(IngestPolicy.isDue(evicted, now, artWanted = true, roomForEvicted = true))
        assertFalse(IngestPolicy.isDue(evicted, now, artWanted = false, roomForEvicted = true))
    }

    @Test
    fun artWaitingAfterAFailedFetchBacksOffWithoutLosingItsDetails() {
        val now = 100L * 24 * 60 * 60 * 1000
        val waiting = MetadataMapping.statusRow("a", MetadataStatus.OK, 0, IngestPolicy.ART_PENDING_FETCHED_AT).copy(source = MetadataProviders.STEAM)
        val failedOnce = IngestPolicy.PendingFailure(attempts = 1, atMillis = now - 60_000)

        assertFalse(IngestPolicy.isDue(waiting, now, artWanted = true, pendingFailure = failedOnce))
        assertTrue(IngestPolicy.isDue(waiting, now - 60_000 + IngestPolicy.errorBackoff(1), artWanted = true, pendingFailure = failedOnce))
        assertTrue(IngestPolicy.isDue(waiting, now, artWanted = true, pendingFailure = null))
        assertEquals(now - 60_000 + IngestPolicy.errorBackoff(1), IngestPolicy.errorRetryAt(MetadataMapping.statusRow("a", MetadataStatus.ERROR, 1, now - 60_000)))
    }

    @Test
    fun anUnreachableNetworkIsTriedAgainSoonThenEveryHalfHour() {
        val minute = 60_000L
        assertEquals(2 * minute, IngestPolicy.offlineRetryDelay(0))
        assertEquals(4 * minute, IngestPolicy.offlineRetryDelay(1))
        assertEquals(16 * minute, IngestPolicy.offlineRetryDelay(3))
        assertEquals(30 * minute, IngestPolicy.offlineRetryDelay(4))
        assertEquals(30 * minute, IngestPolicy.offlineRetryDelay(40))
    }

    /** A matched game without a logo is never final: it looks again 1, 2, 4, 8, 16 days apart, then every 30 days. */
    @Test
    fun aMatchedGameWithoutALogoLooksAgainOnAGrowingBackoff() {
        val day = 24L * 60 * 60 * 1000
        val fetched = 100L * day
        val noLogo = MetadataMapping.statusRow("a", MetadataStatus.OK, 0, fetched).copy(source = MetadataProviders.IGDB, coverUri = "file:///c.webp")

        assertFalse(IngestPolicy.isLogoRetryDue(noLogo, fetched + day - 1))
        assertTrue(IngestPolicy.isLogoRetryDue(noLogo, fetched + day))
        assertFalse(IngestPolicy.isLogoRetryDue(noLogo.copy(attempts = 1), fetched + 3 * day - 1))
        assertTrue(IngestPolicy.isLogoRetryDue(noLogo.copy(attempts = 1), fetched + 3 * day))
        assertEquals(fetched + 31 * day, IngestPolicy.logoRetryAt(fetched, 4))
        assertEquals("capped at 30 days", fetched + 61 * day, IngestPolicy.logoRetryAt(fetched, 5))
        assertEquals(fetched + 91 * day, IngestPolicy.logoRetryAt(fetched, 6))

        assertFalse("has a logo", IngestPolicy.isLogoRetryDue(noLogo.copy(logoUri = "file:///l.webp"), fetched + 99 * day))
        assertFalse("icon only: refetched whole", IngestPolicy.isLogoRetryDue(noLogo.copy(source = MetadataProviders.LOCAL), fetched + 99 * day))
        assertFalse("not found", IngestPolicy.isLogoRetryDue(noLogo.copy(status = MetadataStatus.NOT_FOUND), fetched + 99 * day))
        assertFalse("evicted", IngestPolicy.isLogoRetryDue(noLogo.copy(artEvicted = true), fetched + 99 * day))
        assertFalse(
            "stored without art: the full fetch comes first",
            IngestPolicy.isLogoRetryDue(noLogo.copy(fetchedAtMillis = IngestPolicy.ART_PENDING_FETCHED_AT), fetched + 99 * day),
        )
    }

    @Test
    fun errorBackoffGrowsAndIsCapped() {
        assertEquals(15L * 60 * 1000, IngestPolicy.errorBackoff(1))
        assertEquals(30L * 60 * 1000, IngestPolicy.errorBackoff(2))
        assertEquals(24L * 60 * 60 * 1000, IngestPolicy.errorBackoff(20))
    }

    @Test
    fun ingestPausesForGamesAndScreenOffOnBattery() {
        assertEquals(IngestPolicy.PAUSE_GAME_RUNNING, IngestPolicy.pauseReason(gameInForeground = true, screenOn = true, charging = true))
        assertEquals(IngestPolicy.PAUSE_SCREEN_OFF, IngestPolicy.pauseReason(gameInForeground = false, screenOn = false, charging = false))
        assertNull(IngestPolicy.pauseReason(gameInForeground = false, screenOn = false, charging = true))
        assertNull(IngestPolicy.pauseReason(gameInForeground = false, screenOn = true, charging = false))
    }

    private fun game(source: String, extras: Map<String, String>) = GameEntity(
        id = "id",
        source = source,
        title = "Title",
        packageName = "pkg",
        componentClass = null,
        iconUri = null,
        coverUri = null,
        heroUri = null,
        logoUri = null,
        launchExtras = extras,
        updatedAt = 0,
    )
}
