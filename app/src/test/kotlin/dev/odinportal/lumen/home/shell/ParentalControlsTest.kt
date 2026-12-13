package dev.odinportal.lumen.home.shell

import dev.odinportal.lumen.core.session.PlaySession
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.display.RefreshPolicy
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Kids' profiles: allowed games, the daily play time across midnight, the parent's PIN and its pad. */
@RunWith(RobolectricTestRunner::class)
class ParentalControlsTest {
    private val zone: ZoneId = ZoneOffset.ofHours(1)
    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(2026, 12, day, hour, minute).atZone(zone).toInstant().toEpochMilli()
    private fun minutes(n: Long) = n * 60_000L

    // --- allowed games

    @Test
    fun aKidsProfileSeesOnlyItsAllowedGames() {
        val games = (1..4).map { fakeGame(it) }
        assertEquals(games, KidsRules.visible(games, null))
        assertEquals(listOf("g2", "g4"), KidsRules.visible(games, KidsSettings(allowedGames = setOf("g2", "g4", "gone"))).map { it.id })
        assertTrue(KidsRules.visible(games, KidsSettings()).isEmpty())
    }

    /** QA 2026-12-05: Allowed games listed "Aimlabs · DroidDeck" and "Aimlabs · GameNative". */
    @Test
    fun aSteamGameIsAllowedOnceForBothItsCopies() {
        val gn = fakeGame(1, dev.odinportal.lumen.core.library.GameSource.GAMENATIVE).copy(id = "gamenative:STEAM:714010", title = "Aimlabs")
        val dd = fakeGame(2, dev.odinportal.lumen.core.library.GameSource.DROIDDECK).copy(id = "droiddeck:STEAM:714010", title = "Aimlabs")
        val other = fakeGame(3)
        val choices = dev.odinportal.lumen.home.screens.kidsGameChoices(listOf(dd, other, gn))
        assertEquals(listOf("Aimlabs", "Game 3"), choices.map { it.title })

        // allowing the one row allows both copies; a profile that allowed DroidDeck's copy before shows it allowed
        val kids = KidsSettings().allowing(choices.first().id, true)
        assertEquals(listOf(dd.id, gn.id), KidsRules.visible(listOf(dd, other, gn), kids).map { it.id })
        assertTrue(KidsRules.allows(Destination.Details(dd.id), kids))
        val before = KidsSettings(allowedGames = setOf(dd.id))
        assertTrue(before.allows(gn.id))
        // and turning it off takes both away
        assertTrue(before.allowing(gn.id, false).allowedGames.isEmpty())
    }

    @Test
    fun aKidsProfileReachesOnlyItsGamesSearchAndTheWayOut() {
        val kids = KidsSettings(allowedGames = setOf("g1"))
        listOf(Destination.Home, Destination.Search, Destination.Settings, Destination.Who(), Destination.Details("g1")).forEach {
            assertTrue("$it", KidsRules.allows(it, kids))
        }
        listOf(
            Destination.Store, Destination.StoreGame("steam", "1"), Destination.News, Destination.NewsFeeds, Destination.SteamSignIn,
            Destination.Apps, Destination.GameOptions("g1"), Destination.Details("g2"), Destination.ProfileEdit("p"),
            Destination.GameSources, Destination.HiddenGames, Destination.Onboarding,
        ).forEach { assertFalse("$it", KidsRules.allows(it, kids)) }
        // everyone else everywhere
        assertTrue(KidsRules.allows(Destination.Store, null))
    }

    // --- play time

    @Test
    fun playTimeCountsOnlyTodaySinceLocalMidnight() {
        val spans = listOf(SignedInSpan(at(4, 20), null))
        val now = at(5, 10)
        val sessions = listOf(
            // yesterday evening: not today
            PlaySession("g1", at(4, 21), at(4, 22)),
            // across midnight: only the 45 minutes after it
            PlaySession("g1", at(4, 23, 30), at(5, 0, 45)),
            // this morning
            PlaySession("g2", at(5, 8), at(5, 8, 20)),
        )
        assertEquals(minutes(65), PlayTime.playedToday(sessions, spans, now, zone))
        // the next day starts from nothing
        assertEquals(0L, PlayTime.playedToday(sessions, spans, at(6, 0, 1), zone))
    }

