package dev.odinportal.lumen.home.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.core.metadata.GameMetadataOverrides
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.NoticeKind
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.rememberScreenFocus
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.SettingsItem
import dev.odinportal.lumen.home.ui.SettingsRow
import dev.odinportal.lumen.home.ui.SettingsScreenFrame
import dev.odinportal.lumen.home.ui.rememberSettingsRowSteps
import dev.odinportal.lumen.home.ui.TextEntryField
import dev.odinportal.lumen.home.ui.rememberTextEntry
import kotlinx.coroutines.launch
import java.net.URI

@Composable
fun GameInfoScreen(controller: ShellController, entry: BackStackEntry, gameId: String) {
    val deps = controller.deps
    val game = deps.library.games.collectAsStateWithLifecycle().value.firstOrNull { it.id == gameId }
        ?: deps.libraryActions.hiddenGames.collectAsStateWithLifecycle().value.firstOrNull { it.id == gameId }
    val metadata by deps.metadata.all.collectAsStateWithLifecycle()
    val overrides by deps.metadata.gameOverrides.collectAsStateWithLifecycle()
    val current = overrides[gameId] ?: GameMetadataOverrides()
    val info = metadata[gameId]
    val focus = rememberScreenFocus(entry)
    val listState = rememberLazyListState()

    fun edit(field: String) {
        controller.navigate(Destination.GameInfoText(gameId, field))
    }

    val items = buildList {
        add(SettingsItem.Header("Game info"))
        add(textItem("lookup_name", "Lookup name", current.lookupName ?: game?.title ?: "Use the game's name") { edit("lookup_name") })
        add(textItem("description", "Description", current.description ?: info?.description ?: "Not set") { edit("description") })
        add(textItem("developer", "Developer", current.developer ?: info?.developer ?: "Not set") { edit("developer") })
        add(textItem("publisher", "Publisher", current.publisher ?: info?.publisher ?: "Not set") { edit("publisher") })
        add(textItem("release_date", "Release date", current.releaseDate ?: info?.releaseDate ?: "Not set") { edit("release_date") })
        add(textItem("genres", "Genres", current.genres?.joinToString(", ") ?: info?.genres?.joinToString(", ").orEmpty().ifEmpty { "Not set" }) { edit("genres") })
        add(SettingsItem.Action(
            "gameinfo:refresh",
            "Refresh game info",
            "Look up this game again using the lookup name above.",
            onActivate = {
                deps.metadata.requestIngest(listOf(gameId), force = true)
                controller.showNotice(game?.title ?: "Game info", "Refresh queued", NoticeKind.INFO)
            },
        ))
        add(SettingsItem.Header("Screenshots"))
        val customScreenshots = current.screenshots
        if (customScreenshots == null) {
            val providerShots = info?.screenshotUris.orEmpty()
            if (providerShots.isEmpty()) {
                add(SettingsItem.Text("gameinfo:no_screenshots", "No screenshots fetched yet."))
            } else {
                providerShots.indices.forEach { index ->
                    add(SettingsItem.Text("gameinfo:provider_screenshot:$index", "Provider screenshot ${index + 1}"))
                }
            }
        } else {
            customScreenshots.forEachIndexed { index, uri ->
                add(SettingsItem.Action(
                    "gameinfo:screenshot:$index",
                    "Custom screenshot ${index + 1}",
                    uri.substringAfterLast('/').substringBefore('?').ifBlank { "Remove this screenshot from the home screen." },
                    onActivate = {
                        deps.scope.launch {
                            deps.metadata.removeGameScreenshot(gameId, uri)
                            controller.sounds.play(dev.odinportal.lumen.home.sound.UiSound.CONFIRM)
                        }
                    },
                    trailingText = "Remove",
                    chevron = false,
                ))
            }
        }
        add(SettingsItem.Action(
            "gameinfo:add_screenshot",
            if (current.screenshots == null) "Replace screenshots" else "Add screenshot",
            "Choose an image on this device. Custom images replace provider screenshots (up to 8).",
            onActivate = {
                val opened = deps.picturePicker.pickPicture { uri ->
                    deps.scope.launch {
                        val added = deps.metadata.addGameScreenshot(gameId, uri)
                        controller.showNotice(
                            game?.title ?: "Screenshots",
                            if (added) "Screenshot added" else "Couldn't use the image",
                            if (added) NoticeKind.DONE else NoticeKind.INFO,
                        )
                    }
                }
                if (!opened) controller.showNotice("No picture picker", "")
            },
        ))
        if (current.screenshots != null) {
            add(SettingsItem.Action(
                "gameinfo:automatic_screenshots",
                "Use automatic screenshots",
                "Show screenshots fetched from the game-info provider.",
                onActivate = {
                    deps.scope.launch { deps.metadata.setGameOverrides(gameId, current.copy(screenshots = null)) }
                },
            ))
        }
        add(SettingsItem.Header("Discord Rich Presence"))
        add(textItem(
            "discord_artwork",
            "Image URL",
            current.discordArtworkUrl ?: "Use automatic game artwork",
        ) { edit("discord_artwork") })
        add(SettingsItem.Action(
            "gameinfo:discord_choose",
            "Choose Discord image",
            "Pick a public SteamGridDB image for Rich Presence.",
            onActivate = {
                controller.navigate(
                    Destination.ArtworkPicker(
                        gameId,
                        dev.odinportal.lumen.core.metadata.ArtKind.TILE,
                        discordOnly = true,
                    ),
                )
            },
        ))
        add(SettingsItem.Action(
            "gameinfo:reset",
            "Reset all custom game info",
            "Remove this game's custom details, screenshots and Discord image.",
            onActivate = {
                controller.openDialog(
                    dev.odinportal.lumen.home.shell.ShellDialog(
                        icon = dev.odinportal.lumen.home.ui.LumenIcon.DELETE,
                        title = "Reset custom game info?",
                        body = "The provider's information and screenshots will be used again.",
                        yesLabel = "Reset",
                        noLabel = "Keep",
                        warning = true,
                        widthSu = dev.odinportal.lumen.home.shell.ShellDialog.WIDTH,
                        onYes = { deps.scope.launch { deps.metadata.clearGameOverrides(gameId) } },
                        onNo = { controller.sounds.play(dev.odinportal.lumen.home.sound.UiSound.BACK) },
                    ),
                )
            },
        ))
    }
    val firstKey = "gameinfo:lookup_name"
    InitialFocus(focus) { listOf(firstKey) }
    val rowSteps = rememberSettingsRowSteps(items, focus, listState)
    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.UP, InputAction.DOWN -> rowSteps.move(action, listOf(firstKey))
            InputAction.CONFIRM -> focus.activateFocused()
            InputAction.LEFT, InputAction.RIGHT -> true
            else -> false
        }
    }
    ScreenHints(controller, entry, HintSet(left = listOf(Hint(InputAction.BACK, "Back")), right = listOf(Hint(InputAction.CONFIRM, "Select"))))
    SettingsScreenFrame(title = "Game information", items = items, focus = focus, listState = listState)
}

