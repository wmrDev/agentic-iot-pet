package pet.device

import com.sun.net.httpserver.HttpExchange
import java.io.IOException
import java.net.InetAddress
import java.net.SocketException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.runBlocking
import pet.control.DeviceAuthority
import pet.device.testing.TestTls
import pet.device.testing.reply
import pet.device.testing.testBearer
import pet.device.testing.testClient
import pet.protocol.ClientPlatform
import pet.protocol.ControlAction
import pet.protocol.ControlRequest
import pet.protocol.ErrorCode
import pet.protocol.Expression
import pet.protocol.Principal
import pet.protocol.ProtocolCodec
import pet.protocol.RequestHeader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DeviceClientTest {
    private val clientId = "11111111-1111-4111-8111-111111111111"
    private val principal = Principal(clientId, ClientPlatform.WINDOWS)
    private val credential = testBearer()
    private val exchanges = AtomicInteger()
    @Volatile private var nowMs = 0L
    private val authority = DeviceAuthority({ nowMs })

    @Test
    fun pinnedClientReceivesConfirmedExpression() = serve { client ->
        assertEquals(Expression.IDLE, client.state().expression)
        assertEquals(clientId, assertNotNull(client.acquire().state).ownerClientId)
        assertEquals(6000L, assertNotNull(client.renew().state).leaseRemainingMs)
        assertEquals(Expression.HAPPY, assertNotNull(client.setExpression(Expression.HAPPY, 1000).state).expression)
        assertEquals(Expression.HAPPY, client.state().expression)
        assertEquals(null, assertNotNull(client.release().state).ownerClientId)
    }

    @Test
    fun wrongFingerprintSendsNoApplicationBytes() {
        val pin = TestTls.fingerprint
        val wrongPin = pin.replaceRange(0, 1, if (pin[0] == '0') "1" else "0")
        val worker = Executors.newSingleThreadExecutor()
        try {
            TestTls.context.serverSocketFactory.createServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
                server.soTimeout = 5000
                val firstByte = worker.submit<Int> {
                    (server.accept() as SSLSocket).use { socket ->
                        socket.soTimeout = 5000
                        try {
                            socket.startHandshake()
                        } catch (_: SSLHandshakeException) {
                            return@submit -1
                        } catch (_: SocketException) {
                            // Windows can report the peer's TLS abort as a socket reset.
                            return@submit -1
                        }
                        socket.inputStream.read()
                    }
                }
                val client = testClient(server.localPort, principal, credential, wrongPin)
                runBlocking { assertFailure(DeviceFailure.TLS_IDENTITY, client::state) }
                assertEquals(-1, firstByte.get(5, TimeUnit.SECONDS))
            }
        } finally {
            worker.shutdownNow()
        }
    }

    @Test
    fun handshakeFailureWithoutPinMismatchIsTransportFailure() {
        val worker = Executors.newSingleThreadExecutor()
        try {
            val bindAddress = InetAddress.getByName("127.0.0.1")
            val listener = TestTls.context.serverSocketFactory.createServerSocket(0, 1, bindAddress) as SSLServerSocket
            listener.use { server ->
                server.soTimeout = 5000
                server.enabledProtocols = arrayOf("TLSv1.2")
                // The test server has an EC key, so it cannot use this RSA-only suite.
                server.enabledCipherSuites = arrayOf("TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256")
                val handshake = worker.submit {
                    (server.accept() as SSLSocket).use { socket ->
                        socket.soTimeout = 5000
                        assertFailsWith<IOException> { socket.startHandshake() }
                    }
                }
                val client = testClient(server.localPort, principal, credential)
                runBlocking { assertFailure(DeviceFailure.TRANSPORT, client::state) }
                handshake.get(5, TimeUnit.SECONDS)
            }
        } finally {
            worker.shutdownNow()
        }
    }

    @Test
    fun aReopenedClientContinuesTheSequenceForTheCurrentBoot() = serveClients { port ->
        val storage = mutableMapOf<String, ByteArray>()
        val first = testClient(port, principal, credential, storage = storage)
        assertNotNull(first.acquire().state)
        assertNotNull(first.release().state)

        val reopened = testClient(port, principal, credential, storage = storage)
        assertNotNull(reopened.acquire().state)
        assertEquals(Expression.HAPPY, reopened.setExpression(Expression.HAPPY, 1000).state?.expression)
    }

    @Test
    fun sequenceIsReservedBeforeTheFirstPostAndWriteFailureSendsNothing() = serveClients { port ->
        val backing = mutableMapOf<String, ByteArray>()
        val failing = object : MutableMap<String, ByteArray> by backing {
            override fun put(key: String, value: ByteArray): ByteArray? = throw IOException("Storage unavailable")
        }
        val client = testClient(port, principal, credential, storage = failing)
        client.state()
        val sent = exchanges.get()
        assertFailure(DeviceFailure.STORAGE, client::acquire)
        assertEquals(sent, exchanges.get())
    }

    @Test
    fun credentialReadFailureIsStorageFailure() {
        val storage = object : MutableMap<String, ByteArray> by mutableMapOf<String, ByteArray>() {
            override fun get(key: String): ByteArray? = throw IOException("Storage unavailable")
        }
        val client = testClient(1, principal, credential, storage = storage)
        runBlocking { assertFailure(DeviceFailure.STORAGE, client::state) }
    }

    @Test
    fun lostReplyRetriesTheSameCommandWithoutExtendingExpression() {
        var firstBody: String? = null
        var retryBody: String? = null
        var commandAttempts = 0
        serve(onCommand = { exchange, body ->
            val reply = authority.handle(ProtocolCodec.decodeCommand(body), principal)
            if (commandAttempts++ == 0) {
                firstBody = body
                nowMs = 500
                exchange.close()
            } else {
                retryBody = body
                exchange.reply(reply.code?.httpStatus ?: 200, ProtocolCodec.encodeReply(reply))
                nowMs = 1000
            }
        }) { client ->
            client.acquire()
            val applied = assertNotNull(client.setExpression(Expression.HAPPY, 1000).state)
            assertEquals(0L, applied.uptimeMs)
            assertEquals(Expression.HAPPY, applied.expression)
            assertEquals(Expression.IDLE, client.state().expression)
        }
        assertEquals(2, commandAttempts)
        assertEquals(assertNotNull(firstBody), retryBody)
    }

    @Test
    fun disconnectedCommandStaysUnconfirmedAndBlocksDifferentMutation() =
        serve(onCommand = { exchange, _ -> exchange.close() }) { client ->
            client.acquire()
            assertFailure(DeviceFailure.TRANSPORT) { client.setExpression(Expression.HAPPY, 1000) }
            val sent = exchanges.get()
            assertFailure(DeviceFailure.UNCONFIRMED, client::release)
            assertEquals(sent, exchanges.get())
            assertEquals(Expression.IDLE, client.state().expression)
            assertFailure(DeviceFailure.UNCONFIRMED, client::release)
        }

    @Test
    fun expiredRetryDoesNotResolveTheLostReply() = serve(onCommand = { exchange, body ->
        val reply = authority.handle(ProtocolCodec.decodeCommand(body), principal)
        if (reply.state != null) {
            nowMs = 6000
            exchange.close()
        } else {
            exchange.reply(assertNotNull(reply.code).httpStatus, ProtocolCodec.encodeReply(reply))
        }
    }) { client ->
        client.acquire()
        val failure = assertFailsWith<DeviceClientException> { client.setExpression(Expression.HAPPY, 1000) }
        assertEquals(DeviceFailure.UNCONFIRMED, failure.failure)
        assertEquals(ErrorCode.LEASE_EXPIRED, failure.code)
        assertFailure(DeviceFailure.UNCONFIRMED, client::acquire)
        val current = client.state()
        assertEquals(Expression.IDLE, current.expression)
        assertEquals(null, current.ownerClientId)
        assertEquals(clientId, client.acquire().state?.ownerClientId)
    }

    @Test
    fun lostAcquireCanBeRetriedExactlyAndRecoveredAfterItsLeaseExpires() {
        val attempts = mutableListOf<String>()
        TestTls.serve({ exchange ->
            runBlocking {
                if (exchange.requestURI.path == "/v1/state") {
                    exchange.reply(200, ProtocolCodec.encodeState(authority.snapshot()))
                } else {
                    val body = exchange.requestBody.reader().readText()
                    attempts.add(body)
                    val reply = authority.handle(ProtocolCodec.decodeControl(ControlAction.ACQUIRE, body), principal)
                    if (attempts.size == 1) {
                        nowMs = 6000L
                        exchange.close()
                    } else {
                        exchange.reply(reply.code?.httpStatus ?: 200, ProtocolCodec.encodeReply(reply))
                    }
                }
            }
        }) { port ->
            runBlocking {
                val client = testClient(port, principal, credential)
                assertFailure(DeviceFailure.UNCONFIRMED, client::acquire)
                assertEquals(2, attempts.size)
                assertEquals(attempts[0], attempts[1])
                assertEquals(null, client.state().ownerClientId)
                assertEquals(clientId, client.acquire().state?.ownerClientId)
                assertEquals(3, attempts.size)
                assertTrue(attempts[1] != attempts[2])
            }
        }
    }

    @Test
    fun uniform401FromPinnedPeerReportsRejection() {
        val body = """{"version":1,"request_id":null,"status":"rejected","state":null,"code":"UNAUTHENTICATED"}"""
        TestTls.serve({ it.reply(401, body) }) { port ->
            runBlocking {
                val client = testClient(port, principal, credential)
                val failure = assertFailsWith<DeviceClientException> { client.state() }
                assertEquals(DeviceFailure.REJECTED, failure.failure)
                assertEquals(ErrorCode.UNAUTHENTICATED, failure.code)
            }
        }
    }

    @Test
    fun oversizedChunkedResponseCannotConfirmCommand() = serve(onCommand = { exchange, body ->
        val reply = authority.handle(ProtocolCodec.decodeCommand(body), principal)
        val oversized = ProtocolCodec.encodeReply(reply).padEnd(4097)
        exchange.responseHeaders.set("Content-Type", "application/json")
        exchange.sendResponseHeaders(200, 0)
        exchange.responseBody.use { it.write(oversized.encodeToByteArray()) }
    }) { client ->
        client.acquire()
        assertFailure(DeviceFailure.INVALID_RESPONSE) { client.setExpression(Expression.HAPPY, 1000) }
    }

    @Test
    fun nonJsonContentTypeCannotConfirmCommand() = serve(onCommand = { exchange, body ->
        val reply = authority.handle(ProtocolCodec.decodeCommand(body), principal)
        val bytes = ProtocolCodec.encodeReply(reply).encodeToByteArray()
        exchange.responseHeaders.set("Content-Type", "text/plain")
        exchange.sendResponseHeaders(200, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }) { client ->
        client.acquire()
        assertFailure(DeviceFailure.INVALID_RESPONSE) { client.setExpression(Expression.HAPPY, 1000) }
    }

    @Test
    fun invalidJsonCannotConfirmCommand() = serve(onCommand = { exchange, _ ->
        exchange.reply(200, "{")
    }) { client ->
        client.acquire()
        assertFailure(DeviceFailure.INVALID_RESPONSE) { client.setExpression(Expression.HAPPY, 1000) }
    }

    @Test
    fun unknownReplyCodeCannotConfirmCommand() = serve(onCommand = { exchange, body ->
        val id = ProtocolCodec.decodeCommand(body).header.requestId
        exchange.reply(409, """{"version":1,"request_id":"$id","status":"rejected","state":null,"code":"FUTURE_CODE"}""")
    }) { client ->
        client.acquire()
        assertFailure(DeviceFailure.INVALID_RESPONSE) { client.setExpression(Expression.HAPPY, 1000) }
    }

    @Test
    fun staleSequenceDoesNotProbeTheNextSequence() = serve { client ->
        val boot = authority.snapshot().bootId
        val old = RequestHeader("66666666-6666-4666-8666-666666666666", clientId, boot, 1)
        assertNotNull(authority.handle(ControlRequest(old, ControlAction.ACQUIRE), principal).state)

        assertEquals(ErrorCode.STALE_SEQUENCE, client.acquire().code)
        val blocked = assertFailsWith<DeviceClientException> { client.acquire() }
        assertEquals(ErrorCode.STALE_SEQUENCE, blocked.code)
    }

    private suspend fun assertFailure(failure: DeviceFailure, call: suspend () -> Any) {
        assertEquals(failure, assertFailsWith<DeviceClientException> { call() }.failure)
    }

    private fun serve(
        onCommand: suspend (HttpExchange, String) -> Unit = ::handleCommand,
        test: suspend (DeviceClient) -> Unit,
    ) = serveClients(onCommand) { port -> test(testClient(port, principal, credential)) }

    private fun serveClients(
        onCommand: suspend (HttpExchange, String) -> Unit = ::handleCommand,
        test: suspend (Int) -> Unit,
    ) = TestTls.serve({ exchange ->
        exchanges.incrementAndGet()
        assertTrue(exchange.requestHeaders.getFirst("Authorization") == "Bearer $credential")
        runBlocking {
            when (val route = exchange.requestURI.path) {
                "/v1/state" -> exchange.reply(200, ProtocolCodec.encodeState(authority.snapshot()))
                "/v1/commands" -> onCommand(exchange, exchange.requestBody.reader().readText())
                else -> {
                    val action = ControlAction.valueOf(route.substringAfterLast('/').uppercase())
                    val request = ProtocolCodec.decodeControl(action, exchange.requestBody.reader().readText())
                    val reply = authority.handle(request, principal)
                    exchange.reply(reply.code?.httpStatus ?: 200, ProtocolCodec.encodeReply(reply))
                }
            }
        }
    }) { port ->
        runBlocking { test(port) }
    }

    private suspend fun handleCommand(exchange: HttpExchange, body: String) {
        val reply = authority.handle(ProtocolCodec.decodeCommand(body), principal)
        exchange.reply(reply.code?.httpStatus ?: 200, ProtocolCodec.encodeReply(reply))
    }
}
