package dev.odinportal.lumen.home.screens

import android.app.Application
import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.request.allowHardware
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.core.metadata.MetadataHttp
import dev.odinportal.lumen.core.store.StoreCatalog
import dev.odinportal.lumen.core.store.StoreOwned
import dev.odinportal.lumen.home.fakes.FakeMetadataRepository
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.MemoryProfileStore
import dev.odinportal.lumen.home.shell.Profile
import dev.odinportal.lumen.home.shell.ProfileBook
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.theme.LumenAlpha
import dev.odinportal.lumen.home.theme.LumenColors
import dev.odinportal.lumen.home.ui.ChoiceListKeys
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The popup panels as frosted glass (user, 2026-12-06): on a device the screen behind is blurred (Haze) under a light
 * theme tint; Robolectric draws no RenderEffect blur, so these renders show the fallback glass (before Android 12, no
 * blur source, high contrast): near-opaque, nothing behind legible. Renders at 1920x1080 go to build/screenshots/psmenu-*.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w840dp-h480dp-land-369dpi")
class TranslucentMenuLookTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var router: InputRouter
    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("psmenu").toFile()
        val context = ApplicationProvider.getApplicationContext<Application>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).allowHardware(false).build())
    }

    @After
    fun tearDown() {
        if (::router.isInitialized) router.reset()
        if (::scope.isInitialized) scope.cancel()
        dir.deleteRecursively()
    }

    @Test
    fun theFixedVantablackGlassIsTranslucentAndNearOpaqueWithoutBlur() {
        val colors = LumenColors.Vantablack
        val frost = colors.panelFrost.alpha
        assertTrue("frost: $frost", frost in 0.35f..0.55f)
        val alpha = colors.panelGlass.alpha
        assertTrue("fallback: $alpha", alpha >= 0.85f && alpha < 1f)
        assertEquals(1f, colors.withHighContrast().panelGlass.alpha, 0f)
        assertEquals(LumenAlpha.PANEL_GLASS, colors.panelGlass.alpha, 0.005f)
        // a panel over other controls (a Settings dropdown) is opaque
        assertEquals(1f, colors.panelGlassOverControls.alpha, 0f)
        assertEquals(1f, colors.withHighContrast().panelGlassOverControls.alpha, 0f)
    }

    /** Bright vertical stripes (yellow, cyan, white, orange) 60 px wide: art that shows whether a panel lets it through. */
    private fun brightHero(): String {
        val file = File(dir, "hero.png")
        val colors = intArrayOf(0xFFFFE14D.toInt(), 0xFF4DE1FF.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF8A3D.toInt())
        val bitmap = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        for (x in 0 until 1920) {
            val c = colors[(x / 60) % colors.size]
            for (y in 0 until 1080) bitmap.setPixel(x, y, c)
        }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return "file:///" + file.absolutePath.replace(File.separatorChar, '/').trimStart('/')
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    private fun settle() {
        repeat(6) {
            compose.waitForIdle()
            Thread.sleep(50)
        }
        compose.mainClock.advanceTimeBy(2_000L)
        compose.waitForIdle()
    }

    private fun start(shell: FakeShell, controller: ShellController) {
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent {
            val density = LocalDensity.current
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.requiredSize(with(density) { 1920.toDp() }, with(density) { 1080.toDp() }).testTag(ROOT)) {
                    LumenShell(controller, systemReducedMotion = true)
                }
            }
        }
        settle()
    }

    private fun save(screen: Bitmap, name: String) {
        File("build/screenshots").mkdirs()
        File("build/screenshots/$name.png").outputStream().use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Opens the profile menu over the striped Spotlight art and returns the screen and the empty strip right of the name. */
    private fun profileMenuOver(highContrast: Boolean, name: String): Pair<Bitmap, List<Int>> {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val games = (1..6).map { fakeGame(it) }
        val metadata = games.associate { it.id to GameMetadata(it.id, heroUri = brightHero()) }
        val profiles = MemoryProfileStore().apply {
            write(ProfileBook(listOf(Profile("p", "Alex", emptySet(), HomeMode.SPOTLIGHT)), activeId = "p", askAtStart = false))
        }
        val shell = FakeShell(games = games, scope = scope, metadata = FakeMetadataRepository(metadata), profileStore = profiles)
        shell.settings.state.value = shell.settings.state.value.copy(highContrast = highContrast)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
        start(shell, controller)
        // the menu's profile item opens it (no avatar in the top bar): Start, Left from Achievements to it, A
        press(KeyEvent.KEYCODE_BUTTON_START)
        repeat(4) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
        press(KeyEvent.KEYCODE_BUTTON_A)
        settle()
        val screen = compose.onNodeWithTag(ROOT).captureToImage().asAndroidBitmap()
        save(screen, name)
        val root = compose.onNodeWithTag(ROOT).fetchSemanticsNode().positionInRoot
        val panel = compose.onNodeWithTag(PROFILE_MENU_TAG).fetchSemanticsNode()
        val first = compose.onNodeWithTag(profileMenuItemTag(ProfileMenu.ITEM_PROFILE)).fetchSemanticsNode()
        // a line through the header, right of the short name, across several stripes
        val y = ((panel.positionInRoot.y + first.positionInRoot.y) / 2f - root.y).toInt()
        val right = (panel.positionInRoot.x + panel.size.width - root.x).toInt() - 24
        val strip = (right - 160 until right).map { screen.getPixel(it, y) }
        return screen to strip
    }

    private fun luminance(c: Int): Float =
        (0.2126f * android.graphics.Color.red(c) + 0.7152f * android.graphics.Color.green(c) + 0.0722f * android.graphics.Color.blue(c)) / 255f

    private fun spread(strip: List<Int>): Int {
        val reds = strip.map { android.graphics.Color.red(it) }
        val blues = strip.map { android.graphics.Color.blue(it) }
        return maxOf(reds.max() - reds.min(), blues.max() - blues.min())
    }

    /** The frost needs a blur source, a device that blurs, and high contrast off. */
    @Test
    fun theFrostIsDrawnOnlyWhereItCanBlurAndNotWithHighContrast() {
        val colors = LumenColors.Vantablack
        val state = dev.chrisbanes.haze.HazeState()
        assertTrue(dev.odinportal.lumen.home.ui.panelFrosted(colors, state, supported = true))
        assertTrue(!dev.odinportal.lumen.home.ui.panelFrosted(colors, state, supported = false))
        assertTrue(!dev.odinportal.lumen.home.ui.panelFrosted(colors, null, supported = true))
        assertTrue(!dev.odinportal.lumen.home.ui.panelFrosted(colors.withHighContrast(), state, supported = true))
    }

    /** Without a blur the bright stripes barely tint the glass: nothing of them is legible, white words read on it. */
    @Test
    fun theProfileMenusFallbackGlassHidesTheArt() {
        val (_, strip) = profileMenuOver(highContrast = false, name = "psmenu-profile-vantablack-fallback")
        assertTrue("hardly anything shows through: spread ${spread(strip)}", spread(strip) <= 24)
        val brightest = strip.maxOf { luminance(it) }
        assertTrue("dark under white words: $brightest", brightest < 0.2f)
    }

    @Test
    fun aLightThemesProfileMenuFallbackIsDrawnToo() {
        val (_, strip) = profileMenuOver(highContrast = false, name = "psmenu-profile-vantablack-fallback-alt")
        assertTrue("hardly anything shows through: spread ${spread(strip)}", spread(strip) <= 24)
    }

    /** With the blur on (a device), the shell and the menu set up Haze's source and effect without failing. */
    @Test
    fun withTheBlurOnTheMenuStillOpensWithItsRows() {
        val was = dev.odinportal.lumen.home.ui.PanelBlur.supported
        dev.odinportal.lumen.home.ui.PanelBlur.supported = true
        try {
            profileMenuOver(highContrast = false, name = "psmenu-profile-blur-on-robolectric")
            compose.onNodeWithTag(profileMenuItemTag(ProfileMenu.ITEM_LOG_OUT)).assertExists()
        } finally {
            dev.odinportal.lumen.home.ui.PanelBlur.supported = was
        }
    }

    @Test
    fun withHighContrastTheProfileMenuIsOpaque() {
        val (_, strip) = profileMenuOver(highContrast = true, name = "psmenu-profile-high-contrast")
        assertTrue("nothing shows through: spread ${spread(strip)}", spread(strip) <= 2)
    }

    private fun offlineStore(scope: CoroutineScope): StoreCatalog {
        val folder = File(dir, "store").apply { mkdirs() }
        val offline = object : MetadataHttp {
            override suspend fun get(url: String, headers: Map<String, String>, maxBytes: Int): ByteArray = throw IOException("offline")
            override suspend fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String>, maxBytes: Int): ByteArray =
                throw IOException("offline")
        }
        return StoreCatalog(scope, offline, folder, owned = { StoreOwned.NONE }, deviceCountry = { "US" }, io = Dispatchers.Main.immediate)
    }

    private fun focusedTag(): String? = compose.onAllNodes(isFocused()).fetchSemanticsNodes()
        .firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    /**
     * A Settings dropdown (Store > Store start tab) sits over its own rows: the controls under it (the focused row's outline,
     * the Store artwork switch) don't show through its glass.
     */
    @Test
    fun aSettingsChoiceListHidesTheControlsUnderIt() {
        val (screen, column) = settingsChoice("psmenu-settings-choice")
        // the glass's sheen fades smoothly; a control under it would show as a sharp step (the row's outline, the switch)
        val step = column.zipWithNext { a, b -> maxOf(kotlin.math.abs(android.graphics.Color.red(a) - android.graphics.Color.red(b)), kotlin.math.abs(android.graphics.Color.blue(a) - android.graphics.Color.blue(b))) }.max()
        assertTrue("nothing under the list shows through: sharpest step $step (${screen.width})", step <= 2)
    }

    /** With the blur on (a device) the list frosts over the rows: Haze's source and effect set up without failing. */
    @Test
    fun withTheBlurOnTheSettingsChoiceListStillOpens() {
        val was = dev.odinportal.lumen.home.ui.PanelBlur.supported
        dev.odinportal.lumen.home.ui.PanelBlur.supported = true
        try {
            settingsChoice("psmenu-settings-choice-blur-on-robolectric")
        } finally {
            dev.odinportal.lumen.home.ui.PanelBlur.supported = was
        }
    }

    /** Opens Store > Store opens on and returns the screen and a column near the list's right edge, past the words. */
    private fun settingsChoice(name: String): Pair<Bitmap, List<Int>> {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val shell = FakeShell(games = listOf(fakeGame(1)), scope = scope, store = offlineStore(scope))
        val controller = ShellController(shell.deps, startWithOnboarding = false)
        controller.navigate(Destination.Settings)
        start(shell, controller)
        repeat(12) { if (focusedTag() != SettingsGroup.STORE.key) press(KeyEvent.KEYCODE_DPAD_DOWN) }
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        repeat(40) { if (focusedTag() != SettingsKeys.STORE_START_TAB) press(KeyEvent.KEYCODE_DPAD_DOWN) }
        press(KeyEvent.KEYCODE_BUTTON_A)
        settle()
        val screen = compose.onNodeWithTag(ROOT).captureToImage().asAndroidBitmap()
        save(screen, name)
        val root = compose.onNodeWithTag(ROOT).fetchSemanticsNode().positionInRoot
        val list = compose.onNodeWithTag(ChoiceListKeys.LIST).fetchSemanticsNode()
        val second = compose.onNodeWithTag(ChoiceListKeys.option(1)).fetchSemanticsNode()
        // a column near the list's right edge, below the first (focused) option and its outline, past every option's words
        val x = (list.positionInRoot.x + list.size.width - root.x).toInt() - 50
        // (from the second option's middle: the focused option's gliding outline reaches past its own row)
        val top = (second.positionInRoot.y + second.size.height / 2 - root.y).toInt()
        val bottom = (list.positionInRoot.y + list.size.height - root.y).toInt() - 16
        return screen to (top until bottom).map { screen.getPixel(x, it) }
    }

    private companion object {
        const val ROOT = "psmenu:root"
    }
}
