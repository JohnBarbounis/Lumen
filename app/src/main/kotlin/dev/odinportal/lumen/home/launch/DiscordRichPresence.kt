package dev.odinportal.lumen.home.launch

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.PowerManager
import android.os.SystemClock
import dev.odinportal.lumen.core.metadata.CredentialStore
import dev.odinportal.lumen.core.metadata.DiscordAuthTokens
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.net.URI
import java.security.GeneralSecurityException

enum class DiscordLoginStatus { SIGNED_OUT, AUTHORIZING, CONNECTING, SIGNED_IN, OFFLINE, ERROR }

data class DiscordAccountState(
    val status: DiscordLoginStatus = DiscordLoginStatus.SIGNED_OUT,
    val username: String? = null,
    val message: String? = null,
    val profile: DiscordProfile? = null,
    val communicationEnabled: Boolean = false,
)

data class DiscordProfile(
    val id: String,
    val displayName: String,
    val username: String,
    val avatarUrl: String?,
)

data class DiscordFriend(
    val displayName: String,
    val status: String,
    val id: String = "",
    val username: String = displayName,
    val avatarUrl: String? = null,
    val activityName: String? = null,
    val activityDetails: String? = null,
    val activityState: String? = null,
)

data class DiscordMessage(
    val id: String,
    val authorId: String,
    val content: String,
    val sentAtMillis: Long,
    val additionalContent: Boolean = false,
)

data class DiscordNotice(val title: String, val body: String, val avatarUrl: String? = null, val isMessage: Boolean = false)

internal const val DISCORD_MESSAGE_NOTICE_MILLIS = 8_000L

internal interface DiscordPresenceEvents {
    fun onTokensUpdated(accessToken: String, refreshToken: String, grantedScopes: String)
    fun onReady(profile: DiscordProfile)
    fun onFriendsUpdated(friends: List<DiscordFriend>)
    fun onMessageSummariesUpdated(summaries: Map<String, ULong>)
    fun onMessagesLoaded(recipientId: String, messages: List<DiscordMessage>)
    fun onMessageReceived(message: DiscordMessage, recipientId: String)
    fun onMessageSent(message: DiscordMessage, recipientId: String)
    fun onMessageFailure(recipientId: String, message: String)
    fun onFailure(message: String)
}

internal interface DiscordTokenStore {
    suspend fun read(): DiscordAuthTokens?
    suspend fun write(tokens: DiscordAuthTokens?)
}

internal class SecureDiscordTokenStore(private val credentials: CredentialStore) : DiscordTokenStore {
    override suspend fun read(): DiscordAuthTokens? = credentials.discordAuthTokens()
    override suspend fun write(tokens: DiscordAuthTokens?) = credentials.setDiscordAuthTokens(tokens)
}

internal interface DiscordPresencePlatform {
    fun attachActivity(activity: Activity)
    fun start(applicationId: String, events: DiscordPresenceEvents): Boolean
    fun runCallbacks()
    fun authorize()
    fun authorizeForMessages()
    fun connect(accessToken: String, refreshToken: String)
    fun refresh(refreshToken: String)
    fun loadMessageSummaries()
    fun openConversation(recipientId: String)
    fun sendMessage(recipientId: String, content: String)
    fun setChatVisible(visible: Boolean)
    fun update(title: String, artworkUrl: String?)
    fun clear()
    fun disconnect()
    fun signOut()
}

internal class AndroidDiscordPresencePlatform : DiscordPresencePlatform {
    private var loaded = false
    private var events: DiscordPresenceEvents? = null

    override fun attachActivity(activity: Activity) {
        if (!DiscordSdkBridge.available) return
        DiscordSdkBridge.setEngineActivity(activity)
        if (!loaded) {
            DiscordSdkBridge.loadNative()
            loaded = true
        }
    }

    override fun start(applicationId: String, events: DiscordPresenceEvents): Boolean {
        if (!DiscordSdkBridge.available) return false
        this.events = events
        return nativeStart(applicationId)
    }

    override fun runCallbacks() {
        if (DiscordSdkBridge.available) nativeRunCallbacks()
    }

    override fun authorize() {
        if (DiscordSdkBridge.available) nativeAuthorize()
    }

