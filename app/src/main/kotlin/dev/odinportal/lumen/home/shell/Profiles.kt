package dev.odinportal.lumen.home.shell

import dev.odinportal.lumen.core.diagnostics.LumenLog
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.odinportal.lumen.core.settings.HomeBackground
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * One person on this device: a name, their favourites and the home view they like. Play time stays the device's.
 */
data class Profile(
    val id: String,
    val name: String,
    val favourites: Set<String>,
    val homeMode: HomeMode,
    /** Selene's per-profile Look: the home shows game art, or the background only. */
    val homeBackground: HomeBackground = HomeBackground.GAME_ART,
    /** Their picture: `avatars/<file>` (built in) or a kept copy's path; null shows their initial. */
    val avatar: String? = null,
    /** Their own collections (kept here while someone else is signed in; the signed-in player's are live). */
    val collections: List<GameCollection> = emptyList(),
    /** A kids' profile's allowed games, daily play time and when it was signed in; null for everyone else. */
    val kids: KidsSettings? = null,
)

/** The profiles and who is signed in. */
data class ProfileBook(val profiles: List<Profile>, val activeId: String?, val askAtStart: Boolean = true) {
    val active: Profile? get() = profiles.firstOrNull { it.id == activeId }

    fun toJson(): String = JSONObject()
        .put("active", activeId ?: JSONObject.NULL)
        .put("askAtStart", askAtStart)
        .put("profiles", JSONArray(profiles.map { p ->
            JSONObject()
                .put("id", p.id)
                .put("name", p.name)
                .put("home", p.homeMode.storageId)
                .put("homeBackground", p.homeBackground.name)
                .put("avatar", p.avatar.orEmpty())
                .put("favourites", JSONArray(p.favourites.sorted()))
                .put("collections", GameCollection.toJson(p.collections))
                .apply { p.kids?.let { put("kids", it.toJson()) } }
        }))
        .toString()

    companion object {
        val EMPTY = ProfileBook(emptyList(), null)

        fun fromJson(text: String): ProfileBook {
            val root = JSONObject(text)
            val array = root.optJSONArray("profiles") ?: JSONArray()
            val profiles = (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val favourites = o.optJSONArray("favourites")
                Profile(
                    id = o.optString("id").ifEmpty { return@mapNotNull null },
                    name = o.optString("name").ifEmpty { "Player" },
                    favourites = if (favourites == null) emptySet() else (0 until favourites.length()).map { favourites.optString(it) }.filter { it.isNotEmpty() }.toSet(),
                    homeMode = HomeMode.fromStorage(o.optString("home")) ?: HomeMode.SPOTLIGHT,
                    homeBackground = HomeBackground.entries.firstOrNull { it.name == o.optString("homeBackground") } ?: HomeBackground.GAME_ART,
                    avatar = o.optString("avatar").takeIf { it.isNotEmpty() }?.let(::currentBuiltInAvatar),
                    collections = GameCollection.fromJson(o.optJSONArray("collections")),
                    kids = o.optJSONObject("kids")?.let(KidsSettings::fromJson),
                )
            }
            val active = if (root.isNull("active")) null else root.optString("active").takeIf { id -> profiles.any { it.id == id } }
            return ProfileBook(profiles, active, root.optBoolean("askAtStart", true))
        }

        fun newId(): String = UUID.randomUUID().toString()

        /**
         * A built-in avatar path as it is named now: the animated ones shipped as GIFs until 2026-12 and are animated WebP
         * since (same picture and timing, half the size), so a profile or backup saved before keeps its picture.
         */
        internal fun currentBuiltInAvatar(path: String): String =
            if (path.startsWith("avatars/") && path.endsWith(".gif", ignoreCase = true)) path.dropLast(4) + ".webp" else path
    }
}

/** Where the profiles are kept. */
interface ProfileStore {
    fun read(): ProfileBook
    fun write(book: ProfileBook)
}

