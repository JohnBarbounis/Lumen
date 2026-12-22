package dev.odinportal.lumen.core.session

import android.os.SystemClock
import dev.odinportal.lumen.core.db.LumenDatabase
import dev.odinportal.lumen.core.db.SessionEndReason
import dev.odinportal.lumen.core.db.SessionEntity
import dev.odinportal.lumen.core.library.GameEntry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * A session opens when Lumen launches a game and stays open until the game ends ([SessionTracker]). Lumen counts the
 * stretches the game is in front: each starts when Lumen launches or resumes the game (or sees its window come to the
 * front) and stops when Lumen or another app comes to the front. With usage access granted, the game's own RESUMED/PAUSED
 * pairs over the session replace that count. The closed session's `endedAt` is `startedAt` plus the time played. A session
 * that started before the current boot ends at the boot time at the latest. Pass `UsageAccess.create(context)` as
 * [usageAccess] to enable the usage correction.
 */
class RoomSessionTracker(
    private val database: LumenDatabase,
    private val usageAccess: UsageAccess? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val bootTimeMillis: () -> Long = { System.currentTimeMillis() - SystemClock.elapsedRealtime() },
) : SessionTracker, PlayHistoryStore {
    private val sessions = database.sessionDao()
    private val mutex = Mutex()
    private var screenInteractive = true
    private var screenPausedSessionId: Long? = null

    override suspend fun onGameLaunched(game: GameEntry, atMillis: Long) {
        mutex.withLock {
            val open = sessions.openSessions()
            val isDuplicateLaunch = open.any { it.gameId == game.id && atMillis - it.startedAt in 0..DUPLICATE_LAUNCH_WINDOW_MS }
            if (isDuplicateLaunch) return
            open.forEach { close(it, atMillis, SessionEndReason.SUPERSEDED) }
            open(game, atMillis)
        }
    }

    override suspend fun onGameResumed(game: GameEntry, atMillis: Long) {
        mutex.withLock {
            val open = sessions.openSessions()
            val mine = open.firstOrNull { it.gameId == game.id }
            open.filter { it !== mine }.forEach { close(it, atMillis, SessionEndReason.SUPERSEDED) }
            if (mine == null) {
                open(game, atMillis)
            } else if (screenInteractive && mine.segmentStartedAt == null) {
                sessions.updateOpen(mine.id, mine.playedMillis, atMillis)
            }
        }
    }

    override suspend fun onGameInFront(packageName: String, atMillis: Long) {
        mutex.withLock {
            if (!screenInteractive) return
            val session = sessions.openSessions().firstOrNull { it.packageName == packageName } ?: return
            if (session.segmentStartedAt == null) sessions.updateOpen(session.id, session.playedMillis, atMillis)
        }
    }

    override suspend fun onGameHidden(atMillis: Long) {
        mutex.withLock {
            if (screenInteractive) sessions.openSessions().forEach { stopCounting(it, atMillis) }
        }
    }

    suspend fun onScreenOff(atMillis: Long) {
        mutex.withLock {
            if (!screenInteractive) return
            screenInteractive = false
            val open = sessions.openSessions()
            screenPausedSessionId = open.firstOrNull { it.segmentStartedAt != null }?.id
            open.forEach { stopCounting(it, atMillis) }
        }
    }

    suspend fun onScreenOn(atMillis: Long, foregroundPackage: String?) {
        mutex.withLock {
            if (screenInteractive) return
            screenInteractive = true
            val pausedId = screenPausedSessionId
            screenPausedSessionId = null
            val session = sessions.openSessions().firstOrNull {
                it.id == pausedId && it.packageName == foregroundPackage && it.segmentStartedAt == null
            } ?: return
            sessions.updateOpen(session.id, session.playedMillis, atMillis)
        }
    }

    override suspend fun onLumenResumed(atMillis: Long, runningGameId: String?): List<EndedSession> = mutex.withLock {
        sessions.openSessions().mapNotNull { session ->
            if (session.gameId == runningGameId) {
                stopCounting(session, atMillis)
                null
            } else {
                EndedSession(session.gameId, close(session, atMillis, SessionEndReason.LUMEN_RESUMED))
            }
        }
    }

    override suspend fun onGameEnded(gameId: String, atMillis: Long): EndedSession? = mutex.withLock {
        sessions.openSessions()
            .filter { it.gameId == gameId }
            .map { EndedSession(it.gameId, close(it, atMillis, SessionEndReason.GAME_ENDED)) }
            .maxByOrNull { it.playedMillis }
    }

    override suspend fun onLaunchFailed(gameId: String, launchedAtMillis: Long) {
        mutex.withLock { sessions.deleteSince(gameId, launchedAtMillis) }
    }

    override suspend fun openSession(): OpenSession? = mutex.withLock {
        sessions.openSessions().firstOrNull()?.let { OpenSession(it.gameId, it.packageName, it.source, it.startedAt) }
    }

    /**
     * Selene's Activity figures from every session, the open ones with the time played so far, each counted for the game
     * [gameIdFor] names (null leaves it out). The time per session is the same as the library's play time (`play_stats`).
     */
    suspend fun activity(
        today: java.time.LocalDate,
        zone: java.time.ZoneId,
        gameIdFor: (String) -> String? = { it },
    ): PlayActivity = withContext(ioDispatcher) {
        val closed = sessions.closedSessions().mapNotNull { session -> session.endedAt?.let { PlaySession(session.gameId, session.startedAt, it) } }
        val open = sessions.openSessions().map { PlaySession(it.gameId, it.startedAt, it.startedAt + it.playedMillis) }
        PlayActivity.from(closed + open, today, zone, gameIdFor)
    }

    /** Every session, the open ones running until [nowMillis]: which game was on screen when. */
    suspend fun sessions(nowMillis: Long): List<PlaySession> = withContext(ioDispatcher) {
        val closed = sessions.closedSessions().mapNotNull { session -> session.endedAt?.let { PlaySession(session.gameId, session.startedAt, it) } }
        closed + sessions.openSessions().map { PlaySession(it.gameId, it.startedAt, nowMillis) }
    }

    /**
     * Every session as long as its game was in front, the open ones with the stretch in front so far (to [nowMillis]):
     * the in-game panel's today's total.
     */
    suspend fun playedSessions(nowMillis: Long): List<PlaySession> = withContext(ioDispatcher) {
        val closed = sessions.closedSessions().mapNotNull { session -> session.endedAt?.let { PlaySession(session.gameId, session.startedAt, it) } }
        closed + sessions.openSessions().map { PlaySession(it.gameId, it.startedAt, it.startedAt + playedSoFar(it, nowMillis)) }
    }

    /** How long [packageName]'s open session has been in front so far, to [nowMillis]; null when it has none. */
    suspend fun openPlayedMillis(packageName: String, nowMillis: Long): Long? = withContext(ioDispatcher) {
        sessions.openSessions().firstOrNull { it.packageName == packageName }?.let { playedSoFar(it, nowMillis) }
    }

    override suspend fun backUp(): List<BackedUpSession> = withContext(ioDispatcher) {
        sessions.closedSessions().mapNotNull { s ->
            s.endedAt?.let { BackedUpSession(s.gameId, s.packageName, s.source, s.startedAt, it, s.endReason) }
        }
    }

    override suspend fun restore(sessions: List<BackedUpSession>): Int = mutex.withLock {
        withContext(ioDispatcher) {
            val added = PlayHistoryMerge.toAdd(this@RoomSessionTracker.sessions.allSessions(), sessions, System.currentTimeMillis())
            this@RoomSessionTracker.sessions.insertAll(
                added.map {
                    SessionEntity(
                        gameId = it.gameId,
                        packageName = it.packageName,
                        startedAt = it.startedAt,
                        endedAt = it.endedAt,
                        source = it.source,
                        endReason = it.endReason,
                    )
                },
            )
            added.size
        }
    }

    private fun playedSoFar(session: SessionEntity, nowMillis: Long): Long =
        session.playedMillis + (session.segmentStartedAt?.let { (nowMillis - it).coerceAtLeast(0) } ?: 0)

    private suspend fun open(game: GameEntry, atMillis: Long) {
        sessions.insert(
            SessionEntity(
                gameId = game.id,
                packageName = game.packageName,
                startedAt = atMillis,
                endedAt = null,
                source = game.source.name,
                endReason = null,
                playedMillis = 0,
                segmentStartedAt = atMillis.takeIf { screenInteractive },
            ),
        )
    }

    /** The game left the front: the stretch in front so far is banked. */
    private suspend fun stopCounting(session: SessionEntity, atMillis: Long) {
        val since = session.segmentStartedAt ?: return
        sessions.updateOpen(session.id, session.playedMillis + (atMillis - since).coerceAtLeast(0), null)
    }

    /** Closes [session]; returns how long the game was in front. */
    private suspend fun close(session: SessionEntity, atMillis: Long, reason: String): Long {
        val start = session.startedAt
        var end = atMillis
        var endReason = reason

        val bootAt = bootTimeMillis()
        if (start < bootAt && end > bootAt) {
            end = bootAt
            endReason = SessionEndReason.REBOOTED
        }
        val length = (end - start).coerceAtLeast(0)
        var played = session.playedMillis + (session.segmentStartedAt?.let { (end - it).coerceAtLeast(0) } ?: 0)
        val foreground = usageAccess?.let { access ->
            withContext(ioDispatcher) { access.foregroundMillis(session.packageName, start, end) }
        }
        if (foreground != null && foreground in 0..length) {
            played = foreground
            endReason = SessionEndReason.USAGE_STATS
        }
        played = played.coerceIn(0, length)
        if (played > MAX_SESSION_MILLIS) {
            played = MAX_SESSION_MILLIS
            endReason = SessionEndReason.CAPPED
        }
        sessions.close(session.id, start + played, endReason)
        return played
    }

    companion object {
        const val DUPLICATE_LAUNCH_WINDOW_MS = 10_000L
        const val MAX_SESSION_MILLIS = 12L * 60 * 60 * 1000
    }
}
