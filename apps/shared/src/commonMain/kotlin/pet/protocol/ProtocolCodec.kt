package pet.protocol

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

object ProtocolCodec {
    private const val MAX_REQUEST_BYTES = 1024
    private val headerFields = setOf("version", "request_id", "client_id", "boot_id", "sequence")
    private val commandFields = headerFields + setOf("lease_epoch", "action", "params")
    private val leaseFields = headerFields + "lease_epoch"
    private val expressionFields = setOf("expression", "duration_ms")

    fun decodeCommand(json: String): Command = decodeMutation(json) as? Command ?: invalid()

    fun decodeMutation(json: String): Request = readRequest(json, commandFields) { body ->
        val header = body.header()
        val epoch = body.integer("lease_epoch")
        val params = body["params"] as? JsonObject ?: invalid()
        val request = when (val action = body.string("action")) {
            "expression.set" -> {
                if (params.keys != expressionFields) invalid()
                val expression = Expression.entries.firstOrNull { it.wireName == params.string("expression") }
                    ?: invalid()
                Command(header, epoch, expression, params.integer("duration_ms"))
            }
            else -> PanelCommand(header, epoch, decodePanelAction(action, params))
        }
        if (!request.isValid()) invalid()
        request
    }

    fun encodeCommand(request: Request): String = buildJsonObject {
        require(request.isValid())
        val header = request.header
        put("version", header.version)
        put("request_id", header.requestId)
        put("client_id", header.clientId)
        put("boot_id", header.bootId)
        put("sequence", header.sequence)
        put("lease_epoch", checkNotNull(request.leaseEpoch))
        when (request) {
            is Command -> {
                put("action", "expression.set")
                put("params", buildJsonObject {
                    put("expression", request.expression.wireName)
                    put("duration_ms", request.durationMs)
                })
            }
            is PanelCommand -> {
                put("action", request.action.wireName)
                put("params", request.action.params())
            }
            is ControlRequest -> error("Expected a command")
        }
    }.toString()

    fun decodeControl(action: ControlAction, json: String): ControlRequest {
        val acquire = action == ControlAction.ACQUIRE
        return readRequest(json, if (acquire) headerFields else leaseFields) { body ->
            val request = ControlRequest(body.header(), action, if (acquire) null else body.integer("lease_epoch"))
            if (!request.isValid()) invalid()
            request
        }
    }

    fun encodeState(state: DeviceState): String = stateJson(state).toString()

    fun decodeState(json: String): DeviceState = readJsonObject(json, MAX_REPLY_BYTES).deviceState()

    fun decodeReply(json: String): Reply = readJsonObject(json, MAX_REPLY_BYTES).deviceReply()

    fun encodeReply(reply: Reply, includeConfirmation: Boolean = reply.state?.study != null): String = buildJsonObject {
        put("version", PROTOCOL_VERSION)
        put("request_id", JsonPrimitive(reply.requestId))
        put("status", when {
            reply.code != null -> "rejected"
            reply.confirmation != null -> "pending_confirmation"
            else -> "applied"
        })
        put("state", reply.state?.let(::stateJson) ?: JsonNull)
        put("code", JsonPrimitive(reply.code?.name))
        if (includeConfirmation || reply.confirmation != null) {
            put("confirmation", reply.confirmation?.let { confirmationJson(it, includeState = false) } ?: JsonNull)
        }
    }.toString()

    private fun stateJson(state: DeviceState): JsonObject = buildJsonObject {
        put("version", PROTOCOL_VERSION)
        put("boot_id", state.bootId)
        put("expression", state.expression.wireName)
        put("owner_client_id", JsonPrimitive(state.ownerClientId))
        put("lease_epoch", state.leaseEpoch)
        put("lease_remaining_ms", state.leaseRemainingMs)
        put("uptime_ms", state.uptimeMs)
        state.study?.let { study ->
            put("study", buildJsonObject {
                put("session_id", study.sessionId)
                put("phase", study.phase.wireName)
                put("elapsed_ms", study.elapsedMs)
                put("target_ms", study.targetMs)
            })
            put("alert_mode", checkNotNull(state.alertMode).wireName)
            put("sound_threshold", checkNotNull(state.soundThreshold))
            put("confirmation", state.confirmation?.let { confirmationJson(it, includeState = true) } ?: JsonNull)
        }
        state.soundLevel?.let { put("sound_level", it) }
    }

    private inline fun <T> readRequest(json: String, fields: Set<String>, parse: (JsonObject) -> T): T {
        val body = readJsonObject(json, MAX_REQUEST_BYTES)
        try {
            if (body.keys != fields) invalid()
            return parse(body)
        } catch (error: ProtocolException) {
            // The ID can be echoed only after a bounded, unambiguous JSON read.
            val requestId = (body["request_id"] as? JsonPrimitive)?.takeIf { it.isString }
                ?.content?.takeIf(canonicalUuid::matches)
            throw ProtocolException(error.code, requestId)
        }
    }

    private fun JsonObject.header() = RequestHeader(
        requestId = string("request_id"),
        clientId = string("client_id"),
        bootId = string("boot_id"),
        sequence = integer("sequence"),
        version = integer("version"),
    )
}

private val integerToken = Regex("0|[1-9][0-9]*")
private val keyTokens = Regex(""""(?:[^"\\]|\\.)*"|[{}:]""")

/**
 * Strict parsing shared by the v1 contract and contracts/EMPAREJAMIENTO.md: size limit in UTF-8 bytes, a JSON object
 * with exactly [fields] and no repeated key. Throws [ProtocolException].
 */
internal fun readStrictObject(json: String, fields: Set<String>, maxBytes: Int): JsonObject =
    readJsonObject(json, maxBytes).takeIf { it.keys == fields } ?: invalid()

internal fun readJsonObject(json: String, maxBytes: Int): JsonObject {
    if (json.length > maxBytes || json.encodeToByteArray().size > maxBytes) {
        throw ProtocolException(ErrorCode.MESSAGE_TOO_LARGE)
    }
    try {
        val body = Json.parseToJsonElement(json) as? JsonObject ?: invalid()
        rejectDuplicateKeys(json)
        return body
    } catch (_: SerializationException) {
        invalid()
    }
}

private fun rejectDuplicateKeys(json: String) {
    // JsonObject retains only the last value for a repeated key.
    val scopes = ArrayDeque<MutableSet<String>>()
    var previous = ""
    for (token in keyTokens.findAll(json).map { it.value }) {
        when (token) {
            "{" -> scopes.addLast(mutableSetOf())
            "}" -> scopes.removeLastOrNull() ?: invalid()
            ":" -> {
                if (!previous.startsWith('"')) invalid()
                val key = Json.decodeFromString<String>(previous)
                if (scopes.lastOrNull()?.add(key) != true) invalid()
            }
        }
        previous = token
    }
}

/** A JSON string value; anything else is `INVALID_MESSAGE`. */
internal fun JsonObject.string(key: String): String =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: invalid()

/** A non-negative JSON integer in canonical form (no sign, fraction or leading zero) that fits in an Int. */
internal fun JsonObject.integer(key: String): Int =
    (this[key] as? JsonPrimitive)?.takeIf { !it.isString && integerToken.matches(it.content) }
        ?.content?.toIntOrNull() ?: invalid()

internal fun invalid(): Nothing = throw ProtocolException(ErrorCode.INVALID_MESSAGE)
