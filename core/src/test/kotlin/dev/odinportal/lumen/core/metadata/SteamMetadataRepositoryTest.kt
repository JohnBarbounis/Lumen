package dev.odinportal.lumen.core.metadata

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import dev.odinportal.lumen.core.db.LumenDatabase
import dev.odinportal.lumen.core.db.MetadataStatus
import dev.odinportal.lumen.core.library.AndroidLibraryRepository
import dev.odinportal.lumen.core.library.DiscoveredGame
import dev.odinportal.lumen.core.library.GameArtwork
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.library.LibrarySource
import dev.odinportal.lumen.core.settings.MediaConsent
import dev.odinportal.lumen.core.settings.MediaDownloads
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.Collections

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalCoroutinesApi::class)
class SteamMetadataRepositoryTest {
    private val context = RuntimeEnvironment.getApplication()
    private lateinit var db: LumenDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var artRoot: File
    private val http = FakeHttp()
    private val source = StaticSource()
    private val downloads = MutableStateFlow<MediaDownloads?>(MediaDownloads(consent = MediaConsent.ALLOWED))

    @Before
    fun setUp() {
        db = LumenDatabase.createInMemory(context)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        artRoot = Files.createTempDirectory("art").toFile()
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
        artRoot.deleteRecursively()
    }

    @Test
    fun steamGameGetsTextAndArtwork() = runBlocking {
        serveSteamPersona()
        source.games = listOf(gameNativeSteam())
        val (library, repo) = start()

        val metadata = awaitMetadata(repo, P5R)

        assertEquals("steam", metadata.source)
        assertEquals("ATLUS", metadata.developer)
        assertEquals(listOf("RPG"), metadata.genres)
        assertEquals(Size(600, 900), size(metadata.coverUri))
        assertEquals(Size(512, 512), size(metadata.squareUri))
        assertEquals(Size(1920, 1080), size(metadata.heroUri))
        assertEquals(Size(240, 135), size(metadata.heroBlurUri))
        assertEquals(Size(640, 360), size(metadata.logoUri))
        assertEquals(6, metadata.screenshotUris.size)
        assertTrue(metadata.screenshotUris.all { size(it) == Size(480, 270) })
        assertEquals(6, metadata.screenshotFullUris.size)
        assertTrue(metadata.screenshotFullUris.all { size(it) == Size(1920, 1080) })
        assertTrue(metadata.dominantColor != null)
        assertTrue(metadata.heroBrightness!! in 0f..1f)
        assertTrue(metadata.coverUri!!.startsWith("file://"))
        assertFalse("library hero 2x was used", http.requested.any { it.endsWith("library_hero.jpg?t=1783356822") })

        val entry = withTimeout(10_000) { library.games.first { it.firstOrNull()?.artwork?.coverUri == metadata.coverUri } }.single()
        assertEquals(metadata.squareUri, entry.artwork.iconUri)
        assertEquals(metadata.heroUri, entry.artwork.heroUri)
        assertEquals(metadata.logoUri, entry.artwork.logoUri)
        assertFalse("known appids skip the title search", http.requested.any { "storesearch" in it })
    }

