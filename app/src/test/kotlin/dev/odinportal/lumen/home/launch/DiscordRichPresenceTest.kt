package dev.odinportal.lumen.home.launch

import android.app.Activity
import dev.odinportal.lumen.core.metadata.DiscordAuthTokens
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DiscordRichPresenceTest {
    @Test
    fun gameActivityRequiresBothOptInAndAConnectedAccount() = runTest {
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, FakeTokenStore())
        controller.start()
        runCurrent()
        controller.updateGame("  Example Game  ", "https://cdn.example/game-cover.png")
        controller.setEnabled(true)

        assertTrue(platform.updates.isEmpty())
        platform.events?.onReady(profile())
        runCurrent()
        assertEquals(listOf("Example Game" to "https://cdn.example/game-cover.png"), platform.updates)

        controller.updateGame(null)
        assertEquals(1, platform.clears)
        controller.setEnabled(false)
        assertEquals(2, platform.clears)
        assertEquals(1, platform.callbackRuns)
        advanceTimeBy(50)
        runCurrent()
        assertEquals(2, platform.callbackRuns)
    }

    @Test
    fun nonHttpsArtworkIsNotShared() = runTest {
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, FakeTokenStore())
        controller.start()
        runCurrent()
        controller.updateGame("Example Game", "http://cdn.example/game-cover.png")
        controller.setEnabled(true)
        platform.events?.onReady(profile())
        runCurrent()

        assertEquals(listOf("Example Game" to null), platform.updates)
    }

    @Test
    fun failedOfflineRestoreRetriesWhenInternetReturns() = runTest {
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, FakeTokenStore(DiscordAuthTokens("access", "refresh")))
        controller.onInternetChanged(false)
        controller.start()
        runCurrent()
        assertEquals(DiscordLoginStatus.OFFLINE, controller.state.value.status)
        assertEquals("No internet connection", controller.state.value.message)
        assertTrue(platform.connections.isEmpty())
        platform.events?.onFailure("Host resolution failed")
        assertEquals(DiscordLoginStatus.OFFLINE, controller.state.value.status)

        controller.onInternetChanged(true)
        runCurrent()
        assertEquals(listOf("access" to "refresh"), platform.connections)
        platform.events?.onReady(profile())
        runCurrent()
        assertEquals(DiscordLoginStatus.SIGNED_IN, controller.state.value.status)
    }

    @Test
    fun losingInternetWhileConnectedShowsOfflineAndReconnects() = runTest {
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, FakeTokenStore(DiscordAuthTokens("access", "refresh")))
        controller.onInternetChanged(true)
        controller.start()
        runCurrent()
        platform.events?.onReady(profile())
        runCurrent()
        controller.onInternetChanged(false)
        platform.events?.onFailure("Host resolution failed")
        runCurrent()
        assertEquals(DiscordLoginStatus.OFFLINE, controller.state.value.status)
        assertEquals("No internet connection", controller.state.value.message)
        controller.onInternetChanged(true)
        runCurrent()
        assertEquals(2, platform.connections.size)
        platform.events?.onReady(profile())
        runCurrent()
        assertEquals(DiscordLoginStatus.SIGNED_IN, controller.state.value.status)
    }

    @Test
    fun internetReturnsBeforeOfflineAttemptFailsWithoutStartingTwoAttempts() = runTest {
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, FakeTokenStore(DiscordAuthTokens("access", "refresh")))
        controller.start()
        runCurrent()
        controller.onInternetChanged(false)
        assertEquals(DiscordLoginStatus.OFFLINE, controller.state.value.status)
        controller.onInternetChanged(true)
        runCurrent()
        assertEquals(1, platform.connections.size)
        platform.events?.onFailure("Host resolution failed")
        runCurrent()
        assertEquals(2, platform.connections.size)
    }

    @Test
    fun completedAttemptWhileOfflineIsRetriedWhenInternetReturns() = runTest {
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, FakeTokenStore(DiscordAuthTokens("access", "refresh")))
        controller.start()
        runCurrent()
        controller.onInternetChanged(false)
        platform.events?.onReady(profile())
        runCurrent()
        assertEquals(DiscordLoginStatus.OFFLINE, controller.state.value.status)
        controller.onInternetChanged(true)
        runCurrent()
        assertEquals(2, platform.connections.size)
    }

    @Test
    fun internetReturningDuringRestoreRetriesAfterFailure() = runTest {
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, FakeTokenStore(DiscordAuthTokens("access", "refresh")))
        controller.start()
        runCurrent()
        controller.onInternetChanged(true)
        platform.events?.onFailure("Host resolution failed")
        runCurrent()
        assertEquals(2, platform.connections.size)
        platform.events?.onFailure("Discord rejected the sign-in")
        runCurrent()
        assertEquals(2, platform.connections.size)
        assertEquals(DiscordLoginStatus.ERROR, controller.state.value.status)
    }

    @Test
    fun transientFailureRetriesWithTheLatestSavedTokens() = runTest {
        val tokens = FakeTokenStore(DiscordAuthTokens("old-access", "old-refresh"))
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, tokens)
        controller.start()
        runCurrent()
        platform.events?.onTokensUpdated("new-access", "new-refresh", "openid")
        platform.events?.onFailure("Discord couldn't update the sign-in.")
        runCurrent()

        assertEquals(DiscordLoginStatus.ERROR, controller.state.value.status)
        advanceTimeBy(30_000)
        runCurrent()
        assertEquals("new-access" to "new-refresh", platform.connections.last())
        platform.events?.onReady(profile())
        runCurrent()
        assertEquals(DiscordLoginStatus.SIGNED_IN, controller.state.value.status)
    }

    @Test
    fun signingOutCancelsScheduledReconnect() = runTest {
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(
            platform, APPLICATION_ID, backgroundScope, FakeTokenStore(DiscordAuthTokens("access", "refresh")),
        )
        controller.start()
        runCurrent()
        platform.events?.onFailure("Connection failed")
        controller.signOut()
        advanceTimeBy(60_000)
        runCurrent()

        assertEquals(1, platform.connections.size)
        assertEquals(DiscordLoginStatus.SIGNED_OUT, controller.state.value.status)
    }

    @Test
    fun internetReturningAfterSignOutDoesNotRestoreSession() = runTest {
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(
            platform, APPLICATION_ID, backgroundScope, FakeTokenStore(DiscordAuthTokens("access", "refresh")),
            elapsedRealtime = { testScheduler.currentTime },
        )
        controller.start()
        runCurrent()
        platform.events?.onFailure("Host resolution failed")
        controller.signOut()
        platform.events?.onTokensUpdated("late-access", "late-refresh", "openid")
        platform.events?.onReady(profile())
        controller.onInternetChanged(true)
        runCurrent()
        assertEquals(1, platform.connections.size)
        assertEquals(DiscordLoginStatus.SIGNED_OUT, controller.state.value.status)
        controller.onScreenOff()
        advanceTimeBy(120_000)
        runCurrent()
        controller.onScreenOn()
        runCurrent()
        assertEquals(1, platform.connections.size)
        assertEquals(DiscordLoginStatus.SIGNED_OUT, controller.state.value.status)
    }

    @Test
    fun internetDoesNotSignInAnUnlinkedAccountOrWakeASuspendedSession() = runTest {
        val platform = FakeDiscordPresencePlatform()
        val tokens = FakeTokenStore()
        val controller = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, tokens, elapsedRealtime = { testScheduler.currentTime })
        controller.start()
        runCurrent()
        controller.onInternetChanged(true)
        runCurrent()
        assertTrue(platform.connections.isEmpty())
        assertTrue(platform.refreshes.isEmpty())

        platform.events?.onTokensUpdated("access", "refresh", "openid")
        runCurrent()
        controller.onScreenOff()
        advanceTimeBy(120_000)
        runCurrent()
        controller.onInternetChanged(false)
        controller.onInternetChanged(true)
        runCurrent()
        assertTrue(platform.connections.isEmpty())
        controller.onScreenOn()
        runCurrent()
        assertEquals(listOf("access" to "refresh"), platform.connections)
    }

    @Test
    fun savedRefreshTokenIsRestoredAndRotated() = runTest {
        val tokens = FakeTokenStore(DiscordAuthTokens("old-access", "old-refresh"))
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, tokens)
        controller.start()
        runCurrent()

        assertEquals(listOf("old-access" to "old-refresh"), platform.connections)
        assertEquals(DiscordLoginStatus.CONNECTING, controller.state.value.status)
        platform.events?.onTokensUpdated("new-access", "new-refresh", "openid sdk.social_layer_presence")
        runCurrent()
        assertEquals(
            DiscordAuthTokens("new-access", "new-refresh", "openid sdk.social_layer_presence"),
            tokens.value,
        )
        platform.events?.onReady(profile())
        runCurrent()
        assertEquals(DiscordAccountState(DiscordLoginStatus.SIGNED_IN, "Player", profile = profile()), controller.state.value)
    }

    @Test
    fun signedInStateWaitsUntilRotatedRefreshTokenIsStored() = runTest {
        val tokens = DelayedTokenStore()
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, tokens)
        controller.start()
        runCurrent()

        platform.events?.onTokensUpdated("durable-access", "durable-refresh", "openid sdk.social_layer_presence")
        platform.events?.onReady(profile())
        runCurrent()

        assertEquals(DiscordLoginStatus.CONNECTING, controller.state.value.status)
        assertEquals(null, tokens.value)

        advanceTimeBy(100)
        runCurrent()

        assertEquals(
            DiscordAuthTokens("durable-access", "durable-refresh", "openid sdk.social_layer_presence"),
            tokens.value,
        )
        assertEquals(DiscordLoginStatus.SIGNED_IN, controller.state.value.status)
    }

    @Test
    fun signedInProfileSurvivesBackgroundAccessTokenRefresh() = runTest {
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, FakeTokenStore())
        controller.start()
        runCurrent()
        platform.events?.onTokensUpdated("first-access", "first-refresh", "openid sdk.social_layer_presence")
        platform.events?.onReady(profile())
        runCurrent()

        platform.events?.onTokensUpdated("rotated-access", "rotated-refresh", "openid sdk.social_layer_presence")
        runCurrent()

        assertEquals(DiscordLoginStatus.SIGNED_IN, controller.state.value.status)
        assertEquals(profile(), controller.state.value.profile)
    }

    @Test
    fun screenOffClearsAndDisconnectsAfterTwoMinutesThenReconnectsOnWake() = runTest {
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(
            platform,
            APPLICATION_ID,
            backgroundScope,
            FakeTokenStore(DiscordAuthTokens(null, "saved-refresh")),
            elapsedRealtime = { testScheduler.currentTime },
        )
        controller.start()
        runCurrent()
        platform.events?.onReady(profile())
        runCurrent()
        controller.setEnabled(true)
        controller.updateGame("Example Game")

        controller.onScreenOff()
        advanceTimeBy(119_999)
        runCurrent()
        assertEquals(0, platform.disconnects)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, platform.disconnects)
        assertEquals(2, platform.clears)
        controller.updateGame("Updated While Suspended")
        assertEquals(1, platform.updates.size)

        controller.onScreenOn()
        runCurrent()
        assertEquals(listOf("saved-refresh", "saved-refresh"), platform.refreshes)
        platform.events?.onReady(profile())
        runCurrent()
        assertEquals("Updated While Suspended", platform.updates.last().first)
        val callbackRunsAfterWake = platform.callbackRuns
        advanceTimeBy(50)
        runCurrent()
        assertTrue(platform.callbackRuns > callbackRunsAfterWake)
    }

    @Test
    fun wakingBeforeTimeoutKeepsConnectionAndDoesNotDisconnectLater() = runTest {
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(
            platform, APPLICATION_ID, backgroundScope, FakeTokenStore(),
            elapsedRealtime = { testScheduler.currentTime },
        )
        controller.start()
        runCurrent()
        controller.onScreenOff()
        advanceTimeBy(60_000)
        controller.onScreenOn()
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals(0, platform.disconnects)
    }

    @Test
    fun wakingAfterDeepSleepDisconnectsEvenIfCoroutineTimerDidNotRun() = runTest {
        var elapsed = 0L
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(
            platform, APPLICATION_ID, backgroundScope, FakeTokenStore(DiscordAuthTokens("access", "refresh")),
            elapsedRealtime = { elapsed },
        )
        controller.start()
        runCurrent()
        controller.onScreenOff()
        elapsed = 120_000L
        controller.onScreenOn()
        runCurrent()
        assertEquals(1, platform.disconnects)
        assertEquals(2, platform.connections.size)
    }

    @Test
    fun friendActivityAndNewMessagesProduceNoticesWithoutInitialOrDuplicateEvents() = runTest {
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, FakeTokenStore())
        val notices = mutableListOf<DiscordNotice>()
        backgroundScope.launch { controller.notices.toList(notices) }
        controller.start()
        runCurrent()
        platform.events?.onTokensUpdated("access", "refresh", "openid sdk.social_layer")
        platform.events?.onReady(profile())
        runCurrent()
        val avatar = "https://cdn.discordapp.com/avatars/456/avatar.png"
        val friend = DiscordFriend("Friend", "Online", id = "456", avatarUrl = avatar)
        platform.events?.onFriendsUpdated(listOf(friend))
        platform.events?.onFriendsUpdated(listOf(friend.copy(activityName = "Example")))
        platform.events?.onFriendsUpdated(listOf(friend.copy(activityName = "Example")))
        val incoming = DiscordMessage("1", "456", "Hello", 20)
        platform.events?.onMessageReceived(incoming, "456")
        platform.events?.onMessageReceived(incoming, "456")
        platform.events?.onMessageReceived(DiscordMessage("2", "123", "Sent", 21), "456")
        runCurrent()
        assertEquals(listOf(DiscordNotice("Friend", "Playing Example", avatar), DiscordNotice("Friend", "Hello", avatar, isMessage = true)), notices)

        controller.openConversation("456")
        platform.events?.onMessageReceived(DiscordMessage("3", "456", "Open chat", 22), "456")
        platform.events?.onMessagesLoaded("456", listOf(DiscordMessage("4", "456", "Earlier", 10)))
        runCurrent()
        assertEquals(2, notices.size)
        assertEquals(listOf("Earlier", "Open chat"), controller.messages.value.map { it.content })
    }

    @Test
    fun messageNoticeShowsSenderAvatarAndFallsBackForUnknownSenders() = runTest {
        val platform = FakeDiscordPresencePlatform()
        val discord = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, FakeTokenStore())
        val shell = ShellController(FakeShell(games = emptyList(), scope = backgroundScope, discordPresence = discord).deps, startWithOnboarding = false)
        discord.start()
        runCurrent()
        val avatar = "https://cdn.discordapp.com/avatars/456/avatar.png"
        platform.events?.onFriendsUpdated(listOf(DiscordFriend("Friend", "Online", id = "456", avatarUrl = avatar)))
        platform.events?.onMessageReceived(DiscordMessage("1", "456", "Hello", 20), "456")
        runCurrent()
        assertEquals("Friend", shell.notice?.title)
        assertEquals(avatar, shell.notice?.art)

        advanceTimeBy(DISCORD_MESSAGE_NOTICE_MILLIS - 1)
        runCurrent()
        assertEquals("Friend", shell.notice?.title)
        advanceTimeBy(1 + ShellController.NOTICE_GAP_MILLIS)
        runCurrent()
        platform.events?.onMessageReceived(DiscordMessage("2", "789", "Hi", 21), "456")
        runCurrent()
        assertEquals("Discord", shell.notice?.title)
        assertEquals(null, shell.notice?.art)
    }

    @Test
    fun friendsFollowLatestMessagesAndKeepControllerFocusWhenReordered() = runTest {
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, FakeTokenStore())
        controller.start()
        runCurrent()
        platform.events?.onTokensUpdated("access", "refresh", "openid sdk.social_layer")
        platform.events?.onReady(profile())
        runCurrent()
        assertEquals(1, platform.summaryRequests)
        val friends = listOf(
            DiscordFriend("First", "Online", id = "11"),
            DiscordFriend("Second", "Online", id = "22"),
            DiscordFriend("Third", "Offline", id = "33"),
        )
        controller.onFriendsUpdated(friends)
        controller.onMessageSummariesUpdated(mapOf("11" to 10uL, "22" to 20uL))
        assertEquals(listOf("22", "11", "33"), controller.friends.value.map { it.id })

        val panel = QuickPanelState(FakeQuickControls(), FakeQuickActions(), title = null, discordPresence = controller)
        panel.tapTab(QuickTab.DISCORD)
        controller.onMessageReceived(DiscordMessage("30", "11", "Hello", 30), "11")
        assertEquals(listOf("11", "22", "33"), controller.friends.value.map { it.id })
        assertEquals(1, panel.discordFriendIndex)
        panel.onAction(dev.odinportal.lumen.home.input.InputAction.CONFIRM, false)
        assertEquals("22", controller.conversationFriendId.value)

        controller.onMessageSent(DiscordMessage("40", "123", "Sent", 40), "22")
        controller.onMessageSummariesUpdated(mapOf("11" to 15uL, "22" to 20uL))
        controller.onFriendsUpdated(friends)
        assertEquals(listOf("22", "11", "33"), controller.friends.value.map { it.id })
        controller.signOut()
        controller.onFriendsUpdated(friends)
        assertEquals(listOf("11", "22", "33"), controller.friends.value.map { it.id })
    }

    @Test
    fun onlineFriendUpdatesAreExposedForQuickControls() = runTest {
        val controller = DiscordPresenceController(
            FakeDiscordPresencePlatform(),
            APPLICATION_ID,
            backgroundScope,
            FakeTokenStore(),
        )
        val friends = listOf(
            DiscordFriend("Player One", "Online"),
            DiscordFriend("Player Two", "Idle"),
        )

        controller.onFriendsUpdated(friends)

        assertEquals(friends, controller.friends.value)
    }

    @Test
    fun enablingMessagesRequestsCommunicationAuthorizationAndStoresGrantedScope() = runTest {
        val tokens = FakeTokenStore()
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, tokens)
        controller.start()
        controller.enableMessaging()
        runCurrent()

        assertEquals(1, platform.messageAuthorizations)
        platform.events?.onTokensUpdated("access", "refresh", "openid sdk.social_layer")
        platform.events?.onReady(profile())
        runCurrent()

        assertTrue(controller.state.value.communicationEnabled)
        assertEquals("openid sdk.social_layer", tokens.value?.scope)
    }

    @Test
    fun conversationLoadsReceivesAndSendsOnlyUserInitiatedMessages() = runTest {
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, FakeTokenStore())
        controller.start()
        platform.events?.onTokensUpdated("access", "refresh", "openid sdk.social_layer")
        platform.events?.onReady(profile())
        runCurrent()

        controller.openConversation("456")
        assertEquals(listOf("456"), platform.conversations)
        assertEquals(listOf(true), platform.chatVisibility)
        controller.sendMessage("  hello  ")
        assertEquals(listOf("456" to "hello"), platform.sentMessages)
        assertEquals(null, controller.messageError.value)

        val incoming = DiscordMessage("1", "456", "hello back", 20)
        platform.events?.onMessageReceived(incoming, "456")
        assertEquals(listOf(incoming), controller.messages.value)

        controller.sendMessage("x".repeat(2_001))
        assertEquals(1, platform.sentMessages.size)
        assertTrue(controller.messageError.value!!.contains("2,000"))

        assertTrue(controller.closeConversation())
        assertEquals(listOf(true, false), platform.chatVisibility)
    }

    @Test
    fun signOutRevokesSessionAndRemovesSavedRefreshToken() = runTest {
        val tokens = FakeTokenStore(DiscordAuthTokens(null, "saved-refresh"))
        val platform = FakeDiscordPresencePlatform()
        val controller = DiscordPresenceController(platform, APPLICATION_ID, backgroundScope, tokens)
        controller.start()
        controller.signOut()
        runCurrent()

        assertEquals(1, platform.signOuts)
        assertEquals(null, tokens.value)
        assertEquals(DiscordAccountState(), controller.state.value)
    }

    private fun profile() = DiscordProfile("123", "Player", "player", "https://cdn.discordapp.com/avatars/123/avatar.png")

    private class FakeTokenStore(var value: DiscordAuthTokens? = null) : DiscordTokenStore {
        override suspend fun read(): DiscordAuthTokens? = value
        override suspend fun write(tokens: DiscordAuthTokens?) {
            value = tokens
        }
    }

    private class DelayedTokenStore : DiscordTokenStore {
        var value: DiscordAuthTokens? = null
        override suspend fun read(): DiscordAuthTokens? = value
        override suspend fun write(tokens: DiscordAuthTokens?) {
            delay(100)
            value = tokens
        }
    }

    private class FakeDiscordPresencePlatform : DiscordPresencePlatform {
        var starts = 0
        var callbackRuns = 0
        var clears = 0
        var disconnects = 0
        var signOuts = 0
        var messageAuthorizations = 0
        var summaryRequests = 0
        val updates = mutableListOf<Pair<String, String?>>()
        val refreshes = mutableListOf<String>()
        val connections = mutableListOf<Pair<String, String>>()
        val conversations = mutableListOf<String>()
        val sentMessages = mutableListOf<Pair<String, String>>()
        val chatVisibility = mutableListOf<Boolean>()
        var events: DiscordPresenceEvents? = null

        override fun attachActivity(activity: Activity) = Unit
        override fun start(applicationId: String, events: DiscordPresenceEvents): Boolean {
            starts++
            this.events = events
            return applicationId == APPLICATION_ID
        }

        override fun runCallbacks() {
            callbackRuns++
        }

        override fun authorize() = Unit
        override fun authorizeForMessages() {
            messageAuthorizations++
        }
        override fun connect(accessToken: String, refreshToken: String) {
            connections += accessToken to refreshToken
        }
        override fun refresh(refreshToken: String) {
            refreshes += refreshToken
        }
        override fun loadMessageSummaries() {
            summaryRequests++
        }
        override fun openConversation(recipientId: String) {
            conversations += recipientId
        }
        override fun sendMessage(recipientId: String, content: String) {
            sentMessages += recipientId to content
        }
        override fun setChatVisible(visible: Boolean) {
            chatVisibility += visible
        }
        override fun update(title: String, artworkUrl: String?) {
            updates += title to artworkUrl
        }
        override fun clear() {
            clears++
        }
        override fun disconnect() {
            disconnects++
        }
        override fun signOut() {
            signOuts++
        }
    }

    private companion object {
        const val APPLICATION_ID = "1581294938547560578"
    }
}
