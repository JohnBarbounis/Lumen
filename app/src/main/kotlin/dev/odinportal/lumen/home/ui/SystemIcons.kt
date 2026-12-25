package dev.odinportal.lumen.home.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.su

/** The shape a system's icon takes: Lumen's own silhouettes, no maker's logo. */
enum class SystemShape(
    /** The share of the square canvas the silhouette spans across, so a tall one sits as close to its name as a wide one. */
    val inkWidth: Float = 1f,
) { PAD, PAD_ROUND, HANDHELD_TALL(0.66f), HANDHELD_WIDE, CLAMSHELL(0.8f), DISC(0.92f), REMOTE(0.4f), JOYSTICK(0.82f), MONITOR }

/** What a platform icon is called where the player picks one (Game options > Platform > Icon). */
val SystemShape.label: String
    get() = when (this) {
        SystemShape.PAD -> "Classic controller"
        SystemShape.PAD_ROUND -> "Controller"
        SystemShape.HANDHELD_TALL -> "Pocket handheld"
        SystemShape.HANDHELD_WIDE -> "Handheld"
        SystemShape.CLAMSHELL -> "Dual screen"
        SystemShape.DISC -> "Disc"
        SystemShape.REMOTE -> "Motion remote"
        SystemShape.JOYSTICK -> "Arcade stick"
        SystemShape.MONITOR -> "PC"
    }

/**
 * The icon a platform the player names gets until they pick one (user, 2026-12-07): "Switch Ports" a handheld, "PS4"
 * a disc, "PC recomps" a monitor; a controller for a name that says nothing about a console.
 */
fun guessPlatformShape(name: String): SystemShape {
    val n = " " + name.lowercase().replace(Regex("[^a-z0-9]+"), " ") + " "
    fun has(vararg words: String) = words.any { n.contains(" $it ") || n.contains(" $it") && it.length > 3 }
    return when {
        has("3ds", "ds", "nds", "dual") -> SystemShape.CLAMSHELL
        has("switch", "nx", "ns", "vita", "psp", "deck", "handheld", "gba") -> SystemShape.HANDHELD_WIDE
        has("gameboy", "game boy", "gb", "gbc", "pocket") -> SystemShape.HANDHELD_TALL
        has("wii") -> SystemShape.REMOTE
        has("arcade", "mame", "neo", "fbneo") -> SystemShape.JOYSTICK
        has("pc", "windows", "steam", "dos", "computer") -> SystemShape.MONITOR
        has("ps2", "playstation 2") -> SystemShape.PAD_ROUND
        has("ps", "ps1", "ps2", "ps3", "ps4", "ps5", "playstation", "psx", "saturn", "dreamcast", "cd") -> SystemShape.DISC
        has("nes", "snes", "famicom", "genesis", "megadrive", "retro") -> SystemShape.PAD
        else -> SystemShape.PAD_ROUND
    }
}

/** A platform's icon: the one the player picked ([SystemShape] name), else [guessPlatformShape] from its name. */
fun platformShape(name: String, picked: String?): SystemShape =
    picked?.let { p -> SystemShape.entries.firstOrNull { it.name == p } } ?: guessPlatformShape(name)

/** A ROM system on the Platform stat: a short wordmark in Lumen's font, its full name spoken, and a silhouette. */
data class SystemBadge(val id: String, val short: String, val fullName: String, val shape: SystemShape)

