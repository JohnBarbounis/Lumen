package dev.odinportal.lumen.core.library

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.provider.DocumentsContract
import dev.odinportal.lumen.core.db.LumenDatabase
import dev.odinportal.lumen.core.db.SessionEntity
import dev.odinportal.lumen.core.settings.DataStoreUiSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidLibraryRepositoryTest {
    private lateinit var db: LumenDatabase
    private lateinit var scope: CoroutineScope
    private val native = FakeSource(GameSource.ANDROID_NATIVE)
    private val gameNative = FakeSource(GameSource.GAMENATIVE)

    @Before
    fun setUp() {
        db = LumenDatabase.createInMemory(RuntimeEnvironment.getApplication())
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    @Test
    fun refreshMergesAllSourcesSortedByLastPlayedThenTitle() = runBlocking {
        native.games = listOf(discovered("android:b", "Beta"), discovered("android:a", "alpha"))
        gameNative.games = listOf(discovered("gamenative:STEAM:1", "Gamma", GameSource.GAMENATIVE))
        val repo = repository()
        db.sessionDao().insert(SessionEntity(0, "gamenative:STEAM:1", "app.gamenative", 1_000, 61_000, "GAMENATIVE", null))

        repo.refresh()

        val games = repo.games.awaitSize(3)
        assertEquals(listOf("Gamma", "alpha", "Beta"), games.map { it.title })
        assertEquals(60_000L, games.first().totalPlayMillis)
        assertEquals(1_000L, games.first().lastPlayedAtMillis)
    }

    /** QA 2026-12-05: AION 2 showed Today in DroidDeck but Never in All, which keeps GameNative's copy. */
    @Test
    fun aSteamGamesTwoCopiesShareTheirHistory() = runBlocking {
        val droidDeck = FakeSource(GameSource.DROIDDECK)
        gameNative.games = listOf(discovered("gamenative:STEAM:620", "Portal 2", GameSource.GAMENATIVE), discovered("gamenative:STEAM:730", "CS2", GameSource.GAMENATIVE))
        droidDeck.games = listOf(discovered("droiddeck:STEAM:620", "Portal 2", GameSource.DROIDDECK))
        val repo = repository(listOf(native, gameNative, droidDeck))
        db.sessionDao().insert(SessionEntity(0, "gamenative:STEAM:620", "app.gamenative", 1_000, 61_000, "GAMENATIVE", null))
        db.sessionDao().insert(SessionEntity(0, "droiddeck:STEAM:620", "app.droiddeck", 100_000, 130_000, "DROIDDECK", null))

        repo.refresh()

        val games = repo.games.awaitSize(3)
        for (id in listOf("gamenative:STEAM:620", "droiddeck:STEAM:620")) {
            val copy = games.first { it.id == id }
            assertEquals(id, 90_000L, copy.totalPlayMillis)
            assertEquals(id, 100_000L, copy.lastPlayedAtMillis)
        }
        val other = games.first { it.id == "gamenative:STEAM:730" }
        assertEquals(0L, other.totalPlayMillis)
        assertNull(other.lastPlayedAtMillis)
    }

    @Test
    fun uninstalledGameDisappearsButKeepsItsOverrides() = runBlocking {
        native.games = listOf(discovered("android:a", "Alpha"), discovered("android:b", "Beta"))
        val repo = repository()
        repo.refresh()
        repo.games.awaitSize(2)
        repo.setFavourite("android:a", true)

        native.games = listOf(discovered("android:b", "Beta"))
        repo.refresh()
        assertEquals(listOf("Beta"), repo.games.awaitSize(1).map { it.title })

        native.games = listOf(discovered("android:a", "Alpha"), discovered("android:b", "Beta"))
        repo.refresh()
        val alpha = repo.games.awaitSize(2).first { it.id == "android:a" }
        assertTrue(alpha.isFavourite)
    }

    @Test
    fun manualAndroidGameRefreshesItsActivityAndTracksUninstallWithoutLosingHistory() = runBlocking {
        val id = GameIds.android("example.game")
        val repo = repository()
        val original = DiscoveredGame(id, "Game", "example.game", "example.game.Old", GameSource.ANDROID_NATIVE)
        native.games = listOf(original)
        repo.refresh()
        val stored = db.gameDao().get(id)!!
        db.gameDao().upsertManual(stored.copy(manual = true))
        repo.setFavourite(id, true)
        repo.setCustomTitle(id, "My Game")
        db.sessionDao().insert(SessionEntity(0, id, "example.game", 1_000, 61_000, "ANDROID_NATIVE", null))

        native.games = listOf(original.copy(componentClass = "example.game.New"))
        repo.refresh()
        assertEquals("example.game.New", db.gameDao().get(id)!!.componentClass)
        assertTrue(db.gameDao().get(id)!!.favourite)
        assertEquals("My Game", db.gameDao().get(id)!!.customTitle)
        assertEquals(60_000L, db.sessionDao().playStats(id)!!.totalPlayMillis)

        native.games = emptyList()
        repo.refresh()
        assertFalse(db.gameDao().get(id)!!.installed)
        assertEquals(0, repo.games.awaitSize(0).size)
        native.games = listOf(original.copy(componentClass = "example.game.New"))
        repo.refresh()
        assertTrue(db.gameDao().get(id)!!.installed)
        assertTrue(db.gameDao().get(id)!!.favourite)
        assertEquals(60_000L, db.sessionDao().playStats(id)!!.totalPlayMillis)
    }

    @Test
    fun hiddenGamesMoveToHiddenList() = runBlocking {
        native.games = listOf(discovered("android:a", "Alpha"), discovered("android:b", "Beta"))
        val repo = repository()
        repo.refresh()
        repo.games.awaitSize(2)

        repo.setHidden("android:a", true)

        assertEquals(listOf("android:b"), repo.games.awaitSize(1).map { it.id })
        assertEquals(listOf("android:a"), repo.hiddenGames.awaitSize(1).map { it.id })
        assertNotNull(repo.game("android:a"))
    }

    @Test
    fun unhiddenAppStaysOutOfGamesUntilExplicitlyAdded() = runBlocking {
        val packageName = "example.tool"
        val id = GameIds.android(packageName)
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(packageName)
        val info = ApplicationInfo().apply { this.packageName = packageName }
        val resolve = ResolveInfo().apply {
            nonLocalizedLabel = "Tool"
            activityInfo = ActivityInfo().apply {
                this.packageName = packageName
                name = "$packageName.Main"
                applicationInfo = info
            }
        }
        shadowOf(RuntimeEnvironment.getApplication().packageManager).addResolveInfoForIntent(intent, resolve)
        val repo = repository()
        assertEquals(id, repo.hideAndroidApp(packageName))
        assertEquals(id, repo.hiddenGames.awaitSize(1).single().id)
        repo.refresh()
        assertTrue(db.gameDao().get(id)!!.installed)
        assertTrue(repo.hiddenGames.awaitSize(1).single().isAppOnly)
        repo.setFavourite(id, true)
        repo.setHidden(id, false)
        repo.hiddenGames.first { it.isEmpty() }
        repo.games.first { it.isEmpty() }
        assertTrue(db.gameDao().get(id)!!.favourite)

        assertEquals(id, repo.addAndroidApp(packageName))
        val restored = repo.games.awaitSize(1).single()
        assertTrue(restored.isFavourite)
        assertFalse(restored.isAppOnly)
    }

    @Test
    fun discoveredGamePreviouslyHiddenAsAnAppKeepsItsHiddenState() = runBlocking {
        native.games = listOf(discovered("android:a", "Alpha"))
        val repo = repository()
        repo.refresh()
        repo.games.awaitSize(1)
        val template = db.gameDao().get("android:a")!!
        db.gameDao().putAndroidApp(template.copy(id = "android:tool", manual = true), appOnly = true, hidden = true)
        repo.hiddenGames.awaitSize(1)

        native.games = listOf(discovered("android:a", "Alpha"), discovered("android:tool", "Tool"))
        repo.refresh()
        val hidden = repo.hiddenGames.first { it.singleOrNull()?.isAppOnly == false }.single()
        assertEquals("android:tool", hidden.id)
        repo.setHidden(hidden.id, false)
        assertTrue(repo.games.awaitSize(2).any { it.id == hidden.id })
    }

    @Test
    fun customTitleReplacesDiscoveredTitleUntilCleared() = runBlocking {
        native.games = listOf(discovered("android:a", "Alpha"))
        val repo = repository()
        repo.refresh()
        repo.games.awaitSize(1)

        repo.setCustomTitle("android:a", "My Game")
        assertEquals("My Game", repo.games.first { it.firstOrNull()?.title == "My Game" }.single().title)

        repo.setCustomTitle("android:a", "  ")
        assertEquals("Alpha", repo.games.first { it.firstOrNull()?.title == "Alpha" }.single().title)
    }

    @Test
    fun failingSourceIsReportedAndItsGamesAreKept() = runBlocking {
        native.games = listOf(discovered("android:a", "Alpha"))
        gameNative.games = listOf(discovered("gamenative:STEAM:1", "Gamma", GameSource.GAMENATIVE))
        val repo = repository()
        repo.refresh()
        repo.games.awaitSize(2)

        gameNative.failure = IllegalStateException("Lumen lost access to the GameNative Frontend Sync folder.")
        repo.refresh()

        val report = repo.lastRefresh.value!!
        assertEquals(listOf(GameSource.GAMENATIVE), report.failures.map { it.source })
        assertEquals("Lumen lost access to the GameNative Frontend Sync folder.", report.failures.single().error)
        assertEquals(2, repo.games.value.size)
    }

    /** A folder that reads but holds the wrong files (DroidDeck's one folder down) is reported, not a failure. */
    @Test
    fun aSourcesFolderProblemIsReportedBesideItsGames() = runBlocking {
        val droidDeck = FakeSource(GameSource.DROIDDECK)
        droidDeck.folderProblem = "DroidDeck's game files are in the droiddeck folder inside this one. Choose that folder."
        val repo = repository(listOf(native, droidDeck))
        repo.refresh()

        val result = repo.lastRefresh.value!!.results.single { it.source == GameSource.DROIDDECK }
        assertNull(result.error)
        assertEquals(droidDeck.folderProblem, result.folderProblem)

        droidDeck.folderProblem = null
        repo.refresh()
        assertNull(repo.lastRefresh.value!!.results.single { it.source == GameSource.DROIDDECK }.folderProblem)
    }

    @Test
    fun manualMoonlightAppIsValidatedAndRemovable() = runBlocking {
        val repo = repository()

        val id = repo.addMoonlightApp("0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0", "Desk PC", "7", "Desktop", hdr = false)
        val stored = db.gameDao().get(id)!!
        assertEquals("7", stored.launchExtras["AppId"])
        assertTrue(stored.manual)

        val rejected = runCatching { repo.addMoonlightApp("uuid", "Desk PC", "seven", "Desktop", hdr = false) }
        assertTrue(rejected.exceptionOrNull() is IllegalArgumentException)

        repo.setRemoved(id, true)
        assertTrue("removing keeps the row", db.gameDao().get(id)!!.removed)

        // pinned again: back in the library
        repo.addMoonlightApp("0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0", "Desk PC", "7", "Desktop", hdr = false)
        assertEquals(false, db.gameDao().get(id)!!.removed)
    }

    @Test
    fun aRemovedGameStaysOutAcrossRescansKeepsItsDataAndCanBeRestored() = runBlocking {
        native.games = listOf(discovered("android:a", "Alpha"), discovered("android:b", "Beta"))
        val repo = repository()
        repo.refresh()
        repo.games.awaitSize(2)
        repo.setFavourite("android:a", true)
        repo.setCustomTitle("android:a", "Mine")
        db.sessionDao().insert(SessionEntity(0, "android:a", "pkg.android:a", 1_000, 61_000, "ANDROID_NATIVE", null))

        repo.setRemoved("android:a", true)
        assertEquals(listOf("android:b"), repo.games.awaitSize(1).map { it.id })
        assertTrue("a removed game is not a hidden one", repo.hiddenGames.value.isEmpty())
        assertEquals(listOf("android:a"), repo.removedGames.awaitSize(1).map { it.id })

        // the source still reports it: a rescan doesn't bring it back
        repo.refresh()
        assertEquals(listOf("android:b"), repo.games.awaitSize(1).map { it.id })
        val stored = db.gameDao().get("android:a")!!
        assertTrue(stored.removed)
        assertTrue(stored.favourite)
        assertEquals("Mine", stored.customTitle)
        assertEquals(1, db.sessionDao().sessionsFor("android:a").size)

        repo.setRemoved("android:a", false)
        val back = repo.games.awaitSize(2).single { it.id == "android:a" }
        assertTrue(back.isFavourite)
        assertEquals("Mine", back.title)
        assertEquals(60_000L, back.totalPlayMillis)
        assertTrue(repo.removedGames.awaitSize(0).isEmpty())
    }

    @Test
    fun manualMoonlightAppKeepsOverridesAndSurvivesRediscovery() = runBlocking {
        val hostUuid = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0"
        val moonlight = FakeSource(GameSource.MOONLIGHT)
        moonlight.games = listOf(MoonlightSource.entry(hostUuid, "Desk PC", "7", "Desktop", hdr = false))
        val repo = repository(listOf(moonlight))
        repo.refresh()
        val id = repo.games.awaitSize(1).single().id
        repo.setFavourite(id, true)

        repo.addMoonlightApp(hostUuid, "Desk PC", "7", "Desktop", hdr = true)
        repo.refresh()

        val stored = db.gameDao().get(id)!!
        assertTrue(stored.manual)
        assertTrue(stored.favourite)
        assertEquals("true", stored.launchExtras["HDR"])
    }

    @Test
    fun refreshLoopKeepsRunningAfterARefreshFails() = runBlocking {
        val flaky = FakeSource(GameSource.ANDROID_NATIVE)
        flaky.games = listOf(discovered("android:a", "Alpha"))
        flaky.providerFailure = IllegalStateException("package manager died")
        val repo = repository(listOf(flaky))

        repo.requestRefresh()
        val failed = withTimeout(5_000) { repo.lastRefresh.first { it != null } }!!
        assertEquals("package manager died", failed.error)

        flaky.providerFailure = null
        repo.requestRefresh()
        val recovered = withTimeout(5_000) { repo.lastRefresh.first { it != null && it.error == null } }!!
        assertEquals(1, recovered.results.single().gameCount)
        assertEquals(listOf("Alpha"), repo.games.awaitSize(1).map { it.title })
    }

    /**
     * Regression (user's Odin, 2026-12-05): Lumen/gamenative was granted, but its setting was gone after a restore, so
     * Settings said "Not set" while Android still held the grant. The held grant is taken back on the next refresh, once:
     * a folder the player clears later stays cleared.
     */
    @Test
    fun aHeldGrantWhoseSettingWasLostIsTakenBackOnce() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val settings = DataStoreUiSettingsRepository(app)
        settings.setLibraryTreeUri(null)
        settings.setGameNativeTreeUri(null)
        settings.setDroidDeckTreeUri(null)
        settings.setRomsTreeUri(null)
        settings.setHeldGrantsAdopted(false)
        val tree = DocumentsContract.buildTreeDocumentUri(SafLocation.EXTERNAL_STORAGE_AUTHORITY, "primary:Lumen/gamenative")
        app.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            val repo = repository()
            repo.refresh()
            assertEquals(tree.toString(), settings.currentAppPreferences().gameNativeTreeUri)
            assertTrue(repo.hasAccess(tree.toString()))

            settings.setGameNativeTreeUri(null)
            repo.refresh()
            assertNull(settings.currentAppPreferences().gameNativeTreeUri)
        } finally {
            app.contentResolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            settings.setGameNativeTreeUri(null)
        }
    }

    /** A change in what Lumen knows GameNative installed rescans GameNative only (it may happen with a game in front). */
    @Test
    fun refreshGameNativeTouchesNoOtherSource() = runBlocking {
        native.games = listOf(discovered("android:a", "Alpha"))
        val repo = repository()
        repo.refresh()
        repo.games.awaitSize(1)
        native.games = listOf(discovered("android:a", "Alpha"), discovered("android:b", "Beta"))
        gameNative.games = listOf(discovered("gamenative:STEAM:620", "Portal 2", GameSource.GAMENATIVE).copy(installState = InstallState.INSTALLED))

        repo.refreshGameNative()

        val games = repo.games.awaitSize(2)
        assertEquals(setOf("Alpha", "Portal 2"), games.map { it.title }.toSet())
    }

    /** Reddit, 2.0.0: more than one ROM folder. Each added folder is kept with its grant; removing it gives the grant back. */
    @Test
    fun moreRomsFoldersAreReadBesideTheRomsFolderAndRemovedWithTheirGrant() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val settings = DataStoreUiSettingsRepository(app)
        val roms = DocumentsContract.buildTreeDocumentUri(SafLocation.EXTERNAL_STORAGE_AUTHORITY, "primary:ROMs")
        val switch = DocumentsContract.buildTreeDocumentUri(SafLocation.EXTERNAL_STORAGE_AUTHORITY, "primary:Games/Switch")
        settings.setRomsTreeUri(roms.toString())
        try {
            val repo = repository()
            repo.addRomsFolder(switch)
            // the ROMs folder itself isn't read twice
            repo.addRomsFolder(roms)
            assertEquals(listOf(switch.toString()), settings.currentAppPreferences().extraRomsTreeUris)
            assertEquals(listOf(roms.toString(), switch.toString()), settings.currentAppPreferences().romsTreeUris)
            assertTrue(repo.hasAccess(switch.toString()))

            repo.removeRomsFolder(switch.toString())
            assertEquals(emptyList<String>(), settings.currentAppPreferences().extraRomsTreeUris)
            assertFalse(app.contentResolver.persistedUriPermissions.any { it.uri == switch })
            assertTrue("the ROMs folder keeps its grant", repo.hasAccess(roms.toString()))
        } finally {
            app.contentResolver.persistedUriPermissions.toList().forEach { app.contentResolver.releasePersistableUriPermission(it.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            settings.setRomsTreeUri(null)
            settings.updateExtraRomsTreeUris { emptyList() }
        }
    }

    private fun repository(sources: List<LibrarySource> = listOf(native, gameNative)) = AndroidLibraryRepository(
        context = RuntimeEnvironment.getApplication(),
        database = db,
        scope = scope,
        sources = sources,
        clock = { 5_000L },
    )

    private suspend fun StateFlow<List<GameEntry>>.awaitSize(size: Int): List<GameEntry> =
        withTimeout(5_000) { first { it.size == size } }

    private fun discovered(id: String, title: String, source: GameSource = GameSource.ANDROID_NATIVE) =
        DiscoveredGame(id = id, title = title, packageName = "pkg.$id", componentClass = null, source = source)

    private class FakeSource(override val source: GameSource) : LibrarySource {
        @Volatile var providerFailure: Exception? = null
        override val providerPackage: String?
            get() {
                providerFailure?.let { throw it }
                return null
            }
        @Volatile var games: List<DiscoveredGame> = emptyList()
        var failure: Exception? = null
        override var folderProblem: String? = null

        override suspend fun discover(): List<DiscoveredGame> {
            failure?.let { throw it }
            return games
        }
    }
}
