package dev.odinportal.lumen.home.shell

import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProfilesTest {
    @Test
    fun aSavedAnimatedAvatarKeepsItsPictureNowItShipsAsWebp() {
        val saved = ProfileBook(
            listOf(
                Profile("a", "Matt", emptySet(), HomeMode.SPOTLIGHT, avatar = "avatars/gon.gif"),
                Profile("b", "Ana", emptySet(), HomeMode.SPOTLIGHT, avatar = "avatars/00000-00001.jpg"),
                Profile("c", "Kim", emptySet(), HomeMode.SPOTLIGHT, avatar = "/data/avatars/kept/picture-1.gif"),
            ),
            activeId = "a",
        ).toJson()
        val read = ProfileBook.fromJson(saved).profiles.map { it.avatar }
        assertEquals(listOf("avatars/gon.webp", "avatars/00000-00001.jpg", "/data/avatars/kept/picture-1.gif"), read)
    }

    @Test
    fun everyBuiltInAvatarFileExists() {
        val dir = java.io.File("src/main/assets/third_party/avatars")
        val files = dir.list().orEmpty().toSet()
        assertTrue(files.isNotEmpty())
        assertTrue("no built-in GIF is left for the WebP mapping to miss", files.none { it.endsWith(".gif") })
        for (name in listOf("bleach-kurosaki-ichigo", "gon", "guts-rage", "hunter-x-hunter", "sad-cry")) {
            assertTrue("$name.webp ships", "$name.webp" in files)
            assertEquals("avatars/$name.webp", ProfileBook.currentBuiltInAvatar("avatars/$name.gif"))
        }
    }

    @Test
    fun theBookReadsBackAsItWasWritten() {
        val book = ProfileBook(
            listOf(
                Profile("a", "Matt", setOf("g1", "g2"), HomeMode.SHELF),
                Profile("b", "Ana", emptySet(), HomeMode.SPOTLIGHT),
            ),
            activeId = "b",
            askAtStart = false,
        )
        assertEquals(book, ProfileBook.fromJson(book.toJson()))
        assertNull("a missing active profile signs no one in", ProfileBook.fromJson(book.copy(activeId = "gone").toJson()).activeId)
    }

    @Test
    fun eachPersonKeepsTheirFavouritesAndView() = runTest {
        val shell = FakeShell(listOf(fakeGame(1), fakeGame(2), fakeGame(3)), backgroundScope)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
        val profiles = controller.profiles
        shell.library.setFavourite("g1", true)
        shell.preferences.setHomeMode(HomeMode.SHELF)

        profiles.add("Ana")
        assertEquals("Ana", profiles.active?.name)
        assertFalse("a new person starts without favourites", shell.library.games.value.first { it.id == "g1" }.isFavourite)
        shell.library.setFavourite("g3", true)

        val first = profiles.book.profiles.first { it.name == "Player 1" }
        profiles.switchTo(first.id)
        assertEquals(HomeMode.SHELF, shell.preferences.homeMode.value)
        assertTrue(shell.library.games.value.first { it.id == "g1" }.isFavourite)
        assertFalse(shell.library.games.value.first { it.id == "g3" }.isFavourite)

        val ana = profiles.book.profiles.first { it.name == "Ana" }
        assertEquals("Ana's favourites were kept when she left", setOf("g3"), ana.favourites)
        assertTrue("two people: Who's playing? at start", profiles.askAtStart)
    }

    @Test
    fun removingTheSignedInPersonSignsTheNextIn() = runTest {
        val shell = FakeShell(listOf(fakeGame(1)), backgroundScope)
        val profiles = ShellController(shell.deps, startWithOnboarding = false).profiles
        profiles.add("Ana")
        val ana = profiles.active!!
        profiles.remove(ana.id)
        assertEquals("Player 1", profiles.active?.name)
        assertEquals(1, profiles.book.profiles.size)
        assertFalse(profiles.askAtStart)
    }

    @Test
    fun someoneNewIsCreatedOnlyAtTheLastStep() = runTest {
        val shell = FakeShell(listOf(fakeGame(1)), backgroundScope)
        val profiles = ShellController(shell.deps, startWithOnboarding = false).profiles
        profiles.startDraft("Ana")
        profiles.setAvatar(ProfileManager.DRAFT_ID, "avatars/cat.png")
        assertTrue("nothing is saved while the steps run", profiles.book.profiles.isEmpty())
        profiles.createFromDraft()
        assertNull(profiles.draft)
        assertEquals("Ana", profiles.active?.name)
        assertEquals("avatars/cat.png", profiles.active?.avatar)
    }

    @Test
    fun droppingTheDraftSavesNothing() = runTest {
        val shell = FakeShell(listOf(fakeGame(1)), backgroundScope)
        val profiles = ShellController(shell.deps, startWithOnboarding = false).profiles
        profiles.startDraft("Ana")
        profiles.dropDraft()
        assertNull(profiles.draft)
        assertTrue(profiles.book.profiles.isEmpty())
    }
}
