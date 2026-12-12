package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.shell.tapToFocus
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.retro.RaAccountState
import dev.odinportal.lumen.core.steam.SteamAccountState
import dev.odinportal.lumen.home.launch.DiscordLoginStatus
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.LumenFocus
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.images.rememberAppIcon
import dev.odinportal.lumen.home.shell.tapAction
import dev.odinportal.lumen.home.ui.drawHandheld
import dev.odinportal.lumen.home.ui.lerpColor
import dev.odinportal.lumen.home.ui.lumenDropShadow
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.drawGamepad

object SetupKeys {
    const val CONTINUE = "setup:continue"
    const val ACTION = "setup:action"
    fun card(key: String) = "setup:card:$key"
}

internal enum class SetupIcon { STEAM, GAMENATIVE, DROIDDECK, FOLDER, LOADING, USAGE, SHIZUKU, ROMS, PC }

/**
 * One thing Lumen checks (Selene's `SetupItem`). An [optional] item that isn't ready shows as optional, not missing.
 * [iconPackage]: the app whose own launcher icon stands for it when installed ([icon] otherwise).
 */
internal class SetupItem(
    val key: String,
    val title: String,
    val icon: SetupIcon,
    val about: String,
    val ready: Boolean,
    val optional: Boolean,
    val readyWord: String,
    val missingWord: String,
    val action: String,
    val run: () -> Unit,
    val iconPackage: String? = null,
)

/**
 * Selene's setup check (`SetupScreen`), "Let's get Lumen ready": a card per thing Lumen checks, rising in one after
 * another; the panel under them explains the focused card and what A does; a card's status pops to a check when it
 * becomes ready (checked again whenever the screen comes back). On first launch it ends on Continue; from Settings on
 * Done. The Steam card shows only when GameNative is installed, and first focus goes to the first card that needs
 * something.
 */
