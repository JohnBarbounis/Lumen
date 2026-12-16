package dev.odinportal.lumen.home.shell

import dev.odinportal.lumen.home.theme.LumenSpacing
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.home.launch.LaunchCover
import dev.odinportal.lumen.home.screens.AboutScreen
import dev.odinportal.lumen.home.screens.AppsScreen
import dev.odinportal.lumen.home.screens.CapabilitiesScreen
import dev.odinportal.lumen.home.screens.DetailsScreen
import dev.odinportal.lumen.home.screens.HiddenGamesScreen
import dev.odinportal.lumen.home.screens.HomeScreen
import dev.odinportal.lumen.home.screens.NotInstalledScreen
import dev.odinportal.lumen.home.screens.AchievementsScreen
import dev.odinportal.lumen.home.screens.ActivityScreen
import dev.odinportal.lumen.home.screens.CapturesScreen
import dev.odinportal.lumen.home.screens.StoreAppsScreen
import dev.odinportal.lumen.home.screens.StoreCurrencyScreen
import dev.odinportal.lumen.home.screens.StoreGameScreen
import dev.odinportal.lumen.home.screens.StoreScreen
import dev.odinportal.lumen.home.screens.NewsScreen
import dev.odinportal.lumen.home.screens.AchievementsHubScreen
import dev.odinportal.lumen.home.screens.NewsFeedsScreen
import dev.odinportal.lumen.home.screens.UpdateScreen
import dev.odinportal.lumen.home.screens.WhoScreen
import dev.odinportal.lumen.home.screens.ProfileEditScreen
import dev.odinportal.lumen.home.screens.SurpriseScreen
import dev.odinportal.lumen.home.screens.GameOptionsScreen
import dev.odinportal.lumen.home.screens.OnboardingScreen
import dev.odinportal.lumen.home.screens.SearchScreen
import dev.odinportal.lumen.home.screens.SettingsScreen
import dev.odinportal.lumen.home.screens.SteamGridDbKeyScreen
import dev.odinportal.lumen.home.screens.GameSourcesScreen
import dev.odinportal.lumen.home.screens.ArtworkServerScreen
import dev.odinportal.lumen.home.screens.ViewerScreen
import dev.odinportal.lumen.home.sound.LocalUiSound
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenTheme
import dev.odinportal.lumen.home.ui.ChromeState
import dev.odinportal.lumen.home.ui.ClosingScreenHost
import dev.odinportal.lumen.home.ui.DialogHost
import dev.odinportal.lumen.home.ui.DimScrim
import dev.odinportal.lumen.home.ui.DownloadCardHost
import dev.odinportal.lumen.home.ui.HintBar
import dev.odinportal.lumen.home.ui.IdleScreen
import dev.odinportal.lumen.home.media.CaptureState
import dev.odinportal.lumen.home.ui.LocalBattery
import dev.odinportal.lumen.home.ui.LocalChrome
import dev.odinportal.lumen.home.ui.LocalClockText
import dev.odinportal.lumen.home.ui.NoticeHost
import dev.odinportal.lumen.home.ui.SessionCardContent
import dev.odinportal.lumen.home.ui.SessionCardHost
import dev.odinportal.lumen.home.ui.GameView

/**
 * Root of the Lumen UI (Selene's Main.xaml layer stack): background, current destination,
 * hint bar, notices, idle dim and the idle screen.
 */
