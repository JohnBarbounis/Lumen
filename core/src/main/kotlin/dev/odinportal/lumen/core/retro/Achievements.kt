package dev.odinportal.lumen.core.retro

data class AchievementInfo(
    val apiName: String,
    val name: String,
    val description: String,
    val iconUrl: String?,
    val iconGrayUrl: String?,
    val hidden: Boolean,
    val percent: Double?,
    val points: Int? = null,
)

data class GameAchievement(val info: AchievementInfo, val unlocked: Boolean, val unlockedAtSeconds: Long, val hardcore: Boolean = false)
data class GameAchievements(val items: List<GameAchievement>, val playerKnown: Boolean, val playerError: String?)