private val SYSTEM_BADGES = listOf(
    SystemBadge("windows", "PC", "Windows PC", SystemShape.MONITOR),
    SystemBadge("nes", "NES", "Nintendo Entertainment System", SystemShape.PAD),
    SystemBadge("snes", "SNES", "Super Nintendo", SystemShape.PAD_ROUND),
    SystemBadge("n64", "N64", "Nintendo 64", SystemShape.PAD_ROUND),
    SystemBadge("gb", "GB", "Game Boy", SystemShape.HANDHELD_TALL),
    SystemBadge("gbc", "GBC", "Game Boy Color", SystemShape.HANDHELD_TALL),
    SystemBadge("gba", "GBA", "Game Boy Advance", SystemShape.HANDHELD_WIDE),
    SystemBadge("nds", "NDS", "Nintendo DS", SystemShape.CLAMSHELL),
    SystemBadge("n3ds", "3DS", "Nintendo 3DS", SystemShape.CLAMSHELL),
    SystemBadge("switch", "Switch", "Nintendo Switch", SystemShape.HANDHELD_WIDE),
    SystemBadge("gc", "GC", "Nintendo GameCube", SystemShape.PAD_ROUND),
    SystemBadge("wii", "Wii", "Wii", SystemShape.REMOTE),
    SystemBadge("psx", "PS1", "PlayStation", SystemShape.DISC),
    SystemBadge("ps2", "PS2", "PlayStation 2", SystemShape.PAD_ROUND),
    SystemBadge("ps3", "PS3", "PlayStation 3", SystemShape.DISC),
    SystemBadge("psp", "PSP", "PlayStation Portable", SystemShape.HANDHELD_WIDE),
    SystemBadge("megadrive", "MD", "Mega Drive / Genesis", SystemShape.PAD_ROUND),
    SystemBadge("mastersystem", "SMS", "Master System", SystemShape.PAD),
    SystemBadge("gamegear", "GG", "Game Gear", SystemShape.HANDHELD_WIDE),
    SystemBadge("segacd", "SCD", "Sega CD", SystemShape.DISC),
    SystemBadge("saturn", "SAT", "Sega Saturn", SystemShape.DISC),
    SystemBadge("dreamcast", "DC", "Dreamcast", SystemShape.DISC),
    SystemBadge("pcengine", "PCE", "PC Engine / TurboGrafx-16", SystemShape.PAD),
    SystemBadge("atari2600", "2600", "Atari 2600", SystemShape.JOYSTICK),
    SystemBadge("arcade", "Arcade", "Arcade", SystemShape.JOYSTICK),
    SystemBadge("ngp", "NGP", "Neo Geo Pocket", SystemShape.HANDHELD_WIDE),
    SystemBadge("wonderswan", "WS", "WonderSwan", SystemShape.HANDHELD_WIDE),
).associateBy { it.id }

/** The badge for a ROM's system id (`Emulation.EXTRA_SYSTEM`: "nes", "gbc", "psx"); null for one Lumen doesn't know. */
fun systemBadge(id: String?): SystemBadge? = id?.trim()?.lowercase()?.let(SYSTEM_BADGES::get)

internal const val SYSTEM_ICON_TAG = "stat:systemIcon"

/** The system's silhouette and wordmark, as tall as a stat's value line. */
@Composable
fun SystemStatLogo(badge: SystemBadge, sizeSu: Float = 28f) {
    val ink = Lumen.colors.ink
    Row(Modifier.testTag(SYSTEM_ICON_TAG), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width((sizeSu * badge.shape.inkWidth).su), contentAlignment = Alignment.Center) {
            GlyphIcon(sizeSu, Modifier.wrapContentWidth(unbounded = true)) { drawSystem(badge.shape, ink) }
        }
        Spacer(Modifier.width(6.su))
        LText(badge.short, Lumen.typography.bodyStrong)
    }
}

