package pet.device

import pet.protocol.Command
import pet.protocol.ControlAction
import pet.protocol.ControlRequest
import pet.protocol.DeviceState
import pet.protocol.ErrorCode
import pet.protocol.MAX_REPLY_BYTES
import pet.protocol.PanelAction
import pet.protocol.PanelCommand
import pet.protocol.ProtocolCodec
import pet.protocol.ProtocolException
import pet.protocol.Reply
import pet.protocol.Request
import pet.protocol.RequestHeader
import pet.protocol.StudyPhase

internal const val MAX_DEVICE_REPLY_BYTES = MAX_REPLY_BYTES

private val transportRejections = setOf(ErrorCode.INVALID_MESSAGE, ErrorCode.MESSAGE_TOO_LARGE, ErrorCode.UNSUPPORTED_MEDIA_TYPE)
private val commandRejections = transportRejections + setOf(
    ErrorCode.UNAUTHENTICATED, ErrorCode.CLIENT_MISMATCH, ErrorCode.NOT_OWNER,
    ErrorCode.STALE_BOOT, ErrorCode.STALE_EPOCH, ErrorCode.STALE_SEQUENCE,
    ErrorCode.BUSY, ErrorCode.ID_CONFLICT, ErrorCode.LEASE_EXPIRED, ErrorCode.STORAGE_FAILED,
)
private val panelRejections = commandRejections + setOf(ErrorCode.WRONG_PHASE, ErrorCode.CONFIRMATION_BUSY)
private val revokeRejections = transportRejections + setOf(
    ErrorCode.UNAUTHENTICATED, ErrorCode.CLIENT_MISMATCH, ErrorCode.STALE_BOOT,
    ErrorCode.STALE_SEQUENCE, ErrorCode.ID_CONFLICT, ErrorCode.UNKNOWN_CLIENT, ErrorCode.STORAGE_FAILED,
)

internal fun DeviceResponse.state(): DeviceState = parse {
    if (status == 401) {
        val denial = ProtocolCodec.decodeReply(body).rejected(status, null, commandRejections)
        throw DeviceClientException(DeviceFailure.REJECTED, denial.code)
    }
    if (status != 200) invalidResponse()
    ProtocolCodec.decodeState(body)
}

internal fun DeviceResponse.reply(request: Request): Reply = parse {
    val reply = ProtocolCodec.decodeReply(body)
    if (status != 200 && status != 202) return@parse reply.rejected(
        status, request.header.requestId, if (request is PanelCommand) panelRejections else commandRejections,
    )
    val state = reply.state ?: invalidResponse()
    val release = request is ControlRequest && request.action == ControlAction.RELEASE
    val expectedOwner = if (release) null else request.header.clientId
    val pending = reply.confirmation != null
    if (reply.requestId != request.header.requestId || pending != (status == 202) ||
        pending != (request is PanelCommand && request.action.requiresTouch) ||
        state.bootId != request.header.bootId || state.ownerClientId != expectedOwner ||
        (request.leaseEpoch != null && state.leaseEpoch != request.leaseEpoch) ||
        (request is Command && state.expression != request.expression)
    ) invalidResponse()

    if (request is PanelCommand) {
        val study = state.study ?: invalidResponse()
        val matches = when (val action = request.action) {
            is PanelAction.StartStudy -> study.phase == StudyPhase.RUNNING && study.targetMs == action.durationMs.toLong()
            PanelAction.PauseStudy -> study.phase == StudyPhase.PAUSED
            PanelAction.ResumeStudy -> study.phase == StudyPhase.RUNNING
            PanelAction.FinishStudy -> study.phase == StudyPhase.FINISHED
            else -> true
        }
        if (!matches) invalidResponse()
    }
    reply
}

internal fun DeviceResponse.revocationReply(header: RequestHeader): Reply = parse {
    val reply = ProtocolCodec.decodeReply(body)
    if (status != 200) return@parse reply.rejected(status, header.requestId, revokeRejections)
    val state = reply.state ?: invalidResponse()
    if (reply.requestId != header.requestId || reply.confirmation != null ||
        state.bootId != header.bootId || state.ownerClientId == header.clientId
    ) invalidResponse()
    reply
}

private fun Reply.rejected(httpStatus: Int, expectedId: String?, allowed: Set<ErrorCode>): Reply {
    val code = code?.takeIf { it in allowed && it.httpStatus == httpStatus } ?: invalidResponse()
    val idMatches = when {
        code == ErrorCode.UNAUTHENTICATED -> requestId == null
        requestId == null -> code in transportRejections
        else -> requestId == expectedId
    }
    if (!idMatches) invalidResponse()
    return this
}

private inline fun <T> parse(read: () -> T): T = try {
    read()
} catch (_: ProtocolException) {
    invalidResponse()
}

internal fun invalidResponse(): Nothing = throw DeviceClientException(DeviceFailure.INVALID_RESPONSE)
