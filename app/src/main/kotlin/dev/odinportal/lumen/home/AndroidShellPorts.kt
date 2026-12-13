package dev.odinportal.lumen.home

import dev.odinportal.lumen.core.diagnostics.LumenLog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.result.ActivityResultLauncher
import coil3.ImageLoader
import dev.odinportal.lumen.core.session.UsageAccess
import dev.odinportal.lumen.core.library.AndroidLibraryRepository
import dev.odinportal.lumen.core.library.EmulatorChoices
import dev.odinportal.lumen.core.library.EsDeImportResult
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.Integrations
import dev.odinportal.lumen.core.library.RefreshReport
import dev.odinportal.lumen.core.metadata.ArtServer
import dev.odinportal.lumen.core.metadata.CredentialState
import dev.odinportal.lumen.core.metadata.SteamMetadataRepository
import dev.odinportal.lumen.core.settings.DataStoreUiSettingsRepository
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.home.shell.ArtworkKeys
import dev.odinportal.lumen.home.shell.FolderPicker
import dev.odinportal.lumen.home.shell.HomeAliasControl
import dev.odinportal.lumen.home.shell.InstalledApp
import dev.odinportal.lumen.home.display.RefreshPolicy
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LibraryActions
import dev.odinportal.lumen.home.shell.MediaStorage
import dev.odinportal.lumen.home.shell.ShellPreferenceDefaults
import dev.odinportal.lumen.home.shell.ShellPreferences
import dev.odinportal.lumen.home.shell.BatterySaver
import dev.odinportal.lumen.home.shell.SourceApps
import dev.odinportal.lumen.home.shell.SpotlightOrder
import dev.odinportal.lumen.home.shell.CollectionOrder
import dev.odinportal.lumen.home.shell.GameProcesses
import dev.odinportal.lumen.home.shell.SystemActions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SharedPrefsShellPreferences(context: Context) : ShellPreferences {
    private val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
    private val swap = MutableStateFlow(prefs.getBoolean(KEY_SWAP, ShellPreferenceDefaults.SWAP_CONFIRM_BACK))
    private val onboarding = MutableStateFlow(prefs.getBoolean(KEY_ONBOARDING, false))
    private val mode = MutableStateFlow(readHomeMode())
    private val sounds = MutableStateFlow(prefs.getBoolean(KEY_SOUNDS, ShellPreferenceDefaults.INTERFACE_SOUNDS))
    private val volume = MutableStateFlow(prefs.getInt(KEY_SOUND_VOLUME, ShellPreferenceDefaults.SOUND_VOLUME).coerceIn(0, 100))
    private val storeTab = MutableStateFlow(prefs.getInt(KEY_STORE_START_TAB, ShellPreferenceDefaults.STORE_START_TAB).coerceAtLeast(0))
    private val songs = MutableStateFlow(prefs.getBoolean(KEY_GAME_SONGS, ShellPreferenceDefaults.GAME_SONGS))
    private val music = MutableStateFlow(prefs.getInt(KEY_MUSIC_VOLUME, ShellPreferenceDefaults.MUSIC_VOLUME).coerceIn(0, 100))
    private val ambient = MutableStateFlow(prefs.getBoolean(KEY_BACKGROUND_MUSIC, ShellPreferenceDefaults.BACKGROUND_MUSIC))
    private val saver = MutableStateFlow(
        BatterySaver.entries.firstOrNull { it.name == prefs.getString(KEY_BATTERY_SAVER, null) } ?: ShellPreferenceDefaults.BATTERY_SAVER,
    )
    private val order = MutableStateFlow(
        SpotlightOrder.entries.firstOrNull { it.name == prefs.getString(KEY_SPOTLIGHT_ORDER, null) } ?: ShellPreferenceDefaults.SPOTLIGHT_ORDER,
    )
    private val collection = MutableStateFlow(
        CollectionOrder.entries.firstOrNull { it.name == prefs.getString(KEY_COLLECTION_ORDER, null) } ?: ShellPreferenceDefaults.COLLECTION_ORDER,
    )
    private val refresh = MutableStateFlow(readRefreshPolicy())
    private val cards = MutableStateFlow(readList(KEY_CARD_ORDER))
    private val pins = MutableStateFlow(readList(KEY_GAME_PINS))
    private val offHome = MutableStateFlow(readList(KEY_OFF_HOME))
    private val pinned = MutableStateFlow(readList(KEY_PINNED_APPS))
    private val tabs = MutableStateFlow(readList(KEY_TAB_ORDER))
    private val startTab = MutableStateFlow(prefs.getString(KEY_HOME_START_TAB, null) ?: ShellPreferenceDefaults.HOME_START_TAB)
    private val lastTab = MutableStateFlow(prefs.getString(KEY_LAST_HOME_TAB, null) ?: ShellPreferenceDefaults.HOME_START_TAB)
    private val startFilter = MutableStateFlow(prefs.getString(KEY_HOME_START_FILTER, null) ?: ShellPreferenceDefaults.HOME_START_FILTER)
    private val intro = MutableStateFlow(prefs.getBoolean(KEY_START_UP_ANIMATION, ShellPreferenceDefaults.START_UP_ANIMATION))
    private val cover = MutableStateFlow(prefs.getBoolean(KEY_LOADING_SCREEN, ShellPreferenceDefaults.LOADING_SCREEN))

    override val swapConfirmBack: StateFlow<Boolean> = swap
    override val onboardingDone: StateFlow<Boolean> = onboarding
    override val homeMode: StateFlow<HomeMode> = mode
    override var otherHomeMode: HomeMode = HomeMode.fromStorage(prefs.getString(KEY_HOME_OTHER, null))?.takeIf { it != HomeMode.SPOTLIGHT }
        ?: mode.value.takeIf { it != HomeMode.SPOTLIGHT } ?: HomeMode.SHELF
        private set
    override val interfaceSounds: StateFlow<Boolean> = sounds
    override val soundVolume: StateFlow<Int> = volume
    override val storeStartTab: StateFlow<Int> = storeTab
    override val gameSongs: StateFlow<Boolean> = songs
    override val musicVolume: StateFlow<Int> = music
    override val backgroundMusic: StateFlow<Boolean> = ambient
    override val spotlightOrder: StateFlow<SpotlightOrder> = order
    override val collectionOrder: StateFlow<CollectionOrder> = collection
    override val batterySaver: StateFlow<BatterySaver> = saver
    override val refreshPolicy: StateFlow<RefreshPolicy> = refresh
    override val cardOrder: StateFlow<List<String>> = cards
    override val gamePins: StateFlow<List<String>> = pins
    override val offHomeGames: StateFlow<List<String>> = offHome
    override val pinnedApps: StateFlow<List<String>> = pinned
    override val tabOrder: StateFlow<List<String>> = tabs
    override val homeStartTab: StateFlow<String> = startTab
    override val lastHomeTab: StateFlow<String> = lastTab
    override val homeStartFilter: StateFlow<String> = startFilter
    override val startUpAnimation: StateFlow<Boolean> = intro
    override val loadingScreen: StateFlow<Boolean> = cover

    override fun setLoadingScreen(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LOADING_SCREEN, enabled).apply()
        cover.value = enabled
    }

    override fun setHomeStartTab(tab: String) {
        prefs.edit().putString(KEY_HOME_START_TAB, tab).apply()
        startTab.value = tab
    }

    override fun setLastHomeTab(tab: String) {
        if (lastTab.value == tab) return
        prefs.edit().putString(KEY_LAST_HOME_TAB, tab).apply()
        lastTab.value = tab
    }

    override fun setHomeStartFilter(filter: String) {
        prefs.edit().putString(KEY_HOME_START_FILTER, filter).apply()
        startFilter.value = filter
    }

    override fun setStartUpAnimation(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_START_UP_ANIMATION, enabled).apply()
        intro.value = enabled
    }

    override fun setSwapConfirmBack(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SWAP, enabled).apply()
        swap.value = enabled
    }

    override fun setOnboardingDone() {
        prefs.edit().putBoolean(KEY_ONBOARDING, true).apply()
        onboarding.value = true
    }

    override fun setHomeMode(mode: HomeMode) {
        // the old key keeps a value older builds read (they stop on one they don't know); the layout key holds the choice
        val edit = prefs.edit().putString(KEY_HOME_MODE, mode.legacyId).putString(KEY_HOME_LAYOUT, mode.storageId)
        if (mode != HomeMode.SPOTLIGHT) {
            otherHomeMode = mode
            edit.putString(KEY_HOME_OTHER, mode.storageId)
        }
        edit.apply()
        this.mode.value = mode
    }

    override fun setInterfaceSounds(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SOUNDS, enabled).apply()
        sounds.value = enabled
    }

    override fun setSoundVolume(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        prefs.edit().putInt(KEY_SOUND_VOLUME, clamped).apply()
        volume.value = clamped
    }

    override fun setStoreStartTab(tab: Int) {
        prefs.edit().putInt(KEY_STORE_START_TAB, tab.coerceAtLeast(0)).apply()
        storeTab.value = tab.coerceAtLeast(0)
    }

    override fun setGameSongs(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GAME_SONGS, enabled).apply()
        songs.value = enabled
    }

    override fun setMusicVolume(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        prefs.edit().putInt(KEY_MUSIC_VOLUME, clamped).apply()
        music.value = clamped
    }

    override fun setBackgroundMusic(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BACKGROUND_MUSIC, enabled).apply()
        ambient.value = enabled
    }

    override fun setBatterySaver(saver: BatterySaver) {
        prefs.edit().putString(KEY_BATTERY_SAVER, saver.name).apply()
        this.saver.value = saver
    }

    override fun setSpotlightOrder(order: SpotlightOrder) {
        prefs.edit().putString(KEY_SPOTLIGHT_ORDER, order.name).apply()
        this.order.value = order
    }

    override fun setCollectionOrder(order: CollectionOrder) {
        prefs.edit().putString(KEY_COLLECTION_ORDER, order.name).apply()
        collection.value = order
    }

    override fun setRefreshPolicy(policy: RefreshPolicy) {
        prefs.edit().putString(KEY_REFRESH_POLICY, policy.name).apply()
        refresh.value = policy
    }

    override fun setCardOrder(keys: List<String>) {
        prefs.edit().putString(KEY_CARD_ORDER, keys.joinToString(LIST_SEPARATOR)).apply()
        cards.value = keys.toList()
    }

    override fun setTabOrder(names: List<String>) {
        prefs.edit().putString(KEY_TAB_ORDER, names.joinToString(LIST_SEPARATOR)).apply()
        tabs.value = names.toList()
    }

    override fun setOffHomeGames(ids: List<String>) {
        prefs.edit().putString(KEY_OFF_HOME, ids.joinToString(LIST_SEPARATOR)).apply()
        offHome.value = ids.toList()
    }

    override fun setPinnedApps(ids: List<String>) {
        prefs.edit().putString(KEY_PINNED_APPS, ids.joinToString(LIST_SEPARATOR)).apply()
        pinned.value = ids.toList()
    }

    override fun setGamePins(ids: List<String>) {
        prefs.edit().putString(KEY_GAME_PINS, ids.joinToString(LIST_SEPARATOR)).apply()
        pins.value = ids.toList()
    }

    /** One id a line (ids never hold a line break); nothing stored is an empty list. */
    private fun readList(key: String): List<String> =
        prefs.getString(key, null)?.split(LIST_SEPARATOR)?.filter { it.isNotEmpty() }.orEmpty()

    private fun readHomeMode(): HomeMode {
        HomeMode.fromStorage(prefs.getString(KEY_HOME_LAYOUT, null))?.let { return it }
        // before the layout key: "SPOTLIGHT" or "LIBRARY" (the layout now called Shelf, same storage id)
        val stored = prefs.getString(KEY_HOME_MODE, null) ?: return ShellPreferenceDefaults.HOME_MODE
        return HomeMode.fromStorage(stored)
            ?: throw IllegalStateException("Unknown home mode '$stored' in $FILE_NAME")
    }

    private fun readRefreshPolicy(): RefreshPolicy {
        val stored = prefs.getString(KEY_REFRESH_POLICY, null) ?: return ShellPreferenceDefaults.REFRESH_POLICY
        return RefreshPolicy.entries.firstOrNull { it.name == stored }
            ?: throw IllegalStateException("Unknown refresh policy '$stored' in $FILE_NAME")
    }

    companion object {
        const val FILE_NAME = "lumen_shell"
        private const val KEY_SWAP = "swap_confirm_back"
        private const val KEY_LOADING_SCREEN = "loading_screen"
        private const val KEY_ONBOARDING = "onboarding_done"
        private const val KEY_HOME_MODE = "home_mode"
        private const val KEY_HOME_LAYOUT = "home_layout"
        private const val KEY_HOME_OTHER = "home_layout_other"
        private const val KEY_SOUNDS = "interface_sounds"
        private const val KEY_SOUND_VOLUME = "sound_volume"
        private const val KEY_STORE_START_TAB = "store_start_tab"
        private const val KEY_GAME_SONGS = "game_songs"
        private const val KEY_MUSIC_VOLUME = "music_volume"
        private const val KEY_BACKGROUND_MUSIC = "background_music"
        private const val KEY_SPOTLIGHT_ORDER = "spotlight_order"
        private const val KEY_COLLECTION_ORDER = "collection_order"
        private const val KEY_BATTERY_SAVER = "battery_saver"
        private const val KEY_REFRESH_POLICY = "refresh_policy"
        private const val KEY_CARD_ORDER = "spotlight_card_order"
        private const val KEY_GAME_PINS = "spotlight_game_pins"
        private const val KEY_OFF_HOME = "off_home_games"
        private const val KEY_PINNED_APPS = "pinned_apps"
        private const val KEY_TAB_ORDER = "home_tab_order"
        private const val KEY_HOME_START_TAB = "home_start_tab"
        private const val KEY_LAST_HOME_TAB = "last_home_tab"
        private const val KEY_HOME_START_FILTER = "home_start_filter"
        private const val KEY_START_UP_ANIMATION = "start_up_animation"
        private const val LIST_SEPARATOR = "\n"
    }
}