@Composable
fun OnboardingScreen(controller: ShellController, entry: BackStackEntry, firstRun: Boolean = true) {
    val deps = controller.deps
    val steam by deps.steam.state.collectAsStateWithLifecycle()
    val retro by deps.retro.state.collectAsStateWithLifecycle()
    val discord = deps.discordPresence
    val discordState = discord?.state?.collectAsStateWithLifecycle()?.value
    var installedSources by remember { mutableStateOf(deps.sourceApps.installedSources()) }
    val gameNative = GameSource.GAMENATIVE in installedSources
    val droidDeck = GameSource.DROIDDECK in installedSources
    val libraryFolder by deps.libraryActions.libraryFolder.collectAsStateWithLifecycle()
    val gameNativeFolder by deps.libraryActions.gameNativeFolder.collectAsStateWithLifecycle()
    val droidDeckFolder by deps.libraryActions.droidDeckFolder.collectAsStateWithLifecycle()
    val romsFolder by deps.libraryActions.romsFolder.collectAsStateWithLifecycle()
    val games by deps.library.games.collectAsStateWithLifecycle()
    val hiddenGames by deps.libraryActions.hiddenGames.collectAsStateWithLifecycle()
    val lastRefresh by deps.libraryActions.lastRefresh.collectAsStateWithLifecycle()
    var resumes by remember { mutableIntStateOf(0) }
    var loadingScreenOn by remember { mutableStateOf(deps.launchCover.isTurnedOn()) }
    var usageAccess by remember { mutableStateOf(deps.systemActions.hasUsageAccess()) }
    val shizuku by deps.privileged.state.collectAsStateWithLifecycle()
    val steamGridDbKey by deps.artworkKeys.steamGridDbKey.collectAsStateWithLifecycle()
    OnResume {
        installedSources = deps.sourceApps.installedSources()
        loadingScreenOn = deps.launchCover.isTurnedOn()
        usageAccess = deps.systemActions.hasUsageAccess()
        resumes++
    }
    // Lumen turned the service on itself (Shizuku) while the screen is up
    val serviceChecks by controller.loadingScreenChecks.collectAsStateWithLifecycle()
    LaunchedEffect(serviceChecks) { loadingScreenOn = deps.launchCover.isTurnedOn() }
    val folders = StoredFolders(libraryFolder, gameNativeFolder, droidDeckFolder, romsFolder)
    // hidden games count too, as on the Game sources screen and its Settings row
    val steamSignedIn = steam is SteamAccountState.SignedIn
    val sources = remember(installedSources, folders, games, hiddenGames, resumes, steamSignedIn, lastRefresh) {
        gameSourcesStatus(
            installedSources, folders, deps.libraryActions::hasAccess, games + hiddenGames, romsFound = null,
            steamSignedIn = steamSignedIn, droidDeckProblem = droidDeckFolderProblem(lastRefresh),
        )
    }

    val items = buildList {
        if (gameNative) {
            add(
                SetupItem(
                    key = "steam",
                    title = "Steam library",
                    icon = SetupIcon.STEAM,
                    about = "Every game you own on Steam shows in the GameNative tab, installed or not.",
                    ready = steam is SteamAccountState.SignedIn,
                    optional = false,
                    readyWord = "Signed in",
                    missingWord = "Not signed in",
                    action = "Sign in",
                    run = { controller.navigate(Destination.SteamSignIn) },
                ),
            )
        }
        add(
            SetupItem(
                key = "folders",
                title = "Game sources",
                icon = SetupIcon.FOLDER,
                about = "Reads the games GameNative, DroidDeck and your ROMs folder hold.",
                ready = sources.working,
                // DroidDeck says which games are installed only through its folder; Lumen finds GameNative's itself
                optional = !droidDeck,
                readyWord = "Set",
                missingWord = if (droidDeck) "Not set" else "Optional",
                action = "Set up",
                run = { controller.navigate(Destination.GameSources) },
            ),
        )
        // Selene's square tiles, and the art the stores don't have, come from SteamGridDB with the player's own free key
        // (user, 2026-12-07: without it the tiles were covers cut to a square)
        add(
            SetupItem(
                key = "steamgriddb",
                title = "SteamGridDB",
                icon = SetupIcon.FOLDER,
                about = "Square tile art and missing covers come from SteamGridDB. Get a free key at steamgriddb.com > Preferences > API.",
                ready = steamGridDbKey == dev.odinportal.lumen.core.metadata.CredentialState.PRESENT,
                optional = false,
                readyWord = "Set",
                missingWord = "Needed",
                action = "Add key",
                run = { controller.navigate(Destination.SteamGridDbKey) },
            ),
        )
        add(
            SetupItem(
                key = "retroachievements",
                title = "RetroAchievements",
                icon = SetupIcon.ROMS,
                about = (retro as? RaAccountState.SignedOut)?.reason ?: RETROACHIEVEMENTS_ABOUT,
                ready = retro is RaAccountState.SignedIn,
                optional = true,
                readyWord = "Signed in",
                missingWord = if (retro is RaAccountState.Loading) "Loading" else "Optional",
                action = "Sign in",
                run = { controller.navigate(Destination.RetroAchievementsSignIn) },
            ),
        )
        if (discord != null && discordState != null) {
            add(
                SetupItem(
                    key = "discord",
                    title = "Discord",
                    icon = SetupIcon.GAMENATIVE,
                    about = discordState.message ?: when (discordState.status) {
                        DiscordLoginStatus.SIGNED_IN -> "Connected to Discord."
                        DiscordLoginStatus.AUTHORIZING -> "Finish signing in in Discord or your browser."
                        DiscordLoginStatus.CONNECTING -> "Connecting your Discord account."
                        else -> "Connect Discord. Turn on game activity sharing in Settings."
                    },
                    ready = discordState.status == DiscordLoginStatus.SIGNED_IN,
                    optional = true,
                    readyWord = "Connected",
                    missingWord = when (discordState.status) {
                        DiscordLoginStatus.AUTHORIZING -> "Waiting"
                        DiscordLoginStatus.CONNECTING -> "Connecting"
                        DiscordLoginStatus.ERROR -> "Try again"
                        else -> "Optional"
                    },
                    action = "Sign in",
                    run = {
                        if (discordState.status == DiscordLoginStatus.SIGNED_IN) {
                            controller.navigate(Destination.Settings)
                        } else {
                            discord.signIn()
                        }
                    },
                ),
            )
        }
        add(
            SetupItem(
                key = "loading",
                title = "Loading screen",
                icon = SetupIcon.LOADING,
                about = "The loading screen over games, B to cancel a launch, and Close game. Turns on by itself with Shizuku.",
                ready = loadingScreenOn,
                optional = true,
                readyWord = "On",
                missingWord = "Off",
                action = "Turn on",
                run = { controller.turnOnLoadingScreen() },
            ),
        )
        add(
            SetupItem(
                key = "usage",
                title = "Usage access",
                icon = SetupIcon.USAGE,
                about = "Counts playtime for games started outside Lumen. The data stays on this device.",
                ready = usageAccess,
                optional = true,
                readyWord = "Allowed",
                missingWord = "Optional",
                action = "Allow",
                run = { controller.openSystemScreen(deps.systemActions::openUsageAccessSettings) },
            ),
        )
        // recommended, never required (D-4): Lumen works without it; with it, paused games freeze, quits are noticed and
        // the loading screen turns itself back on
        val step = shizukuStep(shizuku)
        add(
            SetupItem(
                key = "shizuku",
                title = "Shizuku",
                icon = SetupIcon.SHIZUKU,
                about = "Recommended. Lets Lumen pause games fully, notice when one closes and keep its loading screen on.",
                ready = step == ShizukuStep.READY,
                iconPackage = SHIZUKU_PACKAGE,
                optional = true,
                readyWord = "Running",
                missingWord = when (step) {
                    ShizukuStep.GET -> "Recommended"
                    ShizukuStep.START -> "Not running"
                    ShizukuStep.ALLOW -> "Needs permission"
                    else -> "Not connected"
                },
                action = when (step) {
                    ShizukuStep.GET -> "Get Shizuku"
                    ShizukuStep.START -> "Open Shizuku"
                    ShizukuStep.ALLOW -> "Allow"
                    else -> "Connect"
                },
                run = {
                    when (step) {
                        ShizukuStep.GET -> deps.systemActions.openUrl(SHIZUKU_DOWNLOAD_URL)
                        ShizukuStep.START -> controller.openApp(SHIZUKU_PACKAGE, "Shizuku")
                        ShizukuStep.ALLOW -> deps.privileged.requestPermission()
                        ShizukuStep.CONNECT -> deps.privileged.reconnect()
                        ShizukuStep.READY -> Unit
                    }
                },
            ),
        )
    }
    val continueIndex = items.size
    var index by rememberSaveable { mutableIntStateOf(items.indexOfFirst { !it.ready && !it.optional }.takeIf { it >= 0 } ?: continueIndex) }
    index = index.coerceIn(0, continueIndex)

    // A card that becomes ready pops (Selene's Ui.Pop) with a tick.
    val pops = remember { mutableStateMapOf<String, Int>() }
    val readyKeys = items.filter { it.ready }.map { it.key }.toSet()
    val seenReady = remember { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(readyKeys) {
        val before = seenReady.value
        if (before != null) {
            val newly = readyKeys - before
            newly.forEach { pops[it] = (pops[it] ?: 0) + 1 }
            if (newly.isNotEmpty()) controller.sounds.play(UiSound.MOVE)
        }
        seenReady.value = readyKeys
    }

    fun finish() {
        if (firstRun) controller.finishOnboarding() else controller.navigator.back()
    }

    ScreenInput(controller, entry) { action, isRepeat ->
        val next = when (action) {
            InputAction.LEFT -> if (index in 1 until continueIndex) index - 1 else index
            InputAction.RIGHT -> if (index < continueIndex - 1) index + 1 else index
            InputAction.DOWN -> continueIndex
            InputAction.UP -> if (index == continueIndex) (continueIndex - 1).coerceAtLeast(0) else index
            else -> null
        }
        when {
            next != null -> {
                if (next != index) {
                    index = next
                    controller.sounds.play(UiSound.MOVE)
                }
                true
            }
            action == InputAction.CONFIRM -> {
                controller.sounds.play(UiSound.CONFIRM)
                if (index == continueIndex) finish() else items[index].run()
                true
            }
            action == InputAction.BACK -> {
                if (!isRepeat) finish()
                true
            }
            else -> true
        }
    }
    val focusedItem = items.getOrNull(index)
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, if (firstRun) "Skip" else "Back")),
            right = listOf(Hint(InputAction.CONFIRM, focusedItem?.takeIf { !it.ready }?.action ?: if (focusedItem != null) "Open" else if (firstRun) "Continue" else "Done")),
        ),
    )

    val colors = Lumen.colors
    val type = Lumen.typography
    Box(Modifier.fillMaxSize().background(colors.scrimAt(0.62f)), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(bottom = 20.su), horizontalAlignment = Alignment.CenterHorizontally) {
            LText("Let's get Lumen ready", type.title)
            LText(
                "You can come back to this in Settings > System > Setup check.",
                type.label.copy(fontSize = Lumen.scale.sp(21f)),
                Modifier.padding(top = 10.su).widthIn(max = 1100.su),
                maxLines = 2,
                color = colors.inkAt(0.7f),
                textAlign = TextAlign.Center,
            )
            val fit = setupRowFit(minOf(items.size, 4), Lumen.scale)
            val panelWidth = setupPanelWidth(Lumen.scale)
            val scroll = rememberScrollState()
            Row(
                Modifier.padding(top = 46.su).horizontalScroll(scroll).padding(horizontal = 24.su),
                horizontalArrangement = Arrangement.spacedBy(fit.gapSu.su),
            ) {
                items.forEachIndexed { i, item ->
                    val requester = remember(item.key) { BringIntoViewRequester() }
                    LaunchedEffect(i == index, requester) {
                        if (i == index) requester.bringIntoView()
                    }
                    Rising(delayMillis = 140 + i * 45, fromSu = 18f, millis = 320) {
                        // touch: the first tap shows the card's details, the next does its step (A)
                        Box(Modifier.bringIntoViewRequester(requester).padding(horizontal = 8.su).tapToFocus(i == index, onFocus = { index = i })) {
                            SetupCard(item, focused = i == index, pop = pops[item.key] ?: 0, widthSu = fit.cardSu - 16f, refresh = resumes)
                        }
                    }
                }
            }
            Box(Modifier.padding(top = 34.su).height(SETUP_PANEL_HEIGHT_SU.su), contentAlignment = Alignment.TopCenter) {
                if (focusedItem != null) {
                    DetailPanel(focusedItem, widthSu = panelWidth, refresh = resumes)
                } else {
                    val left = items.filter { !it.ready && !it.optional }
                    if (left.isEmpty()) {
                        SummaryPanel("All set", "Ready", "", ready = true, widthSu = panelWidth)
                    } else {
                        SummaryPanel(
                            "${items.count { it.ready || it.optional }} of ${items.size} ready",
                            "${left.size} left",
                            "Still to do: ${left.joinToString { it.title }}.",
                            ready = false,
                            widthSu = panelWidth,
                        )
                    }
                }
            }
            Box(Modifier.tapToFocus(index == continueIndex, onFocus = { index = continueIndex }, activateUnfocused = true)) {
                ContinuePill(if (firstRun) "Continue" else "Done", focused = index == continueIndex)
            }
        }
    }
}

