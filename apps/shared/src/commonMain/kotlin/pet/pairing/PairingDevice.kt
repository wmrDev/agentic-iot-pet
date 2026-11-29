package pet.pairing

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pet.control.DeviceAuthority
import pet.control.MonotonicClock
import pet.protocol.ClientPlatform
import pet.protocol.ControlAction
import pet.protocol.ErrorCode
import pet.protocol.Principal
import pet.protocol.ProtocolCodec
import pet.protocol.ProtocolException
import pet.protocol.Reply
import pet.protocol.canonicalUuid
import pet.protocol.integer
import pet.protocol.invalid
import pet.protocol.readStrictObject
import pet.protocol.string
import pet.security.constantTimeEquals
import pet.security.sha256
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Simulated device for contracts/EMPAREJAMIENTO.md: USB provisioning frames, offers, `POST /v1/pair`,
 * client credentials, revocation, the physical confirmation slot and the authenticated routes of the v1
 * contract (delegated to [pet.control.DeviceAuthority]). Shared by tests and the simulator; it models the
 * firmware rules, it is not the firmware.
 *
 * [provisioning] is true when the board booted while the sensor was held; no remote order can set it.
 * Offer secrets and credentials are kept only as SHA-256 and compared in constant time; the plain offer secret
 * lives in RAM only while the offer is active, to repeat an issuance reply.
 */
