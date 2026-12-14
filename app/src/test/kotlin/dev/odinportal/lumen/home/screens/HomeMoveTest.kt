package dev.odinportal.lumen.home.screens

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.odinportal.lumen.home.SharedPrefsShellPreferences
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.SpotlightOrder
import dev.odinportal.lumen.home.ui.GameView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Selene's Move on Spotlight: the order logic and where it is kept. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HomeMoveTest {
    private val c = SpotlightCard.CAPTURES
    private val a = SpotlightCard.ACTIVITY
    private val s = SpotlightCard.SURPRISE
    private val n = SpotlightCard.NEWS
    private val st = SpotlightCard.STORE

    @Test
    fun aStepSwapsWithTheNeighbourAndStopsAtTheEnds() {
        val move = RowMove.game("b", listOf("a", "b", "c"))!!
        assertEquals(listOf("b", "a", "c"), move.step(-1)!!.order)
        assertEquals(listOf("a", "c", "b"), move.step(1)!!.order)
        assertNull("nothing left of the first", move.step(-1)!!.step(-1))
        assertNull("nothing right of the last", move.step(1)!!.step(1))
        assertEquals("the start is kept for B", listOf("a", "b", "c"), move.step(1)!!.startOrder)
        assertNull("only what is in the row moves", RowMove.card("x", listOf("a")))
    }

    @Test
    fun arrangeFollowsTheMoveAndKeepsNewItemsAfter() {
        val move = RowMove.game("c", listOf("a", "b", "c")).let { it!!.step(-1)!!.step(-1)!! }
        assertEquals(listOf("c", "a", "b", "d"), move.arrange(listOf("a", "b", "c", "d")) { it })
    }

    @Test
    fun savedCardOrderAppliesAndCardsSwitchedOnGoBackAtTheirShippedPlace() {
        assertEquals("nothing saved: as shipped", listOf(c, a, s), orderedCards(listOf(c, a, s), emptyList()))
        assertEquals(listOf(s, c, a), orderedCards(listOf(c, a, s), listOf("surprise", "captures", "activity")))
        // News was off when the order was saved: it goes back in after Surprise me, the card it follows as shipped
        assertEquals(listOf(s, n, c, a, st), orderedCards(listOf(c, a, s, n, st), listOf("surprise", "captures", "activity", "store")))
        // a saved card switched off is left out, and a first card not saved goes first
        assertEquals(listOf(c, s, a), orderedCards(listOf(c, a, s), listOf("news", "surprise", "activity")))
        assertEquals("unknown keys (an old build's card) are ignored", listOf(c, a), orderedCards(listOf(c, a), listOf("achievements")))
    }

    @Test
    fun aCardDropKeepsTheOrderOfCardsSwitchedOff() {
        assertEquals(listOf("activity", "captures", "news"), savedCardOrder(listOf("activity", "captures"), listOf("captures", "news", "activity")))
    }

    @Test
    fun aGameDropPinsTheRowUpToTheFartherPlace() {
        // d moved from 4th to 2nd: a, d, b, c pinned (up to its old place)
        val left = RowMove.game("d", listOf("a", "b", "c", "d", "e"))!!.step(-1)!!.step(-1)!!
        assertEquals(listOf("a", "d", "b", "c"), movedPins(left, emptyList()))
        // b moved from 2nd to 4th: up to its new place
        val right = RowMove.game("b", listOf("a", "b", "c", "d", "e"))!!.step(1)!!.step(1)!!
        assertEquals(listOf("a", "c", "d", "b"), movedPins(right, emptyList()))
        // pins the row didn't show (a hidden game) stay after them
        assertEquals(listOf("a", "d", "b", "c", "hidden"), movedPins(left, listOf("a", "hidden")))
    }

    @Test
    fun pinnedGamesLeadSpotlightInLastPlayedOrderOnly() {
        val games = (1..5).map { i -> GameView(fakeGame(i).copy(lastPlayedAtMillis = 1_000L * i, isFavourite = i == 2), null) }
        fun ids(list: List<GameView>) = list.map { it.id }
        assertEquals("favourite first, then last played", listOf("g2", "g5", "g4", "g3", "g1"), ids(homeOrder(games)))
        assertEquals(
            "pins first in their order, then the rest as before",
            listOf("g1", "g3", "g2", "g5", "g4"),
            ids(homeOrder(games, pins = listOf("g1", "gone", "g3"))),
        )
        assertEquals(
            "a chosen order is the player's own: no pins",
            ids(homeOrder(games, SpotlightOrder.NAME)),
            ids(homeOrder(games, SpotlightOrder.NAME, pins = listOf("g1"))),
        )
    }

    @Test
    fun cardOrderAndPinsPersistInTheShellPreferences() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val first = SharedPrefsShellPreferences(context)
        assertEquals(emptyList<String>(), first.cardOrder.value)
        assertEquals(emptyList<String>(), first.gamePins.value)
        first.setCardOrder(listOf("store", "captures"))
        first.setGamePins(listOf("gamenative:STEAM:1145360", "android:com.example"))
        val second = SharedPrefsShellPreferences(context)
        assertEquals(listOf("store", "captures"), second.cardOrder.value)
        assertEquals(listOf("gamenative:STEAM:1145360", "android:com.example"), second.gamePins.value)
    }
}