/** A row of setup cards: each card's width and the gap, fitted to [count] cards inside the content margins. */
internal class SetupRowFit(val cardSu: Float, val gapSu: Float)

/**
 * Fits [count] cards (at most [SETUP_CARD_MAX_SU] wide) between the content margins of [scale]'s canvas, leaving the
 * room the focused card takes when it grows, so neither end of the row is ever cut by the screen's edge.
 */
internal fun setupRowFit(count: Int, scale: dev.odinportal.lumen.home.theme.LumenScale): SetupRowFit {
    val margin = scale.byWidth(SETUP_MARGIN_NARROW_SU, LumenSpacing.CONTENT_LEFT)
    val gap = scale.byWidth(SETUP_GAP_NARROW_SU, SETUP_GAP_SU)
    val room = scale.viewWidthSu - 2 * margin
    val n = count.coerceAtLeast(1)
    // the focused card grows by (scale - 1) of its width, half of it past each side of its slot
    val card = (room - gap * (n - 1)) / (n + (LumenFocus.action.scale - 1f))
    return SetupRowFit(minOf(SETUP_CARD_MAX_SU, card), gap)
}

/** The width of the panel under a row of setup cards: [SETUP_PANEL_SU] or the content's width, whichever is less. */
internal fun setupPanelWidth(scale: dev.odinportal.lumen.home.theme.LumenScale): Float =
    minOf(SETUP_PANEL_SU, scale.viewWidthSu - 2 * scale.byWidth(SETUP_MARGIN_NARROW_SU, LumenSpacing.CONTENT_LEFT))