@OptIn(ExperimentalUuidApi::class)
class PairingDevice(
    private val clock: MonotonicClock,
    private val identity: DeviceIdentity,
    private val offerSecrets: TokenSource,
    private val credentials: TokenSource,
    private val wifi: WifiJoiner,
    private val provisioning: Boolean,
    private val log: PairingLog,
    private val bootId: String = Uuid.random().toString(),
    private val storage: RegistryStorage = RegistryStorage { true },
) {
    private class Client(val clientId: String, val kind: ClientPlatform, val name: String, val credentialHash: ByteArray)

    private class Offer(val serial: Int, val kind: ClientPlatform, val secretHash: ByteArray, var secret: String?, val expiresAt: Long) {
        var state = OfferState.ACTIVE
        var reservation: Reservation? = null
    }

    /**
     * A `POST /v1/pair` that reserved the offer. Only the SHA-256 of its exact body is kept, never the secret.
     * [final] is fixed at [finalAt] and dropped with the whole reservation 30 000 ms later.
     */
    private class Reservation(val requestId: String, val bodyHash: ByteArray, val clientName: String, val reservedAt: Long) {
        var final: WireResponse? = null
        var finalAt = 0L
    }

    private class PendingRevoke(
        val requester: String,
        val requestId: String,
        val body: JsonObject,
        val target: String,
        val reservedAt: Long,
    )

    /** Cached reply of an offers or revoke request. An applied issuance keeps the offer serial, never the secret. */
    private class Cached(val body: JsonObject, val response: WireResponse?, val offerSerial: Int? = null)

    private class History {
        var highestSequence = 0
        val replies = linkedMapOf<String, Cached>()

        fun store(requestId: String, cached: Cached) {
            replies[requestId] = cached
            if (replies.size > MAX_REPLIES) replies.remove(replies.keys.first())
        }
    }

    private val mutex = Mutex()
    private val authority = DeviceAuthority(clock, bootId)
    private val bootedAt = clock.nowMs()
    private var host: String? = null
    private val clients = mutableListOf<Client>()
    private val histories = mutableMapOf<String, History>()
    private var offer: Offer? = null
    private var offerSerial = 0
    private var expiredOfferSerial = 0
    private var pendingRevoke: PendingRevoke? = null

    /** Handles one USB line (`@pp1 {json}`) and returns the response line. */
    suspend fun usb(frame: String): String = mutex.withLock {
        val now = clock.nowMs()
        expire(now)
        val text = frame.removeSuffix("\n").removeSuffix("\r")
        val loose = text.takeIf { it.startsWith(USB_PREFIX) && frame.encodeToByteArray().size <= MAX_USB_BYTES }
            ?.let { runCatching { Json.parseToJsonElement(it.removePrefix(USB_PREFIX)) as? JsonObject }.getOrNull() }
        val op = (loose?.get("op") as? JsonPrimitive)?.takeIf { it.isString }?.content
        val requestId = (loose?.get("request_id") as? JsonPrimitive)?.content?.takeIf(canonicalUuid::matches)
        val reply = when {
            !provisioning || now - bootedAt >= PROVISIONING_MS -> usbReply(op, requestId, PROVISIONING_INACTIVE)
            loose == null -> usbReply(null, null, INVALID_MESSAGE)
            else -> usbOperation(op, requestId, text.removePrefix(USB_PREFIX), now)
        }
        log.log("usb op=${op ?: "-"} status=${(reply["status"] as JsonPrimitive).content} code=${reply.codeText()}")
        "$USB_PREFIX$reply\n"
    }

    /**
     * Handles one HTTPS request after the TLS layer: pairing, offers, clients, revocation, state and control.
     * Without a network the board is unreachable: it throws [IllegalStateException] before any effect.
     */
    suspend fun handle(request: WireRequest): WireResponse = mutex.withLock {
        check(host != null) { "device has no network" }
        val now = clock.nowMs()
        expire(now)
        if (request.method == "POST" && request.path == "/v1/pair") pair(request, now) else authenticated(request, now)
    }

    /**
     * Reports a touch on the sensor. Only a press that started after the reservation counts, at its release: a
     * release inside the window confirms even if the touch is reported after the window ended, so it is evaluated
     * before closing expired windows. A window that another event already closed stays closed.
     */
    suspend fun touch(pressedAtMs: Long, releasedAtMs: Long): Unit = mutex.withLock {
        val now = clock.nowMs()
        fun valid(reservedAt: Long) =
            pressedAtMs > reservedAt && releasedAtMs >= pressedAtMs && releasedAtMs < reservedAt + CONFIRMATION_MS
        val current = offer
        val reservation = current?.reservation
        val revoke = pendingRevoke
        if (current?.state == OfferState.RESERVED && reservation != null && valid(reservation.reservedAt)) {
            confirmPairing(current, reservation, now)
        } else if (revoke != null && valid(revoke.reservedAt)) {
            pendingRevoke = null
            val response = revokeNow(revoke.requestId, revoke.target)
            histories[revoke.requester]?.store(revoke.requestId, Cached(revoke.body, response))
        }
        expire(now)
    }

    /** Reports that the board lost its network: `host` becomes null until the next `wifi.set`. */
    suspend fun networkLost(): Unit = mutex.withLock {
        host = null
        log.log("network lost")
    }

    suspend fun snapshot(): PairingSnapshot = mutex.withLock {
        expire(clock.nowMs())
        PairingSnapshot(clients.map { it.clientId }, offer?.state, confirmationPending())
    }

    // --- Confirmation slot ---

    private fun confirmationPending() = offer?.state == OfferState.RESERVED || pendingRevoke != null

    /** Closes touch windows that ended without a valid touch; the result is fixed at the window end. */
    private fun expire(now: Long) {
        val current = offer
        val reservation = current?.reservation
        if (current?.state == OfferState.RESERVED && reservation != null &&
            now >= reservation.reservedAt + CONFIRMATION_MS
        ) {
            finish(current, reservation, pairReject(reservation.requestId, ErrorCode.CONFIRMATION_EXPIRED),
                reservation.reservedAt + CONFIRMATION_MS)
            log.log("pairing rejected request_id=${reservation.requestId} code=${ErrorCode.CONFIRMATION_EXPIRED}")
        }
        // The final result, which may hold a credential, lives only while now < final_at_ms + 30 000 (D15).
        if (reservation?.final != null && now >= reservation.finalAt + RETENTION_MS) current?.reservation = null
        val revoke = pendingRevoke
        if (revoke != null && now >= revoke.reservedAt + CONFIRMATION_MS) {
            pendingRevoke = null
            histories[revoke.requester]?.store(
                revoke.requestId,
                Cached(revoke.body, controlReject(revoke.requestId, ErrorCode.CONFIRMATION_EXPIRED)),
            )
            log.log("revocation rejected request_id=${revoke.requestId} code=${ErrorCode.CONFIRMATION_EXPIRED}")
        }
    }

    private fun finish(current: Offer, reservation: Reservation, response: WireResponse, at: Long) {
        current.state = OfferState.CONSUMED
        reservation.final = response
        reservation.finalAt = at
    }

    private fun confirmPairing(current: Offer, reservation: Reservation, now: Long) {
        val clientId = Uuid.random().toString()
        if (!storage.commit(clients.map { it.clientId } + clientId)) {
            finish(current, reservation, pairReject(reservation.requestId, ErrorCode.STORAGE_FAILED), now)
            log.log("pairing rejected request_id=${reservation.requestId} code=${ErrorCode.STORAGE_FAILED}")
            return
        }
        val credential = credentials.next()
        clients += Client(clientId, current.kind, reservation.clientName, sha256(credential.encodeToByteArray()))
        val pairing = buildJsonObject {
            put("client_id", clientId)
            put("client_kind", current.kind.wireName)
            put("credential", credential)
        }
        finish(current, reservation, pairReply(200, reservation.requestId, "applied", pairing = pairing), now)
        log.log("client paired client_id=$clientId client_kind=${current.kind.wireName}")
    }

    // --- USB provisioning ---

    private fun usbOperation(op: String?, requestId: String?, json: String, now: Long): JsonObject {
        val extra = when (op) {
            "hello" -> emptySet()
            "wifi.set" -> setOf("ssid", "password")
            "offer.create" -> setOf("client_kind")
            else -> return usbReply(op, requestId, INVALID_MESSAGE)
        }
        val body = try {
            readStrictObject(json, USB_FIELDS + extra, MAX_USB_BYTES).also {
                if (it.integer("version") != 1 || requestId == null) invalid()
            }
        } catch (_: ProtocolException) {
            return usbReply(op, requestId, INVALID_MESSAGE)
        }
        return when (op) {
            "hello" -> usbReply(op, requestId, null) {
                put("device_id", identity.deviceId)
                put("fingerprint", identity.fingerprint)
                put("port", identity.port)
                put("host", JsonPrimitive(host))
            }
            "wifi.set" -> {
                val (ssid, password) = try {
                    body.string("ssid") to body.string("password")
                } catch (_: ProtocolException) {
                    return usbReply(op, requestId, INVALID_MESSAGE)
                }
                if (ssid.encodeToByteArray().size !in 1..32 || password.encodeToByteArray().size !in 8..63) {
                    return usbReply(op, requestId, INVALID_MESSAGE)
                }
                val joined = wifi.join(ssid, password) ?: return usbReply(op, requestId, WIFI_FAILED)
                host = joined
                usbReply(op, requestId, null) { put("host", joined) }
            }
            else -> {
                val kind = platformOf(body["client_kind"]) ?: return usbReply(op, requestId, INVALID_MESSAGE)
                val noOffer: JsonObjectBuilder.() -> Unit = { put("offer", JsonNull) }
                if (clients.isNotEmpty()) return usbReply(op, requestId, ALREADY_PAIRED, noOffer)
                val address = host ?: return usbReply(op, requestId, NETWORK_REQUIRED, noOffer)
                val issued = issue(kind, now)
                if (issued is ErrorCode) return usbReply(op, requestId, issued.name, noOffer)
                usbReply(op, requestId, null) { put("offer", offerJson(issued as Offer, address, now)) }
            }
        }
    }

    private fun usbReply(op: String?, requestId: String?, code: String?, fields: JsonObjectBuilder.() -> Unit = {}) =
        buildJsonObject {
            put("version", 1)
            put("op", JsonPrimitive(op))
            put("request_id", JsonPrimitive(requestId))
            put("status", if (code == null) "applied" else "rejected")
            put("code", JsonPrimitive(code))
            fields()
        }

    // --- Offers ---

    /** Issues an offer, replacing the previous one, or returns the rejection code. */
    private fun issue(kind: ClientPlatform, now: Long): Any {
        if (confirmationPending()) return ErrorCode.CONFIRMATION_BUSY
        if (clients.size >= MAX_CLIENTS) return ErrorCode.CLIENT_LIMIT_REACHED
        val secret = offerSecrets.next()
        return Offer(++offerSerial, kind, sha256(secret.encodeToByteArray()), secret, now + OFFER_TTL_MS).also {
            offer = it
            log.log("offer issued client_kind=${kind.wireName}")
        }
    }

    private fun offerJson(current: Offer, address: String, now: Long) = buildJsonObject {
        put("version", 1)
        put("device_id", identity.deviceId)
        put("fingerprint", identity.fingerprint)
        put("host", address)
        put("port", identity.port)
        put("client_kind", current.kind.wireName)
        put("secret", checkNotNull(current.secret))
        put("expires_in_ms", current.expiresAt - now)
    }

    // --- POST /v1/pair ---

    private fun pair(request: WireRequest, now: Long): WireResponse {
        transportError(request)?.let { return pairReject(null, it) }
        if (request.authorization != null) return pairReject(null, ErrorCode.INVALID_MESSAGE)
        val body = try {
            readStrictObject(request.body, PAIR_FIELDS, MAX_REQUEST_BYTES)
        } catch (e: ProtocolException) {
            return pairReject(null, e.code)
        }
        val requestId = (body["request_id"] as? JsonPrimitive)?.content?.takeIf(canonicalUuid::matches)
        val fields = try {
            if (body.integer("version") != 1 || requestId == null) invalid()
            val deviceId = body.string("device_id").takeIf(canonicalUuid::matches) ?: invalid()
            val secret = body.string("secret").takeIf(base64Token::matches) ?: invalid()
            if (!clientName.matches(body.string("client_name"))) invalid()
            deviceId to secret
        } catch (_: ProtocolException) {
            return pairReject(requestId, ErrorCode.INVALID_MESSAGE)
        }
        val (deviceId, secret) = fields
        if (deviceId != identity.deviceId) return pairReject(requestId, ErrorCode.DEVICE_MISMATCH)

        val current = offer
        val reservation = current?.reservation
        if (reservation != null && reservation.requestId == requestId) {
            if (!constantTimeEquals(sha256(request.body.encodeToByteArray()), reservation.bodyHash)) {
                return pairReject(requestId, ErrorCode.ID_CONFLICT)
            }
            return reservation.final ?: pending(reservation, now)
        }
        if (current == null || !constantTimeEquals(sha256(secret.encodeToByteArray()), current.secretHash)) {
            return UNAUTHENTICATED_RESPONSE
        }
        if (current.state == OfferState.ACTIVE && now >= current.expiresAt) {
            offer = null
            expiredOfferSerial = current.serial
            log.log("offer expired request_id=$requestId code=${ErrorCode.OFFER_EXPIRED}")
            return pairReject(requestId, ErrorCode.OFFER_EXPIRED)
        }
        if (current.state != OfferState.ACTIVE) return pairReject(requestId, ErrorCode.OFFER_CONSUMED)
        if (clients.size >= MAX_CLIENTS) return pairReject(requestId, ErrorCode.CLIENT_LIMIT_REACHED)
        if (confirmationPending()) return pairReject(requestId, ErrorCode.CONFIRMATION_BUSY)

        val reserved = Reservation(requestId, sha256(request.body.encodeToByteArray()), body.string("client_name"), now)
        current.state = OfferState.RESERVED
        current.secret = null
        current.reservation = reserved
        log.log("offer reserved request_id=$requestId")
        return pending(reserved, now)
    }

    private fun pending(reservation: Reservation, now: Long) =
        pairReply(202, reservation.requestId, "pending_confirmation", remaining = reservation.reservedAt + CONFIRMATION_MS - now)

    private fun pairReject(requestId: String?, code: ErrorCode): WireResponse =
        if (code == ErrorCode.UNAUTHENTICATED) UNAUTHENTICATED_RESPONSE
        else pairReply(code.httpStatus, requestId, "rejected", code = code)

    private fun pairReply(
        status: Int,
        requestId: String?,
        state: String,
        code: ErrorCode? = null,
        remaining: Long? = null,
        pairing: JsonObject? = null,
    ) = WireResponse(
        status,
        buildJsonObject {
            put("version", 1)
            put("request_id", JsonPrimitive(requestId))
            put("status", state)
            put("code", JsonPrimitive(code?.name))
            put("confirmation", remaining?.let { buildJsonObject { put("expires_in_ms", it) } } ?: JsonNull)
            put("pairing", pairing ?: JsonNull)
        }.toString(),
    )

    // --- Authenticated routes ---

    private suspend fun authenticated(request: WireRequest, now: Long): WireResponse {
        val route = "${request.method} ${request.path}"
        if (route !in AUTHENTICATED_ROUTES) return WireResponse(404, "")
        if (request.method == "POST") transportError(request)?.let { return controlReject(null, it) }
        val client = authenticate(request.authorization) ?: return UNAUTHENTICATED_RESPONSE
        val principal = Principal(client.clientId, client.kind)
        return when (route) {
            "GET /v1/state" -> WireResponse(200, ProtocolCodec.encodeState(authority.snapshot()))
            "GET /v1/clients" -> WireResponse(200, clientsJson(client))
            "POST /v1/commands" -> control(principal) { ProtocolCodec.decodeCommand(request.body) }
            "POST /v1/control/acquire" -> control(principal) { ProtocolCodec.decodeControl(ControlAction.ACQUIRE, request.body) }
            "POST /v1/control/renew" -> control(principal) { ProtocolCodec.decodeControl(ControlAction.RENEW, request.body) }
            "POST /v1/control/release" -> control(principal) { ProtocolCodec.decodeControl(ControlAction.RELEASE, request.body) }
            else -> managed(route == "POST /v1/pair/offers", request.body, client, now)
        }
    }

    private fun authenticate(authorization: String?): Client? {
        val token = authorization?.removePrefix("Bearer ")?.takeIf { it != authorization && base64Token.matches(it) }
            ?: return null
        val hash = sha256(token.encodeToByteArray())
        // Every registered hash is compared, so the time does not depend on which client matched.
        var found: Client? = null
        for (client in clients) if (constantTimeEquals(hash, client.credentialHash)) found = client
        return found
    }

    private suspend fun control(principal: Principal, decode: () -> pet.protocol.Request): WireResponse {
        val request = try {
            decode()
        } catch (e: ProtocolException) {
            return controlReject(null, e.code)
        }
        val reply = authority.handle(request, principal)
        return WireResponse(reply.code?.httpStatus ?: 200, ProtocolCodec.encodeReply(reply))
    }

    private fun clientsJson(self: Client) = buildJsonObject {
        put("version", 1)
        put("clients", JsonArray(clients.map {
            buildJsonObject {
                put("client_id", it.clientId)
                put("client_kind", it.kind.wireName)
                put("client_name", it.name)
                put("self", it === self)
            }
        }))
    }.toString()

    /** `POST /v1/pair/offers` ([offers] true) and `POST /v1/clients/revoke`, with the v1 header rules. */
    private suspend fun managed(offers: Boolean, json: String, client: Client, now: Long): WireResponse {
        fun reject(requestId: String?, code: ErrorCode) =
            if (offers) offersReply(requestId, code, null) else controlReject(requestId, code)

        val body = try {
            readStrictObject(json, HEADER_FIELDS + (if (offers) "client_kind" else "target_client_id"), MAX_REQUEST_BYTES)
        } catch (e: ProtocolException) {
            return reject(null, e.code)
        }
        val requestId = (body["request_id"] as? JsonPrimitive)?.content?.takeIf(canonicalUuid::matches)
        val header = try {
            if (body.integer("version") != 1 || requestId == null) invalid()
            val clientId = body.string("client_id").takeIf(canonicalUuid::matches) ?: invalid()
            val boot = body.string("boot_id").takeIf(canonicalUuid::matches) ?: invalid()
            val sequence = body.integer("sequence").takeIf { it > 0 } ?: invalid()
            Triple(clientId, boot, sequence)
        } catch (_: ProtocolException) {
            return reject(requestId, ErrorCode.INVALID_MESSAGE)
        }
        val kind = if (offers) platformOf(body["client_kind"]) ?: return reject(requestId, ErrorCode.INVALID_MESSAGE) else null
        val target = if (offers) null else (body["target_client_id"] as? JsonPrimitive)
            ?.takeIf { it.isString }?.content?.takeIf(canonicalUuid::matches)
            ?: return reject(requestId, ErrorCode.INVALID_MESSAGE)
        val (clientId, boot, sequence) = header
        if (clientId != client.clientId) return reject(requestId, ErrorCode.CLIENT_MISMATCH)
        if (boot != bootId) return reject(requestId, ErrorCode.STALE_BOOT)

        val history = histories.getOrPut(clientId) { History() }
        val revoke = pendingRevoke
        if (revoke != null && revoke.requester == clientId && revoke.requestId == requestId) {
            return if (revoke.body == body) revokePending(requestId, revoke.reservedAt + CONFIRMATION_MS - now)
            else reject(requestId, ErrorCode.ID_CONFLICT)
        }
        history.replies[requestId]?.let { cached ->
            if (cached.body != body) return reject(requestId, ErrorCode.ID_CONFLICT)
            return cached.response ?: repeatIssuance(requestId, checkNotNull(cached.offerSerial), now)
        }
        if (sequence <= history.highestSequence) return reject(requestId, ErrorCode.STALE_SEQUENCE)
        history.highestSequence = sequence

        if (kind != null) {
            val issued = issue(kind, now)
            if (issued is ErrorCode) return reject(requestId, issued).also { history.store(requestId, Cached(body, it)) }
            history.store(requestId, Cached(body, null, (issued as Offer).serial))
            return offersReply(requestId, null, offerJson(issued, checkNotNull(host), now))
        }
        val response = when {
            clients.none { it.clientId == target } -> reject(requestId, ErrorCode.UNKNOWN_CLIENT)
            target == clientId -> return revokeNow(requestId, clientId)
            confirmationPending() -> reject(requestId, ErrorCode.CONFIRMATION_BUSY)
            else -> {
                pendingRevoke = PendingRevoke(clientId, requestId, body, checkNotNull(target), now)
                log.log("revocation pending request_id=$requestId target_client_id=$target")
                return revokePending(requestId, CONFIRMATION_MS)
            }
        }
        history.store(requestId, Cached(body, response))
        return response
    }

    /** Exact repeat of an applied issuance: the same offer while active, else why it no longer is (D12). */
    private fun repeatIssuance(requestId: String, serial: Int, now: Long): WireResponse {
        val current = offer?.takeIf { it.serial == serial }
        return when {
            current == null && serial == expiredOfferSerial -> offersReply(requestId, ErrorCode.OFFER_EXPIRED, null)
            current == null || current.state != OfferState.ACTIVE -> offersReply(requestId, ErrorCode.OFFER_CONSUMED, null)
            now >= current.expiresAt -> offersReply(requestId, ErrorCode.OFFER_EXPIRED, null)
            else -> offersReply(requestId, null, offerJson(current, checkNotNull(host), now))
        }
    }

    private fun offersReply(requestId: String?, code: ErrorCode?, offerObject: JsonObject?): WireResponse {
        if (code == ErrorCode.UNAUTHENTICATED) return UNAUTHENTICATED_RESPONSE
        return WireResponse(
            code?.httpStatus ?: 200,
            buildJsonObject {
                put("version", 1)
                put("request_id", JsonPrimitive(requestId))
                put("status", if (code == null) "applied" else "rejected")
                put("code", JsonPrimitive(code?.name))
                put("offer", offerObject ?: JsonNull)
            }.toString(),
        )
    }

    private fun revokePending(requestId: String, remaining: Long) = WireResponse(
        202,
        buildJsonObject {
            put("version", 1)
            put("request_id", requestId)
            put("status", "pending_confirmation")
            put("state", JsonNull)
            put("code", JsonNull)
            put("confirmation", buildJsonObject { put("expires_in_ms", remaining) })
        }.toString(),
    )

    /** Applies the revocation of [target] atomically: registry, lease, reply cache, sequence and pending slot. */
    private suspend fun revokeNow(requestId: String, target: String): WireResponse {
        if (clients.none { it.clientId == target }) return controlReject(requestId, ErrorCode.UNKNOWN_CLIENT)
        if (!storage.commit(clients.map { it.clientId }.filter { it != target })) {
            return controlReject(requestId, ErrorCode.STORAGE_FAILED)
        }
        clients.removeAll { it.clientId == target }
        histories.remove(target)
        authority.revoke(target)
        if (pendingRevoke?.requester == target) pendingRevoke = null
        log.log("client revoked client_id=$target")
        return WireResponse(200, ProtocolCodec.encodeReply(Reply(requestId, authority.snapshot(), null)))
    }

    private fun controlReject(requestId: String?, code: ErrorCode): WireResponse =
        if (code == ErrorCode.UNAUTHENTICATED) UNAUTHENTICATED_RESPONSE
        else WireResponse(code.httpStatus, ProtocolCodec.encodeReply(Reply(requestId, null, code)))

    // --- Helpers ---

    private fun transportError(request: WireRequest): ErrorCode? {
        val mediaType = request.contentType?.substringBefore(';')?.trim()?.lowercase()
        if (mediaType != "application/json") return ErrorCode.UNSUPPORTED_MEDIA_TYPE
        if (request.body.encodeToByteArray().size > MAX_REQUEST_BYTES) return ErrorCode.MESSAGE_TOO_LARGE
        return null
    }

    private fun platformOf(value: Any?): ClientPlatform? =
        (value as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { wire ->
            ClientPlatform.entries.firstOrNull { it.wireName == wire }
        }

    private fun JsonObject.codeText() = (this["code"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: "-"

    private companion object {
        const val USB_PREFIX = "@pp1 "
        const val MAX_USB_BYTES = 1024
        const val MAX_REQUEST_BYTES = 1024
        const val MAX_CLIENTS = 4
        const val MAX_REPLIES = 64
        const val OFFER_TTL_MS = 60_000L
        const val CONFIRMATION_MS = 15_000L
        const val RETENTION_MS = 30_000L
        const val PROVISIONING_MS = 300_000L

        // USB-only codes of contracts/EMPAREJAMIENTO.md; they have no HTTP status.
        const val INVALID_MESSAGE = "INVALID_MESSAGE"
        const val PROVISIONING_INACTIVE = "PROVISIONING_INACTIVE"
        const val WIFI_FAILED = "WIFI_FAILED"
        const val ALREADY_PAIRED = "ALREADY_PAIRED"
        const val NETWORK_REQUIRED = "NETWORK_REQUIRED"

        val USB_FIELDS = setOf("version", "op", "request_id")
        val PAIR_FIELDS = setOf("version", "request_id", "device_id", "secret", "client_name")
        val HEADER_FIELDS = setOf("version", "request_id", "client_id", "boot_id", "sequence")
        val AUTHENTICATED_ROUTES = setOf(
            "GET /v1/state", "GET /v1/clients", "POST /v1/commands", "POST /v1/control/acquire",
            "POST /v1/control/renew", "POST /v1/control/release", "POST /v1/pair/offers", "POST /v1/clients/revoke",
        )
        val clientName = Regex("[A-Za-z0-9._-]([A-Za-z0-9 ._-]{0,30}[A-Za-z0-9._-])?")

        /** The single 401 body of D15, the same for an absent, unknown or revoked credential on every route. */
        val UNAUTHENTICATED_RESPONSE = WireResponse(
            401,
            """{"version":1,"request_id":null,"status":"rejected","state":null,"code":"UNAUTHENTICATED"}""",
        )
    }
}

/** 43 base64url characters without padding: an offer secret or a client credential. */
internal val base64Token = Regex("[A-Za-z0-9_-]{43}")

internal val ClientPlatform.wireName: String get() = name.lowercase()
