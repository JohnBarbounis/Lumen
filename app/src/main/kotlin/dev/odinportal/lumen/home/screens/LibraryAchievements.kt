package dev.odinportal.lumen.home.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.odinportal.lumen.home.ui.lumenDropShadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.testTag
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.ui.LumenIconImage
import kotlin.math.roundToInt

const val LIBRARY_ACHIEVEMENTS_TAG = "library:achievements"

/** One game's achievements as Collection shows them. */
data class LibraryAchievementCount(val unlocked: Int, val total: Int) {
    val complete: Boolean get() = total > 0 && unlocked >= total

    /** The bar's share, 0..1. */
    val share: Float get() = if (total <= 0) 0f else (unlocked.toFloat() / total).coerceIn(0f, 1f)

    /** Selene's `{0:0}%`: the whole percent, rounded. */
    val percentText: String get() = "${(share * 100f).roundToInt()}%"
}

/** [gameId]'s achievements from what the hub has read, or null (Selene hides the block without data). */
fun libraryAchievements(sets: List<AchievementSet>, gameId: String?): LibraryAchievementCount? {
    if (gameId == null) return null
    val set = sets.firstOrNull { it.gameId == gameId } ?: return null
    return if (set.total > 0) LibraryAchievementCount(set.unlocked, set.total) else null
}

/** Selene: hidden 150 ms after each game, then in, linearly, by 450 ms (`Main.xaml` Binding.TargetUpdated). */
private const val FADE_HOLD_MILLIS = 150
private const val FADE_IN_MILLIS = 300

/**
 * Selene's Collection achievements block (`Main.xaml:192-268`), bottom right above the covers: a 52 trophy disc (gold
 * once every one is earned), then ACHIEVEMENTS, the count large with "/ total" beside it, the percent on the right, and
 * a 6-high glowing bar, 250 wide.
 */
@Composable
internal fun LibraryAchievements(controller: ShellController, game: State<GameView?>, modifier: Modifier = Modifier) {
    val gameId = game.value?.id ?: return
    val totals by detailsAchievements(controller, gameId)
    val count = totals?.let { LibraryAchievementCount(it.first, it.second) } ?: return
    val reduced = Lumen.motion.reduced
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(gameId) {
        if (reduced) return@LaunchedEffect alpha.snapTo(1f)
        alpha.snapTo(0f)
        alpha.animateTo(1f, tween(FADE_IN_MILLIS, FADE_HOLD_MILLIS, LinearEasing))
    }
    AchievementsBlock(count, modifier.testTag(LIBRARY_ACHIEVEMENTS_TAG).graphicsLayer { this.alpha = alpha.value })
}

@Composable
private fun AchievementsBlock(count: LibraryAchievementCount, modifier: Modifier) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val gold = colors.fixed.gold
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(52.su)
                .background(if (count.complete) gold.copy(alpha = 0x33 / 255f) else colors.ink15, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            LumenIconImage(LumenIcon.ACHIEVEMENTS, if (count.complete) gold else colors.accent, Modifier.size(28.su))
        }
        Spacer(Modifier.width(16.su))
        Column(Modifier.width(250.su)) {
            LText("ACHIEVEMENTS", type.microCaps)
            Box(Modifier.fillMaxWidth().padding(top = 2.su)) {
                Row(Modifier.align(Alignment.BottomStart), verticalAlignment = Alignment.Bottom) {
                    LText("${count.unlocked}", type.figure)
                    LText(" / ${count.total}", type.bodyLarge.copy(fontSize = scale.sp(20f)), Modifier.padding(bottom = 3.su), color = colors.ink60)
                }
                LText(count.percentText, type.chip, Modifier.align(Alignment.BottomEnd).padding(bottom = 4.su), color = colors.ink90)
            }
            val bar = Lumen.shapes.chip
            Box(Modifier.padding(top = 8.su).fillMaxWidth().height(6.su).background(colors.ink25, bar)) {
                if (count.share > 0f) {
                    Box(
                        Modifier
                            .fillMaxWidth(count.share)
                            .height(6.su)
                            .lumenDropShadow(bar, Shadow(radius = scale.dp(10f), color = colors.accent, alpha = 0.7f))
                            .background(colors.accent, bar),
                    )
                }
            }
        }
    }
}
