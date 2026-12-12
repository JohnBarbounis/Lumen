package dev.odinportal.lumen.home.screens

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.lazy.rememberLazyListState
import dev.odinportal.lumen.home.ui.rememberSettingsRowSteps
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.rememberScreenFocus
import dev.odinportal.lumen.home.ui.SettingsItem
import dev.odinportal.lumen.home.ui.SettingsScreenFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

const val OFL_ASSET = "licenses/OFL.txt"
const val SOUND_CREDITS_ASSET = "third_party/CREDITS.txt"
const val APACHE_ASSET = "licenses/Apache-2.0.txt"
const val DISCORD_SDK_NOTICES_ASSET = "licenses/Discord-Social-SDK-License-Notices.txt"

/** Where game info for games that aren't on Steam comes from. RAWG's terms ask for credit with a link wherever its data is shown. */
const val GAME_INFO_CREDIT = "Game info from IGDB (via Playnite's service) and RAWG: details, backgrounds and screenshots for " +
    "games that aren't on Steam. https://www.igdb.com https://rawg.io"

/** GameNative's list asks for a link back wherever its data is reused. */
const val GAMENATIVE_COMPAT_CREDIT = "GameNative compatibility from GameNative's public compatibility list, built from players' " +
    "ratings in GameNative. https://github.com/GameNative/gamenative-compat"

fun readLicenseParagraphs(context: Context): List<String> = readAssetParagraphs(context, OFL_ASSET)

fun readAssetParagraphs(context: Context, asset: String): List<String> =
    context.assets.open(asset).bufferedReader().use { it.readText() }
        .split(Regex("\\n\\s*\\n"))
        .map { paragraph -> paragraph.lines().joinToString(" ") { it.trim() }.trim() }
        .filter { it.isNotEmpty() && it.any(Char::isLetter) }

@Composable
fun AboutScreen(controller: ShellController, entry: BackStackEntry) {
    val context = LocalContext.current
    val focus = rememberScreenFocus(entry)
    val license by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) { readLicenseParagraphs(context) }
    }
    val soundCredits by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) { readAssetParagraphs(context, SOUND_CREDITS_ASSET) }
    }
    val apacheLicense by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) { readAssetParagraphs(context, APACHE_ASSET) }
    }
    val discordNotices by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) { readAssetParagraphs(context, DISCORD_SDK_NOTICES_ASSET) }
    }

    val items = buildList {
        add(SettingsItem.Header("Lumen"))
        add(SettingsItem.Text("about:version", "Lumen ${controller.deps.versionName}", strong = true))
        add(SettingsItem.Text("about:summary", "MIT License."))
        add(SettingsItem.Header("Visual design"))
        add(
            SettingsItem.Text(
                "about:selene",
                "Lumen's look recreates Selene, the Playnite theme by Matthew Silva (mattxslv), used under the MIT License. " +
                    "Copyright (c) 2026 Matthew Silva.",
            ),
        )
        add(SettingsItem.Header("Font"))
        add(
            SettingsItem.Text(
                "about:font",
                "Noto Sans (Regular, Medium, SemiBold, Bold), copyright 2022 The Noto Project Authors, " +
                    "bundled unmodified under the SIL Open Font License 1.1. " +
                    "Pixelify Sans (Regular, SemiBold), copyright 2021 The Pixelify Sans Project Authors, and " +
                    "Nunito (Bold, digits only), copyright 2014 The Nunito Project Authors, bundled as static " +
                    "instances under the SIL Open Font License 1.1. Full text below.",
            ),
        )
        add(SettingsItem.Header("Game info"))
        add(SettingsItem.Text("about:game-info", GAME_INFO_CREDIT))
        add(SettingsItem.Text("about:compat", GAMENATIVE_COMPAT_CREDIT))
        add(SettingsItem.Header("Sounds"))
        soundCredits.forEachIndexed { index, paragraph -> add(SettingsItem.Text("sounds:$index", paragraph)) }
        add(SettingsItem.Header("QR codes"))
        add(
            SettingsItem.Text(
                "about:zxing",
                "The Steam sign-in QR code is drawn with ZXing core 3.5.4, copyright ZXing authors, " +
                    "bundled unmodified under the Apache License 2.0. Full text below.",
            ),
        )
        add(SettingsItem.Header("Frosted glass"))
        add(
            SettingsItem.Text(
                "about:haze",
                "The menus' frosted glass is drawn with Haze 2.2.0, copyright Christopher Banes and the Haze project " +
                    "contributors, bundled unmodified under the Apache License 2.0. Full text below.",
            ),
        )
        add(SettingsItem.Header("SIL Open Font License 1.1"))
        license.forEachIndexed { index, paragraph -> add(SettingsItem.Text("ofl:$index", paragraph)) }
        add(SettingsItem.Header("Apache License 2.0"))
        apacheLicense.forEachIndexed { index, paragraph -> add(SettingsItem.Text("apache:$index", paragraph)) }
        add(SettingsItem.Header("Discord Social SDK"))
        discordNotices.forEachIndexed { index, paragraph -> add(SettingsItem.Text("discord-sdk:$index", paragraph)) }
    }
    val firstKey = "about:version"

    InitialFocus(focus) { listOf(firstKey) }

    val listState = rememberLazyListState()
    val rowSteps = rememberSettingsRowSteps(items, focus, listState)
    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.UP, InputAction.DOWN -> rowSteps.move(action, listOf(firstKey))
            InputAction.LEFT, InputAction.RIGHT, InputAction.CONFIRM -> true
            else -> false
        }
    }
    ScreenHints(controller, entry, HintSet(left = listOf(Hint(InputAction.BACK, "Back")), right = emptyList()))

    SettingsScreenFrame(title = "About & credits", items = items, focus = focus, listState = listState)
}
