package dev.odinportal.lumen.home.launch

import android.app.Application
import android.app.Activity
import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.BatteryInfo
import dev.odinportal.lumen.home.shell.SwitchTarget
import dev.odinportal.lumen.core.metadata.DiscordAuthTokens
import dev.odinportal.lumen.home.theme.LumenTheme
import dev.odinportal.lumen.home.fakes.FakeIme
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
import org.robolectric.annotation.GraphicsMode

/** The in-game quick panel driven like the device drives it: controller keys through Lumen's [InputRouter]. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class QuickPanelUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controls = FakeQuickControls()
    private val actions = FakeQuickActions()
    private lateinit var state: QuickPanelState
    private lateinit var router: InputRouter

    @Test
    fun quickToastShowsAvatarWhenAvailable() {
        compose.setContent {
            LumenTheme(settings = UiSettings(), reducedMotion = true) {
                QuickToast("Friend: Hello", ok = true, avatarUrl = "file:///missing-avatar.png")
            }
        }
        compose.onNodeWithTag(TOAST_AVATAR_TAG).assertExists()
        compose.onNodeWithText("Friend: Hello").assertExists()
    }

    /** The panel as it opens on [initial]'s page; [onRail] false goes into the page first (as a tap on its icon). */
    private fun start(
        battery: BatteryInfo? = BatteryInfo(53, charging = false),
        initial: QuickItem? = QuickItem.VOLUME,
        onRail: Boolean = false,
        motion: Boolean = false,
        discordPresence: DiscordPresenceController? = null,
        lumen: QuickLumen = object : QuickLumen {},
    ) {
        state = QuickPanelState(controls, actions, "Hades", initial, lumen = lumen, discordPresence = discordPresence)
        if (!onRail) state.tapTab(state.tab)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = dev.odinportal.lumen.home.input.InputSink { action, repeat -> state.onAction(action, repeat) }
        compose.setContent {
            LumenTheme(settings = UiSettings(reducedMotion = !motion), reducedMotion = !motion) {
                QuickPanel(state, battery)
            }
        }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        if (::router.isInitialized) router.reset()
        scope.cancel()
    }

    private fun press(keyCode: Int, times: Int = 1) {
        repeat(times) {
            compose.runOnUiThread {
                router.onKeyDown(keyCode)
                router.onKeyUp(keyCode)
            }
            compose.waitForIdle()
        }
    }

    private class FakeDiscordTokenStore : DiscordTokenStore {
        override suspend fun read(): DiscordAuthTokens? = null
        override suspend fun write(tokens: DiscordAuthTokens?) = Unit
    }

    private class FakeDiscordPresencePlatform : DiscordPresencePlatform {
        var events: DiscordPresenceEvents? = null
        var messagingAuthorizations = 0
        override fun attachActivity(activity: Activity) = Unit
        override fun start(applicationId: String, events: DiscordPresenceEvents): Boolean {
            this.events = events
            return true
        }
        override fun runCallbacks() = Unit
        override fun authorize() = Unit
        override fun authorizeForMessages() { messagingAuthorizations++ }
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

    private fun assertFocused(item: QuickItem) {
        compose.onNodeWithTag(tagOf(item)).assertIsSelected()
        for (other in QuickItem.entries - item) {
            if (compose.onAllNodesWithTag(tagOf(other)).fetchSemanticsNodes().isNotEmpty()) {
                compose.onNodeWithTag(tagOf(other)).assertIsNotSelected()
            }
        }
    }

    private fun assertShows(page: QuickTab) {
        compose.onNodeWithTag(tabTagOf(page)).assertIsSelected()
        for (other in QuickTab.entries - page) {
            if (compose.onAllNodesWithTag(tabTagOf(other)).fetchSemanticsNodes().isNotEmpty()) {
                compose.onNodeWithTag(tabTagOf(other)).assertIsNotSelected()
            }
        }
    }

    /** [item]'s whole box is drawn inside the panel's scrolling area (real bounds: position and size, not clipped bounds). */
    private fun assertInView(item: QuickItem) {
        val area = compose.onNodeWithTag(SCROLL_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val areaTop = area.positionInRoot.y
        val areaBottom = areaTop + area.size.height
        val node = compose.onNodeWithTag(tagOf(item)).fetchSemanticsNode()
        val top = node.positionInRoot.y
        val bottom = top + node.size.height
        assertTrue("$item at $top..$bottom, area $areaTop..$areaBottom", top >= areaTop - 1f && bottom <= areaBottom + 1f)
    }

    @Test
    fun itShowsTheGameAndOnlyTheRealControls() {
        start()
        compose.onNodeWithText("Hades").assertExists()
        // no status bar: the battery is on the Performance page only
        compose.onNodeWithText("53%").assertDoesNotExist()
        // Display is a section of Settings now
        compose.onNodeWithText("Brightness").assertExists()
        compose.onNodeWithText("DISPLAY").assertExists()
        compose.onNodeWithText("Volume").assertExists()
        compose.onNodeWithText("40%").assertExists()
        compose.onNodeWithText("Interface sounds").assertDoesNotExist()
        compose.onNodeWithText("SOUND").assertExists()
        // Without root, the connection rows open Android's controls instead of showing switches.
        compose.onNodeWithTag(tagOf(QuickItem.WIFI)).assertExists()
        compose.onNodeWithTag(tagOf(QuickItem.BLUETOOTH)).assertExists()
        compose.onNodeWithText("CONNECTIONS").assertExists()
        compose.onNodeWithTag(tabTagOf(QuickTab.PERFORMANCE)).assertDoesNotExist()
        // Screenshot only with root; game actions stay directly below the banner.
        for (gone in listOf("Home", "Screenshot", "Notifications")) compose.onNodeWithText(gone).assertDoesNotExist()
        compose.onNodeWithText("Return to game").assertExists()
        compose.onNodeWithText("Close game").assertExists()
        assertShows(QuickTab.SETTINGS)
        compose.onNodeWithTag(tabTagOf(QuickTab.BATTERY)).assertExists()
        assertFocused(QuickItem.VOLUME)
    }

    @Test
    fun itOpensOnTheIconsAndBGoesBackOutBeforeClosing() {
        start(onRail = true)
        assertTrue(state.railFocused)
        // no row looks focused while the icons have it
        compose.onNodeWithTag(tagOf(QuickItem.VOLUME)).assertIsNotSelected()
        press(KeyEvent.KEYCODE_DPAD_DOWN, 3)
        assertShows(QuickTab.POWER)
        compose.onNodeWithText("Sleep").assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFocused(QuickItem.SLEEP)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertTrue(state.railFocused)
        assertEquals(emptyList<String>(), actions.calls)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(listOf("close"), actions.calls)
    }

    @Test
    fun discordIsTheSecondQuickControlsPage() {
        start(onRail = true)
        press(KeyEvent.KEYCODE_DPAD_DOWN)

        assertShows(QuickTab.DISCORD)
        compose.onNodeWithTag(DISCORD_CARD_TAG, useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Sign in to Discord in Settings.").assertExists()
    }

    @Test
    fun offlineDiscordShowsOnlyTheConnectionMessage() {
        val platform = FakeDiscordPresencePlatform()
        val discord = DiscordPresenceController(platform, "1581294938547560578", scope, FakeDiscordTokenStore())
        discord.start()
        platform.events?.onTokensUpdated("access", "refresh", "openid sdk.social_layer")
        discord.onInternetChanged(false)
        platform.events?.onFailure("Host resolution failed")
        start(onRail = true, discordPresence = discord)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_BUTTON_A)

        compose.onNodeWithText("No internet connection").assertExists()
        compose.onNodeWithText("Host resolution failed").assertDoesNotExist()
        compose.onNodeWithText("Sign in").assertDoesNotExist()
        assertEquals(0, platform.messagingAuthorizations)
    }

    @Test
    fun discordFriendsHideTheYouLabelAndMissingValues() {
        val platform = FakeDiscordPresencePlatform()
        val discord = DiscordPresenceController(platform, "1581294938547560578", scope, FakeDiscordTokenStore())
        discord.start()
        platform.events?.onTokensUpdated("access", "refresh", "openid sdk.social_layer_presence")
        platform.events?.onReady(DiscordProfile("123", "Player", "player", null))
        platform.events?.onFriendsUpdated(
            listOf(
                DiscordFriend(
                    displayName = "Friend",
                    status = "Online",
                    id = "456",
                    username = "null",
                    activityName = null,
                    activityDetails = "null",
                    activityState = null,
                ),
            ),
        )
        start(onRail = true, discordPresence = discord)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)

        compose.onNodeWithText("Player").assertExists()
        compose.onNodeWithText("Friend").assertExists()
        compose.onNodeWithText("Online").assertExists()
        compose.onNodeWithText("YOU").assertDoesNotExist()
        compose.onNodeWithText("null").assertDoesNotExist()
    }

    @Test
    fun discordSharingCanBeToggledByControllerAndTouchWithoutMessagingPermission() {
        val platform = FakeDiscordPresencePlatform()
        val discord = DiscordPresenceController(platform, "1581294938547560578", scope, FakeDiscordTokenStore())
        val lumen = object : QuickLumen {
            var sharing = false
            override fun discordRichPresence() = sharing
            override fun setDiscordRichPresence(on: Boolean) { sharing = on }
        }
        discord.start()
        platform.events?.onTokensUpdated("access", "refresh", "openid sdk.social_layer_presence")
        platform.events?.onReady(DiscordProfile("123", "Player", "player", null))
        start(onRail = true, discordPresence = discord, lumen = lumen)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("discordShareActivity", useUnmergedTree = true).assertIsSelected()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue(lumen.sharing)
        compose.onNodeWithTag("discordShareActivity", useUnmergedTree = true).performClick()
        assertFalse(lumen.sharing)
        press(KeyEvent.KEYCODE_DPAD_UP)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(1, platform.messagingAuthorizations)
    }

    @Test
    fun discordSharingReflectsExternalChangesAndAllowsRapidToggles() {
        val writes = mutableListOf<Boolean>()
        val lumen = object : QuickLumen {
            override fun discordRichPresence() = false
            override fun setDiscordRichPresence(on: Boolean) { writes += on }
        }
        start(lumen = lumen)

        compose.runOnUiThread {
            state.toggleDiscordSharing()
            state.toggleDiscordSharing()
        }
        assertEquals(listOf(true, false), writes)
        assertEquals(false, state.discordRichPresence)

        compose.runOnUiThread { state.syncDiscordSharing(true) }
        assertEquals(true, state.discordRichPresence)
        compose.runOnUiThread { state.toggleDiscordSharing() }
        assertEquals(false, writes.last())
    }

    @Test
    fun discordFriendsScrollWithControllerAndKeepTwoAheadVisible() {
        val platform = FakeDiscordPresencePlatform()
        val discord = DiscordPresenceController(platform, "1581294938547560578", scope, FakeDiscordTokenStore())
        val friends = (0 until 12).map { DiscordFriend("Friend %02d".format(it), "Online", id = "$it") }
        discord.start()
        platform.events?.onTokensUpdated("access", "refresh", "openid sdk.social_layer")
        platform.events?.onReady(DiscordProfile("123", "Player", "player", null))
        platform.events?.onFriendsUpdated(friends)
        start(onRail = true, discordPresence = discord)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)

        fun assertFriendVisible(index: Int) {
            val area = compose.onNodeWithTag(SCROLL_TAG, useUnmergedTree = true).fetchSemanticsNode()
            val friend = compose.onNodeWithTag("discordFriend:$index", useUnmergedTree = true).fetchSemanticsNode()
            val top = friend.positionInRoot.y
            val bottom = top + friend.size.height
            assertTrue("friend $index at $top..$bottom, viewport ${area.positionInRoot.y}..${area.positionInRoot.y + area.size.height}",
                top >= area.positionInRoot.y - 1f && bottom <= area.positionInRoot.y + area.size.height + 1f)
        }

        repeat(friends.size) { index ->
            assertEquals(index, state.discordFriendIndex)
            assertFriendVisible(index)
            assertFriendVisible((index + 2).coerceAtMost(friends.lastIndex))
            press(KeyEvent.KEYCODE_DPAD_DOWN)
        }
        assertEquals(-1, state.discordFriendIndex)
        val self = compose.onNodeWithTag("discordSelf", useUnmergedTree = true)
        self.assertIsSelected()
        val area = compose.onNodeWithTag(SCROLL_TAG, useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(self.fetchSemanticsNode().positionInRoot.y >= area.positionInRoot.y - 1f)
        assertFalse(self.fetchSemanticsNode().config.contains(SemanticsActions.OnClick))
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(null, discord.conversationFriendId.value)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(0, state.discordFriendIndex)
        assertFriendVisible(0)
        self.performScrollTo().performTouchInput { click() }
        assertEquals(-1, state.discordFriendIndex)
        self.assertIsSelected()
        assertEquals(null, discord.conversationFriendId.value)
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(friends.lastIndex, state.discordFriendIndex)
        press(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        assertEquals(0, state.discordFriendIndex)
        press(KeyEvent.KEYCODE_DPAD_UP, 2)
        assertEquals(friends.lastIndex, state.discordFriendIndex)
        assertFriendVisible(friends.lastIndex)
        press(KeyEvent.KEYCODE_DPAD_UP, 4)
        assertFriendVisible(state.discordFriendIndex)

        compose.runOnUiThread { platform.events?.onMessageSummariesUpdated(mapOf(friends.last().id to 999uL)) }
        compose.waitForIdle()
        assertFriendVisible(state.discordFriendIndex)
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertFriendVisible(state.discordFriendIndex)
    }

    @Test
    fun discordWithNoFriendsKeepsYourProfileSelectedWithoutOpeningAConversation() {
        val platform = FakeDiscordPresencePlatform()
        val discord = DiscordPresenceController(platform, "1581294938547560578", scope, FakeDiscordTokenStore())
        discord.start()
        platform.events?.onTokensUpdated("access", "refresh", "openid sdk.social_layer")
        platform.events?.onReady(DiscordProfile("123", "Player", "player", null))
        start(onRail = true, discordPresence = discord)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithTag("discordSelf", useUnmergedTree = true).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(-1, state.discordFriendIndex)
        assertEquals(null, discord.conversationFriendId.value)
    }

    @Test
    fun discordFriendTouchScrollingIsNotUndoneAndRemovalKeepsFocusVisible() {
        val platform = FakeDiscordPresencePlatform()
        val discord = DiscordPresenceController(platform, "1581294938547560578", scope, FakeDiscordTokenStore())
        val friends = (0 until 12).map {
            DiscordFriend("Friend %02d".format(it), "Online", id = "$it", activityName = if (it % 2 == 0) "A game" else null)
        }
        discord.start()
        platform.events?.onTokensUpdated("access", "refresh", "openid sdk.social_layer")
        platform.events?.onReady(DiscordProfile("123", "Player", "player", null))
        platform.events?.onFriendsUpdated(friends)
        start(onRail = true, discordPresence = discord)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithTag(SCROLL_TAG, useUnmergedTree = true).performTouchInput { swipe(Offset(80f, 600f), Offset(80f, 100f)) }
        val afterTouch = compose.onNodeWithTag("discordFriend:0", useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        compose.waitForIdle()
        assertEquals(afterTouch, compose.onNodeWithTag("discordFriend:0", useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y)
        press(KeyEvent.KEYCODE_DPAD_DOWN, 8)
        compose.runOnUiThread { platform.events?.onFriendsUpdated(friends.take(2)) }
        compose.waitForIdle()
        val area = compose.onNodeWithTag(SCROLL_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val selected = compose.onNodeWithTag("discordFriend:${state.discordFriendIndex}", useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(selected.positionInRoot.y >= area.positionInRoot.y - 1f)
        assertTrue(selected.positionInRoot.y + selected.size.height <= area.positionInRoot.y + area.size.height + 1f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun discordConversationFillsOverlayAndKeepsLongMessagesAndDraftAboveKeyboard() {
        val platform = FakeDiscordPresencePlatform()
        val discord = DiscordPresenceController(platform, "1581294938547560578", scope, FakeDiscordTokenStore())
        val ime = FakeIme().apply { heightPx = 300 }
        discord.start()
        platform.events?.onTokensUpdated("access", "refresh", "openid sdk.social_layer")
        platform.events?.onReady(DiscordProfile("123", "Player", "player", null))
        platform.events?.onFriendsUpdated(listOf(DiscordFriend("Friend", "Online", id = "456")))
        state = QuickPanelState(controls, actions, "Hades", discordPresence = discord)
        state.tapTab(QuickTab.DISCORD)
        compose.setContent {
            ime.Provide {
                LumenTheme(settings = UiSettings(), reducedMotion = true) { QuickPanel(state, battery = null) }
            }
        }
        compose.waitForIdle()
        compose.runOnUiThread { state.openDiscordFriend(0) }
        compose.waitForIdle()
        val text = "This is a longer Discord message that should wrap and remain fully readable. ".repeat(20)
        compose.runOnUiThread {
            platform.events?.onMessagesLoaded("456", listOf(DiscordMessage("100", "456", text, 1)))
        }
        compose.waitForIdle()
        val root = compose.onRoot().fetchSemanticsNode()
        val chat = compose.onNodeWithTag(DISCORD_CONVERSATION_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val input = compose.onNodeWithTag(DISCORD_MESSAGE_INPUT_TAG, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(root.size.width, chat.size.width)
        assertTrue(input.positionInRoot.y + input.size.height <= root.size.height - ime.heightPx)
        val layouts = mutableListOf<TextLayoutResult>()
        val message = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(message.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts))
        assertTrue(layouts.single().lineCount > 1)
        assertFalse(layouts.single().hasVisualOverflow)
        compose.onNodeWithTag(DISCORD_MESSAGE_INPUT_TAG).performTextInput("A message")
        assertEquals("A message", state.discordDraft)
        compose.runOnUiThread { ime.dismiss() }
        compose.waitForIdle()
        val before = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        compose.runOnUiThread { state.onAction(dev.odinportal.lumen.home.input.InputAction.UP, false) }
        compose.waitForIdle()
        val after = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        assertTrue("D-pad scrolls toward older messages", after > before)
        compose.runOnUiThread { state.onAction(dev.odinportal.lumen.home.input.InputAction.BACK, false) }
        compose.waitForIdle()
        compose.onNodeWithTag(DISCORD_CONVERSATION_TAG).assertDoesNotExist()
        assertEquals(null, discord.conversationFriendId.value)
    }

    @Test
    fun theDpadWalksEveryRowAndTheFocusedRowScrollsIntoView() {
        controls.root = true
        actions.games = listOf(SwitchTarget("g1", "Zelda"))
        start()
        assertFocused(QuickItem.VOLUME)
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertFocused(QuickItem.SWITCH_GAME)
        val order = listOf(
            QuickItem.VOLUME, QuickItem.BRIGHTNESS, QuickItem.AUTO_BRIGHTNESS, QuickItem.AUTO_ROTATE, QuickItem.WIFI, QuickItem.BLUETOOTH,
            QuickItem.SCREENSHOT,
        )
        for (item in order) {
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            assertFocused(item)
            assertInView(item)
        }
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertFocused(QuickItem.SCREENSHOT)
        press(KeyEvent.KEYCODE_DPAD_UP, order.size)
        assertFocused(QuickItem.SWITCH_GAME)
        assertInView(QuickItem.SWITCH_GAME)
    }

    @Test
    fun noHintBarAndTheRowsUseThePanelDownToItsBottomPadding() {
        // the owner, 2026-12-06: the panel shows no button hints; B and the rows work as before. Rows enough to scroll.
        controls.root = true
        actions.games = listOf(SwitchTarget("g1", "Zelda"))
        start()
        for (hint in listOf("Close", "Adjust", "Take", "Cancel")) compose.onNodeWithText(hint).assertDoesNotExist()
        val perSu = compose.onRoot().fetchSemanticsNode().size.height / 1080f
        val panel = compose.onNodeWithTag(PANEL_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val area = compose.onNodeWithTag(SCROLL_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val gap = (panel.positionInRoot.y + panel.size.height) - (area.positionInRoot.y + area.size.height)
        assertTrue("the rows end ${gap / perSu} su above the panel's bottom", gap >= 0f && gap <= 40f * perSu)
        press(KeyEvent.KEYCODE_DPAD_DOWN, 12)
        assertFocused(QuickItem.SCREENSHOT)
        assertInView(QuickItem.SCREENSHOT)
        press(KeyEvent.KEYCODE_BUTTON_B, times = 2)
        assertEquals(listOf("close"), actions.calls)
    }

    @Test
    fun theHeaderShowsThePlayTimeAndAKidsTimeLeft() {
        start()
        compose.onNodeWithTag(PLAY_TAG).assertDoesNotExist()
        compose.runOnUiThread { state.play = PlayFigures(sessionMillis = 72 * 60_000L, todayMillis = 125 * 60_000L) }
        compose.waitForIdle()
        compose.onNodeWithText("Playing for 1h 12m · Today 2h 5m").assertExists()
        compose.onNodeWithTag(LEFT_TAG).assertDoesNotExist()
        compose.runOnUiThread { state.play = PlayFigures(sessionMillis = 20 * 60_000L, todayMillis = 40 * 60_000L, leftMillis = 8 * 60_000L) }
        compose.waitForIdle()
        compose.onNodeWithText("8m left today").assertExists()
    }

    @Test
    fun theTogglesSwitchAndAskWhenNotAllowed() {
        controls.dndAllowed = false
        start(initial = QuickItem.AUTO_BRIGHTNESS)
        assertFocused(QuickItem.AUTO_BRIGHTNESS)
        press(KeyEvent.KEYCODE_BUTTON_A)
        // automatic now: the slider goes, the switch keeps the focus
        compose.onNodeWithText("Brightness").assertDoesNotExist()
        assertFocused(QuickItem.AUTO_BRIGHTNESS)
        assertTrue(state.autoBrightness)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("Brightness").assertExists()
        // Do Not Disturb is on Notifications, two pages on
        press(KeyEvent.KEYCODE_BUTTON_R1, times = 3)
        assertFocused(QuickItem.DO_NOT_DISTURB)
        compose.onNodeWithText("Lets Lumen turn Do Not Disturb on and off.").assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf("auto on", "auto off", "dnd access"), controls.calls)
        assertEquals(listOf("close"), actions.calls)
    }

    @Test
    fun connectionRowsToggleAndOpenSettingsByControllerAndTouch() {
        controls.root = true
        start(initial = QuickItem.WIFI)
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(connectionSettingsTagOf(QuickItem.BLUETOOTH), useUnmergedTree = true).performScrollTo().performClick()
        assertEquals(listOf("wifi off", "wifi settings", "bluetooth settings"), controls.calls)
        assertEquals(listOf("close", "close"), actions.calls)
    }

    @Test
    fun withRootWifiAndBluetoothShowTheirStatusAndASwitchesThem() {
        controls.root = true
        controls.bluetoothNow = BluetoothStatus(on = true, audioDevice = "WH-1000XM5")
        start()
        compose.onNodeWithText("CONNECTIONS").assertExists()
        compose.onNodeWithText("Wi-Fi · Connected").assertExists()
        compose.onNodeWithText("Bluetooth · WH-1000XM5").assertExists()
        press(KeyEvent.KEYCODE_DPAD_DOWN, 4)
        assertFocused(QuickItem.WIFI)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("Wi-Fi").assertExists()
        compose.runOnUiThread {
            controls.bluetoothNow = BluetoothStatus(on = false)
            state.refresh()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Bluetooth").assertExists()
        assertEquals(listOf("wifi off"), controls.calls)
        assertEquals(emptyList<String>(), actions.calls)
    }

    @Test
    fun rightOnBrightnessRaisesItAndKeepsFocus() {
        start(initial = QuickItem.BRIGHTNESS)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 2)
        compose.onNodeWithText("60%").assertExists()
        assertFocused(QuickItem.BRIGHTNESS)
        assertEquals(60, controls.brightness)
    }

    @Test
    fun brightnessNotAllowedSaysWhyAndAOpensAndroidsPage() {
        controls.brightnessAllowed = false
        start(initial = QuickItem.BRIGHTNESS)
        assertTrue(compose.onAllNodesWithText("Allow").fetchSemanticsNodes().isNotEmpty())
        // on both rows it holds back, focused or not
        assertEquals(2, compose.onAllNodesWithText("Lets Lumen change the screen brightness.").fetchSemanticsNodes().size)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf("access"), controls.calls)
        assertEquals(listOf("close"), actions.calls)
    }

    @Test
    fun bClosesAndATapOnARowActs() {
        start()
        // on its name (its slider line follows the finger instead)
        compose.onNodeWithTag(tagOf(QuickItem.VOLUME)).performTouchInput { click(Offset(centerX, height * 0.2f)) }
        compose.waitForIdle()
        assertFocused(QuickItem.VOLUME)
        compose.onNodeWithText("Muted").assertExists()
        // B out to the icons, B again closes
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(emptyList<String>(), actions.calls)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(listOf("close"), actions.calls)
    }

    @Test
    fun theSlidersFollowTheFinger() {
        start(initial = QuickItem.BRIGHTNESS)
        compose.onNodeWithTag(sliderTagOf(QuickItem.BRIGHTNESS), useUnmergedTree = true).performTouchInput {
            swipe(Offset(width * 0.5f, centerY), Offset(width - 1f, centerY), durationMillis = 300)
        }
        compose.waitForIdle()
        assertEquals(100, controls.brightness)
        assertFocused(QuickItem.BRIGHTNESS)
        compose.onNodeWithTag(tabTagOf(QuickTab.SETTINGS)).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(sliderTagOf(QuickItem.VOLUME), useUnmergedTree = true).performTouchInput { click(Offset(1f, centerY)) }
        compose.waitForIdle()
        assertEquals(0, controls.step)
        assertFocused(QuickItem.VOLUME)
    }

    @Test
    fun theSwitchCardGoesThroughTheKeptGamesAndASwitches() {
        actions.games = listOf(SwitchTarget("g1", "Zelda"), SwitchTarget("g2", "Genshin Impact"))
        start()
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertFocused(QuickItem.SWITCH_GAME)
        compose.onNodeWithTag(SWITCH_TITLE_TAG, useUnmergedTree = true).assertTextEquals("‹  Zelda  ›")
        compose.onNodeWithText("1 / 2").assertExists()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(SWITCH_TITLE_TAG, useUnmergedTree = true).assertTextEquals("‹  Genshin Impact  ›")
        compose.onNodeWithText("2 / 2").assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf("switch g2"), actions.calls)
    }

    // Pages

    @Test
    fun theShouldersAndTheIconColumnSwitchPages() {
        controls.withDeviceRoot()
        start()
        assertShows(QuickTab.SETTINGS)
        compose.onNodeWithTag(BATTERY_TAG, useUnmergedTree = true).assertDoesNotExist()
        press(KeyEvent.KEYCODE_BUTTON_R1, times = 2)
        assertShows(QuickTab.PERFORMANCE)
        compose.onNodeWithTag(BATTERY_TAG, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Performance mode").assertExists()
        compose.onNodeWithText("Fan").assertExists()
        compose.onNodeWithText("Vibration").assertDoesNotExist()
        compose.onNodeWithTag(tagOf(QuickItem.VOLUME)).assertDoesNotExist()
        assertFocused(QuickItem.PERFORMANCE_MODE)
        press(KeyEvent.KEYCODE_BUTTON_R1)
        assertShows(QuickTab.BATTERY)
        compose.onNodeWithTag(BATTERY_TAG, useUnmergedTree = true).assertExists()
        press(KeyEvent.KEYCODE_BUTTON_R1)
        assertShows(QuickTab.POWER)
        compose.onNodeWithText("Sleep").assertExists()
        press(KeyEvent.KEYCODE_BUTTON_L1, times = 5)
        assertShows(QuickTab.SETTINGS)
        assertFocused(QuickItem.VOLUME)

        // Right on a plain row: the icon column; Down there is the next page, Left back to its rows
        press(KeyEvent.KEYCODE_DPAD_DOWN, 3)
        assertFocused(QuickItem.AUTO_ROTATE)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertFalse(state.railFocused)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(state.railFocused)
        // no row looks focused while the column has it
        compose.onNodeWithTag(tagOf(QuickItem.AUTO_ROTATE)).assertIsNotSelected()
        press(KeyEvent.KEYCODE_DPAD_DOWN, times = 2)
        assertShows(QuickTab.PERFORMANCE)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertFalse(state.railFocused)
        assertFocused(QuickItem.PERFORMANCE_MODE)
    }

    @Test
    fun aTapOnAPageIconShowsIt() {
        controls.withDeviceRoot()
        start()
        compose.onNodeWithTag(tabTagOf(QuickTab.PERFORMANCE)).performClick()
        compose.waitForIdle()
        assertShows(QuickTab.PERFORMANCE)
        assertFocused(QuickItem.PERFORMANCE_MODE)
        compose.onNodeWithTag(tabTagOf(QuickTab.SETTINGS)).performClick()
        compose.waitForIdle()
        assertShows(QuickTab.SETTINGS)
    }

    @Test
    fun theTuningRowsLightTheSettingInForceAndTakeTapsAndTheDpad() {
        controls.withDeviceRoot()
        start()
        press(KeyEvent.KEYCODE_BUTTON_R1, times = 2)
        compose.onNodeWithTag(choiceTagOf(QuickItem.PERFORMANCE_MODE, 0)).assertIsSelected()
        compose.onNodeWithTag(choiceTagOf(QuickItem.PERFORMANCE_MODE, 1)).assertIsNotSelected()
        compose.onNodeWithTag(choiceTagOf(QuickItem.FAN, 4)).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(choiceTagOf(QuickItem.PERFORMANCE_MODE, 1)).assertIsSelected()
        compose.onNodeWithTag(choiceTagOf(QuickItem.PERFORMANCE_MODE, 0)).assertIsNotSelected()
        compose.onNodeWithTag(choiceTagOf(QuickItem.FAN, 5)).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(choiceTagOf(QuickItem.FAN, 5)).assertIsSelected()
        assertFocused(QuickItem.FAN)
        press(KeyEvent.KEYCODE_BUTTON_L1, times = 2)
        compose.onNodeWithText("Vibration").assertDoesNotExist()
        compose.onNodeWithText("Touch vibration").assertDoesNotExist()
        assertEquals(listOf("performance 1", "fan 5"), controls.calls)
    }

    @Test
    fun thePageIconsRunDownThePanelsRightSide() {
        controls.withDeviceRoot()
        start()
        val panel = compose.onNodeWithTag(PANEL_TAG).fetchSemanticsNode()
        val rows = compose.onNodeWithTag(SCROLL_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val icon = compose.onNodeWithTag(tabTagOf(QuickTab.PERFORMANCE)).fetchSemanticsNode()
        // docked at the left edge
        assertEquals(0f, panel.positionInRoot.x, 0.5f)
        // the icons right of the rows, inside the panel
        assertTrue(icon.positionInRoot.x >= rows.positionInRoot.x + rows.size.width - 1f)
        assertTrue(icon.positionInRoot.x + icon.size.width <= panel.positionInRoot.x + panel.size.width + 1f)
    }

    @Test
    fun theDevicesSwitchesShowAndStickLightsOffHidesTheirBrightness() {
        controls.withDeviceRoot(
            DeviceTuning(performanceMode = 0, fanMode = 4, vibration = 6, stickLights = true, lightBrightness = 4, bypassCharging = false, chargeLimit = false, nightLight = true),
        )
        start(initial = QuickItem.NIGHT_LIGHT)
        compose.onNodeWithText("Night Light").assertExists()
        compose.onNodeWithTag(tabTagOf(QuickTab.BATTERY)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("BATTERY").assertExists()
        compose.onNodeWithText("Stop charging at 80%").assertExists()
        compose.onNodeWithTag(tabTagOf(QuickTab.SETTINGS)).performClick()
        compose.waitForIdle()
        // the lights are a section of Settings, headed once
        compose.onAllNodesWithText("LIGHTS").fetchSemanticsNodes().single()
        compose.onNodeWithText("Stick lights").assertExists()
        compose.onNodeWithText("Light brightness").assertExists()
        compose.onNodeWithTag(tagOf(QuickItem.STICK_LIGHTS)).performScrollTo().performClick()
        compose.waitForIdle()
        assertFocused(QuickItem.STICK_LIGHTS)
        compose.onNodeWithTag(tagOf(QuickItem.LIGHT_BRIGHTNESS)).assertDoesNotExist()
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithTag(tagOf(QuickItem.LIGHT_BRIGHTNESS)).assertExists()
        assertEquals(listOf("switch STICK_LIGHTS false", "switch STICK_LIGHTS true"), controls.calls)
    }

    @Test
    fun theControllerAndLightRowsShowAndTakeTaps() {
        controls.withDeviceRoot(
            DeviceTuning(
                performanceMode = 0, fanMode = 4, vibration = 6, stickLights = true, lightBrightness = 4, bypassCharging = false,
                controllerLayout = 1, triggerMode = 2, gamepadMouse = false, lightColor = null,
            ),
        )
        // the controller and lights rows are sections of Settings
        start()
        compose.onNodeWithText("Button layout").assertExists()
        compose.onNodeWithText("Triggers").assertExists()
        compose.onNodeWithText("Controller as mouse").assertExists()
        compose.onNodeWithTag(choiceTagOf(QuickItem.CONTROLLER_LAYOUT, 1)).assertIsSelected()
        compose.onNodeWithTag(choiceTagOf(QuickItem.TRIGGERS, 2)).assertIsSelected()
        compose.onNodeWithTag(choiceTagOf(QuickItem.TRIGGERS, 0)).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(choiceTagOf(QuickItem.TRIGGERS, 0)).assertIsSelected()
        compose.onNodeWithTag(tagOf(QuickItem.GAMEPAD_MOUSE)).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf("choice TRIGGER_MODE 0", "switch GAMEPAD_MOUSE true"), controls.calls)
        controls.calls.clear()

        compose.onNodeWithText("Light colour").assertExists()
        // a colour set elsewhere: named Custom, no swatch lit
        compose.onNodeWithText("Custom").assertExists()
        for (choice in LIGHT_COLORS) compose.onNodeWithTag(choiceTagOf(QuickItem.LIGHT_COLOR, choice.value)).assertIsNotSelected()

        compose.onNodeWithTag(choiceTagOf(QuickItem.LIGHT_COLOR, 2)).performScrollTo().performClick()
        compose.waitForIdle()
        assertFocused(QuickItem.LIGHT_COLOR)
        compose.onNodeWithTag(choiceTagOf(QuickItem.LIGHT_COLOR, 2)).assertIsSelected()
        compose.onNodeWithText("Red").assertExists()
        assertEquals(listOf("choice LIGHT_COLOR 2"), controls.calls)

        // the lights off take their colour's row with them
        compose.onNodeWithTag(tagOf(QuickItem.STICK_LIGHTS)).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(tagOf(QuickItem.LIGHT_COLOR)).assertDoesNotExist()
    }

    @Test
    fun aRowsReasonShowsWithoutItsFocus() {
        controls.withDeviceRoot(DeviceTuning(performanceMode = 0, bypassCharging = false, chargeLimit = false))
        start()
        press(KeyEvent.KEYCODE_BUTTON_R1, times = 3)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertFocused(QuickItem.CHARGE_LIMIT)
        compose.onNodeWithText("Plugged in, it runs from the charger and leaves the battery alone.").assertExists()
    }

    @Test
    fun performanceShowsTheBatteryAndTheTimeLeftOrThatItIsCharging() {
        controls.withDeviceRoot()
        controls.minutesLeft = 237
        controls.vitalsNow = DeviceVitals(batteryTempTenths = 285)
        start()
        press(KeyEvent.KEYCODE_BUTTON_R1, times = 3)
        compose.onNodeWithText("3h 57m").assertExists()
        compose.onNodeWithText("LEFT").assertExists()
        compose.onAllNodesWithTag(BATTERY_TAG, useUnmergedTree = true).fetchSemanticsNodes().single()
        compose.onNodeWithTag(BATTERY_TEMP_TAG, useUnmergedTree = true).assertTextEquals("29°C")
    }

    @Test
    fun whileChargingNoTimeLeftIsShown() {
        controls.withDeviceRoot()
        controls.minutesLeft = 237
        start(BatteryInfo(53, charging = true))
        press(KeyEvent.KEYCODE_BUTTON_R1, times = 3)
        // no temperature read: none shown
        compose.onNodeWithTag(BATTERY_TEMP_TAG, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("CHARGING").assertExists()
        compose.onNodeWithText("3h 57m").assertDoesNotExist()
    }

    @Test
    fun performanceShowsTheTemperaturesAndDrawThatRead() {
        controls.withDeviceRoot()
        controls.vitalsNow = DeviceVitals(cpuTempC = 47, gpuTempC = null, drawMilliwatts = 6410)
        start(initial = QuickItem.FAN)
        compose.onNodeWithTag(VITALS_TAG, useUnmergedTree = true).assertExists()
        compose.onNodeWithText("47°C").assertExists()
        compose.onNodeWithText("6.4 W").assertExists()
        compose.onNodeWithText("GPU").assertDoesNotExist()
        // not focusable: the first row still takes the focus going in
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertFocused(QuickItem.PERFORMANCE_MODE)
    }

    @Test
    fun theNewRowsShowOnTheirPages() {
        controls.withDeviceRoot(DeviceTuning(performanceMode = 0, keepScreenOn = false, monoAudio = true, screenPwm = 1, chargingSpeed = 0))
        start()
        compose.onNodeWithText("Mono audio").assertExists()
        compose.onNodeWithText("Screenshot").assertExists()
        compose.onNodeWithText("Keep screen on").assertExists()
        compose.onNodeWithText("Screen PWM").assertDoesNotExist()
        assertTrue(controls.calls.isEmpty())
        compose.onNodeWithTag(tabTagOf(QuickTab.BATTERY)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Charging speed").assertExists()
        compose.onNodeWithText("Slow charging is gentler on the battery.").assertExists()
    }

    /** The game playing and Switch to share one card, side by side, playing on the left (user, 2026-12-10). */
    @Test
    fun theGamePlayingAndSwitchToSitSideBySide() {
        actions.games = listOf(SwitchTarget("g1", "Zelda"))
        start()
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertFocused(QuickItem.SWITCH_GAME)
        val playing = compose.onNodeWithTag(HEADER_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val switch = compose.onNodeWithTag(tagOf(QuickItem.SWITCH_GAME), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(playing.top, switch.top, 1f)
        assertEquals(playing.bottom, switch.bottom, 1f)
        compose.onNodeWithText("Playing").assertExists()
        compose.onNodeWithTag(SWITCH_TITLE_TAG, useUnmergedTree = true).assertTextEquals("Zelda")
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf("switch g1"), actions.calls)
    }

    /** Down from the side-by-side card, the highlight lands on the row; it slid out of the card's rectangle before. */
    @Test
    fun leavingTheSideBySideCardTheHighlightLandsOnTheRowNotOutOfTheCard() {
        actions.games = listOf(SwitchTarget("g1", "Zelda"))
        start(motion = true)
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeBy(1_000)
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            state.onAction(dev.odinportal.lumen.home.input.InputAction.DOWN, false)
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        // a few frames: far from the end of the focus slide
        compose.mainClock.advanceTimeBy(50)
        assertFocused(QuickItem.VOLUME)
        val row = compose.onNodeWithTag(tagOf(QuickItem.VOLUME), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val highlight = compose.onNodeWithTag(HIGHLIGHT_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(row.height, highlight.height, 2f)
        assertEquals(row.top, highlight.top, 2f)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun theSlantedSplitLeavesTwoEqualHalvesAndAnEvenGap() {
        val split = SlantSplit(width = 600f, height = 180f, slant = 46f, gap = 8f)
        assertEquals(8f, split.bottomRightStart - split.bottomLeftEnd, 0.01f)
        assertEquals(8f, split.topRightStart - split.topLeftEnd, 0.01f)
        // leaning like "/": each half is as wide as the other, measured halfway up
        val leftMid = (split.topLeftEnd + split.bottomLeftEnd) / 2f
        val rightMid = split.width - (split.topRightStart + split.bottomRightStart) / 2f
        assertEquals(leftMid, rightMid, 0.01f)
        assertTrue(split.topLeftEnd > split.bottomLeftEnd)
    }

    /** Scrolled down and back up to the first row, the game's card above it shows again (user, 2026-12-10). */
    @Test
    fun backAtTheFirstRowThePageScrollsToItsTop() {
        start()
        val first = state.rows.flatten().first()
        val steps = state.rows.flatten().size - 1
        press(KeyEvent.KEYCODE_DPAD_DOWN, steps)
        press(KeyEvent.KEYCODE_DPAD_UP, steps)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertFocused(first)
        val area = compose.onNodeWithTag(SCROLL_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val header = compose.onNodeWithTag(HEADER_TAG, useUnmergedTree = true).fetchSemanticsNode()
        assertTrue("Now playing at ${header.positionInRoot.y}, area at ${area.positionInRoot.y}", header.positionInRoot.y >= area.positionInRoot.y - 1f)
    }
}
