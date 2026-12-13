package dev.odinportal.lumen.home.report

import android.app.Application
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.metadata.CredentialState
import dev.odinportal.lumen.core.retro.RaAccountState
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.core.steam.SteamAccountState
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.privileged.PrivilegedState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ProblemReportTest {
    private val env = ReportEnvironment(
        versionName = "1.2.0-dev", versionCode = 12, buildType = "debug", packageName = "dev.odinportal.lumen.home.dev",
        manufacturer = "AYN", model = "Odin3", androidRelease = "15", sdk = 35, buildDisplay = "Odin3Portal_V1.0.0.256",
        fingerprint = "AYN/odin3/odin3:15/AQ3A/256:user/release-keys", screenWidthPx = 1920, screenHeightPx = 1080, densityDpi = 320,
    )

    private fun game(id: String, title: String, source: GameSource) = GameEntry(
        id = id, title = title, packageName = "com.example.$id", component = null, source = source,
        lastPlayedAtMillis = null, totalPlayMillis = 0L,
    )

    private val secrets = listOf(
        "Hollow Knight Silksong", "Elden Ring", "Celeste Farewell", "Secret Hidden Game",
        "gaben_account", "76561198000000001", "ra_player_99", "Matthew", "Kiddo",
        "player@example.com", "STEAMGRIDDBKEY0123456789abcdef", "192.168.0.185", "/storage/emulated/0/Users/matth/roms",
        "content://com.android.externalstorage.documents/tree/primary%3Amatth", "4821",
        "abcdefabcdefabcdefabcdefabcdefab", "HomeWifi5G", "a4:5e:60:c2:11:9b", "fe80::1c2b:3cff:fe4d:5e6f", "2001:db8:85a3::8a2e:370:7334",
        "secretrefresh", "Roms/Matthew", "C:\\Users\\matth", "DEADBEEFDEADBEEFDEADBEEFDEADBEEF", "0123456789ABCDEF0123456789ABCDEF",
        "abc.def", "cookieval", "nonceval", "sessval", "eyJhbGciOiJFZERTQSJ9.eyJzdWIiOiI3In0.c2ln",
    )

    private fun state() = ProblemReportState(
        settings = UiSettings(oledBlack = true),
        changedSettings = setOf("oled_black", "swap_ab"),
        games = listOf(
            game("a", "Hollow Knight Silksong", GameSource.GAMENATIVE),
            game("b", "Elden Ring", GameSource.GAMENATIVE),
            game("c", "Celeste Farewell", GameSource.EMULATION),
        ),
        hiddenGames = 1,
        steam = SteamAccountState.SignedIn(accountName = "gaben_account", steamId = "76561198000000001", gameCount = 2),
        retro = RaAccountState.SignedIn("ra_player_99"),
        steamGridDbKey = CredentialState.PRESENT,
        steamWebApiKey = CredentialState.PRESENT,
        customArtServer = true,
        downloadAlerts = false,
        shizuku = PrivilegedState.Failed("binder died for Matthew at 192.168.0.185"),
        loadingScreenService = true,
        usageAccess = false,
        lumenIsHome = true,
        privateValues = listOf("Matthew", "Kiddo", "Secret Hidden Game"),
    )

    private val log = listOf(
        "10:00:00 W LumenStore: Store details failed for Elden Ring",
        "10:00:01 W LumenArt: token STEAMGRIDDBKEY0123456789abcdef refused for player@example.com",
        "10:00:02 W LumenNet: no route to 192.168.0.185 from /storage/emulated/0/Users/matth/roms",
        "10:00:03 W LumenSteam: owned games of 76561198000000001 (gaben_account) failed",
        "10:00:04 W LumenRa: ra_player_99 signed out",
        "10:00:05 W LumenProfiles: Matthew switched to Kiddo, PIN 4821 wrong",
        "10:00:06 W LumenCaptures: no access to content://com.android.externalstorage.documents/tree/primary%3Amatth",
        "10:00:07 W LumenMusic: Secret Hidden Game and Hollow Knight Silksong songs failed (IOException)",
        "10:00:08 E LumenCover: launch cover: the game did not start",
        "10:00:09 W LumenRa: RetroAchievements refused key=abcdefabcdefabcdefabcdefabcdefab",
        "10:00:10 W LumenNet: offline on SSID HomeWifi5G (a4:5e:60:c2:11:9b, fe80::1c2b:3cff:fe4d:5e6f, 2001:db8:85a3::8a2e:370:7334)",
        "10:00:11 W LumenSteam: refresh_token: secretrefresh rejected",
        "10:00:12 W LumenRoms: folder primary:Roms/Matthew from C:\\Users\\matth\\roms unreadable",
        "10:00:13 W LumenSteam: unlocks with DEADBEEFDEADBEEFDEADBEEFDEADBEEF refused",
        "10:00:14 W LumenSteam: pasted 0123456789ABCDEF0123456789ABCDEF",
        "10:00:15 W LumenSteam: steamLoginSecure=abc.def Set-Cookie: cookieval nonce nonceval sessionid=sessval",
        "10:00:16 W LumenSteam: renewal answered eyJhbGciOiJFZERTQSJ9.eyJzdWIiOiI3In0.c2ln",
    )

    private val crash = """
        time=1733400000000 thread=main
        java.lang.IllegalStateException
          at dev.odinportal.lumen.home.shell.ShellController.reportProblem:120
    """.trimIndent()

    @Test
    fun `the report keeps names, ids, keys, addresses, paths and titles out`() {
        val report = ProblemReport.build(env, state(), log, crash)
        secrets.forEach { secret -> assertFalse("leaked $secret:\n$report", report.contains(secret, ignoreCase = true)) }
        assertFalse(report.contains("matth", ignoreCase = true))
    }

    @Test
    fun `the report says what helps`() {
        val report = ProblemReport.build(env, state(), log, crash)
        listOf(
            "Lumen: 1.2.0-dev (12), debug, dev.odinportal.lumen.home.dev",
            "Device: AYN Odin3",
            "Android: 15 (SDK 35), Odin3Portal_V1.0.0.256",
            "Fingerprint: AYN/odin3/odin3:15/AQ3A/256:user/release-keys",
            "Screen: 1920x1080, 320 dpi",
            "Changed settings: oled_black, swap_ab",
            "Games: Android 0, GameNative 2, Moonlight 0, DroidDeck 0, ROMs 1; hidden 1",
            "Steam yes", "RetroAchievements yes", "Steam Web API key yes", "SteamGridDB key yes", "own art server yes", "GameNative alerts no",
            "Shizuku failed", "loading screen service yes", "usage access no", "Lumen is home yes",
            "time=2024-12-05T12:00:00Z thread=main",
            "java.lang.IllegalStateException",
            "E LumenCover: launch cover: the game did not start",
        ).forEach { assertTrue("missing $it:\n$report", report.contains(it)) }
    }

    @Test
    fun `a long log keeps the newest lines and the report stays under 4 KB`() {
        val long = (1..200).map { "10:00:00 W LumenTag: warning number $it ".padEnd(150, 'x') }
        val report = ProblemReport.build(env, state(), long, crash.repeat(20))
        assertTrue(report.length < 4_096)
        assertTrue(report.contains("warning number 200 "))
        assertFalse(report.contains("warning number 100 "))
    }

    @Test
    fun `Report a problem copies the report and offers GitHub's issues`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        try {
            val shell = FakeShell(games = listOf(fakeGame(1), fakeGame(2, GameSource.MOONLIGHT)), scope = scope)
            val controller = ShellController(shell.deps, startWithOnboarding = false)
            controller.reportProblem(setOf("oled_black"))
            val copied = shell.systemActions.clipboard.single()
            assertTrue(copied.startsWith("Lumen problem report"))
            assertTrue(copied.contains("Changed settings: oled_black"))
            assertTrue(copied.contains("Android 1, GameNative 0, Moonlight 1"))
            assertFalse(copied.contains("Game 1"))
            val dialog = controller.dialog!!
            assertEquals("Report copied", dialog.title)
            assertTrue(dialog.body.contains(ISSUES_LABEL))
            dialog.answer(yes = true)
            assertEquals(listOf(ISSUES_URL), shell.systemActions.openedUrls)
        } finally {
            scope.cancel()
        }
    }
}
