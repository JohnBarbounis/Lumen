package dev.odinportal.lumen.home.screens

import android.app.Application
import android.app.Activity
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import dev.odinportal.lumen.core.steam.SteamAccountState
import dev.odinportal.lumen.core.store.StoreItem
import dev.odinportal.lumen.core.store.StoreState
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.FakeRetroAchievements
import dev.odinportal.lumen.core.retro.RaAccountState
import dev.odinportal.lumen.home.fakes.FakeSteamAccount
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.launch.DiscordPresenceController
import dev.odinportal.lumen.home.launch.DiscordPresenceEvents
import dev.odinportal.lumen.home.launch.DiscordPresencePlatform
import dev.odinportal.lumen.home.launch.DiscordProfile
import dev.odinportal.lumen.home.launch.DiscordTokenStore
import dev.odinportal.lumen.core.metadata.DiscordAuthTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings > Users and Accounts' Steam update switch and profile rows, and the Store's Hide games you own (user, 2026-12-07). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class AccountAndStoreSettingsTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter
    private val steam = FakeSteamAccount(SteamAccountState.SignedIn("Player", "1", 3))

    private fun start(
        settings: Boolean = true,
        discordPresence: DiscordPresenceController? = null,
        reuseScope: Boolean = false,
        firstRun: Boolean = false,
        retro: FakeRetroAchievements = FakeRetroAchievements(),
    ) {
        if (!reuseScope || !::scope.isInitialized) scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = (1..3).map { fakeGame(it) }, scope = scope, steam = steam, discordPresence = discordPresence, retro = retro)
        controller = ShellController(shell.deps, startWithOnboarding = firstRun)
        if (settings) controller.navigate(Destination.Settings)
        router = InputRouter(scope, swapConfirmBack = { false }).also { it.sink = controller }
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        if (::router.isInitialized) router.reset()
        if (::scope.isInitialized) scope.cancel()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    private fun focused(): String? = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
        .firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    private fun openAccounts() {
        repeat(SettingsGroup.entries.size) { if (focused() != SettingsGroup.ACCOUNTS.key) press(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals(SettingsGroup.ACCOUNTS.key, focused())
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
    }

    private fun downTo(key: String) {
        repeat(12) { if (focused() != key) press(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals(key, focused())
    }

    @Test
    fun turningOffAutomaticUpdatesStopsTheLibraryRefreshFetchingSteamGames() {
        start()
        openAccounts()
        downTo(SettingsKeys.STEAM_AUTO_SYNC)
        compose.runOnUiThread { controller.refreshLibrary() }
        assertEquals(listOf(false), steam.syncs)

        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(shell.settings.state.value.steamAutoSync)
        compose.runOnUiThread { controller.refreshLibrary() }
        assertEquals("no automatic fetch", listOf(false), steam.syncs)
        assertTrue(SettingsKeys.STEAM_AUTO_SYNC in changedSpotlightAndNotifications(shell.settings.state.value))

        // A on the account still reloads them
        compose.runOnUiThread { controller.reloadSteamGames() }
        assertEquals(listOf(false, true), steam.syncs)
    }

    @Test
    fun profilesOpenWhosPlayingAndYourProfileItsEditor() {
        start()
        compose.runOnUiThread { controller.profiles.ensureFirst() }
        compose.waitForIdle()
        openAccounts()
        downTo(SettingsKeys.PROFILES)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.Who(), controller.navigator.current.destination)
        press(KeyEvent.KEYCODE_BUTTON_B)

        downTo(SettingsKeys.PROFILE_EDIT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.ProfileEdit(controller.profiles.active?.id), controller.navigator.current.destination)
    }

    @Test
    fun hideGamesYouOwnLeavesThemOutOfTheStoreLists() {
        val owned = StoreItem("steam", "STEAM", "1", "Owned game", null, link = "https://example.com/1", owned = true)
        val other = StoreItem("steam", "STEAM", "2", "Other game", null, link = "https://example.com/2")
        val state = StoreState(lists = mapOf("steam:sale" to listOf(owned, other)))
        assertEquals(listOf(other), withoutOwned(state).list("steam:sale"))
        assertEquals(listOf(owned, other), state.list("steam:sale"))
    }

    @Test
    fun theStoreRowOnlyShowsWithTheStore() {
        start()
        // no Store in the tests: neither the group nor its new row
        compose.onNodeWithTag(SettingsGroup.STORE.key).assertDoesNotExist()
        compose.onNodeWithTag(SettingsKeys.STORE_HIDE_OWNED).assertDoesNotExist()
    }

    @Test
    fun discordMustBeConnectedBeforeGameActivityCanBeEnabled() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val platform = FakeDiscordPresencePlatform()
        val discord = DiscordPresenceController(platform, "1581294938547560578", scope, FakeDiscordTokenStore())
        discord.start()
        start(discordPresence = discord, reuseScope = true)
        openAccounts()

        compose.onNodeWithTag(SettingsKeys.DISCORD_ACCOUNT).assertExists()
        compose.onNodeWithTag(SettingsKeys.DISCORD_PRESENCE).assertDoesNotExist()
        downTo(SettingsKeys.DISCORD_ACCOUNT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(1, platform.authorizations)

        platform.events?.onReady(DiscordProfile("123", "Player", "player", null))
        compose.waitForIdle()
        compose.onNodeWithTag(SettingsKeys.DISCORD_PRESENCE).assertExists()
        compose.onNodeWithTag(SettingsKeys.DISCORD_SIGN_OUT).assertExists()
    }

    @Test
    fun firstRunOpensRetroAchievementsAndUpdatesItsStatus() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val platform = FakeDiscordPresencePlatform()
        val discord = DiscordPresenceController(platform, "1581294938547560578", scope, FakeDiscordTokenStore())
        discord.start()
        val retro = FakeRetroAchievements()
        start(settings = false, discordPresence = discord, reuseScope = true, firstRun = true, retro = retro)
        compose.onNodeWithTag(SetupKeys.card("discord")).assertExists()
        val retroCard = compose.onNodeWithTag(SetupKeys.card("retroachievements"))
        retroCard.assertIsDisplayed()
        val title = compose.onNode(hasText("RetroAchievements") and hasAnyAncestor(hasTestTag(SetupKeys.card("retroachievements"))), useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        assertTrue(title.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts))
        assertFalse(layouts.single().hasVisualOverflow)
        retroCard.performTouchInput { click() }
        retroCard.performTouchInput { click() }
        compose.waitForIdle()
        assertEquals(Destination.RetroAchievementsSignIn, controller.navigator.current.destination)
        press(KeyEvent.KEYCODE_BUTTON_B)
        compose.runOnUiThread { retro.mutableState.value = RaAccountState.SignedIn("Player") }
        compose.waitForIdle()
        compose.onNode(hasText("✓ SIGNED IN") and hasAnyAncestor(hasTestTag(SetupKeys.card("retroachievements"))), useUnmergedTree = true).assertExists()
    }

    @Test
    fun setupCheckConnectsDiscordAndKeepsTheLongRowNavigable() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val platform = FakeDiscordPresencePlatform()
        val discord = DiscordPresenceController(platform, "1581294938547560578", scope, FakeDiscordTokenStore())
        discord.start()
        start(settings = false, discordPresence = discord, reuseScope = true)
        compose.runOnUiThread { controller.navigate(Destination.SetupCheck) }
        compose.waitForIdle()
        compose.onNodeWithTag(SetupKeys.card("retroachievements")).assertExists()
        repeat(2) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        compose.onNodeWithTag(SetupKeys.card("discord")).assertIsDisplayed()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(1, platform.authorizations)
        compose.onNode(hasText("WAITING") and hasAnyAncestor(hasTestTag(SetupKeys.card("discord"))), useUnmergedTree = true).assertExists()
        compose.runOnUiThread { platform.events?.onFailure("Sign-in failed") }
        compose.waitForIdle()
        compose.onNode(hasText("TRY AGAIN") and hasAnyAncestor(hasTestTag(SetupKeys.card("discord"))), useUnmergedTree = true).assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(2, platform.authorizations)
        compose.runOnUiThread { platform.events?.onReady(DiscordProfile("123", "Player", "player", null)) }
        compose.waitForIdle()
        compose.onNode(hasText("✓ CONNECTED") and hasAnyAncestor(hasTestTag(SetupKeys.card("discord"))), useUnmergedTree = true).assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(2, platform.authorizations)
        assertEquals(Destination.Settings, controller.navigator.current.destination)
        press(KeyEvent.KEYCODE_BUTTON_B)
        repeat(3) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        compose.onNodeWithTag(SetupKeys.card("shizuku")).assertIsDisplayed()
        repeat(6) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
        compose.onNodeWithTag(SetupKeys.card("folders")).assertIsDisplayed()
    }

    private class FakeDiscordTokenStore : DiscordTokenStore {
        override suspend fun read(): DiscordAuthTokens? = null
        override suspend fun write(tokens: DiscordAuthTokens?) = Unit
    }

    private class FakeDiscordPresencePlatform : DiscordPresencePlatform {
        var authorizations = 0
        var events: DiscordPresenceEvents? = null

        override fun attachActivity(activity: Activity) = Unit
        override fun start(applicationId: String, events: DiscordPresenceEvents): Boolean {
            this.events = events
            return true
        }
        override fun runCallbacks() = Unit
        override fun authorize() {
            authorizations++
        }
        override fun authorizeForMessages() = Unit
        override fun connect(accessToken: String, refreshToken: String) = Unit
        override fun refresh(refreshToken: String) = Unit
        override fun loadMessageSummaries() = Unit
        override fun openConversation(recipientId: String) = Unit
        override fun sendMessage(recipientId: String, content: String) = Unit
        override fun setChatVisible(visible: Boolean) = Unit
        override fun update(title: String, artworkUrl: String?) = Unit
        override fun clear() = Unit
        override fun disconnect() = Unit
        override fun signOut() = Unit
    }
}