@Composable
fun LumenShell(controller: ShellController, systemReducedMotion: Boolean) {
    val deps = controller.deps
    val savedSettings by deps.uiSettings.collectAsStateWithLifecycle()
    val settings = savedSettings
    val idle by deps.idle.state.collectAsStateWithLifecycle()
    val swap by deps.preferences.swapConfirmBack.collectAsStateWithLifecycle()
    val battery = rememberBatteryInfo()
    val clock = rememberClockText(settings.clock24Hour)
    val saveableStateHolder = rememberSaveableStateHolder()
    val reducedMotion = settings.reducedMotion || systemReducedMotion
    val artPending = deps.metadata.artPending.collectAsStateWithLifecycle()
    LaunchedEffect(controller, battery.value) { battery.value.let { controller.onBattery(it?.levelPercent, it?.charging == true) } }
    val onFocusMoved = remember(controller) { { controller.onFocusMoved() } }
    val playSound = remember(controller) { { sound: UiSound -> controller.sounds.play(sound) } }
    val panelHaze = remember { dev.chrisbanes.haze.HazeState() }
    val dispatch = remember(controller) { { action: dev.odinportal.lumen.home.input.InputAction -> controller.onAction(action, isRepeat = false) } }

    LumenTheme(settings = settings, reducedMotion = reducedMotion) {
        CompositionLocalProvider(
            // Battery saver rests the ambient motion (ring spin, glow pulse, Ken Burns) and songs.
            LocalChrome provides ChromeState(
                idle = if (controller.batterySaving) idle.copy(ambientActive = false) else idle,
                swapConfirmBack = swap,
                batterySaving = controller.batterySaving,
                batteryPercent = settings.batteryPercent,
                clock = settings.topBarClock,
                battery = settings.topBarBattery,
            ),
            LocalBattery provides battery,
            dev.odinportal.lumen.home.ui.LocalArtPending provides artPending,
            LocalClockText provides clock,
            LocalFocusMoved provides onFocusMoved,
            LocalUiSound provides playSound,
            LocalInputDispatch provides dispatch,
            // what the popup panels' frosted glass blurs (the art here, each screen's content there)
            dev.odinportal.lumen.home.ui.LocalPanelHaze provides panelHaze,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Lumen.brushes.backdropBase)
                    .background(Lumen.brushes.backdrop)
                    .pointerInput(deps.idle) { wakeOnPointer(deps.idle) },
            ) {
                if (!idle.idleScreen) {
                    // no button guide (Settings > Button guide: Off): the screens keep only a small foot instead of its room
                    val guideOff = settings.buttonGuide == dev.odinportal.lumen.core.settings.ButtonGuide.OFF
                    androidx.compose.runtime.SideEffect {
                        LumenSpacing.hintRoom.floatValue = if (guideOff) LumenSpacing.HINT_BAR_OFF_ROOM else LumenSpacing.HINT_BAR_FULL
                    }
                    DestinationHost(controller, saveableStateHolder)
                    val current = controller.navigator.current
                    // a question or the PIN pad draws the hints over its dim (QA 2026-12-05: under it they read as greyed out)
                    val overlayOpen = controller.dialog != null || controller.pinPad != null
                    val hintExtents = androidx.compose.runtime.remember { dev.odinportal.lumen.home.ui.HintExtents() }
                    if (!overlayOpen) HintBar(controller.hints[current.id], Modifier.align(Alignment.BottomCenter), hintExtents)
                    val onHome = current.destination == Destination.Home
                    val session = controller.sessionCard
                    // (Settings > Notifications > Progress cards off: none shows)
                    val card = (controller.downloadCard ?: controller.providerDownloadCard).takeIf { session == null && settings.notifications.progressCards }
                    val shownCard = if (onHome) card else null
                    // one card at a time (user, 2026-12-07: "two notifications showing up"): a notice takes the spot, the
                    // progress or session card steps aside and comes back once it has gone
                    val noticeUp = controller.notice != null
                    // the notice just went (its slide out still under way): the card comes back after it
                    val noticeGoing = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                    androidx.compose.runtime.LaunchedEffect(noticeUp) {
                        if (noticeUp) {
                            noticeGoing.value = true
                        } else {
                            kotlinx.coroutines.delay(NOTICE_OUT_GRACE_MILLIS)
                            noticeGoing.value = false
                        }
                    }
                    DownloadCardHost(shownCard.takeIf { !noticeUp }, afterNotice = noticeGoing.value, onTap = controller::tapDownloadCard)
                    SessionCardHost(sessionCardContent(deps, session).takeIf { !noticeUp }, afterNotice = noticeGoing.value)
                    NoticeHost(controller.notice, afterCard = shownCard != null || session != null, onTap = controller::dismissNotice)
                    DialogHost(controller.dialog, controller::tapDialogSwitch, controller::tapDialogAnswer)
                    dev.odinportal.lumen.home.ui.PinPadHost(controller.pinPad, controller::tapPinKey)
                    // a question's own hints while it is open, not the screen's behind it
                    if (overlayOpen) HintBar(controller.dialog?.hints ?: controller.hints[current.id], Modifier.align(Alignment.BottomCenter), hintExtents)
                    ClosingScreenHost(controller.closingGame, origin = controller::spotlightOrigin)
                    DimScrim(idle.screenDimmed)
                    controller.music.player?.Host()
                } else {
                    val allGames by deps.library.games.collectAsStateWithLifecycle()
                    val kids = controller.profiles.activeKids
                    val games = androidx.compose.runtime.remember(allGames, kids) { dev.odinportal.lumen.home.shell.KidsRules.visible(allGames, kids) }
                    // the screenshots already read (Selene's CapturesScreen.Known): nothing new is loaded while idle
                    val captures by controller.captures.state.collectAsStateWithLifecycle()
                    IdleScreen(games, (captures as? CaptureState.Loaded)?.captures.orEmpty(), expired = idle.idleScreenExpired)
                }
                controller.launchingGame?.let { game ->
                    key(game.id) {
                        LaunchCover(
                            game,
                            fadeIn = true,
                            revealing = false,
                            reducedMotion = reducedMotion,
                            origin = controller.launchingOrigin,
                            onBlack = {},
                        )
                    }
                }
            }
        }
    }
}

