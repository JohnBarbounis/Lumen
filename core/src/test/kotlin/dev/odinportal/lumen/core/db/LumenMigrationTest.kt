package dev.odinportal.lumen.core.db

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Builds the exported version 1 schema by hand, then lets Room migrate and validate it against the v2 entities. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LumenMigrationTest {
    private val context = RuntimeEnvironment.getApplication()
    private val dbName = "migration-test.db"
    private var room: LumenDatabase? = null

    @Before
    fun setUp() {
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        room?.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun migrationOneToTwoKeepsGamesAndAddsMetadataTables() = runBlocking {
        createVersionOne()

        val db = Room.databaseBuilder(context, LumenDatabase::class.java, dbName)
            .addMigrations(*LumenMigrations.ALL)
            .build()
            .also { room = it }

        val game = db.gameDao().get("android:com.example")!!
        assertEquals("Example", game.title)
        assertEquals(mapOf("k" to "v"), game.launchExtras)
        assertEquals(1, db.sessionDao().sessionsFor("android:com.example").size)

        val metadata = db.metadataDao()
        assertNull(metadata.get("android:com.example"))
        metadata.upsert(MetadataEntity(
            gameId = "android:com.example", description = "d", developer = null, publisher = null, releaseDate = null,
            genresJson = "[\"RPG\"]", coverUri = "file:///c.webp", squareUri = null, heroUri = null, heroBlurUri = null,
            logoUri = null, screenshotsJson = "[]", screenshotsFullJson = "[]", dominantColor = 1,
            heroBrightness = 0.5f, source = "steam", status = MetadataStatus.OK, attempts = 0, artBytes = 10,
            artEvicted = false, fetchedAtMillis = 1,
        ))
        metadata.upsertMatch(MetadataMatchEntity("android:com.example", "steam", "1687950", "Example", manual = true, updatedAt = 2))
        assertEquals("file:///c.webp", metadata.observeArt().first().single().coverUri)
        assertEquals(true, metadata.match("android:com.example")!!.manual)
        assertEquals(10L, metadata.artUsage().single().artBytes)
        assertEquals(5_000L, metadata.artUsage().single().lastPlayedAt)
    }

    @Test
    fun migratedDefaultsApplyToRowsWrittenWithoutThem() = runBlocking {
        createVersionOne()
        val db = Room.databaseBuilder(context, LumenDatabase::class.java, dbName)
            .addMigrations(*LumenMigrations.ALL)
            .build()
            .also { room = it }
        db.openHelper.writableDatabase.execSQL("INSERT INTO metadata (gameId, fetchedAtMillis) VALUES ('x', 3)")

        val row = db.metadataDao().get("x")!!
        assertEquals(MetadataStatus.OK, row.status)
        assertEquals("[]", row.genresJson)
        assertEquals(false, row.artEvicted)
        assertEquals(0L, row.artBytes)
    }

    @Test
    fun migrationTwoToThreeAddsTheIgdbId() = runBlocking {
        createVersion(2)
        val db = Room.databaseBuilder(context, LumenDatabase::class.java, dbName)
            .addMigrations(*LumenMigrations.ALL)
            .build()
            .also { room = it }
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO metadata_match (gameId, provider, providerId, matchedTitle, manual, updatedAt) VALUES ('x', 'steam', '1', NULL, 1, 2)",
        )
        db.openHelper.writableDatabase.execSQL("INSERT INTO metadata (gameId, fetchedAtMillis) VALUES ('x', 3)")

        assertNull(db.metadataDao().match("x")!!.igdbId)
        db.metadataDao().setIgdbId("x", 119277)
        assertEquals(119277L, db.metadataDao().match("x")!!.igdbId)
        assertEquals(true, db.metadataDao().match("x")!!.manual)
    }

    @Test
    fun migrationElevenToTwelveRemovesTrailerFieldsAndKeepsUserData() = runBlocking {
        createVersion(11)
        SQLiteDatabase.openDatabase(context.getDatabasePath(dbName).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("UPDATE games SET favourite = 1 WHERE id = 'android:com.example'")
            db.execSQL(
                "INSERT INTO metadata (gameId, coverUri, fetchedAtMillis, trailersJson, trailerCheckedAt, criticScore) " +
                    "VALUES ('android:com.example', 'file:///cover.webp', 77, '[{}]', 123, 84)",
            )
        }

        val db = Room.databaseBuilder(context, LumenDatabase::class.java, dbName)
            .addMigrations(*LumenMigrations.ALL)
            .build()
            .also { room = it }

        val metadata = db.metadataDao().get("android:com.example")!!
        assertEquals("file:///cover.webp", metadata.coverUri)
        assertEquals(77L, metadata.fetchedAtMillis)
        assertEquals(84, metadata.criticScore)
        assertEquals(true, db.gameDao().get("android:com.example")!!.favourite)
        assertEquals(1000L, db.sessionDao().playStats("android:com.example")!!.totalPlayMillis)
        db.openHelper.readableDatabase.query("PRAGMA table_info(`metadata`)").use { cursor ->
            val columns = buildSet {
                while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name")))
            }
            assertFalse("trailersJson" in columns)
            assertFalse("trailerCheckedAt" in columns)
        }
    }

    @Test
    fun migrationThreeToFourRefetchesIconOnlyGames() = runBlocking {
        createVersion(3)
        SQLiteDatabase.openDatabase(context.getDatabasePath(dbName).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("INSERT INTO metadata (gameId, status, source, fetchedAtMillis) VALUES ('icon', 'OK', 'local', 5)")
            db.execSQL("INSERT INTO metadata (gameId, status, source, fetchedAtMillis) VALUES ('steam', 'OK', 'steam', 6)")
        }
        val db = Room.databaseBuilder(context, LumenDatabase::class.java, dbName)
            .addMigrations(*LumenMigrations.ALL)
            .build()
            .also { room = it }

        assertEquals(0L, db.metadataDao().get("icon")!!.fetchedAtMillis)
        assertEquals(6L, db.metadataDao().get("steam")!!.fetchedAtMillis)
    }

    @Test
    fun migrationFourToFiveMarksExistingGamesInstalled() = runBlocking {
        createVersion(4)
        val db = Room.databaseBuilder(context, LumenDatabase::class.java, dbName)
            .addMigrations(*LumenMigrations.ALL)
            .build()
            .also { room = it }

        val game = db.gameDao().get("android:com.example")!!
        assertEquals("INSTALLED", game.installState)
        assertEquals("Example", game.title)
        db.gameDao().upsertDiscovered(
            listOf(
                DiscoveredGameRow(
                    id = "gamenative:STEAM:620", source = "GAMENATIVE", title = "Portal 2", packageName = "app.gamenative",
                    componentClass = null, iconUri = null, coverUri = null, heroUri = null, logoUri = null,
                    launchExtras = emptyMap(), installed = true, manual = false, installState = "NOT_INSTALLED", updatedAt = 2,
                ),
            ),
        )
        assertEquals("NOT_INSTALLED", db.gameDao().get("gamenative:STEAM:620")!!.installState)
    }

    @Test
    fun migrationFiveToSixKeepsClosedSessionsAndCountsAnOpenOneFromItsStart() = runBlocking {
        createVersion(5)
        context.getDatabasePath(dbName).let { file ->
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.execSQL(
                    "INSERT INTO sessions (gameId, packageName, startedAt, endedAt, source, endReason) " +
                        "VALUES ('android:com.example', 'com.example', 10000, NULL, 'ANDROID_NATIVE', NULL)",
                )
            }
        }
        val db = Room.databaseBuilder(context, LumenDatabase::class.java, dbName)
            .addMigrations(*LumenMigrations.ALL)
            .build()
            .also { room = it }

        val sessions = db.sessionDao().sessionsFor("android:com.example")
        val closed = sessions.single { it.endedAt != null }
        assertEquals(6000L, closed.endedAt)
        assertEquals(0L, closed.playedMillis)
        val open = db.sessionDao().openSessions().single()
        assertEquals(10_000L, open.segmentStartedAt)
        assertEquals(1000L, db.sessionDao().playStats("android:com.example")!!.totalPlayMillis)
    }

    @Test
    fun migrationSixToSevenAddsEmptyScores() = runBlocking {
        createVersion(6)
        SQLiteDatabase.openDatabase(context.getDatabasePath(dbName).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("INSERT INTO metadata (gameId, developer, fetchedAtMillis) VALUES ('old', 'Studio', 5)")
        }
        val db = Room.databaseBuilder(context, LumenDatabase::class.java, dbName)
            .addMigrations(*LumenMigrations.ALL)
            .build()
            .also { room = it }

        val old = db.metadataDao().get("old")!!
        assertEquals("Studio", old.developer)
        assertNull(old.criticScore)
        assertNull(old.communityScore)
        db.metadataDao().upsert(old.copy(criticScore = 90, communityScore = 75))
        assertEquals(90, db.metadataDao().get("old")!!.criticScore)
        assertEquals(75, db.metadataDao().get("old")!!.communityScore)
    }

    @Test
    fun migrationSevenToEightMarksExistingGamesAsOldAndKeepsTheirData() = runBlocking {
        createVersion(7)
        SQLiteDatabase.openDatabase(context.getDatabasePath(dbName).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("UPDATE games SET favourite = 1, hidden = 0, customTitle = 'Mine' WHERE id = 'android:com.example'")
        }
        val db = Room.databaseBuilder(context, LumenDatabase::class.java, dbName)
            .addMigrations(*LumenMigrations.ALL)
            .build()
            .also { room = it }

        val old = db.gameDao().get("android:com.example")!!
        assertEquals(0L, old.addedAt)
        assertEquals(true, old.favourite)
        assertEquals("Mine", old.customTitle)
        assertEquals(1, db.sessionDao().sessionsFor("android:com.example").size)
        assertEquals(1000L, db.sessionDao().playStats("android:com.example")!!.totalPlayMillis)

        // a game found after the upgrade sorts before every older one
        db.gameDao().upsertDiscovered(listOf(DiscoveredGameRow(
            id = "android:new", source = "ANDROID_NATIVE", title = "New", packageName = "new", componentClass = null,
            iconUri = null, coverUri = null, heroUri = null, logoUri = null, launchExtras = emptyMap(), installed = true,
            manual = false, installState = "INSTALLED", updatedAt = 42,
        )))
        assertEquals(42L, db.gameDao().get("android:new")!!.addedAt)
        assertEquals(0L, db.gameDao().get("android:com.example")!!.addedAt)
    }

    @Test
    fun migrationEightToNineDropsStaleIgdbMatchesAndKeepsEverythingElse() = runBlocking {
        createVersion(8)
        SQLiteDatabase.openDatabase(context.getDatabasePath(dbName).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("UPDATE games SET favourite = 1 WHERE id = 'android:com.example'")
            db.execSQL(
                "INSERT INTO metadata_match (gameId, provider, providerId, matchedTitle, manual, updatedAt, igdbId) VALUES " +
                    "('android:com.example', 'igdb', '119277', 'Example', 0, 1, 119277), " +
                    "('steam:1', 'steam', '1', 'Steam game', 0, 1, 555), " +
                    "('steam:2', 'steam', '2', NULL, 1, 1, NULL), " +
                    "('rom:3', 'none', NULL, NULL, 0, 1, NULL)",
            )
            db.execSQL(
                "INSERT INTO metadata (gameId, genresJson, coverUri, screenshotsJson, screenshotsFullJson, trailersJson, " +
                    "source, status, attempts, artBytes, artEvicted, fetchedAtMillis, trailerCheckedAt) VALUES " +
                    "('android:com.example', '[]', 'file:///cover.webp', '[]', '[]', '[]', 'igdb', 'OK', 0, 10, 0, 77, 0)",
            )
        }
        val db = Room.databaseBuilder(context, LumenDatabase::class.java, dbName)
            .addMigrations(*LumenMigrations.ALL)
            .build()
            .also { room = it }

        val dao = db.metadataDao()
        assertNull("an IGDB id would open the wrong RAWG game: found again by name", dao.match("android:com.example"))
        val steam = dao.match("steam:1")!!
        assertEquals("steam", steam.provider)
        assertEquals("1", steam.providerId)
        assertNull("the IGDB gap-filler id is cleared", steam.igdbId)
        assertEquals(true, dao.match("steam:2")!!.manual)
        assertEquals("none", dao.match("rom:3")!!.provider)
        // the downloaded art, favourites and play history stay
        assertEquals("file:///cover.webp", dao.get("android:com.example")!!.coverUri)
        assertEquals(77L, dao.get("android:com.example")!!.fetchedAtMillis)
        assertEquals(true, db.gameDao().get("android:com.example")!!.favourite)
        assertEquals(1000L, db.sessionDao().playStats("android:com.example")!!.totalPlayMillis)
    }

    @Test
    fun migrationNineToTenDropsRawgIdsAndKeepsEverythingElse() = runBlocking {
        createVersion(9)
        SQLiteDatabase.openDatabase(context.getDatabasePath(dbName).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("UPDATE games SET favourite = 1 WHERE id = 'android:com.example'")
            db.execSQL(
                "INSERT INTO metadata_match (gameId, provider, providerId, matchedTitle, manual, updatedAt, igdbId) VALUES " +
                    "('android:com.example', 'igdb', '326243', 'Example', 0, 1, 326243), " +
                    "('steam:1', 'steam', '1', 'Steam game', 0, 1, 401805), " +
                    "('steam:2', 'steam', '2', NULL, 1, 1, 22), " +
                    "('rom:3', 'none', NULL, NULL, 0, 1, NULL)",
            )
            db.execSQL(
                "INSERT INTO metadata (gameId, genresJson, coverUri, screenshotsJson, screenshotsFullJson, trailersJson, " +
                    "source, status, attempts, artBytes, artEvicted, fetchedAtMillis, trailerCheckedAt, criticScore) VALUES " +
                    "('android:com.example', '[]', 'file:///cover.webp', '[]', '[]', '[]', 'igdb', 'OK', 0, 10, 0, 77, 0, 84)",
            )
        }
        val db = Room.databaseBuilder(context, LumenDatabase::class.java, dbName)
            .addMigrations(*LumenMigrations.ALL)
            .build()
            .also { room = it }

        val dao = db.metadataDao()
        assertNull("a RAWG id stored as positive would open the wrong IGDB game: found again by name", dao.match("android:com.example"))
        val steam = dao.match("steam:1")!!
        assertEquals("steam", steam.provider)
        assertEquals("1", steam.providerId)
        assertNull("the gap-filler id is cleared", steam.igdbId)
        val manual = dao.match("steam:2")!!
        assertEquals("the user's own match stays", true, manual.manual)
        assertEquals("2", manual.providerId)
        assertNull(manual.igdbId)
        assertEquals("none", dao.match("rom:3")!!.provider)
        // the downloaded art, scores, favourites and play history stay
        val metadata = dao.get("android:com.example")!!
        assertEquals("file:///cover.webp", metadata.coverUri)
        assertEquals(77L, metadata.fetchedAtMillis)
        assertEquals(84, metadata.criticScore)
        assertEquals(true, db.gameDao().get("android:com.example")!!.favourite)
        assertEquals(1000L, db.sessionDao().playStats("android:com.example")!!.totalPlayMillis)
    }

    @Test
    fun migrationTwelveToThirteenAddsPerGameOverridesWithoutChangingExistingData() = runBlocking {
        createVersion(12)
        SQLiteDatabase.openDatabase(context.getDatabasePath(dbName).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("UPDATE games SET favourite = 1 WHERE id = 'android:com.example'")
            db.execSQL(
                "INSERT INTO metadata (gameId, description, fetchedAtMillis) " +
                    "VALUES ('android:com.example', 'Fetched description', 77)",
            )
        }

        val db = Room.databaseBuilder(context, LumenDatabase::class.java, dbName)
            .addMigrations(*LumenMigrations.ALL)
            .build()
            .also { room = it }

        assertEquals("Fetched description", db.metadataDao().get("android:com.example")!!.description)
        assertEquals(true, db.gameDao().get("android:com.example")!!.favourite)
        db.metadataDao().upsertOverride(
            GameMetadataOverrideEntity(
                gameId = "android:com.example",
                lookupName = "Custom lookup",
                description = "Custom description",
                developer = null,
                publisher = null,
                releaseDate = null,
                genresJson = null,
                screenshotsJson = "[]",
                discordArtworkUrl = "https://images.example/game.webp",
            ),
        )
        assertEquals("Custom lookup", db.metadataDao().getOverride("android:com.example")!!.lookupName)
        assertEquals("[]", db.metadataDao().getOverride("android:com.example")!!.screenshotsJson)
    }

    @Test
    fun migrationTenToElevenKeepsEveryGameInTheLibraryWithItsData() = runBlocking {
        createVersion(10)
        SQLiteDatabase.openDatabase(context.getDatabasePath(dbName).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("UPDATE games SET favourite = 1, hidden = 1, customTitle = 'Mine', addedAt = 7 WHERE id = 'android:com.example'")
        }
        val db = Room.databaseBuilder(context, LumenDatabase::class.java, dbName)
            .addMigrations(*LumenMigrations.ALL)
            .build()
            .also { room = it }

        val game = db.gameDao().get("android:com.example")!!
        assertEquals("nothing is removed by the upgrade", false, game.removed)
        assertEquals(true, game.favourite)
        assertEquals(true, game.hidden)
        assertEquals("Mine", game.customTitle)
        assertEquals(7L, game.addedAt)
        assertEquals(1000L, db.sessionDao().playStats("android:com.example")!!.totalPlayMillis)
        assertEquals(1, db.gameDao().observeLibrary().first().size)

        // the new column works: removing keeps the row and its play history
        assertEquals(1, db.gameDao().setRemoved("android:com.example", true))
        assertEquals(true, db.gameDao().get("android:com.example")!!.removed)
        assertEquals(1, db.sessionDao().sessionsFor("android:com.example").size)
    }

    private fun createVersionOne() = createVersion(1)

    private fun createVersion(version: Int) {
        val schema = JSONObject(File("schemas/dev.odinportal.lumen.core.db.LumenDatabase/$version.json").readText()).getJSONObject("database")
        val file = context.getDatabasePath(dbName).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) {
                    db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val views = schema.getJSONArray("views")
            for (i in 0 until views.length()) {
                val view = views.getJSONObject(i)
                db.execSQL(view.getString("createSql").replace("\${VIEW_NAME}", view.getString("viewName")))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.execSQL(
                "INSERT INTO games (id, source, title, packageName, componentClass, iconUri, coverUri, heroUri, logoUri, " +
                    "launchExtras, updatedAt) VALUES ('android:com.example', 'ANDROID_NATIVE', 'Example', 'com.example', " +
                    "NULL, NULL, NULL, NULL, NULL, '{\"k\":\"v\"}', 1)",
            )
            db.execSQL(
                "INSERT INTO sessions (gameId, packageName, startedAt, endedAt, source, endReason) " +
                    "VALUES ('android:com.example', 'com.example', 5000, 6000, 'ANDROID_NATIVE', NULL)",
            )
            db.version = version
        }
    }
}