class HomeAliasController(private val context: Context) : HomeAliasControl {
    private val component = ComponentName(context.packageName, "${MainActivity::class.java.name.substringBeforeLast('.')}.HomeAlias")

    // listed among Android's home apps from install (the manifest enables it); the setting can take it off the list
    override fun isEnabled(): Boolean =
        context.packageManager.getComponentEnabledSetting(component) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    override fun setEnabled(enabled: Boolean) {
        val state = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        context.packageManager.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
    }

    // device 2026-12-05: the device's HOME role was on the stock launcher while the alias stayed listed, so the setting
    // read On and Home in a game opened the stock launcher
    override fun isHome(): Boolean {
        if (!isEnabled()) return false
        val roles = context.getSystemService(android.app.role.RoleManager::class.java) ?: return true
        return roles.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)
    }
}

class AndroidSystemActions(private val context: Context) : SystemActions {
    private val usageAccess = UsageAccess.create(context)

    override fun hasUsageAccess(): Boolean = usageAccess.isGranted()

    override fun screenOn(): Boolean = context.getSystemService(android.os.PowerManager::class.java).isInteractive

    override fun keepDownloadingAsleep(on: Boolean) {
        if (on) {
            dev.odinportal.lumen.home.media.AsleepDownloadService.start(context)
        } else {
            dev.odinportal.lumen.home.media.AsleepDownloadService.stop(context)
        }
    }