@Composable
fun GameInfoTextScreen(controller: ShellController, entry: BackStackEntry, gameId: String, fieldKey: String) {
    val deps = controller.deps
    val game = deps.library.games.collectAsStateWithLifecycle().value.firstOrNull { it.id == gameId }
        ?: deps.libraryActions.hiddenGames.collectAsStateWithLifecycle().value.firstOrNull { it.id == gameId }
    val metadata by deps.metadata.all.collectAsStateWithLifecycle()
    val overrides by deps.metadata.gameOverrides.collectAsStateWithLifecycle()
    val current = overrides[gameId] ?: GameMetadataOverrides()
    val field = GameInfoTextField.entries.firstOrNull { it.key == fieldKey }
    if (field == null) {
        LaunchedEffect(Unit) { controller.back() }
        return
    }

    val providerValue = field.value(current, metadata[gameId], game?.title)
    var text by rememberSaveable(gameId, fieldKey) { mutableStateOf("") }
    var changed by rememberSaveable(gameId, fieldKey) { mutableStateOf(false) }
    LaunchedEffect(providerValue) {
        if (!changed) text = providerValue
    }
    val input = rememberTextEntry(controller.onKeyboardToggled)
    LaunchedEffect(input) {
        withFrameNanos { }
        input.open()
    }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    fun save() {
        if (field == GameInfoTextField.DISCORD_ARTWORK && text.isNotBlank() && !isPublicHttpsUrl(text.trim())) {
            error = "Enter a public HTTPS image URL, or leave it blank."
            controller.sounds.play(dev.odinportal.lumen.home.sound.UiSound.ALERT)
            return
        }
        input.hideKeyboard()
        val updated = field.update(current, text)
        deps.scope.launch {
            deps.metadata.setGameOverrides(gameId, updated)
            if (field == GameInfoTextField.LOOKUP_NAME && text.isNotBlank()) {
                controller.showNotice(game?.title ?: "Game info", "Use Refresh game info to search for this name.", NoticeKind.INFO)
            }
            controller.back()
        }
    }

    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.MENU -> { save(); true }
            InputAction.CONFIRM -> { input.open(); true }
            InputAction.BACK -> {
                if (input.putKeyboardAway()) true else false
            }
            else -> action.isMove
        }
    }
    ScreenHints(
        controller,
        entry,
        if (input.keyboardUp) {
            HintSet(left = listOf(Hint(InputAction.BACK, "Hide keyboard")), right = listOf(Hint(InputAction.MENU, "Save")))
        } else {
            HintSet(left = listOf(Hint(InputAction.BACK, "Back")), right = listOf(Hint(InputAction.MENU, "Save"), Hint(InputAction.CONFIRM, "Keyboard")))
        },
    )
    val type = Lumen.typography
    val scale = Lumen.scale
    Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.layout.Column(
            Modifier.align(Alignment.TopCenter).padding(top = 60.su),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LText(field.label, type.screenTitle.copy(fontSize = scale.sp(40f)), Modifier.padding(bottom = 20.su))
            TextEntryField(
                value = text,
                onValueChange = { value ->
                    text = value.take(field.maxLength)
                    changed = true
                    error = null
                    deps.idle.onInput()
                },
                entry = input,
                k = 1f,
                placeholder = field.placeholder,
                keyboardOptions = field.keyboard,
                keyboardActions = KeyboardActions(onDone = { save() }),
                searchIcon = false,
                tag = "gameinfo:${field.key}",
            )
            error?.let { LText(it, type.caption, Modifier.padding(top = 12.su), color = Lumen.colors.warning) }
        }
    }
}