/**
 * Every pointer event counts as input. A gesture that starts while the screen is dimmed or showing the
 * idle screen only wakes it: all of its events are consumed so nothing underneath activates.
 */
private suspend fun PointerInputScope.wakeOnPointer(idle: IdleController) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            // a mouse or stylus only hovering (scrcpy's cursor over the window) is not input: it kept the button guide
            // up and the screen awake (user, 2026-12-07: "hide after 2.5 seconds still not working")
            if (!isTouchInput(event)) continue
            val wasAsleep = idle.onInput()
            if (!wasAsleep) continue
            event.changes.forEach { it.consume() }
            var gesture = event
            while (gesture.changes.any { it.pressed }) {
                gesture = awaitPointerEvent(PointerEventPass.Initial)
                idle.onInput()
                gesture.changes.forEach { it.consume() }
            }
        }
    }
}

@Composable
private fun DestinationHost(controller: ShellController, saveableStateHolder: SaveableStateHolder) {
    val navigator = controller.navigator
    val motion = Lumen.motion
    val scale = Lumen.scale
    val depthById = remember { HashMap<Long, Int>() }
    val current = navigator.current
    val liveIds = navigator.backStack.map { it.id }
    LaunchedEffect(liveIds) {
        val stale = depthById.keys.filter { it !in liveIds }
        stale.forEach { id ->
            depthById.remove(id)
            saveableStateHolder.removeState(id)
        }
    }
    navigator.backStack.forEachIndexed { index, entry -> depthById[entry.id] = index }

    AnimatedContent(
        targetState = current,
        contentKey = { it.id },
        transitionSpec = {
            val forward = (depthById[targetState.id] ?: 0) >= (depthById[initialState.id] ?: 0)
            val details = detailsSwitch(initialState.destination, targetState.destination, forward)
            val viewer = viewerSwitch(initialState.destination, targetState.destination, forward)
            val modal = modalSwitch(initialState.destination, targetState.destination, forward)
            if (storeCrossfade(initialState.destination, targetState.destination)) {
                // Selene's LoginScene.Show(…, 0) between the Store and its game pages: a crossfade, no slide
                fadeIn(motion.fade(motion.screen)) togetherWith fadeOut(motion.fade(motion.exit))
            } else if (viewer != null) {
                viewerTransition(viewer, motion)
            } else if (details != null) {
                detailsTransition(details, motion)
            } else if (modal != null) {
                modalTransition(modal, motion)
            } else if (isProfileStep(initialState.destination) && isProfileStep(targetState.destination)) {
                profileStepTransition(forward, scale.px(PROFILE_STEP_SLIDE).toInt(), motion)
            } else {
                screenTransition(forward, motion.reduced, scale.px(90f).toInt(), motion)
            }
        },
        label = "destinations",
    ) { entry ->
        saveableStateHolder.SaveableStateProvider(entry.id) {
            when (val destination = entry.destination) {
                Destination.Home -> HomeScreen(controller, entry)
                is Destination.Details -> DetailsScreen(controller, entry, destination.gameId)
                is Destination.Viewer -> ViewerScreen(controller, entry, destination.gameId, destination.index)
                Destination.Settings -> SettingsScreen(controller, entry)
                Destination.SteamGridDbKey -> SteamGridDbKeyScreen(controller, entry)
                Destination.ArtworkServer -> ArtworkServerScreen(controller, entry)
                Destination.RetroAchievementsSignIn -> dev.odinportal.lumen.home.screens.RetroAchievementsSignInScreen(controller, entry)
                is Destination.NotInstalled -> NotInstalledScreen(controller, entry, destination.gameId)
                is Destination.GameOptions -> GameOptionsScreen(controller, entry, destination.gameId, playWith = destination.playWith, playOn = destination.playOn)
                is Destination.GameInfo -> dev.odinportal.lumen.home.screens.GameInfoScreen(controller, entry, destination.gameId)
                is Destination.GameInfoText -> dev.odinportal.lumen.home.screens.GameInfoTextScreen(controller, entry, destination.gameId, destination.field)
                is Destination.Achievements -> AchievementsScreen(controller, entry, destination.gameId)
                Destination.Search -> SearchScreen(controller, entry)
                Destination.Apps -> AppsScreen(controller, entry)
                is Destination.AppOptions -> dev.odinportal.lumen.home.screens.AppOptionsScreen(
                    controller,
                    entry,
                    destination.packageName,
                    destination.label,
                )
                Destination.Activity -> ActivityScreen(controller, entry)
                Destination.Surprise -> SurpriseScreen(controller, entry)
                Destination.Captures -> CapturesScreen(controller, entry)
                is Destination.CaptureView -> CapturesScreen(controller, entry, openUri = destination.uri)
                Destination.AchievementsHub -> AchievementsHubScreen(controller, entry)
                Destination.News -> NewsScreen(controller, entry)
                Destination.NewsFeeds -> NewsFeedsScreen(controller, entry)
                Destination.Store -> StoreScreen(controller, entry)
                is Destination.StoreGame -> StoreGameScreen(controller, entry, destination.store, destination.id)
                Destination.StoreApps -> StoreAppsScreen(controller, entry)
                Destination.StoreCurrency -> StoreCurrencyScreen(controller, entry)
                Destination.Update -> UpdateScreen(controller, entry)
                is Destination.Who -> WhoScreen(controller, entry, destination.atStart)
                is Destination.ProfileEdit -> ProfileEditScreen(controller, entry, destination.profileId)
                is Destination.KidsProfile -> dev.odinportal.lumen.home.screens.KidsProfileScreen(controller, entry, destination.profileId)
                is Destination.AvatarPicker -> dev.odinportal.lumen.home.screens.AvatarPickerScreen(controller, entry, destination.profileId)
                Destination.Capabilities -> CapabilitiesScreen(controller, entry)
                Destination.HiddenGames -> HiddenGamesScreen(controller, entry)
                Destination.TabOrder -> dev.odinportal.lumen.home.screens.TabOrderScreen(controller, entry)
                Destination.CustomEmulators -> dev.odinportal.lumen.home.screens.CustomEmulatorsScreen(controller, entry)
                Destination.About -> AboutScreen(controller, entry)
                Destination.Onboarding -> OnboardingScreen(controller, entry)
                Destination.SetupCheck -> OnboardingScreen(controller, entry, firstRun = false)
                Destination.GameSources -> GameSourcesScreen(controller, entry)
                Destination.PcStreaming -> dev.odinportal.lumen.home.screens.PcStreamingScreen(controller, entry)
                is Destination.PcStreamingLogin -> dev.odinportal.lumen.home.screens.PcStreamingLoginScreen(controller, entry, destination.address, destination.name)
                Destination.RomMLogin -> dev.odinportal.lumen.home.screens.RomMLoginScreen(controller, entry)
                Destination.Collections -> dev.odinportal.lumen.home.screens.CollectionsScreen(controller, entry)
                Destination.Platforms -> dev.odinportal.lumen.home.screens.CollectionsScreen(controller, entry, platforms = true)
                is Destination.GameName -> dev.odinportal.lumen.home.screens.GameNameScreen(controller, entry, destination.gameId)
                is Destination.ArtworkPicker -> dev.odinportal.lumen.home.screens.ArtworkPickerScreen(
                    controller,
                    entry,
                    destination.gameId,
                    destination.kind,
                    discordOnly = destination.discordOnly,
                )
                is Destination.CollectionName ->
                    dev.odinportal.lumen.home.screens.CollectionNameScreen(controller, entry, destination.collectionId, destination.gameId, destination.platform)
            }
        }
    }
}

