package pet.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import pet.connection.DeviceAddress
import pet.device.DeviceClientException
import pet.device.DeviceFailure
import pet.device.DeviceResponse
import pet.device.ProtocolDeviceClient
import pet.device.testing.TestTls
import pet.device.testing.reply
import pet.device.testing.testBearer
import pet.pairing.PairingClient
import pet.pairing.TlsConnection
import pet.pairing.TlsTransport
import pet.pairing.WireRequest
import pet.pairing.WireResponse
import pet.protocol.ClientPlatform
import pet.security.SecretStore
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectionPresenterTest {
    private val store = MemoryStore()
    private val offerSecret = testBearer()
    private val credential = testBearer()

    @Test
    fun retriesStateAtExponentiallyIncreasingIntervalsUpToTheCap() = runTest {
        var reads = 0
        val presenter = fakePresenter(noJitter) {
            reads++
            throw DeviceClientException(DeviceFailure.TRANSPORT)
        }
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { presenter.monitor() }
        runCurrent()

        listOf(1000L, 2000L, 4000L, 8000L, 16_000L, 30_000L, 30_000L).forEachIndexed { index, wait ->
            assertEquals(index + 1, reads)
            val state = presenter.state.value
            assertEquals(if (index == 0) ConnectionStatus.OFFLINE else ConnectionStatus.RECONNECTING, state.status)
            val retry = assertNotNull(state.retry)
            assertEquals(index + 1, retry.attempt)
            assertEquals(testScheduler.currentTime + wait, retry.atMs)
            advanceTimeBy(wait)
            assertEquals(index + 1, reads)
            runCurrent()
        }
        assertEquals(8, reads)
    }

    @Test
    fun jitterShortensTheWaitWithinTheExponentialWindow() = runTest {
        val presenter = fakePresenter(Random(29)) { throw DeviceClientException(DeviceFailure.TRANSPORT) }
        presenter.connect()
        assertTrue(assertNotNull(presenter.state.value.retry).atMs in 500L until 1000L)
    }

    @Test
    fun rejectsTlsIdentityWithoutAutomaticRetryEvenOnResume() = runTest {
        var reads = 0
        val presenter = fakePresenter {
            if (++reads == 1) throw DeviceClientException(DeviceFailure.TRANSPORT)
            throw DeviceClientException(DeviceFailure.TLS_IDENTITY)
        }
        val foreground = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { presenter.monitor() }
        runCurrent()
        advanceTimeBy(1000)
        runCurrent()
        assertEquals(ConnectionStatus.IDENTITY_CHANGED, presenter.state.value.status)
        assertNull(presenter.state.value.retry)
        advanceTimeBy(60_000)
        foreground.cancel()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { presenter.monitor() }
        runCurrent()
        assertEquals(2, reads)
        assertNotNull(store.get("pairing/$DEVICE/pin"))
    }

    @Test
    fun foregroundResumeRechecksImmediatelyAfterSuspension() = runTest {
        var available = false
        var reads = 0
        val presenter = fakePresenter {
            reads++
            if (!available) throw DeviceClientException(DeviceFailure.TRANSPORT)
            DeviceResponse(200, STATE)
        }
        val foreground = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { presenter.monitor() }
        runCurrent()
        assertEquals(ConnectionStatus.OFFLINE, presenter.state.value.status)
        assertTrue(foreground.isActive)
        foreground.cancel()
        advanceTimeBy(5000)
        assertEquals(1, reads)

        available = true
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { presenter.monitor() }
        runCurrent()
        assertEquals(2, reads)
        assertEquals(ConnectionStatus.CONNECTED, presenter.state.value.status)
        assertNull(presenter.state.value.retry)
    }

    @Test
    fun foregroundResumeCanReadAgainAfterCancellingAnInFlightProbe() = runTest {
        var reads = 0
        val presenter = fakePresenter {
            if (++reads == 1) awaitCancellation()
            DeviceResponse(200, STATE)
        }
        val foreground = backgroundScope.launch { presenter.monitor() }
        runCurrent()
        assertEquals(1, reads)
        assertTrue(presenter.state.value.busy)

        foreground.cancel()
        backgroundScope.launch { presenter.monitor() }
        runCurrent()
        assertEquals(2, reads)
        assertEquals(ConnectionStatus.CONNECTED, presenter.state.value.status)
        assertFalse(presenter.state.value.busy)
    }

    @Test
    fun retryNowReadsBeforeTheScheduledAttempt() = runTest {
        var reads = 0
        val presenter = fakePresenter {
            if (++reads == 1) throw DeviceClientException(DeviceFailure.TRANSPORT)
            DeviceResponse(200, STATE)
        }
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { presenter.monitor() }
        runCurrent()
        presenter.connect()
        assertEquals(ConnectionStatus.CONNECTED, presenter.state.value.status)
        advanceTimeBy(1001)
        assertEquals(2, reads)
    }

    @Test
    fun explicitForgetWaitsForAnInFlightProbe() = runTest {
        val stateReply = CompletableDeferred<DeviceResponse>()
        val presenter = fakePresenter { stateReply.await() }
        backgroundScope.launch { presenter.monitor() }
        runCurrent()
        assertTrue(presenter.state.value.busy)

        val forget = launch { presenter.forget() }
        runCurrent()
        assertFalse(forget.isCompleted)
        stateReply.complete(DeviceResponse(200, STATE))
        forget.join()
        assertEquals(ConnectionStatus.FORGOTTEN, presenter.state.value.status)
        assertNull(store.get("ui/selected-device"))
    }

    @Test
    fun recoversWhenTheNetworkReturnsWhileMonitoring() = runTest {
        var available = true
        val presenter = fakePresenter {
            if (!available) throw DeviceClientException(DeviceFailure.TRANSPORT)
            DeviceResponse(200, STATE)
        }
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { presenter.monitor() }
        runCurrent()
        assertEquals(ConnectionStatus.CONNECTED, presenter.state.value.status)

        available = false
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(ConnectionStatus.OFFLINE, presenter.state.value.status)

        available = true
        advanceTimeBy(1000)
        runCurrent()
        assertEquals(ConnectionStatus.CONNECTED, presenter.state.value.status)
        assertNull(presenter.state.value.retry)
    }

    @Test
    fun invalidManualAddressesDoNotConnectOrSave() = runTest {
        val presenter = fakePresenter { error("Invalid input must never connect") }
        val originalAliases = store.values.keys.toSet()
        for (address in listOf("pet.local", "pet.local:0", "pet.local:65536", "pet.local:+443", "pet.local:0443",
            "https://pet.local:443", "pet.local:443/path", "user@pet.local:443", "pet.local:443\n",
            "256.1.2.3:443", "127.00.0.1:443", "[::1]:443", "example.com:443")) {
            assertFalse(presenter.setManualAddress(address))
        }
        assertEquals(originalAliases, store.values.keys.toSet())
    }

    @Test
    fun failedAddressRestoresThePreviousVerifiedEndpointForReconnect() = runTest {
        val old = assertNotNull(DeviceAddress.parse("pet.local:8443"))
        val candidate = assertNotNull(DeviceAddress.parse("other.local:443"))
        val attempts = mutableListOf<DeviceAddress?>()
        val presenter = fakePresenter {
            attempts += it
            if (it == candidate) throw DeviceClientException(DeviceFailure.TRANSPORT)
            DeviceResponse(200, STATE)
        }
        presenter.setManualAddress(old.toString())
        presenter.setManualAddress(candidate.toString())
        assertEquals(old.toString(), presenter.state.value.address)
        presenter.connect()
        assertEquals(listOf<DeviceAddress?>(old, candidate, old), attempts)
        assertEquals(old.toString(), store.get("ui/address/$DEVICE")?.decodeToString())
    }

    @Test
    fun concurrentPairReportsBusyWhileTheActiveOperationContinues() = runTest {
        val release = CompletableDeferred<Unit>()
        val presenter = fakePresenter {
            release.await()
            DeviceResponse(200, STATE)
        }
        val active = launch { presenter.connect() }
        runCurrent()
        assertTrue(presenter.state.value.busy)
        try {
            assertFalse(presenter.pair(""))
            assertTrue(presenter.state.value.busy)
        } finally {
            release.complete(Unit)
        }
        active.join()
        assertEquals(ConnectionStatus.CONNECTED, presenter.state.value.status)
    }

    @Test
    fun manualAddressIsSavedAndRestoredAfterPinnedStateRead() = runTest {
        val target = assertNotNull(DeviceAddress.parse("pet.local:8443"))
        val tryState: suspend (DeviceAddress?) -> DeviceResponse = {
            assertEquals(target, it)
            DeviceResponse(200, STATE)
        }
        val presenter = fakePresenter(exchange = tryState)
        assertTrue(presenter.setManualAddress("pet.local:8443"))
        assertEquals(ConnectionStatus.CONNECTED, presenter.state.value.status)
        assertEquals("pet.local:8443", store.get("ui/address/$DEVICE")?.decodeToString())

        val reopened = fakePresenter(exchange = tryState)
        reopened.connect()
        assertEquals(ConnectionStatus.CONNECTED, reopened.state.value.status)
        assertEquals("pet.local:8443", reopened.state.value.address)
        reopened.forget()
        assertNull(store.get("ui/address/$DEVICE"))
    }

    @Test
    fun unreadableManualAddressDoesNotBlockThePairedEndpoint() = runTest {
        val presenter = fakePresenter {
            assertNull(it)
            DeviceResponse(200, STATE)
        }
        store.put("ui/address/$DEVICE", "pet.local:8443".encodeToByteArray())
        store.unreadableAlias = "ui/address/$DEVICE"
        presenter.connect()
        assertEquals(ConnectionStatus.CONNECTED, presenter.state.value.status)
        assertEquals("127.0.0.1:443", presenter.state.value.address)
        assertNotNull(store.get("pairing/$DEVICE/pin"))
    }

    @Test
    fun actualTlsChecksTheSamePinBeforeUsingAManualAddress() {
        val requests = AtomicInteger()
        TestTls.serve({ http ->
            requests.incrementAndGet()
            assertTrue(http.requestHeaders.getFirst("Authorization") == "Bearer $credential")
            http.reply(200, STATE)
        }) { port ->
            runBlocking {
                store.put("ui/selected-device", DEVICE.encodeToByteArray())
                savePairing(port = 1)
                val mismatch = createConnectionPresenter(store, ClientPlatform.WINDOWS)
                assertTrue(mismatch.setManualAddress("127.0.0.1:$port"))
                assertEquals(ConnectionStatus.IDENTITY_CHANGED, mismatch.state.value.status)
                assertEquals(0, requests.get())
                assertNull(store.get("ui/address/$DEVICE"))
                assertEquals(TEST_PIN, mismatch.state.value.device?.certificateFingerprint)

                savePairing(port = 1, pin = TestTls.fingerprint)
                val matched = createConnectionPresenter(store, ClientPlatform.WINDOWS)
                assertTrue(matched.setManualAddress("127.0.0.1:$port"))
                assertEquals(ConnectionStatus.CONNECTED, matched.state.value.status)
                assertEquals(1, requests.get())
                val reopened = createConnectionPresenter(store, ClientPlatform.WINDOWS)
                reopened.connect()
                assertEquals(ConnectionStatus.CONNECTED, reopened.state.value.status)
                assertEquals(2, requests.get())
            }
        }
    }

    @Test
    fun unconfirmedPairingKeepsSelectionAcrossReconnectsWithoutCredential() = runBlocking {
        val presenter = withLostPairingReply()
        presenter.pair(offer(443, pin = TEST_PIN))
        assertEquals(ConnectionStatus.UNCONFIRMED, presenter.state.value.status)
        assertEquals(DEVICE, store.get("ui/selected-device")?.decodeToString())

        val reopened = withLostPairingReply()
        reopened.connect()
        assertEquals(ConnectionStatus.UNCONFIRMED, reopened.state.value.status)
        assertEquals(DEVICE, store.get("ui/selected-device")?.decodeToString())
        reopened.forget()
        assertNull(store.get("ui/selected-device"))
    }

    @Test
    fun unconfirmedPairingCanReadStateIfCredentialIsAvailableLater() = runBlocking {
        val presenter = withLostPairingReply()
        presenter.pair(offer(443, pin = TEST_PIN))
        savePairing()
        presenter.connect()
        assertEquals(ConnectionStatus.CONNECTED, presenter.state.value.status)
        assertEquals(BOOT, presenter.state.value.snapshot?.bootId)
    }

    @Test
    fun wrongPlatformAndPinNeverSendAnOffer() {
        val requests = AtomicInteger()
        TestTls.serve({ http ->
            requests.incrementAndGet()
            http.reply(400, "{}")
        }) { port ->
            runBlocking {
                val presenter = createConnectionPresenter(store, ClientPlatform.WINDOWS)
                presenter.pair(offer(port, kind = "android"))
                assertEquals(ConnectionStatus.INVALID_OFFER, presenter.state.value.status)
                presenter.pair(offer(port, pin = "0".repeat(64)))
                assertEquals(ConnectionStatus.IDENTITY_CHANGED, presenter.state.value.status)
                assertEquals(0, requests.get())
                assertTrue(store.values.isEmpty())
            }
        }
    }

    @Test
    fun waitsForConfirmationRestoresPairingAndRevokesOnlyItself() {
        val attempts = mutableListOf<String>()
        val requests = AtomicInteger()
        TestTls.serve({ http ->
            requests.incrementAndGet()
            when (http.requestURI.path) {
                "/v1/pair" -> {
                    assertNull(http.requestHeaders.getFirst("Authorization"))
                    val body = http.requestBody.readAllBytes().decodeToString()
                    val fields = Json.parseToJsonElement(body).jsonObject
                    assertTrue(fields.getValue("secret").jsonPrimitive.content == offerSecret)
                    val id = fields.getValue("request_id").jsonPrimitive.content
                    attempts.add(body)
                    assertFalse(store.values.containsKey("pairing/$DEVICE"))
                    if (attempts.size == 1) {
                        http.reply(202, """{"version":1,"request_id":"$id","status":"pending_confirmation","code":null,"confirmation":{"expires_in_ms":15000},"pairing":null}""")
                    } else {
                        http.reply(200, """{"version":1,"request_id":"$id","status":"applied","code":null,"confirmation":null,"pairing":{"client_id":"$CLIENT","client_kind":"windows","credential":"$credential"}}""")
                    }
                }
                "/v1/state" -> {
                    assertTrue(http.requestHeaders.getFirst("Authorization") == "Bearer $credential")
                    http.reply(200, STATE)
                }
                "/v1/clients/revoke" -> {
                    assertTrue(http.requestHeaders.getFirst("Authorization") == "Bearer $credential")
                    val fields = Json.parseToJsonElement(http.requestBody.readAllBytes().decodeToString()).jsonObject
                    assertEquals(setOf("version", "request_id", "client_id", "target_client_id", "boot_id", "sequence"), fields.keys)
                    assertEquals(CLIENT, fields.getValue("client_id").jsonPrimitive.content)
                    assertEquals(CLIENT, fields.getValue("target_client_id").jsonPrimitive.content)
                    assertEquals(BOOT, fields.getValue("boot_id").jsonPrimitive.content)
                    val id = fields.getValue("request_id").jsonPrimitive.content
                    http.reply(200, """{"version":1,"request_id":"$id","status":"applied","code":null,"state":$STATE}""")
                }
                else -> error("Unexpected request path")
            }
        }) { port ->
            runBlocking {
                val presenter = createConnectionPresenter(store, ClientPlatform.WINDOWS)
                presenter.pair(offer(port))
                assertEquals(ConnectionStatus.CONNECTED, presenter.state.value.status)
                assertEquals(CLIENT, presenter.state.value.device?.clientId)
                assertEquals(2, attempts.size)
                assertTrue(attempts[0] == attempts[1])
                assertNotNull(store.get("pairing/$DEVICE/pin"))
                assertTrue(store.get("pairing/$DEVICE")?.decodeToString() == credential)
                val reopened = createConnectionPresenter(store, ClientPlatform.WINDOWS)
                reopened.connect()
                assertEquals(ConnectionStatus.CONNECTED, reopened.state.value.status)
                assertEquals(CLIENT, reopened.state.value.device?.clientId)
                val before = requests.get()
                reopened.pair(offer(port, pin = "0".repeat(64)))
                assertEquals(before, requests.get())
                reopened.revoke()
                assertEquals(ConnectionStatus.REVOKED, reopened.state.value.status)
                assertNull(reopened.state.value.device)
                assertNull(store.get("pairing/$DEVICE"))
                assertNull(store.get("pairing/$DEVICE/pin"))
            }
        }
    }

    @Test
    fun pinnedUnauthorizedReplayConfirmsAnAlreadySentSelfRevocation() {
        unauthorizedAfterPairing(loseRevocationReply = true)
    }

    @Test
    fun isolatedUnauthorizedReadKeepsPairingUntilAnotherPinnedDenial() {
        unauthorizedAfterPairing(loseRevocationReply = false)
    }

    @Test
    fun unreadablePinIsKeptUntilUserForgetsIt() = runBlocking {
        val pin = "pairing/$DEVICE/pin"
        store.put("ui/selected-device", DEVICE.encodeToByteArray())
        store.put(pin, byteArrayOf(1))
        store.put("pairing/$DEVICE", credential.encodeToByteArray())
        store.unreadableAlias = pin
        val presenter = createConnectionPresenter(store, ClientPlatform.WINDOWS)
        presenter.connect()
        assertEquals(ConnectionStatus.STORAGE_ERROR, presenter.state.value.status)
        assertTrue(pin in store.values.keys)
        assertNotNull(store.get("pairing/$DEVICE"))
        presenter.forget()
        assertEquals(ConnectionStatus.FORGOTTEN, presenter.state.value.status)
        assertTrue(store.values.isEmpty())
    }

    private fun unauthorizedAfterPairing(loseRevocationReply: Boolean) {
        val deny = java.util.concurrent.atomic.AtomicBoolean(false)
        TestTls.serve({ http ->
            when (http.requestURI.path) {
                "/v1/pair" -> {
                    val fields = Json.parseToJsonElement(http.requestBody.readAllBytes().decodeToString()).jsonObject
                    val id = fields.getValue("request_id").jsonPrimitive.content
                    http.reply(200, """{"version":1,"request_id":"$id","status":"applied","code":null,"confirmation":null,"pairing":{"client_id":"$CLIENT","client_kind":"windows","credential":"$credential"}}""")
                }
                "/v1/state" -> if (deny.get()) http.reply(401, DENIED) else http.reply(200, STATE)
                "/v1/clients/revoke" -> if (deny.getAndSet(true)) http.reply(401, DENIED) else http.close()
                else -> error("Unexpected request path")
            }
        }) { port ->
            runBlocking {
                val presenter = createConnectionPresenter(store, ClientPlatform.WINDOWS)
                presenter.pair(offer(port))
                if (loseRevocationReply) {
                    presenter.revoke()
                    assertEquals(ConnectionStatus.REVOKED, presenter.state.value.status)
                } else {
                    deny.set(true)
                    presenter.connect()
                    assertEquals(ConnectionStatus.ACCESS_DENIED, presenter.state.value.status)
                    assertNotNull(store.get("pairing/$DEVICE"))
                    assertNotNull(store.get("pairing/$DEVICE/pin"))
                    presenter.revoke()
                    assertEquals(ConnectionStatus.ACCESS_LOST, presenter.state.value.status)
                }
                assertNull(store.get("pairing/$DEVICE"))
                assertNull(store.get("pairing/$DEVICE/pin"))
            }
        }
    }

    private fun offer(port: Int, pin: String = TestTls.fingerprint, kind: String = "windows") =
        """{"version":1,"device_id":"$DEVICE","fingerprint":"$pin","host":"127.0.0.1","port":$port,"client_kind":"$kind","secret":"$offerSecret","expires_in_ms":60000}"""

    private fun withLostPairingReply(): ConnectionPresenter {
        var now = 0L
        val transport = object : TlsTransport {
            override suspend fun open(host: String, port: Int, verifyPeer: (String) -> Boolean): TlsConnection {
                assertTrue(verifyPeer(TEST_PIN))
                return object : TlsConnection {
                    override suspend fun send(request: WireRequest): WireResponse {
                        val id = Json.parseToJsonElement(request.body).jsonObject.getValue("request_id").jsonPrimitive.content
                        now = 20_000
                        return WireResponse(202, """{"request_id":"$id","status":"pending_confirmation"}""")
                    }

                    override fun close() = Unit
                }
            }
        }
        val pairing = PairingClient(transport, store, { now }, { 0L }, ClientPlatform.WINDOWS, "Windows", {})
        return ConnectionPresenter(pairing, store) { device, _ ->
            ProtocolDeviceClient(device.clientId, { error("Read-only test") }) { path, body ->
                assertEquals("/v1/state", path)
                assertNull(body)
                DeviceResponse(200, STATE)
            }
        }
    }

    private fun savePairing(port: Int = 443, pin: String = TEST_PIN) {
        store.put("pairing/$DEVICE/pin", """{"device_id":"$DEVICE","fingerprint":"$pin","host":"127.0.0.1","port":$port,"client_id":"$CLIENT","client_kind":"windows"}""".encodeToByteArray())
        store.put("pairing/$DEVICE", credential.encodeToByteArray())
    }

    private fun TestScope.fakePresenter(
        random: Random = noJitter,
        exchange: suspend (DeviceAddress?) -> DeviceResponse,
    ): ConnectionPresenter {
        savePairing()
        store.put("ui/selected-device", DEVICE.encodeToByteArray())
        val pairing = PairingClient(object : TlsTransport {
            override suspend fun open(host: String, port: Int, verifyPeer: (String) -> Boolean): TlsConnection =
                error("Pairing transport is not used for state reads")
        }, store, { testScheduler.currentTime }, { 0L }, ClientPlatform.WINDOWS, "Windows", {})
        return ConnectionPresenter(pairing, store, StandardTestDispatcher(testScheduler), { testScheduler.currentTime }, random) { device, address ->
            ProtocolDeviceClient(device.clientId, { error("Read-only test") }) { path, body ->
                assertEquals("/v1/state", path)
                assertNull(body)
                exchange(address())
            }
        }
    }

    private class MemoryStore : SecretStore {
        val values = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
        var unreadableAlias: String? = null
        override fun put(alias: String, value: ByteArray) { values[alias] = value.copyOf() }
        override fun get(alias: String): ByteArray? {
            if (alias == unreadableAlias) throw java.io.IOException("Unreadable test entry")
            return values[alias]?.copyOf()
        }
        override fun delete(alias: String) { values.remove(alias) }
    }

    private companion object {
        val TEST_PIN = "0".repeat(64)
        val noJitter = object : Random() {
            override fun nextBits(bitCount: Int) = 0
        }
        const val DEVICE = "55555555-5555-4555-8555-555555555555"
        const val CLIENT = "22222222-2222-4222-8222-222222222222"
        const val BOOT = "33333333-3333-4333-8333-333333333333"
        const val STATE = """{"version":1,"boot_id":"$BOOT","expression":"idle","owner_client_id":null,"lease_epoch":0,"lease_remaining_ms":0,"uptime_ms":1000}"""
        const val DENIED = """{"version":1,"request_id":null,"status":"rejected","code":"UNAUTHENTICATED","state":null}"""
    }
}
