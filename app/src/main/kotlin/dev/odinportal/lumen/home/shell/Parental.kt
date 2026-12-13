package dev.odinportal.lumen.home.shell

import android.content.Context
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.session.PlaySession
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** A kids' profile's daily play time; [OFF] has no limit. */
enum class PlayLimit(val millis: Long?, val label: String) {
    OFF(null, "Off"),
    MIN_30(30 * 60_000L, "30 min"),
    H_1(60 * 60_000L, "1 h"),
    H_1_30(90 * 60_000L, "1.5 h"),
    H_2(120 * 60_000L, "2 h"),
    H_3(180 * 60_000L, "3 h"),
}

/** A stretch a kids' profile was signed in: from [from] to [to] (null while it still is). */
data class SignedInSpan(val from: Long, val to: Long?) {
    fun covers(at: Long): Boolean = at >= from && (to == null || at < to)
}

/**
 * A kids' profile: only [allowedGames] show, the daily [limit] stops new launches once reached, and the Store, News,
 * Settings and account screens are out of reach. [signedIn] is when the profile was in use, so the play sessions started
 * then (Lumen's sessions are the device's) count towards its limit.
 */
data class KidsSettings(
    val allowedGames: Set<String> = emptySet(),
    val limit: PlayLimit = PlayLimit.OFF,
    val signedIn: List<SignedInSpan> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("allowed", JSONArray(allowedGames.sorted()))
        .put("limit", limit.name)
        .put("signedIn", JSONArray(signedIn.map { JSONObject().put("from", it.from).put("to", it.to ?: JSONObject.NULL) }))

    /** Whether [gameId] is allowed; allowing a Steam game allows both its copies (GameNative's and DroidDeck's). */
    fun allows(gameId: String): Boolean = gameId in allowedGames || allowedGames.any { GameCollection.sameGame(it, gameId) }

    /** [gameId] allowed or not, every copy of a Steam game together. */
    fun allowing(gameId: String, allowed: Boolean): KidsSettings =
        copy(allowedGames = allowedGames.filterNot { GameCollection.sameGame(it, gameId) }.toSet() + if (allowed) setOf(gameId) else emptySet())

    /** Signed in from [at] (a span already open stays as it is). */
    fun signIn(at: Long): KidsSettings = if (signedIn.any { it.to == null }) this else copy(signedIn = signedIn + SignedInSpan(at, null))

    /** Signed out at [at]; spans that ended before [keepFrom] are dropped (only today's and yesterday's matter). */
    fun signOut(at: Long, keepFrom: Long): KidsSettings =
        copy(signedIn = signedIn.map { if (it.to == null) it.copy(to = at) else it }.filter { (it.to ?: Long.MAX_VALUE) >= keepFrom })

    companion object {
        fun fromJson(o: JSONObject): KidsSettings {
            val allowed = o.optJSONArray("allowed") ?: JSONArray()
            val spans = o.optJSONArray("signedIn") ?: JSONArray()
            return KidsSettings(
                allowedGames = (0 until allowed.length()).map { allowed.optString(it) }.filter { it.isNotEmpty() }.toSet(),
                limit = PlayLimit.entries.firstOrNull { it.name == o.optString("limit") } ?: PlayLimit.OFF,
                signedIn = (0 until spans.length()).mapNotNull { i ->
                    val span = spans.optJSONObject(i) ?: return@mapNotNull null
                    SignedInSpan(span.optLong("from"), if (span.isNull("to")) null else span.optLong("to"))
                },
            )
        }
    }
}

/** What a kids' profile may see and open. */
object KidsRules {
    /** The games a kids' profile sees: the allowed ones only. Everyone else sees them all. */
    fun visible(games: List<GameEntry>, kids: KidsSettings?): List<GameEntry> =
        if (kids == null) games else games.filter { kids.allows(it.id) }

