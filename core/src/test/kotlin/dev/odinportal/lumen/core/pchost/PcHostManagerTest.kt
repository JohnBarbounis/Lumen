package dev.odinportal.lumen.core.pchost

import dev.odinportal.lumen.core.library.DiscoveredGame
import dev.odinportal.lumen.core.metadata.Sealed
import dev.odinportal.lumen.core.metadata.SealedStorage
import dev.odinportal.lumen.core.metadata.SecretCipher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PcHostManagerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val address = HostAddress("192.168.1.20")
    private val cert = byteArrayOf(1, 2, 3, 4)
    // a real time: a new PC (last add at 0) is a day past its last add, so connect starts the adding itself
    private var now = 1_700_000_000_000L
    private val sleeps = CopyOnWriteArrayList<Long>()

    @After
    fun tearDown() = scope.cancel()

    // --- trust on first use ---

    @Test
    fun theFirstCertificateIsTrustedAndOnlyItAfterwards() {
        val first = CertPin(null)
        first.check(cert)
        val print = first.seen!!
        assertEquals(CertPin.fingerprint(cert), print)
        CertPin(print).check(cert)
        assertThrows(HostCertificateChangedException::class.java) { CertPin(print).check(byteArrayOf(9, 9)) }
    }

    // --- the web API's login ---

    @Test
    fun basicAuthIsSentAndTheAppsRead() = runBlocking {
        val http = FakeHttp()
        val apps = HostClient(http, address, "player", "s3cret", CertPin(null)).apps()
        assertEquals(8, apps.apps.size)
        val auth = http.calls.single().headers.getValue("Authorization")
        assertEquals("player:s3cret", String(Base64.getDecoder().decode(auth.removePrefix("Basic "))))
    }

    @Test
    fun apolloRefusingBasicAuthGetsTheLoginCookie() = runBlocking {
        val http = FakeHttp(basicWorks = false)
        HostClient(http, address, "player", "s3cret", CertPin(null)).apps()
        assertEquals(listOf("GET /api/apps", "POST /api/login", "GET /api/apps"), http.calls.map { "${it.method} ${it.path}" })
        assertEquals("{\"username\":\"player\",\"password\":\"s3cret\"}", http.calls[1].body)
        assertEquals("auth=abc123", http.calls[2].headers["Cookie"])
        assertNull(http.calls[2].headers["Authorization"])
    }

    @Test
    fun aWrongLoginANewInstallAndACertificateChangeSaySo() = runBlocking {
        suspend fun kind(http: FakeHttp) = try {
            HostClient(http, address, "player", "wrong", CertPin(CertPin.fingerprint(cert))).apps()
            null
        } catch (e: PcHostException) {
            e.kind
        }
        assertEquals(PcHostException.Kind.LOGIN_REJECTED, kind(FakeHttp(password = "right")))
        assertEquals(PcHostException.Kind.NO_LOGIN_SET, kind(FakeHttp(status = 307)))
        assertEquals(PcHostException.Kind.FORBIDDEN, kind(FakeHttp(status = 403)))
        assertEquals(PcHostException.Kind.CERTIFICATE_CHANGED, kind(FakeHttp(certChanged = true)))
        assertEquals(PcHostException.Kind.UNREACHABLE, kind(FakeHttp(down = true)))
    }

    // --- stored login ---

    @Test
    fun theLoginIsStoredEncryptedAndNeverPrinted() = runBlocking {
        val storage = MemoryStorage()
        val store = PcHostStore(XorCipher(), storage)
        val config = PcHostConfig(address, PcHostApiTest.HOST_UUID, "gaming-pc", "player", "s3cret", "ab12", autoAddSteam = true, addedSteamIds = setOf(620, 400), lastSteamAddAtMillis = 7)
        store.save(config)
        assertEquals(config, store.load())
        val raw = String(storage.values.getValue(PcHostStore.NAME).ciphertext, Charsets.ISO_8859_1)
        assertFalse(raw.contains("s3cret"))
        assertFalse(raw.contains("player"))
        assertFalse(config.toString().contains("s3cret"))
        assertFalse(config.toString().contains("player"))
        store.clear()
        assertNull(store.load())
    }

    // --- set-up, sync, offline ---

    @Test
    fun connectTrustsTheCertificateAndImportsWithUtilityAppsHidden() = runBlocking {
        val (manager, library, store) = manager()
        assertNull(manager.connect(address, "player", "s3cret"))

        val saved = store.config!!
        assertEquals(PcHostApiTest.HOST_UUID, saved.hostUuid)
        assertEquals("gaming-pc", saved.hostName)
        assertEquals(CertPin.fingerprint(cert), saved.certFingerprint)
        val applied = library.applied.single()
        assertEquals(8, applied.games.size)
        assertEquals(6, applied.hide.size)
        assertEquals(2, manager.state.value.games)
        assertEquals("gaming-pc", manager.state.value.host?.name)
    }

    @Test
    fun connectingWithoutSteamAccountStillImportsHostApps() = runBlocking {
        val library = FakeLibrary()
        val store = MemoryConfigStore()
        val manager = PcHostManager(store, FakeHttp(), library, scope, clock = { now }, sleep = {})
        assertNull(manager.connect(address, "player", "s3cret"))
        manager.awaitSteamAdd()
        assertTrue(library.applied.isNotEmpty())
        assertEquals(now, store.config?.lastSteamAddAtMillis)
    }

    @Test
    fun aWrongLoginIsReportedAndNothingStored() = runBlocking {
        val (manager, library, store) = manager(FakeHttp(password = "right"))
        assertEquals("Wrong username or password.", manager.connect(address, "player", "wrong"))
        assertNull(store.config)
        assertTrue(library.applied.isEmpty())
    }

    @Test
    fun noHostAtTheAddressIsReported() = runBlocking {
        val (manager, _, _) = manager(FakeHttp(down = true))
        assertEquals("No Sunshine or Apollo PC answered at 192.168.1.20.", manager.connect(address, "player", "s3cret"))
    }

    @Test
    fun anUnreachableHostIsOfflineAndNotSynced() = runBlocking {
        val http = FakeHttp()
        val (manager, library, _) = manager(http)
        manager.connect(address, "player", "s3cret")
        http.down = true
        manager.poll()
        assertEquals(false, manager.state.value.reachable)
        assertEquals(setOf(PcHostApiTest.HOST_UUID), library.offline)
        manager.syncLocked(force = true)
        assertEquals(1, library.applied.size)

        // back on: synced at once and online again
        http.down = false
        manager.poll()
        assertEquals(true, manager.state.value.reachable)
        assertEquals(emptySet<String>(), library.offline)
        assertEquals(2, library.applied.size)
    }

    @Test
    fun anotherMachineAtTheAddressIsNotThePc() = runBlocking {
        val http = FakeHttp()
        val (manager, library, _) = manager(http)
        manager.connect(address, "player", "s3cret")
        http.uniqueId = "99999999-0000-0000-0000-000000000000"
        manager.poll()
        assertEquals(setOf(PcHostApiTest.HOST_UUID), library.offline)
    }

    @Test
    fun syncIsThrottledAndOnlyWhileLumenIsInFront() = runBlocking {
        val (manager, library, _) = manager()
        manager.connect(address, "player", "s3cret")
        manager.syncLocked()
        assertEquals("not in front", 1, library.applied.size)
        manager.onVisible(true)
        manager.onVisible(false)
        now += PcHostManager.SYNC_EVERY_MS
        manager.syncLocked()
        assertEquals("hidden again", 1, library.applied.size)
        manager.visibleForTest()
        manager.syncLocked()
        assertEquals(2, library.applied.size)
        manager.syncLocked()
        assertEquals("throttled", 2, library.applied.size)
    }

    @Test
    fun aChangedCertificateStopsTheSync() = runBlocking {
        val http = FakeHttp()
        val (manager, library, _) = manager(http)
        manager.connect(address, "player", "s3cret")
        http.certChanged = true
        manager.syncLocked(force = true)
        assertTrue(manager.state.value.certificateChanged)
        assertEquals(1, library.applied.size)
    }

    @Test
    fun forgettingThePcTakesItsGamesOut() = runBlocking {
        val (manager, library, store) = manager()
        manager.connect(address, "player", "s3cret")
        manager.forget()
        withTimeout(5_000) { manager.state.first { it.host == null } }
        assertNull(store.config)
        assertEquals(listOf(PcHostApiTest.HOST_UUID), library.forgotten)
    }

    // --- fakes ---

    private data class Built(val manager: PcHostManager, val library: FakeLibrary, val store: MemoryConfigStore)

    private fun manager(http: FakeHttp = FakeHttp()): Built {
        val library = FakeLibrary()
        val store = MemoryConfigStore()
        val manager = PcHostManager(store, http, library, scope, clock = { now }, sleep = { sleeps += it })
        return Built(manager, library, store)
    }

    private fun PcHostManager.visibleForTest() {
        onVisible(true)
        // the poll loop's first check, without waiting for it
        runBlocking { poll() }
    }

    private class Call(val method: String, val path: String, val headers: Map<String, String>, val body: String?)

    private inner class FakeHttp(
        var down: Boolean = false,
        val password: String = "s3cret",
        val basicWorks: Boolean = true,
        val status: Int? = null,
        var certChanged: Boolean = false,
        val refuseAddAfter: Int = Int.MAX_VALUE,
        val deleteWorks: Boolean = true,
    ) : HostHttp {
        val calls = CopyOnWriteArrayList<Call>()
        var uniqueId = PcHostApiTest.HOST_UUID
        /** Apps added since the fixture (by Lumen, or seeded as if by an earlier run). */
        val added = CopyOnWriteArrayList<JSONObject>()
        private var addCount = 0

        /** The player deleting Lumen's apps on the host. */
        fun deleteAdded() = added.clear()

        override suspend fun serverInfo(address: HostAddress): String {
            if (down) throw IOException("down")
            return PcHostApiTest.SERVERINFO.replace(PcHostApiTest.HOST_UUID, uniqueId)
        }

        override suspend fun request(address: HostAddress, method: String, path: String, headers: Map<String, String>, body: String?, pin: CertPin): HostResponse {
            if (down) throw IOException("down")
            pin.check(if (certChanged) byteArrayOf(7, 7) else cert)
            calls += Call(method, path, headers, body)
            status?.let { return HostResponse(it, "") }
            if (path == "/api/login") {
                val login = JSONObject(body!!)
                return if (login.getString("password") == password) HostResponse(200, "", "auth=abc123; Secure; Path=/") else HostResponse(401, "")
            }
            val basic = headers["Authorization"]?.let { String(Base64.getDecoder().decode(it.removePrefix("Basic "))) }
            val authorised = (basicWorks && basic == "player:$password") || headers["Cookie"] == "auth=abc123"
            if (!authorised) return HostResponse(401, "")
            return when ("$method $path") {
                "GET /api/apps" -> {
                    val root = JSONObject(PcHostApiTest.APOLLO_APPS)
                    added.forEach { root.getJSONArray("apps").put(it) }
                    HostResponse(200, root.toString())
                }
                "POST /api/apps" -> {
                    if (addCount >= refuseAddAfter) return HostResponse(400, "{\"status\":false,\"error\":\"nope\"}")
                    addCount++
                    // Apollo gives every new app a uuid
                    val app = JSONObject(body!!)
                    added += app.put("uuid", "LUMEN-$addCount-" + app.optString(PcHostApi.MARKER))
                    HostResponse(200, "{\"status\":true}")
                }
                "POST /api/apps/delete" -> {
                    if (!deleteWorks) return HostResponse(404, "")
                    val uuid = JSONObject(body!!).getString("uuid")
                    added.removeAll { it.optString("uuid") == uuid }
                    HostResponse(200, "{\"status\":true}")
                }
                else -> HostResponse(404, "")
            }
        }
    }

    private class Applied(val hostUuid: String, val games: List<DiscoveredGame>, val hide: Set<String>)

    private class FakeLibrary : HostLibrary {
        override val moonlightInstalled = true
        val applied = CopyOnWriteArrayList<Applied>()
        val forgotten = CopyOnWriteArrayList<String>()
        @Volatile var offline: Set<String> = emptySet()
        override suspend fun <T> locked(block: suspend () -> T): T = block()
        override suspend fun applyHostApps(hostUuid: String, games: List<DiscoveredGame>, hideIfNew: Set<String>, hideNow: Set<String>) {
            applied += Applied(hostUuid, games, hideIfNew)
        }
        override suspend fun forgetHost(hostUuid: String) {
            forgotten += hostUuid
        }
        override fun setOfflineHosts(hostUuids: Set<String>) {
            offline = hostUuids
        }
    }

    private class MemoryConfigStore : PcHostConfigStore {
        @Volatile var config: PcHostConfig? = null
        override suspend fun load() = config
        override suspend fun save(config: PcHostConfig) {
            this.config = config
        }
        override suspend fun clear() {
            config = null
        }
    }

    private class MemoryStorage : SealedStorage {
        val values = mutableMapOf<String, Sealed>()
        override suspend fun read(name: String) = values[name]
        override suspend fun write(name: String, sealed: Sealed?) {
            if (sealed == null) values.remove(name) else values[name] = sealed
        }
    }

    private class XorCipher : SecretCipher {
        override fun encrypt(plaintext: ByteArray) = Sealed(byteArrayOf(1), plaintext.map { (it.toInt() xor 0x5a).toByte() }.toByteArray())
        override fun decrypt(sealed: Sealed) = sealed.ciphertext.map { (it.toInt() xor 0x5a).toByte() }.toByteArray()
    }
}