/** Profiles kept in memory only (tests, and builds without storage). */
class MemoryProfileStore : ProfileStore {
    private var book = ProfileBook.EMPTY
    override fun read(): ProfileBook = book
    override fun write(book: ProfileBook) {
        this.book = book
    }
}

class SharedPrefsProfileStore(context: Context) : ProfileStore {
    private val prefs = context.getSharedPreferences("lumen_profiles", Context.MODE_PRIVATE)

    override fun read(): ProfileBook = prefs.getString(KEY, null)?.let {
        try {
            ProfileBook.fromJson(it)
        } catch (e: org.json.JSONException) {
            LumenLog.w("LumenProfiles", "Profiles unreadable, starting fresh", e.message)
            ProfileBook.EMPTY
        }
    } ?: ProfileBook.EMPTY

    override fun write(book: ProfileBook) {
        prefs.edit().putString(KEY, book.toJson()).apply()
    }

    companion object {
        private const val KEY = "book"
    }
}

/**
 * Switching saves the signed-in person's favourites and home view and puts the next person's in place. With no profiles
 * Lumen works as before; the first one is the device's current setup.
 */
@androidx.compose.runtime.Stable
class ProfileManager(
    private val deps: ShellDependencies,
    /** The signed-in player's collections as they are now (kept in their profile when someone else signs in). */
    private val collections: () -> List<GameCollection> = { emptyList() },
    private val apply: suspend (Profile) -> Unit,
) {
    var book by mutableStateOf(deps.profileStore.read())
        private set

    val active: Profile? get() = book.active

    /** The signed-in person's kids' profile settings, or null when they aren't a kids' profile. */
    val activeKids: KidsSettings? get() = book.active?.kids

    /** The games the signed-in person sees ([KidsRules.visible]). */
    fun visibleGames(games: List<dev.odinportal.lumen.core.library.GameEntry>): List<dev.odinportal.lumen.core.library.GameEntry> =
        KidsRules.visible(games, activeKids)

    /**
     * Makes [id] a kids' profile with [kids] (null: an ordinary profile again). The signed-in person becoming one starts
     * counting their play time now; played sessions themselves are never changed.
     */
    fun setKids(id: String, kids: KidsSettings?) {
        val now = deps.processes.now()
        save(book.copy(profiles = book.profiles.map { p ->
            if (p.id != id) return@map p
            val next = when {
                kids == null -> null
                p.id == book.activeId -> kids.signIn(now)
                else -> kids
            }
            p.copy(kids = next)
        }))
    }

    /**
     * Someone new being set up (Selene's ProfileSteps): kept here through the name, avatar and look steps and created
     * only at the last one ([createFromDraft]); B out of the name step drops it ([dropDraft]).
     */
    var draft by mutableStateOf<Profile?>(null)
        private set

    /** A saved profile, or the one being set up ([DRAFT_ID]). */
    fun profile(id: String?): Profile? = if (id == DRAFT_ID) draft else book.profiles.firstOrNull { it.id == id }

    /** Starts (or renames) the new person being set up; nothing is saved yet. */
    fun startDraft(name: String) {
        val named = name.trim().ifEmpty { "Player ${maxOf(1, book.profiles.size) + 1}" }
        draft = draft?.copy(name = named) ?: Profile(DRAFT_ID, named, emptySet(), deps.preferences.homeMode.value)
    }

    fun dropDraft() {
        draft = null
    }

    /**
     * The new person is saved and signed in.
     */
    suspend fun createFromDraft() {
        val pending = draft ?: return
        draft = null
        if (book.profiles.isEmpty()) {
            val first = snapshot(Profile(ProfileBook.newId(), "Player 1", emptySet(), HomeMode.SPOTLIGHT))
            save(ProfileBook(listOf(first), first.id, book.askAtStart))
        }
        val profile = pending.copy(id = ProfileBook.newId(), homeBackground = deps.uiSettings.value.homeBackground)
        save(book.copy(profiles = book.profiles + profile))
        switchTo(profile.id)
    }

    /** Who's playing? at start: when more than one person uses this device and asking is on. */
    val askAtStart: Boolean get() = book.profiles.size > 1 && book.askAtStart

    /** The current setup as a profile. */
    private fun snapshot(base: Profile): Profile = base.copy(
        homeBackground = deps.uiSettings.value.homeBackground,
        favourites = deps.library.games.value.filter { it.isFavourite }.map { it.id }.toSet(),
        homeMode = deps.preferences.homeMode.value,
        collections = collections(),
    )

    private fun save(next: ProfileBook) {
        book = next
        deps.profileStore.write(next)
    }

    /** With no profiles yet, the setup as it is becomes the first one ("Player 1"), signed in. */
    fun ensureFirst() {
        if (book.profiles.isNotEmpty()) return
        val first = snapshot(Profile(ProfileBook.newId(), "Player 1", emptySet(), HomeMode.SPOTLIGHT))
        save(ProfileBook(listOf(first), first.id, book.askAtStart))
    }

    /** Signs [id] in: the signed-in person's setup is kept, the next person's put in place. */
    suspend fun switchTo(id: String) {
        val target = book.profiles.firstOrNull { it.id == id } ?: return
        val current = book.active
        val at = deps.processes.now()
        val keepFrom = PlayTime.keepFrom(at, java.time.ZoneId.systemDefault())
        val kept = book.profiles.map {
            if (current != null && it.id == current.id) {
                snapshot(it)
            } else {
                it
            }
        }.map {
            // a kids' profile's play time counts the sessions started while it is signed in
            when {
                it.kids == null || current?.id == id -> it
                it.id == current?.id -> it.copy(kids = it.kids.signOut(at, keepFrom))
                it.id == id -> it.copy(kids = it.kids.signIn(at))
                else -> it
            }
        }
        save(book.copy(profiles = kept, activeId = id))
        if (current?.id != id) apply(target)
    }

    /** A new person (Selene's Add); they sign in at once, starting from no favourites. */
    suspend fun add(name: String) {
        ensureFirst()
        val profile = Profile(ProfileBook.newId(), name.trim().ifEmpty { "Player ${book.profiles.size + 1}" }, emptySet(), deps.preferences.homeMode.value)
        save(book.copy(profiles = book.profiles + profile))
        switchTo(profile.id)
    }

    /** A new name. */
    fun rename(id: String, name: String) {
        val profile = book.profiles.firstOrNull { it.id == id } ?: return
        val renamed = profile.copy(name = name.trim().ifEmpty { profile.name })
        save(book.copy(profiles = book.profiles.map { if (it.id == id) renamed else it }))
    }

    /** Their picture (Selene's avatar step). */
    fun setAvatar(id: String, avatar: String?) {
        if (id == DRAFT_ID) {
            draft = draft?.copy(avatar = avatar)
            return
        }
        save(book.copy(profiles = book.profiles.map { if (it.id == id) it.copy(avatar = avatar) else it }))
    }

    /** Whether any profile shows [avatar] (an added picture stays while someone uses it). */
    fun usesAvatar(avatar: String): Boolean = book.profiles.any { it.avatar == avatar }

    /** Removes a person; removing the signed-in one signs the first other person in. */
    suspend fun remove(id: String) {
        val rest = book.profiles.filter { it.id != id }
        if (id == book.activeId && rest.isNotEmpty()) {
            switchTo(rest.first().id)
        }
        save(book.copy(profiles = rest, activeId = if (rest.isEmpty()) null else book.activeId?.takeIf { it != id } ?: rest.first().id))
    }

    fun setAskAtStart(ask: Boolean) = save(book.copy(askAtStart = ask))

    companion object {
        /** The id the profile steps use for someone not created yet. */
        const val DRAFT_ID = "draft"
    }
}
