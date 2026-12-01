package pet.device

import java.io.IOException
import java.net.Proxy
import java.net.URL
import java.nio.charset.CharacterCodingException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import pet.connection.DeviceAddress
import pet.connection.isDeviceHost
import pet.pairing.PairingException
import pet.pairing.PairingFailure
import pet.pairing.PairedDevice
import pet.pairing.TlsConnection
import pet.pairing.TlsHandshakeException
import pet.pairing.TlsTransport
import pet.pairing.WireRequest
import pet.pairing.WireResponse
import pet.protocol.ProtocolException
import pet.protocol.canonicalUuid
import pet.protocol.integer
import pet.protocol.readStrictObject
import pet.protocol.string
import pet.security.SecretStore
import javax.net.ssl.HttpsURLConnection

actual fun createDeviceClient(device: PairedDevice, store: SecretStore): DeviceClient =
    createDeviceClient(device, store) { null }

internal fun createDeviceClient(
    device: PairedDevice,
    store: SecretStore,
    address: () -> DeviceAddress?,
): DeviceClient {
    if (!canonicalUuid.matches(device.deviceId) || !canonicalUuid.matches(device.clientId) ||
        !fingerprint.matches(device.certificateFingerprint) || device.port !in 1..65535 || !isDeviceHost(device.host)
    ) throw DeviceClientException(DeviceFailure.PAIRING_REQUIRED)

    val tls = PinnedTls(device.certificateFingerprint)
    return ProtocolDeviceClient(device.clientId, reserveSequence = { bootId ->
        withContext(Dispatchers.IO) { reserveSequence(device, store, bootId) }
    }) { path, body ->
        val request = {
            val endpoint = address()
            exchange(
                endpoint?.host ?: device.host, endpoint?.port ?: device.port,
                tls, path, body, "Bearer ${credential(device, store)}",
            )
        }
        if (body == null) runInterruptible(Dispatchers.IO, request)
        else withContext(Dispatchers.IO) { request() }
    }
}

internal val pinnedPairingTransport: TlsTransport = object : TlsTransport {
    override suspend fun open(host: String, port: Int, verifyPeer: (String) -> Boolean): TlsConnection {
        val tls = PinnedTls { digest -> verifyPeer(digest.toHexString()) }
        return object : TlsConnection {
            override suspend fun send(request: WireRequest): WireResponse = runInterruptible(Dispatchers.IO) {
                val response = try {
                    exchange(host, port, tls, request.path, request.body.takeIf { request.method == "POST" }, request.authorization)
                } catch (error: DeviceClientException) {
                    when (error.failure) {
                        DeviceFailure.TLS_IDENTITY -> throw TlsHandshakeException()
                        DeviceFailure.INVALID_RESPONSE -> throw PairingException(PairingFailure.UNEXPECTED_RESPONSE)
                        else -> throw error
                    }
                }
                if (request.path == "/v1/pair") validatePairingResponse(response)
                WireResponse(response.status, response.body)
            }

            override fun close() = Unit // Each HTTPS exchange closes its own connection.
        }
    }
}

private fun validatePairingResponse(response: DeviceResponse) {
    try {
        if (response.status == 401) {
            // Reuse the strict validation of the uniform 401.
            try {
                response.state()
            } catch (error: DeviceClientException) {
                if (error.failure == DeviceFailure.REJECTED) return
                throw error
            }
        }
        val fields = setOf("version", "request_id", "status", "code", "confirmation", "pairing")
        val body = readStrictObject(response.body, fields, MAX_DEVICE_REPLY_BYTES)
        if (body.integer("version") != 1) invalidResponse()
        when (response.status) {
            200 -> if (body["confirmation"] != JsonNull || body["code"] != JsonNull) invalidResponse()
            202 -> {
                val confirmation = body["confirmation"] as? JsonObject ?: invalidResponse()
                if (confirmation.keys != setOf("expires_in_ms") ||
                    confirmation.integer("expires_in_ms") !in 1..15_000 ||
                    body["code"] != JsonNull || body["pairing"] != JsonNull
                ) invalidResponse()
            }
            else -> if (body["confirmation"] != JsonNull || body["pairing"] != JsonNull) invalidResponse()
        }
    } catch (_: ProtocolException) {
        throw PairingException(PairingFailure.UNEXPECTED_RESPONSE)
    } catch (_: DeviceClientException) {
        throw PairingException(PairingFailure.UNEXPECTED_RESPONSE)
    }
}

private val sequenceLock = Any()

private fun reserveSequence(device: PairedDevice, store: SecretStore, bootId: String): Int = synchronized(sequenceLock) {
    val alias = "device-client/sequence/${device.deviceId}/$bootId"
    val last = storage { store.get(alias) }?.let { bytes ->
        val text = bytes.decodeToString()
        text.toIntOrNull()?.takeIf { it > 0 && it.toString() == text }
            ?: throw DeviceClientException(DeviceFailure.STORAGE)
    } ?: 0
    if (last == Int.MAX_VALUE) throw DeviceClientException(DeviceFailure.SEQUENCE_EXHAUSTED)
    val next = last + 1
    // A lost ACK or app restart must not reuse a sequence that may have reached the device.
    storage { store.put(alias, next.toString().encodeToByteArray()) }
    next
}

