package pet.ui

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import pet.device.testing.TestTls
import pet.device.testing.reply
import pet.device.testing.testBearer
import pet.protocol.ClientPlatform
import pet.security.SecretStore
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConnectionPresenterTest {
    private val store = MemoryStore()
    private val offerSecret = testBearer()
    private val credential = testBearer()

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
        const val DEVICE = "55555555-5555-4555-8555-555555555555"
        const val CLIENT = "22222222-2222-4222-8222-222222222222"
        const val BOOT = "33333333-3333-4333-8333-333333333333"
        const val STATE = """{"version":1,"boot_id":"$BOOT","expression":"idle","owner_client_id":null,"lease_epoch":0,"lease_remaining_ms":0,"uptime_ms":1000}"""
        const val DENIED = """{"version":1,"request_id":null,"status":"rejected","code":"UNAUTHENTICATED","state":null}"""
    }
}
