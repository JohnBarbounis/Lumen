package dev.odinportal.lumen.core.db

import org.robolectric.RuntimeEnvironment
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GameDaoTest {
    private lateinit var db: LumenDatabase
    private lateinit var games: GameDao
    private lateinit var sessions: SessionDao

    @Before
    fun setUp() {
        db = LumenDatabase.createInMemory(RuntimeEnvironment.getApplication())
        games = db.gameDao()
        sessions = db.sessionDao()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun libraryIsSortedByLastPlayedThenTitle() = runBlocking {
        games.upsertDiscovered(listOf(row("a", "zelda-like"), row("b", "Alpha"), row("c", "beta"), row("d", "Omega")))
        session("d", start = 1_000, end = 2_000)
        session("a", start = 5_000, end = 6_000)

        val ids = games.observeLibrary().first().map { it.game.id }

        assertEquals(listOf("a", "d", "b", "c"), ids)
    }

    @Test
    fun customTitleIsUsedForSorting() = runBlocking {
        games.upsertDiscovered(listOf(row("a", "Alpha"), row("b", "Beta")))
        games.setCustomTitle("b", "Aardvark")

        val ids = games.observeLibrary().first().map { it.game.id }

        assertEquals(listOf("b", "a"), ids)
    }

    @Test
    fun playStatsSumClosedSessionsAndIgnoreOpenOrNegativeOnes() = runBlocking {
        games.upsertDiscovered(listOf(row("a", "Alpha")))
        session("a", start = 0, end = 60_000)
        session("a", start = 100_000, end = 130_000)
        session("a", start = 200_000, end = 150_000)
        session("a", start = 300_000, end = null)

        val stats = sessions.playStats("a")!!
        val library = games.observeLibrary().first().single()

        assertEquals(90_000L, stats.totalPlayMillis)
        assertEquals(300_000L, stats.lastPlayedAt)
        assertEquals(4, stats.sessionCount)
        assertEquals(90_000L, library.totalPlayMillis)
        assertEquals(300_000L, library.lastPlayedAt)
    }

    @Test
    fun neverPlayedGameHasNoLastPlayedAndZeroTotal() = runBlocking {
        games.upsertDiscovered(listOf(row("a", "Alpha")))

        val library = games.observeLibrary().first().single()

        assertNull(library.lastPlayedAt)
        assertEquals(0L, library.totalPlayMillis)
    }

    @Test
    fun rediscoveryKeepsUserOverrides() = runBlocking {
        games.upsertDiscovered(listOf(row("a", "Alpha")))
        games.setHidden("a", true)
        games.setFavourite("a", true)
        games.setCustomTitle("a", "My Alpha")

        games.upsertDiscovered(listOf(row("a", "Alpha Remastered", icon = "android.resource://pkg/2")))

        val game = games.get("a")!!
        assertEquals("Alpha Remastered", game.title)
        assertEquals("android.resource://pkg/2", game.iconUri)
        assertTrue(game.hidden)
        assertTrue(game.favourite)
        assertEquals("My Alpha", game.customTitle)
    }

    @Test
    fun replaceDiscoveredMarksMissingGamesUninstalledAndKeepsOtherSources() = runBlocking {
        games.upsertDiscovered(listOf(row("a", "Alpha"), row("b", "Beta"), row("m", "Moon", source = "MOONLIGHT")))

        games.replaceDiscovered("ANDROID_NATIVE", listOf(row("b", "Beta")), providerInstalled = true)

        assertFalse(games.get("a")!!.installed)
        assertTrue(games.get("b")!!.installed)
        assertTrue(games.get("m")!!.installed)
        assertEquals(listOf("b", "m"), games.observeLibrary().first().map { it.game.id })
    }

    @Test
    fun hidingPreviouslyDiscoveredAppKeepsItInstalledAcrossScans() = runBlocking {
        games.upsertDiscovered(listOf(row("android:tool", "Tool")))
        games.setFavourite("android:tool", true)
        games.putAndroidApp(
            entity("android:tool", "Tool", "ANDROID_NATIVE", manual = true).copy(componentClass = "ToolActivity"),
            appOnly = true,
            hidden = true,
        )
        games.replaceDiscovered(
            "ANDROID_NATIVE", emptyList(), providerInstalled = true,
            manualAndroidLaunches = mapOf("android:tool" to "ToolActivity"),
        )

        val app = games.observeLibrary().first().single().game
        assertTrue(app.hidden)
        assertTrue(app.manual)
        assertTrue(app.favourite)
    }

    @Test
    fun hiddenDiscoveredAppStillInstalledAfterItStopsBeingAGame() = runBlocking {
        games.upsertDiscovered(listOf(row("android:tool", "Tool")))
        games.setHidden("android:tool", true)
        games.replaceDiscovered(
            "ANDROID_NATIVE", emptyList(), providerInstalled = true,
            hiddenAndroidLaunches = mapOf("android:tool" to "ToolActivity"),
        )

        val app = games.observeLibrary().first().single().game
        assertTrue(app.hidden)
        assertFalse(app.manual)
        assertEquals("ToolActivity", app.componentClass)
    }

    @Test
    fun manualGamesFollowProviderInstallState() = runBlocking {
        games.insert(entity("manual", "Desktop", source = "MOONLIGHT", manual = true))

        games.replaceDiscovered("MOONLIGHT", emptyList(), providerInstalled = false)
        assertFalse(games.get("manual")!!.installed)

        games.replaceDiscovered("MOONLIGHT", emptyList(), providerInstalled = true)
        assertTrue(games.get("manual")!!.installed)
    }

    /** An app unpinned from Home: its hand-added row goes; a found game's row is never deleted, nor its play history. */
    @Test
    fun deleteManualTakesOnlyAHandAddedRow() = runBlocking {
        games.insert(entity("android:pinned", "Browser", source = "ANDROID_NATIVE", manual = true))
        games.upsertDiscovered(listOf(row("android:game", "Game")))
        session("android:pinned", start = 0, end = 60_000)

        assertEquals(1, games.deleteManual("android:pinned"))
        assertEquals(0, games.deleteManual("android:game"))

        assertNull(games.get("android:pinned"))
        assertTrue(games.get("android:game") != null)
        assertEquals(60_000L, sessions.playStats("android:pinned")!!.totalPlayMillis)
    }

    @Test
    fun discoveryNeverOverwritesAManualRowWithTheSameId() = runBlocking {
        val manualExtras = mapOf("AppId" to "7", "HDR" to "true")
        games.insert(entity("m", "My Desktop", source = "MOONLIGHT", manual = true).copy(launchExtras = manualExtras))
        games.setFavourite("m", true)

        games.replaceDiscovered(
            "MOONLIGHT",
            listOf(row("m", "Desktop", source = "MOONLIGHT", extras = mapOf("AppId" to "7", "HDR" to "false")), row("d", "Other", source = "MOONLIGHT")),
            providerInstalled = true,
        )

        val manual = games.get("m")!!
        assertTrue(manual.manual)
        assertEquals("My Desktop", manual.title)
        assertEquals(manualExtras, manual.launchExtras)
        assertTrue(manual.favourite)
        assertTrue(games.get("d")!!.installed)
    }

    @Test
    fun manualUpsertKeepsTheOverridesOfAnExistingRow() = runBlocking {
        games.upsertDiscovered(listOf(row("m", "Desktop", source = "MOONLIGHT")))
        games.setFavourite("m", true)
        games.setHidden("m", true)
        games.setCustomTitle("m", "Couch PC")

        games.upsertManual(entity("m", "Desktop HDR", source = "MOONLIGHT", manual = true))

        val game = games.get("m")!!
        assertTrue(game.manual)
        assertEquals("Desktop HDR", game.title)
        assertTrue(game.favourite)
        assertTrue(game.hidden)
        assertEquals("Couch PC", game.customTitle)
    }

    @Test
    fun launchExtrasRoundTrip() = runBlocking {
        val extras = mapOf("app_id" to "1687950", "game_source" to "STEAM")
        games.upsertDiscovered(listOf(row("g", "Game", extras = extras)))

        assertEquals(extras, games.get("g")!!.launchExtras)
    }

    @Test
    fun aNewGameIsStampedWithItsFirstSeenTimeAndKeepsItOnLaterRefreshes() = runBlocking {
        games.upsertDiscovered(listOf(row("a", "Alpha").copy(updatedAt = 1_000)))
        assertEquals(1_000L, games.get("a")!!.addedAt)

        games.replaceDiscovered("ANDROID_NATIVE", listOf(row("a", "Alpha").copy(updatedAt = 5_000), row("b", "Beta").copy(updatedAt = 5_000)), providerInstalled = true)

        assertEquals(1_000L, games.get("a")!!.addedAt)
        assertEquals(5_000L, games.get("b")!!.addedAt)
        assertEquals(5_000L, games.get("a")!!.updatedAt)
    }

    @Test
    fun aManualGameKeepsItsFirstSeenTimeWhenAddedAgain() = runBlocking {
        games.upsertManual(entity("m", "Manual", "MOONLIGHT", manual = true).copy(updatedAt = 2_000))
        assertEquals(2_000L, games.get("m")!!.addedAt)

        games.upsertManual(entity("m", "Manual", "MOONLIGHT", manual = true).copy(updatedAt = 9_000))

        assertEquals(2_000L, games.get("m")!!.addedAt)
    }

    @Test
    fun aGameMarkedOldKeepsItsZeroFirstSeenTime() = runBlocking {
        games.upsertDiscovered(listOf(row("a", "Alpha").copy(updatedAt = 1_000)))
        db.openHelper.writableDatabase.execSQL("UPDATE games SET addedAt = 0")

        games.upsertDiscovered(listOf(row("a", "Alpha").copy(updatedAt = 3_000)))

        assertEquals(0L, games.get("a")!!.addedAt)
    }

    private suspend fun session(gameId: String, start: Long, end: Long?) {
        sessions.insert(
            SessionEntity(gameId = gameId, packageName = "pkg", startedAt = start, endedAt = end, source = "ANDROID_NATIVE", endReason = null),
        )
    }

    private fun row(
        id: String,
        title: String,
        source: String = "ANDROID_NATIVE",
        icon: String? = null,
        extras: Map<String, String> = emptyMap(),
    ) = DiscoveredGameRow(
        id = id,
        source = source,
        title = title,
        packageName = "pkg.$id",
        componentClass = null,
        iconUri = icon,
        coverUri = null,
        heroUri = null,
        logoUri = null,
        launchExtras = extras,
        installed = true,
        manual = false,
        installState = "INSTALLED",
        updatedAt = 0,
    )

    private fun entity(id: String, title: String, source: String, manual: Boolean) = GameEntity(
        id = id,
        source = source,
        title = title,
        packageName = "pkg.$id",
        componentClass = null,
        iconUri = null,
        coverUri = null,
        heroUri = null,
        logoUri = null,
        launchExtras = emptyMap(),
        manual = manual,
        updatedAt = 0,
    )
}
