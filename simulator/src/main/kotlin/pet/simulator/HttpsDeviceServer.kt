package pet.simulator

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsParameters
import com.sun.net.httpserver.HttpsServer
import java.net.InetSocketAddress
import java.nio.charset.CharacterCodingException
import javax.net.ssl.SSLContext
import kotlinx.coroutines.runBlocking
import pet.control.DeviceAuthority
import pet.protocol.ControlAction
import pet.protocol.ErrorCode
import pet.protocol.Principal
import pet.protocol.ProtocolCodec
import pet.protocol.ProtocolException
import pet.protocol.Reply

/** HTTPS facade for the initial control protocol. The caller supplies the TLS identity and the test registry. */
class HttpsDeviceServer(
    bindAddress: InetSocketAddress,
    tls: SSLContext,
    private val authority: DeviceAuthority,
    private val authenticate: (credential: String) -> Principal?,
) : AutoCloseable {
    private val server = HttpsServer.create(bindAddress, 0).apply {
        httpsConfigurator = object : HttpsConfigurator(tls) {
            override fun configure(parameters: HttpsParameters) {
                val secure = tls.defaultSSLParameters
                secure.protocols = secure.protocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }.toTypedArray()
                parameters.setSSLParameters(secure)
            }
        }
        createContext("/") { it.use { exchange -> runBlocking { handle(exchange) } } }
        start()
    }

    val port: Int get() = server.address.port

    override fun close() = server.stop(0)

    private suspend fun handle(exchange: HttpExchange) {
        val authorization = exchange.requestHeaders["Authorization"]?.singleOrNull().orEmpty()
        val token = bearer.matchEntire(authorization)?.groupValues?.get(1)
        val principal = token?.let(authenticate)
        if (principal == null) return exchange.reject(ErrorCode.UNAUTHENTICATED)

        val path = exchange.requestURI.rawPath
        val isState = path == "/v1/state"
        if (exchange.requestURI.rawQuery != null ||
            (!isState && path != "/v1/commands" && path !in controls)
        ) {
            exchange.sendResponseHeaders(404, -1)
            return
        }
        val method = if (isState) "GET" else "POST"
        if (exchange.requestMethod != method) {
            exchange.responseHeaders.set("Allow", method)
            exchange.sendResponseHeaders(405, -1)
            return
        }

        if (isState) return exchange.send(200, ProtocolCodec.encodeState(authority.snapshot()))

        val mediaType = exchange.requestHeaders["Content-Type"]?.singleOrNull().orEmpty()
        if (!jsonType.matches(mediaType)) return exchange.reject(ErrorCode.UNSUPPORTED_MEDIA_TYPE)
        val bytes = exchange.requestBody.readNBytes(MAX_REQUEST_BYTES + 1)
        if (bytes.size > MAX_REQUEST_BYTES) return exchange.reject(ErrorCode.MESSAGE_TOO_LARGE)
        val body = try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            return exchange.reject(ErrorCode.UNSUPPORTED_MEDIA_TYPE)
        }
        val request = try {
            val control = controls[path]
            if (control == null) ProtocolCodec.decodeCommand(body) else ProtocolCodec.decodeControl(control, body)
        } catch (e: ProtocolException) {
            return exchange.reject(e.code)
        }
        val reply = authority.handle(request, principal)
        exchange.send(reply.code?.httpStatus ?: 200, ProtocolCodec.encodeReply(reply))
    }

    private fun HttpExchange.reject(code: ErrorCode) = send(code.httpStatus, ProtocolCodec.encodeReply(Reply(null, null, code)))

    private fun HttpExchange.send(status: Int, json: String) {
        val bytes = json.encodeToByteArray()
        responseHeaders.set("Content-Type", "application/json")
        responseHeaders.set("Cache-Control", "no-store")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    private companion object {
        const val MAX_REQUEST_BYTES = 1024
        val bearer = Regex("Bearer ([A-Za-z0-9_-]{43})")
        val jsonType = Regex("""\s*application/json\s*(;\s*charset\s*=\s*(utf-8|"utf-8")\s*)?""", RegexOption.IGNORE_CASE)
        val controls = ControlAction.entries.associateBy { "/v1/control/${it.name.lowercase()}" }
    }
}