    /**
     * Whether a kids' profile may open [destination]: its games, Search, the play figures and captures, Who's playing?
     * (leaving needs the PIN) and Settings (which shows only the way out). Not the Store, News, account screens, the
     * apps, game options or any setup screen.
     */
    fun allows(destination: Destination, kids: KidsSettings?): Boolean {
        if (kids == null) return true
        return when (destination) {
            Destination.Home, Destination.Search, Destination.Activity, Destination.Captures, Destination.Surprise,
            Destination.Settings, Destination.AchievementsHub, is Destination.Who, is Destination.CaptureView,
            // only ever opened past the parent's PIN
            is Destination.KidsProfile,
            -> true
            is Destination.Details -> kids.allows(destination.gameId)
            is Destination.Viewer -> kids.allows(destination.gameId)
            is Destination.Achievements -> kids.allows(destination.gameId)
            is Destination.NotInstalled -> kids.allows(destination.gameId)
            else -> false
        }
    }
}

/** A kids' profile's play time today, from Lumen's play sessions. */
object PlayTime {
    /**
     * The time played today (since local midnight in [zone]) in the sessions started while the profile was signed in
     * ([spans]). A session that began before midnight counts only from midnight; an open one runs until [now].
     */
    fun playedToday(sessions: List<PlaySession>, spans: List<SignedInSpan>, now: Long, zone: ZoneId): Long {
        val midnight = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        return sessions.filter { session -> spans.any { it.covers(session.startedAt) } }.sumOf { session ->
            val from = maxOf(session.startedAt, midnight)
            val to = minOf(session.endedAt, now)
            (to - from).coerceAtLeast(0L)
        }
    }

    /** Local midnight before yesterday's: spans that ended before it no longer count for anything. */
    fun keepFrom(now: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(now).atZone(zone).toLocalDate().minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    /** Whether [limit] is used up by [playedMillis]. */
    fun reached(limit: PlayLimit, playedMillis: Long): Boolean = limit.millis?.let { playedMillis >= it } ?: false
}

/**
 * The parent's 4-digit PIN, kept only as a salted PBKDF2-HMAC-SHA256 hash (`v1:<salt>:<hash>`, hex). A 4-digit PIN can be
 * guessed from its hash with enough tries, so the hash stays in Lumen's private storage and in the user's own backup files,
 * never the PIN itself.
 */
object ParentalPin {
    const val LENGTH = 4
    private const val ITERATIONS = 12_000
    private const val SALT_BYTES = 16
    private const val KEY_BITS = 256

    fun isValid(pin: String): Boolean = pin.length == LENGTH && pin.all { it in '0'..'9' }

    /** [pin] hashed with a fresh random salt. */
    fun hash(pin: String, random: SecureRandom = SecureRandom()): String {
        require(isValid(pin)) { "A PIN is $LENGTH digits" }
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        return "v1:${salt.hex()}:${derive(pin, salt).hex()}"
    }

    /** Whether [pin] is the one [stored] was made from. */
    fun verify(pin: String, stored: String?): Boolean {
        if (stored == null || !isValid(pin)) return false
        val parts = stored.split(':')
        if (parts.size != 3 || parts[0] != "v1") return false
        val salt = parts[1].unhex() ?: return false
        val expected = parts[2].unhex() ?: return false
        return MessageDigest.isEqual(derive(pin, salt), expected)
    }

    /** Whether [stored] looks like a hash this makes (a restored backup's, before it is kept). */
    fun isHash(stored: String?): Boolean {
        val parts = stored?.split(':') ?: return false
        return parts.size == 3 && parts[0] == "v1" && parts[1].unhex()?.size == SALT_BYTES && parts[2].unhex()?.size == KEY_BITS / 8
    }

    private fun derive(pin: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, KEY_BITS)).encoded

    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }

    private fun String.unhex(): ByteArray? {
        if (length % 2 != 0 || any { it !in '0'..'9' && it !in 'a'..'f' }) return null
        return ByteArray(length / 2) { i -> substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }
}

/** Where the PIN's hash is kept. */
interface PinStore {
    fun read(): String?
    fun write(hash: String?)
}

class MemoryPinStore(private var hash: String? = null) : PinStore {
    override fun read(): String? = hash
    override fun write(hash: String?) {
        this.hash = hash
    }
}

class SharedPrefsPinStore(context: Context) : PinStore {
    private val prefs = context.getSharedPreferences("lumen_parental", Context.MODE_PRIVATE)
    override fun read(): String? = prefs.getString(KEY, null)
    override fun write(hash: String?) {
        prefs.edit().apply { if (hash == null) remove(KEY) else putString(KEY, hash) }.apply()
    }

    private companion object {
        const val KEY = "pin_hash"
    }
}