/**
 * A setup card (Selene's, redesigned): the source's own app icon (or Lumen's glyph on a tinted tile), its name and a
 * status chip coloured by state. Focus grows it by Lumen's action focus scale with the focus ring and glow.
 */
@Composable
internal fun SetupCard(
    item: SetupItem,
    focused: Boolean,
    pop: Int,
    widthSu: Float = SETUP_CARD_MAX_SU,
    tag: String? = SetupKeys.card(item.key),
    refresh: Any? = null,
) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val progress by animateFloatAsState(if (focused) 1f else 0f, Lumen.motion.focusSpec(), label = "setupCard")
    val chipPop = remember { Animatable(1f) }
    LaunchedEffect(pop) {
        if (pop == 0) return@LaunchedEffect
        chipPop.snapTo(0.86f)
        chipPop.animateTo(1f, tween(220, easing = LumenEasing.CubicOut))
    }
    val shape = Lumen.shapes.dialog
    // a narrow canvas (a near-square panel) fits five cards with a smaller title and less padding
    val narrow = widthSu < SETUP_CARD_NARROW_SU
    Column(
        Modifier
            .graphicsLayer {
                val grow = 1f + (LumenFocus.action.scale - 1f) * progress
                scaleX = grow
                scaleY = grow
            }
            .lumenDropShadow(shape, Shadow(radius = scale.dp(LumenFocus.action.glowRadiusSu), color = colors.focus, alpha = LumenFocus.action.glowAlpha)) { progress }
            .size(widthSu.su, SETUP_CARD_HEIGHT_SU.su)
            .background(lerpColor(colors.glassAt(0.7f), colors.glassAt(0.95f), progress), shape)
            .border(Lumen.strokes.hairline, colors.ink12.copy(alpha = colors.ink12.alpha * (1f - progress)), shape)
            .border(Lumen.strokes.focusRing, colors.focus.copy(alpha = progress), shape)
            .padding(start = if (narrow) 8.su else 14.su, end = if (narrow) 8.su else 14.su, top = 22.su)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SetupIconTile(item, SETUP_CARD_ICON_SU, refresh)
        LText(
            item.title,
            if (narrow) type.labelStrong.copy(fontSize = scale.sp(17f)) else type.labelStrong,
            Modifier.padding(top = 14.su),
            maxLines = 2,
            textAlign = TextAlign.Center,
            wholeWords = true,
        )
        Box(Modifier.padding(top = 9.su).graphicsLayer { scaleX = chipPop.value; scaleY = chipPop.value }) {
            SetupChip(item)
        }
    }
}

