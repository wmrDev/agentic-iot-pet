package pet.pairing

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pet.control.MonotonicClock
import pet.protocol.ClientPlatform
import pet.protocol.ErrorCode
import pet.protocol.ProtocolException
import pet.protocol.canonicalUuid
import pet.protocol.integer
import pet.protocol.invalid
import pet.protocol.readStrictObject
import pet.protocol.string
import pet.security.SecretStore
import kotlin.coroutines.cancellation.CancellationException
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * App side of contracts/EMPAREJAMIENTO.md: validates the offer locally, pins the key fingerprint during the
 * handshake, sends `POST /v1/pair` and repeats the exact request every 1 000 ms while it receives 202.
 * Only after a 200 it writes `pairing/<device_id>/pin` and then `pairing/<device_id>` (the credential); if a
 * write fails, both aliases are deleted (D15). A pinned fingerprint is never replaced.
 */
@OptIn(ExperimentalUuidApi::class)
class PairingClient(
    private val transport: TlsTransport,
    private val store: SecretStore,
    private val clock: MonotonicClock,
    private val civilClock: CivilClock,
    private val clientKind: ClientPlatform,
    private val clientName: String,
    private val log: PairingLog,
) {
    /** Consecutive 401 per device, each on a distinct request after a handshake with the pinned key (D15). */
    private val unauthenticatedInARow = mutableMapOf<String, Int>()

    /** Strictly parses the QR/USB offer before any connection. Throws [PairingException] with `MALFORMED_OFFER`. */
    fun decodeOffer(payload: String): PairingOffer {
        val scannedAt = clock.nowMs()
        try {
            val body = readStrictObject(payload, OFFER_FIELDS, MAX_OFFER_BYTES)
            if (body.integer("version") != 1) invalid()
            val expiresIn = body.integer("expires_in_ms").takeIf { it in 1..MAX_OFFER_TTL_MS } ?: invalid()
            val kind = body.string("client_kind")
            if (kind != clientKind.wireName) invalid()
            return PairingOffer(
                deviceId = body.string("device_id").takeIf(canonicalUuid::matches) ?: invalid(),
                certificateFingerprint = body.string("fingerprint").takeIf(fingerprintPattern::matches) ?: invalid(),
                oneTimeSecret = body.string("secret").takeIf(base64Token::matches) ?: invalid(),
                expiresAt = scannedAt + expiresIn,
                host = body.string("host").takeIf(::isHost) ?: invalid(),
                port = body.integer("port").takeIf { it in 1..65_535 } ?: invalid(),
                clientKind = clientKind,
            )
        } catch (_: ProtocolException) {
            log.log("offer rejected failure=${PairingFailure.MALFORMED_OFFER}")
            throw PairingException(PairingFailure.MALFORMED_OFFER)
        }
    }

    /** Pairs with the device named by [offer]. Throws [PairingException] on any outcome other than 200 `applied`. */
    suspend fun pair(offer: PairingOffer): PairedDevice {
        if (clock.nowMs() >= offer.expiresAt) fail(offer.deviceId, PairingFailure.LOCAL_OFFER_EXPIRED)
        // The fingerprint pinned for this device_id is never replaced: only a new pairing after forgetting it.
        val pinned = loadPaired(offer.deviceId)
        if (pinned != null && pinned.certificateFingerprint != offer.certificateFingerprint) {
            fail(offer.deviceId, PairingFailure.IDENTITY_MISMATCH)
        }
        val requestId = Uuid.random().toString()
        val request = WireRequest(
            "POST",
            "/v1/pair",
            "application/json",
            null,
            buildJsonObject {
                put("version", 1)
                put("request_id", requestId)
                put("device_id", offer.deviceId)
                put("secret", offer.oneTimeSecret)
                put("client_name", clientName)
            }.toString(),
        )
        val pairing = exchange(offer, request)
        val paired = pairing?.let { toPaired(offer, it) } ?: fail(offer.deviceId, PairingFailure.UNEXPECTED_RESPONSE)
        persist(paired.first, paired.second)
        unauthenticatedInARow.remove(offer.deviceId)
        log.log("pairing applied device_id=${offer.deviceId} client_id=${paired.first.clientId}")
        return paired.first
    }

    /**
     * Repeats the exact [request] every 1 000 ms while it receives 202, or after a lost reply (the device retains
     * the final result 30 000 ms, D15), until 20 000 ms after the first send. Returns the `pairing` object of the 200.
     * Every new connection checks the offer fingerprint during the handshake.
     */
    private suspend fun exchange(offer: PairingOffer, request: WireRequest): JsonObject? {
        val deviceId = offer.deviceId
        val firstSentAt = clock.nowMs()
        var connection: TlsConnection? = null
        val requestId = requestIdOf(request.body)
        suspend fun waitOrGiveUp() {
            if (clock.nowMs() + RETRY_MS >= firstSentAt + RETRY_CAP_MS) fail(deviceId, PairingFailure.UNCONFIRMED)
            delay(RETRY_MS)
        }
        try {
            while (true) {
                val response = try {
                    // The cap also bounds a request in flight: no final answer by then means unconfirmed (D15).
                    withTimeoutOrNull(firstSentAt + RETRY_CAP_MS - clock.nowMs()) {
                        val open = connection
                            ?: transport.open(offer.host, offer.port) { it == offer.certificateFingerprint }
                                .also { connection = it }
                        open.send(request)
                    } ?: fail(deviceId, PairingFailure.UNCONFIRMED)
                } catch (_: TlsHandshakeException) {
                    fail(deviceId, PairingFailure.IDENTITY_MISMATCH)
                } catch (e: PairingException) {
                    throw e
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Transport failure: the outcome is uncertain, so the same request is repeated (D15).
                    connection?.let { runCatching { it.close() } }
                    connection = null
                    log.log("pairing reply lost device_id=$deviceId")
                    null
                }
                if (response == null) {
                    waitOrGiveUp()
                    continue
                }
                val body = parse(response.body)
                val status = (body?.get("status") as? JsonPrimitive)?.takeIf { it.isString }?.content
                // At most 4 096 bytes, and only the uniform 401 omits the request_id echo (D15).
                val echoed = response.status == 401 || (body?.let { requestIdOf(it) } == requestId)
                if (response.body.encodeToByteArray().size > MAX_REPLY_BYTES || !echoed) {
                    fail(deviceId, PairingFailure.UNEXPECTED_RESPONSE)
                }
                when {
                    response.status == 200 && status == "applied" -> return body?.get("pairing") as? JsonObject
                    // After the first 202 the device decides; the local deadline no longer applies (D15).
                    response.status == 202 && status == "pending_confirmation" -> waitOrGiveUp()
                    status == "rejected" -> {
                        val code = (body?.get("code") as? JsonPrimitive)?.content
                            ?.let { name -> ErrorCode.entries.firstOrNull { it.name == name } }
                            ?.takeIf { it.httpStatus == response.status }
                            ?: fail(deviceId, PairingFailure.UNEXPECTED_RESPONSE)
                        fail(deviceId, PairingFailure.REJECTED, code)
                    }
                    else -> fail(deviceId, PairingFailure.UNEXPECTED_RESPONSE)
                }
            }
        } finally {
            connection?.let { runCatching { it.close() } }
        }
    }

    /**
     * Loads a pairing. It counts only with both aliases and a `/pin` that parses with [deviceId]; otherwise the
     * remaining alias is deleted and null is returned (D15).
     */
    fun loadPaired(deviceId: String): PairedDevice? {
        val pin = store.get(pinAlias(deviceId))
        val credential = store.get(credentialAlias(deviceId))
        val device = if (pin != null && credential != null && base64Token.matches(credential.decodeToString())) {
            parsePin(pin.decodeToString())?.takeIf { it.deviceId == deviceId }
        } else {
            null
        }
        if (device == null && (pin != null || credential != null)) {
            deleteAliases(deviceId)
            log.log("pairing discarded device_id=$deviceId reason=incomplete")
        }
        return device
    }

    /**
     * Reads `GET /v1/state` over the pinned identity and returns whether it was authorised. Both aliases are
     * deleted only after two consecutive 401 on distinct requests with a correct handshake (D15). A different
     * fingerprint replaces nothing and keeps the aliases.
     */
    suspend fun checkAccess(device: PairedDevice): Boolean {
        // Trust comes only from SecretStore, never from the fingerprint carried by the argument (D15).
        val pinned = loadPaired(device.deviceId) ?: return false
        val credential = store.get(credentialAlias(pinned.deviceId))?.decodeToString() ?: return false
        val connection = try {
            transport.open(pinned.host, pinned.port) { it == pinned.certificateFingerprint }
        } catch (_: TlsHandshakeException) {
            log.log("access check failed device_id=${device.deviceId} failure=${PairingFailure.IDENTITY_MISMATCH}")
            return false
        }
        val response = connection.use { it.send(WireRequest("GET", "/v1/state", null, "Bearer $credential", "")) }
        if (response.status != 401) {
            unauthenticatedInARow.remove(device.deviceId)
            return response.status == 200
        }
        val count = (unauthenticatedInARow[device.deviceId] ?: 0) + 1
        if (count < 2) {
            unauthenticatedInARow[device.deviceId] = count
            log.log("access denied device_id=${device.deviceId} code=${ErrorCode.UNAUTHENTICATED}")
        } else {
            unauthenticatedInARow.remove(device.deviceId)
            deleteAliases(device.deviceId)
            log.log("pairing revoked device_id=${pinned.deviceId} client_id=${pinned.clientId}")
        }
        return false
    }

    /** Manual forget: deletes both aliases of [device]. */
    fun forget(device: PairedDevice) {
        deleteAliases(device.deviceId)
        unauthenticatedInARow.remove(device.deviceId)
        log.log("pairing forgotten device_id=${device.deviceId}")
    }

    private fun toPaired(offer: PairingOffer, pairing: JsonObject): Pair<PairedDevice, String>? = try {
        val body = readStrictObject(pairing.toString(), PAIRING_FIELDS, Int.MAX_VALUE)
        val clientId = body.string("client_id").takeIf(canonicalUuid::matches) ?: invalid()
        if (body.string("client_kind") != offer.clientKind.wireName) invalid()
        val credential = body.string("credential").takeIf(base64Token::matches) ?: invalid()
        PairedDevice(offer.deviceId, offer.certificateFingerprint, clientId, offer.clientKind, offer.host, offer.port) to
            credential
    } catch (_: ProtocolException) {
        null
    }

    /** First `/pin`, then the credential. If either write fails, both aliases are deleted (D15). */
    private fun persist(device: PairedDevice, credential: String) {
        val pin = buildJsonObject {
            put("device_id", device.deviceId)
            put("fingerprint", device.certificateFingerprint)
            put("host", device.host)
            put("port", device.port)
            put("client_id", device.clientId)
            put("client_kind", device.clientKind.wireName)
        }.toString()
        try {
            // A new pairing for this device_id starts after deleting both aliases; the fingerprint is never replaced.
            deleteAliases(device.deviceId)
            store.put(pinAlias(device.deviceId), pin.encodeToByteArray())
            store.put(credentialAlias(device.deviceId), credential.encodeToByteArray())
        } catch (_: Exception) {
            deleteAliases(device.deviceId)
            fail(device.deviceId, PairingFailure.SECRET_STORE_FAILED)
        }
    }

    private fun parsePin(json: String): PairedDevice? = try {
        val body = readStrictObject(json, PIN_FIELDS, Int.MAX_VALUE)
        val kind = body.string("client_kind")
        PairedDevice(
            deviceId = body.string("device_id").takeIf(canonicalUuid::matches) ?: invalid(),
            certificateFingerprint = body.string("fingerprint").takeIf(fingerprintPattern::matches) ?: invalid(),
            clientId = body.string("client_id").takeIf(canonicalUuid::matches) ?: invalid(),
            clientKind = ClientPlatform.entries.firstOrNull { it.wireName == kind } ?: invalid(),
            host = body.string("host").takeIf(::isHost) ?: invalid(),
            port = body.integer("port").takeIf { it in 1..65_535 } ?: invalid(),
        )
    } catch (_: ProtocolException) {
        null
    }

    private fun deleteAliases(deviceId: String) {
        store.delete(pinAlias(deviceId))
        store.delete(credentialAlias(deviceId))
    }

    private fun requestIdOf(body: String): String? = parse(body)?.let(::requestIdOf)

    private fun requestIdOf(body: JsonObject): String? =
        (body["request_id"] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun parse(body: String): JsonObject? = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()

    private fun fail(deviceId: String, failure: PairingFailure, code: ErrorCode? = null): Nothing {
        log.log("pairing failed device_id=$deviceId failure=$failure code=${code ?: "-"}")
        throw PairingException(failure, code)
    }

    private companion object {
        const val MAX_OFFER_BYTES = 512
        const val MAX_REPLY_BYTES = 4_096
        const val MAX_OFFER_TTL_MS = 60_000
        const val RETRY_MS = 1_000L
        const val RETRY_CAP_MS = 20_000L
        val OFFER_FIELDS =
            setOf("version", "device_id", "fingerprint", "host", "port", "client_kind", "secret", "expires_in_ms")
        val PIN_FIELDS = setOf("device_id", "fingerprint", "host", "port", "client_id", "client_kind")
        val PAIRING_FIELDS = setOf("client_id", "client_kind", "credential")
        val fingerprintPattern = Regex("[0-9a-f]{64}")
        val ipv4 = Regex("((25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])\\.){3}(25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])")
        val localName = Regex("[a-z0-9-]{1,57}\\.local")

        fun isHost(host: String) = ipv4.matches(host) || localName.matches(host)

        fun credentialAlias(deviceId: String) = "pairing/$deviceId"

        fun pinAlias(deviceId: String) = "pairing/$deviceId/pin"
    }
}
