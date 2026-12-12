package dev.odinportal.lumen.home.screenshots

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.request.allowHardware
import dev.odinportal.lumen.core.capability.CapabilityItem
import dev.odinportal.lumen.core.capability.CapabilityProbe
import dev.odinportal.lumen.core.capability.CapabilityReport
import dev.odinportal.lumen.core.capability.CapabilityStatus
import dev.odinportal.lumen.core.library.GameArtwork
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.RefreshReport
import dev.odinportal.lumen.core.library.SourceRefreshResult
import dev.odinportal.lumen.core.settings.MediaConsent
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.core.metadata.IngestState
import dev.odinportal.lumen.core.metadata.Trailer
import dev.odinportal.lumen.home.fakes.FakeMediaStorage
import dev.odinportal.lumen.home.fakes.FakeMetadataRepository
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.FakeSourceApps
import dev.odinportal.lumen.home.fakes.FakeTrailerPlayers
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.media.TrailerPolicy
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.images.PackageIconFetcher
import dev.odinportal.lumen.home.images.PackageIconKeyer
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.IdleController
import dev.odinportal.lumen.home.shell.IdlePolicy
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.ShellDialog
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.screens.POWER_BODY
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import dev.odinportal.lumen.home.screens.SettingsGroup
import dev.odinportal.lumen.home.screens.SettingsPlace
import dev.odinportal.lumen.home.screens.SettingsKeys
import dev.odinportal.lumen.home.screens.DownloadSettingsKeys
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders each screen at the device's panel size (1920x1080 px, density 2.30625) into
 * `app/build/screenshots/`. The window is slightly larger than the panel; the shell is laid out in an
 * exact 1920x1080 box and only that box is captured.
 *
 * [FormFactorMatrix] subclasses render the same screens at other handhelds' panels (other sizes, aspects and
 * densities) and check each render with [LayoutAudit].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w840dp-h480dp-land-369dpi")