/** Test tag of a setup icon tile showing the app's own icon (else [SETUP_GLYPH_TAG]), under the card's own tag. */
internal const val SETUP_APP_ICON_TAG = "setup:icon:app"
internal const val SETUP_GLYPH_TAG = "setup:icon:glyph"

/**
 * The item's icon as a rounded square [sizeSu] wide: the app's own full-colour launcher icon when [SetupItem.iconPackage]
 * is installed, else Lumen's glyph in white on an accent tile.
 */
@Composable
internal fun SetupIconTile(item: SetupItem, sizeSu: Float, refresh: Any? = null) {
    val colors = Lumen.colors
    val shape = Lumen.shapes.iconTile
    val icon by rememberAppIcon(item.iconPackage, refresh)
    val app = icon
    if (app != null) {
        Image(
            bitmap = app,
            contentDescription = null,
            modifier = Modifier
                .size(sizeSu.su)
                .clip(shape)
                .border(Lumen.strokes.hairline, colors.ink12, shape)
                .testTag(SETUP_APP_ICON_TAG),
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.High,
        )
    } else {
        Box(
            Modifier
                .size(sizeSu.su)
                .background(Brush.verticalGradient(listOf(colors.accent.copy(alpha = 0.62f), colors.accent.copy(alpha = 0.34f))), shape)
                .border(Lumen.strokes.hairline, colors.accentLight.copy(alpha = 0.35f), shape)
                .testTag(SETUP_GLYPH_TAG),
            contentAlignment = Alignment.Center,
        ) {
            // offscreen: the app glyphs cut their details out with Clear
            Canvas(Modifier.size((sizeSu * SETUP_TILE_GLYPH).su).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
                drawSetupIcon(item.icon, colors.ink)
            }
        }
    }
}

