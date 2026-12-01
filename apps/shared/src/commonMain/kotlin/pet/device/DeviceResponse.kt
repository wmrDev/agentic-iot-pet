package pet.device

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import pet.protocol.Command
import pet.protocol.ControlAction
import pet.protocol.ControlRequest
import pet.protocol.DeviceState
import pet.protocol.ErrorCode
import pet.protocol.Expression
import pet.protocol.PROTOCOL_VERSION
import pet.protocol.ProtocolException
import pet.protocol.Reply
import pet.protocol.Request
import pet.protocol.RequestHeader
import pet.protocol.canonicalUuid
import pet.protocol.integer
import pet.protocol.readStrictObject
import pet.protocol.string

internal const val MAX_DEVICE_REPLY_BYTES = 4096

private val stateFields =
    setOf("version", "boot_id", "expression", "owner_client_id", "lease_epoch", "lease_remaining_ms", "uptime_ms")
private val replyFields = setOf("version", "request_id", "status", "state", "code")
private val nonnegative = Regex("0|[1-9][0-9]*")
private val transportRejections = setOf(ErrorCode.INVALID_MESSAGE, ErrorCode.MESSAGE_TOO_LARGE, ErrorCode.UNSUPPORTED_MEDIA_TYPE)
private val commandRejections = transportRejections + setOf(
    ErrorCode.UNAUTHENTICATED, ErrorCode.CLIENT_MISMATCH, ErrorCode.NOT_OWNER,
    ErrorCode.STALE_BOOT, ErrorCode.STALE_EPOCH, ErrorCode.STALE_SEQUENCE,
    ErrorCode.BUSY, ErrorCode.ID_CONFLICT, ErrorCode.LEASE_EXPIRED,
)
private val revokeRejections = transportRejections + setOf(
    ErrorCode.UNAUTHENTICATED, ErrorCode.CLIENT_MISMATCH, ErrorCode.STALE_BOOT,
    ErrorCode.STALE_SEQUENCE, ErrorCode.ID_CONFLICT, ErrorCode.UNKNOWN_CLIENT, ErrorCode.STORAGE_FAILED,
)

internal fun DeviceResponse.state(): DeviceState = parse {
    if (status == 401) {
        val denial = readStrictObject(body, replyFields, MAX_DEVICE_REPLY_BYTES).rejected(status, null)
        throw DeviceClientException(DeviceFailure.REJECTED, denial.code)
    }
    if (status != 200) invalidResponse()
    readStrictObject(body, stateFields, MAX_DEVICE_REPLY_BYTES).deviceState()
}

internal fun DeviceResponse.reply(request: Request): Reply = parse {
    val response = readStrictObject(body, replyFields, MAX_DEVICE_REPLY_BYTES)
    if (status != 200) return@parse response.rejected(status, request.header.requestId)

    if (response.integer("version") != PROTOCOL_VERSION || response.string("status") != "applied" ||
        response.string("request_id") != request.header.requestId || response["code"] != JsonNull
    ) invalidResponse()

    val state = (response["state"] as? JsonObject)?.deviceState() ?: invalidResponse()
    val release = request is ControlRequest && request.action == ControlAction.RELEASE
    val expectedOwner = if (release) null else request.header.clientId
    if (state.bootId != request.header.bootId || state.ownerClientId != expectedOwner ||
        (request.leaseEpoch != null && state.leaseEpoch != request.leaseEpoch) ||
        (request is Command && state.expression != request.expression)
    ) invalidResponse()
    Reply(request.header.requestId, state, null)
}

internal fun DeviceResponse.revocationReply(header: RequestHeader): Reply = parse {
    val response = readStrictObject(body, replyFields, MAX_DEVICE_REPLY_BYTES)
    if (status != 200) return@parse response.rejected(status, header.requestId, revokeRejections)
    if (response.integer("version") != PROTOCOL_VERSION || response.string("status") != "applied" ||
        response.string("request_id") != header.requestId || response["code"] != JsonNull
    ) invalidResponse()
    val state = (response["state"] as? JsonObject)?.deviceState() ?: invalidResponse()
    if (state.bootId != header.bootId || state.ownerClientId == header.clientId) invalidResponse()
    Reply(header.requestId, state, null)
}

private fun JsonObject.rejected(
    httpStatus: Int,
    expectedId: String?,
    allowed: Set<ErrorCode> = commandRejections,
): Reply {
    val codeName = string("code")
    val code = allowed.firstOrNull { it.name == codeName && it.httpStatus == httpStatus }
        ?: invalidResponse()
    val id = if (this["request_id"] == JsonNull) null else string("request_id")
    if (integer("version") != PROTOCOL_VERSION || string("status") != "rejected" || this["state"] != JsonNull ||
        when {
            code == ErrorCode.UNAUTHENTICATED -> id != null
            id == null -> code !in transportRejections
            else -> id != expectedId
        }
    ) invalidResponse()
    return Reply(id, null, code)
}

private fun JsonObject.deviceState(): DeviceState {
    if (keys != stateFields || integer("version") != PROTOCOL_VERSION) invalidResponse()
    val bootId = string("boot_id").takeIf(canonicalUuid::matches) ?: invalidResponse()
    val expression = string("expression")
    val owner = if (this["owner_client_id"] == JsonNull) null else
        string("owner_client_id").takeIf(canonicalUuid::matches) ?: invalidResponse()
    val epoch = integer("lease_epoch")
    val remaining = integer("lease_remaining_ms").takeIf { it in 0..6000 } ?: invalidResponse()
    if ((owner == null) != (remaining == 0) || (owner != null && epoch == 0)) invalidResponse()
    val uptime = (this["uptime_ms"] as? JsonPrimitive)?.takeIf { !it.isString && nonnegative.matches(it.content) }
        ?.content?.toLongOrNull() ?: invalidResponse()
    val parsedExpression = Expression.entries.firstOrNull { it.wireName == expression } ?: invalidResponse()
    return DeviceState(bootId, parsedExpression, owner, epoch, remaining.toLong(), uptime)
}

private inline fun <T> parse(read: () -> T): T = try {
    read()
} catch (_: ProtocolException) {
    invalidResponse()
}

internal fun invalidResponse(): Nothing = throw DeviceClientException(DeviceFailure.INVALID_RESPONSE)
