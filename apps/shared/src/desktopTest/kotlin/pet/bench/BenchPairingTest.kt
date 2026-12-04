package pet.bench

import java.nio.file.Files
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.time.TimeSource
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import pet.control.MonotonicClock
import pet.pairing.CivilClock
import pet.pairing.DeviceIdentity
import pet.pairing.PairingClient
import pet.pairing.PairingDevice
import pet.pairing.TlsConnection
import pet.pairing.TlsTransport
import pet.pairing.WifiJoiner
import pet.pairing.WireRequest
import pet.protocol.ClientPlatform

class BenchPairingTest {
    private val start = TimeSource.Monotonic.markNow()
    private val clock = MonotonicClock { start.elapsedNow().inWholeMilliseconds }
    private var tokens = 0
    private fun token() = (++tokens).toString().padStart(43, 'T')
    private val device = PairingDevice(
        clock, DeviceIdentity("55555555-5555-4555-8555-555555555555", "a".repeat(64), 443),
        ::token, ::token, WifiJoiner { _, _ -> "192.168.1.20" }, provisioning = true, log = {},
    )

    /** Touches the simulated sensor before the repetition that follows a 202, unless [touching] is off. */
    private var touching = true
    private val transport = object : TlsTransport {
        var pending = false
        override suspend fun open(host: String, port: Int, verifyPeer: (String) -> Boolean): TlsConnection {
            check(verifyPeer("a".repeat(64)))
            return object : TlsConnection {
                override suspend fun send(request: WireRequest) = run {
                    if (pending && touching) clock.nowMs().let { device.touch(it, it) }
                    device.handle(request).also { pending = it.status == 202 }
                }

                override fun close() = Unit
            }
        }
    }

    private suspend fun usb(op: String, fields: String) =
        Json.parseToJsonElement(
            device.usb("@pp1 {\"version\":1,\"op\":\"$op\",\"request_id\":\"11111111-1111-4111-8111-111111111111\",$fields}\n")
                .removePrefix("@pp1 "),
        ).jsonObject

    private fun decoder(kind: ClientPlatform) =
        PairingClient(transport, MemoryStore(), clock, CivilClock { 0 }, kind, "Test", {})

    private fun usbOffer() = runBlocking {
        decoder(ClientPlatform.WINDOWS).decodeOffer(usb("offer.create", "\"client_kind\":\"windows\"")["offer"].toString())
    }

    private suspend fun status(credential: String) =
        device.handle(WireRequest("GET", "/v1/state", null, "Bearer $credential", "")).status

    @Test
    fun writesAValidAndARevokedCredentialAndOffersAndroid() = runBlocking {
        usb("wifi.set", "\"ssid\":\"bench\",\"password\":\"TEST-ONLY-password\"")
        val file = Files.createTempDirectory("pet-bench").resolve("conformance.properties")

        val android = benchPair(file, transport, clock, ::usbOffer) {}

        val saved = Properties().apply { Files.newInputStream(file).use(::load) }
        assertEquals("https://192.168.1.20:443", saved.getProperty("url"))
        assertEquals("a".repeat(64), saved.getProperty("spki"))
        assertEquals(200, status(saved.getProperty("credential")))
        assertEquals(401, status(saved.getProperty("revokedCredential")))
        assertEquals(401, status(saved.getProperty("foreignCredential")))
        decoder(ClientPlatform.ANDROID).decodeOffer(android)
        assertEquals(1, device.snapshot().clientIds.size)
    }

    @Test
    fun keepsTheFirstCredentialWhenTheSecondTouchIsMissedAndResumes() = runBlocking {
        usb("wifi.set", "\"ssid\":\"bench\",\"password\":\"TEST-ONLY-password\"")
        val file = Files.createTempDirectory("pet-bench").resolve("conformance.properties")
        var offers = 0

        assertFails {
            benchPair(file, transport, clock, { offers++; usbOffer() }) { if ("2/2" in it) touching = false }
        }
        touching = true
        benchPair(file, transport, clock, { offers++; usbOffer() }) {}

        assertEquals(1, offers)
        val saved = Properties().apply { Files.newInputStream(file).use(::load) }
        assertEquals(401, status(saved.getProperty("revokedCredential")))
        assertEquals(200, status(saved.getProperty("credential")))
    }
}
