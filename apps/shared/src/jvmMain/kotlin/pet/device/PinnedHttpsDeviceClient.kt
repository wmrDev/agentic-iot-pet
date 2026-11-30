package pet.device

import java.io.IOException
import java.net.Proxy
import java.net.URL
import java.nio.charset.CharacterCodingException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pet.pairing.PairedDevice
import pet.protocol.canonicalUuid
import pet.protocol.integer
import pet.protocol.readStrictObject
import pet.protocol.string
import pet.security.SecretStore
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

actual fun createDeviceClient(device: PairedDevice, store: SecretStore): DeviceClient {
    if (!canonicalUuid.matches(device.deviceId) || !canonicalUuid.matches(device.clientId) ||
        !fingerprint.matches(device.certificateFingerprint) || device.port !in 1..65535 || !isHost(device.host)
    ) throw DeviceClientException(DeviceFailure.PAIRING_REQUIRED)

    val tls = PinnedTls(device.certificateFingerprint)
    return ProtocolDeviceClient(device.clientId) { path, body ->
        withContext(Dispatchers.IO) { exchange(device, store, tls, path, body) }
    }
}

private fun exchange(
    device: PairedDevice,
    store: SecretStore,
    tls: PinnedTls,
    path: String,
    body: String?,
): DeviceResponse {
    val credential = credential(device, store)
    val url = URL("https", device.host, device.port, path)
    val connection = url.openConnection(Proxy.NO_PROXY) as HttpsURLConnection
    try {
        connection.sslSocketFactory = tls.socketFactory
        connection.hostnameVerifier = tls.hostnameVerifier
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = 2_000
        connection.readTimeout = 2_000
        connection.setRequestProperty("Connection", "close")
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("Authorization", "Bearer $credential")
        if (body != null) {
            val bytes = body.encodeToByteArray()
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            // Fixed-length streaming prevents an implicit replay by HttpURLConnection.
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
        }
        val status = connection.responseCode
        if (status == -1) throw DeviceClientException(DeviceFailure.TRANSPORT)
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
                throw DeviceClientException(DeviceFailure.TRANSPORT)
            }
            bytes.decodeToString(endIndex = size, throwOnInvalidSequence = true)
        } ?: invalidResponse()
        return DeviceResponse(status, response)
    } catch (_: SSLHandshakeException) {
        throw DeviceClientException(DeviceFailure.TLS_IDENTITY)
    } catch (_: SSLPeerUnverifiedException) {
        throw DeviceClientException(DeviceFailure.TLS_IDENTITY)
    } catch (_: CharacterCodingException) {
        invalidResponse()
    } catch (_: IOException) {
        throw DeviceClientException(DeviceFailure.TRANSPORT)
    } finally {
        connection.disconnect()
    }
}

private val fingerprint = Regex("[0-9a-f]{64}")
private val bearer = Regex("[A-Za-z0-9_-]{43}")
private val localName = Regex("[a-z0-9-]{1,57}\\.local")
private val ipv4Octet = Regex("0|[1-9][0-9]{0,2}")
private val jsonType = Regex("""\s*application/json\s*(;\s*charset\s*=\s*(utf-8|"utf-8")\s*)?""", RegexOption.IGNORE_CASE)
private val pinFields = setOf("device_id", "fingerprint", "host", "port", "client_id", "client_kind")

private fun isHost(host: String): Boolean = localName.matches(host) || host.split('.').let { octets ->
    octets.size == 4 && octets.all { ipv4Octet.matches(it) && it.toInt() <= 255 }
}

private fun credential(device: PairedDevice, store: SecretStore): String {
    val alias = "pairing/${device.deviceId}"
    val result = try {
        val token = store.get(alias)?.decodeToString(throwOnInvalidSequence = true)?.takeIf(bearer::matches)
            ?: throw DeviceClientException(DeviceFailure.PAIRING_REQUIRED)
        // Pairing writes the pin before the credential. Read in reverse order to avoid mixing pairings.
        val rawPin = store.get("$alias/pin") ?: throw DeviceClientException(DeviceFailure.PAIRING_REQUIRED)
        val pin = readStrictObject(rawPin.decodeToString(throwOnInvalidSequence = true), pinFields, 512)
        if (pin.string("device_id") != device.deviceId || pin.string("client_id") != device.clientId ||
            pin.string("fingerprint") != device.certificateFingerprint || pin.string("host") != device.host ||
            pin.integer("port") != device.port || pin.string("client_kind") != device.clientKind.name.lowercase()
        ) throw DeviceClientException(DeviceFailure.PAIRING_REQUIRED)
        token
    } catch (_: Exception) {
        null
    }
    return result ?: throw DeviceClientException(DeviceFailure.PAIRING_REQUIRED)
}