/** The Store, its game pages and the currency picker going back to the Store crossfade, as in Selene. */
internal fun storeCrossfade(from: Destination, to: Destination): Boolean {
    val toStore = to == Destination.Store || to is Destination.StoreGame
    val fromStore = from == Destination.Store || from is Destination.StoreGame || from == Destination.StoreCurrency
    return toStore && fromStore
}

/** Opening a game's page (true) or closing it back to where it came from (false); null for any other switch. */
internal fun detailsSwitch(from: Destination, to: Destination, forward: Boolean): Boolean? = when {
    forward && to is Destination.Details && from !is Destination.Details -> true
    !forward && from is Destination.Details && to !is Destination.Details -> false
    else -> null
}

/**
 * Selene's game page (`DetailsStage.Enter`, `Opened`): it fades in over 280 ms over what it opened from (which stays
 * until it's covered; the page's content rises 22 su meanwhile, in DetailsScreen), and fades back out over 260 ms on top
 * of the screen it returns to. No slide either way.
 */
private fun detailsTransition(opening: Boolean, motion: dev.odinportal.lumen.home.theme.LumenMotion): ContentTransform =
    if (opening) {
        fadeIn(motion.fade(dev.odinportal.lumen.home.screens.DETAILS_ENTER_MILLIS)) togetherWith
            fadeOut(androidx.compose.animation.core.snap(if (motion.reduced) motion.fast else dev.odinportal.lumen.home.screens.DETAILS_ENTER_MILLIS))
    } else {
        (androidx.compose.animation.EnterTransition.None togetherWith fadeOut(motion.fade(dev.odinportal.lumen.home.screens.DETAILS_CLOSE_MILLIS)))
            .apply { targetContentZIndex = -1f }
    }