    override fun authorizeForMessages() {
        if (DiscordSdkBridge.available) nativeAuthorizeForMessages()
    }

    override fun connect(accessToken: String, refreshToken: String) {
        if (DiscordSdkBridge.available) nativeConnect(accessToken, refreshToken)
    }

    override fun refresh(refreshToken: String) {
        if (DiscordSdkBridge.available) nativeRefresh(refreshToken)
    }

    override fun loadMessageSummaries() {
        if (DiscordSdkBridge.available) nativeLoadMessageSummaries()
    }

    override fun openConversation(recipientId: String) {
        if (DiscordSdkBridge.available) nativeOpenConversation(recipientId)
    }

    override fun sendMessage(recipientId: String, content: String) {
        if (DiscordSdkBridge.available) nativeSendMessage(recipientId, content)
    }

    override fun setChatVisible(visible: Boolean) {
        if (DiscordSdkBridge.available) nativeSetChatVisible(visible)
    }

    override fun update(title: String, artworkUrl: String?) {
        if (DiscordSdkBridge.available) nativeUpdate(title, artworkUrl)
    }

    override fun clear() {
        if (DiscordSdkBridge.available) nativeClear()
    }

    override fun disconnect() {
        if (DiscordSdkBridge.available) nativeDisconnect()
    }

    override fun signOut() {
        if (DiscordSdkBridge.available) nativeSignOut()
    }

    private fun onNativeTokensUpdated(accessToken: String, refreshToken: String, grantedScopes: String) {
        events?.onTokensUpdated(accessToken, refreshToken, grantedScopes)
    }

    private fun onNativeReady(profileJson: String) {
        val profile = try {
            val user = JSONObject(profileJson)
            DiscordProfile(
                id = user.getString("id"),
                displayName = user.getString("name"),
                username = user.getString("username"),
                avatarUrl = user.optString("avatarUrl").takeIf(String::isNotBlank)?.let(::publicHttpsUrl),
            )
        } catch (_: JSONException) {
            events?.onFailure("Discord's account profile couldn't be loaded.")
            return
        }
        events?.onReady(profile)
    }

    private fun onNativeFriendsUpdated(friendsJson: String) {
        val friends = try {
            val array = JSONArray(friendsJson)
            List(array.length()) { index ->
                val friend = array.getJSONObject(index)
                DiscordFriend(
                    id = friend.getString("id"),
                    displayName = friend.getString("name"),
                    username = friend.optString("username").takeUnless { it.isBlank() || it == "null" } ?: friend.getString("name"),
                    avatarUrl = friend.optString("avatarUrl").takeIf(String::isNotBlank)?.let(::publicHttpsUrl),
                    status = friend.getString("status"),
                    activityName = friend.optString("activityName").takeUnless { it.isBlank() || it == "null" },
                    activityDetails = friend.optString("activityDetails").takeUnless { it.isBlank() || it == "null" },
                    activityState = friend.optString("activityState").takeUnless { it.isBlank() || it == "null" },
                )
            }.filter { it.displayName.isNotBlank() }
        } catch (_: JSONException) {
            events?.onFailure("Discord's friends list couldn't be loaded.")
            return
        }
        events?.onFriendsUpdated(friends)
    }

    private fun onNativeMessagesLoaded(recipientId: String, messagesJson: String) {
        val messages = parseMessages(messagesJson) ?: return
        events?.onMessagesLoaded(recipientId, messages)
    }

    private fun onNativeMessageSummaries(summariesJson: String) {
        val summaries = try {
            val array = JSONArray(summariesJson)
            buildMap<String, ULong> {
                for (index in 0 until array.length()) {
                    val summary = array.getJSONObject(index)
                    val userId = summary.getString("userId")
                    val messageId = summary.getString("lastMessageId").toULongOrNull()
                    if (userId.isNotBlank() && messageId != null && messageId > 0uL) put(userId, messageId)
                }
            }
        } catch (_: JSONException) {
            dev.odinportal.lumen.core.diagnostics.LumenLog.w("LumenDiscord", "Discord conversation summaries couldn't be read")
            return
        }
        events?.onMessageSummariesUpdated(summaries)
    }