/** The state colour of an item: done is success, a step still needed is the accent, an optional one neutral. */
@Composable
internal fun setupTone(item: SetupItem): Color {
    val colors = Lumen.colors
    return when {
        item.ready -> colors.success
        item.optional -> colors.ink70
        else -> colors.accentInk
    }
}

@Composable
internal fun SetupChip(item: SetupItem, large: Boolean = false) {
    val colors = Lumen.colors
    val tone = setupTone(item)
    val fill = when {
        item.ready -> colors.success.copy(alpha = 0.16f)
        item.optional -> colors.ink10
        else -> colors.accent.copy(alpha = 0.24f)
    }
    val style = Lumen.typography.microCapsBold.let { if (large) it.copy(fontSize = Lumen.scale.sp(13f)) else it }
    Box(
        Modifier
            .background(fill, Lumen.shapes.chip)
            .padding(start = 10.su, end = 10.su, top = 3.su, bottom = 4.su),
    ) {
        LText(
            // the panel's larger chip names the state alone (the card above it has the tick)
            (if (item.ready && !large) "✓ " else "") + (if (item.ready) item.readyWord else item.missingWord).uppercase(),
            style,
            maxLines = 1,
            color = tone,
        )
    }
}

/**
 * The panel under the cards (Selene's `DetailPanel`, redesigned): the focused item's icon large, its name with the
 * status chip, one line on what it needs, and what A does as a button (a tap on it is A).
 */
@Composable
internal fun DetailPanel(item: SetupItem, widthSu: Float, refresh: Any? = null) {
    // no A button in the panel: the bottom bar's A says what it does (user, 2026-12-06: two Allows)
    PanelCard(widthSu, icon = { SetupIconTile(item, SETUP_PANEL_ICON_SU, refresh) }, title = item.title, chip = { SetupChip(item, large = true) }, about = item.about)
}

@Composable
private fun SummaryPanel(title: String, status: String, about: String, ready: Boolean, widthSu: Float) {
    val colors = Lumen.colors
    val tone = if (ready) colors.success else colors.accentInk
    PanelCard(
        widthSu,
        icon = {
            Box(
                Modifier
                    .size(SETUP_PANEL_ICON_SU.su)
                    .background(tone.copy(alpha = 0.16f), Lumen.shapes.iconTile)
                    .border(Lumen.strokes.hairline, tone.copy(alpha = 0.4f), Lumen.shapes.iconTile),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size((SETUP_PANEL_ICON_SU * SETUP_TILE_GLYPH).su)) { drawCheck(tone) }
            }
        },
        title = title,
        chip = {
            Box(Modifier.background(tone.copy(alpha = 0.16f), Lumen.shapes.chip).padding(start = 10.su, end = 10.su, top = 3.su, bottom = 4.su)) {
                LText(status.uppercase(), Lumen.typography.microCapsBold.copy(fontSize = Lumen.scale.sp(13f)), maxLines = 1, color = tone)
            }
        },
        about = about,
    )
}

@Composable
private fun PanelCard(
    widthSu: Float,
    icon: @Composable () -> Unit,
    title: String,
    chip: @Composable () -> Unit,
    about: String,
) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val shapes = Lumen.shapes
    Row(
        Modifier
            .width(widthSu.su)
            .background(colors.glassAt(0.78f), shapes.dialog)
            .border(Lumen.strokes.hairline, colors.ink12, shapes.dialog)
            .padding(start = 26.su, end = 26.su, top = 22.su, bottom = 22.su),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Spacer(Modifier.width(24.su))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LText(title, type.panelTitle, Modifier.weight(1f, fill = false), maxLines = 1)
                Spacer(Modifier.width(14.su))
                chip()
            }
            if (about.isNotEmpty()) {
                LText(about, type.label, Modifier.padding(top = 8.su), maxLines = 2, color = colors.ink82)
            }
        }
    }
}


