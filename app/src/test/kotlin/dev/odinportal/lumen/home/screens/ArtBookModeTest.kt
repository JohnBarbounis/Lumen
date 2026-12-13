package dev.odinportal.lumen.home.screens

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertCountEquals
import dev.odinportal.lumen.home.shell.Hint
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import dev.odinportal.lumen.core.library.GameArtwork
import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.GameCollection
import dev.odinportal.lumen.home.shell.ScreenFocus
import dev.odinportal.lumen.home.theme.LumenTheme
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.home.ui.HeldLayers
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.shell.CollectionOrder
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class ArtBookModeTest {
    @get:Rule
    val compose = createComposeRule()

    private fun view(
        index: Int,
        source: GameSource,
        system: String? = null,
        played: Long? = null,
        favourite: Boolean = false,
        hero: String? = "/art/$index.jpg",
        cover: String? = null,
    ) =
        GameView(
            fakeGame(index, source).copy(
                launchExtras = system?.let { mapOf(Emulation.EXTRA_SYSTEM to it) }.orEmpty(),
                lastPlayedAtMillis = played,
                isFavourite = favourite,
                artwork = GameArtwork(heroUri = hero, coverUri = cover),
            ),
            null,
        )

    private val library = listOf(
        view(1, GameSource.ANDROID_NATIVE, played = 10L, favourite = true),
        view(2, GameSource.GAMENATIVE, played = 30L),
        view(3, GameSource.EMULATION, system = "snes", played = 20L),
        view(4, GameSource.EMULATION, system = "gba"),
        view(5, GameSource.EMULATION, system = "gba", hero = null),
    )

    @Test
    fun entriesListOnlySectionsWithGamesInOrder() {
        val platform = GameCollection("p1", "Handhelds", gameIds = listOf("g4"))
        val empty = GameCollection("p2", "Empty", gameIds = listOf("nope"))
        val keys = artBookEntries(library, listOf(platform, empty)).map { it.key }
        assertEquals(
            listOf("all", "favourites", "recent", "source:GAMENATIVE", "source:ANDROID", "source:EMULATION", "system:snes", "system:gba", "platform:p1"),
            keys,
        )
        // no Moonlight or DroidDeck games: no panel; no favourites: no Favourites panel
        val plain = artBookEntries(listOf(view(9, GameSource.MOONLIGHT)))
        assertEquals(listOf("all", "source:MOONLIGHT"), plain.map { it.key })
        assertTrue(artBookEntries(emptyList()).isEmpty())
    }

    @Test
    fun entriesOpenTheMatchingTabAndFilter() {
        val byKey = artBookEntries(library).associateBy { it.key }
        assertEquals(ArtBookTarget(SourceTab.ALL.name, HomeFilter.ALL.key), byKey.getValue("all").target)
        assertEquals(ArtBookTarget(SourceTab.ALL.name, HomeFilter.FAVOURITES.key), byKey.getValue("favourites").target)
        assertEquals(ArtBookTarget(SourceTab.ALL.name, HomeFilter.RECENT.key), byKey.getValue("recent").target)
        assertEquals(ArtBookTarget(SourceTab.GAMENATIVE.name, HomeFilter.ALL.key), byKey.getValue("source:GAMENATIVE").target)
        assertEquals(ArtBookTarget(SourceTab.EMULATION.name, "system:gba"), byKey.getValue("system:gba").target)
    }

    @Test
    fun aSingleConsoleGetsNoPanelOfItsOwn() {
        val keys = artBookEntries(listOf(view(1, GameSource.EMULATION, system = "snes"))).map { it.key }
        assertEquals(listOf("all", "source:EMULATION"), keys)
    }

    @Test
    fun panelArtIsTheMostRecentlyPlayedGameWithArtNotShownEarlier() {
        val byKey = artBookEntries(library).associateBy { it.key }
        // All: the most recent (g2); Recently played: the next one not shown yet (g3)
        assertEquals("/art/2.jpg", byKey.getValue("all").art)
        assertEquals("/art/3.jpg", byKey.getValue("recent").art)
        // gba: g5 has no art, g4 does
        assertEquals("/art/4.jpg", byKey.getValue("system:gba").art)
        assertNull(artBookEntries(listOf(view(1, GameSource.ANDROID_NATIVE, hero = null))).first().art)
    }

    @Test
    fun aGameWithoutBackgroundArtShowsItsCover() {
        val entry = artBookEntries(listOf(view(1, GameSource.ANDROID_NATIVE, hero = null, cover = "/cover/1.jpg"))).first()
        assertEquals("/cover/1.jpg", entry.art)
    }

    @Test
    fun neighbouringPanelsDoNotRepeatAPicture() {
        // one Steam game in GameNative and DroidDeck (two ids, one picture) plus one other game in each; DroidDeck ends up
        // with its other game's cover, the one picture not shown yet
        val games = listOf(
            view(1, GameSource.GAMENATIVE, played = 30L, hero = "/art/steam.jpg"),
            view(2, GameSource.DROIDDECK, played = 30L, hero = "/art/steam.jpg"),
            view(3, GameSource.DROIDDECK, played = 10L, cover = "/cover/3.jpg"),
            view(4, GameSource.GAMENATIVE, played = 5L),
        )
        val byKey = artBookEntries(games).associateBy { it.key }
        val shown = listOf("all", "recent", "source:GAMENATIVE", "source:DROIDDECK").map { byKey.getValue(it).art }
        assertEquals(shown.toString(), shown.size, shown.toSet().size)
        assertEquals("/cover/3.jpg", byKey.getValue("source:DROIDDECK").art)
    }

    @Test
    fun panelsUseOnlyGameArtworkInFallbackOrder() {
        val entry = ArtBookEntry("system:snes", "SNES", ArtBookTarget("EMULATION", "system:snes"), ArtBookGroup.SYSTEMS, "/art/1.jpg", moreArt = listOf("/shot/1.jpg"))
        assertEquals(
            listOf(PanelPicture("/art/1.jpg"), PanelPicture("/shot/1.jpg")),
            artBookPanelPictures(entry),
        )
        assertTrue(artBookPanelPictures(entry.copy(art = null, moreArt = emptyList())).isEmpty())
    }

    @Test
    fun offsetsWrapAroundAndOnlyNearbyPanelsCompose() {
        assertEquals(0f, artBookOffset(3, 3f, 10), 0f)
        assertEquals(-1f, artBookOffset(9, 0f, 10), 0f)
        assertEquals(1f, artBookOffset(0, 9f, 10), 0f)
        assertEquals(0.5f, artBookOffset(0, -0.5f, 10), 0.0001f)
        assertEquals(listOf(0, 1, 2, 28, 29), artBookWindow(0f, 30, 2.5f))
    }

    @Test
    fun stepsWrapAndGroupsJump() {
        val entries = artBookEntries(library)
        val state = ArtBookState()
        state.sync(entries.map { it.key })
        assertEquals("all", state.selectedKey)
        state.handle(InputAction.LEFT, false, entries, onOpen = {})
        assertEquals("system:gba", state.selectedKey)
        state.handle(InputAction.RIGHT, false, entries, onOpen = {})
        state.handle(InputAction.RIGHT, true, entries, onOpen = {})
        assertEquals("favourites", state.selectedKey)
        state.handle(InputAction.NEXT_TAB, false, entries, onOpen = {})
        assertEquals("source:GAMENATIVE", state.selectedKey)
        state.handle(InputAction.NEXT_TAB, false, entries, onOpen = {})
        assertEquals("system:snes", state.selectedKey)
        state.handle(InputAction.NEXT_TAB, false, entries, onOpen = {})
        assertEquals("all", state.selectedKey)
        state.handle(InputAction.PREV_TAB, false, entries, onOpen = {})
        assertEquals("system:snes", state.selectedKey)
        state.handle(InputAction.RIGHT, false, entries, onOpen = {})
        state.handle(InputAction.PREV_TAB, false, entries, onOpen = {})
        assertEquals("system:snes", state.selectedKey)
        var opened: ArtBookEntry? = null
        state.handle(InputAction.CONFIRM, false, entries, onOpen = { opened = it })
        assertEquals("system:snes", opened?.key)
    }

    @Test
    fun aLostSelectionFallsBackToTheFirstPanel() {
        val state = ArtBookState("system:psx")
        state.sync(listOf("all", "recent"))
        assertEquals("all", state.selectedKey)
    }

    @Test
    fun theCarouselShowsTheSelectionAndKeepsItWhenComingBack() {
        val entries = artBookEntries(library)
        val state = ArtBookState()
        val focus = ScreenFocus(BackStackEntry(1L, Destination.Home))
        var shown by mutableStateOf(true)
        val opened = ArrayList<String>()
        compose.setContent {
            LumenTheme(UiSettings(reducedMotion = true), reducedMotion = true) {
                if (shown) {
                    ArtBookMode(entries, state, focus, onOpen = { opened += it.key })
                } else {
                    Box {}
                }
            }
        }
        compose.onNodeWithTag(artBookPanelTag("all")).assertIsSelected()
        assertEquals("All games", logoLabel())
        compose.runOnUiThread { state.handle(InputAction.RIGHT, false, entries, onOpen = {}) }
        compose.onNodeWithTag(artBookPanelTag("favourites")).assertIsSelected()
        compose.onNodeWithTag(artBookPanelTag("all")).assertIsNotSelected()
        assertEquals("Favourites", logoLabel())

        // off to the browse view and back: the same panel, centred
        compose.runOnUiThread { shown = false }
        compose.waitForIdle()
        compose.runOnUiThread { shown = true }
        compose.onNodeWithTag(artBookPanelTag("favourites")).assertIsSelected()
        assertEquals(1f, state.position, 0f)

        // a tap on the panel to the right brings it to the centre, a tap on the centre opens it
        val root = compose.onNodeWithTag(ART_BOOK_FOCUS_KEY)
        root.performTouchInput { click(Offset(centerX + width * 0.18f, centerY)) }
        compose.onNodeWithTag(artBookPanelTag("recent")).assertIsSelected()
        root.performTouchInput { click(center) }
        assertEquals(listOf("recent"), opened)
    }

    @Test
    fun theLogoStaysCentredWhileItCrossfades() {
        // a source's glyph and a platform's wordmark differ in size; mid-fade both must sit on the screen's centre
        // (Crossfade lays its children out from the top left: the smaller one flickered upward, recording 2026-12-07)
        val platform = GameCollection("p1", "My handheld collection", gameIds = listOf("g4"))
        val entries = artBookEntries(library, listOf(platform))
        val state = ArtBookState("source:GAMENATIVE")
        val focus = ScreenFocus(BackStackEntry(1L, Destination.Home))
        compose.setContent {
            LumenTheme(UiSettings(reducedMotion = false), reducedMotion = false) {
                ArtBookMode(entries, state, focus, onOpen = {})
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { state.select(entries, "platform:p1") }
        val root = compose.onNodeWithTag(ART_BOOK_FOCUS_KEY).fetchSemanticsNode().boundsInRoot
        var both = 0
        repeat(12) {
            compose.mainClock.advanceTimeBy(16)
            val logos = compose.onAllNodesWithTag(ART_BOOK_LOGO_TAG, useUnmergedTree = true).fetchSemanticsNodes()
            if (logos.size == 2) both++
            for (logo in logos) {
                assertEquals("logo centre y", root.center.y, logo.boundsInRoot.center.y, 1.5f)
                assertEquals("logo centre x", root.center.x, logo.boundsInRoot.center.x, 1.5f)
            }
        }
        compose.mainClock.autoAdvance = true
        assertTrue("both logos showed while fading: $both frames", both >= 3)
    }

    @Test
    fun sourcesShowTheirGlyphAndTheirName() {
        val games = library + view(6, GameSource.MOONLIGHT) + view(7, GameSource.DROIDDECK)
        val platform = GameCollection("p1", "Handhelds", gameIds = listOf("g4"))
        val entries = artBookEntries(games, listOf(platform))
        val state = ArtBookState()
        val focus = ScreenFocus(BackStackEntry(1L, Destination.Home))
        compose.setContent {
            LumenTheme(UiSettings(reducedMotion = true), reducedMotion = true) {
                ArtBookMode(entries, state, focus, onOpen = {})
            }
        }
        // every source the theme has no logo for: Lumen's glyph and the name beside it, as the theme's ALL GAMES (an icon
        // alone, blown up from the app's small bitmap, was blurry and nameless: user 2026-12-07)
        for (key in listOf("source:GAMENATIVE", "source:DROIDDECK", "source:MOONLIGHT", "source:EMULATION")) {
            compose.runOnUiThread { state.select(entries, key) }
            compose.waitForIdle()
            val label = entries.first { it.key == key }.label
            assertEquals(label, logoLabel())
            compose.onNode(hasText(label.uppercase()), useUnmergedTree = true).assertExists()
        }
        // Android has the theme's own logo (its name in it)
        compose.runOnUiThread { state.select(entries, "source:ANDROID") }
        compose.waitForIdle()
        assertEquals("Android", logoLabel())
        // only a platform the player made, with no logo anywhere, is set as a wordmark
        compose.runOnUiThread { state.select(entries, "platform:p1") }
        compose.waitForIdle()
        compose.onNode(hasText("HANDHELDS"), useUnmergedTree = true).assertExists()
    }

    private val shelf = (1..30).map { view(100 + it, GameSource.ANDROID_NATIVE) }

    private fun actions(log: MutableList<String>) = ArtBookGameActions(
        play = { log += "play:${it.id}" },
        details = { log += "details:${it.id}" },
        options = { log += "options:${it.id}" },
        closed = { log += "closed" },
    )

    @Test
    fun theGameListWalksJumpsAndKeepsItsPlacePerPanel() {
        val sections = artBookSections(library + shelf)
        val entries = sections.map { it.entry }
        val games = sections.associate { it.entry.key to it.games }
        val state = ArtBookState()
        state.sync(entries.map { it.key })
        val log = ArrayList<String>()
        val act = actions(log)
        fun press(action: InputAction, repeat: Boolean = false) = state.handle(action, repeat, entries, { state.openGames(entries, it) }, games, act)

        // A on All games opens its list on the first game (A to Z)
        press(InputAction.CONFIRM)
        assertTrue(state.gamesOpen)
        val all = games.getValue("all")
        assertEquals(all.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }).map { it.id }, all.map { it.id })
        assertEquals(all[0], state.games.selected("all", all))
        press(InputAction.LEFT)
        assertEquals("stops at the start", all[0], state.games.selected("all", all))
        press(InputAction.RIGHT)
        press(InputAction.RIGHT, repeat = true)
        assertEquals(all[2], state.games.selected("all", all))
        press(InputAction.DOWN)
        assertEquals(all[2 + ArtBookGamesState.JUMP], state.games.selected("all", all))
        press(InputAction.UP)
        press(InputAction.UP)
        assertEquals(all[0], state.games.selected("all", all))
        repeat(5) { press(InputAction.DOWN) }
        assertEquals("stops at the end", all.last(), state.games.selected("all", all))

        press(InputAction.CONFIRM)
        press(InputAction.INFO)
        press(InputAction.ALT)
        val last = all.last().id
        assertEquals(listOf("play:$last", "details:$last", "options:$last"), log)
        // the home's own buttons pass through
        assertTrue(!press(InputAction.MENU) && !press(InputAction.OPTIONS))

        // R1: the next panel's games, still on the list; L1 back finds the game it left
        press(InputAction.NEXT_TAB)
        assertTrue(state.gamesOpen)
        assertEquals("favourites", state.selectedKey)
        press(InputAction.PREV_TAB)
        assertEquals("all", state.selectedKey)
        assertEquals(all.last(), state.games.selected("all", all))

        // B: the carousel, on the same panel; A again: the same game
        log.clear()
        press(InputAction.BACK)
        assertTrue(!state.gamesOpen)
        assertEquals(listOf("closed"), log)
        assertEquals("all", state.selectedKey)
        press(InputAction.CONFIRM)
        assertEquals(all.last(), state.games.selected("all", all))

        // all of it survives the activity being recreated
        val saved = with(ArtBookState.Saver) { androidx.compose.runtime.saveable.SaverScope { true }.save(state) }!!
        val restored = ArtBookState.Saver.restore(saved)!!
        assertEquals("all", restored.selectedKey)
        assertTrue(restored.gamesOpen)
        assertEquals(all.last(), restored.games.selected("all", all))
    }

    @Test
    fun recentlyPlayedListsNewestFirst() {
        val recent = artBookSections(library).first { it.entry.key == "recent" }.games
        assertEquals(listOf("g2", "g3", "g1"), recent.map { it.id })
    }

    @Test
    fun cardsWidenInPlaceAndTapsFindThem() {
        val layout = ArtBookListLayout(1920f, 1080f)
        // the focused card at the anchor, as wide as a focused card; the next one a gap after it
        assertEquals(layout.anchor, layout.cardX(5, 5f), 0.01f)
        assertEquals(layout.focusEdge, layout.cardEdge(5, 5f), 0.01f)
        assertEquals(layout.anchor + layout.focusEdge + layout.gap, layout.cardX(6, 5f), 0.01f)
        assertEquals(layout.anchor - layout.pitch, layout.cardX(4, 5f), 0.01f)
        // half way between two cards, still a gap between every pair
        for (p in listOf(5.25f, 5.5f, 5.9f)) {
            for (i in 3..8) {
                assertEquals("gap after $i at $p", layout.gap, layout.cardX(i + 1, p) - (layout.cardX(i, p) + layout.cardEdge(i, p)), 0.01f)
            }
        }
        // a tap in the middle of a card, along the slant, finds it
        val y = layout.cardTop + layout.cardHeight / 4f
        val x = layout.cardX(6, 5f) + layout.edge / 2f + layout.slope * (layout.cardBottom - y)
        assertEquals(6, layout.cardAt(x, y, 5f, 100))
        assertEquals(null, layout.cardAt(x, layout.cardBottom + 10f, 5f, 100))
        // only the cards on screen are composed, for any length
        val window = layout.window(400f, 1000)
        assertTrue(window.first > 380 && window.last < 420)
        // the focused card a card gap off the spine (as between two cards: user 2026-12-07), on a 4:3 screen too
        val square = ArtBookListLayout(1440f, 1080f, 120f, 130f)
        for (l in listOf(layout, square)) {
            assertEquals(l.gap, l.anchor - l.spineRight(l.cardBottom), 0.01f)
            assertTrue(l.anchor + l.focusEdge < l.widthPx)
        }
        // the row sits clear of the button guide, its middle in the lower half
        val middle = (square.cardTop + square.cardBottom) / 2f
        assertTrue(middle > 540f && square.cardBottom < 1080f - 130f - 100f)
    }

    @Test
    fun theGameListOpensBesideItsSpineAndClosesOnTheSamePanel() {
        val sections = artBookSections(library + shelf)
        val entries = sections.map { it.entry }
        val games = sections.associate { it.entry.key to it.games }
        val state = ArtBookState("source:ANDROID")
        val focus = ScreenFocus(BackStackEntry(1L, Destination.Home))
        val log = ArrayList<String>()
        compose.setContent {
            LumenTheme(UiSettings(reducedMotion = true), reducedMotion = true) {
                ArtBookMode(entries, state, focus, onOpen = { state.openGames(entries, it) }, games = games, actions = actions(log))
            }
        }
        compose.onNodeWithTag(ART_BOOK_GAMES_TAG).assertDoesNotExist()
        compose.runOnUiThread { state.handle(InputAction.CONFIRM, false, entries, { state.openGames(entries, it) }, games, actions(log)) }
        compose.waitForIdle()
        compose.onNodeWithTag(ART_BOOK_GAMES_TAG).assertExists()
        val android = games.getValue("source:ANDROID")
        compose.onNodeWithTag(artBookCardTag(android[0].id)).assertIsSelected()
        // lazy: a long list composes only the cards near the focus
        compose.onNodeWithTag(artBookCardTag(android.last().id)).assertDoesNotExist()
        compose.runOnUiThread { state.games.move("source:ANDROID", android, 1) }
        compose.onNodeWithTag(artBookCardTag(android[1].id)).assertIsSelected()
        compose.onNodeWithTag(artBookCardTag(android[0].id)).assertIsNotSelected()
        // a tap on the focused card plays it; on the next one, focuses it
        compose.onNodeWithTag(artBookCardTag(android[1].id)).performTouchInput { click(center) }
        assertEquals(listOf("play:${android[1].id}"), log)
        compose.onNodeWithTag(artBookCardTag(android[2].id)).performTouchInput { click(center) }
        compose.onNodeWithTag(artBookCardTag(android[2].id)).assertIsSelected()
        assertEquals(listOf("play:${android[1].id}"), log)
        // a tap on the spine goes back to the carousel, on the same panel
        compose.onNodeWithTag(ART_BOOK_GAMES_TAG).performTouchInput { click(Offset(width * 0.03f, height * 0.9f)) }
        compose.waitForIdle()
        assertTrue(!state.gamesOpen)
        compose.onNodeWithTag(ART_BOOK_GAMES_TAG).assertDoesNotExist()
        compose.onNodeWithTag(artBookPanelTag("source:ANDROID")).assertIsSelected()
    }

    @Test
    fun anEmptyListSaysSo() {
        val entries = artBookEntries(library)
        val state = ArtBookState("all", initialOpen = true)
        val focus = ScreenFocus(BackStackEntry(1L, Destination.Home))
        compose.setContent {
            LumenTheme(UiSettings(reducedMotion = true), reducedMotion = true) {
                ArtBookMode(entries, state, focus, onOpen = {}, games = emptyMap(), actions = actions(ArrayList()))
            }
        }
        compose.onNodeWithTag(ART_BOOK_EMPTY_TAG).assertExists()
        assertEquals(listOf(Hint(InputAction.BACK, "Back"), Hint(InputAction.NEXT_FILTER, "Sort")), artBookHints(open = true, focused = null))
    }

    @Test
    fun theGuideHasNoJumpHintButNamesTheSortMenu() {
        val hints = artBookHints(open = true, focused = library[0])
        assertTrue(hints.toString(), hints.none { it.action == InputAction.UP || it.label.startsWith("Jump") })
        assertTrue(hints.contains(Hint(InputAction.NEXT_FILTER, "Sort")))
        assertEquals(listOf(Hint(InputAction.BACK, "Close"), Hint(InputAction.CONFIRM, "Select")), artBookHints(open = true, focused = library[0], menu = true))
    }

    @Test
    fun everyMoveSwitchAndOpeningPlaysTheMoveSoundButNotAtTheEnds() {
        val sections = artBookSections(library + shelf)
        val entries = sections.map { it.entry }
        val games = sections.associate { it.entry.key to it.games }
        val state = ArtBookState()
        state.sync(entries.map { it.key })
        val sounds = ArrayList<UiSound>()
        val act = ArtBookGameActions(play = {}, details = {}, options = {}, sound = { sounds += it })
        fun press(action: InputAction) = state.handle(action, false, entries, { state.openGames(entries, it) }, games, act)
        fun heard(vararg expected: UiSound) {
            assertEquals(expected.toList(), sounds.toList())
            sounds.clear()
        }

        // the carousel too
        press(InputAction.RIGHT)
        heard(UiSound.MOVE)
        press(InputAction.LEFT)
        heard(UiSound.MOVE)
        state.openGames(entries, entries[0])
        // at the start: nowhere to go, no sound (as the rest of the home at a row's end)
        press(InputAction.LEFT)
        heard()
        press(InputAction.RIGHT)
        heard(UiSound.MOVE)
        press(InputAction.DOWN)
        heard(UiSound.MOVE)
        press(InputAction.UP)
        heard(UiSound.MOVE)
        // ten back from the second game stops on the first: still a move
        press(InputAction.UP)
        heard(UiSound.MOVE)
        press(InputAction.UP)
        heard()
        press(InputAction.NEXT_TAB)
        heard(UiSound.MOVE)
        press(InputAction.PREV_TAB)
        heard(UiSound.MOVE)
        // the sort menu: opened, moved in, picked
        press(InputAction.NEXT_FILTER)
        heard(UiSound.CONFIRM)
        press(InputAction.DOWN)
        heard(UiSound.MOVE)
        press(InputAction.BACK)
        heard(UiSound.BACK)
        assertTrue("B closed the menu, not the list", state.gamesOpen)
    }

    @Test
    fun eachPanelSortsAndFiltersItsOwnListAndKeepsIt() {
        val played = listOf(
            view(1, GameSource.ANDROID_NATIVE, played = 10L),
            view(2, GameSource.ANDROID_NATIVE, played = 30L),
            view(3, GameSource.ANDROID_NATIVE),
        ).map { it.copy(entry = it.entry.copy(totalPlayMillis = if (it.id == "g1") 9_000L else 1_000L)) } +
            GameView(fakeGame(4).copy(installState = dev.odinportal.lumen.core.library.InstallState.NOT_INSTALLED), null)
        val sections = artBookSections(played)
        val entries = sections.map { it.entry }
        val games = sections.associate { it.entry.key to it.games }
        val state = ArtBookState("all")
        state.sync(entries.map { it.key })
        state.openGames(entries, entries.first { it.key == "all" })
        val act = ArtBookGameActions(play = {}, details = {}, options = {})
        fun press(action: InputAction) = state.handle(action, false, entries, {}, games, act, CollectionOrder.NAME)
        fun shown(key: String = "all") = state.games.shown(key, games.getValue(key)).map { it.id }

        assertEquals(listOf("g1", "g2", "g3", "g4"), shown())
        // R2: the menu, on the order in use (Name); Down, A: Last played
        press(InputAction.NEXT_FILTER)
        assertTrue(state.games.menuOpen)
        assertEquals(0, state.games.menuIndex)
        press(InputAction.DOWN)
        press(InputAction.CONFIRM)
        assertTrue("an order closes the menu", !state.games.menuOpen)
        assertEquals(listOf("g2", "g1"), shown().take(2))
        // Most played, then Installed only (a switch: the menu stays)
        press(InputAction.NEXT_FILTER)
        assertEquals(1, state.games.menuIndex)
        press(InputAction.DOWN)
        press(InputAction.CONFIRM)
        assertEquals("g1", shown().first())
        press(InputAction.NEXT_FILTER)
        repeat(3) { press(InputAction.DOWN) }
        press(InputAction.CONFIRM)
        assertTrue(state.games.menuOpen)
        press(InputAction.BACK)
        assertTrue("g4" !in shown())
        assertEquals(ArtBookListView(CollectionOrder.MOST_PLAYED, installedOnly = true), state.games.view("all"))
        // another panel keeps its own
        assertEquals(ArtBookListView(), state.games.view("source:ANDROID"))
        // the same games give the same list (nothing re-sorted while drawing)
        assertTrue(state.games.shown("all", games.getValue("all")) === state.games.shown("all", games.getValue("all")))
        // and it survives the activity being recreated
        val saved = with(ArtBookState.Saver) { androidx.compose.runtime.saveable.SaverScope { true }.save(state) }!!
        val restored = ArtBookState.Saver.restore(saved)!!
        assertEquals(ArtBookListView(CollectionOrder.MOST_PLAYED, installedOnly = true), restored.games.view("all"))
        assertEquals(ArtBookListView(), restored.games.view("source:ANDROID"))
    }

    @Test
    fun theNewPictureFadesInOverTheOldOneWhichStaysWhole() {
        val held = HeldLayers("a")
        held.show("b")
        // b is loading: a stays whole under it, b unseen
        assertEquals(listOf("a", "b"), held.layers.map { it.key })
        assertEquals(1f, held.layers[0].alpha.value, 0f)
        assertEquals(0f, held.layers[1].alpha.value, 0f)
        // moving on before b loaded: b gives way, a stays
        held.show("c")
        assertEquals(listOf("a", "c"), held.layers.map { it.key })
        // back to a: nothing new to load
        held.show("a")
        assertEquals(listOf("a"), held.layers.map { it.key })
        held.show("d")
        kotlinx.coroutines.runBlocking { held.layers[1].alpha.snapTo(0.5f) }
        // half faded in: it stays (on screen) under the next one
        held.show("e")
        assertEquals(listOf("a", "d", "e"), held.layers.map { it.key })
        kotlinx.coroutines.runBlocking { held.layers[2].alpha.snapTo(1f) }
        held.revealed(held.layers[2])
        assertEquals(listOf("e"), held.layers.map { it.key })
    }

    @Test
    fun cardsAheadAreWarmedBeyondThoseComposed() {
        val warm = artBookWarmIndices(target = 10, count = 100, window = 2..30, ahead = 4)
        assertEquals(setOf(31, 32, 33, 34, 1, 0), warm.toSet())
        // nearest the target first
        assertEquals(listOf(1, 0), warm.filter { it < 2 })
        assertEquals(31, warm.first { it > 30 })
        assertTrue(artBookWarmIndices(0, 0, IntRange.EMPTY).isEmpty())
    }

    private fun holdRight(frames: Int, repeatEvery: Int, sample: (Int) -> Unit) {
        val sections = artBookSections(library + shelf)
        val entries = sections.map { it.entry }
        val games = sections.associate { it.entry.key to it.games }
        val all = games.getValue("all")
        val state = ArtBookState("all", initialOpen = true)
        val focus = ScreenFocus(BackStackEntry(1L, Destination.Home))
        compose.setContent {
            LumenTheme(UiSettings(reducedMotion = false), reducedMotion = false) {
                ArtBookMode(entries, state, focus, onOpen = {}, games = games, actions = actions(ArrayList()))
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        positions.clear()
        for (frame in 0 until frames) {
            if (frame % repeatEvery == 0) compose.runOnUiThread {
                state.games.move("all", all, 1, held = true)
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            }
            compose.mainClock.advanceTimeBy(16)
            positions += state.games.position
            sample(frame)
        }
        compose.mainClock.autoAdvance = true
    }

    private val positions = ArrayList<Float>()

    @Test
    fun holdingADirectionGlidesAtAnEvenSpeed() {
        // each repeat used to start a new eased slide from rest: the strip lurched and braked on every repeat
        holdRight(frames = 90, repeatEvery = 5) {}
        val steps = positions.zipWithNext { a, b -> b - a }
        val steady = steps.subList(30, 75)
        assertTrue("it never stops or goes back: $steady all=$positions", steady.all { it > 0f })
        val ratio = steady.max() / steady.min()
        assertTrue("an even glide, not a lurch each repeat (fastest / slowest frame $ratio): $steady", ratio < 2.5f)
    }

    @Test
    fun cardsAreComposedWellBeforeTheySlideOnScreenWhileHeld() {
        // the cards blanked while held (user recording 2026-12-07): they were composed only as they reached the edge,
        // so their art was still loading as they slid in. They come in composed (and loading) well ahead now.
        val firstSeen = HashMap<String, Int>()
        val cardTag = androidx.compose.ui.test.SemanticsMatcher("card") {
            it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("artbook:card:") == true
        }
        var width = 0f
        var late = ArrayList<String>()
        holdRight(frames = 100, repeatEvery = 5) { frame ->
            if (width == 0f) width = compose.onNodeWithTag(ART_BOOK_FOCUS_KEY).fetchSemanticsNode().boundsInRoot.width
            for (node in compose.onAllNodes(cardTag).fetchSemanticsNodes()) {
                val tag = node.config[SemanticsProperties.TestTag]
                val seen = firstSeen.getOrPut(tag) { frame }
                val onScreen = node.boundsInRoot.left < width
                // composed for at least 300 ms before it showed (cards there from the start excepted)
                if (onScreen && seen > 0 && frame - seen < 19) late += "$tag at frame $frame (composed at $seen)"
            }
        }
        assertTrue("cards came on screen just composed: $late", late.isEmpty())
        assertTrue("the hold went past many cards", firstSeen.size > 20)
    }

    @Test
    fun movingNeverLeavesTheBackdropWithoutAWholePicture() {
        // the flicker (user 2026-12-07): the old art faded out while the new one was still loading, a dip to black on
        // every move. Now the old one stays until the new one has come in over it.
        val games = (1..6).map { view(200 + it, GameSource.ANDROID_NATIVE, hero = null) }
        val sections = artBookSections(games)
        val entries = sections.map { it.entry }
        val byKey = sections.associate { it.entry.key to it.games }
        val all = byKey.getValue("all")
        val state = ArtBookState("all", initialOpen = true)
        val focus = ScreenFocus(BackStackEntry(1L, Destination.Home))
        compose.setContent {
            LumenTheme(UiSettings(reducedMotion = false), reducedMotion = false) {
                ArtBookMode(entries, state, focus, onOpen = {}, games = byKey, actions = actions(ArrayList()))
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { state.games.move("all", all, 1) }
        var both = 0
        repeat(30) {
            compose.mainClock.advanceTimeBy(16)
            val old = compose.onAllNodesWithTag(artBookHeroTag(all[0].id)).fetchSemanticsNodes().size
            val new = compose.onAllNodesWithTag(artBookHeroTag(all[1].id)).fetchSemanticsNodes().size
            assertTrue("a picture on every frame (frame $it)", old + new >= 1)
            if (old == 1 && new == 1) both++
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue("the old picture stayed under the new one while it came in: $both frames", both >= 3)
        compose.onAllNodesWithTag(artBookHeroTag(all[0].id)).assertCountEquals(0)
        compose.onAllNodesWithTag(artBookHeroTag(all[1].id)).assertCountEquals(1)
        // the cards weren't rebuilt by the move: the first one is still there, now unfocused
        compose.onNodeWithTag(artBookCardTag(all[0].id)).assertIsNotSelected()
    }

    @Test
    fun theCardsRunAlongTheBottomUnderTheTitleFactsAndAchievements() {
        val sections = artBookSections(library + shelf)
        val entries = sections.map { it.entry }
        val games = sections.associate { it.entry.key to it.games }
        val android = games.getValue("source:ANDROID")
        val state = ArtBookState("source:ANDROID", initialOpen = true)
        val focus = ScreenFocus(BackStackEntry(1L, Destination.Home))
        // only the first game has achievements
        val extras = ArtBookGameExtras(
            achievements = { game, modifier ->
                if (game.value?.id == android[0].id) Box(modifier.testTag("achievements").size(100.dp, 40.dp))
            },
        )
        compose.setContent {
            LumenTheme(UiSettings(reducedMotion = true), reducedMotion = true) {
                ArtBookMode(entries, state, focus, onOpen = {}, games = games, actions = actions(ArrayList()), extras = extras)
            }
        }
        compose.waitForIdle()
        val screen = compose.onNodeWithTag(ART_BOOK_FOCUS_KEY).fetchSemanticsNode().boundsInRoot
        val card = compose.onNodeWithTag(artBookCardTag(android[0].id)).fetchSemanticsNode().boundsInRoot
        assertTrue("cards in the lower half: $card in $screen", card.center.y > screen.height * 0.5f)
        assertTrue("a clear band above the button guide: $card", card.bottom < screen.height * 0.85f)
        val title = compose.onNodeWithTag(ART_BOOK_TITLE_TAG).fetchSemanticsNode().boundsInRoot
        assertTrue("title at the top left: $title", title.top < screen.height * 0.3f && title.left < screen.width * 0.35f)
        assertTrue("title right of the spine", title.left > ArtBookListLayout(screen.width, screen.height).spineBox * 0.8f)
        val facts = compose.onNodeWithTag(ART_BOOK_FACTS_TAG).fetchSemanticsNode().boundsInRoot
        // the title's figures and description under it, lined up with it (user, 2026-12-07 draft)
        assertTrue("facts under the title: $facts, title $title", facts.top >= title.bottom && kotlin.math.abs(facts.left - title.left) < 2f)
        val trophies = compose.onNodeWithTag("achievements").fetchSemanticsNode().boundsInRoot
        assertTrue("achievements at the top right: $trophies", trophies.right > screen.width * 0.85f && trophies.top < screen.height * 0.3f)
        compose.onNodeWithTag(ART_BOOK_COUNT_TAG).assertExists()
        // a game without them: none
        compose.runOnUiThread { state.games.move("source:ANDROID", android, 1) }
        compose.waitForIdle()
        compose.onNodeWithTag("achievements").assertDoesNotExist()
    }

    private fun logoLabel(): String? =
        compose.onNodeWithTag(ART_BOOK_LOGO_TAG, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
}
