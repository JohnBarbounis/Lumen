package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.library.withSharedSteamHistory
import dev.odinportal.lumen.core.session.PlayActivity
import dev.odinportal.lumen.core.session.PlaySession
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.shell.CollectionOrder
import dev.odinportal.lumen.home.ui.GameView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * The play figures agree wherever they show (QA 2026-12-05): Spotlight's Activity card said "Played this week 1h 40m" over
 * "All play time 54m"; a Steam game played from DroidDeck said "Today" in DroidDeck but "Never" in All; the Spotlight
 * header said "0m" where Activity said "Under a minute".
 */
class PlayFiguresTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 3)
    private fun at(hour: Int) = today.atStartOfDay(zone).plusHours(hour.toLong()).toInstant().toEpochMilli()
    private fun minutes(n: Long) = n * 60_000L

    // Portal 2 played only from DroidDeck; All shows GameNative's copy
    private val sessions = listOf(
        PlaySession("droiddeck:STEAM:620", at(9), at(9) + minutes(30)),
        PlaySession("droiddeck:STEAM:620", at(11), at(11) + minutes(10)),
        PlaySession("g1", at(12), at(12) + minutes(14)),
        // a game since removed from the library
        PlaySession("gone", at(13), at(13) + minutes(46)),
    )

    /** The library as the repository gives it: each game's play time from its sessions (`play_stats`), copies shared. */
    private fun library(): List<GameEntry> {
        fun stats(game: GameEntry): GameEntry {
            val mine = sessions.filter { it.gameId == game.id }
            return game.copy(lastPlayedAtMillis = mine.maxOfOrNull { it.startedAt }, totalPlayMillis = mine.sumOf { it.millis })
        }
        return withSharedSteamHistory(
            listOf(
                stats(fakeGame(0, GameSource.GAMENATIVE).copy(id = "gamenative:STEAM:620", title = "Portal 2", installState = InstallState.NOT_INSTALLED)),
                stats(fakeGame(0, GameSource.DROIDDECK).copy(id = "droiddeck:STEAM:620", title = "Portal 2", installState = InstallState.UNKNOWN)),
                stats(fakeGame(1)),
                fakeGame(2),
            ),
        )
    }

    @Test
    fun thisWeekNeverExceedsAllPlayTime() {
        val games = oneCopyPerGame(library().map { GameView(it, null) })
        val activity = PlayActivity.from(sessions, today, zone, shownGameIdFor(games))
        val stats = cardInfo(SpotlightCard.ACTIVITY, games, activity).stats.toMap()

        // every session here is this week: the two figures are the same sessions
        assertEquals("54m", stats["PLAYED THIS WEEK"])
        assertEquals("54m", stats["ALL PLAYTIME"])
        // DroidDeck's sessions count for the copy All shows (GameNative's), so the month row's tiles add up to its total
        assertEquals(mapOf("gamenative:STEAM:620" to minutes(40), "g1" to minutes(14)), activity.monthByGame)
        assertEquals(2, activity.facts.getValue("gamenative:STEAM:620").count)
    }

    @Test
    fun allShowsBothCopiesHistoryInItsHeaderFiltersAndSorts() {
        val games = oneCopyPerGame(library().map { GameView(it, null) })
        val portal = games.single { it.title == "Portal 2" }
        assertEquals("gamenative:STEAM:620", portal.id)
        assertEquals(at(11), portal.entry.lastPlayedAtMillis)
        assertEquals("40m", formatPlaytime(portal.entry.totalPlayMillis))

        assertTrue(HomeFilter.RECENT.matches(portal))
        assertFalse(HomeFilter.UNPLAYED.matches(portal))
        assertEquals(listOf("Game 1", "Portal 2"), HomeFilter.RECENT.order(games.filter(HomeFilter.RECENT::matches)).map { it.title })
        // the DroidDeck tab's copy says the same
        val droidDeck = library().single { it.id == "droiddeck:STEAM:620" }
        assertEquals(portal.entry.lastPlayedAtMillis to portal.entry.totalPlayMillis, droidDeck.lastPlayedAtMillis to droidDeck.totalPlayMillis)
    }

    @Test
    fun playTimeHasOneWording() {
        assertEquals("Not played", formatPlaytime(0))
        assertEquals("Under a minute", formatPlaytime(500))
        assertEquals("Under a minute", formatPlaytime(59_000))
        assertEquals(playHours(500), formatPlaytime(500))
        assertEquals("1m", formatPlaytime(60_000))
        assertEquals("1h 30m", formatPlaytime(minutes(90)))
    }
}