private inline fun <T> storage(action: () -> T): T = try {
    action()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    throw DeviceClientException(DeviceFailure.STORAGE)
}

private fun exchange(
    host: String,
    port: Int,
    tls: PinnedTls,
    path: String,
    body: String?,
    authorization: String?,
): DeviceResponse {
    val url = URL("https", host, port, path)
    val connection = url.openConnection(Proxy.NO_PROXY) as HttpsURLConnection
    var requestMayHaveReachedServer = false
    try {
        connection.sslSocketFactory = tls.socketFactory
        connection.hostnameVerifier = tls.hostnameVerifier
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = 2_000
        connection.readTimeout = 2_000
        connection.setRequestProperty("Connection", "close")
        connection.setRequestProperty("Accept", "application/json")
        if (authorization != null) connection.setRequestProperty("Authorization", authorization)
        if (body != null) {
            val bytes = body.encodeToByteArray()
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            // Fixed-length streaming prevents an implicit replay by HttpURLConnection.
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use {
                requestMayHaveReachedServer = true
                it.write(bytes)
            }
        }
        val status = connection.responseCode
        if (status == -1) throw IOException()
        if (status == 401 && path == "/v1/clients/revoke" && connection.errorStream == null) {
            // OpenJDK hides streamed POST 401 bodies. Confirm denial over the same pin before acting.
            val denial = exchange(host, port, tls, "/v1/state", null, authorization)
            if (denial.status != 401) invalidResponse()
            return denial
        }
        if (!jsonType.matches(connection.contentType.orEmpty()) ||
            connection.getHeaderFieldInt("Content-Length", -1) > MAX_DEVICE_REPLY_BYTES
        ) invalidResponse()
        val stream = if (status >= 400) connection.errorStream else connection.inputStream
        val response = stream?.use { input ->
            val bytes = ByteArray(MAX_DEVICE_REPLY_BYTES + 1)
            var size = 0
            while (size < bytes.size) {
                val count = input.read(bytes, size, bytes.size - size)
                if (count == -1) break
                size += count
            }
            if (size > MAX_DEVICE_REPLY_BYTES) invalidResponse()
            if (connection.getHeaderFieldInt("Content-Length", size) > size) {
                throw IOException()
            }
            bytes.decodeToString(endIndex = size, throwOnInvalidSequence = true)
        } ?: invalidResponse()
        return DeviceResponse(status, response)
    } catch (_: CharacterCodingException) {
        invalidResponse()
    } catch (e: IOException) {
        val pinMismatch = generateSequence<Throwable>(e) { it.cause }.any { it is PinMismatchException }
        throw DeviceClientException(
            if (pinMismatch) DeviceFailure.TLS_IDENTITY else DeviceFailure.TRANSPORT,
            requestMayHaveReachedServer = requestMayHaveReachedServer,
        )
    } finally {
        connection.disconnect()
    }
}

private val fingerprint = Regex("[0-9a-f]{64}")
private val bearer = Regex("[A-Za-z0-9_-]{43}")
private val jsonType = Regex("""\s*application/json\s*(;\s*charset\s*=\s*(utf-8|"utf-8")\s*)?""", RegexOption.IGNORE_CASE)
private val pinFields = setOf("device_id", "fingerprint", "host", "port", "client_id", "client_kind")

private fun credential(device: PairedDevice, store: SecretStore): String {
    val alias = "pairing/${device.deviceId}"
    return try {
        val token = storage { store.get(alias) }?.decodeToString(throwOnInvalidSequence = true)?.takeIf(bearer::matches)
            ?: throw DeviceClientException(DeviceFailure.PAIRING_REQUIRED)
        // Pairing writes the pin before the credential. Read in reverse order to avoid mixing pairings.
        val rawPin = storage { store.get("$alias/pin") } ?: throw DeviceClientException(DeviceFailure.PAIRING_REQUIRED)
        val pin = readStrictObject(rawPin.decodeToString(throwOnInvalidSequence = true), pinFields, 512)
        if (pin.string("device_id") != device.deviceId || pin.string("client_id") != device.clientId ||
            pin.string("fingerprint") != device.certificateFingerprint || pin.string("host") != device.host ||
            pin.integer("port") != device.port || pin.string("client_kind") != device.clientKind.name.lowercase()
        ) throw DeviceClientException(DeviceFailure.PAIRING_REQUIRED)
        token
    } catch (_: ProtocolException) {
        throw DeviceClientException(DeviceFailure.PAIRING_REQUIRED)
    } catch (_: CharacterCodingException) {
        throw DeviceClientException(DeviceFailure.PAIRING_REQUIRED)
    }
}
