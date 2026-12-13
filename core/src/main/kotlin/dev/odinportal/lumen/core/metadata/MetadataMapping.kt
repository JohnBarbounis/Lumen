package dev.odinportal.lumen.core.metadata

import android.net.Uri
import dev.odinportal.lumen.core.db.MetadataEntity
import dev.odinportal.lumen.core.db.MetadataStatus
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal object MetadataMapping {
    fun toMetadata(row: MetadataEntity): GameMetadata = GameMetadata(
        gameId = row.gameId,
        description = row.description,
        developer = row.developer,
        publisher = row.publisher,
        releaseDate = row.releaseDate,
        genres = decodeStrings(row.genresJson),
        coverUri = row.coverUri,
        squareUri = row.squareUri,
        heroUri = row.heroUri,
        heroBlurUri = row.heroBlurUri,
        logoUri = row.logoUri,
        screenshotUris = decodeStrings(row.screenshotsJson),
        screenshotFullUris = decodeStrings(row.screenshotsFullJson),
        dominantColor = row.dominantColor,
        heroBrightness = row.heroBrightness,
        source = row.source,
        fetchedAtMillis = row.fetchedAtMillis,
        criticScore = row.criticScore,
        communityScore = row.communityScore,
    )

    fun toEntity(metadata: GameMetadata, artBytes: Long, attempts: Int = 0): MetadataEntity = MetadataEntity(
        gameId = metadata.gameId,
        description = metadata.description,
        developer = metadata.developer,
        publisher = metadata.publisher,
        releaseDate = metadata.releaseDate,
        genresJson = encodeStrings(metadata.genres),
        coverUri = metadata.coverUri,
        squareUri = metadata.squareUri,
        heroUri = metadata.heroUri,
        heroBlurUri = metadata.heroBlurUri,
        logoUri = metadata.logoUri,
        screenshotsJson = encodeStrings(metadata.screenshotUris),
        screenshotsFullJson = encodeStrings(metadata.screenshotFullUris),
        dominantColor = metadata.dominantColor,
        heroBrightness = metadata.heroBrightness,
        source = metadata.source,
        status = MetadataStatus.OK,
        attempts = attempts,
        artBytes = artBytes,
        artEvicted = false,
        fetchedAtMillis = metadata.fetchedAtMillis,
        criticScore = metadata.criticScore,
        communityScore = metadata.communityScore,
    )

    fun statusRow(gameId: String, status: String, attempts: Int, now: Long): MetadataEntity = MetadataEntity(
        gameId = gameId,
        description = null,
        developer = null,
        publisher = null,
        releaseDate = null,
        genresJson = "[]",
        coverUri = null,
        squareUri = null,
        heroUri = null,
        heroBlurUri = null,
        logoUri = null,
        screenshotsJson = "[]",
        screenshotsFullJson = "[]",
        dominantColor = null,
        heroBrightness = null,
        source = null,
        status = status,
        attempts = attempts,
        artBytes = 0,
        artEvicted = false,
        fetchedAtMillis = now,
    )

    /** The local files a row's art points at: derivatives and screenshots. */
    fun artFiles(row: MetadataEntity): List<File> {
        val uris = listOfNotNull(row.coverUri, row.squareUri, row.heroUri, row.heroBlurUri, row.logoUri) +
            decodeStrings(row.screenshotsJson) + decodeStrings(row.screenshotsFullJson)
        return uris.mapNotNull(::localFile)
    }

    /** True when any file the row's art points at is gone. A missing folder answers for all of its files at once. */
    fun hasMissingArt(row: MetadataEntity, exists: (File) -> Boolean = File::exists): Boolean {
        val dirs = HashMap<File?, Boolean>()
        return artFiles(row).any { file ->
            val dirPresent = dirs.getOrPut(file.parentFile) { file.parentFile?.let(exists) ?: true }
            !dirPresent || !exists(file)
        }
    }

    /** The row with its art forgotten (details kept), due again as soon as art is wanted. */
    fun withoutArt(row: MetadataEntity): MetadataEntity = row.copy(
        coverUri = null,
        squareUri = null,
        heroUri = null,
        heroBlurUri = null,
        logoUri = null,
        screenshotsJson = "[]",
        screenshotsFullJson = "[]",
        dominantColor = null,
        heroBrightness = null,
        artBytes = 0,
        fetchedAtMillis = IngestPolicy.ART_PENDING_FETCHED_AT,
    )

    /** The file a stored art uri points at, or null for one on the web. */
    fun localFile(uri: String): File? = when {
        uri.startsWith("/") -> File(uri)
        uri.startsWith("file:") -> Uri.parse(uri).path?.takeIf { it.isNotEmpty() }?.let(::File)
        else -> null
    }

    fun encodeStrings(values: List<String>): String = JSONArray(values).toString()

    fun decodeStrings(json: String): List<String> {
        val array = JSONArray(json)
        return (0 until array.length()).map { array.getString(it) }
    }

}