private const val SETUP_CARD_MAX_SU = 256f
private const val SETUP_CARD_HEIGHT_SU = 180f
private const val SETUP_CARD_NARROW_SU = 200f
private const val SETUP_CARD_RADIUS_SU = 22f
private const val SETUP_CARD_ICON_SU = 64f
private const val SETUP_PANEL_ICON_SU = 84f
private const val SETUP_PANEL_SU = 1040f
private const val SETUP_GAP_SU = 22f
private const val SETUP_GAP_NARROW_SU = 14f
private const val SETUP_MARGIN_NARROW_SU = 40f
private const val SETUP_TILE_ROUNDING = 0.24f
private const val SETUP_TILE_GLYPH = 0.52f

/** The panel's fixed height, so the rows below don't move as the focus changes. */
internal const val SETUP_PANEL_HEIGHT_SU = 168f

@Composable
private fun ContinuePill(label: String, focused: Boolean) {
    val colors = Lumen.colors
    val grow by animateFloatAsState(if (focused) 1.06f else 1f, tween(180, easing = LumenEasing.CubicOut), label = "setupContinue")
    Box(
        Modifier
            .padding(top = 6.su)
            .graphicsLayer {
                scaleX = grow
                scaleY = grow
            }
            .width(200.su)
            .height(56.su)
            .background(if (focused) colors.ink else colors.glassAt(0.72f), Lumen.shapes.pill)
            .testTag(SetupKeys.CONTINUE),
        contentAlignment = Alignment.Center,
    ) {
        LText(label, Lumen.typography.bodyStrong, color = if (focused) colors.onFocus else colors.ink)
    }
}

/** What the Shizuku card asks for next. */
internal enum class ShizukuStep { GET, START, ALLOW, CONNECT, READY }

internal fun shizukuStep(state: dev.odinportal.lumen.privileged.PrivilegedState): ShizukuStep = when (state) {
    dev.odinportal.lumen.privileged.PrivilegedState.NotInstalled -> ShizukuStep.GET
    dev.odinportal.lumen.privileged.PrivilegedState.NotRunning -> ShizukuStep.START
    dev.odinportal.lumen.privileged.PrivilegedState.PermissionRequired -> ShizukuStep.ALLOW
    is dev.odinportal.lumen.privileged.PrivilegedState.Connected -> ShizukuStep.READY
    else -> ShizukuStep.CONNECT
}

internal const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
internal const val SHIZUKU_DOWNLOAD_URL = "https://shizuku.rikka.app/download/"

