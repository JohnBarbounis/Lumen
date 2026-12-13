package dev.odinportal.lumen.core.metadata

import dev.odinportal.lumen.core.db.GameEntity
import dev.odinportal.lumen.core.db.MetadataEntity
import dev.odinportal.lumen.core.db.MetadataStatus
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.Integrations

object IngestPolicy {
    const val NOT_FOUND_RETRY_MS = 14L * 24 * 60 * 60 * 1000
    private const val ERROR_RETRY_BASE_MS = 15L * 60 * 1000
    private const val ERROR_RETRY_MAX_MS = 24L * 60 * 60 * 1000
    private const val LOGO_RETRY_BASE_MS = 24L * 60 * 60 * 1000
    const val LOGO_RETRY_MAX_MS = 30L * 24 * 60 * 60 * 1000

    /**
     * The fetch time stored on a row written without downloaded art (Game art off, or the art cleared): such a row is
     * fetched again as soon as art is wanted.
     */
    const val ART_PENDING_FETCHED_AT = 0L

    const val PAUSE_GAME_RUNNING = "A game is running"
    const val PAUSE_SCREEN_OFF = "Screen off"
    const val PAUSE_OFFLINE = "Offline"

    /** The player paused background downloads in Settings > Downloads ([dev.odinportal.lumen.core.settings.MediaDownloads.paused]). */
    const val PAUSE_USER = "Paused"

    /**
     * Evicted art is fetched back once the art on disk is under this share of the storage cap: well clear of the cap, so
     * bringing one game back never evicts another (no thrashing), and at once after Clear downloaded media.
     */
    const val EVICTED_REFETCH_SHARE = 0.8

    /**
     * Why ingest must wait (ADR-0017), or null when it may run: never while a game is in front, and with the screen off
     * only while charging.
     */
    fun pauseReason(gameInForeground: Boolean, screenOn: Boolean, charging: Boolean): String? = when {
        gameInForeground -> PAUSE_GAME_RUNNING
        !screenOn && !charging -> PAUSE_SCREEN_OFF
        else -> null
    }

    /**
     * Whether an automatic pass should fetch this game: never fetched, a miss or an icon-only result older than 14 days
     * (a provider may know it by then), a failure past its backoff, or a result stored without art once [artWanted].
     * Evicted art comes back once there is room for it ([roomForEvicted], see [EVICTED_REFETCH_SHARE]). A row waiting
     * for its art that failed to fetch it waits [errorBackoff] of its [pendingFailure] (kept in memory: the row itself
     * still holds the game's details).
     */
    fun isDue(
        row: MetadataEntity?,
        now: Long,
        artWanted: Boolean,
        roomForEvicted: Boolean = false,
        pendingFailure: PendingFailure? = null,
    ): Boolean {
        if (row == null) return true
        if (row.artEvicted) return artWanted && roomForEvicted
        return when (row.status) {
            MetadataStatus.NOT_FOUND -> now - row.fetchedAtMillis >= NOT_FOUND_RETRY_MS
            MetadataStatus.ERROR -> now - row.fetchedAtMillis >= errorBackoff(row.attempts)
            MetadataStatus.OK -> when {
                row.fetchedAtMillis == ART_PENDING_FETCHED_AT ->
                    artWanted && (pendingFailure == null || now - pendingFailure.atMillis >= errorBackoff(pendingFailure.attempts))
                row.source == MetadataProviders.LOCAL -> now - row.fetchedAtMillis >= NOT_FOUND_RETRY_MS
                else -> false
            }
            else -> false
        }
    }

    /**
     * Whether a matched game with art but no logo should look for one again: a provider may add it later (IGDB and
     * SteamGridDB are community-edited, Steam publishes new assets), and a logo a filter or an older build rejected must
     * not stay missing for good. [MetadataEntity.attempts] counts the looks that found nothing (it is otherwise 0 on an
     * OK row); they come 1, 2, 4, 8, 16 days apart, then every 30 days, counted from the fetch. Rows of the game's own
     * icon are fetched again whole every 14 days instead ([isDue]).
     */
    fun isLogoRetryDue(row: MetadataEntity, now: Long): Boolean {
        if (row.status != MetadataStatus.OK || row.artEvicted || row.logoUri != null) return false
        if (row.source == null || row.source == MetadataProviders.LOCAL) return false
        if (row.fetchedAtMillis == ART_PENDING_FETCHED_AT) return false
        return now >= logoRetryAt(row.fetchedAtMillis, row.attempts)
    }