/** Opening or closing a game's or app's options (true/false), a panel over the screen; null for other switches. */
internal fun modalSwitch(from: Destination, to: Destination, forward: Boolean): Boolean? = when {
    forward && (to is Destination.GameOptions || to is Destination.AppOptions) &&
        from !is Destination.GameOptions && from !is Destination.AppOptions -> true
    !forward && (from is Destination.GameOptions || from is Destination.AppOptions) &&
        to !is Destination.GameOptions && to !is Destination.AppOptions -> false
    else -> null
}

/**
 * Game options come and go as every modal ([dev.odinportal.lumen.home.ui.ModalMotion]): they fade in over the screen
 * (which stays until it's covered; their cover and rows rise in, in GameOptionsScreen) and fade out in place on top of
 * the screen they return to. No slide either way (user, 2026-12-07: closing slid off to the side).
 */
private fun modalTransition(opening: Boolean, motion: dev.odinportal.lumen.home.theme.LumenMotion): ContentTransform =
    if (opening) {
        dev.odinportal.lumen.home.ui.ModalMotion.enter(motion) togetherWith
            fadeOut(androidx.compose.animation.core.snap(if (motion.reduced) motion.fast else dev.odinportal.lumen.home.ui.ModalMotion.ENTER_MILLIS))
    } else {
        (androidx.compose.animation.EnterTransition.None togetherWith dev.odinportal.lumen.home.ui.ModalMotion.exit(motion))
            .apply { targetContentZIndex = -1f }
    }