    private fun onNativeMessageReceived(recipientId: String, messageJson: String) {
        val message = parseMessage(messageJson) ?: return
        events?.onMessageReceived(message, recipientId)
    }

    private fun onNativeMessageSent(recipientId: String, messageJson: String) {
        val message = parseMessage(messageJson) ?: return
        events?.onMessageSent(message, recipientId)
    }

    private fun onNativeMessageFailure(recipientId: String, message: String) {
        events?.onMessageFailure(recipientId, message)
    }

    private fun parseMessages(value: String): List<DiscordMessage>? = try {
        val array = JSONArray(value)
        val parsed = mutableListOf<DiscordMessage>()
        for (index in 0 until array.length()) {
            parsed += parseMessage(array.getJSONObject(index)) ?: return null
        }
        parsed
    } catch (_: JSONException) {
        events?.onFailure("Discord messages couldn't be read.")
        null
    }

    private fun parseMessage(value: String): DiscordMessage? = try {
        parseMessage(JSONObject(value))
    } catch (_: JSONException) {
        events?.onFailure("A Discord message couldn't be read.")
        null
    }

    private fun parseMessage(value: JSONObject): DiscordMessage? = try {
        DiscordMessage(
            id = value.getString("id"),
            authorId = value.getString("authorId"),
            content = value.optString("content").takeUnless { it == "null" }.orEmpty(),
            sentAtMillis = value.optLong("sentAtMillis"),
            additionalContent = value.optBoolean("additionalContent"),
        )
    } catch (_: JSONException) {
        events?.onFailure("A Discord message couldn't be read.")
        null
    }

    private fun onNativeFailure(message: String) {
        events?.onFailure(message)
    }

    private external fun nativeConnect(accessToken: String, refreshToken: String)
    private external fun nativeStart(applicationId: String): Boolean
    private external fun nativeRunCallbacks()
    private external fun nativeAuthorize()
    private external fun nativeAuthorizeForMessages()
    private external fun nativeRefresh(refreshToken: String)
    private external fun nativeLoadMessageSummaries()
    private external fun nativeOpenConversation(recipientId: String)
    private external fun nativeSendMessage(recipientId: String, content: String)
    private external fun nativeSetChatVisible(visible: Boolean)
    private external fun nativeUpdate(title: String, artworkUrl: String?)
    private external fun nativeClear()
    private external fun nativeDisconnect()
    private external fun nativeSignOut()

    private companion object {
        fun publicHttpsUrl(value: String): String? {
            val uri = try {
                URI(value)
            } catch (_: java.net.URISyntaxException) {
                return null
            }
            return value.takeIf {
                uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() && uri.userInfo == null
            }
        }
    }
}

