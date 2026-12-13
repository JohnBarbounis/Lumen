package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.library.withSharedSteamHistory
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.display.RefreshPolicy
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.shell.BatterySaver
import dev.odinportal.lumen.home.shell.CollectionOrder
import dev.odinportal.lumen.home.shell.GameCollection
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.ShellPreferenceDefaults
import dev.odinportal.lumen.home.shell.SpotlightOrder
import dev.odinportal.lumen.home.ui.GameView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CollectionOrderTest {
    /** Beta: played last, longest. alpha: never played, newest. Gamma: played first, a little, oldest (from before v8). Delta: = Beta. */
    private val beta = view(1, "Beta", lastPlayed = 9_000, played = 600_000, added = 2_000)
    private val alpha = view(2, "alpha", lastPlayed = null, played = 0, added = 5_000)
    private val gamma = view(3, "Gamma", lastPlayed = 1_000, played = 60_000, added = 0)
    private val delta = view(4, "Delta", lastPlayed = 9_000, played = 600_000, added = 2_000)
    private val games = listOf(gamma, delta, alpha, beta)

    private fun view(i: Int, title: String, lastPlayed: Long?, played: Long, added: Long) = GameView(
        fakeGame(i).copy(title = title, lastPlayedAtMillis = lastPlayed, totalPlayMillis = played, addedAtMillis = added),
        null,
    )

    private fun titles(list: List<GameView>) = list.map { it.title }

    @Test
    fun nameIsAToZWhateverTheCase() {
        assertEquals(listOf("alpha", "Beta", "Delta", "Gamma"), titles(collectionSorted(games, CollectionOrder.NAME)))
    }

    @Test
    fun lastPlayedPutsTheLatestFirstAndNeverPlayedLast() {
        assertEquals(listOf("Beta", "Delta", "Gamma", "alpha"), titles(collectionSorted(games, CollectionOrder.LAST_PLAYED)))
    }

    @Test
    fun mostPlayedPutsTheLongestFirstWithTiesByName() {
        assertEquals(listOf("Beta", "Delta", "Gamma", "alpha"), titles(collectionSorted(games, CollectionOrder.MOST_PLAYED)))
    }

    @Test
    fun recentlyAddedPutsTheNewestFirstAndGamesFromBeforeLast() {
        assertEquals(listOf("alpha", "Beta", "Delta", "Gamma"), titles(collectionSorted(games, CollectionOrder.RECENTLY_ADDED)))
    }

    @Test
    fun theCollectionViewFollowsItsOrderAndSpotlightIgnoresIt() {
        assertEquals("Name by default", listOf("alpha", "Beta", "Delta", "Gamma"), titles(homeOrder(games, HomeMode.SHELF)))
        for (order in CollectionOrder.entries) {
            assertEquals(titles(collectionSorted(games, order)), titles(homeOrder(games, HomeMode.SHELF, collectionOrder = order)))
            assertEquals(
                titles(homeOrder(games, HomeMode.SPOTLIGHT, SpotlightOrder.NAME)),
                titles(homeOrder(games, HomeMode.SPOTLIGHT, SpotlightOrder.NAME, collectionOrder = order)),
            )
        }
    }

    /**
     * QA 2026-12-05: Spotlight's All, Last played. A Steam game played today from DroidDeck shows as its GameNative copy, whose
     * own row in the library's order sits with the never-played games; it comes first, by the time the copies share.
     */
    @Test
    fun spotlightLastPlayedGoesByTheSharedTimeWithNeverPlayedLast() {
        val today = 100_000L
        val yesterday = 10_000L
        // the library's order: each copy's own time first, then never played by name
        val library = listOf(
            fakeGame(1).copy(id = "droiddeck:STEAM:1", title = "AION 2", source = GameSource.DROIDDECK, installState = InstallState.UNKNOWN, lastPlayedAtMillis = today),
            fakeGame(2).copy(id = "droiddeck:STEAM:2", title = "Beyond: Two Souls", source = GameSource.DROIDDECK, installState = InstallState.UNKNOWN, lastPlayedAtMillis = today - 1),
            fakeGame(3).copy(title = "Played yesterday", lastPlayedAtMillis = yesterday),
            fakeGame(4).copy(id = "gamenative:STEAM:1", title = "AION 2", source = GameSource.GAMENATIVE, installState = InstallState.NOT_INSTALLED),
            fakeGame(5).copy(title = "Aimlabs"),
            fakeGame(6).copy(id = "gamenative:STEAM:2", title = "Beyond: Two Souls", source = GameSource.GAMENATIVE, installState = InstallState.NOT_INSTALLED),
        )
        val all = oneCopyPerGame(withSharedSteamHistory(library).map { GameView(it, null) })
        assertEquals(
            listOf("gamenative:STEAM:1", "gamenative:STEAM:2", "g3", "g5"),
            homeOrder(all, HomeMode.SPOTLIGHT, SpotlightOrder.LAST_PLAYED).map { it.id },
        )
        // a favourite still leads
        val favourite = all.map { if (it.id == "g5") GameView(it.entry.copy(isFavourite = true), null) else it }
        assertEquals("g5", homeOrder(favourite, HomeMode.SPOTLIGHT, SpotlightOrder.LAST_PLAYED).first().id)
    }

    @Test
    fun sortStepsThroughEveryOrderAndBack() {
        assertEquals(CollectionOrder.NAME, ShellPreferenceDefaults.COLLECTION_ORDER)
        val seen = generateSequence(CollectionOrder.NAME) { it.next() }.take(CollectionOrder.entries.size + 1).toList()
        assertEquals(CollectionOrder.entries + CollectionOrder.NAME, seen)
        assertEquals(listOf("Name", "Last played", "Most played", "Recently added"), CollectionOrder.entries.map { it.label })
    }

    @Test
    fun aChangedCollectionOrderShowsInChanged() {
        val d = ShellPreferenceDefaults
        fun changed(order: CollectionOrder) = changedSettings(
            UiSettings(), null, d.SWAP_CONFIRM_BACK, d.INTERFACE_SOUNDS, d.SOUND_VOLUME,
            d.MUSIC_VOLUME, d.SPOTLIGHT_ORDER, BatterySaver.WHEN_LOW, RefreshPolicy.DYNAMIC, d.HOME_MODE,
            collectionOrder = order,
        )
        assertFalse(SettingsKeys.COLLECTION_ORDER in changed(CollectionOrder.NAME))
        assertTrue(SettingsKeys.COLLECTION_ORDER in changed(CollectionOrder.MOST_PLAYED))
    }

    @Test
    fun theSettingsSitWhereExpected() {
        // shared by Library, Shelf and Art Book: in Home Screen's own section (user, 2026-12-07)
        assertEquals(SettingsGroup.START_UP, settingsGroupOf(SettingsKeys.COLLECTION_ORDER))
        assertEquals("Home", settingsSectionOf(SettingsKeys.COLLECTION_ORDER))
        assertEquals(SettingsGroup.START_UP, settingsGroupOf(SettingsKeys.COLLECTIONS))
        assertEquals("Games shown", settingsSectionOf(SettingsKeys.COLLECTIONS))
    }

    // ---- collections as filters ----

    @Test
    fun theStripIsTheBuiltInFiltersThenTheCollectionsEmptyOnesToo() {
        val strip = homeFilters(listOf(GameCollection("a", "Couch co-op", listOf("g1")), GameCollection("b", "Empty")))
        assertEquals(HomeFilter.entries.map { it.label } + listOf("Couch co-op", "Empty"), strip.map { it.label })
        assertEquals(HomeFilter.entries.toList(), homeFilters(emptyList()))
        assertEquals("keys are unique", strip.size, strip.map { it.key }.toSet().size)
    }

    @Test
    fun aCollectionFilterMatchesItsGamesAndIgnoresIdsNotInTheLibrary() {
        val filter = CollectionFilter(GameCollection("a", "Couch co-op", listOf("g3", "gone:game", "g1")))
        val matched = games.filter(filter::matches)
        assertEquals(setOf("Beta", "Gamma"), titles(matched).toSet())
        assertEquals("the view's order is kept", matched, filter.order(matched))
        assertEquals("1 game", collectionCount(GameCollection("a", "x", listOf("g1", "gone")), listOf("g1", "g2")))
        assertEquals("0 games", collectionCount(GameCollection("a", "x", listOf("gone")), listOf("g1")))
        // QA 2026-12-05: a Steam game with both a GameNative and a DroidDeck copy is one game, as in the filter strip
        val steam = listOf("gamenative:STEAM:10", "droiddeck:STEAM:10", "gamenative:STEAM:20", "droiddeck:STEAM:20", "g1")
        assertEquals("2 games", collectionCount(GameCollection("a", "x", listOf("gamenative:STEAM:10", "droiddeck:STEAM:20")), steam))
        // the same collection is the same row whatever it holds
        assertEquals(filter, CollectionFilter(GameCollection("a", "Renamed")))
    }

    @Test
    fun manyFiltersShowAWindowAroundTheChosenOne() {
        assertEquals(0 until 5, filterTabWindow(5, 2))
        assertEquals(0 until 7, filterTabWindow(10, 0))
        assertEquals(2 until 9, filterTabWindow(10, 5))
        assertEquals(3 until 10, filterTabWindow(10, 9))
    }
}