open class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val testName = org.junit.rules.TestName()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private val artDir = File("build/screenshot-art")

    /** The panel rendered: its size in px and the density Robolectric runs at (the class's qualifiers). */
    protected open val panel: Panel = Panel.ODIN_3_PORTAL
    protected open val outDir = File("build/screenshots")

    /** False skips every render (a matrix profile not asked for this run). */
    protected open val enabled: Boolean = true

    /** Whether the test [method] renders in this class (a regression subset renders only the screens it checks). */
    protected open fun renders(method: String): Boolean = true

    /** Checks a render's layout ([LayoutAudit]); the device's own renders are only written. */
    protected open fun audit(name: String, report: LayoutAudit.Report) = Unit

    @Before
    fun setUp() {
        org.junit.Assume.assumeTrue("form-factor profile not selected (LUMEN_FORMFACTOR)", enabled)
        org.junit.Assume.assumeTrue("not in this subset", renders(testName.methodName))
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        artDir.mkdirs()
        outDir.mkdirs()
        val context = ApplicationProvider.getApplicationContext<Application>()
        assertEquals("Robolectric density", panel.density, context.resources.displayMetrics.density, 0.0001f)
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(context)
                .allowHardware(false)
                .components {
                    add(PackageIconFetcher.Factory())
                    add(PackageIconKeyer())
                    add(dev.odinportal.lumen.home.images.AppTileFetcher.Factory())
                    add(dev.odinportal.lumen.home.images.AppTileKeyer())
                }
                .build(),
        )
    }

    @After
    fun tearDown() {
        if (::scope.isInitialized) scope.cancel()
    }

    @Test
    fun home() = shoot("home")

    @Test
    fun spotlight() = shoot("spotlight", mode = HomeMode.SPOTLIGHT)

    @Test
    fun spotlightSourceTab() = shoot("spotlight-source-tab", mode = HomeMode.SPOTLIGHT, afterSettle = listOf(InputAction.NEXT_TAB))

    @Test
    fun spotlightExpandedArtwork() = shoot("spotlight-expanded-artwork", mode = HomeMode.SPOTLIGHT)

    @Test
    fun spotlightScreenshotStrip() = shoot("spotlight-strip", mode = HomeMode.SPOTLIGHT, afterSettle = listOf(InputAction.DOWN, InputAction.DOWN))

    @Test
    fun libraryTrailerBox() = shoot("library-trailer", trailerDelayMillis = 0L, afterSettle = listOf(InputAction.RIGHT))

    @Test
    fun librarySourceTab() = shoot(
        "library-source-tab",
        afterSettle = listOf(InputAction.NEXT_TAB, InputAction.NEXT_TAB),
    )

    @Test
    fun homeAllSources() = shoot("home-all-sources", installed = ALL_SOURCE_APPS)

    @Test
    fun homeCarouselFocused() = shoot(
        "home-carousel-focused",
        installed = ALL_SOURCE_APPS,
        afterSettle = listOf(InputAction.UP, InputAction.NEXT_TAB, InputAction.NEXT_TAB),
    )

    @Test
    fun emptySourceTab() = shoot("empty-source-tab", installed = setOf(GameSource.DROIDDECK), afterSettle = listOf(InputAction.NEXT_TAB, InputAction.NEXT_TAB))

    @Test
    fun emptyEmulatorsTab() = shoot("empty-emulators-tab", installed = setOf(GameSource.EMULATION), afterSettle = listOf(InputAction.PREV_TAB))

    @Test
    fun details() = shoot("details") { navigate(Destination.Details("hollow")) }

    /** A GameNative game GameNative's list rates (BALL x PIT, next to the first game): COMPATIBILITY joins the stats. */
    @Test
    fun spotlightCompat() = shoot("spotlight-compat", mode = HomeMode.SPOTLIGHT, compat = true, afterSettle = listOf(InputAction.RIGHT))

    @Test
    fun homeCompat() = shoot("home-compat", compat = true, afterSettle = listOf(InputAction.RIGHT))

    @Test
    fun detailsCompat() = shoot("details-compat", compat = true) { navigate(Destination.Details(BALL_X_PIT)) }

    @Test
    fun detailsWithoutMetadata() = shoot("details-plain") { navigate(Destination.Details("stardew")) }

    @Test
    fun viewer() = shoot("viewer") { navigate(Destination.Viewer("hollow", 1)) }

    @Test
    fun settings() = shoot("settings") { navigate(Destination.Settings) }

    @Test
    fun settingsSoundSection() = shoot("settings-sound") { openSettingsOn(SettingsGroup.SOUND, "music_volume") }

    @Test
    fun settingsLibrarySection() = shoot("settings-library", folder = FOLDER_URI) { openSettingsOn(SettingsGroup.GAMES, SettingsKeys.GAME_SOURCES) }

    @Test
    fun settingsArtworkSection() = shoot("settings-artwork", scrollToKey = "header:Art") { openSettingsOn(SettingsGroup.DOWNLOADS, SettingsKeys.STEAMGRIDDB_KEY) }

    @Test
    fun settingsDownloadsSection() = shoot("settings-downloads", scrollToKey = "header:Downloads") { openSettingsOn(SettingsGroup.DOWNLOADS, DownloadSettingsKeys.STATUS) }

    @Test
    fun mediaConsent() = shoot("media-consent", downloads = MediaDownloads(consent = MediaConsent.UNASKED))

    @Test
    fun clearMediaQuestion() = shoot("clear-media") {
        navigate(Destination.Settings)
        askClearMedia(1_288_490_189L)
    }

    // Every kind of question, at its real copy: a bare title, a warning with a line, a long title, switches, an unasked one.
    @Test
    fun dialogSleep() = shoot("dialog-sleep") { question(LumenIcon.SLEEP, "Sleep?", "", "Sleep", "Cancel", warning = false) }

    @Test
    fun dialogRestartFocusedOnYes() = shoot("dialog-restart", afterSettle = listOf(InputAction.RIGHT)) {
        question(LumenIcon.RESTART, "Restart?", POWER_BODY, "Restart", "Cancel")
    }

    @Test
    fun dialogRemoveLongTitle() = shoot("dialog-remove-long") {
        question(LumenIcon.DELETE, "Remove The Legend of Heroes: Trails through Daybreak II?", REMOVE_GAME_BODY, "Remove", "Keep it")
    }

    /** Stress: a title and a line far longer than any real question, to check wrapping, the line caps and the footer. */
    @Test
    fun dialogStress() = shoot("dialog-stress") {
        question(
            LumenIcon.ERROR,
            "Remove The Legend of Heroes: Trails through Daybreak II Deluxe Edition and every one of its downloadable extras?",
            "Its playtime, favourites and screenshots stay in Activity and Captures, and a library update may bring the game back " +
                "later. Lumen does not touch the game's own files or saves, so nothing in the game itself is lost when it goes, " +
                "and you can add it again whenever you like from the source it came from.",
            "Remove everything from this device",
            "Keep it",
        )
    }

    @Test
    fun dialogUninstall() = shoot("dialog-uninstall") { question(LumenIcon.DELETE, "Uninstall Genshin Impact?", UNINSTALL_BODY, "Uninstall", "Keep it") }

    @Test
    fun dialogResetSettings() = shoot("dialog-reset") {
        navigate(Destination.Settings)
        question(LumenIcon.RESTART, "Reset Lumen settings?", "Profiles, sign-ins, theme and library stay.", "Reset", "Keep them")
    }

    @Test
    fun dialogServiceLost() = shoot("dialog-service-lost") {
        question(
            LumenIcon.ACCESSIBILITY,
            SERVICE_LOST_TITLE,
            SERVICE_LOST_BODY,
            "Turn on",
            "Not now",
            warning = false,
            startOnYes = true,
            scrimAlpha = ShellDialog.DEEP_SCRIM,
        )
    }

    @Test
    fun dialogStopDownloads() = shoot("dialog-stop-downloads") {
        navigate(Destination.Settings)
        askStopMediaDownloads()
    }

    @Test
    fun dialogThemedNord() = shoot("dialog-nord", settings = UiSettings(themeId = "nord"), afterSettle = listOf(InputAction.RIGHT)) {
        question(LumenIcon.ACCESSIBILITY, SERVICE_LOST_TITLE, SERVICE_LOST_BODY, "Turn on", "Not now", warning = false)
    }

    @Test
    fun dialogThemedLatteDanger() = shoot("dialog-latte", settings = UiSettings(themeId = "catppuccin-latte"), afterSettle = listOf(InputAction.RIGHT)) {
        question(LumenIcon.PERSON, "Remove Matt?", "Their favourites and playtime are deleted.", "Remove", "Keep")
    }

    @Test
    fun dialogMediaConsentOnSwitch() = shoot("dialog-media-consent-switch", downloads = MediaDownloads(consent = MediaConsent.UNASKED), afterSettle = listOf(InputAction.UP))

    private fun ShellController.question(
        icon: LumenIcon,
        title: String,
        body: String,
        yes: String,
        no: String,
        warning: Boolean = true,
        startOnYes: Boolean = false,
        scrimAlpha: Float = ShellDialog.SCRIM,
    ) = openDialog(
        ShellDialog(
            icon = icon,
            title = title,
            body = body,
            yesLabel = yes,
            noLabel = no,
            warning = warning,
            widthSu = ShellDialog.WIDTH,
            scrimAlpha = scrimAlpha,
            startOnYes = startOnYes,
            onYes = {},
            onNo = {},
        ),
    )

    // The top-right cards: a notice of each kind, a notice below the download card, the session card.
    @Test
    fun noticeAlert() = shoot("notice-alert") { showNotice("Couldn't start BALL x PIT", "It closed as soon as it opened.") }

    @Test
    fun noticeDone() = shoot("notice-done") { showNotice("Settings reset", "", dev.odinportal.lumen.home.shell.NoticeKind.DONE) }

    @Test
    fun noticeInfoLong() = shoot("notice-info-long") {
        showNotice(
            "The Legend of Heroes: Trails through Daybreak II is downloading",
            "GameNative is still fetching it, so Lumen shows it in the library as soon as the download finishes.",
            dev.odinportal.lumen.home.shell.NoticeKind.INFO,
        )
    }

    @Test
    fun noticeBelowDownloadCard() = shoot(
        "notice-below-card",
        ingest = IngestState.Running(done = 11, total = 40, currentTitle = "Hollow Knight"),
    ) { showNotice("Couldn't load Steam art", "Steam didn't answer.") }

    @Test
    fun sessionCard() = shoot("session-card") {
        showSessionEnded(listOf(dev.odinportal.lumen.core.session.EndedSession("hollow", 47 * 60_000L)))
    }

    @Test
    fun downloadCard() = shoot("download-card", ingest = IngestState.Running(done = 11, total = 40, currentTitle = "Hollow Knight"))

    @Test
    fun steamGridDbKey() = shoot("steamgriddb-key") {
        navigate(Destination.Settings)
        navigate(Destination.SteamGridDbKey)
    }

    @Test
    fun hiddenGames() = shoot("hidden-games") {
        navigate(Destination.Settings)
        navigate(Destination.HiddenGames)
    }

    @Test
    fun apps() = shoot("apps") { showSampleApps() }

    @Test
    fun appsScrolled() = shoot("apps-scrolled", afterSettle = List(4) { InputAction.DOWN } + InputAction.RIGHT) { showSampleApps(count = 33) }

    /** [count] installed apps with launcher icons: adaptive ones (a colour behind a white mark) and legacy discs. */
    private fun ShellController.showSampleApps(count: Int = 12) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val packages = org.robolectric.Shadows.shadowOf(context.packageManager)
        val names = listOf("Chrome", "Files", "Play Store", "RetroArch", "GameNative", "Moonlight", "Settings", "Camera", "YouTube", "Spotify", "Discord", "Steam Link")
        shell.systemActions.apps = List(count) { i ->
            val name = names[i % names.size]
            val pkg = "sample.app$i"
            packages.installPackage(android.content.pm.PackageInfo().apply { packageName = pkg; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = pkg } })
            val hue = (i % names.size) * 360f / names.size
            val color = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.7f, 0.85f))
            val icon = if (i % 4 == 3) SampleDisc(color) else android.graphics.drawable.AdaptiveIconDrawable(android.graphics.drawable.ColorDrawable(color), SampleMark())
            packages.setApplicationIcon(pkg, icon)
            dev.odinportal.lumen.home.shell.InstalledApp(name, pkg)
        }
        navigate(Destination.Apps)
    }

    /** Fake apps [icons] (package to colour) with adaptive launcher icons: the colour behind a white mark. */
    private fun installAppIcons(icons: Map<String, Int>) {
        dev.odinportal.lumen.home.images.AppIcons.clear()
        if (icons.isEmpty()) return
        val context = ApplicationProvider.getApplicationContext<Application>()
        val packages = org.robolectric.Shadows.shadowOf(context.packageManager)
        icons.forEach { (pkg, color) ->
            packages.installPackage(android.content.pm.PackageInfo().apply { packageName = pkg; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = pkg } })
            packages.setApplicationIcon(pkg, android.graphics.drawable.AdaptiveIconDrawable(android.graphics.drawable.ColorDrawable(color), SampleMark()))
        }
    }

    private class SampleMark : android.graphics.drawable.Drawable() {
        override fun draw(canvas: android.graphics.Canvas) {
            val b = bounds
            val r = b.width() * 0.2f
            canvas.drawRoundRect(b.exactCenterX() - r, b.exactCenterY() - r, b.exactCenterX() + r, b.exactCenterY() + r, r / 3, r / 3, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE })
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }

    private class SampleDisc(private val tint: Int) : android.graphics.drawable.Drawable() {
        override fun draw(canvas: android.graphics.Canvas) {
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = tint }
            canvas.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(), bounds.width() / 2f, paint)
            paint.color = android.graphics.Color.WHITE
            canvas.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(), bounds.width() / 5f, paint)
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }

    @Test
    fun systemStatus() = shoot("system-status") { navigate(Destination.Capabilities) }

    @Test
    fun about() = shoot("about") { navigate(Destination.About) }

    @Test
    fun onboarding() = shoot("onboarding", onboarding = true)

    @Test
    fun idle() = shoot("idle", idleScreen = true)

    @Test
    fun gameOptions() = shoot("game-options") { navigate(Destination.GameOptions("hollow")) }

    @Test
    fun startMenu() = shoot("start-menu", afterSettle = listOf(InputAction.MENU))

    @Test
    fun spotlightStartMenu() = shoot("spotlight-start-menu", mode = HomeMode.SPOTLIGHT, afterSettle = listOf(InputAction.MENU))

    @Test
    fun search() = shoot("search") { navigate(Destination.Search) }

    @Test
    fun store() = shoot("store", store = true) { navigate(Destination.Store) }

    @Test
    fun activity() = shoot("activity", activity = sampleActivity()) { navigate(Destination.Activity) }

    @Test
    fun achievementsHub() = shoot("achievements-hub", steam = true) { navigate(Destination.AchievementsHub) }

    @Test
    fun achievements() = shoot("achievements", steam = true) { navigate(Destination.Achievements(PERSONA)) }

    @Test
    fun notice() = shoot("notice", afterSettleRun = { showNotice("Couldn't start Elden Ring", "GameNative isn't installed.") })

    @Test
    fun launchCover() = shoot("launch-cover", afterSettleRun = { launch(shell.library.games.value.first { it.id == "hollow" }) })

    @Test
    fun notInstalled() = shoot("not-installed") { navigate(Destination.NotInstalled("portal")) }

    @Test
    fun profiles() = shoot("profiles") { navigate(Destination.Who()) }

    @Test
    fun themePicker() = shoot("theme-picker") { navigate(Destination.ThemePicker()) }

    @Test
    fun capturesEmpty() = shoot("captures-empty") { navigate(Destination.Captures) }

    @Test
    fun newsEmpty() = shoot("news-empty") { navigate(Destination.News) }

    @Test
    fun update() = shoot("update") { navigate(Destination.Update) }

    @Test
    fun setupCheck() = shoot("setup-check") { navigate(Destination.SetupCheck) }

    @Test
    fun gameSources() = shoot("game-sources", folder = FOLDER_URI, installed = setOf(GameSource.GAMENATIVE, GameSource.DROIDDECK)) {
        navigate(Destination.GameSources)
    }

    @Test
    fun gameSourcesAdvanced() = shoot(
        "game-sources-advanced",
        folder = FOLDER_URI,
        installed = setOf(GameSource.GAMENATIVE, GameSource.DROIDDECK),
        afterSettle = listOf(InputAction.DOWN, InputAction.CONFIRM, InputAction.DOWN),
    ) { navigate(Destination.GameSources) }

    @Test
    fun steamSignIn() = shoot("steam-sign-in") { navigate(Destination.SteamSignIn) }

    /** Game sources with GameNative, DroidDeck and Moonlight installed: each card shows the app's own icon. */
    @Test
    fun gameSourcesAppIcons() = shoot(
        "game-sources-icons",
        folder = FOLDER_URI,
        installed = ALL_SOURCE_APPS,
        appIcons = SOURCE_APP_ICONS,
        afterSettle = listOf(InputAction.RIGHT),
    ) { navigate(Destination.GameSources) }

    /** The setup check with the source apps and Shizuku installed (their icons), GameNative's Steam card first. */
    @Test
    fun setupCheckAppIcons() = shoot(
        "setup-check-icons",
        installed = setOf(GameSource.GAMENATIVE, GameSource.DROIDDECK),
        appIcons = SOURCE_APP_ICONS,
    ) { navigate(Destination.SetupCheck) }

    /** The empty GameNative tab signed out of Steam: the compact code beside the two steps. */
    @Test
    fun emptyGameNativeSteamCode() = shoot(
        "empty-gamenative-qr",
        installed = setOf(GameSource.GAMENATIVE),
        games = sampleGames().filter { it.source != GameSource.GAMENATIVE },
        afterSettle = listOf(InputAction.PREV_TAB),
    )

    /** The empty Moonlight tab with no PC set up and one found on the network. */
    @Test
    fun emptyMoonlightFoundPc() = shoot(
        "empty-moonlight-found",
        installed = setOf(GameSource.MOONLIGHT),
        games = sampleGames().filter { it.source != GameSource.MOONLIGHT },
        pcHosts = dev.odinportal.lumen.home.fakes.FakePcHosts().apply {
            foundFlow.value = listOf(dev.odinportal.lumen.core.pchost.FoundHost("tonky", dev.odinportal.lumen.core.pchost.HostAddress("192.168.1.20")))
        },
        afterSettle = listOf(InputAction.NEXT_TAB, InputAction.NEXT_TAB),
    )

    /** The empty Moonlight tab still looking for a PC. */
    @Test
    fun emptyMoonlightSearching() = shoot(
        "empty-moonlight-searching",
        installed = setOf(GameSource.MOONLIGHT),
        games = sampleGames().filter { it.source != GameSource.MOONLIGHT },
        pcHosts = dev.odinportal.lumen.home.fakes.FakePcHosts(),
        afterSettle = listOf(InputAction.NEXT_TAB, InputAction.NEXT_TAB),
    )

    @Test
    fun profileMenu() = shoot(
        "profile-menu",
        mode = HomeMode.SPOTLIGHT,
        profiles = sampleProfiles(askAtStart = false),
        afterSettle = listOf(InputAction.UP, InputAction.CONFIRM),
    )

    @Test
    fun whoIsPlaying() = shoot("who-is-playing", profiles = sampleProfiles(askAtStart = true)) { navigate(Destination.Who()) }

    @Test
    fun pinPad() = shoot("pin-pad", afterSettleRun = { chooseParentalPin() })

    @Test
    fun quickPanel() = shootQuickPanel("quick-panel", focus = null)

    /** The panel scrolled to its end: the focus on Sleep, a kids' profile's time left in the header. */
    @Test
    fun quickPanelEnd() = shootQuickPanel("quick-panel-end", focus = dev.odinportal.lumen.home.launch.QuickItem.SLEEP)

    private fun shootQuickPanel(name: String, focus: dev.odinportal.lumen.home.launch.QuickItem?) {
        val controls = dev.odinportal.lumen.home.launch.FakeQuickControls(
            root = true,
            bluetoothNow = dev.odinportal.lumen.home.launch.BluetoothStatus(on = true, audioDevice = "WH-1000XM5 Wireless Headphones"),
        )
        val state = dev.odinportal.lumen.home.launch.QuickPanelState(
            controls,
            dev.odinportal.lumen.home.launch.FakeQuickActions(),
            "Hollow Knight",
            focus,
        )
        state.play = dev.odinportal.lumen.home.launch.PlayFigures(
            sessionMillis = 72 * 60_000L,
            todayMillis = 125 * 60_000L,
            leftMillis = if (focus == null) null else 8 * 60_000L,
        )
        // the panel opens on its icons; Left goes into the page's rows, onto [focus]
        if (focus != null) state.onAction(dev.odinportal.lumen.home.input.InputAction.LEFT, isRepeat = false)
        render(name) {
            // over a game: a dark stand-in for it
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF1B2433)))
            dev.odinportal.lumen.home.theme.LumenTheme(settings = UiSettings(reducedMotion = true), reducedMotion = true) {
                dev.odinportal.lumen.home.launch.QuickPanel(state, dev.odinportal.lumen.home.shell.BatteryInfo(53, charging = false))
            }
        }
        settle()
        capture(name)
    }

    /** Three players, one of them a kid, the first signed in. */
    private fun sampleProfiles(askAtStart: Boolean) = dev.odinportal.lumen.home.shell.ProfileBook(
        listOf(
            dev.odinportal.lumen.home.shell.Profile("matt", "Matt", "selene", emptySet(), HomeMode.SPOTLIGHT),
            dev.odinportal.lumen.home.shell.Profile("alex", "Alexandra", "nord", emptySet(), HomeMode.SHELF),
            dev.odinportal.lumen.home.shell.Profile(
                "kid", "Sam", "selene", emptySet(), HomeMode.SPOTLIGHT,
                kids = dev.odinportal.lumen.home.shell.KidsSettings(allowedGames = setOf("celeste", "stardew")),
            ),
        ),
        activeId = "matt",
        askAtStart = askAtStart,
    )

    /** Opens Settings on [group]'s rows, as if it had been left there. */
    /** Opens Settings on [group]'s page with [row] focused (on no row, Settings opens on the groups' page). */
    private fun ShellController.openSettingsOn(group: SettingsGroup, row: String) {
        lastSettingsKey = SettingsPlace(group, row).encode()
        navigate(Destination.Settings)
    }

    private fun shoot(
        name: String,
        onboarding: Boolean = false,
        idleScreen: Boolean = false,
        folder: String? = null,
        scrollToKey: String? = null,
        mode: HomeMode = HomeMode.SHELF,
        installed: Set<GameSource> = emptySet(),
        trailerDelayMillis: Long = TimeUnit.HOURS.toMillis(1),
        afterSettle: List<InputAction> = emptyList(),
        downloads: MediaDownloads = MediaDownloads(consent = MediaConsent.ALLOWED),
        ingest: IngestState = IngestState.Idle,
        store: Boolean = false,
        steam: Boolean = false,
        activity: dev.odinportal.lumen.core.session.PlayActivity = dev.odinportal.lumen.core.session.PlayActivity.EMPTY,
        afterSettleRun: ShellController.() -> Unit = {},
        settings: UiSettings = UiSettings(),
        profiles: dev.odinportal.lumen.home.shell.ProfileBook? = null,
        compat: Boolean = false,
        games: List<GameEntry>? = null,
        pcHosts: dev.odinportal.lumen.core.pchost.PcHosts = dev.odinportal.lumen.core.pchost.NoPcHosts,
        appIcons: Map<String, Int> = emptyMap(),
        setUpNavigation: ShellController.() -> Unit = {},
    ) {
        installAppIcons(appIcons)
        val idle = if (idleScreen) {
            IdleController(scope, clock = { 0L }, policy = IdlePolicy(0, 0, 0, 0, TimeUnit.HOURS.toMillis(1), TimeUnit.HOURS.toMillis(1)))
        } else {
            IdleController(scope, clock = { 0L })
        }
        shell = FakeShell(
            games = games ?: (sampleGames() + (if (steam) steamGames() else emptyList()) + (if (compat) listOf(compatGame()) else emptyList())),
            scope = scope,
            pcHosts = pcHosts,
            steam = if (steam) sampleSteam() else dev.odinportal.lumen.home.fakes.FakeSteamAccount(),
            store = if (store) sampleStore() else null,
            activity = activity,
            idle = idle,
            capabilityProbe = SampleProbe,
            metadata = FakeMetadataRepository(sampleMetadata()),
            sourceApps = FakeSourceApps(installed),
            trailerPolicy = TrailerPolicy(delayMillis = trailerDelayMillis),
            trailerPlayers = FakeTrailerPlayers(autoFirstFrame = true),
            mediaStorage = FakeMediaStorage(downloads),
            profileStore = dev.odinportal.lumen.home.shell.MemoryProfileStore().apply { profiles?.let { write(it) } },
            gameNativeCompat = dev.odinportal.lumen.home.fakes.FakeGameNativeCompat(
                if (compat) mapOf("STEAM_2062430" to dev.odinportal.lumen.core.library.GameNativeVerdict.WORKS) else emptyMap(),
            ),
        )
        shell.metadata.ingest.value = ingest
        shell.settings.state.value = settings
        shell.preferences.setHomeMode(mode)
        shell.library.folder.value = folder
        shell.library.report.value = RefreshReport(
            finishedAtMillis = System.currentTimeMillis(),
            results = listOf(
                SourceRefreshResult(GameSource.ANDROID_NATIVE, 9, null),
                SourceRefreshResult(GameSource.GAMENATIVE, 0, "Lumen lost access to the GameNative folder. Choose it again in Settings."),
                SourceRefreshResult(GameSource.MOONLIGHT, 1, null),
            ),
        )
        val controller = ShellController(shell.deps, startWithOnboarding = onboarding)
        controller.setUpNavigation()
        if (idleScreen) idle.start()

        render(name) {
            // Ken Burns slides chain without end and never let the test go idle.
            LumenShell(controller, systemReducedMotion = idleScreen)
        }
        settle()
        compose.runOnUiThread { controller.afterSettleRun() }
        afterSettle.forEach { action ->
            compose.runOnUiThread { controller.onAction(action, isRepeat = false) }
            compose.waitForIdle()
        }
        settle()
        if (scrollToKey != null) {
            compose.onNode(hasScrollToKeyAction()).performScrollToKey(scrollToKey)
            settle()
        }

        capture(name)
    }

    /** [content] in an exact box of the panel's size, at the panel's real height (for the scale). */
    private fun render(name: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            val density = LocalDensity.current
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.requiredSize(with(density) { panel.widthPx.toDp() }, with(density) { panel.heightPx.toDp() }).testTag(SCREEN_TAG)) {
                    // the panel's real height: Robolectric's display density is the logical one, not the panel's
                    androidx.compose.runtime.CompositionLocalProvider(dev.odinportal.lumen.home.theme.LocalPanelHeightInches provides panel.heightInches) {
                        content()
                    }
                }
            }
        }
    }

    /** Writes the panel box as `<name>.png` and audits its layout. */
    private fun capture(name: String) {
        val bitmap = compose.onNodeWithTag(SCREEN_TAG).captureToImage().asAndroidBitmap()
        assertEquals(panel.widthPx, bitmap.width)
        assertEquals(panel.heightPx, bitmap.height)
        outDir.mkdirs()
        File(outDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        audit(name, LayoutAudit.run(compose, SCREEN_TAG, panel))
    }

    /** Lets Coil's IO-thread decodes land on the main looper and animations finish. */
    private fun settle() {
        repeat(SETTLE_ROUNDS) {
            compose.waitForIdle()
            Thread.sleep(SETTLE_SLEEP_MILLIS)
        }
        compose.mainClock.advanceTimeBy(2_000L)
        compose.waitForIdle()
    }

    private fun steamGames(): List<GameEntry> = listOf(
        game(PERSONA, "Persona 5 Royal", GameSource.GAMENATIVE, System.currentTimeMillis() - TimeUnit.DAYS.toMillis(2), TimeUnit.HOURS.toMillis(80), GameArtwork()),
        game("gamenative:STEAM:1222140", "Detroit: Become Human", GameSource.GAMENATIVE, null, TimeUnit.HOURS.toMillis(12), GameArtwork()),
    )

    private fun sampleSteam(): dev.odinportal.lumen.home.fakes.FakeSteamAccount {
        fun achievement(name: String, percent: Double, unlocked: Boolean) = dev.odinportal.lumen.core.steam.GameAchievement(
            dev.odinportal.lumen.core.steam.SteamAchievementInfo(name, name, "Clear the $name palace without being spotted once", null, null, false, percent),
            unlocked,
            if (unlocked) 1_733_000_000L else 0L,
        )
        val steam = dev.odinportal.lumen.home.fakes.FakeSteamAccount(dev.odinportal.lumen.core.steam.SteamAccountState.SignedIn("p", "1", 1))
        steam.achievementsFor = { appId ->
            val names = listOf("Kamoshida", "Madarame", "Kaneshiro", "Futaba", "Okumura", "Niijima", "Shido", "Mementos")
            dev.odinportal.lumen.core.steam.GameAchievements(
                names.mapIndexed { i, n -> achievement(n, 70.0 - i * 9, unlocked = appId == 1687950 && i < 5) },
                playerKnown = false,
                playerError = null,
            )
        }
        return steam
    }

    private fun sampleStore(): dev.odinportal.lumen.core.store.StoreCatalog {
        val folder = File(artDir, "store").apply { deleteRecursively(); mkdirs() }
        val items = listOf(
            dev.odinportal.lumen.core.store.StoreItem("gog", "GOG", "1170675521", "Alice VR", null, price = "US\$0.49", oldPrice = "US\$9.99", discount = 95, link = "https://www.gog.com/en/game/alice_vr"),
            dev.odinportal.lumen.core.store.StoreItem("gog", "GOG", "42", "The Witcher 3: Wild Hunt - Complete Edition", null, price = "US\$9.99", oldPrice = "US\$49.99", discount = 80, link = "https://www.gog.com/en/game/witcher"),
            dev.odinportal.lumen.core.store.StoreItem("gog", "GOG", "43", "Disco Elysium", null, price = "US\$9.99", link = "https://www.gog.com/en/game/disco"),
        )
        File(folder, "store-cache.json").writeText(
            dev.odinportal.lumen.core.store.StoreCache.write(
                dev.odinportal.lumen.core.store.StoreState(lists = mapOf("gog:sale" to items), loadedAt = 1L, country = "US"),
            ),
        )
        val offline = object : dev.odinportal.lumen.core.metadata.MetadataHttp {
            override suspend fun get(url: String, headers: Map<String, String>, maxBytes: Int): ByteArray = throw java.io.IOException("offline")
            override suspend fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String>, maxBytes: Int): ByteArray =
                throw java.io.IOException("offline")
        }
        return dev.odinportal.lumen.core.store.StoreCatalog(
            scope, offline, folder,
            owned = { dev.odinportal.lumen.core.store.StoreOwned.NONE },
            deviceCountry = { "US" },
            io = Dispatchers.Main.immediate,
        )
    }

    private fun sampleActivity(): dev.odinportal.lumen.core.session.PlayActivity {
        val minute = TimeUnit.MINUTES.toMillis(1)
        return dev.odinportal.lumen.core.session.PlayActivity(
            weekMillis = listOf(0L, 0L, 0L, 30 * minute, 40 * minute, 17 * minute, 0L),
            streakDays = 3,
            monthByGame = mapOf("hollow" to 260 * minute, "celeste" to 125 * minute, "eldenring" to 97 * minute, "stardew" to 40 * minute),
            lastMonthMillis = 300 * minute,
            facts = mapOf(
                "hollow" to dev.odinportal.lumen.core.session.SessionFacts(9, 82 * minute, 29 * minute),
                "celeste" to dev.odinportal.lumen.core.session.SessionFacts(4, 44 * minute, 31 * minute),
            ),
        )
    }

    /** The most recently played game: BALL x PIT from GameNative, which GameNative's list rates "Plays well". */
    private fun compatGame(): GameEntry = game(
        BALL_X_PIT, "BALL x PIT", GameSource.GAMENATIVE, System.currentTimeMillis() - TimeUnit.MINUTES.toMillis(30), TimeUnit.HOURS.toMillis(14),
        GameArtwork(
            iconUri = art("ballxpit-icon", 256, 256, 280f, 20f),
            coverUri = art("ballxpit-cover", 424, 636, 280f, 20f),
            heroUri = art("ballxpit-hero", 960, 540, 280f, 20f),
        ),
    )

    private fun sampleGames(): List<GameEntry> {
        val now = System.currentTimeMillis()
        val hour = TimeUnit.HOURS.toMillis(1)
        val day = TimeUnit.DAYS.toMillis(1)
        fun full(id: String, hueA: Float, hueB: Float) = GameArtwork(
            iconUri = art("$id-icon", 256, 256, hueA, hueB),
            coverUri = art("$id-cover", 424, 636, hueA, hueB),
            heroUri = art("$id-hero", 960, 540, hueA, hueB),
        )
        fun icon(id: String, hueA: Float, hueB: Float) = GameArtwork(iconUri = art("$id-icon", 256, 256, hueA, hueB))
        return listOf(
            game("hollow", "Hollow Knight", GameSource.ANDROID_NATIVE, now - 2 * hour, 41 * hour, full("hollow", 205f, 240f), favourite = true),
            game("celeste", "Celeste", GameSource.ANDROID_NATIVE, now - day, 12 * hour, full("celeste", 320f, 260f)),
            game("eldenring", "Elden Ring", GameSource.GAMENATIVE, now - 3 * day, 64 * hour, full("eldenring", 40f, 20f)),
            game("cyberpunk", "Cyberpunk 2077 (Ultimate Edition)", GameSource.MOONLIGHT, now - 9 * day, 23 * hour, full("cyberpunk", 55f, 330f)),
            game("stardew", "Stardew Valley", GameSource.ANDROID_NATIVE, now - 4 * day, 88 * hour, icon("stardew", 100f, 150f)),
            game("balatro", "Balatro", GameSource.ANDROID_NATIVE, now - 5 * day, 9 * hour, icon("balatro", 0f, 280f)),
            game("deadcells", "Dead Cells", GameSource.ANDROID_NATIVE, null, 0L, icon("deadcells", 15f, 200f)),
            game("terraria", "Terraria", GameSource.ANDROID_NATIVE, null, 0L, icon("terraria", 120f, 30f)),
            game("vampire", "Vampire Survivors", GameSource.ANDROID_NATIVE, null, 0L, GameArtwork()),
            game("portal", "Portal 2", GameSource.GAMENATIVE, null, 0L, GameArtwork()),
            game("disco", "Disco Elysium - The Final Cut", GameSource.GAMENATIVE, null, 0L, GameArtwork()),
            game("outer", "Outer Wilds", GameSource.ANDROID_NATIVE, null, 0L, GameArtwork()),
            game("raid", "RAID: Shadow Legends", GameSource.ANDROID_NATIVE, null, 0L, GameArtwork(), hidden = true),
        )
    }

    /** Ingest output for the games with full art: the derivatives a real ingest writes, as local files. */
    private fun sampleMetadata(): Map<String, GameMetadata> {
        fun meta(
            id: String,
            title: String,
            hueA: Float,
            hueB: Float,
            brightness: Float,
            genres: List<String>,
            developer: String,
            publisher: String,
            released: String,
            description: String,
            trailer: Boolean,
        ) = id to GameMetadata(
            gameId = id,
            description = description,
            developer = developer,
            publisher = publisher,
            releaseDate = released,
            genres = genres,
            coverUri = art("$id-meta-cover", 480, 720, hueB, hueA),
            squareUri = art("$id-square", 384, 384, hueA, hueB),
            heroUri = art("$id-meta-hero", 1920, 1080, hueA, hueB),
            logoUri = logo("$id-logo", title),
            screenshotUris = (0 until 6).map { art("$id-shot$it", 896, 504, hueA + it * 24f, hueB - it * 18f) },
            trailers = if (trailer) {
                listOf(Trailer("Launch trailer", art("$id-poster", 896, 504, hueB, hueA), "https://example.test/$id.mpd", null, null))
            } else {
                emptyList()
            },
            heroBrightness = brightness,
        )
        return mapOf(
            meta(
                "hollow", "HOLLOW KNIGHT", 205f, 240f, 0.32f, listOf("Metroidvania", "Action", "Indie"),
                "Team Cherry", "Team Cherry", "2017-02-24",
                "<p>Forge your own path in Hollow Knight! An epic action adventure through a vast ruined kingdom of " +
                    "insects and heroes. Explore twisting caverns, battle tainted creatures and befriend bizarre bugs, " +
                    "all in a classic, hand-drawn 2D style.</p><p>Brave the depths of a forgotten kingdom.</p>",
                trailer = true,
            ),
            meta(
                "celeste", "CELESTE", 320f, 260f, 0.55f, listOf("Platformer", "Indie"),
                "Maddy Makes Games", "Maddy Makes Games", "2018-01-25",
                "Help Madeline survive her inner demons on her journey to the top of Celeste Mountain.",
                trailer = true,
            ),
            meta(
                "eldenring", "ELDEN RING", 40f, 20f, 0.7f, listOf("Action RPG", "Open world"),
                "FromSoftware", "Bandai Namco", "2022-02-25",
                "Rise, Tarnished, and be guided by grace to brandish the power of the Elden Ring.",
                trailer = false,
            ),
        )
    }

    /** A stand-in logo: the title in heavy white letters with a soft shadow on a transparent ground. */
    private fun logo(name: String, text: String): String {
        val file = File(artDir, "$name.png")
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 150f
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD)
            setShadowLayer(12f, 0f, 6f, 0x99000000.toInt())
        }
        val width = (paint.measureText(text) + 60f).toInt()
        val bitmap = Bitmap.createBitmap(width, 220, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawText(text, 30f, 165f, paint)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file.absolutePath
    }

    private fun game(
        id: String,
        title: String,
        source: GameSource,
        lastPlayed: Long?,
        playMillis: Long,
        artwork: GameArtwork,
        favourite: Boolean = false,
        hidden: Boolean = false,
    ) = GameEntry(
        id = id,
        title = title,
        packageName = "",
        component = null,
        source = source,
        lastPlayedAtMillis = lastPlayed,
        totalPlayMillis = playMillis,
        artwork = artwork,
        isFavourite = favourite,
        isHidden = hidden,
    )

    /** A generated stand-in for game art: a two-hue gradient with a soft light and a darker ground. */
    private fun art(name: String, width: Int, height: Int, hueA: Float, hueB: Float): String {
        val file = File(artDir, "$name.png")
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val from = android.graphics.Color.HSVToColor(floatArrayOf(hueA, 0.7f, 0.9f))
        val to = android.graphics.Color.HSVToColor(floatArrayOf(hueB, 0.85f, 0.25f))
        paint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), from, to, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        val radius = minOf(width, height) * 0.45f
        paint.shader = RadialGradient(width * 0.68f, height * 0.34f, radius, 0x88FFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawCircle(width * 0.68f, height * 0.34f, radius, paint)
        val ground = android.graphics.Color.HSVToColor(0xCC, floatArrayOf(hueB, 0.6f, 0.12f))
        paint.shader = LinearGradient(0f, height * 0.55f, 0f, height.toFloat(), 0x00000000, ground, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, height * 0.55f, width.toFloat(), height.toFloat(), paint)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file.absolutePath
    }

    private object SampleProbe : CapabilityProbe {
        override suspend fun probe() = CapabilityReport(
            deviceLabel = "AYN Odin 3 Portal",
            items = listOf(
                CapabilityItem("launch", "Launch games", CapabilityStatus.AVAILABLE, "Lumen can start installed apps and games."),
                CapabilityItem("usage", "Usage access", CapabilityStatus.UNAVAILABLE, "Not granted. Playtime counts only games started from Lumen."),
                CapabilityItem("home", "Default home", CapabilityStatus.DEGRADED, "Lumen is installed as a home app but not the default."),
            ),
        )
    }

    companion object {
        private const val SCREEN_TAG = "screenshot:root"
        private const val PERSONA = "gamenative:STEAM:1687950"
        private const val BALL_X_PIT = "gamenative:STEAM:2062430"
        private const val REMOVE_GAME_BODY = "The game stays installed."
        private const val UNINSTALL_BODY = "The app and its data are deleted."
        private const val SERVICE_LOST_TITLE = "Lumen loading screen is off"
        private const val SERVICE_LOST_BODY = "Double Home needs it too."
        private const val SETTLE_ROUNDS = 25
        private const val SETTLE_SLEEP_MILLIS = 40L
        private val ALL_SOURCE_APPS = setOf(GameSource.GAMENATIVE, GameSource.DROIDDECK, GameSource.MOONLIGHT)

        /** Stand-ins for the source apps' (FakeSourceApps' packages) and Shizuku's launcher icons, each its own colour. */
        private val SOURCE_APP_ICONS = mapOf(
            "test.gamenative" to 0xFF7C4DFF.toInt(),
            "test.droiddeck" to 0xFF2E9E6A.toInt(),
            "test.moonlight" to 0xFF3D5AFE.toInt(),
            dev.odinportal.lumen.home.screens.SHIZUKU_PACKAGE to 0xFF00897B.toInt(),
        )
        private const val FOLDER_URI = "content://com.android.externalstorage.documents/tree/primary%3AGameNative%2FFrontend"
    }
}