/** Draws [shape] filling the canvas in [color], screens and buttons cut out (draw it in a [GlyphIcon]). */
fun DrawScope.drawSystem(shape: SystemShape, color: Color) {
    val w = size.width
    val h = size.height
    val clear = BlendMode.Clear
    fun cross(cx: Float, cy: Float, reach: Float, arm: Float) {
        drawRect(Color.Black, Offset(cx - reach / 2f, cy - arm / 2f), Size(reach, arm), blendMode = clear)
        drawRect(Color.Black, Offset(cx - arm / 2f, cy - reach / 2f), Size(arm, reach), blendMode = clear)
    }
    fun hole(cx: Float, cy: Float, r: Float) = drawCircle(Color.Black, r, Offset(cx, cy), blendMode = clear)
    when (shape) {
        SystemShape.PAD -> {
            // a flat, square-cornered pad: cross on the left, two buttons on the right
            drawRoundRect(color, Offset(0f, h * 0.3f), Size(w, h * 0.4f), CornerRadius(w * 0.06f))
            cross(w * 0.22f, h * 0.5f, w * 0.2f, w * 0.07f)
            hole(w * 0.66f, h * 0.54f, w * 0.06f)
            hole(w * 0.82f, h * 0.54f, w * 0.06f)
            drawRect(Color.Black, Offset(w * 0.4f, h * 0.48f), Size(w * 0.1f, h * 0.04f), blendMode = clear)
        }
        SystemShape.PAD_ROUND -> drawGamepad(color)
        SystemShape.HANDHELD_TALL -> {
            drawRoundRect(color, Offset(w * 0.2f, h * 0.04f), Size(w * 0.6f, h * 0.92f), CornerRadius(w * 0.07f))
            drawRoundRect(Color.Black, Offset(w * 0.29f, h * 0.12f), Size(w * 0.42f, h * 0.34f), CornerRadius(w * 0.03f), blendMode = clear)
            cross(w * 0.36f, h * 0.68f, w * 0.17f, w * 0.06f)
            hole(w * 0.58f, h * 0.71f, w * 0.045f)
            hole(w * 0.68f, h * 0.63f, w * 0.045f)
        }
        SystemShape.HANDHELD_WIDE -> {
            drawRoundRect(color, Offset(0f, h * 0.27f), Size(w, h * 0.46f), CornerRadius(h * 0.17f))
            drawRoundRect(Color.Black, Offset(w * 0.27f, h * 0.34f), Size(w * 0.46f, h * 0.32f), CornerRadius(h * 0.03f), blendMode = clear)
            cross(w * 0.135f, h * 0.5f, w * 0.13f, w * 0.045f)
            hole(w * 0.83f, h * 0.53f, w * 0.04f)
            hole(w * 0.91f, h * 0.45f, w * 0.04f)
        }
        SystemShape.CLAMSHELL -> {
            // two halves on a hinge, a screen in each
            drawRoundRect(color, Offset(w * 0.14f, h * 0.05f), Size(w * 0.72f, h * 0.42f), CornerRadius(w * 0.06f))
            drawRoundRect(color, Offset(w * 0.14f, h * 0.53f), Size(w * 0.72f, h * 0.42f), CornerRadius(w * 0.06f))
            drawRoundRect(Color.Black, Offset(w * 0.3f, h * 0.12f), Size(w * 0.4f, h * 0.28f), CornerRadius(w * 0.02f), blendMode = clear)
            drawRoundRect(Color.Black, Offset(w * 0.33f, h * 0.6f), Size(w * 0.34f, h * 0.24f), CornerRadius(w * 0.02f), blendMode = clear)
            hole(w * 0.22f, h * 0.68f, w * 0.03f)
            hole(w * 0.78f, h * 0.68f, w * 0.03f)
        }
        SystemShape.DISC -> {
            drawCircle(color, w * 0.44f, Offset(w * 0.5f, h * 0.5f))
            drawCircle(Color.Black, w * 0.25f, Offset(w * 0.5f, h * 0.5f), style = Stroke(w * 0.035f), blendMode = clear)
            hole(w * 0.5f, h * 0.5f, w * 0.1f)
        }
        SystemShape.REMOTE -> {
            drawRoundRect(color, Offset(w * 0.36f, h * 0.04f), Size(w * 0.28f, h * 0.92f), CornerRadius(w * 0.1f))
            cross(w * 0.5f, h * 0.22f, w * 0.16f, w * 0.055f)
            hole(w * 0.5f, h * 0.42f, w * 0.06f)
            hole(w * 0.5f, h * 0.72f, w * 0.035f)
            hole(w * 0.5f, h * 0.83f, w * 0.035f)
        }
        SystemShape.JOYSTICK -> {
            drawRoundRect(color, Offset(w * 0.12f, h * 0.64f), Size(w * 0.76f, h * 0.3f), CornerRadius(w * 0.06f))
            drawLine(color, Offset(w * 0.42f, h * 0.66f), Offset(w * 0.42f, h * 0.3f), w * 0.09f, StrokeCap.Round)
            drawCircle(color, w * 0.15f, Offset(w * 0.42f, h * 0.22f))
            hole(w * 0.72f, h * 0.79f, w * 0.06f)
        }
        SystemShape.MONITOR -> {
            // a screen on a stand
            drawRoundRect(color, Offset(w * 0.04f, h * 0.14f), Size(w * 0.92f, h * 0.56f), CornerRadius(w * 0.05f))
            drawRoundRect(Color.Black, Offset(w * 0.11f, h * 0.21f), Size(w * 0.78f, h * 0.42f), CornerRadius(w * 0.02f), blendMode = clear)
            drawRect(color, Offset(w * 0.44f, h * 0.7f), Size(w * 0.12f, h * 0.12f))
            drawRoundRect(color, Offset(w * 0.28f, h * 0.8f), Size(w * 0.44f, h * 0.07f), CornerRadius(w * 0.03f))
        }
    }
}