    @Test
    fun anOpenSessionCountsUntilNowAndOtherProfilesSessionsDont() {
        val spans = listOf(SignedInSpan(at(5, 9), at(5, 11)), SignedInSpan(at(5, 15), null))
        val now = at(5, 16)
        val sessions = listOf(
            PlaySession("g1", at(5, 9, 30), at(5, 10)),
            // played by someone else between the kid's spans
            PlaySession("g1", at(5, 12), at(5, 14)),
            // open: runs until now
            PlaySession("g2", at(5, 15, 30), now),
        )
        assertEquals(minutes(60), PlayTime.playedToday(sessions, spans, now, zone))
    }

    @Test
    fun theLimitIsReachedAtItsLength() {
        assertFalse(PlayTime.reached(PlayLimit.OFF, minutes(10_000)))
        assertFalse(PlayTime.reached(PlayLimit.MIN_30, minutes(29)))
        assertTrue(PlayTime.reached(PlayLimit.MIN_30, minutes(30)))
        assertTrue(PlayTime.reached(PlayLimit.H_1_30, minutes(91)))
        assertEquals(listOf("Off", "30 min", "1 h", "1.5 h", "2 h", "3 h"), PlayLimit.entries.map { it.label })
    }

    @Test
    fun signingOutClosesTheSpanAndForgetsOnlyOldOnes() {
        val kids = KidsSettings().signIn(at(3, 9)).signOut(at(3, 10), keepFrom = 0).signIn(at(5, 9))
        assertEquals(2, kids.signedIn.size)
        assertEquals(kids, kids.signIn(at(5, 10)))
        val out = kids.signOut(at(5, 11), keepFrom = PlayTime.keepFrom(at(5, 11), zone))
        assertEquals(listOf(SignedInSpan(at(5, 9), at(5, 11))), out.signedIn)
    }

    @Test
    fun kidsSettingsKeepThroughTheProfileFile() {
        val kids = KidsSettings(setOf("g1", "g3"), PlayLimit.H_2, listOf(SignedInSpan(1L, 2L), SignedInSpan(3L, null)))
        val book = ProfileBook(
            listOf(Profile("a", "Ann", emptySet(), HomeMode.SPOTLIGHT), Profile("b", "Bo", emptySet(), HomeMode.SPOTLIGHT, kids = kids)),
            "b",
        )
        val read = ProfileBook.fromJson(book.toJson())
        assertEquals(book, read)
        assertNull(read.profiles[0].kids)
        // a profile file from before kids' profiles reads as it was
        assertNull(ProfileBook.fromJson("""{"active":"a","profiles":[{"id":"a","name":"Ann"}]}""").profiles.single().kids)
    }

    // --- PIN

    @Test
    fun thePinIsKeptOnlyAsASaltedHash() {
        val stored = ParentalPin.hash("4821")
        // the stored form is random hex, which can contain "4821" by chance: the PIN is never a part of its own
        assertFalse(stored.split(":").any { it == "4821" })
        assertTrue(ParentalPin.isHash(stored))
        assertTrue(ParentalPin.verify("4821", stored))
        assertFalse(ParentalPin.verify("4820", stored))
        assertFalse(ParentalPin.verify("482", stored))
        assertFalse(ParentalPin.verify("4821", null))
        assertFalse(ParentalPin.verify("4821", "v1:zz:zz"))
        // a fresh salt each time
        assertNotEquals(stored, ParentalPin.hash("4821"))
        assertFalse(ParentalPin.isValid("12a4"))
        assertFalse(ParentalPin.isHash("1234"))
    }

