package dev.odinportal.lumen.home.ui

import androidx.compose.runtime.Immutable
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.home.images.LumenImages
import dev.odinportal.lumen.home.media.TrailerSource
import dev.odinportal.lumen.home.media.pickTrailerSource

private val LocalSchemes = setOf("file", "content", "android.resource", LumenImages.ICON_SCHEME)

/** [uri] if it names a file on the device (ingest derivatives, provider posters), else null: art is never fetched from the network. */
fun localArt(uri: String?): String? {
    if (uri.isNullOrBlank()) return null
    if (uri.startsWith("/")) return uri
    val scheme = uri.substringBefore("://", missingDelimiterValue = "")
    return uri.takeIf { scheme in LocalSchemes }
}

/** A library game with its ingested metadata, art resolved once (metadata derivatives first, then the source's own art). */
@Immutable
data class GameView(val entry: GameEntry, val meta: GameMetadata?) {
    val id: String get() = entry.id
    val title: String get() = entry.title

    val coverArt: String? = localArt(meta?.coverUri) ?: localArt(entry.artwork.coverUri)
    val heroArt: String? = localArt(meta?.heroUri) ?: localArt(entry.artwork.heroUri)
    val logoArt: String? = localArt(meta?.logoUri) ?: localArt(entry.artwork.logoUri)

    /** Spotlight tile: square art, else the cover, else the hero, cropped to the square. */
    val tileArt: String? = localArt(meta?.squareUri) ?: coverArt ?: heroArt
    val wideGridArt: String? = localArt(meta?.wideGridUri)
    val screenshots: List<String> = meta?.screenshotUris.orEmpty().mapNotNull(::localArt)

    /** The same screenshots at full size where one was kept (1920 x 1080), for anything drawn bigger than a thumbnail. */
    val screenshotsLarge: List<String> by lazy {
        val full = meta?.screenshotFullUris.orEmpty()
        meta?.screenshotUris.orEmpty().mapIndexedNotNull { index, thumb -> localArt(full.getOrNull(index)) ?: localArt(thumb) }
    }
    val trailer: TrailerSource? = meta?.trailers?.firstNotNullOfOrNull(::pickTrailerSource)
    val trailerPoster: String? = localArt(meta?.trailers?.firstOrNull()?.posterUri) ?: screenshots.firstOrNull() ?: heroArt
    val heroBrightness: Float? get() = meta?.heroBrightness

    /** Viewer items: the trailer first when there is one, then the screenshots. */
    val mediaCount: Int get() = (if (trailer != null) 1 else 0) + screenshots.size
}

/** Pairs every game with its metadata, reusing the previous [GameView] when neither changed. */
class GameViewCache {
    private var views = HashMap<String, GameView>()

    fun build(games: List<GameEntry>, metadata: Map<String, GameMetadata>): List<GameView> {
        val next = HashMap<String, GameView>(games.size * 2)
        val result = games.map { game ->
            val meta = metadata[game.id]
            val previous = views[game.id]
            val view = if (previous != null && previous.entry == game && previous.meta == meta) previous else GameView(game, meta)
            next[game.id] = view
            view
        }
        views = next
        return result
    }
}
