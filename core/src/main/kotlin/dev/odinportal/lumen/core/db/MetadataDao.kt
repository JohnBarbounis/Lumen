package dev.odinportal.lumen.core.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface MetadataDao {
    @Query("SELECT * FROM metadata")
    fun observeAll(): Flow<List<MetadataEntity>>

    @Query(
        """
        SELECT gameId, coverUri, squareUri, heroUri, logoUri FROM metadata
        WHERE coverUri IS NOT NULL OR squareUri IS NOT NULL OR heroUri IS NOT NULL OR logoUri IS NOT NULL
        """,
    )
    fun observeArt(): Flow<List<MetadataArtRow>>

    @Query("SELECT gameId, providerId FROM metadata_match WHERE provider = 'steam' AND providerId IS NOT NULL")
    fun observeSteamMatches(): Flow<List<SteamMatchRow>>

    @Query("SELECT * FROM metadata WHERE gameId = :gameId")
    suspend fun get(gameId: String): MetadataEntity?

    @Query("SELECT * FROM metadata")
    suspend fun getAll(): List<MetadataEntity>

    @Upsert
    suspend fun upsert(metadata: MetadataEntity)

    @Query("DELETE FROM metadata WHERE gameId = :gameId")
    suspend fun delete(gameId: String)

    @Query(
        """
        SELECT m.gameId AS gameId, m.artBytes AS artBytes, s.lastPlayedAt AS lastPlayedAt, m.fetchedAtMillis AS fetchedAtMillis
        FROM metadata m LEFT JOIN play_stats s ON s.gameId = m.gameId
        WHERE m.artBytes > 0
        """,
    )
    suspend fun artUsage(): List<ArtUsageRow>

    @Query(
        """
        UPDATE metadata SET coverUri = NULL, squareUri = NULL, heroUri = NULL, heroBlurUri = NULL, logoUri = NULL,
            screenshotsJson = '[]', screenshotsFullJson = '[]', artBytes = 0, artEvicted = 1
        WHERE gameId = :gameId
        """,
    )
    suspend fun markArtEvicted(gameId: String)

    @Query("SELECT * FROM metadata_match WHERE gameId = :gameId")
    suspend fun match(gameId: String): MetadataMatchEntity?

    @Upsert
    suspend fun upsertMatch(match: MetadataMatchEntity)

    @Query("UPDATE metadata_match SET igdbId = :igdbId WHERE gameId = :gameId")
    suspend fun setIgdbId(gameId: String, igdbId: Long?)

    @Query("DELETE FROM metadata_match WHERE gameId = :gameId")
    suspend fun deleteMatch(gameId: String)

    @Query("SELECT * FROM game_metadata_overrides")
    fun observeOverrides(): Flow<List<GameMetadataOverrideEntity>>

    @Query("SELECT * FROM game_metadata_overrides WHERE gameId = :gameId")
    suspend fun getOverride(gameId: String): GameMetadataOverrideEntity?

    @Upsert
    suspend fun upsertOverride(override: GameMetadataOverrideEntity)

    @Query("DELETE FROM game_metadata_overrides WHERE gameId = :gameId")
    suspend fun deleteOverride(gameId: String)
}
