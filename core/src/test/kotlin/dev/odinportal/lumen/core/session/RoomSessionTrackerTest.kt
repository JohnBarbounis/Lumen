package dev.odinportal.lumen.core.session

import android.app.usage.UsageEvents
import dev.odinportal.lumen.core.db.LumenDatabase
import dev.odinportal.lumen.core.db.SessionEndReason
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomSessionTrackerTest {
    private lateinit var db: LumenDatabase
    private val usage = FakeUsageAccess()

    @Before
    fun setUp() {
        db = LumenDatabase.createInMemory(RuntimeEnvironment.getApplication())
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun launchOpensSessionAndResumeClosesIt() = runBlocking {
        val tracker = tracker(usageAccess = null)

        tracker.onGameLaunched(game("a"), atMillis = 1_000)
        assertNull(db.sessionDao().sessionsFor("a").single().endedAt)

        val ended = tracker.onLumenResumed(atMillis = 61_000, runningGameId = null)

        assertEquals(listOf(EndedSession("a", 60_000L)), ended)
        val session = db.sessionDao().sessionsFor("a").single()
        assertEquals(61_000L, session.endedAt)
        assertEquals(SessionEndReason.LUMEN_RESUMED, session.endReason)
        assertEquals(60_000L, db.sessionDao().playStats("a")!!.totalPlayMillis)
    }

    @Test
    fun goingBackToTheRunningGameContinuesItsSessionWithoutThePausedTime() = runBlocking {
        val tracker = tracker(usageAccess = null)

        tracker.onGameLaunched(game("a"), atMillis = 0)
        // 10 min played, then Lumen in front (double-Home pause) for 5 min
        assertEquals(emptyList<EndedSession>(), tracker.onLumenResumed(atMillis = 600_000, runningGameId = "a"))
        tracker.onGameResumed(game("a"), atMillis = 900_000)
        // 20 min more, then Lumen again for a while
        assertEquals(emptyList<EndedSession>(), tracker.onLumenResumed(atMillis = 2_100_000, runningGameId = "a"))
        tracker.onGameResumed(game("a"), atMillis = 2_400_000)
        // 1 min more, then the game ends
        tracker.onGameHidden(atMillis = 2_460_000)

        val ended = tracker.onGameEnded("a", atMillis = 2_500_000)

        assertEquals(EndedSession("a", 1_860_000L), ended)
        val session = db.sessionDao().sessionsFor("a").single()
        assertEquals(1_860_000L, session.endedAt)
        assertEquals(SessionEndReason.GAME_ENDED, session.endReason)
        assertEquals(1, db.sessionDao().playStats("a")!!.sessionCount)
    }

    @Test
    fun theGameComingToTheFrontByItselfCountsAgain() = runBlocking {
        val tracker = tracker(usageAccess = null)

        tracker.onGameLaunched(game("a"), atMillis = 0)
        tracker.onGameHidden(atMillis = 60_000)
        // back through recents, not through Lumen
        tracker.onGameInFront("pkg.a", atMillis = 120_000)
        tracker.onGameInFront("pkg.a", atMillis = 150_000)
        val ended = tracker.onLumenResumed(atMillis = 180_000, runningGameId = null)

        assertEquals(listOf(EndedSession("a", 120_000L)), ended)
    }

    @Test
    fun screenOffStopsPlaytimeUntilTheSameGameReturns() = runBlocking {
        val tracker = tracker(usageAccess = null)
        tracker.onGameLaunched(game("a"), 0)
        tracker.onScreenOff(60_000)
        tracker.onGameInFront("pkg.a", 120_000)
        assertEquals(60_000L, tracker.openPlayedMillis("pkg.a", 180_000))

        tracker.onScreenOn(300_000, "pkg.a")
        assertEquals(EndedSession("a", 120_000), tracker.onGameEnded("a", 360_000))
    }

    @Test
    fun wakingDoesNotResumeAnAlreadyHiddenOrDifferentGame() = runBlocking {
        val tracker = tracker(usageAccess = null)
        tracker.onGameLaunched(game("a"), 0)
        tracker.onGameHidden(60_000)
        tracker.onScreenOff(90_000)
        tracker.onScreenOn(300_000, "pkg.a")
        assertEquals(60_000L, tracker.openPlayedMillis("pkg.a", 360_000))

        tracker.onGameInFront("pkg.a", 360_000)
        tracker.onScreenOff(420_000)
        tracker.onScreenOn(600_000, "pkg.other")
        assertEquals(120_000L, tracker.openPlayedMillis("pkg.a", 660_000))
    }

    @Test
    fun anOpenSessionCountsInThePlayFiguresWithTheTimeSoFar() = runBlocking {
        val tracker = tracker(usageAccess = null)

        tracker.onGameLaunched(game("a"), atMillis = 0)
        tracker.onLumenResumed(atMillis = 300_000, runningGameId = "a")

        assertEquals(300_000L, db.sessionDao().playStats("a")!!.totalPlayMillis)
        assertEquals(OpenSession("a", "pkg.a", "ANDROID_NATIVE", 0L), tracker.openSession())
    }

    @Test
    fun theInGamePanelCountsOnlyTheTimeInFrontSoFar() = runBlocking {
        val tracker = tracker(usageAccess = null)

        tracker.onGameLaunched(game("a"), atMillis = 0)
        tracker.onGameEnded("a", atMillis = 120_000)
        tracker.onGameLaunched(game("b"), atMillis = 200_000)
        // 5 min in front, 10 min paused in Lumen, back in the game for 1 min so far
        tracker.onLumenResumed(atMillis = 500_000, runningGameId = "b")
        tracker.onGameResumed(game("b"), atMillis = 1_100_000)

        assertEquals(360_000L, tracker.openPlayedMillis("pkg.b", nowMillis = 1_160_000))
        assertNull(tracker.openPlayedMillis("pkg.a", nowMillis = 1_160_000))
        assertEquals(
            listOf(PlaySession("a", 0, 120_000), PlaySession("b", 200_000, 560_000)),
            tracker.playedSessions(nowMillis = 1_160_000),
        )
        // while paused nothing more counts
        tracker.onLumenResumed(atMillis = 1_160_000, runningGameId = "b")
        assertEquals(360_000L, tracker.openPlayedMillis("pkg.b", nowMillis = 9_000_000))
    }

    @Test
    fun resumingAGameWithNoOpenSessionStartsOne() = runBlocking {
        val tracker = tracker(usageAccess = null)

        tracker.onGameLaunched(game("a"), atMillis = 0)
        tracker.onGameResumed(game("b"), atMillis = 50_000)

        assertEquals(SessionEndReason.SUPERSEDED, db.sessionDao().sessionsFor("a").single().endReason)
        assertEquals(listOf("b"), db.sessionDao().openSessions().map { it.gameId })
    }

    @Test
    fun usageStatsReplaceLumensCountForTheWholeContinuedSession() = runBlocking {
        usage.foreground = 700_000
        val tracker = tracker(usageAccess = usage)

        tracker.onGameLaunched(game("a"), atMillis = 1_000)
        tracker.onLumenResumed(atMillis = 600_000, runningGameId = "a")
        tracker.onGameResumed(game("a"), atMillis = 900_000)
        val ended = tracker.onGameEnded("a", atMillis = 1_200_000)

        assertEquals(EndedSession("a", 700_000L), ended)
        assertEquals(listOf(Triple("pkg.a", 1_000L, 1_200_000L)), usage.queries)
    }

    @Test
    fun foregroundTimeStopsWhenTheGameDiedOnScreen() {
        // a crash: RESUMED then STOPPED with no PAUSED (Android turns the destroy of a visible activity into STOPPED)
        val events = sequenceOf(
            event(2_000, RESUMED, "pkg.a", "Main"),
            event(12_000, STOPPED, "pkg.a", "Main"),
            event(12_100, RESUMED, "lumen", "Home"),
        )

        assertEquals(10_000L, ForegroundTime.sum(events, "pkg.a", 1_000, 90_000))
    }

    @Test
    fun foregroundTimeExcludesSleepAndLockScreenWithoutActivityPause() {
        val events = sequenceOf(
            event(1_000, RESUMED, "pkg.a", "Main"),
            event(11_000, UsageEvents.Event.SCREEN_NON_INTERACTIVE, "android", null),
            event(50_000, UsageEvents.Event.KEYGUARD_SHOWN, "android", null),
            event(60_000, UsageEvents.Event.SCREEN_INTERACTIVE, "android", null),
            event(70_000, UsageEvents.Event.KEYGUARD_HIDDEN, "android", null),
            event(80_000, PAUSED, "pkg.a", "Main"),
        )
        assertEquals(20_000L, ForegroundTime.sum(events, "pkg.a", 0, 90_000))
    }

    @Test
    fun anAppIsGoneOnlyWhenItsActivityDiedOnScreen() {
        val toBackground = sequenceOf(
            event(2_000, RESUMED, "pkg.a", "Main"),
            event(9_000, PAUSED, "pkg.a", "Main"),
            event(9_500, STOPPED, "pkg.a", "Main"),
        )
        val diedOnScreen = sequenceOf(
            event(2_000, RESUMED, "pkg.a", "Main"),
            event(9_000, STOPPED, "pkg.a", "Main"),
        )
        val diedThenStartedAgain = diedOnScreen + event(20_000, RESUMED, "pkg.a", "Main")
        val shutDown = toBackground + event(30_000, SHUTDOWN, "android", null)

        assertEquals(true, OpenActivities.stillOpen(toBackground, "pkg.a"))
        assertEquals(false, OpenActivities.stillOpen(diedOnScreen, "pkg.a"))
        assertEquals(true, OpenActivities.stillOpen(diedThenStartedAgain, "pkg.a"))
        assertEquals(false, OpenActivities.stillOpen(shutDown, "pkg.a"))
        assertNull(OpenActivities.stillOpen(sequenceOf(event(5_000, RESUMED, "pkg.other", "X")), "pkg.a"))
    }

    @Test
    fun resumeWithoutOpenSessionDoesNothing() = runBlocking {
        val tracker = tracker(usageAccess = null)

        tracker.onLumenResumed(atMillis = 5_000, runningGameId = null)

        assertTrue(db.sessionDao().openSessions().isEmpty())
        assertNull(db.sessionDao().playStats("a"))
    }

    @Test
    fun repeatedLaunchOfSameGameWithinWindowKeepsOneSession() = runBlocking {
        val tracker = tracker(usageAccess = null)

        tracker.onGameLaunched(game("a"), atMillis = 1_000)
        tracker.onGameLaunched(game("a"), atMillis = 3_000)

        val sessions = db.sessionDao().sessionsFor("a")
        assertEquals(1, sessions.size)
        assertEquals(1_000L, sessions.single().startedAt)
    }

    @Test
    fun launchingAnotherGameClosesTheOpenSession() = runBlocking {
        val tracker = tracker(usageAccess = null)

        tracker.onGameLaunched(game("a"), atMillis = 1_000)
        tracker.onGameLaunched(game("b"), atMillis = 20_000)

        val first = db.sessionDao().sessionsFor("a").single()
        assertEquals(20_000L, first.endedAt)
        assertEquals(SessionEndReason.SUPERSEDED, first.endReason)
        assertEquals(listOf("b"), db.sessionDao().openSessions().map { it.gameId })
    }

    @Test
    fun clockGoingBackwardsYieldsZeroDuration() = runBlocking {
        val tracker = tracker(usageAccess = null)

        tracker.onGameLaunched(game("a"), atMillis = 100_000)
        tracker.onLumenResumed(atMillis = 40_000, runningGameId = null)

        val session = db.sessionDao().sessionsFor("a").single()
        assertEquals(100_000L, session.endedAt)
        assertEquals(0L, db.sessionDao().playStats("a")!!.totalPlayMillis)
    }

    @Test
    fun absurdDurationIsCapped() = runBlocking {
        val tracker = tracker(usageAccess = null)
        val threeDays = 3L * 24 * 60 * 60 * 1000

        tracker.onGameLaunched(game("a"), atMillis = 0)
        tracker.onLumenResumed(atMillis = threeDays, runningGameId = null)

        val session = db.sessionDao().sessionsFor("a").single()
        assertEquals(RoomSessionTracker.MAX_SESSION_MILLIS, session.endedAt)
        assertEquals(SessionEndReason.CAPPED, session.endReason)
    }

    @Test
    fun usageStatsForegroundTimeBecomesTheSessionLength() = runBlocking {
        usage.foreground = 29_000
        val tracker = tracker(usageAccess = usage)

        tracker.onGameLaunched(game("a"), atMillis = 1_000)
        tracker.onLumenResumed(atMillis = 90_000, runningGameId = null)

        val session = db.sessionDao().sessionsFor("a").single()
        assertEquals(30_000L, session.endedAt)
        assertEquals(SessionEndReason.USAGE_STATS, session.endReason)
        assertEquals(listOf(Triple("pkg.a", 1_000L, 90_000L)), usage.queries)
    }

    @Test
    fun foregroundTimeLongerThanTheSessionIsIgnored() = runBlocking {
        usage.foreground = 200_000
        val tracker = tracker(usageAccess = usage)

        tracker.onGameLaunched(game("a"), atMillis = 1_000)
        tracker.onLumenResumed(atMillis = 90_000, runningGameId = null)

        assertEquals(90_000L, db.sessionDao().sessionsFor("a").single().endedAt)
    }

    @Test
    fun sessionFromBeforeTheCurrentBootEndsAtBootTime() = runBlocking {
        val tracker = RoomSessionTracker(db, null, Dispatchers.Unconfined, bootTimeMillis = { 50_000 })

        tracker.onGameLaunched(game("a"), atMillis = 1_000)
        tracker.onLumenResumed(atMillis = 400_000, runningGameId = null)

        val session = db.sessionDao().sessionsFor("a").single()
        assertEquals(50_000L, session.endedAt)
        assertEquals(SessionEndReason.REBOOTED, session.endReason)
    }

    @Test
    fun usageStatsAreQueriedOnlyUpToBootTimeForASessionFromBeforeTheBoot() = runBlocking {
        usage.foreground = 20_000
        val tracker = RoomSessionTracker(db, usage, Dispatchers.Unconfined, bootTimeMillis = { 50_000 })

        tracker.onGameLaunched(game("a"), atMillis = 1_000)
        tracker.onLumenResumed(atMillis = 400_000, runningGameId = null)

        assertEquals(21_000L, db.sessionDao().sessionsFor("a").single().endedAt)
        assertEquals(listOf(Triple("pkg.a", 1_000L, 50_000L)), usage.queries)
    }

    @Test
    fun foregroundTimeSumsResumedPausedPairsOfThePackage() {
        val events = sequenceOf(
            event(2_000, RESUMED, "pkg.a", "Main"),
            event(3_000, RESUMED, "pkg.other", "X"),
            event(10_000, PAUSED, "pkg.a", "Main"),
            event(20_000, RESUMED, "pkg.a", "Main"),
            event(25_000, RESUMED, "pkg.a", "Settings"),
            event(25_100, PAUSED, "pkg.a", "Main"),
            event(30_000, PAUSED, "pkg.a", "Settings"),
        )

        assertEquals(18_000L, ForegroundTime.sum(events, "pkg.a", 1_000, 90_000))
    }

    @Test
    fun foregroundTimeStopsAtShutdownOrAtTheLastEventBeforeAnUncleanStartup() {
        val cleanShutdown = sequenceOf(
            event(2_000, RESUMED, "pkg.a", "Main"),
            event(12_000, SHUTDOWN, "android", null),
            event(60_000, STARTUP, "android", null),
        )
        val powerLoss = sequenceOf(
            event(2_000, RESUMED, "pkg.a", "Main"),
            event(7_000, RESUMED, "pkg.other", "X"),
            event(60_000, STARTUP, "android", null),
        )

        assertEquals(10_000L, ForegroundTime.sum(cleanShutdown, "pkg.a", 1_000, 90_000))
        assertEquals(5_000L, ForegroundTime.sum(powerLoss, "pkg.a", 1_000, 90_000))
    }

    @Test
    fun foregroundTimeClosesAnOpenIntervalAtTheWindowEndAndIsNullWithoutEvidence() {
        val stillOpen = sequenceOf(event(80_000, RESUMED, "pkg.a", "Main"))

        assertEquals(10_000L, ForegroundTime.sum(stillOpen, "pkg.a", 1_000, 90_000))
        assertNull(ForegroundTime.sum(sequenceOf(event(5_000, RESUMED, "pkg.other", "X")), "pkg.a", 1_000, 90_000))
    }

    /** Regression (user, 2026-12-06): a launch that closed before the game started counts as no play, no last played. */
    @Test
    fun aFailedLaunchDropsOnlyTheSessionsItOpened() = runBlocking {
        val tracker = tracker(usageAccess = null)
        tracker.onGameLaunched(game("a"), atMillis = 1_000)
        tracker.onLumenResumed(atMillis = 3_601_000, runningGameId = null)
        tracker.onGameLaunched(game("b"), atMillis = 4_000_000)
        tracker.onLumenResumed(atMillis = 4_100_000, runningGameId = null)

        tracker.onGameLaunched(game("a"), atMillis = 5_000_000)
        tracker.onLumenResumed(atMillis = 5_012_700, runningGameId = null)
        tracker.onLaunchFailed("a", launchedAtMillis = 4_999_000)

        val left = db.sessionDao().sessionsFor("a")
        assertEquals(listOf(1_000L), left.map { it.startedAt })
        assertEquals(3_600_000L, db.sessionDao().playStats("a")!!.totalPlayMillis)
        assertEquals(1_000L, db.sessionDao().playStats("a")!!.lastPlayedAt)
        assertEquals(1, db.sessionDao().sessionsFor("b").size)
    }

    @Test
    fun aRestoredHistoryIsAddedWithoutDuplicatesAndKeepsWhatIsThere() = runBlocking {
        val tracker = tracker(usageAccess = null)
        tracker.onGameLaunched(game("a"), atMillis = 1_000)
        tracker.onLumenResumed(atMillis = 61_000, runningGameId = null)
        val backup = tracker.backUp()
        assertEquals(listOf(BackedUpSession("a", "pkg.a", "ANDROID_NATIVE", 1_000, 61_000, SessionEndReason.LUMEN_RESUMED)), backup)

        val more = backup + BackedUpSession("b", "pkg.b", "ANDROID_NATIVE", 100_000, 160_000)
        assertEquals(1, tracker.restore(more))
        assertEquals(0, tracker.restore(more))

        assertEquals(1, db.sessionDao().sessionsFor("a").size)
        assertEquals(60_000L, db.sessionDao().playStats("a")!!.totalPlayMillis)
        assertEquals(60_000L, db.sessionDao().playStats("b")!!.totalPlayMillis)
        assertEquals(100_000L, db.sessionDao().playStats("b")!!.lastPlayedAt)
    }

    private fun tracker(usageAccess: UsageAccess?) =
        RoomSessionTracker(db, usageAccess, Dispatchers.Unconfined, bootTimeMillis = { 0L })

    private fun event(time: Long, type: Int, packageName: String, className: String?) =
        UsageEventRecord(time, type, packageName, className)

    private fun game(id: String) = GameEntry(
        id = id,
        title = id,
        packageName = "pkg.$id",
        component = null,
        source = GameSource.ANDROID_NATIVE,
        lastPlayedAtMillis = null,
        totalPlayMillis = 0,
    )

    private class FakeUsageAccess : UsageAccess {
        var foreground: Long? = null
        val queries = mutableListOf<Triple<String, Long, Long>>()

        override fun isGranted() = true

        override fun foregroundMillis(packageName: String, fromMillis: Long, toMillis: Long): Long? {
            queries += Triple(packageName, fromMillis, toMillis)
            return foreground
        }
    }

    private companion object {
        const val RESUMED = UsageEvents.Event.ACTIVITY_RESUMED
        const val PAUSED = UsageEvents.Event.ACTIVITY_PAUSED
        const val STOPPED = UsageEvents.Event.ACTIVITY_STOPPED
        const val SHUTDOWN = UsageEvents.Event.DEVICE_SHUTDOWN
        const val STARTUP = UsageEvents.Event.DEVICE_STARTUP
    }
}