    @Test
    fun spotlightFallsBackToIgdbKeyArtAndOffersItInTheExistingPicker() = runBlocking {
        serveGenshinOnIgdb()
        source.games = listOf(DiscoveredGame(GENSHIN, "Genshin Impact", "com.miHoYo.GenshinImpact", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start()
        val automatic = withTimeout(30_000) { repo.all.first { it[GENSHIN]?.wideGridUri != null }.getValue(GENSHIN) }
        assertEquals(Size(920, 430), size(automatic.wideGridUri))

        val choices = repo.providerArtChoices(GENSHIN, ArtKind.WIDE_GRID)
        assertTrue(choices.isNotEmpty())
        assertTrue(choices.all { "/t_1080p/ar" in it.url })
        assertTrue(repo.useProviderArt(GENSHIN, ArtKind.WIDE_GRID, choices.first()))
        withTimeout(10_000) { repo.all.first { it[GENSHIN]?.wideGridUri != automatic.wideGridUri } }
        repo.clearUserArt(GENSHIN, ArtKind.WIDE_GRID)
        withTimeout(10_000) { repo.all.first { it[GENSHIN]?.wideGridUri == automatic.wideGridUri } }
    }

    @Test
    fun deviceArtworkIsKeptSeparatelyAfterTheOriginalIsDeleted() = runBlocking {
        downloads.value = MediaDownloads(consent = MediaConsent.NOT_NOW)
        val id = "android:custom.art.test"
        val (_, repo) = start()
        repo.clearUserArt(id)
        val source = File(artRoot, "selected.jpg").apply { writeBytes(jpeg(1200, 900)) }
        try {
            assertTrue(repo.setUserArt(id, ArtKind.WIDE_GRID, Uri.fromFile(source).toString()))
            val saved = withTimeout(10_000) { repo.all.first { it[id]?.wideGridUri != null }.getValue(id) }
            val savedFile = File(requireNotNull(Uri.parse(saved.wideGridUri).path))
            assertTrue(savedFile.isFile)
            assertTrue(savedFile.path.startsWith(context.filesDir.path))
            assertEquals(Size(920, 430), size(saved.wideGridUri))
            assertTrue(source.delete())
            source.writeText("not an image")
            assertFalse(repo.setUserArt(id, ArtKind.WIDE_GRID, Uri.fromFile(source).toString()))
            assertTrue(repo.setUserArt(id, ArtKind.COVER, Uri.fromFile(File(artRoot, "cover.jpg").apply { writeBytes(jpeg(600, 900)) }).toString()))
            repo.clearArt()
            val after = withTimeout(10_000) { repo.all.first { it[id]?.coverUri != null }.getValue(id) }
            assertEquals(saved.wideGridUri, after.wideGridUri)
            assertTrue(savedFile.isFile)
        } finally {
            repo.clearUserArt(id)
        }
    }

    @Test
    fun eachArtworkPickerFallsBackToMatchingIgdbPictures() = runBlocking {
        serveHonkaiStarRailOnIgdb()
        source.games = listOf(DiscoveredGame(HSR, "Honkai: Star Rail", "com.HoYoverse.hkrpgoversea", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start()
        awaitMetadata(repo, HSR)

        val cover = repo.providerArtChoices(HSR, ArtKind.COVER)
        val tile = repo.providerArtChoices(HSR, ArtKind.TILE)
        val spotlight = repo.providerArtChoices(HSR, ArtKind.WIDE_GRID)
        val background = repo.providerArtChoices(HSR, ArtKind.BACKGROUND)
        val logos = repo.providerArtChoices(HSR, ArtKind.LOGO)
        assertTrue(cover.first().url.contains("/t_cover_big_2x/"))
        assertEquals(cover.map { it.url }, tile.map { it.url })
        assertTrue(spotlight.isNotEmpty())
        assertTrue(background.map { it.url }.containsAll(spotlight.map { it.url }))
        assertTrue(background.any { it.url.contains("/sceeko.jpg") })
        assertEquals(listOf("ar4lxm.png"), logos.map { it.url.substringAfterLast('/') })
        assertTrue(repo.useProviderArt(HSR, ArtKind.LOGO, logos.single()))
        assertTrue(repo.nextProviderArt(HSR, ArtKind.TILE))
        withTimeout(10_000) { repo.userArt.first { ArtKind.LOGO in it[HSR].orEmpty() && ArtKind.TILE in it[HSR].orEmpty() } }
    }

    @Test
    fun rawgBackgroundCanBeChosenForCoverAndTileButIsNotPresentedAsALogo() = runBlocking {
        val id = "android:indie.gem"
        http.routes += Route({ "storesearch" in it }) { """{"total":0,"items":[]}""".toByteArray() }
        http.routes += Route({ it.endsWith("/api/igdb/search") }) {
            """{"data":[{"id":-326243,"name":"Indie Gem","platforms_expanded":[{"slug":"android"}]}]}""".toByteArray()
        }
        http.routes += Route({ it.endsWith("/api/igdb/game/-326243") }) {
            """{"data":{"id":-326243,"name":"Indie Gem","artworks_expanded":[
                {"url":"https://media.rawg.io/media/resize/1920/-/games/a/bg.jpg","artwork_type":2}]}}""".toByteArray()
        }
        http.routes += Route({ it.endsWith("/bg.jpg") }) { jpeg(1920, 1080) }
        source.games = listOf(DiscoveredGame(id, "Indie Gem", "indie.gem", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start()
        awaitMetadata(repo, id)

        for (kind in listOf(ArtKind.COVER, ArtKind.TILE, ArtKind.WIDE_GRID, ArtKind.BACKGROUND)) {
            assertEquals(listOf("bg.jpg"), repo.providerArtChoices(id, kind).map { it.url.substringAfterLast('/') })
        }
        assertTrue(repo.providerArtChoices(id, ArtKind.LOGO).isEmpty())
    }

    @Test
    fun steamGridDbWideGridReplacesAutomaticFallbackWhenAccessIsAdded() = runBlocking {
        serveGenshinOnIgdb()
        source.games = listOf(DiscoveredGame(GENSHIN, "Genshin Impact", "com.miHoYo.GenshinImpact", null, GameSource.ANDROID_NATIVE))
        http.routes.add(0, Route({ "search/autocomplete" in it }) {
            """{"success":true,"data":[{"id":42,"name":"Genshin Impact"}]}""".toByteArray()
        })
        http.routes.add(0, Route({ "grids/game/42" in it && "920x430" in it }) {
            """{"success":true,"data":[{"url":"https://cdn2.steamgriddb.com/x/wide.jpg","width":920,"height":430,"mime":"image/jpeg","upvotes":1,"downvotes":0}]}""".toByteArray()
        })
        http.routes.add(0, Route({ it.endsWith("/wide.jpg") }) { jpeg(920, 430) })
        val (_, repo) = start()
        val automatic = withTimeout(30_000) { repo.all.first { it[GENSHIN]?.wideGridUri != null }.getValue(GENSHIN) }
        val dir = File(requireNotNull(Uri.parse(automatic.wideGridUri).path)).parentFile!!
        withTimeout(30_000) { repo.ingestState.first { it == IngestState.Idle } }
        assertTrue(File(dir, ".wide_grid_fallback").exists())

        repo.setSteamGridDbKey("0123456789abcdef0123456789abcdef")
        withTimeout(30_000) { while (File(dir, ".wide_grid_fallback").exists()) delay(20) }
        assertTrue(http.requested.any { it.endsWith("/wide.jpg") })
        assertEquals(listOf("wide.jpg"), repo.providerArtChoices(GENSHIN, ArtKind.WIDE_GRID).map { it.url.substringAfterLast('/') })
    }

    @Test
    fun existingGameGetsSeparateWideGridWhenSteamGridDbBecomesAvailable() = runBlocking {
        serveSteamPersona()
        source.games = listOf(gameNativeSteam())
        http.routes.add(0, Route({ "games/steam/1687950" in it }) {
            """{"success":true,"data":{"id":42}}""".toByteArray()
        })
        http.routes.add(0, Route({ "grids/game/42" in it && "920x430" in it }) {
            """{"success":true,"data":[{"url":"https://cdn2.steamgriddb.com/x/wide.jpg","width":920,"height":430,"mime":"image/jpeg","upvotes":1,"downvotes":0}]}""".toByteArray()
        })
        http.routes.add(0, Route({ it.endsWith("/wide.jpg") }) { jpeg(920, 430) })
        val (_, repo) = start()
        val before = awaitMetadata(repo, P5R)
        assertNull(before.wideGridUri)
        withTimeout(30_000) { repo.ingestState.first { it == IngestState.Idle } }

        repo.setSteamGridDbKey("0123456789abcdef0123456789abcdef")
        val after = withTimeout(30_000) { repo.all.first { it[P5R]?.wideGridUri != null }.getValue(P5R) }

        assertEquals(before.squareUri, after.squareUri)
        assertEquals(before.heroUri, after.heroUri)
        assertTrue(http.requested.any { "dimensions=920x430,460x215" in it })
        val cached = File(requireNotNull(Uri.parse(after.wideGridUri).path))
        val bytes = cached.readBytes()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        assertEquals(Size(920, 430), Size(bounds.outWidth, bounds.outHeight))
        assertTrue(db.metadataDao().get(P5R)!!.artBytes >= cached.length())
        withTimeout(30_000) { repo.ingestState.first { it == IngestState.Idle } }
        downloads.value = MediaDownloads(consent = MediaConsent.NOT_NOW)
        repo.clearArt()
        assertFalse("clearing downloaded art removes the wide grid", cached.exists())
        withTimeout(10_000) { repo.all.first { it[P5R]?.wideGridUri == null } }
        Unit
    }

    @Test
    fun absentWideGridLeavesTheExistingArtAlone() = runBlocking {
        serveSteamPersona()
        source.games = listOf(gameNativeSteam())
        http.routes.add(0, Route({ "games/steam/1687950" in it }) {
            """{"success":true,"data":{"id":42}}""".toByteArray()
        })
        http.routes.add(0, Route({ "grids/game/42" in it && "920x430" in it }) {
            """{"success":true,"data":[]}""".toByteArray()
        })
        val (_, repo) = start(sgdbKey = "0123456789abcdef0123456789abcdef")
        val metadata = awaitMetadata(repo, P5R)
        withTimeout(30_000) { repo.ingestState.first { it == IngestState.Idle } }
        assertNull(repo.all.value.getValue(P5R).wideGridUri)
        assertTrue(metadata.squareUri != null)
        assertTrue(metadata.heroUri != null)
        assertTrue(http.requested.any { "dimensions=920x430,460x215" in it })
    }

    @Test
    fun chosenSpotlightArtworkOverridesAndCanRestoreTheAutomaticGrid() = runBlocking {
        serveSteamPersona()
        source.games = listOf(gameNativeSteam())
        http.routes.add(0, Route({ "games/steam/1687950" in it }) {
            """{"success":true,"data":{"id":42}}""".toByteArray()
        })
        http.routes.add(0, Route({ "grids/game/42" in it && "920x430" in it }) {
            """{"success":true,"data":[
                {"url":"https://cdn2.steamgriddb.com/x/wide0.jpg","width":920,"height":430,"mime":"image/jpeg","upvotes":2,"downvotes":0},
                {"url":"https://cdn2.steamgriddb.com/x/wide1.jpg","width":920,"height":430,"mime":"image/jpeg","upvotes":1,"downvotes":0}
            ]}""".toByteArray()
        })
        http.routes.add(0, Route({ it.endsWith("/wide0.jpg") }) { jpeg(920, 430) })
        http.routes.add(0, Route({ it.endsWith("/wide1.jpg") }) { jpeg(920, 430) })
        val (_, repo) = start(sgdbKey = "0123456789abcdef0123456789abcdef")
        val automatic = withTimeout(30_000) { repo.all.first { it[P5R]?.wideGridUri != null }.getValue(P5R) }
        withTimeout(30_000) { repo.artPending.first { it.isEmpty() } }
        val choices = repo.providerArtChoices(P5R, ArtKind.WIDE_GRID)
        assertEquals(listOf("wide0.jpg", "wide1.jpg"), choices.map { it.url.substringAfterLast('/') })
        assertTrue(repo.useProviderArt(P5R, ArtKind.WIDE_GRID, choices[1]))
        val chosen = withTimeout(10_000) { repo.all.first { it[P5R]?.wideGridUri != automatic.wideGridUri }.getValue(P5R) }
        withTimeout(10_000) { repo.userArt.first { ArtKind.WIDE_GRID in it[P5R].orEmpty() } }
        assertEquals(automatic.squareUri, chosen.squareUri)
        assertEquals(automatic.heroUri, chosen.heroUri)

        assertTrue(repo.nextProviderArt(P5R, ArtKind.WIDE_GRID))
        assertTrue(http.requested.last { it.endsWith(".jpg") }.endsWith("/wide0.jpg"))
        repo.clearUserArt(P5R, ArtKind.WIDE_GRID)
        withTimeout(10_000) { repo.all.first { it[P5R]?.wideGridUri == automatic.wideGridUri } }
        withTimeout(10_000) { repo.userArt.first { ArtKind.WIDE_GRID !in it[P5R].orEmpty() } }

        assertTrue(repo.useProviderArt(P5R, ArtKind.WIDE_GRID, choices[1]))
        val saved = withTimeout(10_000) { repo.all.first { it[P5R]?.wideGridUri != automatic.wideGridUri }.getValue(P5R).wideGridUri }
        downloads.value = MediaDownloads(consent = MediaConsent.NOT_NOW)
        repo.clearArt()
        withTimeout(10_000) { repo.all.first { it[P5R]?.wideGridUri == saved && it[P5R]?.heroUri == null } }
        repo.clearUserArt(P5R, ArtKind.WIDE_GRID)
        withTimeout(10_000) { repo.all.first { it[P5R]?.wideGridUri == null } }
        Unit
    }

    @Test
    fun theSecondCopyOfASteamGameCopiesTheFirstCopysArtInsteadOfFetchingAgain() = runBlocking {
        serveSteamPersona()
        val deck = gameNativeSteam().copy(id = "droiddeck:STEAM:1687950", packageName = "com.droiddeck", source = GameSource.DROIDDECK)
        source.games = listOf(gameNativeSteam(), deck)
        val (_, repo) = start()

        val first = awaitMetadata(repo, P5R)
        val second = awaitMetadata(repo, deck.id)

        assertEquals("one fetch for both copies", 1, http.requested.count { "appdetails" in it })
        assertEquals("steam", second.source)
        assertEquals(first.screenshotUris.size, second.screenshotUris.size)
        assertTrue("the copy has files of its own", second.coverUri != first.coverUri)
        assertEquals(size(first.coverUri), size(second.coverUri))
        assertEquals(size(first.logoUri), size(second.logoUri))
    }

    @Test
    fun nonSteamGameResolvesThroughIgdb() = runBlocking {
        serveGenshinOnIgdb()
        source.games = listOf(DiscoveredGame(GENSHIN, "Genshin Impact", "com.miHoYo.GenshinImpact", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start()

        val metadata = awaitMetadata(repo, GENSHIN)

        assertEquals("igdb", metadata.source)
        assertEquals("HoYoverse, Cognosphere, miHoYo", metadata.developer)
        assertEquals("Sep 28, 2020", metadata.releaseDate)
        assertEquals(listOf("Role-playing (RPG)", "Adventure"), metadata.genres)
        assertTrue(metadata.description!!.startsWith("Genshin Impact is an open-world action RPG"))
        assertEquals(Size(600, 900), size(metadata.coverUri))
        assertEquals(Size(1920, 1080), size(metadata.heroUri))
        assertEquals(Size(240, 135), size(metadata.heroBlurUri))
        assertTrue("a logo was written", size(metadata.logoUri).width > 0)
        assertEquals(4, metadata.screenshotUris.size)
        assertTrue(http.requested.any { it.endsWith("t_1080p/ar4lln.jpg") })
        assertTrue(http.requested.any { it.endsWith("t_original/ar4lxl.png") })

        val steamSearch = http.requested.indexOfFirst { "storesearch" in it }
        val igdbSearch = http.requested.indexOfFirst { it.endsWith("/api/igdb/search") }
        assertTrue("Steam is asked first", steamSearch in 0 until igdbSearch)
        val match = db.metadataDao().match(GENSHIN)!!
        assertEquals("igdb", match.provider)
        assertEquals("119277", match.providerId)
        assertEquals(119277L, match.igdbId)
    }

    @Test
    fun forcedRefreshFetchesMetadataAgain() = runBlocking {
        serveGenshinOnIgdb()
        source.games = listOf(DiscoveredGame(GENSHIN, "Genshin Impact", "com.miHoYo.GenshinImpact", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start()
        awaitMetadata(repo, GENSHIN)

        now += 24L * 60 * 60 * 1000
        repo.requestIngest(listOf(GENSHIN), force = true)
        awaitFetchedAfter(repo, GENSHIN, now - 1)
        Unit
    }

    @Test
    fun steamGameMissingHeroAndLogoGetsThemFromIgdb() = runBlocking {
        http.routes += Route({ "appdetails" in it }) { fixture("appdetails-1687950.json") }
        http.routes += Route({ "GetItems" in it }) { fixture("getitems-1687950.json") }
        http.routes += Route({ "library_600x900_2x.jpg" in it }) { jpeg(1200, 1800) }
        http.routes += Route({ ".1920x1080.jpg" in it }) { jpeg(1920, 1080) }
        http.routes += Route({ it.endsWith("/api/igdb/search") }) { """{"data":[{"id":7,"name":"Persona 5"},{"id":999,"name":"Persona 5 Royal"}]}""".toByteArray() }
        http.routes += Route({ it.endsWith("/api/igdb/game/999") }) {
            """{"data":{"id":999,"name":"Persona 5 Royal","artworks_expanded":[
                {"image_id":"p5hero","artwork_type":1,"width":3840,"height":2160},
                {"image_id":"p5logo","artwork_type":7,"width":1600,"height":600,"alpha_channel":true}]}}""".toByteArray()
        }
        http.routes += Route({ it.endsWith("t_1080p/p5hero.jpg") }) { jpeg(1920, 1080) }
        http.routes += Route({ it.endsWith("t_original/p5logo.png") }) { png(1600, 600) }
        source.games = listOf(gameNativeSteam())
        val (_, repo) = start()

        val metadata = awaitMetadata(repo, P5R)

        assertEquals("steam", metadata.source)
        assertEquals("ATLUS", metadata.developer)
        assertEquals(Size(1920, 1080), size(metadata.heroUri))
        assertTrue("a logo was written", size(metadata.logoUri).width > 0)
        assertTrue(http.requested.any { it.endsWith("t_1080p/p5hero.jpg") })
        assertTrue(http.requested.any { it.endsWith("t_original/p5logo.png") })
        val match = db.metadataDao().match(P5R)!!
        assertEquals("steam", match.provider)
        assertEquals(999L, match.igdbId)
    }

    /**
     * Regression (user, 2026-12-05): Honkai: Star Rail had no logo while Genshin Impact had one. Both resolve through
     * IGDB; HSR's only logo artwork is a transparent palette PNG IGDB doesn't flag `alpha_channel`, which Lumen skipped.
     */
    @Test
    fun honkaiStarRailGetsItsUnflaggedIgdbLogo() = runBlocking {
        serveHonkaiStarRailOnIgdb()
        source.games = listOf(DiscoveredGame(HSR, "Honkai: Star Rail", "com.HoYoverse.hkrpgoversea", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start()

        val metadata = awaitMetadata(repo, HSR)

        assertEquals("igdb", metadata.source)
        assertTrue(http.requested.any { it.endsWith("t_original/ar4lxm.png") })
        assertEquals("the palette PNG kept its transparency", Size(320, 155), size(metadata.logoUri))
    }

    /**
     * A matched game whose providers have no logo yet is not final: it looks again after a day, then on a growing
     * backoff, with a logo-only pass that downloads no other picture, and the logo IGDB adds later shows up.
     */
    @Test
    fun aGameWithoutALogoLooksAgainLaterWithoutRefetchingItsArt() = runBlocking {
        serveGenshinOnIgdb()
        val withLogo = String(fixture("igdb/gi_game.json", root = true))
        var game = withLogo.replace("\"artwork_type\": 7", "\"artwork_type\": 9")
        http.routes.add(0, Route({ it.endsWith("/api/igdb/game/119277") }) { game.toByteArray() })
        source.games = listOf(DiscoveredGame(GENSHIN, "Genshin Impact", "com.miHoYo.GenshinImpact", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start()
        val first = awaitMetadata(repo, GENSHIN)
        assertNull("IGDB has no logo yet", first.logoUri)
        val fetchedAt = now

        now += 60L * 60 * 1000
        val before = http.requested.size
        repo.requestIngest(listOf(GENSHIN))
        kotlinx.coroutines.delay(300)
        assertEquals("not due an hour later", before, http.requested.size)

        now = fetchedAt + DAY
        repo.requestIngest(listOf(GENSHIN))
        withTimeout(10_000) { while (db.metadataDao().get(GENSHIN)!!.attempts != 1) kotlinx.coroutines.delay(20) }
        assertNull(db.metadataDao().get(GENSHIN)!!.logoUri)
        assertEquals("the miss is not retried at once", false, IngestPolicy.isLogoRetryDue(db.metadataDao().get(GENSHIN)!!, now))

        game = withLogo
        now = fetchedAt + 3 * DAY
        val images = http.requested.count(::isImage)
        val bytesBefore = db.metadataDao().get(GENSHIN)!!.artBytes
        repo.requestIngest(listOf(GENSHIN))
        val found = withTimeout(10_000) { repo.all.first { it[GENSHIN]?.logoUri != null } }.getValue(GENSHIN)

        assertTrue("a logo was written", size(found.logoUri).width > 0)
        assertEquals("only the logo was downloaded", images + 1, http.requested.count(::isImage))
        assertEquals(first.coverUri, found.coverUri)
        assertEquals("beside the game's art", File(Uri.parse(first.coverUri).path!!).parent, File(Uri.parse(found.logoUri).path!!).parent)
        val row = db.metadataDao().get(GENSHIN)!!
        assertEquals(0, row.attempts)
        assertEquals(bytesBefore + File(Uri.parse(found.logoUri).path!!).length(), row.artBytes)
        assertFalse(IngestPolicy.isLogoRetryDue(row, now + 365 * DAY))
    }

    /** An Android label that isn't IGDB's name still finds the game through the Google Play link IGDB keeps for it. */
    @Test
    fun anAndroidLabelThatIsNotIgdbsNameMatchesThroughItsGooglePlayLink() = runBlocking {
        serveHonkaiStarRailOnIgdb()
        http.routes.add(0, Route({ it.endsWith("/api/igdb/search") }) {
            """{"data":[
                {"id":5,"name":"Star Rail Express","platforms_expanded":[{"url":"https://www.igdb.com/platforms/win"}]},
                {"id":178282,"name":"Honkai: Star Rail","platforms_expanded":[{"url":"https://www.igdb.com/platforms/android"}]}]}""".toByteArray()
        })
        source.games = listOf(DiscoveredGame(HSR, "Star Rail", "com.HoYoverse.hkrpgoversea", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start()

        val metadata = awaitMetadata(repo, HSR)

        assertEquals("igdb", metadata.source)
        assertEquals("178282", db.metadataDao().match(HSR)!!.providerId)
        assertTrue(size(metadata.logoUri).width > 0)
    }

    @Test
    fun anotherAppWithTheSameLabelIsNotMatchedByPackage() = runBlocking {
        serveHonkaiStarRailOnIgdb()
        http.routes.add(0, Route({ it.endsWith("/api/igdb/search") }) {
            """{"data":[{"id":178282,"name":"Honkai: Star Rail","platforms_expanded":[{"url":"https://www.igdb.com/platforms/android"}]}]}""".toByteArray()
        })
        source.games = listOf(DiscoveredGame("android:com.fan.starrail", "Star Rail", "com.fan.starrail", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start(localArt = { icon() })

        val metadata = awaitMetadata(repo, "android:com.fan.starrail")

        assertEquals("local", metadata.source)
        assertEquals("none", db.metadataDao().match("android:com.fan.starrail")!!.provider)
    }

    /** IGDB without a logo but linked to a Steam app: Steam's logo for that app is used. */
    @Test
    fun anIgdbGameLinkedToSteamGetsSteamsLogo() = runBlocking {
        http.routes += Route({ "storesearch" in it }) { """{"total":0,"items":[]}""".toByteArray() }
        http.routes += Route({ it.endsWith("/api/igdb/search") }) { """{"data":[{"id":26855,"name":"Dead Cells"}]}""".toByteArray() }
        http.routes += Route({ it.endsWith("/api/igdb/game/26855") }) {
            """{"data":{"id":26855,"name":"Dead Cells","cover_expanded":{"image_id":"dc"},
                "websites_expanded":[{"url":"https://store.steampowered.com/app/588650","type":13}]}}""".toByteArray()
        }
        http.routes += Route({ "t_cover_big_2x/" in it }) { jpeg(600, 800) }
        http.routes += Route({ it.endsWith("steam/apps/588650/logo.png") }) { png(640, 360) }
        source.games = listOf(DiscoveredGame("android:com.playdigious.deadcells.mobile", "Dead Cells", "com.playdigious.deadcells.mobile", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start()

        val metadata = awaitMetadata(repo, "android:com.playdigious.deadcells.mobile")

        assertEquals("igdb", metadata.source)
        assertEquals(Size(640, 360), size(metadata.logoUri))
    }

    /**
     * Regression (user, 2026-12-05): BALL x PIT had no logo. Steam's store APIs never name its hashed logo folder; Steam's
     * app info does, read through api.steamcmd.net (D-6) once the store's own candidates fail.
     */
    @Test
    fun ballXPitGetsItsHashedLogoFromSteamsAppInfo() = runBlocking {
        serveBallXPit { fixture("steamcmd-2062430.json") }
        source.games = listOf(ballXPit())
        val (_, repo) = start()

        val metadata = awaitMetadata(repo, BXP)

        assertEquals("steam", metadata.source)
        assertEquals(Size(600, 900), size(metadata.coverUri))
        assertEquals(Size(640, 360), size(metadata.logoUri))
        val unhashed = http.requested.indexOfFirst { it.endsWith("steam/apps/2062430/logo.png") }
        val appInfo = http.requested.indexOf("https://api.steamcmd.net/v1/info/2062430")
        val hashed = http.requested.indexOfFirst { it.endsWith("$BXP_LOGO_DIR/logo_2x.png") }
        // the app info's current logo before the unhashed first upload (Hades II's says Early Access), which isn't needed then
        assertTrue("the app info's, before the unhashed: $unhashed $appInfo $hashed", appInfo in 0 until hashed && unhashed == -1)
        assertEquals("asked once", 1, http.requested.count { SteamAppInfo.HOST in it })
        assertFalse("no IGDB gap fill needed", http.requested.any { "/api/igdb/" in it })
    }

    /** The mirror being down costs nothing: the game keeps Steam's art, and the logo retry picks the logo up later. */
    @Test
    fun steamAppInfoBeingDownIsSilentAndTheLogoRetryPicksTheLogoUpLater() = runBlocking {
        var appInfoUp = false
        serveBallXPit {
            if (!appInfoUp) throw HttpStatusException("https://api.steamcmd.net/v1/info/2062430", 503)
            fixture("steamcmd-2062430.json")
        }
        source.games = listOf(ballXPit())
        val (_, repo) = start()

        val first = awaitMetadata(repo, BXP)
        assertNull(first.logoUri)
        assertEquals(Size(600, 900), size(first.coverUri))
        assertEquals(MetadataStatus.OK, db.metadataDao().get(BXP)!!.status)
        assertFalse(repo.lastFailure.value.orEmpty().contains("steamcmd"))

        appInfoUp = true
        now += DAY
        val before = http.requested.size
        repo.requestIngest(listOf(BXP))
        val found = withTimeout(10_000) { repo.all.first { it[BXP]?.logoUri != null } }.getValue(BXP)

        assertEquals(Size(640, 360), size(found.logoUri))
        assertEquals(first.coverUri, found.coverUri)
        val looked = http.requested.drop(before)
        assertTrue("only logos were downloaded: $looked", looked.filter(::isImage).all { "logo" in it })
    }

    /** A "logo" with no clear background would draw a grey box over the art: it's skipped and the name shows instead. */
    @Test
    fun aLogoWithoutAClearBackgroundIsNotUsed() = runBlocking {
        http.routes += Route({ it.endsWith("/logo.png") }) { encode(gradient(640, 360), Bitmap.CompressFormat.PNG) }
        serveSteamPersona()
        source.games = listOf(gameNativeSteam())
        val (_, repo) = start()

        val metadata = awaitMetadata(repo, P5R)

        assertTrue("Steam's logo was fetched", http.requested.any { it.endsWith("/logo.png") })
        assertEquals(Size(600, 900), size(metadata.coverUri))
        assertNull(metadata.logoUri)
    }

    /**
     * Regression (user, 2026-12-07): Forza Horizon 6 got SteamGridDB's most voted grid, a fan-made Nintendo DS case, and
     * tiles came with Steam templates around them. The official cover comes first and the tile is cut from it; SteamGridDB's
     * grids and squares aren't fetched while there is one.
     */
    @Test
    fun theOfficialCoverWinsOverCommunityGridsAndTheTileIsSteamGridDbsSquare() = runBlocking {
        http.routes += Route({ "storesearch" in it }) { """{"total":0,"items":[]}""".toByteArray() }
        http.routes += Route({ it.endsWith("/api/igdb/search") }) { """{"data":[{"id":7,"name":"Track Racer"}]}""".toByteArray() }
        http.routes += Route({ it.endsWith("/api/igdb/game/7") }) {
            """{"data":{"id":7,"name":"Track Racer","cover_expanded":{"image_id":"racer"}}}""".toByteArray()
        }
        http.routes += Route({ "t_cover_big_2x/" in it }) { jpeg(600, 800) }
        http.routes += Route({ "search/autocomplete" in it }) { """{"success":true,"data":[{"id":41,"name":"Track Racer"}]}""".toByteArray() }
        http.routes += Route({ "grids/game/41" in it && "600x900" in it }) { sgdbImages("case.jpg", "image/jpeg") }
        http.routes += Route({ "grids/game/41" in it }) { sgdbImages("template.jpg", "image/jpeg") }
        http.routes += Route({ it.endsWith("/case.jpg") || it.endsWith("/template.jpg") }) { jpeg(600, 900) }
        source.games = listOf(DiscoveredGame("android:track.racer", "Track Racer", "track.racer", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start(sgdbKey = "0123456789abcdef0123456789abcdef")

        val metadata = awaitMetadata(repo, "android:track.racer")

        assertTrue("IGDB's cover", http.requested.any { "t_cover_big_2x/racer" in it })
        assertFalse("not the fan-made case", http.requested.any { it.endsWith("/case.jpg") })
        // the tile is SteamGridDB's square whole, as Selene's (user, 2026-12-07)
        assertTrue("SteamGridDB's square for the tile", http.requested.any { it.endsWith("/template.jpg") })
        assertEquals(Size(512, 512), size(metadata.squareUri))
    }

    /** Regression (user, 2026-12-07): Hades II's logo still said Early Access, Steam's unhashed first upload. */
    @Test
    fun steamsCurrentHashedLogoComesBeforeItsUnhashedFirstOne() {
        assertTrue(SteamStore.isUnhashedAsset("https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1145350/logo.png?t=1", 1145350))
        assertFalse(SteamStore.isUnhashedAsset("https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1145350/4c811a41/logo.png", 1145350))
        assertTrue(SteamGridDb.isCommunityArt("https://cdn2.steamgriddb.com/grid/x.png"))
    }

    @Test
    fun steamGridDbFillsWhatSteamAndIgdbLack() = runBlocking {
        http.routes += Route({ "storesearch" in it }) { """{"total":0,"items":[]}""".toByteArray() }
        http.routes += Route({ it.endsWith("/api/igdb/search") }) { """{"data":[{"id":5,"name":"Some Other Game"}]}""".toByteArray() }
        http.routes += Route({ "search/autocomplete" in it }) { """{"success":true,"data":[{"id":42,"name":"Indie Gem"}]}""".toByteArray() }
        http.routes += Route({ "grids/game/42" in it && "600x900" in it }) { sgdbImages("grid.jpg", "image/jpeg") }
        http.routes += Route({ "grids/game/42" in it }) { sgdbImages("square.jpg", "image/jpeg") }
        http.routes += Route({ "heroes/game/42" in it }) { sgdbImages("hero.jpg", "image/jpeg") }
        http.routes += Route({ "logos/game/42" in it }) { sgdbImages("logo.png", "image/png") }
        http.routes += Route({ it.endsWith("/grid.jpg") }) { jpeg(600, 900) }
        http.routes += Route({ it.endsWith("/square.jpg") }) { jpeg(512, 512) }
        http.routes += Route({ it.endsWith("/hero.jpg") }) { jpeg(1920, 620) }
        http.routes += Route({ it.endsWith("/logo.png") }) { png(800, 300) }
        source.games = listOf(DiscoveredGame("android:indie.gem", "Indie Gem", "indie.gem", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start(sgdbKey = "0123456789abcdef0123456789abcdef")

        val metadata = awaitMetadata(repo, "android:indie.gem")

        assertEquals("steamgriddb", metadata.source)
        assertEquals(Size(600, 900), size(metadata.coverUri))
        assertTrue("a logo was written", size(metadata.logoUri).width > 0)
        val order = listOf("storesearch", "/api/igdb/search", "search/autocomplete").map { key -> http.requested.indexOfFirst { key in it } }
        assertTrue("Steam, then IGDB, then SteamGridDB: $order", order[0] in 0 until order[1] && order[1] < order[2])
        assertEquals("steamgriddb", db.metadataDao().match("android:indie.gem")!!.provider)
    }

    /**
     * Reddit: Next art "gets stuck and doesn't query the next available visual". It went through SteamGridDB's three best
     * only and then round again, and every picture after the first had the same file URI, so the screen kept the old one.
     */
    @Test
    fun nextArtGoesThroughEverySteamGridDbPictureAndEachShowsAtOnce() = runBlocking {
        val id = serveIndieGemSquares(5)
        val (_, repo) = start(sgdbKey = "0123456789abcdef0123456789abcdef")
        var shown = awaitMetadata(repo, id).squareUri

        val fetched = mutableListOf<String>()
        repeat(4) {
            http.requested.clear()
            assertTrue(repo.nextProviderArt(id, ArtKind.TILE))
            fetched += http.requested.filter { it.startsWith(SQUARE_CDN) }.map { it.removePrefix(SQUARE_CDN) }
            val previous = shown
            shown = withTimeout(5_000) { repo.all.first { it[id]?.squareUri != previous } }.getValue(id).squareUri
        }
        assertEquals(listOf("square1.jpg", "square2.jpg", "square3.jpg", "square4.jpg"), fetched)
    }

    @Test
    fun twoQuickNextArtPressesShowTwoPictures() = runBlocking {
        val id = serveIndieGemSquares(4)
        val (_, repo) = start(sgdbKey = "0123456789abcdef0123456789abcdef")
        awaitMetadata(repo, id)
        http.wait = { url -> if (url.startsWith(SQUARE_CDN)) delay(100) }
        http.requested.clear()

        val presses = List(2) { async(Dispatchers.Default) { repo.nextProviderArt(id, ArtKind.TILE) } }
        assertEquals(listOf(true, true), presses.awaitAll())
        assertEquals(listOf("square1.jpg", "square2.jpg"), http.requested.filter { it.startsWith(SQUARE_CDN) }.map { it.removePrefix(SQUARE_CDN) })
    }

    @Test
    fun aSteamGridDbPictureThatFailsIsPassedOverByNextArt() = runBlocking {
        val id = serveIndieGemSquares(3)
        http.routes.add(0, Route({ it == SQUARE_CDN + "square2.jpg" }) { throw HttpStatusException(SQUARE_CDN + "square2.jpg", 500) })
        val (_, repo) = start(sgdbKey = "0123456789abcdef0123456789abcdef")
        awaitMetadata(repo, id)

        assertTrue(repo.nextProviderArt(id, ArtKind.TILE))
        http.requested.clear()
        assertTrue("the next one after the broken one", repo.nextProviderArt(id, ArtKind.TILE))
        assertEquals(listOf("square2.jpg", "square0.jpg"), http.requested.filter { it.startsWith(SQUARE_CDN) }.map { it.removePrefix(SQUARE_CDN) })
    }

    /**
     * Reddit (2.0.0, Metadata source > Next square art): when the square picked couldn't be used, the tile showed the one
     * after it, and the next press picked that one again: nothing changed.
     */
    @Test
    fun nextSquareArtGoesOnFromTheSquareShownWhenThePickedOneFailed() = runBlocking {
        val id = serveIndieGemSquares(3)
        http.routes.add(0, Route({ it == SQUARE_CDN + "square1.jpg" }) { throw HttpNotFoundException(SQUARE_CDN + "square1.jpg", 404) })
        val (_, repo) = start(sgdbKey = "0123456789abcdef0123456789abcdef")
        awaitMetadata(repo, id)

        val tiles = mutableListOf<String>()
        repeat(2) {
            val before = now
            now += DAY
            http.requested.clear()
            repo.nextSquareArt(id)
            awaitFetchedAfter(repo, id, before)
            tiles += http.requested.filter { it.startsWith(SQUARE_CDN) }.map { it.removePrefix(SQUARE_CDN) }.last()
        }
        assertEquals(listOf("square2.jpg", "square0.jpg"), tiles)
    }

    /**
     * The game-info relay (RAWG) gives text, a background and screenshots but no cover or logo: those come from
     * SteamGridDB through the artwork server, and the relay is asked at the build's address with Lumen's header only.
     */
    @Test
    fun aRelayGameWithoutCoverOrLogoGetsThemFromTheArtworkServer() = runBlocking {
        val relay = "https://lumen-game-info.me.workers.dev"
        http.routes += Route({ it == "$relay/api/igdb/search" }) {
            """{"data":[{"id":326243,"name":"Indie Gem","platforms_expanded":[{"slug":"android"}]}]}""".toByteArray()
        }
        http.routes += Route({ it == "$relay/api/igdb/game/326243" }) {
            """{"data":{"id":326243,"name":"Indie Gem","summary":"A small gem.",
              "artworks_expanded":[{"url":"https://media.rawg.io/media/resize/1920/-/games/a/bg.jpg","artwork_type":2}],
              "screenshots_expanded":[{"url":"https://media.rawg.io/media/resize/1920/-/screenshots/b/s1.jpg","width":1920,"height":1080}]}}""".toByteArray()
        }
        http.routes += Route({ it.endsWith("/bg.jpg") }) { jpeg(1920, 1080) }
        http.routes += Route({ it.endsWith("/s1.jpg") }) { jpeg(1280, 720) }
        serveIndieGemOnSteamGridDb(PROXY_API)
        source.games = listOf(DiscoveredGame("android:indie.gem", "Indie Gem", "indie.gem", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start(artServerDefault = "https://lumen-art.me.workers.dev", gameInfoServer = relay)

        val metadata = awaitMetadata(repo, "android:indie.gem")

        assertEquals("igdb", metadata.source)
        assertEquals("A small gem.", metadata.description)
        assertEquals(Size(600, 900), size(metadata.coverUri))
        assertEquals(Size(1920, 1080), size(metadata.heroUri))
        assertTrue("a logo was written", size(metadata.logoUri).width > 0)
        assertEquals(1, metadata.screenshotUris.size)
        assertTrue(http.requested.any { it.startsWith(PROXY_API + "logos/game/42") })
        val relayed = http.requested.filter { it.startsWith(relay) }
        assertTrue(relayed.isNotEmpty() && relayed.all { http.headersOf[it]?.get("X-Lumen-Client") == "1" && "Authorization" !in http.headersOf[it].orEmpty() })
        assertEquals(326243L, db.metadataDao().match("android:indie.gem")!!.igdbId)
    }

    @Test
    fun withoutAGameInfoRelayNoGameInfoIsAsked() = runBlocking {
        serveIndieGemOnSteamGridDb(PROXY_API)
        source.games = listOf(DiscoveredGame("android:indie.gem", "Indie Gem", "indie.gem", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start(artServerDefault = "https://lumen-art.me.workers.dev", gameInfoServer = null)

        assertEquals("steamgriddb", awaitMetadata(repo, "android:indie.gem").source)
        assertFalse(http.requested.any { "/api/igdb/" in it })
    }

    /** D-6: with an artwork server and no personal key, SteamGridDB's art comes through the server with no key sent. */
    @Test
    fun withoutAKeyTheArtworkServerFillsWhatSteamAndIgdbLack() = runBlocking {
        serveIndieGemOnSteamGridDb(PROXY_API)
        source.games = listOf(DiscoveredGame("android:indie.gem", "Indie Gem", "indie.gem", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start(artServer = "https://lumen-art.me.workers.dev/")

        val metadata = awaitMetadata(repo, "android:indie.gem")

        assertEquals("steamgriddb", metadata.source)
        assertEquals(Size(600, 900), size(metadata.coverUri))
        assertTrue("a logo was written", size(metadata.logoUri).width > 0)
        val proxied = http.requested.filter { it.startsWith(PROXY_API) }
        assertTrue(proxied.any { "search/autocomplete/Indie%20Gem" in it } && proxied.any { "logos/game/42" in it })
        assertFalse("SteamGridDB itself is never asked", http.requested.any { SteamGridDb.API_HOST in it })
        assertTrue("no key leaves the device", proxied.all { http.headersOf[it] == mapOf("X-Lumen-Client" to "1") })
    }

    @Test
    fun theBuildsArtworkServerIsUsedWhenTheUserSetNone() = runBlocking {
        serveIndieGemOnSteamGridDb(PROXY_API)
        source.games = listOf(DiscoveredGame("android:indie.gem", "Indie Gem", "indie.gem", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start(artServerDefault = "https://lumen-art.me.workers.dev")

        assertEquals("steamgriddb", awaitMetadata(repo, "android:indie.gem").source)
        assertTrue(http.requested.any { it.startsWith(PROXY_API) })
    }

    @Test
    fun aPersonalKeyWinsOverTheArtworkServer() = runBlocking {
        serveIndieGemOnSteamGridDb(SteamGridDb.API)
        source.games = listOf(DiscoveredGame("android:indie.gem", "Indie Gem", "indie.gem", null, GameSource.ANDROID_NATIVE))
        val key = "0123456789abcdef0123456789abcdef"
        val (_, repo) = start(sgdbKey = key, artServer = "https://lumen-art.me.workers.dev")

        assertEquals("steamgriddb", awaitMetadata(repo, "android:indie.gem").source)
        assertFalse(http.requested.any { "workers.dev" in it })
        val search = http.requested.first { "search/autocomplete" in it }
        assertEquals(mapOf("Authorization" to "Bearer $key"), http.headersOf[search])
    }

    @Test
    fun withNeitherAKeyNorAnArtworkServerSteamGridDbIsNotAsked() = runBlocking {
        serveIndieGemOnSteamGridDb(SteamGridDb.API)
        source.games = listOf(DiscoveredGame("android:indie.gem", "Indie Gem", "indie.gem", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start(localArt = { icon() })

        assertEquals("local", awaitMetadata(repo, "android:indie.gem").source)
        assertFalse(http.requested.any { "search/autocomplete" in it })
    }

    @Test
    fun androidGameWithoutSteamMatchGetsArtFromItsIcon() = runBlocking {
        http.routes += Route({ "storesearch" in it }) { """{"total":0,"items":[]}""".toByteArray() }
        source.games = listOf(
            DiscoveredGame("android:com.example.game", "Example Game", "com.example.game", null, GameSource.ANDROID_NATIVE),
        )
        val (_, repo) = start(localArt = { LocalArt(solid(256, 256, Color.rgb(30, 160, 90)), isCover = false) })

        val metadata = awaitMetadata(repo, "android:com.example.game")

        assertEquals("local", metadata.source)
        assertTrue("IGDB was asked after Steam", http.requested.any { it.endsWith("/api/igdb/search") })
        assertEquals(Size(600, 900), size(metadata.coverUri))
        assertEquals(Size(512, 512), size(metadata.squareUri))
        assertEquals(Size(1920, 1080), size(metadata.heroUri))
        assertNull(metadata.logoUri)
        assertNull(metadata.description)
        val match = db.metadataDao().match("android:com.example.game")!!
        assertEquals("none", match.provider)
    }

    @Test
    fun moonlightDesktopKeepsItsBoxArtAndIsNeverMatchedToAGameOfThatName() = runBlocking {
        http.routes += Route({ "storesearch" in it }) { """{"total":0,"items":[]}""".toByteArray() }
        http.routes += Route({ it.endsWith("/api/igdb/search") }) { """{"data":[{"id":9,"name":"Desktop"}]}""".toByteArray() }
        val desktop = "moonlight:host:1"
        source.games = listOf(DiscoveredGame(desktop, "Desktop", "com.limelight", null, GameSource.MOONLIGHT))
        // a store match stored by an older build is dropped
        db.metadataDao().upsertMatch(
            dev.odinportal.lumen.core.db.MetadataMatchEntity(desktop, MetadataProviders.IGDB, "9", "Desktop", manual = false, updatedAt = 1, igdbId = 9),
        )
        // A previously fetched metadata row is still recognized.
        db.metadataDao().upsert(
            MetadataMapping.statusRow(desktop, MetadataStatus.OK, 0, now).copy(source = MetadataProviders.IGDB),
        )
        val (_, repo) = start(localArt = { LocalArt(noise(300, 450), isCover = true) })

        val metadata = withTimeout(30_000) { repo.all.first { it[desktop]?.source == MetadataProviders.LOCAL } }.getValue(desktop)

        assertNull(metadata.description)
        assertEquals("none", db.metadataDao().match(desktop)!!.provider)
        assertFalse(http.requested.any { "storesearch" in it || "/api/igdb/" in it })
    }

    @Test
    fun gameWithoutMatchOrLocalArtIsRecordedAsNotFound() = runBlocking {
        http.routes += Route({ "storesearch" in it }) { """{"total":0,"items":[]}""".toByteArray() }
        source.games = listOf(DiscoveredGame("droiddeck:EPIC:0100", "Some Unlisted Game", "com.droiddeck.launcher", null, GameSource.DROIDDECK))
        val (_, repo) = start()

        val row = withTimeout(10_000) {
            var found = db.metadataDao().get("droiddeck:EPIC:0100")
            while (found == null) {
                kotlinx.coroutines.delay(20)
                found = db.metadataDao().get("droiddeck:EPIC:0100")
            }
            found
        }

        assertEquals(MetadataStatus.NOT_FOUND, row.status)
        assertFalse(repo.all.value.containsKey("droiddeck:EPIC:0100"))
    }

    @Test
    fun titleMatchIsUsedForGamesWithoutAppId() = runBlocking {
        serveSteamPersona()
        http.routes += Route({ "storesearch" in it }) { fixture("storesearch-persona-5-royal.json") }
        source.games = listOf(DiscoveredGame("moonlight:host:7", "Persona 5 Royal", "com.limelight", null, GameSource.MOONLIGHT))
        val (_, repo) = start()

        val metadata = awaitMetadata(repo, "moonlight:host:7")

        assertEquals("steam", metadata.source)
        assertEquals("1687950", db.metadataDao().match("moonlight:host:7")!!.providerId)
    }

    @Test
    fun manualMatchWinsOverTheSearch() = runBlocking {
        serveSteamPersona()
        http.routes += Route({ "storesearch" in it }) { """{"total":0,"items":[]}""".toByteArray() }
        source.games = listOf(DiscoveredGame("moonlight:host:9", "P5R (streamed)", "com.limelight", null, GameSource.MOONLIGHT))
        val (_, repo) = start()
        withTimeout(10_000) { while (db.metadataDao().get("moonlight:host:9") == null) kotlinx.coroutines.delay(20) }

        repo.setManualMatch("moonlight:host:9", 1687950)

        val metadata = awaitMetadata(repo, "moonlight:host:9")
        assertEquals("ATLUS", metadata.developer)
        assertTrue(db.metadataDao().match("moonlight:host:9")!!.manual)
    }

    @Test
    fun pausedIngestWaitsUntilResumed() = runBlocking {
        serveSteamPersona()
        val (library, repo) = start()
        repo.setPaused(true, IngestPolicy.PAUSE_GAME_RUNNING)
        source.games = listOf(gameNativeSteam())
        library.refresh()

        kotlinx.coroutines.delay(500)
        assertTrue(repo.ingestState.value is IngestState.Paused)
        assertTrue(http.requested.isEmpty())

        repo.setPaused(false)
        awaitMetadata(repo, P5R)
        assertTrue(http.requested.isNotEmpty())
    }

    @Test
    fun discordArtworkLookupCanRunWhileGameIngestIsPaused() = runBlocking {
        serveSteamPersona()
        source.games = listOf(gameNativeSteam())
        val (_, repo) = start()
        awaitMetadata(repo, P5R)
        repo.setPaused(true, IngestPolicy.PAUSE_GAME_RUNNING)

        val artworkUrl = withTimeout(10_000) { repo.discordArtworkUrl(P5R) }

        assertTrue(artworkUrl?.startsWith("https://") == true)
    }

    @Test
    fun storageCapEvictsTheLeastRecentlyPlayedGame() = runBlocking {
        http.routes += Route({ "storesearch" in it }) { """{"total":0,"items":[]}""".toByteArray() }
        source.games = listOf(
            DiscoveredGame("android:a", "A", "a", null, GameSource.ANDROID_NATIVE),
        )
        val icon = { LocalArt(noise(256, 256), isCover = false) }
        val (library, repo) = start(localArt = { icon() }, cap = 1)
        awaitMetadata(repo, "android:a")
        db.sessionDao().insert(dev.odinportal.lumen.core.db.SessionEntity(0, "android:a", "a", 1_000, 2_000, "ANDROID_NATIVE", null))

        source.games = listOf(
            DiscoveredGame("android:a", "A", "a", null, GameSource.ANDROID_NATIVE),
            DiscoveredGame("android:b", "B", "b", null, GameSource.ANDROID_NATIVE),
        )
        library.refresh()
        awaitMetadata(repo, "android:b")

        val a = db.metadataDao().get("android:a")!!
        assertTrue(a.artEvicted)
        assertNull(a.coverUri)
        assertFalse(File(artRoot, "android%3Aa").exists())
        assertTrue(File(artRoot, "android%3Ab").exists())
    }

    @Test
    fun withoutConsentNoProviderIsAsked() = runBlocking {
        downloads.value = null
        serveSteamPersona()
        source.games = listOf(gameNativeSteam())
        val (_, repo) = start()
        repo.requestIngest(listOf(P5R))
        repo.requestIngest(listOf(P5R), force = true)
        downloads.value = MediaDownloads(consent = MediaConsent.UNASKED)
        repo.requestIngest(listOf(P5R), force = true)
        downloads.value = MediaDownloads(consent = MediaConsent.NOT_NOW)
        repo.requestIngest(listOf(P5R), force = true)

        kotlinx.coroutines.delay(500)
        assertTrue(http.requested.isEmpty())
        assertNull(db.metadataDao().get(P5R))
        assertEquals(IngestState.Idle, repo.ingestState.value)

        downloads.value = MediaDownloads(consent = MediaConsent.ALLOWED)
        awaitMetadata(repo, P5R)
        assertTrue(http.requested.isNotEmpty())
    }

    @Test
    fun withInstalledGamesOnlyAGameThatIsNotInstalledGetsNothingUntilTheSwitchIsOff() = runBlocking {
        downloads.value = MediaDownloads(consent = MediaConsent.ALLOWED, installedOnly = true)
        serveSteamPersona()
        source.games = listOf(gameNativeSteam().copy(installState = InstallState.NOT_INSTALLED))
        val (_, repo) = start()
        repo.requestIngest(listOf(P5R))

        kotlinx.coroutines.delay(500)
        assertTrue(http.requested.isEmpty())
        assertNull(db.metadataDao().get(P5R))

        downloads.value = MediaDownloads(consent = MediaConsent.ALLOWED, installedOnly = false)
        awaitMetadata(repo, P5R)
        assertTrue(http.requested.isNotEmpty())
    }

    @Test
    fun withInstalledGamesOnlyAnInstalledGameStillGetsItsMedia() = runBlocking {
        downloads.value = MediaDownloads(consent = MediaConsent.ALLOWED, installedOnly = true)
        serveSteamPersona()
        source.games = listOf(gameNativeSteam())
        val (_, repo) = start()

        assertEquals("ATLUS", awaitMetadata(repo, P5R).developer)
    }

    @Test
    fun withGameArtOffNoImageIsDownloadedUntilArtIsTurnedOn() = runBlocking {
        downloads.value = MediaDownloads(consent = MediaConsent.ALLOWED, gameArt = false)
        serveSteamPersona()
        source.games = listOf(gameNativeSteam())
        val (_, repo) = start()

        val metadata = awaitMetadata(repo, P5R)

        assertEquals("ATLUS", metadata.developer)
        assertNull(metadata.coverUri)
        assertNull(metadata.heroUri)
        assertNull(metadata.logoUri)
        assertTrue(metadata.screenshotUris.isEmpty())
        assertFalse(http.requested.any(::isImage))
        assertFalse("no art lookup either", http.requested.any { SteamAppInfo.HOST in it })
        assertEquals(IngestPolicy.ART_PENDING_FETCHED_AT, db.metadataDao().get(P5R)!!.fetchedAtMillis)

        downloads.value = MediaDownloads(consent = MediaConsent.ALLOWED, gameArt = true)
        val withArt = withTimeout(30_000) { repo.all.first { it[P5R]?.coverUri != null } }.getValue(P5R)
        assertEquals(Size(600, 900), size(withArt.coverUri))
        assertTrue(http.requested.any(::isImage))
    }

    @Test
    fun progressCountsOnlyGamesWithWorkToDo() = runBlocking {
        http.routes += Route({ "storesearch" in it }) { """{"total":0,"items":[]}""".toByteArray() }
        source.games = listOf(
            DiscoveredGame("android:a", "Alpha", "a", null, GameSource.ANDROID_NATIVE),
            DiscoveredGame("android:b", "Beta", "b", null, GameSource.ANDROID_NATIVE),
        )
        downloads.value = null
        val (_, repo) = start(localArt = { icon() })
        val states = Collections.synchronizedList(mutableListOf<IngestState>())
        val watcher = scope.launch(Dispatchers.Unconfined) { repo.ingestState.collect { states += it } }

        downloads.value = MediaDownloads(consent = MediaConsent.ALLOWED)
        awaitMetadata(repo, "android:a")
        awaitMetadata(repo, "android:b")
        // wait on the watcher's own record: the flow can turn Idle (and wake a first {}) before the watcher has stored it
        withTimeout(10_000) {
            while (states.none { it is IngestState.Running } || states.last() != IngestState.Idle) kotlinx.coroutines.delay(10)
        }

        val running = states.filterIsInstance<IngestState.Running>()
        assertEquals(states.toString(), listOf(0 to 2, 1 to 2), running.map { it.done to it.total })
        assertEquals(listOf("Alpha", "Beta"), running.map { it.currentTitle })
        assertEquals(IngestState.Idle, states.last())

        states.clear()
        repo.requestIngest(listOf("android:a", "android:b"))
        kotlinx.coroutines.delay(500)
        watcher.cancel()
        assertTrue("games with current metadata are not counted", states.none { it is IngestState.Running })
    }

    /**
     * Pause downloads (Settings > Downloads) holds the queue at once: the game in flight waits before its next request,
     * nothing new starts, and the state says how far the pass got. Resume carries on with the same game and the rest;
     * nothing half-fetched is recorded as done or as a failure.
     */
    @Test
    fun pauseHoldsTheQueueAndResumeCarriesOn() = runBlocking {
        http.routes += Route({ "storesearch" in it }) { """{"total":0,"items":[]}""".toByteArray() }
        source.games = listOf(
            DiscoveredGame("android:a", "Alpha", "a", null, GameSource.ANDROID_NATIVE),
            DiscoveredGame("android:b", "Beta", "b", null, GameSource.ANDROID_NATIVE),
        )
        downloads.value = null
        // the first request pauses downloads, as the player would mid-pass
        http.gate = { downloads.value = downloads.value?.copy(paused = true) }
        val (_, repo) = start(localArt = { icon() })
        downloads.value = MediaDownloads(consent = MediaConsent.ALLOWED)

        val paused = withTimeout(10_000) { repo.ingestState.first { it is IngestState.Paused } } as IngestState.Paused
        http.gate = {}
        assertEquals(IngestPolicy.PAUSE_USER, paused.reason)
        assertEquals(2, paused.total)
        kotlinx.coroutines.delay(500)
        val asked = http.requested.toList()
        assertEquals("the game in flight waits at its next request", 1, asked.size)
        assertTrue(repo.ingestState.value is IngestState.Paused)
        assertNull("nothing half-fetched is written", db.metadataDao().get("android:a"))
        assertNull(db.metadataDao().get("android:b"))
        assertEquals(setOf("android:a", "android:b"), repo.artPending.value)

        downloads.value = downloads.value?.copy(paused = false)
        awaitMetadata(repo, "android:a")
        awaitMetadata(repo, "android:b")
        withTimeout(10_000) { repo.ingestState.first { it == IngestState.Idle } }
        assertEquals(MetadataStatus.OK, db.metadataDao().get("android:a")!!.status)
        assertNull(repo.lastFailure.value)
        assertTrue(repo.artPending.value.isEmpty())
    }

    /** Started paused (the choice survives a restart): nothing is asked for until Resume. */
    @Test
    fun aStoredPauseFetchesNothingUntilResumed() = runBlocking {
        serveSteamPersona()
        downloads.value = MediaDownloads(consent = MediaConsent.ALLOWED, paused = true)
        source.games = listOf(gameNativeSteam())
        val (library, repo) = start()
        library.refresh()
        repo.requestIngest(listOf(P5R))

        kotlinx.coroutines.delay(500)
        assertTrue(http.requested.isEmpty())
        assertEquals(IngestPolicy.PAUSE_USER, (repo.ingestState.value as IngestState.Paused).reason)

        downloads.value = downloads.value?.copy(paused = false)
        awaitMetadata(repo, P5R)
        assertTrue(http.requested.isNotEmpty())
    }

    @Test
    fun clearedArtComesBackOnlyWithGameArtOn() = runBlocking {
        serveSteamPersona()
        source.games = listOf(gameNativeSteam())
        val (_, repo) = start()
        awaitMetadata(repo, P5R)
        assertTrue(repo.artBytesOnDisk() > 0)

        downloads.value = MediaDownloads(consent = MediaConsent.ALLOWED, gameArt = false)
        repo.clearArt()
        val requests = http.requested.size

        assertEquals(0L, repo.artBytesOnDisk())
        val cleared = withTimeout(10_000) { repo.all.first { it[P5R]?.coverUri == null } }.getValue(P5R)
        assertEquals("ATLUS", cleared.developer)
        kotlinx.coroutines.delay(300)
        assertEquals("nothing is fetched with art off", requests, http.requested.size)

        downloads.value = MediaDownloads(consent = MediaConsent.ALLOWED, gameArt = true)
        withTimeout(30_000) { repo.all.first { it[P5R]?.coverUri != null } }
        assertTrue(repo.artBytesOnDisk() > 0)
    }

    @Test
    fun presentArtFilesAreLeftAlone() = runBlocking {
        serveSteamPersona()
        source.games = listOf(gameNativeSteam())
        val (_, repo) = start()
        awaitMetadata(repo, P5R)
        withTimeout(10_000) { repo.ingestState.first { it == IngestState.Idle } }
        val before = db.metadataDao().get(P5R)
        val requests = http.requested.size

        assertEquals(emptyList<String>(), repo.recoverMissingArt())

        assertEquals(before, db.metadataDao().get(P5R))
        kotlinx.coroutines.delay(300)
        assertEquals("nothing is fetched again", requests, http.requested.size)
    }

    @Test
    fun missingArtFilesFallBackToTheSourceArtAndAreFetchedAgain() = runBlocking {
        serveSteamPersona()
        val sourceCover = "content://app.gamenative/covers/1687950"
        source.games = listOf(gameNativeSteam().copy(artwork = GameArtwork(coverUri = sourceCover)))
        val (library, repo) = start()
        val first = awaitMetadata(repo, P5R)
        withTimeout(10_000) { library.games.first { it.singleOrNull()?.artwork?.coverUri == first.coverUri } }
        withTimeout(10_000) { repo.ingestState.first { it == IngestState.Idle } }

        // App data restored without files/art; ingest held back so the fallback can be seen before the refetch.
        repo.setPaused(true, "test")
        artRoot.listFiles()!!.forEach { it.deleteRecursively() }
        now += 60_000

        assertEquals(listOf(P5R), repo.recoverMissingArt())

        val fallback = withTimeout(10_000) { library.games.first { it.singleOrNull()?.artwork?.coverUri == sourceCover } }.single()
        assertNull("no dead file is handed to the UI", fallback.artwork.logoUri)
        assertNull(fallback.artwork.heroUri)
        assertEquals(IngestPolicy.ART_PENDING_FETCHED_AT, db.metadataDao().get(P5R)!!.fetchedAtMillis)
        assertEquals("ATLUS", db.metadataDao().get(P5R)!!.developer)

        repo.setPaused(false)
        val again = withTimeout(30_000) { repo.all.first { it[P5R]?.coverUri.let { uri -> uri != null && uri != first.coverUri } } }.getValue(P5R)
        assertEquals(Size(600, 900), size(again.coverUri))
        assertEquals(Size(640, 360), size(again.logoUri))
        val entry = withTimeout(10_000) { library.games.first { it.singleOrNull()?.artwork?.coverUri == again.coverUri } }.single()
        assertEquals(again.logoUri, entry.artwork.logoUri)
        assertEquals(emptyList<String>(), repo.recoverMissingArt())
    }

    // fallback.md F-1: every way a game could sit without art

    @Test
    fun clearingMediaBringsEvictedArtBack() = runBlocking {
        serveSteamPersona()
        source.games = listOf(gameNativeSteam())
        val (_, repo) = start()
        awaitMetadata(repo, P5R)
        withTimeout(10_000) { repo.ingestState.first { it == IngestState.Idle } }
        // evicted by the storage cap at some point
        File(artRoot, "gamenative%3ASTEAM%3A1687950").deleteRecursively()
        db.metadataDao().markArtEvicted(P5R)
        withTimeout(10_000) { repo.all.first { it[P5R]?.coverUri == null } }

        repo.clearArt()

        val back = withTimeout(30_000) { repo.all.first { it[P5R]?.coverUri != null } }.getValue(P5R)
        assertEquals(Size(600, 900), size(back.coverUri))
        assertFalse(db.metadataDao().get(P5R)!!.artEvicted)
    }

    @Test
    fun evictedArtIsFetchedAgainWhenThereIsRoom() = runBlocking {
        http.routes += Route({ "storesearch" in it }) { """{"total":0,"items":[]}""".toByteArray() }
        source.games = listOf(DiscoveredGame("android:a", "A", "a", null, GameSource.ANDROID_NATIVE))
        val (_, repo) = start(localArt = { icon() })
        awaitMetadata(repo, "android:a")
        withTimeout(10_000) { repo.ingestState.first { it == IngestState.Idle } }
        // evicted earlier (a smaller cap, or many more games then); the cache is nearly empty now
        File(artRoot, "android%3Aa").deleteRecursively()
        db.metadataDao().markArtEvicted("android:a")
        withTimeout(10_000) { repo.all.first { it["android:a"]?.coverUri == null } }

        repo.retryDue()

        val back = withTimeout(30_000) { repo.all.first { it["android:a"]?.coverUri != null } }.getValue("android:a")
        assertTrue(File(Uri.parse(back.coverUri).path!!).exists())
        assertFalse(db.metadataDao().get("android:a")!!.artEvicted)
    }

    @Test
    fun aRefetchThatFailsAfterAClearIsRetriedOnReturnAfterItsBackoff() = runBlocking {
        serveSteamPersona()
        source.games = listOf(gameNativeSteam())
        val (_, repo) = start()
        awaitMetadata(repo, P5R)
        withTimeout(10_000) { repo.ingestState.first { it == IngestState.Idle } }

        // Steam's store answers 500 for a while: the refetch after Clear downloaded media fails
        http.routes.add(0, Route({ "appdetails" in it }) { throw HttpStatusException("https://test/", 500) })
        repo.clearArt()
        withTimeout(10_000) { while (http.requested.count { "appdetails" in it } < 2) kotlinx.coroutines.delay(20) }
        withTimeout(10_000) { repo.ingestState.first { it == IngestState.Idle } }
        val waiting = db.metadataDao().get(P5R)!!
        assertEquals("the details stay while the art waits", "ATLUS", waiting.developer)
        assertNull(waiting.coverUri)

        // back from a game within the backoff: not asked again yet
        val asked = http.requested.size
        repo.setPaused(true, IngestPolicy.PAUSE_GAME_RUNNING)
        repo.setPaused(false)
        kotlinx.coroutines.delay(300)
        assertEquals(asked, http.requested.size)

        // the store is back and the backoff is over: the next return fetches the art
        http.routes.removeAt(0)
        now += IngestPolicy.errorBackoff(1)
        repo.setPaused(true, IngestPolicy.PAUSE_GAME_RUNNING)
        repo.setPaused(false)
        val again = withTimeout(30_000) { repo.all.first { it[P5R]?.coverUri != null } }.getValue(P5R)
        assertEquals(Size(600, 900), size(again.coverUri))
    }

    @Test
    fun aFailedGameIsRetriedWhenLumenComesBackAfterItsBackoff() = runBlocking {
        http.routes += Route({ "appdetails" in it }) { throw HttpStatusException("https://test/", 502) }
        source.games = listOf(gameNativeSteam())
        val (_, repo) = start()
        withTimeout(10_000) { while (db.metadataDao().get(P5R)?.status != MetadataStatus.ERROR) kotlinx.coroutines.delay(20) }

        http.routes.clear()
        serveSteamPersona()
        now += IngestPolicy.errorBackoff(1)
        // nothing about the library changed; Lumen just came back to the front
        repo.setPaused(true, IngestPolicy.PAUSE_GAME_RUNNING)
        repo.setPaused(false)

        assertEquals(Size(600, 900), size(awaitMetadata(repo, P5R).coverUri))
    }

    @Test
    fun withTheNetworkDownTheQueueWaitsWithoutFailingAnyGameAndResumesLater() = runBlocking {
        val offline = java.util.concurrent.atomic.AtomicBoolean(true)
        http.gate = { url -> if (offline.get()) throw java.net.UnknownHostException(java.net.URL(url).host) }
        serveSteamPersona()
        serveBallXPit { """{"data":{"2062430":{}},"status":"success"}""".toByteArray() }
        source.games = listOf(gameNativeSteam(), ballXPit())
        val (_, repo) = start()

        withTimeout(10_000) { repo.ingestState.first { it == IngestState.Paused(IngestPolicy.PAUSE_OFFLINE) } }
        kotlinx.coroutines.delay(300)
        assertTrue("no game is marked failed", db.metadataDao().getAll().isEmpty())
        assertEquals("one try, not one per game", 1, http.requested.size)
        assertEquals(setOf(P5R, BXP), repo.artPending.value)

        offline.set(false)
        repo.retryDue()

        awaitMetadata(repo, P5R)
        awaitMetadata(repo, BXP)
        withTimeout(10_000) { repo.artPending.first { it.isEmpty() } }
        Unit
    }

    @Test
    fun aFailingArtworkServerOrScreenshotNeverCostsASteamGameItsCover() = runBlocking {
        serveSteamPersona()
        http.routes.add(0, Route({ it.startsWith(PROXY_API) }) { throw HttpStatusException("https://test/", 502) })
        http.routes.add(0, Route({ "ss_663171dc" in it }) { throw HttpStatusException("https://test/", 500) })
        source.games = listOf(gameNativeSteam())
        val (_, repo) = start(artServer = "https://lumen-art.me.workers.dev")

        val metadata = awaitMetadata(repo, P5R)

        assertEquals(Size(600, 900), size(metadata.coverUri))
        assertEquals(Size(1920, 1080), size(metadata.heroUri))
        assertEquals("the other screenshots are kept", 5, metadata.screenshotUris.size)
        assertTrue("the artwork server was asked", http.requested.any { it.startsWith(PROXY_API) })
        assertEquals(MetadataStatus.OK, db.metadataDao().get(P5R)!!.status)
    }

    @Test
    fun artPendingNamesTheQueuedGamesUntilTheirArtLands() = runBlocking {
        serveSteamPersona()
        source.games = listOf(gameNativeSteam())
        val (_, repo) = start()
        awaitMetadata(repo, P5R)
        withTimeout(10_000) { repo.artPending.first { it.isEmpty() } }

        repo.setPaused(true, IngestPolicy.PAUSE_GAME_RUNNING)
        repo.clearArt()
        assertEquals(setOf(P5R), withTimeout(10_000) { repo.artPending.first { it.isNotEmpty() } })
        assertNull(db.metadataDao().get(P5R)!!.coverUri)

        repo.setPaused(false)
        withTimeout(30_000) { repo.all.first { it[P5R]?.coverUri != null } }
        withTimeout(10_000) { repo.artPending.first { it.isEmpty() } }

        repo.setPaused(true, IngestPolicy.PAUSE_GAME_RUNNING)
        repo.clearArt()
        withTimeout(10_000) { repo.artPending.first { it.isNotEmpty() } }
        downloads.value = MediaDownloads(consent = MediaConsent.NOT_NOW)
        assertTrue("nothing is on its way without consent", withTimeout(10_000) { repo.artPending.first { it.isEmpty() } }.isEmpty())
    }

    @Test
    fun withdrawingConsentWhilePausedMidFetchLetsGoOfTheGameInFlight() = runBlocking {
        serveSteamPersona()
        source.games = listOf(gameNativeSteam())
        val (_, repo) = start()
        awaitMetadata(repo, P5R)
        withTimeout(10_000) { repo.artPending.first { it.isEmpty() } }

        // hold the refetch's first request until ingest is paused, so its next request waits on the pause in flight
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        http.gate = { entered.countDown(); release.await() }
        repo.clearArt()
        assertTrue(entered.await(10, java.util.concurrent.TimeUnit.SECONDS))
        http.gate = {}
        repo.setPaused(true, IngestPolicy.PAUSE_GAME_RUNNING)
        release.countDown()
        withTimeout(10_000) { repo.ingestState.first { it is IngestState.Paused } }
        assertEquals(setOf(P5R), repo.artPending.value)

        downloads.value = MediaDownloads(consent = MediaConsent.NOT_NOW)
        withTimeout(10_000) { repo.artPending.first { it.isEmpty() } }
        assertNull("nothing was stored for the stopped fetch", db.metadataDao().get(P5R)!!.coverUri)
        assertEquals("still paused", IngestState.Paused(IngestPolicy.PAUSE_GAME_RUNNING), repo.ingestState.value)
    }

    private fun icon() = LocalArt(noise(256, 256), isCover = false)

    private fun isImage(url: String): Boolean = Regex("""\.(jpg|jpeg|png|webp)(\?|$)""").containsMatchIn(url)

    private suspend fun start(
        localArt: (dev.odinportal.lumen.core.db.GameEntity) -> LocalArt? = { null },
        cap: Long = ArtMath.STORAGE_CAP_BYTES,
        sgdbKey: String? = null,
        artServer: String? = null,
        artServerDefault: String? = null,
        gameInfoServer: String? = "https://game-info.lumen.test",
    ): Pair<AndroidLibraryRepository, SteamMetadataRepository> {
        val library = AndroidLibraryRepository(context, db, scope, sources = listOf(source), clock = { 5_000L })
        val stored = mutableMapOf<String, Sealed>()
        val credentials = CredentialStore(
            object : SecretCipher {
                override fun encrypt(plaintext: ByteArray) = Sealed(ByteArray(0), plaintext)
                override fun decrypt(sealed: Sealed) = sealed.ciphertext
            },
            object : SealedStorage {
                override suspend fun read(name: String): Sealed? = stored[name]
                override suspend fun write(name: String, sealed: Sealed?) {
                    if (sealed == null) stored.remove(name) else stored[name] = sealed
                }
            },
        )
        if (sgdbKey != null) credentials.setSteamGridDbKey(sgdbKey)
        if (artServer != null) credentials.setArtServerUrl(artServer)
        val repo = SteamMetadataRepository(
            context = context,
            database = db,
            library = library,
            scope = scope,
            mediaDownloads = downloads,
            artServerDefault = artServerDefault,
            gameInfoServer = gameInfoServer,
            http = http,
            credentials = credentials,
            localArt = LocalArtLoader { localArt(it) },
            artRoot = artRoot,
            storageCapBytes = cap,
            clock = { now },
            ingestDispatcher = Dispatchers.IO.limitedParallelism(1),
        )
        library.refresh()
        return library to repo
    }

    private suspend fun awaitMetadata(repo: SteamMetadataRepository, id: String): GameMetadata =
        withTimeout(30_000) { repo.all.first { it.containsKey(id) } }.getValue(id)

    private suspend fun awaitFetchedAfter(repo: SteamMetadataRepository, id: String, after: Long): GameMetadata =
        withTimeout(30_000) { repo.all.first { (it[id]?.fetchedAtMillis ?: 0) > after } }.getValue(id)

    private fun serveGenshinOnIgdb() {
        http.routes += Route({ "storesearch" in it }) { """{"total":0,"items":[]}""".toByteArray() }
        http.routes += Route({ it.endsWith("/api/igdb/search") }) { fixture("igdb/gi_search.json", root = true) }
        http.routes += Route({ it.endsWith("/api/igdb/game/119277") }) { fixture("igdb/gi_game.json", root = true) }
        http.routes += Route({ "t_cover_big_2x/" in it }) { jpeg(1200, 1600) }
        http.routes += Route({ "t_1080p/" in it }) { jpeg(1920, 1080) }
        http.routes += Route({ "t_original/" in it && it.endsWith(".png") }) { png(3760, 1385) }
    }

    private fun serveHonkaiStarRailOnIgdb() {
        http.routes += Route({ "storesearch" in it }) { """{"total":0,"items":[]}""".toByteArray() }
        http.routes += Route({ it.endsWith("/api/igdb/search") }) { fixture("igdb/hsr_search.json", root = true) }
        http.routes += Route({ it.endsWith("/api/igdb/game/178282") }) { fixture("igdb/hsr_game.json", root = true) }
        http.routes += Route({ "t_cover_big_2x/" in it }) { jpeg(600, 800) }
        http.routes += Route({ "t_1080p/" in it }) { jpeg(1920, 1080) }
        http.routes += Route({ it.endsWith("t_original/ar4lxm.png") }) { fixture("igdb/palette_logo.png", root = true) }
    }

    private fun serveIndieGemOnSteamGridDb(api: String) {
        http.routes += Route({ "storesearch" in it }) { """{"total":0,"items":[]}""".toByteArray() }
        http.routes += Route({ it.endsWith("/api/igdb/search") }) { """{"data":[{"id":5,"name":"Some Other Game"}]}""".toByteArray() }
        http.routes += Route({ it.startsWith(api + "search/autocomplete") }) { """{"success":true,"data":[{"id":42,"name":"Indie Gem"}]}""".toByteArray() }
        http.routes += Route({ it.startsWith(api + "grids/game/42") && "600x900" in it }) { sgdbImages("grid.jpg", "image/jpeg") }
        http.routes += Route({ it.startsWith(api + "grids/game/42") }) { sgdbImages("square.jpg", "image/jpeg") }
        http.routes += Route({ it.startsWith(api + "heroes/game/42") }) { sgdbImages("hero.jpg", "image/jpeg") }
        http.routes += Route({ it.startsWith(api + "logos/game/42") }) { sgdbImages("logo.png", "image/png") }
        http.routes += Route({ it.endsWith("/grid.jpg") }) { jpeg(600, 900) }
        http.routes += Route({ it.endsWith("/square.jpg") }) { jpeg(512, 512) }
        http.routes += Route({ it.endsWith("/hero.jpg") }) { jpeg(1920, 620) }
        http.routes += Route({ it.endsWith("/logo.png") }) { png(800, 300) }
    }

    /** Indie Gem, found on SteamGridDB only, with [count] square pictures (square0.jpg best voted), each its own colour. */
    private fun serveIndieGemSquares(count: Int): String {
        http.routes += Route({ "storesearch" in it }) { """{"total":0,"items":[]}""".toByteArray() }
        http.routes += Route({ it.endsWith("/api/igdb/search") }) { """{"data":[]}""".toByteArray() }
        http.routes += Route({ "search/autocomplete" in it }) { """{"success":true,"data":[{"id":42,"name":"Indie Gem"}]}""".toByteArray() }
        http.routes += Route({ "grids/game/42" in it && "600x900" in it }) { sgdbImages("grid.jpg", "image/jpeg") }
        http.routes += Route({ "grids/game/42" in it }) {
            val items = (0 until count).joinToString(",") { i ->
                """{"url":"${SQUARE_CDN}square$i.jpg","width":512,"height":512,"mime":"image/jpeg","upvotes":${10 - i},"downvotes":0}"""
            }
            """{"success":true,"data":[$items]}""".toByteArray()
        }
        http.routes += Route({ it.endsWith("/grid.jpg") }) { jpeg(600, 900) }
        (0 until count).forEach { i ->
            http.routes += Route({ it == "${SQUARE_CDN}square$i.jpg" }) {
                val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(40 * i, 200 - 40 * i, 90)) }
                encode(bitmap, Bitmap.CompressFormat.JPEG)
            }
        }
        val id = "android:indie.gem"
        source.games = listOf(DiscoveredGame(id, "Indie Gem", "indie.gem", null, GameSource.ANDROID_NATIVE))
        return id
    }

    private fun sgdbImages(file: String, mime: String): ByteArray =
        """{"success":true,"data":[{"url":"https://cdn2.steamgriddb.com/x/$file","width":600,"height":900,"mime":"$mime","upvotes":1,"downvotes":0}]}""".toByteArray()

    private fun size(uri: String?): Size {
        val path = Uri.parse(requireNotNull(uri)).path!!
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, options)
        return Size(options.outWidth, options.outHeight)
    }

    private fun serveSteamPersona() {
        http.routes += Route({ "appdetails" in it }) { fixture("appdetails-1687950.json") }
        http.routes += Route({ "GetItems" in it }) { fixture("getitems-1687950.json") }
        http.routes += Route({ "library_600x900_2x.jpg" in it }) { jpeg(1200, 1800) }
        http.routes += Route({ "library_hero_2x.jpg" in it }) { jpeg(3840, 1240) }
        http.routes += Route({ it.endsWith("/logo.png") }) { png(640, 360) }
        http.routes += Route({ ".1920x1080.jpg" in it }) { jpeg(1920, 1080) }
        http.routes += Route({ "header.jpg" in it }) { jpeg(460, 215) }
    }

    private fun serveBallXPit(appInfo: () -> ByteArray) {
        http.routes += Route({ "appdetails" in it }) { """{"2062430":{"success":true,"data":{"type":"game","name":"BALL x PIT"}}}""".toByteArray() }
        http.routes += Route({ "GetItems" in it }) { fixture("getitems-2062430.json") }
        http.routes += Route({ SteamAppInfo.HOST in it }) { appInfo() }
        http.routes += Route({ "library_600x900_2x.jpg" in it }) { jpeg(1200, 1800) }
        http.routes += Route({ "library_hero_2x.jpg" in it }) { jpeg(3840, 1240) }
        http.routes += Route({ it.endsWith("$BXP_LOGO_DIR/logo_2x.png") }) { png(640, 360) }
    }

    private fun ballXPit() = DiscoveredGame(
        id = BXP,
        title = "BALL x PIT",
        packageName = "app.gamenative",
        componentClass = null,
        source = GameSource.GAMENATIVE,
        launchExtras = mapOf("app_id" to "2062430", "game_source" to "STEAM"),
    )

    private fun gameNativeSteam() = DiscoveredGame(
        id = P5R,
        title = "Persona 5 Royal",
        packageName = "app.gamenative",
        componentClass = null,
        source = GameSource.GAMENATIVE,
        launchExtras = mapOf("app_id" to "1687950", "game_source" to "STEAM"),
    )

    private fun fixture(name: String, root: Boolean = false): ByteArray =
        checkNotNull(javaClass.classLoader!!.getResource(if (root) name else "steam/$name")) { "missing fixture $name" }.readBytes()

    private fun solid(width: Int, height: Int, color: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private fun noise(width: Int, height: Int): Bitmap {
        val random = java.util.Random(width.toLong())
        val pixels = IntArray(width * height) { random.nextInt() or (0xFF shl 24) }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun jpeg(width: Int, height: Int): ByteArray = encode(gradient(width, height), Bitmap.CompressFormat.JPEG)

    /** A logo as stores serve it: a mark on a clear background. */
    private fun png(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawRect(width * 0.1f, height * 0.3f, width * 0.9f, height * 0.7f, Paint().apply { color = Color.rgb(230, 230, 230) })
        return encode(bitmap, Bitmap.CompressFormat.PNG)
    }

    private fun gradient(width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(200, 40, 40))
        canvas.drawRect(0f, height / 2f, width.toFloat(), height.toFloat(), Paint().apply { color = Color.rgb(20, 20, 120) })
        return bitmap
    }

    private fun encode(bitmap: Bitmap, format: Bitmap.CompressFormat): ByteArray =
        ByteArrayOutputStream().also { bitmap.compress(format, 90, it) }.toByteArray()

    private class Route(val matches: (String) -> Boolean, val body: () -> ByteArray)

    private class FakeHttp : MetadataHttp {
        val routes: MutableList<Route> = Collections.synchronizedList(mutableListOf())
        val requested: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val headersOf: MutableMap<String, Map<String, String>> = Collections.synchronizedMap(mutableMapOf())

        /** Runs before every request; throws to stand for the network itself failing. */
        @Volatile var gate: (String) -> Unit = {}

        /** Runs before every answer; suspends to stand for a request taking its time. */
        @Volatile var wait: suspend (String) -> Unit = {}

        override suspend fun get(url: String, headers: Map<String, String>, maxBytes: Int): ByteArray {
            requested += url
            headersOf[url] = headers
            gate(url)
            wait(url)
            val route = synchronized(routes) { routes.firstOrNull { it.matches(url) } } ?: throw HttpNotFoundException(url, 404)
            return route.body()
        }

        override suspend fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String>, maxBytes: Int): ByteArray =
            get(url, headers, maxBytes)
    }

    private class StaticSource : LibrarySource {
        override val source = GameSource.ANDROID_NATIVE
        override val providerPackage: String? = null
        @Volatile var games: List<DiscoveredGame> = emptyList()
        override suspend fun discover(): List<DiscoveredGame> = games
    }

    @Volatile private var now = 1_000_000_000_000L

    private companion object {
        const val P5R = "gamenative:STEAM:1687950"
        const val GENSHIN = "android:com.miHoYo.GenshinImpact"
        const val HSR = "android:com.HoYoverse.hkrpgoversea"
        const val BXP = "gamenative:STEAM:2062430"
        const val PROXY_API = "https://lumen-art.me.workers.dev/api/v2/"
        const val BXP_LOGO_DIR = "2062430/776432359d586a2cf428b40cab1c3f827fc8e2dc"
        const val DAY = 24L * 60 * 60 * 1000
        const val SQUARE_CDN = "https://cdn2.steamgriddb.com/x/"
    }
}
