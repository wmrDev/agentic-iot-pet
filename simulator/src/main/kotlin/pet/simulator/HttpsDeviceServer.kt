package pet.simulator

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsParameters
import com.sun.net.httpserver.HttpsServer
import java.net.InetSocketAddress
import java.nio.charset.CharacterCodingException
import javax.net.ssl.SSLContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pet.control.DeviceAuthority
import pet.history.EventKind
import pet.protocol.AlertMode
import pet.protocol.ConfirmationState
import pet.protocol.ControlAction
import pet.protocol.DeviceState
import pet.protocol.ErrorCode
import pet.protocol.PanelCommand
import pet.protocol.Principal
import pet.protocol.ProtocolCodec
import pet.protocol.ProtocolException
import pet.protocol.Reply
import pet.protocol.StudyPhase
import pet.sync.EventPageCodec

/** HTTPS facade for the initial control protocol. The caller supplies the TLS identity and the test registry. */
class HttpsDeviceServer(
    bindAddress: InetSocketAddress,
    tls: SSLContext,
    private val authority: DeviceAuthority,
    private val authenticate: (credential: String) -> Principal?,
) : AutoCloseable {
    private val events = SimulatorEvents()
    private val device = Mutex()
    private var previous: DeviceState? = null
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

    suspend fun recordEvent(kind: EventKind, value: Long) = device.withLock {
        events.record(snapshot().uptimeMs, kind, value)
    }

    suspend fun confirmTouch() = device.withLock { track(authority.confirmTouch()) }

    suspend fun setSoundLevel(level: Double) = authority.setSoundLevel(level)

    private suspend fun snapshot() = track(authority.snapshot(includePanel = true))

    private fun track(state: DeviceState): DeviceState {
        val study = checkNotNull(state.study)
        if (study.phase != StudyPhase.IDLE && previous?.study?.phase != study.phase) {
            events.record(state.uptimeMs, EventKind.STUDY_CHANGED, study.phase.ordinal.toLong())
        }
        val confirmation = state.confirmation
        val last = previous?.confirmation
        if (confirmation?.state == ConfirmationState.APPLIED &&
            (last?.id != confirmation.id || last.state != ConfirmationState.APPLIED)
        ) {
            events.record(state.uptimeMs, EventKind.CONFIRMATION, confirmation.id)
        }
        val alert = state.alertMode
        if (alert != null && previous?.alertMode != null && previous?.alertMode != alert) {
            // Same encoding as the firmware: 0 auto, 1 manual.
            events.record(state.uptimeMs, EventKind.ALERT_CHANGED, if (alert == AlertMode.MANUAL) 1L else 0L)
        }
        previous = state
        return state
    }

    override fun close() = server.stop(0)

    private suspend fun handle(exchange: HttpExchange) {
        val authorization = exchange.requestHeaders["Authorization"]?.singleOrNull().orEmpty()
        val token = bearer.matchEntire(authorization)?.groupValues?.get(1)
        val principal = token?.let(authenticate)
        if (principal == null) return exchange.reject(ErrorCode.UNAUTHENTICATED)

        val path = exchange.requestURI.rawPath
        val isState = path == "/v1/state"
        val isEvents = path == "/v1/events"
        if ((!isEvents && exchange.requestURI.rawQuery != null) ||
            (!isState && !isEvents && path != "/v1/commands" && path !in controls)
        ) {
            exchange.sendResponseHeaders(404, -1)
            return
        }
        val method = if (isState || isEvents) "GET" else "POST"
        if (exchange.requestMethod != method) {
            exchange.responseHeaders.set("Allow", method)
            exchange.sendResponseHeaders(405, -1)
            return
        }

        if (isState) return exchange.send(200, ProtocolCodec.encodeState(device.withLock { snapshot() }))
        if (isEvents) {
            val headers = exchange.requestHeaders
            val media = headers["Content-Type"]
            val length = headers.getFirst("Content-Length")?.toLongOrNull() ?: 0
            if (media == null && length != 0L || media != null && !jsonType.matches(media.singleOrNull().orEmpty())) {
                return exchange.reject(ErrorCode.UNSUPPORTED_MEDIA_TYPE)
            }
            if (length > MAX_REQUEST_BYTES) return exchange.reject(ErrorCode.MESSAGE_TOO_LARGE)
            if (length != 0L || headers.containsKey("Transfer-Encoding")) {
                return exchange.reject(ErrorCode.INVALID_MESSAGE)
            }
            val page = try {
                device.withLock { events.read(snapshot().bootId, exchange.requestURI.rawQuery) }
            } catch (failure: ProtocolException) {
                return exchange.reject(failure.code)
            }
            return exchange.send(200, EventPageCodec.encode(page))
        }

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
            if (control == null) ProtocolCodec.decodeMutation(body) else ProtocolCodec.decodeControl(control, body)
        } catch (e: ProtocolException) {
            return exchange.reject(e.code, e.requestId)
        }
        val reply = device.withLock {
            snapshot()
            authority.handle(request, principal).also { snapshot() }
        }
        val status = reply.code?.httpStatus ?: if (reply.confirmation != null) 202 else 200
        exchange.send(status, ProtocolCodec.encodeReply(reply, includeConfirmation = request is PanelCommand))
    }

    private fun HttpExchange.reject(code: ErrorCode, requestId: String? = null) =
        send(code.httpStatus, ProtocolCodec.encodeReply(Reply(requestId, null, code)))

    private fun HttpExchange.send(status: Int, json: String) {
        val bytes = json.encodeToByteArray()
        responseHeaders.set("Content-Type", "application/json")
        responseHeaders.set("Cache-Control", "no-store")
        if (status == 401) responseHeaders.set("WWW-Authenticate", "Bearer")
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
