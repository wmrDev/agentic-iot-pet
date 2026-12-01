package pet.provisioning

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import pet.connection.DeviceAddress
import pet.pairing.PairingOffer
import pet.pairing.wireName
import pet.protocol.ClientPlatform
import pet.protocol.integer
import pet.protocol.readStrictObject
import pet.protocol.string
import java.util.UUID

internal interface UsbPort : AutoCloseable {
    fun write(frame: ByteArray)
    fun readByte(): Int?
}

internal class UsbOffer(val offer: PairingOffer, val qr: BitMatrix?)

internal enum class UsbFailure(val message: String) {
    PORT_UNAVAILABLE("No se pudo abrir el puerto. Puede estar ocupado o desconectado."),
    IO("Se interrumpió la comunicación con el puerto USB."),
    INVALID_WIFI("Usa un SSID de 1 a 32 bytes y una contraseña de 8 a 63 caracteres ASCII imprimibles."),
    INVALID_FRAME("La placa devolvió o rechazó una trama inválida."),
    FRAME_TOO_LARGE("La trama USB supera 1024 bytes."),
    TIMEOUT("La placa no respondió a tiempo. Comprueba el puerto y el modo de aprovisionamiento."),
    ALREADY_PAIRED("ALREADY_PAIRED · La placa ya tiene clientes. Solicita otra oferta desde un cliente emparejado."),
    WIFI_FAILED("La placa no pudo conectarse al Wi-Fi. Comprueba la red y la contraseña."),
    NETWORK_REQUIRED("La placa aún no está en la red. Configura el Wi-Fi primero."),
    PROVISIONING_INACTIVE("Inicia la placa en modo de aprovisionamiento y vuelve a intentar."),
    REJECTED("La placa rechazó la operación USB."),
}

internal class UsbException(val failure: UsbFailure) : Exception(failure.name)

