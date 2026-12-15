package dev.odinportal.lumen.core.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

object MetadataStatus {
    const val OK = "OK"
    const val NOT_FOUND = "NOT_FOUND"
    const val ERROR = "ERROR"
}

/** Fetched metadata and local derivative URIs of one game. List columns hold JSON arrays. */
@Entity(tableName = "metadata")
data class MetadataEntity(
    @PrimaryKey val gameId: String,
    val description: String?,
    val developer: String?,
    val publisher: String?,
    val releaseDate: String?,
    @ColumnInfo(defaultValue = "[]") val genresJson: String,
    val coverUri: String?,
    val squareUri: String?,
    val heroUri: String?,
    val heroBlurUri: String?,
    val logoUri: String?,
    @ColumnInfo(defaultValue = "[]") val screenshotsJson: String,
    @ColumnInfo(defaultValue = "[]") val screenshotsFullJson: String,
    val dominantColor: Int?,
    val heroBrightness: Float?,
    val source: String?,
    @ColumnInfo(defaultValue = "OK") val status: String,
    @ColumnInfo(defaultValue = "0") val attempts: Int,
    @ColumnInfo(defaultValue = "0") val artBytes: Long,
    @ColumnInfo(defaultValue = "0") val artEvicted: Boolean,
    val fetchedAtMillis: Long,
    /** The critics' score, 0-100 (Steam's Metacritic, or IGDB's critic rating), and IGDB's players' rating. */
    val criticScore: Int? = null,
    val communityScore: Int? = null,
)

/** Which provider entry a game resolved to. A [manual] row is the user's choice and is never replaced automatically. */
@Entity(tableName = "metadata_match")
data class MetadataMatchEntity(
    @PrimaryKey val gameId: String,
    val provider: String,
    val providerId: String?,
    val matchedTitle: String?,
    @ColumnInfo(defaultValue = "0") val manual: Boolean,
    val updatedAt: Long,
    /**
     * The game-info game the art or text came from, as the provider entry or as a Steam game's gap filler: since database
     * version 10 the relay's id (IGDB's positive, RAWG's negative); the ids stored before were cleared by the migrations.
     */
    val igdbId: Long? = null,
)

/** Player-authored game information, kept separately so metadata refreshes never overwrite it. */
@Entity(tableName = "game_metadata_overrides")
data class GameMetadataOverrideEntity(
    @PrimaryKey val gameId: String,
    val lookupName: String?,
    val description: String?,
    val developer: String?,
    val publisher: String?,
    val releaseDate: String?,
    val genresJson: String?,
    val screenshotsJson: String?,
    val discordArtworkUrl: String?,
)

/** The artwork columns the library merges into [dev.odinportal.lumen.core.library.GameEntry]. */
data class MetadataArtRow(
    val gameId: String,
    val coverUri: String?,
    val squareUri: String?,
    val heroUri: String?,
    val logoUri: String?,
)

/** A game matched to a Steam app: its id in [providerId]. */
data class SteamMatchRow(val gameId: String, val providerId: String)

data class ArtUsageRow(
    val gameId: String,
    val artBytes: Long,
    val lastPlayedAt: Long?,
    val fetchedAtMillis: Long,
)