    override fun openUsageAccessSettings(): Boolean = open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))

    override fun openHomeSettings(): Boolean = open(Intent(Settings.ACTION_HOME_SETTINGS))

    override fun openAppInfo(packageName: String): Boolean =
        open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    override fun hasApp(packageName: String): Boolean = context.packageManager.getLaunchIntentForPackage(packageName) != null

    override fun installedApps(): List<InstalledApp> {
        val pm = context.packageManager
        val source = dev.odinportal.lumen.core.library.AndroidNativeSource(context)
        val homeApps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .mapTo(HashSet()) { it.activityInfo.packageName }
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .distinctBy { it.activityInfo.packageName }
            .map {
                val info = it.activityInfo.applicationInfo
                InstalledApp(it.loadLabel(pm).toString(), it.activityInfo.packageName, info.category, source.isLibraryGame(info, homeApps))
            }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    override fun openApp(packageName: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        return open(intent)
    }

    override fun canUninstall(packageName: String): Boolean = try {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0
    } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
        false
    }

    override fun uninstallApp(packageName: String): Boolean =
        open(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", packageName, null)))

    override fun openUrl(url: String): Boolean {
        require(url.startsWith("https://")) { "Only web pages open here" }
        return open(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    override fun opensInApp(url: String): Boolean {
        require(url.startsWith("https://")) { "Only web pages open here" }
        val pm = context.packageManager
        val handler = pm.resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName ?: return false
        // "android": no default yet, Android would ask; a browser: no app of its own
        return handler != "android" && handler !in browsers()
    }

    override fun openInBrowser(url: String): Boolean {
        require(url.startsWith("https://")) { "Only web pages open here" }
        val pm = context.packageManager
        val default = pm.resolveActivity(browserProbe(), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        val browser = default?.takeIf { it != "android" } ?: browsers().firstOrNull() ?: return openUrl(url)
        return open(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(browser))
    }

    /** The apps that open any web page: the browsers (a store's app opens only its own site). */
    private fun browsers(): Set<String> =
        context.packageManager.queryIntentActivities(browserProbe(), PackageManager.MATCH_ALL).mapTo(HashSet()) { it.activityInfo.packageName }

    private fun browserProbe() = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/")).addCategory(Intent.CATEGORY_BROWSABLE)

    override fun copyToClipboard(label: String, text: String) {
        val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java)) { "This device has no clipboard" }
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun open(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), dev.odinportal.lumen.home.display.MainDisplayLaunch.options())
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

class AndroidSourceApps(private val context: Context) : SourceApps {
    override fun installedSources(): Set<GameSource> = buildSet {
        add(GameSource.ANDROID_NATIVE)
        if (dev.odinportal.lumen.core.library.Emulation.emulatorPackages.any { Integrations.isInstalled(context.packageManager, it) }) add(GameSource.EMULATION)
        GameSource.entries.forEach { source ->
            val pkg = packageName(source) ?: return@forEach
            if (Integrations.isInstalled(context.packageManager, pkg)) add(source)
        }
    }

    override fun packageName(source: GameSource): String? = when (source) {
        GameSource.ANDROID_NATIVE -> null
        GameSource.GAMENATIVE -> Integrations.GAMENATIVE_PACKAGE
        GameSource.MOONLIGHT -> Integrations.moonlightClient
        GameSource.DROIDDECK -> Integrations.DROIDDECK_PACKAGE
        GameSource.EMULATION -> null
    }
}

class AndroidLibraryActions(
    private val repository: AndroidLibraryRepository,
    settings: DataStoreUiSettingsRepository,
    scope: CoroutineScope,
) : LibraryActions {
    override val hiddenGames: StateFlow<List<GameEntry>> = repository.hiddenGames
    override val appOnlyIds: StateFlow<Set<String>> = repository.appOnlyIds
    override val removedGames: StateFlow<List<GameEntry>> = repository.removedGames
    override val lastRefresh: StateFlow<RefreshReport?> = repository.lastRefresh
    override val gameNativeFolder: StateFlow<String?> = settings.appPreferences
        .map { it.gameNativeTreeUri }
        .stateIn(scope, SharingStarted.Eagerly, null)
    override val droidDeckFolder: StateFlow<String?> = settings.appPreferences
        .map { it.droidDeckTreeUri }
        .stateIn(scope, SharingStarted.Eagerly, null)
    override val romsFolder: StateFlow<String?> = settings.appPreferences
        .map { it.romsTreeUri }
        .stateIn(scope, SharingStarted.Eagerly, null)
    override val extraRomsFolders: StateFlow<List<String>> = settings.appPreferences
        .map { it.extraRomsTreeUris }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())
    override val libraryFolder: StateFlow<String?> = settings.appPreferences
        .map { it.libraryTreeUri }
        .stateIn(scope, SharingStarted.Eagerly, null)

    override suspend fun setFavourite(id: String, favourite: Boolean) = repository.setFavourite(id, favourite)

    override suspend fun setHidden(id: String, hidden: Boolean) = repository.setHidden(id, hidden)

    override suspend fun addAppAsGame(packageName: String): String? = repository.addAndroidApp(packageName)
    override suspend fun hideApp(packageName: String): String? = repository.hideAndroidApp(packageName)
    override suspend fun unpinApp(id: String) = repository.unpinAndroidApp(id)

    override suspend fun setCustomTitle(id: String, title: String?) = repository.setCustomTitle(id, title)

    override suspend fun setRemoved(id: String, removed: Boolean) = repository.setRemoved(id, removed)

    override suspend fun setGameNativeSyncFolder(treeUri: String) = repository.setGameNativeSyncFolder(Uri.parse(treeUri))

    override suspend fun clearGameNativeSyncFolder() = repository.clearGameNativeSyncFolder()

    override suspend fun setDroidDeckFolder(treeUri: String) = repository.setDroidDeckFolder(Uri.parse(treeUri))

    override suspend fun clearDroidDeckFolder() = repository.clearDroidDeckFolder()

    override suspend fun setRomsFolder(treeUri: String) = repository.setRomsFolder(Uri.parse(treeUri))

    override suspend fun clearRomsFolder() = repository.clearRomsFolder()

    override suspend fun addRomsFolder(treeUri: String) = repository.addRomsFolder(Uri.parse(treeUri))

    override suspend fun removeRomsFolder(treeUri: String) = repository.removeRomsFolder(treeUri)

    override suspend fun setLibraryFolder(treeUri: String) = repository.setLibraryFolder(Uri.parse(treeUri))

    override suspend fun useLibraryFolder() = repository.useLibraryFolder()

    override suspend fun clearLibraryFolder() = repository.clearLibraryFolder()

    override suspend fun suggestedLibraryFolder(): String = repository.suggestedLibraryFolder().toString()

    override suspend fun suggestedRomsFolder(): String? = repository.suggestedRomsFolder()?.toString()

    override fun hasAccess(location: String): Boolean = repository.hasAccess(location)

    override val emulatorChoices: StateFlow<EmulatorChoices> = repository.emulatorChoices
        .stateIn(scope, SharingStarted.Eagerly, EmulatorChoices())

    override fun installedEmulators(systemId: String, fileName: String?): List<String> = repository.installedEmulators(systemId, fileName)

    override suspend fun setSystemEmulator(systemId: String, packageName: String?) = repository.setSystemEmulator(systemId, packageName)

    override suspend fun setGameEmulator(gameId: String, packageName: String?) = repository.setGameEmulator(gameId, packageName)

    override suspend fun setEmulatorChoices(choices: EmulatorChoices) = repository.setEmulatorChoices { choices }

    override suspend fun importEsDe(treeUri: String): EsDeImportResult = repository.importEsDe(Uri.parse(treeUri))

    override suspend fun suggestedEsDeFolder(): String? = repository.suggestedEsDeFolder()?.toString()
}

/**
 * Process-wide picker that forwards to the launcher of the current MainActivity. The pending callback
 * lives here so a result delivered to a recreated activity still reaches it.
 */
/** [PicturePicker] over the activity's OpenDocument launcher (any image type). */
class ActivityPicturePicker : dev.odinportal.lumen.home.shell.PicturePicker {
    private var launcher: ActivityResultLauncher<Array<String>>? = null
    private var pending: ((String) -> Unit)? = null

    fun attach(launcher: ActivityResultLauncher<Array<String>>) {
        this.launcher = launcher
    }

    fun detach(launcher: ActivityResultLauncher<Array<String>>) {
        if (this.launcher === launcher) this.launcher = null
    }

    fun onResult(uri: Uri?) {
        val callback = pending
        pending = null
        if (uri != null) callback?.invoke(uri.toString())
    }

    override fun pickPicture(onPicked: (String) -> Unit): Boolean {
        val current = launcher ?: return false
        pending = onPicked
        return try {
            current.launch(arrayOf("image/*"))
            true
        } catch (_: ActivityNotFoundException) {
            pending = null
            false
        }
    }
}

class ActivityFolderPicker : FolderPicker {
    private var launcher: ActivityResultLauncher<Uri?>? = null
    private var pending: ((String) -> Unit)? = null

    fun attach(launcher: ActivityResultLauncher<Uri?>) {
        this.launcher = launcher
    }

    fun detach(launcher: ActivityResultLauncher<Uri?>) {
        if (this.launcher === launcher) this.launcher = null
    }

    fun onResult(treeUri: Uri?) {
        val callback = pending
        pending = null
        if (treeUri != null) callback?.invoke(treeUri.toString())
    }

    override fun pickFolder(initialUri: String?, onPicked: (String) -> Unit): Boolean {
        val current = launcher ?: return false
        pending = onPicked
        return try {
            current.launch(initialUri?.let(Uri::parse))
            true
        } catch (_: ActivityNotFoundException) {
            pending = null
            false
        }
    }
}

/** [ArtworkKeys] over core's credential store; reads and writes (Keystore crypto, DataStore) run off the main thread. */
class SteamGridDbArtworkKeys(
    private val metadata: SteamMetadataRepository,
    scope: CoroutineScope,
    buildArtServer: String? = null,
) : ArtworkKeys {
    private val state = MutableStateFlow<CredentialState?>(null)
    override val steamGridDbKey: StateFlow<CredentialState?> = state
    private val server = MutableStateFlow<String?>(null)
    override val artServer: StateFlow<String?> = server
    override val artServerDefault: String? = ArtServer.normalize(buildArtServer)

    init {
        scope.launch(Dispatchers.IO) {
            state.value = metadata.steamGridDbKeyState()
            server.value = metadata.artServerUrl()
        }
    }

    override suspend fun setArtServer(url: String?) {
        server.value = withContext(Dispatchers.IO) {
            metadata.setArtServerUrl(url)
            metadata.artServerUrl()
        }
    }

    override suspend fun setSteamGridDbKey(key: String?) {
        state.value = withContext(Dispatchers.IO) {
            metadata.setSteamGridDbKey(key)
            metadata.steamGridDbKeyState()
        }
    }
}

/**
 * [MediaStorage] over the DataStore choices, core's art folder and Coil's disk cache.
 */
class AndroidMediaStorage(
    override val downloads: StateFlow<MediaDownloads?>,
    private val settings: DataStoreUiSettingsRepository,
    private val metadata: SteamMetadataRepository,
    private val imageLoader: () -> ImageLoader,
    scope: CoroutineScope,
) : MediaStorage {
    override suspend fun update(transform: (MediaDownloads) -> MediaDownloads) = settings.updateMediaDownloads(transform)

    override suspend fun usedBytes(): Long = withContext(Dispatchers.IO) {
        metadata.artBytesOnDisk() + (imageLoader().diskCache?.size ?: 0L)
    }

    override suspend fun clear() {
        metadata.clearArt()
        withContext(Dispatchers.IO) {
            val loader = imageLoader()
            loader.diskCache?.clear()
            loader.memoryCache?.clear()
        }
    }
}

class AndroidGameProcesses(
    private val context: Context,
    private val privileged: dev.odinportal.lumen.privileged.PrivilegedGateway? = null,
) : GameProcesses {
    private val usageAccess = UsageAccess.create(context)

    /** Through Shizuku (ADR-0019 amendment); anything but a reading (no backend, refused, failed) tells nothing. */
    override suspend fun runState(packageName: String): dev.odinportal.lumen.privileged.PackageRunState? =
        (privileged?.readRunState(packageName) as? dev.odinportal.lumen.privileged.RunStateResult.Seen)?.state

    override suspend fun taskId(packageName: String): Int? = privileged?.taskIdOf(packageName)

    override suspend fun gameNativeContainer(): String? = privileged?.gameNativeContainer()

    override fun now(): Long = System.currentTimeMillis()

    override fun isRunning(packageName: String, launchedAtMillis: Long): Boolean? =
        GameAlive.decide(forceStopped = isForceStopped(packageName)) { usageAccess.isStillOpen(packageName, launchedAtMillis, now()) }

    /** Android's stopped state: set by a force stop (Settings, Close game, recents' app info) until the app starts again. */
    private fun isForceStopped(packageName: String): Boolean? = try {
        context.packageManager.getApplicationInfo(packageName, 0).flags and android.content.pm.ApplicationInfo.FLAG_STOPPED != 0
    } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
        // not visible to Lumen (or uninstalled): no evidence either way
        null
    }

    override fun close(packageName: String): Boolean {
        val activityManager = context.getSystemService(android.app.ActivityManager::class.java) ?: return false
        activityManager.killBackgroundProcesses(packageName)
        return true
    }
}

/** How [GameProcesses.isRunning] weighs what Android says, strongest first. */
object GameAlive {
    /** A force-stopped package has no process; otherwise the usage events decide ([usage]: false, true or unknown). */
    fun decide(forceStopped: Boolean?, usage: () -> Boolean?): Boolean? =
        if (forceStopped == true) false else usage()
}
