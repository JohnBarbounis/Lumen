package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.core.retro.GameAchievement
import dev.odinportal.lumen.core.retro.AchievementInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class AchievementsHubTest {
    private fun achievement(name: String, percent: Double, unlockedAt: Long?) =
        GameAchievement(AchievementInfo(name, name, "", null, null, false, percent), unlockedAt != null, unlockedAt ?: 0L)

    private val aimlabs = AchievementSet("g1", 1, "Aimlabs", listOf(achievement("First shot", 80.0, 100), achievement("Sharp", 3.0, 300), achievement("Ace", 1.0, null)))
    private val apex = AchievementSet("g2", 2, "Apex", listOf(achievement("Win", 10.0, 200), achievement("Champion", 2.0, 250)))

    @Test
    fun theSortsOrderTheGames() {
        assertEquals(listOf("Apex", "Aimlabs"), HubSort.MOST_COMPLETE.apply(listOf(aimlabs, apex)).map { it.title })
        assertEquals(listOf("Aimlabs", "Apex"), HubSort.LAST_UNLOCKED.apply(listOf(apex, aimlabs)).map { it.title })
        assertEquals(listOf("Aimlabs", "Apex"), HubSort.NAME.apply(listOf(apex, aimlabs)).map { it.title })
    }
}