class DiscordPresenceController internal constructor(
    private val platform: DiscordPresencePlatform,
    private val applicationId: String,
    private val scope: CoroutineScope,
    private val tokens: DiscordTokenStore,
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
) : DiscordPresenceEvents {
    private val mutableState = MutableStateFlow(DiscordAccountState())
    val state: StateFlow<DiscordAccountState> = mutableState.asStateFlow()
    private val mutableFriends = MutableStateFlow<List<DiscordFriend>>(emptyList())
    val friends: StateFlow<List<DiscordFriend>> = mutableFriends.asStateFlow()
    private val mutableConversationFriendId = MutableStateFlow<String?>(null)
    val conversationFriendId: StateFlow<String?> = mutableConversationFriendId.asStateFlow()
    private val mutableMessages = MutableStateFlow<List<DiscordMessage>>(emptyList())
    val messages: StateFlow<List<DiscordMessage>> = mutableMessages.asStateFlow()
    private val mutableMessageError = MutableStateFlow<String?>(null)
    val messageError: StateFlow<String?> = mutableMessageError.asStateFlow()
    private val mutableNotices = MutableSharedFlow<DiscordNotice>(extraBufferCapacity = 32)
    val notices = mutableNotices.asSharedFlow()
    private var friendActivitySnapshot: Map<String, String?>? = null
    private val lastMessageIds = mutableMapOf<String, ULong>()
    private val seenMessageIds = LinkedHashSet<String>()
    private var started = false
    private var restoreJob: Job? = null
    private var retryJob: Job? = null
    private var retryDelayMillis = INITIAL_RETRY_DELAY_MILLIS
    private var callbackJob: Job? = null
    private var tokenWriteJob: Job? = null
    private var screenOffJob: Job? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var sleepAlarmManager: AlarmManager? = null
    private var sleepAlarm: PendingIntent? = null
    private var screenOffElapsed: Long? = null
    private var screenOn = true
    private var screenSuspended = false
    private var shareEnabled = false
    private var title: String? = null
    private var artworkUrl: String? = null
    private var communicationEnabled = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var internetAvailable: Boolean? = null
    private var offlineAttemptInFlight = false
    private var sessionWanted = false
    private var explicitlySignedOut = false
    private var retryAfterConnection = false

    fun registerConnectivity(context: Context) {
        if (networkCallback != null) return
        val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var current: Network? = null

            override fun onAvailable(network: Network) {
                current = network
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                if (network != current) return
                val available = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                scope.launch { onInternetChanged(available) }
            }

            override fun onLost(network: Network) {
                if (network != current) return
                current = null
                scope.launch { onInternetChanged(false) }
            }
        }
        manager.registerDefaultNetworkCallback(callback)
        networkCallback = callback
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
        onInternetChanged(capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
    }

    internal fun onInternetChanged(available: Boolean) {
        if (internetAvailable == available) return
        internetAvailable = available
        if (!started || screenSuspended) return
        val status = mutableState.value.status
        if (!available) {
            retryJob?.cancel()
            retryJob = null
            if (sessionWanted && status != DiscordLoginStatus.SIGNED_OUT && status != DiscordLoginStatus.AUTHORIZING) {
                offlineAttemptInFlight = status == DiscordLoginStatus.CONNECTING
                showOffline()
            }
            return
        }
        retryJob?.cancel()
        retryJob = null
        when (status) {
            DiscordLoginStatus.OFFLINE -> when {
                !sessionWanted -> mutableState.value = DiscordAccountState()
                offlineAttemptInFlight -> {
                    retryAfterConnection = true
                    mutableState.value = DiscordAccountState(DiscordLoginStatus.CONNECTING, communicationEnabled = communicationEnabled)
                }
                else -> restoreSession()
            }
            DiscordLoginStatus.ERROR -> if (sessionWanted) restoreSession()
            DiscordLoginStatus.CONNECTING, DiscordLoginStatus.SIGNED_IN -> if (sessionWanted) retryAfterConnection = true
            else -> Unit
        }
    }

    fun registerScreenState(context: Context) {
        if (screenReceiver != null) return
        val appContext = context.applicationContext
        val sleepAction = "${appContext.packageName}.DISCORD_SLEEP_TIMEOUT"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> onScreenOff()
                    Intent.ACTION_SCREEN_ON -> onScreenOn()
                    sleepAction -> suspendForSleep()
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(sleepAction)
        }
        appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        screenReceiver = receiver
        sleepAlarmManager = appContext.getSystemService(AlarmManager::class.java)
        sleepAlarm = PendingIntent.getBroadcast(
            appContext,
            0,
            Intent(sleepAction).setPackage(appContext.packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val power = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (power.isInteractive) onScreenOn() else onScreenOff()
    }

    fun attachActivity(activity: Activity) {
        platform.attachActivity(activity)
        start()
    }

    internal fun start() {
        if (started) return
        if (!platform.start(applicationId, this)) {
            fail("Discord couldn't start. Try again.")
            return
        }
        started = true
        if (screenOn) {
            ensureCallbacksRunning()
            restoreSession()
        } else {
            screenSuspended = true
        }
    }

    fun signIn() {
        if (!started || mutableState.value.status == DiscordLoginStatus.AUTHORIZING ||
            mutableState.value.status == DiscordLoginStatus.CONNECTING || mutableState.value.status == DiscordLoginStatus.OFFLINE
        ) return
        retryJob?.cancel()
        retryJob = null
        retryDelayMillis = INITIAL_RETRY_DELAY_MILLIS
        explicitlySignedOut = false
        ensureCallbacksRunning()
        mutableState.value = DiscordAccountState(DiscordLoginStatus.AUTHORIZING)
        platform.authorize()
    }

    fun enableMessaging() {
        if (!started || mutableState.value.status == DiscordLoginStatus.AUTHORIZING ||
            mutableState.value.status == DiscordLoginStatus.CONNECTING || mutableState.value.status == DiscordLoginStatus.OFFLINE
        ) return
        retryJob?.cancel()
        retryJob = null
        retryDelayMillis = INITIAL_RETRY_DELAY_MILLIS
        explicitlySignedOut = false
        ensureCallbacksRunning()
        mutableState.value = mutableState.value.copy(status = DiscordLoginStatus.AUTHORIZING, message = null)
        platform.authorizeForMessages()
    }

    fun openConversation(friendId: String) {
        if (friendId.isBlank() || mutableState.value.status != DiscordLoginStatus.SIGNED_IN) return
        mutableConversationFriendId.value = friendId
        mutableMessages.value = emptyList()
        mutableMessageError.value = null
        platform.setChatVisible(true)
        if (!communicationEnabled) return
        platform.openConversation(friendId)
    }

    fun closeConversation(): Boolean {
        if (mutableConversationFriendId.value == null) return false
        mutableConversationFriendId.value = null
        mutableMessages.value = emptyList()
        mutableMessageError.value = null
        platform.setChatVisible(false)
        return true
    }

    fun sendMessage(content: String) {
        val recipientId = mutableConversationFriendId.value ?: return
        val message = content.trim()
        if (message.isEmpty()) return
        if (message.length > MAX_MESSAGE_LENGTH) {
            mutableMessageError.value = "Messages must be 2,000 characters or fewer."
            return
        }
        if (!communicationEnabled) {
            mutableMessageError.value = "Enable Discord messages to continue."
            return
        }
        mutableMessageError.value = null
        platform.sendMessage(recipientId, message)
    }

    fun signOut() {
        explicitlySignedOut = true
        sessionWanted = false
        retryAfterConnection = false
        offlineAttemptInFlight = false
        retryJob?.cancel()
        retryJob = null
        restoreJob?.cancel()
        restoreJob = null
        val pendingTokenWrite = tokenWriteJob
        tokenWriteJob = null
        closeConversation()
        platform.signOut()
        communicationEnabled = false
        mutableState.value = DiscordAccountState()
        mutableFriends.value = emptyList()
        friendActivitySnapshot = null
        lastMessageIds.clear()
        seenMessageIds.clear()
        tokenWriteJob = scope.launch {
            try {
                pendingTokenWrite?.cancelAndJoin()
                tokens.write(null)
            } catch (_: GeneralSecurityException) {
                fail("Discord sign-out couldn't clear the saved sign-in.")
            } catch (_: IOException) {
                fail("Discord sign-out couldn't clear the saved sign-in.")
            }
        }
    }

    internal fun onScreenOff() {
        if (!screenOn) return
        screenOn = false
        screenOffElapsed = elapsedRealtime()
        closeConversation()
        screenOffJob?.cancel()
        if (!started) return
        val alarm = sleepAlarm
        if (alarm != null) {
            sleepAlarmManager?.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                requireNotNull(screenOffElapsed) + SCREEN_OFF_DISCONNECT_DELAY_MILLIS,
                alarm,
            )
        }
        screenOffJob = scope.launch {
            delay(SCREEN_OFF_DISCONNECT_DELAY_MILLIS)
            suspendForSleep()
        }
    }

    private fun suspendForSleep() {
        if (screenOn || screenSuspended || !started) return
        val offAt = screenOffElapsed ?: return
        if (elapsedRealtime() - offAt < SCREEN_OFF_DISCONNECT_DELAY_MILLIS) return
        screenSuspended = true
        retryAfterConnection = false
        offlineAttemptInFlight = false
        retryJob?.cancel()
        retryJob = null
        restoreJob?.cancel()
        restoreJob = null
        platform.clear()
        platform.disconnect()
        mutableFriends.value = emptyList()
        friendActivitySnapshot = null
        seenMessageIds.clear()
        callbackJob?.cancel()
        callbackJob = null
        sleepAlarm?.let { sleepAlarmManager?.cancel(it) }
    }

    internal fun onScreenOn() {
        val offAt = screenOffElapsed
        if (!screenOn && offAt != null && elapsedRealtime() - offAt >= SCREEN_OFF_DISCONNECT_DELAY_MILLIS) {
            suspendForSleep()
        }
        screenOn = true
        screenOffElapsed = null
        sleepAlarm?.let { sleepAlarmManager?.cancel(it) }
        screenOffJob?.cancel()
        screenOffJob = null
        if (!screenSuspended) return
        screenSuspended = false
        if (!started) return
        if (mutableState.value.status != DiscordLoginStatus.SIGNED_OUT) {
            mutableState.value = DiscordAccountState(
                status = DiscordLoginStatus.CONNECTING,
                communicationEnabled = communicationEnabled,
            )
        }
        ensureCallbacksRunning()
        restoreSession()
    }

    private fun ensureCallbacksRunning() {
        if (callbackJob?.isActive == true) return
        callbackJob = scope.launch {
            while (isActive) {
                platform.runCallbacks()
                // a game in front needs the CPU more than Discord's callbacks do: presence and messages can wait
                delay(if (title != null) GAME_CALLBACK_INTERVAL_MILLIS else CALLBACK_INTERVAL_MILLIS)
            }
        }
    }

    private fun restoreSession() {
        if (explicitlySignedOut) return
        restoreJob?.cancel()
        val pendingTokenWrite = tokenWriteJob
        restoreJob = scope.launch {
            try {
                pendingTokenWrite?.join()
                val saved = tokens.read()
                if (saved != null) {
                    sessionWanted = true
                    retryAfterConnection = false
                    communicationEnabled = saved.scope.split(' ').contains(COMMUNICATION_SCOPE)
                    if (internetAvailable == false) {
                        offlineAttemptInFlight = false
                        showOffline()
                        return@launch
                    }
                    mutableState.value = DiscordAccountState(
                        status = DiscordLoginStatus.CONNECTING,
                        communicationEnabled = communicationEnabled,
                    )
                    val accessToken = saved.accessToken
                    if (accessToken.isNullOrBlank()) {
                        platform.refresh(saved.refreshToken)
                    } else {
                        platform.connect(accessToken, saved.refreshToken)
                    }
                } else {
                    mutableState.value = DiscordAccountState()
                }
            } catch (_: GeneralSecurityException) {
                fail("Sign in to Discord again.")
            } catch (_: IOException) {
                fail("Discord sign-in couldn't be restored.")
            }
        }
    }

    fun setEnabled(enabled: Boolean) {
        shareEnabled = enabled
        if (!enabled) {
            if (started) platform.clear()
            return
        }
        updatePresence()
    }

    fun updateGame(gameTitle: String?, gameArtworkUrl: String? = null) {
        title = gameTitle?.trim()?.takeIf(String::isNotEmpty)?.take(MAX_TITLE_LENGTH)
        artworkUrl = if (title == null) null else publicHttpsImageUrl(gameArtworkUrl)
        if (shareEnabled) updatePresence()
    }

    override fun onTokensUpdated(accessToken: String, refreshToken: String, grantedScopes: String) {
        if (explicitlySignedOut) return
        sessionWanted = true
        val hadCommunication = communicationEnabled
        communicationEnabled = grantedScopes.split(' ').contains(COMMUNICATION_SCOPE)
        val currentState = mutableState.value
        if (!screenSuspended && currentState.status != DiscordLoginStatus.SIGNED_IN && currentState.status != DiscordLoginStatus.OFFLINE) {
            mutableState.value = currentState.copy(
                status = DiscordLoginStatus.CONNECTING,
                communicationEnabled = communicationEnabled,
                message = null,
            )
        }
        val previousWrite = tokenWriteJob
        tokenWriteJob = scope.launch {
            try {
                previousWrite?.join()
                tokens.write(DiscordAuthTokens(accessToken, refreshToken, grantedScopes))
                val latestState = mutableState.value
                if (!screenSuspended && latestState.profile != null && latestState.status != DiscordLoginStatus.ERROR &&
                    latestState.status != DiscordLoginStatus.OFFLINE) {
                    mutableState.value = latestState.copy(
                        status = DiscordLoginStatus.SIGNED_IN,
                        communicationEnabled = communicationEnabled,
                        message = null,
                    )
                    if (shareEnabled) updatePresence()
                    if (communicationEnabled && !hadCommunication) platform.loadMessageSummaries()
                }
            } catch (_: GeneralSecurityException) {
                fail("Discord couldn't save your sign-in securely. Sign in again.")
            } catch (_: IOException) {
                fail("Discord couldn't save your sign-in. Sign in again.")
            }
        }
    }

    override fun onReady(profile: DiscordProfile) {
        val pendingTokenWrite = tokenWriteJob
        scope.launch {
            pendingTokenWrite?.join()
            if (explicitlySignedOut || screenSuspended || mutableState.value.status == DiscordLoginStatus.ERROR) return@launch
            if (mutableState.value.status == DiscordLoginStatus.OFFLINE) {
                offlineAttemptInFlight = false
                return@launch
            }
            offlineAttemptInFlight = false
            retryAfterConnection = false
            retryJob?.cancel()
            retryJob = null
            retryDelayMillis = INITIAL_RETRY_DELAY_MILLIS
            mutableState.value = DiscordAccountState(
                status = DiscordLoginStatus.SIGNED_IN,
                username = profile.displayName.takeIf(String::isNotBlank)
                    ?: profile.username.takeIf(String::isNotBlank),
                profile = profile,
                communicationEnabled = communicationEnabled,
            )
            if (shareEnabled) updatePresence()
            if (communicationEnabled) platform.loadMessageSummaries()
        }
    }

    override fun onFriendsUpdated(friends: List<DiscordFriend>) {
        if (screenSuspended || mutableState.value.status == DiscordLoginStatus.OFFLINE) return
        val valid = friends.filter { it.displayName.isNotBlank() }
        val previous = friendActivitySnapshot
        if (screenOn && previous != null) {
            valid.forEach { friend ->
                val activity = friend.activityName?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
                if (friend.id in previous && activity != null && previous[friend.id] != activity) {
                    mutableNotices.tryEmit(DiscordNotice(friend.displayName, "Playing $activity", friend.avatarUrl))
                }
            }
        }
        friendActivitySnapshot = valid.filter { it.id.isNotBlank() }.associate { it.id to it.activityName?.trim() }
        mutableFriends.value = sortFriends(valid)
    }

    override fun onMessageSummariesUpdated(summaries: Map<String, ULong>) {
        if (screenSuspended || mutableState.value.status != DiscordLoginStatus.SIGNED_IN) return
        summaries.forEach { (friendId, messageId) -> recordLastMessage(friendId, messageId) }
        mutableFriends.value = sortFriends(mutableFriends.value)
    }

    override fun onMessagesLoaded(recipientId: String, messages: List<DiscordMessage>) {
        if (recipientId != mutableConversationFriendId.value) return
        messages.forEach { recordLastMessage(recipientId, it.id.toULongOrNull()) }
        mutableFriends.value = sortFriends(mutableFriends.value)
        mutableMessages.value = (mutableMessages.value + messages).distinctBy(DiscordMessage::id)
            .sortedBy(DiscordMessage::sentAtMillis)
        mutableMessageError.value = null
    }

    override fun onMessageReceived(message: DiscordMessage, recipientId: String) {
        if (screenSuspended || mutableState.value.status == DiscordLoginStatus.OFFLINE) return
        if (message.id.isNotBlank() && !seenMessageIds.add(message.id)) return
        if (seenMessageIds.size > MAX_SEEN_MESSAGES) seenMessageIds.remove(seenMessageIds.first())
        recordLastMessage(recipientId, message.id.toULongOrNull())
        mutableFriends.value = sortFriends(mutableFriends.value)
        if (recipientId == mutableConversationFriendId.value) {
            appendMessage(message)
        } else if (screenOn && message.authorId != mutableState.value.profile?.id) {
            val friend = mutableFriends.value.firstOrNull { it.id == message.authorId }
            val name = friend?.displayName ?: "Discord"
            val body = message.content.ifBlank { "Shared content" }
            mutableNotices.tryEmit(DiscordNotice(name, body, friend?.avatarUrl, isMessage = true))
        }
    }

    override fun onMessageSent(message: DiscordMessage, recipientId: String) {
        if (screenSuspended) return
        recordLastMessage(recipientId, message.id.toULongOrNull())
        mutableFriends.value = sortFriends(mutableFriends.value)
        if (recipientId == mutableConversationFriendId.value) appendMessage(message)
    }

    override fun onMessageFailure(recipientId: String, message: String) {
        if (recipientId == mutableConversationFriendId.value) mutableMessageError.value = message
    }

    override fun onFailure(message: String) {
        if (screenSuspended) return
        if (mutableState.value.status != DiscordLoginStatus.SIGNED_OUT) {
            offlineAttemptInFlight = false
            if (internetAvailable == false) {
                showOffline()
                return
            }
            val canRetry = sessionWanted && mutableState.value.status != DiscordLoginStatus.AUTHORIZING
            val retry = retryAfterConnection && internetAvailable == true && canRetry
            retryAfterConnection = false
            mutableFriends.value = emptyList()
            friendActivitySnapshot = null
            fail(message)
            if (retry) {
                restoreSession()
            } else if (canRetry) {
                retryJob?.cancel()
                val wait = retryDelayMillis
                retryDelayMillis = (retryDelayMillis * 2).coerceAtMost(MAX_RETRY_DELAY_MILLIS)
                retryJob = scope.launch {
                    delay(wait)
                    retryJob = null
                    if (!screenSuspended && !explicitlySignedOut && internetAvailable != false) restoreSession()
                }
            }
        }
    }

    private fun showOffline() {
        closeConversation()
        mutableFriends.value = emptyList()
        friendActivitySnapshot = null
        mutableState.value = DiscordAccountState(DiscordLoginStatus.OFFLINE, message = "No internet connection")
    }

    private fun updatePresence() {
        if (screenSuspended || mutableState.value.status != DiscordLoginStatus.SIGNED_IN) return
        val activeTitle = title
        if (activeTitle == null) platform.clear() else platform.update(activeTitle, artworkUrl)
    }

    private fun fail(message: String) {
        mutableState.value = DiscordAccountState(DiscordLoginStatus.ERROR, message = message)
    }

    private fun appendMessage(message: DiscordMessage) {
        mutableMessages.value = (mutableMessages.value + message).distinctBy(DiscordMessage::id)
            .sortedBy(DiscordMessage::sentAtMillis)
    }

    private fun recordLastMessage(friendId: String, messageId: ULong?) {
        if (friendId.isBlank() || messageId == null || messageId == 0uL) return
        if (messageId > (lastMessageIds[friendId] ?: 0uL)) lastMessageIds[friendId] = messageId
    }

    private fun sortFriends(friends: List<DiscordFriend>): List<DiscordFriend> =
        friends.sortedByDescending { lastMessageIds[it.id] ?: 0uL }

    private fun publicHttpsImageUrl(value: String?): String? {
        if (value.isNullOrBlank() || value.length > MAX_IMAGE_URL_LENGTH) return null
        val uri = try {
            URI(value)
        } catch (_: java.net.URISyntaxException) {
            return null
        }
        return value.takeIf {
            uri.scheme.equals("https", ignoreCase = true) &&
                !uri.host.isNullOrBlank() &&
                uri.userInfo == null
        }
    }

    private companion object {
        const val CALLBACK_INTERVAL_MILLIS = 100L
        const val GAME_CALLBACK_INTERVAL_MILLIS = 500L
        const val INITIAL_RETRY_DELAY_MILLIS = 30_000L
        const val MAX_RETRY_DELAY_MILLIS = 300_000L
        const val SCREEN_OFF_DISCONNECT_DELAY_MILLIS = 120_000L
        const val MAX_TITLE_LENGTH = 128
        const val MAX_IMAGE_URL_LENGTH = 300
        const val MAX_MESSAGE_LENGTH = 2_000
        const val MAX_SEEN_MESSAGES = 256
        const val COMMUNICATION_SCOPE = "sdk.social_layer"
    }
}
