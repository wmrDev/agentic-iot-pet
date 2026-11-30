package pet.simulator

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlinx.coroutines.runBlocking
import pet.control.DeviceAuthority
import pet.device.testing.TestTls
import pet.device.testing.testBearer
import pet.device.testing.testClient
import pet.protocol.ClientPlatform
import pet.protocol.Expression
import pet.protocol.Principal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConformanceTest {
    private val bootId = "11111111-1111-4111-8111-111111111111"
    private val clientId = "22222222-2222-4222-8222-222222222222"
    private val principal = Principal(clientId, ClientPlatform.WINDOWS)
    private val bearer = testBearer()
    @Volatile private var nowMs = 0L
    private val authority = DeviceAuthority({ nowMs }, bootId)
    private val http = HttpClient.newBuilder().sslContext(TestTls.clientContext)
        .connectTimeout(Duration.ofSeconds(5)).build()

    @Test
    fun deviceClientUsesTheSimulatorOverPinnedHttps() = serve { port ->
        val client = testClient(port, principal, bearer)
        runBlocking {
            assertEquals(clientId, client.acquire().state?.ownerClientId)
            assertEquals(Expression.HAPPY, client.setExpression(Expression.HAPPY, 1000).state?.expression)
            nowMs = 1000
            assertEquals(Expression.IDLE, client.state().expression)
        }
    }

    @Test
    fun authenticatedRoutesApplyAndDeduplicateOnTheWire() = serve { port ->
        assertEquals(200, request(port, "/v1/state").statusCode())
        assertEquals(200, request(port, "/v1/control/acquire", header(1)).statusCode())
        val original = request(port, "/v1/commands", command(2))
        assertEquals(200, original.statusCode())
        assertTrue(original.body().contains("\"expression\":\"happy\""))

        nowMs = 500
        val retry = request(port, "/v1/commands", command(2))
        assertEquals(original.body(), retry.body())
        nowMs = 1000
        assertTrue(request(port, "/v1/state").body().contains("\"expression\":\"idle\""))
        assertEquals(200, request(port, "/v1/control/renew", lease(3)).statusCode())
        assertEquals(200, request(port, "/v1/control/release", lease(4)).statusCode())
        assertTrue(request(port, "/v1/state").body().contains("\"owner_client_id\":null"))
    }

    @Test
    fun unregisteredCallerGetsUniformUnauthorizedEvenForInvalidBody() = serve { port ->
        val missing = request(port, "/v1/state", authorized = false)
        val unknown = request(port, "/v1/commands", "{", authorization = testBearer())
        assertEquals(401, missing.statusCode())
        assertEquals(401, unknown.statusCode())
        val body = """{"version":1,"request_id":null,"status":"rejected","state":null,"code":"UNAUTHENTICATED"}"""
        assertEquals(body, missing.body())
        assertEquals(body, unknown.body())
    }

    @Test
    fun unauthorizedHidesRouteAndMethodBeforeRouting() = serve { port ->
        val missing = request(port, "/v1/state", authorized = false)
        val wrongRoute = request(port, "/v1/no-such-route", authorized = false)
        val wrongMethod = request(port, "/v1/commands", authorization = testBearer())
        for (response in listOf(wrongRoute, wrongMethod)) {
            assertEquals(401, response.statusCode())
            assertEquals(missing.body(), response.body())
            assertTrue(response.headers().firstValue("Allow").isEmpty)
        }
        assertEquals(404, request(port, "/v1/no-such-route").statusCode())
        assertEquals(405, request(port, "/v1/commands").statusCode())
    }

    @Test
    fun invalidBodyMediaAndSizeCannotApplyOrConsumeSequence() = serve { port ->
        assertEquals(200, request(port, "/v1/control/acquire", header(1)).statusCode())
        assertRejection(400, "INVALID_MESSAGE", request(port, "/v1/commands", "{"))
        assertRejection(415, "UNSUPPORTED_MEDIA_TYPE",
            request(port, "/v1/commands", command(2), contentType = "text/plain"))
        assertRejection(415, "UNSUPPORTED_MEDIA_TYPE",
            request(port, "/v1/commands", bytes = byteArrayOf(0xc3.toByte(), 0x28)))
        assertRejection(413, "MESSAGE_TOO_LARGE",
            request(port, "/v1/commands", command(2).padEnd(1025)))
        assertTrue(request(port, "/v1/state").body().contains("\"expression\":\"idle\""))
        assertEquals(200, request(port, "/v1/commands", command(2)).statusCode())
    }

    @Test
    fun wireRejectionPreservesCorrelationAndAuthority() = serve { port ->
        val id = requestId(1)
        val impostor = "33333333-3333-4333-8333-333333333333"
        val reply = request(port, "/v1/control/acquire", header(1).replace(clientId, impostor))
        assertRejection(403, "CLIENT_MISMATCH", reply)
        assertTrue(reply.body().contains("\"request_id\":\"$id\""))
        assertTrue(request(port, "/v1/state").body().contains("\"owner_client_id\":null"))
    }

    private fun assertRejection(status: Int, code: String, response: HttpResponse<String>) {
        assertEquals(status, response.statusCode())
        assertTrue(response.body().contains("\"code\":\"$code\""))
    }

    private fun serve(test: (Int) -> Unit) {
        HttpsDeviceServer(TestTls.bind(), TestTls.context, authority) { candidate ->
            principal.takeIf { candidate == bearer }
        }.use { test(it.port) }
    }

    private fun request(
        port: Int,
        route: String,
        json: String? = null,
        contentType: String = "application/json",
        authorized: Boolean = true,
        authorization: String = bearer,
        bytes: ByteArray? = json?.encodeToByteArray(),
    ): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("https://localhost:$port$route"))
            .timeout(Duration.ofSeconds(5))
        if (authorized) builder.header("Authorization", "Bearer $authorization")
        if (bytes != null) builder.header("Content-Type", contentType).POST(HttpRequest.BodyPublishers.ofByteArray(bytes))
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun requestId(sequence: Int) = "44444444-4444-4444-8444-${sequence.toString().padStart(12, '0')}"

    private fun header(sequence: Int) =
        """{"version":1,"request_id":"${requestId(sequence)}","client_id":"$clientId","boot_id":"$bootId","sequence":$sequence}"""

    private fun lease(sequence: Int) = header(sequence).dropLast(1) + ""","lease_epoch":1}"""

    private fun command(sequence: Int) = lease(sequence).dropLast(1) +
        ""","action":"expression.set","params":{"expression":"happy","duration_ms":1000}}"""
}
