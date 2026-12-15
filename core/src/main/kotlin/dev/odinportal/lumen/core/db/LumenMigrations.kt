package dev.odinportal.lumen.core.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object LumenMigrations {
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `metadata` (`gameId` TEXT NOT NULL, `description` TEXT, `developer` TEXT, " +
                    "`publisher` TEXT, `releaseDate` TEXT, `genresJson` TEXT NOT NULL DEFAULT '[]', `coverUri` TEXT, " +
                    "`squareUri` TEXT, `heroUri` TEXT, `heroBlurUri` TEXT, `logoUri` TEXT, " +
                    "`screenshotsJson` TEXT NOT NULL DEFAULT '[]', `screenshotsFullJson` TEXT NOT NULL DEFAULT '[]', " +
                    "`trailersJson` TEXT NOT NULL DEFAULT '[]', `dominantColor` INTEGER, `heroBrightness` REAL, " +
                    "`source` TEXT, `status` TEXT NOT NULL DEFAULT 'OK', `attempts` INTEGER NOT NULL DEFAULT 0, " +
                    "`artBytes` INTEGER NOT NULL DEFAULT 0, `artEvicted` INTEGER NOT NULL DEFAULT 0, " +
                    "`fetchedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`gameId`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `metadata_match` (`gameId` TEXT NOT NULL, `provider` TEXT NOT NULL, " +
                    "`providerId` TEXT, `matchedTitle` TEXT, `manual` INTEGER NOT NULL DEFAULT 0, " +
                    "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`gameId`))",
            )
        }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `metadata` ADD COLUMN `trailerCheckedAt` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `metadata_match` ADD COLUMN `igdbId` INTEGER")
        }
    }

    /** No schema change: games that only got their own icon before IGDB existed are fetched again on the next pass. */
    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("UPDATE `metadata` SET `fetchedAtMillis` = 0 WHERE `status` = 'OK' AND `source` = 'local'")
        }
    }

    /** Owned Steam games that GameNative has not installed are kept with `installState = 'NOT_INSTALLED'`. */
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `games` ADD COLUMN `installState` TEXT NOT NULL DEFAULT 'INSTALLED'")
        }
    }

    /**
     * A session stays open across trips back to Lumen and counts only the time its game is in front. An open session from
     * before counts from its start, as it did.
     */
    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `sessions` ADD COLUMN `playedMillis` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `sessions` ADD COLUMN `segmentStartedAt` INTEGER")
            db.execSQL("UPDATE `sessions` SET `segmentStartedAt` = `startedAt` WHERE `endedAt` IS NULL")
            // the play figures count an open session's time so far (Room compares the view's SQL as written)
            db.execSQL("DROP VIEW IF EXISTS `play_stats`")
            db.execSQL(
                "CREATE VIEW `play_stats` AS SELECT gameId,\n" +
                    "               MAX(startedAt) AS lastPlayedAt,\n" +
                    "               SUM(CASE WHEN endedAt IS NULL THEN playedMillis WHEN endedAt > startedAt THEN endedAt - startedAt ELSE 0 END)\n" +
                    "                   AS totalPlayMillis,\n" +
                    "               COUNT(*) AS sessionCount\n" +
                    "        FROM sessions\n" +
                    "        GROUP BY gameId",
            )
        }
    }

    /** Critics' and players' scores (Selene's details chips); rows fetched before stay without them until refetched. */
    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `metadata` ADD COLUMN `criticScore` INTEGER")
            db.execSQL("ALTER TABLE `metadata` ADD COLUMN `communityScore` INTEGER")
        }
    }

    /**
     * When each game was first seen (the Collection's Recently added). Games already in the library get 0, so they sort
     * after every game found from now on; nothing else changes (favourites, play history and overrides stay).
     */
    val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `games` ADD COLUMN `addedAt` INTEGER DEFAULT NULL")
            db.execSQL("UPDATE `games` SET `addedAt` = 0")
        }
    }

    /**
     * No schema change: game info moved from IGDB (Playnite's server) to RAWG (Lumen's relay), whose ids are different
     * numbers, so a stored IGDB id would open the wrong RAWG game. The automatic IGDB matches are dropped and found again
     * by name on the next look, and every stored IGDB id is cleared. Art already downloaded, favourites, play history and
     * the user's own matches stay.
     */
    val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("DELETE FROM `metadata_match` WHERE `provider` = 'igdb' AND `manual` = 0")
            db.execSQL("UPDATE `metadata_match` SET `igdbId` = NULL")
        }
    }

    /**
     * No schema change: game info comes from IGDB again (Playnite's service through Lumen's relay, RAWG only as the
     * fallback), and the relay now sends RAWG ids as negative numbers. The ids stored since version 9 are RAWG's as
     * positive numbers, which would now open the wrong IGDB game, so as in [MIGRATION_8_9] the automatic matches by game
     * info are dropped (found again by name on the next look) and every stored game-info id is cleared. Art already
     * downloaded, favourites, play history and the user's own matches stay.
     */
    val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("DELETE FROM `metadata_match` WHERE `provider` = 'igdb' AND `manual` = 0")
            db.execSQL("UPDATE `metadata_match` SET `igdbId` = NULL")
        }
    }

    /**
     * Remove from library: a game the player takes out stays in the table (its favourite, name and play history kept)
     * and is only left out of the lists. Every game already there stays in the library.
     */
    val MIGRATION_10_11 = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `games` ADD COLUMN `removed` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /** Trailer metadata is no longer used; keep every other metadata field and all game data. */
    val MIGRATION_11_12 = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE `metadata_new` (`gameId` TEXT NOT NULL, `description` TEXT, `developer` TEXT, " +
                    "`publisher` TEXT, `releaseDate` TEXT, `genresJson` TEXT NOT NULL DEFAULT '[]', `coverUri` TEXT, " +
                    "`squareUri` TEXT, `heroUri` TEXT, `heroBlurUri` TEXT, `logoUri` TEXT, " +
                    "`screenshotsJson` TEXT NOT NULL DEFAULT '[]', `screenshotsFullJson` TEXT NOT NULL DEFAULT '[]', " +
                    "`dominantColor` INTEGER, `heroBrightness` REAL, `source` TEXT, `status` TEXT NOT NULL DEFAULT 'OK', " +
                    "`attempts` INTEGER NOT NULL DEFAULT 0, `artBytes` INTEGER NOT NULL DEFAULT 0, " +
                    "`artEvicted` INTEGER NOT NULL DEFAULT 0, `fetchedAtMillis` INTEGER NOT NULL, " +
                    "`criticScore` INTEGER, `communityScore` INTEGER, PRIMARY KEY(`gameId`))",
            )
            db.execSQL(
                "INSERT INTO `metadata_new` (`gameId`, `description`, `developer`, `publisher`, `releaseDate`, " +
                    "`genresJson`, `coverUri`, `squareUri`, `heroUri`, `heroBlurUri`, `logoUri`, `screenshotsJson`, " +
                    "`screenshotsFullJson`, `dominantColor`, `heroBrightness`, `source`, `status`, `attempts`, " +
                    "`artBytes`, `artEvicted`, `fetchedAtMillis`, `criticScore`, `communityScore`) " +
                    "SELECT `gameId`, `description`, `developer`, `publisher`, `releaseDate`, `genresJson`, `coverUri`, " +
                    "`squareUri`, `heroUri`, `heroBlurUri`, `logoUri`, `screenshotsJson`, `screenshotsFullJson`, " +
                    "`dominantColor`, `heroBrightness`, `source`, `status`, `attempts`, `artBytes`, `artEvicted`, " +
                    "`fetchedAtMillis`, `criticScore`, `communityScore` FROM `metadata`",
            )
            db.execSQL("DROP TABLE `metadata`")
            db.execSQL("ALTER TABLE `metadata_new` RENAME TO `metadata`")
        }
    }

    /** Player-authored metadata and screenshot overrides survive future provider refreshes. */
    val MIGRATION_12_13 = object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `game_metadata_overrides` (`gameId` TEXT NOT NULL, `lookupName` TEXT, " +
                    "`description` TEXT, `developer` TEXT, `publisher` TEXT, `releaseDate` TEXT, `genresJson` TEXT, " +
                    "`screenshotsJson` TEXT, `discordArtworkUrl` TEXT, PRIMARY KEY(`gameId`))",
            )
        }
    }

    val ALL: Array<Migration> = arrayOf(
        MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
        MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13,
    )
}
