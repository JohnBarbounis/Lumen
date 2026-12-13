package dev.odinportal.lumen.home.shell

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList

sealed interface Destination {
    data object Home : Destination
    data class Details(val gameId: String) : Destination

    /** Full-screen screenshots of a game. */
    data class Viewer(val gameId: String, val index: Int) : Destination
    data object Settings : Destination

    /** One installed app's actions, opened from Apps. */
    data class AppOptions(val packageName: String, val label: String) : Destination

    /** Entering the optional SteamGridDB key, from Settings > Artwork. */
    data object SteamGridDbKey : Destination

    /** Entering the player's own Steam Web API key, from Settings > Games under the Steam account. */
    data object SteamWebApiKey : Destination

    /** Entering the artwork server (SteamGridDB proxy) address, from Settings > Look > Art. */
    data object ArtworkServer : Destination

    /** The RetroAchievements username and Web API key, from Settings > Games. */
    data object RetroAchievementsSignIn : Destination

    /** The Steam QR sign-in, from Settings > Library or the GameNative tab. */
    data object SteamSignIn : Destination

    /** The Steam QR sign-in for the signed-in profile only; the others keep the shared account (#22). */
    data object SteamProfileSignIn : Destination

    /** PC streaming (Settings > Game sources): the Sunshine or Apollo host, its sync and adding Steam games to it. */
    data object PcStreaming : Destination

    /** Setting up a PC host: its web page's login, and the address when [address] is null (entered by hand). */
    data class PcStreamingLogin(val address: String?, val name: String?) : Destination

    /** Game sources > RomM: the server's address and login. */
    data object RomMLogin : Destination

    /** An owned Steam game GameNative hasn't installed: offers to open GameNative. */
    data class NotInstalled(val gameId: String) : Destination

    /** A game's options (Selene's Game options), Y on a game on the home. */
    /** [playWith]: opens on Play with (a failed launch's way out); Back still lands on the options. */
    /** [playOn]: opens on Play on, the list of the places a game in several sources can start from. */
    data class GameOptions(val gameId: String, val playWith: Boolean = false, val playOn: Boolean = false) : Destination
    data object Capabilities : Destination
    data object HiddenGames : Destination
    data object TabOrder : Destination
    data object CustomEmulators : Destination
    data object About : Destination
    data object Onboarding : Destination

    /** Selene's Activity (the Activity card on Spotlight). */
    data object Activity : Destination

    /** Selene's Captures: the screenshots and screen recordings (its card on Spotlight). */
    data object Captures : Destination

    /** One capture full screen, from a game's page (Selene's CapturesScreen(path)): B goes back to the page. */
    data class CaptureView(val uri: String) : Destination

    /** Every Steam game's achievements together (Selene's AchievementsHub; opened from the profile menu). */
    data object AchievementsHub : Destination

    /** Selene's News: the headlines from the followed feeds (its card on Spotlight). */
    data object News : Destination

    /** The feeds News follows (Y in News). */
    data object NewsFeeds : Destination

    /** Selene's Store: free games, sales and new releases (its card on Spotlight). */
    data object Store : Destination

    /** One game from the Store, by its store and id. */
    data class StoreGame(val store: String, val id: String) : Destination

    /** The store apps on this device (Y in the Store). */
    data object StoreApps : Destination

    /** The currency the Store's prices are in (X in the Store). */
    data object StoreCurrency : Destination

    /** Who's playing? (Selene's WhoScreen): the profiles, Add, and editing or removing one. */
    data class Who(val atStart: Boolean = false) : Destination

    /** A profile's name and theme; null [profileId] adds a new one. */
    data class ProfileEdit(val profileId: String?) : Destination

    /** A profile's kids' settings: allowed games, daily play time and the parent's PIN (behind the PIN once set). */
    data class KidsProfile(val profileId: String) : Destination

    /** A profile's avatar step (after its name). */
    data class AvatarPicker(val profileId: String) : Destination

    /** A newer Lumen and one press to install it (Selene's UpdateScreen). */
    data object Update : Destination

    /** Selene's Surprise me (its card on Spotlight). */
    data object Surprise : Destination

    /** Find a game (Selene's search), View held on the home. */
    data object Search : Destination

    /** Every app on the device, from the menu's Apps. */
    data object Apps : Destination

    /** A Steam game's achievements (Selene's trophy list), from its Game options. */
    data class Achievements(val gameId: String) : Destination

    /** Selene's setup check again, from Settings > System. */
    data object SetupCheck : Destination

    /** Folder access, GameNative, DroidDeck and ROMs set up in one place, from Settings > Games, Setup check and empty tabs. */
    data object GameSources : Destination

    /** The player's own collections, renamed and removed (Settings > Games > Collections). */
    data object Collections : Destination

    /** The player's own platforms, made, renamed and removed (Settings > Games > Platforms). */
    data object Platforms : Destination

    /**
     * A collection's name on the system keyboard: a new one ([collectionId] null, holding [gameId] if given, from a game's
     * options), or a new name for one.
     */
    /** A collection's name, or with [platform] a platform's ([ShellController.platforms]). */
    data class CollectionName(val collectionId: String? = null, val gameId: String? = null, val platform: Boolean = false) : Destination

    /** A game's own name on the system keyboard (Game options > Rename). */
    data class GameName(val gameId: String) : Destination

    /** SteamGridDB's pictures of [kind] for a game, to choose one from (Game options > Artwork). */
    data class ArtworkPicker(val gameId: String, val kind: dev.odinportal.lumen.core.metadata.ArtKind) : Destination
}

@Stable
class BackStackEntry internal constructor(val id: Long, val destination: Destination) {
    /** Key of the last focused element on this destination; restored when the entry is shown again. */
    var focusKey: String? = null

    /**
     * False while another destination is on top of this one. A screen sliding out still recomposes (a layout changed in
     * Settings): focus Android moves around in it then is not the player's and must not replace [focusKey].
     */
    var onTop: Boolean = true
        internal set
}

@Stable
class ShellNavigator(root: Destination = Destination.Home) {
    private var nextId = 0L
    private val stack: SnapshotStateList<BackStackEntry> = mutableStateListOf(newEntry(root))

    val backStack: List<BackStackEntry> get() = stack
    val current: BackStackEntry get() = stack.last()
    val depth: Int get() = stack.size

    fun navigate(destination: Destination) {
        if (current.destination == destination) return
        val existing = stack.indexOfLast { it.destination == destination }
        if (existing >= 0) {
            popTo(existing)
            return
        }
        current.onTop = false
        stack.add(newEntry(destination))
    }

    /** Shows [destination] in place of the current screen (B then goes where the current one would have). */
    fun replace(destination: Destination) {
        if (current.destination == destination) return
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
        navigate(destination)
    }

    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        current.onTop = true
        return true
    }

    fun popToRoot() {
        popTo(0)
    }

    fun rememberFocus(entry: BackStackEntry, key: String) {
        entry.focusKey = key
    }

    private fun popTo(index: Int) {
        while (stack.lastIndex > index) stack.removeAt(stack.lastIndex)
        current.onTop = true
    }

    private fun newEntry(destination: Destination) = BackStackEntry(nextId++, destination)
}