    /** When the logo look after [attempts] fruitless ones is due, for art fetched at [fetchedAt]. */
    fun logoRetryAt(fetchedAt: Long, attempts: Int): Long {
        var at = fetchedAt
        for (i in 0..attempts.coerceAtLeast(0)) at += minOf(LOGO_RETRY_MAX_MS, LOGO_RETRY_BASE_MS shl i.coerceAtMost(10))
        return at
    }

    /** Failed fetches of a row waiting for its art: how many in a row, and when the last one was. */
    data class PendingFailure(val attempts: Int, val atMillis: Long)

    /**
     * How long a queue stopped by an unreachable network waits before trying again while Lumen stays in front: 2, 4, 8,
     * 16 minutes, then every 30. Lumen coming back to the front tries at once.
     */
    fun offlineRetryDelay(retries: Int): Long = minOf(OFFLINE_RETRY_MAX_MS, OFFLINE_RETRY_BASE_MS shl retries.coerceIn(0, 10))

    private const val OFFLINE_RETRY_BASE_MS = 2L * 60 * 1000
    private const val OFFLINE_RETRY_MAX_MS = 30L * 60 * 1000

    /** When a failed row ([MetadataStatus.ERROR]) is due again. */
    fun errorRetryAt(row: MetadataEntity): Long = row.fetchedAtMillis + errorBackoff(row.attempts)

    fun errorBackoff(attempts: Int): Long =
        minOf(ERROR_RETRY_MAX_MS, ERROR_RETRY_BASE_MS shl (attempts - 1).coerceIn(0, 10))

    /**
     * Apps a streaming host lists that aren't games: Sunshine's defaults (Desktop, Steam Big Picture), GameStream's and
     * Apollo's, and the usual power and input entries. Looked up by name, "Desktop" finds an unrelated indie game.
     */
    private val STREAM_HOST_APPS = setOf(
        "desktop", "virtual desktop", "steam big picture", "big picture", "remote input", "remote monitor", "mstsc",
        "shutdown pc", "shut down pc", "sleep pc", "restart pc", "reboot pc", "hibernate pc", "lock pc",
    )

    /** A Moonlight entry named [title] that is one of the host's own apps, not a game: it gets no store lookup. */
    fun isStreamHostApp(source: String, title: String): Boolean =
        source == GameSource.MOONLIGHT.name &&
            title.trim().lowercase().replace(Regex("\\s+"), " ") in STREAM_HOST_APPS

    /** A host app ([isStreamHostApp]) whose [row] still holds a store's data, from before such apps were skipped. */
    fun isStaleStreamHostApp(source: String, title: String, row: MetadataEntity?): Boolean =
        isStreamHostApp(source, title) && row?.source != null && row.source != MetadataProviders.LOCAL

    /** The Steam appid a source already knows: GameNative and DroidDeck Steam entries carry it as their app id. */
    fun steamAppIdOf(game: GameEntity): Int? {
        val source = runCatching { GameSource.valueOf(game.source) }.getOrNull() ?: return null
        val (idKey, sourceKey) = when (source) {
            GameSource.GAMENATIVE -> Integrations.GAMENATIVE_EXTRA_APP_ID to Integrations.GAMENATIVE_EXTRA_GAME_SOURCE
            GameSource.DROIDDECK -> Integrations.DROIDDECK_EXTRA_APP_ID to Integrations.DROIDDECK_EXTRA_GAME_SOURCE
            else -> return null
        }
        val gameSource = game.launchExtras[sourceKey] ?: if (source == GameSource.DROIDDECK) "STEAM" else null
        if (gameSource != "STEAM") return null
        return game.launchExtras[idKey]?.trim()?.toLongOrNull()?.takeIf { it in 1..Int.MAX_VALUE }?.toInt()
    }
}
