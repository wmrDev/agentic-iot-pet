package pet.simulator

import java.net.URI
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import pet.control.DeviceAuthority
import pet.device.DeviceClientException
import pet.device.DeviceFailure
import pet.device.testing.TestTls
import pet.device.testing.testBearer
import pet.device.testing.testClient
import pet.history.EventKind
import pet.history.SyncCursor
import pet.protocol.ClientPlatform
import pet.protocol.ErrorCode
import pet.protocol.Principal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EventsTest {
    private val boot = "11111111-1111-4111-8111-111111111111"
    private val otherBoot = "22222222-2222-4222-8222-222222222222"
    private val principal = Principal(boot, ClientPlatform.WINDOWS)
    private val bearer = testBearer()

    @Test
    fun replayedPageDoesNotDuplicate() = runBlocking {
        serve(boot) { server ->
            repeat(33) { server.recordEvent(EventKind.TOUCH, it.toLong()) }
            val client = testClient(server.port, principal, bearer)
            val first = client.syncAfter(null)
            assertEquals((1L..32L).toList(), first.events.map { it.sequence })
            assertEquals(first, client.syncAfter(null))
            val second = client.syncAfter(first.nextCursor)
            assertEquals(listOf(33L), second.events.map { it.sequence })
            assertEquals(emptyList(), client.syncAfter(second.nextCursor).events)
        }
    }

    @Test
    fun bufferGapIsVisible() = runBlocking {
        serve(boot) { server ->
            repeat(66) { server.recordEvent(EventKind.STUDY_CHANGED, it.toLong()) }
            val client = testClient(server.port, principal, bearer)
            val page = client.syncAfter(SyncCursor(boot, 1))
            assertTrue(page.gap)
            assertEquals((3L..34L).toList(), page.events.map { it.sequence })
            assertFalse(client.syncAfter(SyncCursor(boot, 2)).gap)
        }
    }

    @Test
    fun newBootDoesNotReuseCursor() = runBlocking {
        serve(otherBoot) { server ->
            val client = testClient(server.port, principal, bearer)
            assertEquals(ErrorCode.STALE_BOOT, assertFailsWith<DeviceClientException> {
                client.syncAfter(SyncCursor(boot, 0))
            }.code)
            val page = client.syncAfter(null)
            assertEquals(SyncCursor(otherBoot, 0), page.nextCursor)
            assertTrue(page.events.isEmpty())
        }
    }

    @Test
    fun validatesQueryAndAuthenticatesFirst() = serve(boot) { server ->
        val wire = ConformanceWire(URI("https://localhost:${server.port}"), TestTls.fingerprint)
        val path = "/v1/events"
        val denial = wire.request("/v1/state", null)
        val missing = wire.request("$path?unknown=0", null)
        assertEquals(401, missing.status)
        assertEquals(denial.json, missing.json)
        assertEquals(415, wire.request(path, bearer, mediaType = "text/plain").status)
        for (query in listOf("boot_id=$boot", "boot_id=$boot&last_sequence=1",
            "boot_id=$boot&last_sequence=00", "boot_id=$boot&last_sequence=4294967296",
            "boot_id=$boot&last_sequence=0&last_sequence=1", "boot_id=$boot&last_sequence=0&")
        ) {
            val invalid = wire.request("$path?$query", bearer)
            assertEquals(400, invalid.status, query)
            assertEquals("INVALID_MESSAGE", invalid.json.getValue("code").jsonPrimitive.content)
        }
        val valid = wire.request("$path?last_sequence=0&boot_id=$boot", bearer)
        assertEquals(200, valid.status)
        assertEquals(0, valid.json.getValue("events").jsonArray.size)

        // HttpClient omits the trailing '?' on the wire.
        val tls = TestTls.clientContext.socketFactory.createSocket("localhost", server.port) as SSLSocket
        tls.use { socket ->
            socket.soTimeout = 2_000
            socket.sslParameters = socket.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
            socket.outputStream.write(
                "GET $path? HTTP/1.1\r\nHost: localhost\r\nAuthorization: Bearer $bearer\r\nConnection: close\r\n\r\n"
                    .encodeToByteArray(),
            )
            val status = socket.inputStream.bufferedReader().readLine()
            assertEquals("400", status?.split(' ')?.getOrNull(1))
        }
    }

    private inline fun <T> serve(bootId: String, block: (HttpsDeviceServer) -> T): T =
        HttpsDeviceServer(TestTls.bind(), TestTls.context, DeviceAuthority({ 10L }, bootId)) {
            principal.takeIf { _ -> it == bearer }
        }.use(block)
}