internal fun DrawScope.drawSetupIcon(icon: SetupIcon, color: Color) {
    when (icon) {
        SetupIcon.SHIZUKU -> {
            // a bolt: the extra power Shizuku gives Lumen
            val w = size.width
            val h = size.height
            val bolt = Path().apply {
                moveTo(w * 0.58f, h * 0.08f)
                lineTo(w * 0.22f, h * 0.56f)
                lineTo(w * 0.48f, h * 0.56f)
                lineTo(w * 0.40f, h * 0.92f)
                lineTo(w * 0.78f, h * 0.42f)
                lineTo(w * 0.52f, h * 0.42f)
                close()
            }
            drawPath(bolt, color, style = Stroke(width = w * 0.08f, join = StrokeJoin.Round))
        }
        SetupIcon.GAMENATIVE -> drawGamepad(color)
        SetupIcon.DROIDDECK -> drawHandheld(color)
        SetupIcon.STEAM -> {
            // Steam's mark: a disc with the piston cut out of it (a wheel up right, the rod down to a small wheel)
            val w = size.width
            val h = size.height
            val clear = androidx.compose.ui.graphics.BlendMode.Clear
            drawCircle(color, radius = w * 0.47f, center = Offset(w * 0.5f, h * 0.5f))
            drawCircle(Color.Black, radius = w * 0.2f, center = Offset(w * 0.63f, h * 0.38f), blendMode = clear)
            drawCircle(color, radius = w * 0.12f, center = Offset(w * 0.63f, h * 0.38f))
            drawLine(Color.Black, Offset(w * 0.5f, h * 0.5f), Offset(w * 0.3f, h * 0.66f), strokeWidth = w * 0.13f, cap = StrokeCap.Round, blendMode = clear)
            drawCircle(Color.Black, radius = w * 0.12f, center = Offset(w * 0.3f, h * 0.66f), blendMode = clear)
            drawCircle(color, radius = w * 0.065f, center = Offset(w * 0.3f, h * 0.66f))
        }
        SetupIcon.ROMS -> {
            // a cartridge: games in a ROMs folder
            val w = size.width
            val h = size.height
            val cartridge = Path().apply {
                moveTo(w * 0.18f, h * 0.10f)
                lineTo(w * 0.82f, h * 0.10f)
                lineTo(w * 0.82f, h * 0.90f)
                lineTo(w * 0.30f, h * 0.90f)
                lineTo(w * 0.18f, h * 0.78f)
                close()
            }
            drawPath(cartridge, color, style = Stroke(width = w * 0.09f, join = StrokeJoin.Round))
            drawLine(color, Offset(w * 0.34f, h * 0.30f), Offset(w * 0.66f, h * 0.30f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
        }
        SetupIcon.PC -> {
            // a monitor on its stand: games streamed from a PC
            val w = size.width
            val h = size.height
            drawRoundRect(
                color,
                topLeft = Offset(w * 0.10f, h * 0.16f),
                size = androidx.compose.ui.geometry.Size(w * 0.80f, h * 0.52f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.06f),
                style = Stroke(width = w * 0.09f, join = StrokeJoin.Round),
            )
            drawLine(color, Offset(w * 0.50f, h * 0.70f), Offset(w * 0.50f, h * 0.84f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
            drawLine(color, Offset(w * 0.32f, h * 0.86f), Offset(w * 0.68f, h * 0.86f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
        }
        SetupIcon.FOLDER -> {
            val w = size.width
            val h = size.height
            val folder = Path().apply {
                moveTo(w * 0.08f, h * 0.24f)
                lineTo(w * 0.38f, h * 0.24f)
                lineTo(w * 0.48f, h * 0.34f)
                lineTo(w * 0.92f, h * 0.34f)
                lineTo(w * 0.92f, h * 0.80f)
                lineTo(w * 0.08f, h * 0.80f)
                close()
            }
            drawPath(folder, color, style = Stroke(width = w * 0.09f, join = StrokeJoin.Round))
        }
        SetupIcon.LOADING -> {
            val w = size.width
            val h = size.height
            val stroke = Stroke(width = w * 0.09f, cap = StrokeCap.Round)
            drawRoundRect(
                color,
                topLeft = Offset(w * 0.06f, h * 0.18f),
                size = androidx.compose.ui.geometry.Size(w * 0.88f, h * 0.64f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.1f),
                style = stroke,
            )
            drawArc(color, -90f, 270f, false, topLeft = Offset(w * 0.36f, h * 0.36f), size = androidx.compose.ui.geometry.Size(w * 0.28f, h * 0.28f), style = stroke)
        }
        SetupIcon.USAGE -> {
            val w = size.width
            val h = size.height
            val stroke = Stroke(width = w * 0.09f, cap = StrokeCap.Round)
            drawCircle(color, radius = w * 0.42f, style = stroke)
            drawLine(color, Offset(w * 0.5f, h * 0.5f), Offset(w * 0.5f, h * 0.24f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
            drawLine(color, Offset(w * 0.5f, h * 0.5f), Offset(w * 0.68f, h * 0.6f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
        }
    }
}

private fun DrawScope.drawCheck(color: Color) {
    val w = size.width
    val h = size.height
    val tick = Path().apply {
        moveTo(w * 0.16f, h * 0.52f)
        lineTo(w * 0.4f, h * 0.76f)
        lineTo(w * 0.86f, h * 0.26f)
    }
    drawPath(tick, color, style = Stroke(width = w * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