internal class UsbProvisioner(
    private val open: (String) -> UsbPort,
    private val decodeOffer: (String, ClientPlatform) -> PairingOffer,
    private val requestId: () -> String = { UUID.randomUUID().toString() },
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val log: (String) -> Unit = {},
) {
    fun setWifi(port: String, ssid: String, password: CharArray): Unit = report {
        val id = requestId()
        val frame = try {
            val size = ssid.encodeToByteArray(throwOnInvalidSequence = true).size
            if (size !in 1..32 || ssid.any(Char::isISOControl) ||
                password.size !in 8..63 || password.any { it !in ' '..'~' }
            ) fail(UsbFailure.INVALID_WIFI)

            // Encode the password directly into the mutable wire buffer.
            val prefix = (request("wifi.set", id) + ",\"ssid\":" + JsonPrimitive(ssid) + ",\"password\":\"")
                .encodeToByteArray()
            val suffix = "\"}\n".encodeToByteArray()
            ByteArray(prefix.size + password.size + password.count(::needsEscape) + suffix.size).apply {
                prefix.copyInto(this)
                var offset = prefix.size
                for (char in password) {
                    if (needsEscape(char)) this[offset++] = '\\'.code.toByte()
                    this[offset++] = char.code.toByte()
                }
                suffix.copyInto(this, offset)
            }
        } catch (_: java.nio.charset.CharacterCodingException) {
            fail(UsbFailure.INVALID_WIFI)
        } finally {
            password.fill('\u0000')
        }

        exchange(port, "wifi.set", id, frame, "host", 25_000) { reply, _ ->
            if (DeviceAddress.parse(reply.string("host") + ":443") == null) fail(UsbFailure.INVALID_FRAME)
        }
    }

    fun createOffer(port: String, platform: ClientPlatform): UsbOffer = report {
        val id = requestId()
        val frame = (request("offer.create", id) + ",\"client_kind\":\"" + platform.wireName + "\"}\n").encodeToByteArray()
        exchange(port, "offer.create", id, frame, "offer", 5_000) { reply, response ->
            if (reply["offer"] !is JsonObject) fail(UsbFailure.INVALID_FRAME)
            val payload = OFFER_OBJECT.find(response)?.groupValues?.get(1) ?: fail(UsbFailure.INVALID_FRAME)
            val offer = decodeOffer(payload, platform)
            val qr = if (platform == ClientPlatform.ANDROID) {
                QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
            } else null
            UsbOffer(offer, qr)
        }
    }

    private fun <T> exchange(
        port: String, op: String, id: String, frame: ByteArray, detail: String, timeoutMs: Long,
        applied: (JsonObject, String) -> T,
    ): T {
        val response = try {
            val opened = try {
                open(port)
            } catch (error: InterruptedException) {
                throw error
            } catch (error: UsbException) {
                throw error
            } catch (_: Exception) {
                fail(UsbFailure.PORT_UNAVAILABLE)
            }
            opened.use {
                try {
                    it.write(frame)
                } finally {
                    frame.fill(0)
                }
                readFrame(it, timeoutMs)
            }
        } catch (error: InterruptedException) {
            throw error
        } catch (error: UsbException) {
            // Close exceptions from use() may carry native diagnostics.
            fail(error.failure)
        } catch (_: Exception) {
            fail(UsbFailure.IO)
        } finally {
            frame.fill(0)
        }

        return parse {
            val keys = (Json.parseToJsonElement(response) as? JsonObject)?.keys ?: fail(UsbFailure.INVALID_FRAME)
            val reply = readStrictObject(response, keys, MAX_FRAME_BYTES - PREFIX.size - 1)
            if (reply.integer("version") != 1) fail(UsbFailure.INVALID_FRAME)
            val status = reply.string("status")
            val code = reply["code"]
            if (reply["op"] == JsonNull && reply["request_id"] == JsonNull) {
                if (keys != REPLY_FIELDS || status != "rejected") fail(UsbFailure.INVALID_FRAME)
                fail(when (reply.string("code")) {
                    "MESSAGE_TOO_LARGE" -> UsbFailure.FRAME_TOO_LARGE
                    "PROVISIONING_INACTIVE" -> UsbFailure.PROVISIONING_INACTIVE
                    else -> UsbFailure.INVALID_FRAME
                })
            }
            if (reply.string("op") != op || reply.string("request_id") != id) fail(UsbFailure.INVALID_FRAME)
            if (status == "applied" && code == JsonNull && keys == REPLY_FIELDS + detail) {
                return@parse applied(reply, response)
            }
            if (status != "rejected" || !(keys == REPLY_FIELDS ||
                    (op == "offer.create" && keys == REPLY_FIELDS + "offer" && reply["offer"] == JsonNull))
            ) fail(UsbFailure.INVALID_FRAME)
            fail(when (reply.string("code")) {
                "ALREADY_PAIRED" -> UsbFailure.ALREADY_PAIRED
                "WIFI_FAILED" -> UsbFailure.WIFI_FAILED
                "NETWORK_REQUIRED" -> UsbFailure.NETWORK_REQUIRED
                "PROVISIONING_INACTIVE" -> UsbFailure.PROVISIONING_INACTIVE
                "MESSAGE_TOO_LARGE" -> UsbFailure.FRAME_TOO_LARGE
                "INVALID_MESSAGE" -> UsbFailure.INVALID_FRAME
                else -> UsbFailure.REJECTED
            })
        }
    }

    private fun readFrame(port: UsbPort, timeoutMs: Long): String {
        val buffer = ByteArray(MAX_FRAME_BYTES)
        val deadline = nowMs() + timeoutMs
        var size = 0
        var prefixed = true
        try {
            while (nowMs() < deadline) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                val next = port.readByte() ?: continue
                if (next == '\n'.code) {
                    if (prefixed && size >= PREFIX.size) {
                        return parse { buffer.decodeToString(PREFIX.size, size, throwOnInvalidSequence = true) }
                    }
                    size = 0
                    prefixed = true
                } else if (prefixed) {
                    if (size < PREFIX.size && next.toByte() != PREFIX[size]) prefixed = false
                    else if (size < MAX_FRAME_BYTES) buffer[size++] = next.toByte()
                    if (size == MAX_FRAME_BYTES) fail(UsbFailure.FRAME_TOO_LARGE)
                }
            }
            fail(UsbFailure.TIMEOUT)
        } finally {
            buffer.fill(0)
        }
    }

    private inline fun <T> report(action: () -> T): T = try {
        action()
    } catch (error: UsbException) {
        log("USB provisioning failed: " + error.failure.name)
        throw error
    }

    private inline fun <T> parse(action: () -> T): T = try {
        action()
    } catch (error: UsbException) {
        throw error
    } catch (_: Exception) {
        fail(UsbFailure.INVALID_FRAME)
    }

    private fun request(op: String, id: String) =
        "@pp1 {\"version\":1,\"op\":\"" + op + "\",\"request_id\":\"" + id + "\""

    private companion object {
        const val MAX_FRAME_BYTES = 1024
        val PREFIX = "@pp1 ".encodeToByteArray()
        // Valid offer fields are flat and cannot contain braces.
        val OFFER_OBJECT = Regex(""""offer"\s*:\s*(\{[^{}]*})""")
        val REPLY_FIELDS = setOf("version", "op", "request_id", "status", "code")

        fun needsEscape(char: Char) = char == '"' || char == '\\'
        fun fail(failure: UsbFailure): Nothing = throw UsbException(failure)
    }
}
