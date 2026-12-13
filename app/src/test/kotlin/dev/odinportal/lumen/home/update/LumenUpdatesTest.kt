package dev.odinportal.lumen.home.update

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class LumenUpdatesTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun onlyTheNumbersDecideWhatIsNewer() {
        assertTrue(isNewerVersion("0.2.0", "0.1.0-m1-dev"))
        assertTrue(isNewerVersion("v0.1.1", "0.1.0"))
        assertTrue(isNewerVersion("1.0", "0.9.9"))
        assertFalse(isNewerVersion("0.1.0", "0.1.0-m1"))
        assertFalse(isNewerVersion("0.1.0", "0.2.0"))
    }

    @Test
    fun aReleaseReadsItsTagNotesAndApk() {
        val json = """{"tag_name":"v0.2.0","body":"## New\n- **Store**: free games\n- See [notes](https://x)","assets":[
            {"name":"notes.txt","browser_download_url":"https://github.com/mattxslv/Lumen/releases/download/v0.2.0/notes.txt"},
            {"name":"Lumen-0.2.0.apk","browser_download_url":"https://github.com/mattxslv/Lumen/releases/download/v0.2.0/Lumen-0.2.0.apk"}]}"""
        val release = parseRelease(json)!!
        assertEquals("0.2.0", release.version)
        assertEquals("https://github.com/mattxslv/Lumen/releases/download/v0.2.0/Lumen-0.2.0.apk", release.apkUrl)
        assertEquals("New\n• Store: free games\n• See notes", plainNotes(release.notes))
    }

    @Test
    fun anApkOffGitHubIsNotTaken() {
        val json = """{"tag_name":"v0.2.0","body":"","assets":[{"name":"Lumen.apk","browser_download_url":"https://example.com/Lumen.apk"}]}"""
        assertNull(parseRelease(json)!!.apkUrl)
        assertEquals("Fixes and improvements.", plainNotes(""))
    }

    @Test
    fun theDailyCheckTellsEachVersionOnce() = runTest {
        val state = folder.newFile("update-check.txt").apply { delete() }
        var now = 100L * 24 * 60 * 60_000L
        var told = 0
        val release = LumenRelease("0.2.0", "", null)
        val io = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)
        fun check() = UpdateCheck(this, { ReleaseLookup.Found(release) }, "0.1.0", state, clock = { now }, io = io)
        check().later { told++ }
        advanceUntilIdle()
        assertEquals(1, told)
        now += 21 * 60 * 60_000L
        val second = check()
        second.later { told++ }
        advanceUntilIdle()
        assertEquals("the same version isn't told twice", 1, told)
        assertEquals("but the menu still offers it", release, second.available.value)
        now += 60_000L
        val soon = check()
        soon.later { told++ }
        advanceUntilIdle()
        assertNull("not looked again within the day", soon.available.value)
    }

    @Test
    fun withUpdateNotificationsOffTheDailyCheckLooksNothingUp() = runTest {
        val state = folder.newFile("off.txt").apply { delete() }
        var fetched = 0
        var told = 0
        val io = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)
        val check = UpdateCheck(this, { fetched++; ReleaseLookup.Found(LumenRelease("0.2.0", "", null)) }, "0.1.0", state, clock = { 100L * 24 * 60 * 60_000L }, io = io)
        check.later(allowed = { false }) { told++ }
        advanceUntilIdle()
        assertEquals(0, fetched)
        assertEquals(0, told)
        assertFalse("no day is marked as checked", state.exists())
    }

    @Test
    fun checkingNowSaysWhatItFound() = runTest {
        val state = folder.newFile("s.txt")
        suspend fun check(lookup: ReleaseLookup) = UpdateCheck(this, { lookup }, "0.1.0", state).checkNow()
        assertEquals(UpdateStatus.UpToDate, check(ReleaseLookup.Found(LumenRelease("0.1.0", "", null))))
        val newer = LumenRelease("0.3.0", "", null)
        assertEquals(UpdateStatus.Available(newer), check(ReleaseLookup.Found(newer)))
        assertEquals(UpdateStatus.NothingPublished, check(ReleaseLookup.NothingPublished))
        assertEquals(UpdateStatus.SourceUnavailable, check(ReleaseLookup.SourceUnavailable))
        assertEquals(UpdateStatus.Offline, check(ReleaseLookup.Offline))
        assertEquals(UpdateStatus.RateLimited, check(ReleaseLookup.RateLimited))
        assertEquals(UpdateStatus.Failed("x"), check(ReleaseLookup.Failed("x")))
        val thrown = UpdateCheck(this, { throw IllegalStateException("boom") }, "0.1.0", state).checkNow()
        assertTrue("a crash in the source is a failure, not a crash", thrown is UpdateStatus.Failed)
    }

    @Test
    fun aDailyCheckThatFailsShowsNothing() = runTest {
        val state = folder.newFile("d.txt").apply { delete() }
        var told = 0
        val check = UpdateCheck(this, { ReleaseLookup.SourceUnavailable }, "0.1.0", state)
        check.later { told++ }
        advanceUntilIdle()
        assertEquals(0, told)
        assertNull(check.available.value)
    }

    @Test
    fun aRepositoryWithoutReleasesIsNothingPublished() = runTest {
        val asked = mutableListOf<String>()
        val source = GitHubReleaseSource("ua", "me/app") { url ->
            asked += url
            if (url.endsWith("/releases/latest")) HttpAnswer(404) else HttpAnswer(200, body = "{}")
        }
        assertEquals(ReleaseLookup.NothingPublished, source.latest())
        assertEquals(listOf("https://api.github.com/repos/me/app/releases/latest", "https://api.github.com/repos/me/app"), asked)
    }

    @Test
    fun defaultSourceChecksThisProjectsReleases() = runTest {
        val asked = mutableListOf<String>()
        val source = GitHubReleaseSource("ua", get = { url ->
            asked += url
            HttpAnswer(200, body = """{"tag_name":"v3.1.0","assets":[]}""")
        })
        assertTrue(source.latest() is ReleaseLookup.Found)
        assertEquals(listOf("https://api.github.com/repos/JohnBarbounis/Lumen/releases/latest"), asked)
    }

    @Test
    fun aRepositoryThatCantBeSeenIsUnavailable() = runTest {
        // a private or not yet published repository: GitHub answers 404 to both
        val source = GitHubReleaseSource("ua", "me/app") { HttpAnswer(404) }
        assertEquals(ReleaseLookup.SourceUnavailable, source.latest())
    }

    @Test
    fun aPublishedReleaseIsFound() = runTest {
        val json = """{"tag_name":"v0.2.0","body":"","assets":[]}"""
        val source = GitHubReleaseSource("ua", "me/app") { HttpAnswer(200, body = json) }
        assertEquals(ReleaseLookup.Found(LumenRelease("0.2.0", "", null)), source.latest())
        val noTag = GitHubReleaseSource("ua", "me/app") { HttpAnswer(200, body = "{}") }
        assertTrue(noTag.latest() is ReleaseLookup.Failed)
        val garbage = GitHubReleaseSource("ua", "me/app") { HttpAnswer(200, body = "<html>") }
        assertTrue(garbage.latest() is ReleaseLookup.Failed)
    }

    @Test
    fun httpErrorsMapToTheirCause() = runTest {
        assertEquals(ReleaseLookup.RateLimited, GitHubReleaseSource.httpFailure(HttpAnswer(403, rateLimitRemaining = "0")))
        assertEquals(ReleaseLookup.RateLimited, GitHubReleaseSource.httpFailure(HttpAnswer(429)))
        assertEquals(ReleaseLookup.Failed("GitHub answered with error 403."), GitHubReleaseSource.httpFailure(HttpAnswer(403, rateLimitRemaining = "12")))
        assertEquals(ReleaseLookup.Failed("GitHub isn't answering right now. Try again later."), GitHubReleaseSource.httpFailure(HttpAnswer(503)))
        val repoError = GitHubReleaseSource("ua", "me/app") { url -> if (url.endsWith("latest")) HttpAnswer(404) else HttpAnswer(500) }
        assertTrue(repoError.latest() is ReleaseLookup.Failed)
    }

    @Test
    fun noRouteToGitHubIsOffline() = runTest {
        assertEquals(ReleaseLookup.Offline, GitHubReleaseSource("ua", "me/app") { throw java.net.UnknownHostException("api.github.com") }.latest())
        assertEquals(ReleaseLookup.Offline, GitHubReleaseSource.connectionFailure(java.net.ConnectException()))
        assertTrue(GitHubReleaseSource.connectionFailure(java.net.SocketTimeoutException()) is ReleaseLookup.Failed)
        assertTrue(GitHubReleaseSource.connectionFailure(javax.net.ssl.SSLHandshakeException("x")) is ReleaseLookup.Failed)
    }

    @Test
    fun eachResultHasAShortHonestNotice() {
        assertNull(updateNotice(UpdateStatus.Available(LumenRelease("0.2.0", "", null)), "0.1.0"))
        assertEquals(UpdateNotice("Lumen 0.1.0", "Up to date", error = false), updateNotice(UpdateStatus.UpToDate, "0.1.0"))
        val nothing = updateNotice(UpdateStatus.NothingPublished, "0.1.0")!!
        assertEquals("No updates yet", nothing.body)
        assertFalse("nothing published is normal, not an error", nothing.error)
        assertEquals(UpdateNotice("Update check", "Release source unavailable", true), updateNotice(UpdateStatus.SourceUnavailable, "0.1.0"))
        assertEquals("No internet connection", updateNotice(UpdateStatus.Offline, "0.1.0")!!.body)
        assertTrue(updateNotice(UpdateStatus.Offline, "0.1.0")!!.error)
        assertTrue(updateNotice(UpdateStatus.RateLimited, "0.1.0")!!.body.contains("hour"))
        assertEquals("Couldn't check", updateNotice(UpdateStatus.Failed("GitHub answered with error 418."), "0.1.0")!!.body)
        listOf(
            UpdateStatus.UpToDate, UpdateStatus.NothingPublished, UpdateStatus.SourceUnavailable, UpdateStatus.Offline,
            UpdateStatus.RateLimited,
        ).forEach { status ->
            val notice = updateNotice(status, "0.1.0")!!
            assertFalse("no \"Couldn't check\" for $status unless it really failed", status != UpdateStatus.RateLimited && notice.title.startsWith("Couldn't"))
        }
    }
}