private fun textItem(key: String, label: String, value: String, activate: () -> Unit) =
    SettingsItem.Action("gameinfo:$key", label, value, onActivate = activate, trailingText = "Edit")

private enum class GameInfoTextField(
    val key: String,
    val label: String,
    val placeholder: String,
    val maxLength: Int,
    val keyboard: KeyboardOptions,
) {
    LOOKUP_NAME("lookup_name", "Lookup name", "Leave blank to use the game name", 120, GAME_NAME_OPTIONS),
    DESCRIPTION("description", "Description", "Leave blank to use provider information", 2000, DESCRIPTION_OPTIONS),
    DEVELOPER("developer", "Developer", "Leave blank to use provider information", 160, GAME_NAME_OPTIONS),
    PUBLISHER("publisher", "Publisher", "Leave blank to use provider information", 160, GAME_NAME_OPTIONS),
    RELEASE_DATE("release_date", "Release date", "For example, 2024-10-25", 80, GAME_NAME_OPTIONS),
    GENRES("genres", "Genres", "Separate genres with commas", 300, GAME_NAME_OPTIONS),
    DISCORD_ARTWORK("discord_artwork", "Discord image URL", "Public HTTPS image URL; blank uses automatic artwork", 300, URI_OPTIONS);

    fun value(overrides: GameMetadataOverrides, metadata: GameMetadata?, gameTitle: String?): String = when (this) {
        LOOKUP_NAME -> overrides.lookupName ?: gameTitle.orEmpty()
        DESCRIPTION -> overrides.description ?: metadata?.description.orEmpty()
        DEVELOPER -> overrides.developer ?: metadata?.developer.orEmpty()
        PUBLISHER -> overrides.publisher ?: metadata?.publisher.orEmpty()
        RELEASE_DATE -> overrides.releaseDate ?: metadata?.releaseDate.orEmpty()
        GENRES -> overrides.genres?.joinToString(", ") ?: metadata?.genres?.joinToString(", ").orEmpty()
        DISCORD_ARTWORK -> overrides.discordArtworkUrl.orEmpty()
    }

    fun update(overrides: GameMetadataOverrides, value: String): GameMetadataOverrides {
        val clean = value.trim().ifEmpty { null }
        return when (this) {
            LOOKUP_NAME -> overrides.copy(lookupName = clean)
            DESCRIPTION -> overrides.copy(description = clean)
            DEVELOPER -> overrides.copy(developer = clean)
            PUBLISHER -> overrides.copy(publisher = clean)
            RELEASE_DATE -> overrides.copy(releaseDate = clean)
            GENRES -> overrides.copy(genres = clean?.split(',')?.map(String::trim)?.filter(String::isNotEmpty))
            DISCORD_ARTWORK -> overrides.copy(discordArtworkUrl = clean)
        }
    }
}

private fun isPublicHttpsUrl(value: String): Boolean = try {
    val uri = URI(value)
    uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() && uri.userInfo == null
} catch (_: java.net.URISyntaxException) {
    false
}

private val GAME_NAME_OPTIONS = KeyboardOptions(
    capitalization = KeyboardCapitalization.Words,
    autoCorrectEnabled = false,
    keyboardType = KeyboardType.Text,
    imeAction = ImeAction.Done,
)

private val DESCRIPTION_OPTIONS = GAME_NAME_OPTIONS.copy(capitalization = KeyboardCapitalization.Sentences)
private val URI_OPTIONS = GAME_NAME_OPTIONS.copy(capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Uri)
