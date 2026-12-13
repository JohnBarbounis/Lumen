package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.core.session.SessionFacts
import dev.odinportal.lumen.core.retro.GameAchievement
import dev.odinportal.lumen.core.retro.AchievementInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The focused game's lines on Activity: few, whole, never repeating what the numbers above say. */
class ActivityPanelTest {
    private fun trophies(unlocked: Int, total: Int) = AchievementSet(
        "g1",
        1,
        "Game",
        List(total) { GameAchievement(AchievementInfo("a$it", "a$it", "", null, null, false, 50.0), it < unlocked, 0L) },
    )

    @Test
    fun aPlayedGameSaysWhenAndItsSessionsThenWhatItIs() {
        val lines = activityPanelLines(
            lastPlayed = "today",
            sessions = SessionFacts(count = 12, longestMillis = 24 * 60_000L, averageMillis = 2 * 60_000L),
            genres = listOf("Role-playing (RPG)", "Turn-based strategy (TBS)", "Adventure"),
            releaseYear = "2023",
            trophies = null,
        )
        assertEquals(listOf(listOf("Last played today", "12 sessions", "longest 24m"), listOf("Role-playing", "Turn-based strategy", "2023")), lines.map { it.parts })
        assertFalse("the average follows from the time and the count", lines.flatMap { it.parts }.any { "each" in it })
        assertFalse("where it's from shows on its cover", lines.flatMap { it.parts }.contains("Android"))
    }

    @Test
    fun oneSessionHasNoLongest() {
        val lines = activityPanelLines("yesterday", SessionFacts(1, 600_000L, 600_000L), emptyList(), null, null)
        assertEquals(listOf("Last played yesterday", "1 session"), lines.single().parts)
    }

    @Test
    fun trophiesComeBeforeWhatItIsAndThePanelKeepsToTwoLines() {
        val lines = activityPanelLines("today", SessionFacts(3, 1, 1), listOf("Adventure"), "2018", trophies(35, 100))
        assertEquals(2, lines.size)
        assertEquals(listOf("35 of 100 trophies"), lines[1].parts)
        assertEquals(TrophyGrade.GOLD, lines[1].trophy)
    }

    @Test
    fun aGameNeverPlayedSaysWhatItIs() {
        val lines = activityPanelLines(null, null, listOf("Puzzle"), "2016", null)
        assertEquals(listOf(listOf("Puzzle", "2016")), lines.map { it.parts })
        assertTrue(activityPanelLines(null, null, emptyList(), null, null).isEmpty())
    }

    @Test
    fun linesKeepWholePartsAndNeverStartWithASeparator() {
        val parts = listOf("Role-playing", "Turn-based strategy", "2023")
        assertEquals("Role-playing  ·  Turn-based strategy  ·  2023", fitParts(parts) { true })
        assertEquals("Role-playing  ·  Turn-based strategy", fitParts(parts) { it.length <= 40 })
        assertEquals("the first part alone (ellipsised) when nothing fits", "Role-playing", fitParts(parts) { false })
        assertEquals("", fitParts(emptyList()) { true })
        listOf(10, 20, 30, 40, 50).forEach { room ->
            val line = fitParts(parts) { it.length <= room }
            assertFalse(line.startsWith(PANEL_SEPARATOR.trim()) || line.trimEnd().endsWith("·"))
        }
    }

    @Test
    fun genresLoseTheirBracketedShortForm() {
        assertEquals("Role-playing", shortGenre("Role-playing (RPG)"))
        assertEquals("Hack and slash/Beat 'em up", shortGenre("Hack and slash/Beat 'em up"))
        assertEquals("Point-and-click", shortGenre("Point-and-click"))
    }
}
