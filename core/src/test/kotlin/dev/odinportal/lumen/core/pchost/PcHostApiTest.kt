package dev.odinportal.lumen.core.pchost

import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.Integrations
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The host's answers, in the shapes recorded from a real Apollo-based host (Vibepollo 2.18.9, 2026-12-06) and from
 * Sunshine's and Apollo's sources. Names, ids and uuids are made up; no login is in here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PcHostApiTest {
    @Test
    fun serverInfoGivesTheNameAndUniqueId() {
        val info = PcHostApi.parseServerInfo(SERVERINFO)!!
        assertEquals("gaming-pc", info.hostName)
        assertEquals(HOST_UUID, info.uniqueId)
        assertEquals("SUNSHINE_SERVER_FREE", info.state)
    }

    @Test
    fun anAnswerWithoutUniqueIdIsNoHost() {
        assertNull(PcHostApi.parseServerInfo("<html><body>router</body></html>"))
        assertNull(PcHostApi.parseServerInfo("<root><hostname>x</hostname><uniqueid></uniqueid></root>"))
    }

    @Test
    fun apolloStyleAppsCarryIdsAndUuids() {
        val apps = PcHostApi.parseApps(APOLLO_APPS)
        assertEquals(HOST_UUID, apps.hostUuid)
        assertEquals("gaming-pc", apps.hostName)
        assertEquals(listOf("Desktop", "Playnite (Fullscreen)", "Sleep PC", "Shutdown PC", "Remote Input", "Remote Monitor", "Hades II", "Portal 2"), apps.apps.map { it.name })
        val hades = apps.apps.first { it.name == "Hades II" }
        assertEquals("1200000001", hades.id)
        assertEquals("AAAAAAAA-0000-4000-8000-000000000007", hades.uuid)
        assertEquals(listOf("steam://rungameid/1145350"), hades.detached)
        assertNull(hades.lumenSteamAppId)
        val portal = apps.apps.first { it.name == "Portal 2" }
        assertEquals(620, portal.lumenSteamAppId)
        assertTrue(apps.apps.first { it.name == "Remote Input" }.remoteSession)
    }

    @Test
    fun sunshineStyleAppsHaveNoIds() {
        val apps = PcHostApi.parseApps(SUNSHINE_APPS)
        assertNull(apps.hostUuid)
        assertEquals(listOf("Desktop", "Steam Big Picture", "Cyberpunk 2077"), apps.apps.map { it.name })
        apps.apps.forEach { assertNull(it.id) }
        assertEquals("\"C:\\Games\\Cyberpunk 2077\\bin\\x64\\Cyberpunk2077.exe\"", apps.apps.last().cmd)
    }

    @Test
    fun aBrokenAnswerIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { PcHostApi.parseApps("<html>login</html>") }
        assertThrows(IllegalArgumentException::class.java) { PcHostApi.parseApps("{\"status\":false}") }
    }

    @Test
    fun theDefaultUtilityAppsAreLeftOutAndGamesAreNot() {
        val apps = PcHostApi.parseApps(APOLLO_APPS).apps.associateBy { it.name }
        for (name in listOf("Desktop", "Playnite (Fullscreen)", "Sleep PC", "Shutdown PC", "Remote Input", "Remote Monitor")) {
            assertTrue(name, HostAppRules.isUtility(apps.getValue(name)))
        }
        assertFalse(HostAppRules.isUtility(apps.getValue("Hades II")))
        assertFalse(HostAppRules.isUtility(apps.getValue("Portal 2")))
        val sunshine = PcHostApi.parseApps(SUNSHINE_APPS).apps.associateBy { it.name }
        assertTrue(HostAppRules.isUtility(sunshine.getValue("Steam Big Picture")))
        assertFalse(HostAppRules.isUtility(sunshine.getValue("Cyberpunk 2077")))
    }

    @Test
    fun onlyNamesAddedAfterTheStoredRulesHideAgain() {
        fun app(name: String) = HostApp(name, "1", null, null, emptyList(), remoteSession = false, lumenSteamAppId = null)
        assertTrue(HostAppRules.isUtility(app("Lossless Scaling")))
        assertTrue(HostAppRules.addedSince(0, app("Lossless Scaling")))
        assertFalse(HostAppRules.addedSince(0, app("Desktop")))
        assertFalse(HostAppRules.addedSince(HostAppRules.VERSION, app("Wallpaper Engine")))
    }

    @Test
    fun heuristicsCatchRenamedPowerAppsButNeverLumensOwn() {
        fun app(name: String, cmd: String? = null, detached: List<String> = emptyList(), marker: Int? = null) =
            HostApp(name, null, null, cmd, detached, remoteSession = false, lumenSteamAppId = marker)
        assertTrue(HostAppRules.isUtility(app("Turn off", cmd = "shutdown /s /t 0")))
        assertTrue(HostAppRules.isUtility(app("Nap", cmd = "rundll32.exe powrprof.dll,SetSuspendState 0,1,0")))
        assertTrue(HostAppRules.isUtility(app("BP", detached = listOf("steam://open/bigpicture"))))
        assertFalse(HostAppRules.isUtility(app("Shutdown Simulator", cmd = "\"C:\\Games\\shutdown-sim.exe\"")))
        assertFalse(HostAppRules.isUtility(app("Desktop", marker = 42)))
    }

    @Test
    fun aHostAppWithIdIsTheSameGameAsItsMoonlightPin() {
        val app = PcHostApi.parseApps(APOLLO_APPS).apps.first { it.name == "Hades II" }
        val game = PcHostApi.game(HOST_UUID, "gaming-pc", app)
        assertEquals("moonlight:$HOST_UUID:1200000001", game.id)
        assertEquals(GameSource.MOONLIGHT, game.source)
        assertEquals(Integrations.MOONLIGHT_TRAMPOLINE, game.componentClass)
        assertEquals(HOST_UUID, game.launchExtras[Integrations.MOONLIGHT_EXTRA_UUID])
        assertEquals("gaming-pc", game.launchExtras[Integrations.MOONLIGHT_EXTRA_NAME])
        assertEquals("1200000001", game.launchExtras[Integrations.MOONLIGHT_EXTRA_APP_ID])
        assertEquals("Hades II", game.launchExtras[Integrations.MOONLIGHT_EXTRA_APP_NAME])
        assertEquals(HOST_UUID, game.launchExtras[PcHostApi.EXTRA_HOST])
    }

    @Test
    fun aHostAppWithoutIdIsLaunchedByName() {
        val app = PcHostApi.parseApps(SUNSHINE_APPS).apps.last()
        val game = PcHostApi.game(HOST_UUID, "gaming-pc", app)
        assertNull(game.launchExtras[Integrations.MOONLIGHT_EXTRA_APP_ID])
        assertEquals("Cyberpunk 2077", game.launchExtras[Integrations.MOONLIGHT_EXTRA_APP_NAME])
        assertTrue(game.id.startsWith("moonlight:$HOST_UUID:name-"))
        assertEquals(game.id, PcHostApi.game(HOST_UUID, "gaming-pc", app).id)
        assertNull(game.artwork.coverUri)
    }

    @Test
    fun addressesAreParsedWithTheirPorts() {
        assertEquals(HostAddress("192.168.1.20"), HostAddress.parse(" 192.168.1.20 "))
        assertEquals(HostAddress("192.168.1.20"), HostAddress.parse("https://192.168.1.20:47990/apps"))
        assertEquals(HostAddress("gaming-pc.local", 48989), HostAddress.parse("gaming-pc.local:48989"))
        assertEquals(HostAddress("fe80::1", 47989), HostAddress.parse("[fe80::1]:47989"))
        assertEquals("[fe80::1]", HostAddress("fe80::1").text)
        assertEquals("https://192.168.1.20:47990/api/apps", HostAddress("192.168.1.20").url("/api/apps"))
        assertNull(HostAddress.parse(""))
        assertNull(HostAddress.parse("my pc"))
        assertNull(HostAddress.parse("pc:notaport"))
        assertNull(HostAddress.parse("pc:70000"))
    }

    @Test
    fun onlyLocalAddressesCountAsTheLan() {
        for (host in listOf("192.168.1.20", "10.0.0.5", "172.20.1.1", "169.254.3.4", "127.0.0.1", "100.101.102.103", "fe80::1", "fd12::5", "gaming-pc", "gaming-pc.local", "pc.lan")) {
            assertTrue(host, HostAddress.isLocal(host))
        }
        for (host in listOf("8.8.8.8", "172.32.0.1", "example.com", "2001:4860::8888")) {
            assertFalse(host, HostAddress.isLocal(host))
        }
    }

    companion object {
        const val HOST_UUID = "11111111-2222-3333-4444-555555555555"

        val SERVERINFO = """<?xml version="1.0" encoding="utf-8"?>
<root status_code="200"><hostname>gaming-pc</hostname><appversion>7.1.431.-1</appversion><GfeVersion>3.23.0.74</GfeVersion><uniqueid>$HOST_UUID</uniqueid><HttpsPort>47984</HttpsPort><ExternalPort>47989</ExternalPort><mac>00:00:00:00:00:00</mac><PairStatus>0</PairStatus><currentgame>0</currentgame><currentgameuuid/><state>SUNSHINE_SERVER_FREE</state></root>"""

        /** GET /api/apps from an Apollo-based host: ids and indexes added by the host, apps.json fields as they are. */
        val APOLLO_APPS = """{"apps":[
{"allow-client-commands":true,"id":"900000001","image-path":"desktop.png","image-version":"1-0","index":0,"name":"Desktop","uuid":"AAAAAAAA-0000-4000-8000-000000000001"},
{"auto-detach":true,"exit-timeout":10,"id":"900000002","image-path":"playnite_boxart.png","image-version":"1-0","index":1,"name":"Playnite (Fullscreen)","playnite-fullscreen":true,"uuid":"AAAAAAAA-0000-4000-8000-000000000002","wait-all":true},
{"auto-detach":true,"cmd":"powershell -NoProfile -File \"C:\\Scripts\\sleep-pc.ps1\"","exit-timeout":5,"id":"900000003","image-version":"1-0","index":2,"name":"Sleep PC","uuid":"AAAAAAAA-0000-4000-8000-000000000003","wait-all":false},
{"cmd":"shutdown /s /t 5","id":"900000004","image-version":"1-0","index":3,"name":"Shutdown PC","uuid":"AAAAAAAA-0000-4000-8000-000000000004"},
{"id":"900000005","image-path":"remote-session/remote-input.png","image-version":"1-0","index":4,"name":"Remote Input","remote-session":"input","uuid":"AAAAAAAA-0000-4000-8000-000000000005"},
{"id":"900000006","image-path":"remote-session/remote-monitor.png","image-version":"1-0","index":5,"name":"Remote Monitor","remote-session":"monitor","uuid":"AAAAAAAA-0000-4000-8000-000000000006"},
{"detached":["steam://rungameid/1145350"],"id":"1200000001","image-version":"1-0","index":6,"name":"Hades II","uuid":"AAAAAAAA-0000-4000-8000-000000000007"},
{"detached":["steam://rungameid/620"],"id":"1200000002","image-version":"3297607368-unavailable","index":7,"lumen-steam-appid":"620","name":"Portal 2","uuid":"AAAAAAAA-0000-4000-8000-000000000008"}
],"current_app":"","env":{},"host_name":"gaming-pc","host_uuid":"$HOST_UUID","restorable-system-apps":[],"version":2}"""

        /** GET /api/apps from Sunshine: apps.json as it is (no ids), legacy string booleans converted. */
        val SUNSHINE_APPS = """{"env":{"PATH":"$(PATH)"},"apps":[
{"name":"Desktop","image-path":"desktop.png"},
{"name":"Steam Big Picture","detached":["steam://open/bigpicture"],"prep-cmd":[{"do":"","undo":"steam://close/bigpicture","elevated":false}],"image-path":"steam.png","auto-detach":true},
{"name":"Cyberpunk 2077","cmd":"\"C:\\Games\\Cyberpunk 2077\\bin\\x64\\Cyberpunk2077.exe\"","working-dir":"","exclude-global-prep-cmd":false,"elevated":false,"auto-detach":true,"wait-all":true,"exit-timeout":5,"image-path":"C:\\covers\\cp77.png"}
]}"""
    }
}