/** Opening the screenshot viewer (true) or closing it (false); null for any other switch. */
internal fun viewerSwitch(from: Destination, to: Destination, forward: Boolean): Boolean? = when {
    forward && to is Destination.Viewer && from !is Destination.Viewer -> true
    !forward && from is Destination.Viewer && to !is Destination.Viewer -> false
    else -> null
}

/** Selene's viewer: its scrim fades up over 200 ms over the page (which stays under it), and fades out over 160 ms. */
private fun viewerTransition(opening: Boolean, motion: dev.odinportal.lumen.home.theme.LumenMotion): ContentTransform =
    if (opening) {
        fadeIn(motion.fade(dev.odinportal.lumen.home.screens.VIEWER_OPEN_MILLIS)) togetherWith
            fadeOut(androidx.compose.animation.core.snap(if (motion.reduced) motion.fast else dev.odinportal.lumen.home.screens.VIEWER_OPEN_MILLIS))
    } else {
        (androidx.compose.animation.EnterTransition.None togetherWith fadeOut(motion.fade(dev.odinportal.lumen.home.screens.VIEWER_CLOSE_MILLIS)))
            .apply { targetContentZIndex = -1f }
    }

/** Selene's profile steps slide 70 su: the old one out over 220 ms, the next in over 300 (`ProfileSteps.GoTo`). */
private const val PROFILE_STEP_SLIDE = 70f

internal fun isProfileStep(destination: Destination): Boolean =
    destination is Destination.ProfileEdit || destination is Destination.AvatarPicker

private fun profileStepTransition(forward: Boolean, slidePx: Int, motion: dev.odinportal.lumen.home.theme.LumenMotion): ContentTransform {
    if (motion.reduced) return fadeIn(motion.fade(motion.fast)) togetherWith fadeOut(motion.fade(motion.fast))
    val dir = if (forward) 1 else -1
    return (fadeIn(motion.fade(300)) + slideInHorizontally(motion.tween(300)) { dir * slidePx }) togetherWith
        (fadeOut(motion.fade(220)) + androidx.compose.animation.slideOutHorizontally(motion.tween(220)) { -dir * slidePx })
}

private fun screenTransition(
    forward: Boolean,
    reduced: Boolean,
    slidePx: Int,
    motion: dev.odinportal.lumen.home.theme.LumenMotion,
): ContentTransform {
    if (reduced) return fadeIn(motion.fade(motion.fast)) togetherWith fadeOut(motion.fade(motion.fast))
    // Selene's LoginScene.Show: the new screen slides 90 in from the side it comes from over 320 ms while the old one
    // slides 90 the other way and fades over 240 (both CubicOut)
    val enter = fadeIn(motion.fade(motion.screen)) +
        slideInHorizontally(motion.tween(motion.screen)) { if (forward) slidePx else -slidePx }
    val exit = fadeOut(motion.fade(motion.exit)) +
        androidx.compose.animation.slideOutHorizontally(motion.tween(motion.exit)) { if (forward) -slidePx else slidePx }
    return enter togetherWith exit
}

/** The session card's game as shown now (its total updates once the closed session is in the library). */
@Composable
private fun sessionCardContent(deps: ShellDependencies, card: SessionCard?): SessionCardContent? {
    val games by deps.library.games.collectAsStateWithLifecycle()
    val metadata by deps.metadata.all.collectAsStateWithLifecycle()
    if (card == null) return null
    val entry = games.firstOrNull { it.id == card.gameId } ?: return null
    return SessionCardContent(card.id, GameView(entry, metadata[entry.id]), card.playedMillis)
}


/** A press, a drag, a release or a scroll counts as input; a hover (enter, exit, a move with nothing pressed) does not. */
internal fun isTouchInput(event: PointerEvent): Boolean = when (event.type) {
    PointerEventType.Enter, PointerEventType.Exit -> false
    PointerEventType.Move -> event.changes.any { it.pressed || it.previousPressed }
    else -> true
}

/** How long after a notice goes a card waiting behind it still lets the notice slide out first. */
private const val NOTICE_OUT_GRACE_MILLIS = 600L
