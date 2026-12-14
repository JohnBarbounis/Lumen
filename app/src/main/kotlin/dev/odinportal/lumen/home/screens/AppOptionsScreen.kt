package dev.odinportal.lumen.home.screens

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.core.library.GameIds
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.rememberScreenFocus
import dev.odinportal.lumen.home.ui.SettingsItem
import dev.odinportal.lumen.home.ui.SettingsScreenFrame
import dev.odinportal.lumen.home.ui.isFocusable
import dev.odinportal.lumen.home.ui.rememberSettingsRowSteps

@Composable
fun AppOptionsScreen(
    controller: ShellController,
    entry: BackStackEntry,
    packageName: String,
    label: String,
) {
    val pinnedApps by controller.deps.preferences.pinnedApps.collectAsStateWithLifecycle()
    val games by controller.deps.library.games.collectAsStateWithLifecycle()
    val hiddenGames by controller.deps.libraryActions.hiddenGames.collectAsStateWithLifecycle()
    val gameIds = remember(games, hiddenGames) {
        games.mapTo(HashSet()) { it.id } + hiddenGames.filterNot { it.isRemoved }.map { it.id }
    }
    val appId = GameIds.android(packageName)
    val appGame = remember(games, hiddenGames, appId) {
        (games + hiddenGames).firstOrNull { it.id == appId }
    }
    val isHidden = appGame?.isHidden == true
    val pinLabel = appPinLabel(packageName, gameIds, pinnedApps)
    val focus = rememberScreenFocus(entry)

    val items = buildList {
        add(
            SettingsItem.Action(
                key = "app-info",
                label = "App info",
                about = "Open Android's app details.",
                onActivate = { controller.openAppInfo(packageName, label) },
            ),
        )
        add(
            SettingsItem.Toggle(
                key = "app-hidden",
                label = "Hidden",
                about = "Hidden games and apps stay out of your lists.",
                checked = isHidden,
                onToggle = { hidden ->
                    if (appGame == null && hidden) {
                        controller.hideAppFromApps(packageName, label)
                    } else if (appGame != null) {
                        controller.setHidden(appGame, hidden)
                    }
                    controller.back()
                },
            ),
        )
        when (pinLabel) {
            PIN_TO_HOME -> add(
                SettingsItem.Action(
                    key = "pin-app",
                    label = PIN_TO_HOME,
                    onActivate = {
                        controller.pinAppToHome(packageName, label)
                        controller.back()
                    },
                ),
            )
            UNPIN_FROM_HOME -> add(
                SettingsItem.Action(
                    key = "unpin-app",
                    label = UNPIN_FROM_HOME,
                    onActivate = {
                        controller.unpinAppFromHome(appId, label, packageName)
                        controller.back()
                    },
                ),
            )
        }
        add(
            SettingsItem.Action(
                key = "add-to-games",
                label = "Add to games",
                onActivate = {
                    controller.addAppAsGame(packageName, label)
                    controller.back()
                },
            ),
        )
    }
    val keys = items.filter { it.isFocusable }.map { it.key }
    var lastFocusedIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(focus.focusedKey) {
        val index = keys.indexOf(focus.focusedKey)
        if (index >= 0) lastFocusedIndex = index
    }
    InitialFocus(focus, items.size) {
        listOfNotNull(keys.getOrNull(lastFocusedIndex), keys.getOrNull(lastFocusedIndex - 1)) + keys.take(1)
    }
    val listState = rememberLazyListState()
    val rowSteps = rememberSettingsRowSteps(items, focus, listState)

    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.UP, InputAction.DOWN -> rowSteps.move(action, keys.take(1))
            InputAction.CONFIRM -> focus.activateFocused()
            InputAction.LEFT, InputAction.RIGHT -> true
            else -> false
        }
    }
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, "Back")),
            right = listOf(Hint(InputAction.CONFIRM, "Select")),
        ),
    )
    SettingsScreenFrame(title = label, items = items, focus = focus, listState = listState)
}