    @Test
    fun aBackupKeepsThePinHashAndARestoreNeverReplacesOne() {
        val backup = SettingsBackup(
            swapConfirmBack = false, homeMode = HomeMode.SPOTLIGHT, interfaceSounds = true, soundVolume = 80,
            gameSongs = true, musicVolume = 50, spotlightOrder = SpotlightOrder.LAST_PLAYED,
            batterySaver = BatterySaver.WHEN_LOW, refreshPolicy = RefreshPolicy.DYNAMIC, ui = UiSettings(), downloads = MediaDownloads(),
            favourites = emptySet(), hidden = emptySet(),
        )
        val hash = ParentalPin.hash("1357")
        val json = backup.copy(parentalPin = hash).toJson()
        // the hash itself is random hex and can contain "1357" by chance: look everywhere else
        assertFalse(json.replace(hash, "").contains("1357"))
        assertTrue(json.contains("\"pinSet\": true"))
        assertEquals(hash, SettingsBackup.fromJson(json, backup).parentalPin)
        assertTrue(backup.toJson().contains("\"pinSet\": false"))
        // something that isn't a hash is ignored
        assertNull(SettingsBackup.fromJson("""{"lumenBackup":1,"parental":{"pinSet":true,"pinHash":"1357"}}""", backup).parentalPin)
    }

    // --- the pad

    private fun PinPad.enter(pin: String, now: Long = 0L): PinOutcome {
        var last = PinOutcome.NONE
        pin.forEach { digit -> last = tap(PinPad.KEYS.indexOf(digit.toString()), now) }
        return last
    }

    @Test
    fun choosingAPinAsksTwiceAndStartsAgainWhenTheyDiffer() {
        var created: String? = null
        val pad = PinPad("Parental PIN", PinPad.Mode.CREATE, PinTries(), onCreated = { created = it })
        assertEquals(PinOutcome.TYPED, pad.enter("1234"))
        assertEquals("Enter it again", pad.prompt)
        assertEquals(PinOutcome.WRONG, pad.enter("1235"))
        assertEquals("Choose a 4-digit PIN", pad.prompt)
        pad.enter("2468")
        assertEquals(PinOutcome.DONE, pad.enter("2468"))
        assertNull(created)
        pad.finish()
        assertEquals("2468", created)
    }

    @Test
    fun theDpadMovesOverTheKeysAndBDeletesThenCancels() {
        var cancelled = false
        val pad = PinPad("Switch profile", PinPad.Mode.VERIFY, PinTries(), check = { false }, onCancelled = { cancelled = true })
        assertEquals(PinOutcome.NONE, pad.handle(InputAction.UP, 0))
        assertEquals(PinOutcome.MOVED, pad.handle(InputAction.RIGHT, 0))
        assertEquals(PinOutcome.MOVED, pad.handle(InputAction.DOWN, 0))
        pad.handle(InputAction.CONFIRM, 0)
        assertEquals("5", pad.entered)
        repeat(2) { pad.handle(InputAction.DOWN, 0) }
        pad.handle(InputAction.CONFIRM, 0)
        assertEquals("50", pad.entered)
        assertEquals(PinOutcome.TYPED, pad.handle(InputAction.BACK, 0))
        assertEquals(PinOutcome.TYPED, pad.handle(InputAction.BACK, 0))
        assertEquals(PinOutcome.CANCELLED, pad.handle(InputAction.BACK, 0))
        pad.finish()
        assertTrue(cancelled)
    }

    @Test
    fun fiveWrongPinsWaitHalfAMinute() {
        val stored = ParentalPin.hash("9999")
        val tries = PinTries()
        var verified = false
        val pad = PinPad("Switch profile", PinPad.Mode.VERIFY, tries, check = { ParentalPin.verify(it, stored) }, onVerified = { verified = true })
        repeat(4) { assertEquals(PinOutcome.WRONG, pad.enter("1111", 1_000)) }
        assertEquals("Wrong PIN", pad.error)
        assertEquals(PinOutcome.WRONG, pad.enter("1111", 1_000))
        assertEquals("Try again in 30 s", pad.error)
        // even the right PIN waits
        assertEquals(PinOutcome.WRONG, pad.enter("9999", 2_000))
        assertEquals("", pad.entered)
        assertEquals(PinOutcome.DONE, pad.enter("9999", 31_000))
        pad.finish()
        assertTrue(verified)
    }
}
