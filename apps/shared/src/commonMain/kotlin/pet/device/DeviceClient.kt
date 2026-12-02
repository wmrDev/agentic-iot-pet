package pet.device

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pet.history.EventPage
import pet.history.SyncCursor
import pet.pairing.PairedDevice
import pet.protocol.AlertMode
import pet.protocol.Command
import pet.protocol.ControlAction
import pet.protocol.ControlRequest
import pet.protocol.DeviceState
import pet.protocol.ErrorCode
import pet.protocol.Expression
import pet.protocol.PanelAction
import pet.protocol.PanelCommand
import pet.protocol.ProtocolCodec
import pet.protocol.Reply
import pet.protocol.Request
import pet.protocol.RequestHeader
import pet.protocol.isValid
import pet.security.SecretStore
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

interface DeviceClient {
    /** Refreshes the snapshot and releases an unconfirmed request once it can no longer apply. */
    suspend fun state(): DeviceState
    suspend fun acquire(): Reply
    suspend fun renew(): Reply
    suspend fun release(): Reply
    suspend fun setExpression(expression: Expression, durationMs: Int): Reply
    suspend fun send(action: PanelAction): Reply = throw DeviceClientException(DeviceFailure.INVALID_COMMAND)
    suspend fun startStudy(durationMs: Int): Reply = send(PanelAction.StartStudy(durationMs))
    suspend fun pauseStudy(): Reply = send(PanelAction.PauseStudy)
    suspend fun resumeStudy(): Reply = send(PanelAction.ResumeStudy)
    suspend fun finishStudy(): Reply = send(PanelAction.FinishStudy)
    suspend fun setConfig(config: PanelAction.SetConfig): Reply = send(config)
    suspend fun setAlert(mode: AlertMode): Reply = send(PanelAction.SetAlert(mode))
    suspend fun revokeSelf()
    suspend fun syncAfter(cursor: SyncCursor?): EventPage = throw DeviceClientException(DeviceFailure.INVALID_COMMAND)
}

/** Keep one client per pairing. [store] must hold the pairing identity and credential from T02. */
expect fun createDeviceClient(device: PairedDevice, store: SecretStore): DeviceClient

enum class DeviceFailure {
    PAIRING_REQUIRED, TLS_IDENTITY, TRANSPORT, INVALID_RESPONSE, REJECTED, STORAGE,
    CONTROL_REQUIRED, INVALID_COMMAND, SEQUENCE_EXHAUSTED, UNCONFIRMED,
}

class DeviceClientException(
    val failure: DeviceFailure,
    val code: ErrorCode? = null,
    internal val requestMayHaveReachedServer: Boolean = false,
) :
    Exception(code?.let { "${failure.name}: ${it.name}" } ?: failure.name)

internal class DeviceResponse(val status: Int, val body: String)

@OptIn(ExperimentalUuidApi::class)
internal class ProtocolDeviceClient(
    private val clientId: String,
    private val reserveSequence: suspend (bootId: String) -> Int,
    private val exchange: suspend (path: String, body: String?) -> DeviceResponse,
) : DeviceClient {
    private sealed interface Operation {
        data class Control(val action: ControlAction) : Operation
        data class SetExpression(val expression: Expression, val durationMs: Int) : Operation
        data class Panel(val action: PanelAction) : Operation
        data object SelfRevoke : Operation
    }

    private class Pending(
        val operation: Operation,
        val header: RequestHeader,
        val request: Request?,
        val path: String,
        val body: String,
    ) {
        var sequenceConsumed = false
        var uncertainSend = false
    }

    private val mutex = Mutex()
    private var snapshot: DeviceState? = null
    private var bootId: String? = null
    private var sequenceRejected = false
    private var pending: Pending? = null

    override suspend fun state(): DeviceState = mutex.withLock { readState() }
    override suspend fun syncAfter(cursor: SyncCursor?): EventPage = mutex.withLock { pet.sync.syncAfter(cursor, exchange) }
    override suspend fun acquire(): Reply = checkNotNull(mutate(Operation.Control(ControlAction.ACQUIRE)))
    override suspend fun renew(): Reply = checkNotNull(mutate(Operation.Control(ControlAction.RENEW)))
    override suspend fun release(): Reply = checkNotNull(mutate(Operation.Control(ControlAction.RELEASE)))

    override suspend fun setExpression(expression: Expression, durationMs: Int): Reply =
        checkNotNull(mutate(Operation.SetExpression(expression, durationMs)))

    override suspend fun send(action: PanelAction): Reply = checkNotNull(mutate(Operation.Panel(action)))

    override suspend fun revokeSelf() {
        mutate(Operation.SelfRevoke)?.code?.let { throw DeviceClientException(DeviceFailure.REJECTED, it) }
    }

    private suspend fun readState(): DeviceState {
        val response = exchange("/v1/state", null)
        val current = response.state()
        if (bootId != current.bootId) {
            bootId = current.bootId
            sequenceRejected = false
            pending = null
        }
        pending?.let { attempt ->
            val epoch = attempt.request?.leaseEpoch
            val leaseEnded = epoch != null && (current.leaseEpoch != epoch || current.ownerClientId != clientId)
            // State can release the retry lock, but only the original ACK can confirm the effect.
            if (attempt.sequenceConsumed || leaseEnded) pending = null
        }
        snapshot = current
        return current
    }

    private suspend fun mutate(operation: Operation): Reply? = mutex.withLock {
        val previous = pending
        if (previous != null && previous.operation != operation) {
            throw DeviceClientException(DeviceFailure.UNCONFIRMED)
        }
        val attempt = previous ?: newRequest(operation).also { pending = it }
        var replayed = previous != null
        val response = try {
            exchange(attempt.path, attempt.body)
        } catch (e: DeviceClientException) {
            if (e.failure != DeviceFailure.TRANSPORT) {
                if (!replayed && e.failure in beforeSendFailures) pending = null
                throw e
            }
            attempt.uncertainSend = attempt.uncertainSend || e.requestMayHaveReachedServer
            replayed = true
            try {
                exchange(attempt.path, attempt.body)
            } catch (retry: DeviceClientException) {
                attempt.uncertainSend = attempt.uncertainSend || retry.requestMayHaveReachedServer
                if (operation == Operation.SelfRevoke && attempt.uncertainSend &&
                    retry.failure == DeviceFailure.TRANSPORT
                ) throw DeviceClientException(DeviceFailure.UNCONFIRMED)
                throw retry
            }
        }
        val reply = attempt.request?.let(response::reply) ?: response.revocationReply(attempt.header)
        if (operation == Operation.SelfRevoke && attempt.uncertainSend && reply.code == ErrorCode.UNAUTHENTICATED) {
            // The device removes the credential along with its replay cache.
            pending = null
            return@withLock null
        }
        if (reply.code == ErrorCode.STALE_SEQUENCE) sequenceRejected = true
        val definitiveRejection = reply.code in bodyRejections && reply.requestId == attempt.header.requestId
        if (replayed && reply.code != null && !definitiveRejection) {
            // A later rejection cannot establish whether the original request took effect, unless it is
            // a correlated rejection of the identical body: validation precedes any effect.
            if (reply.code in consumedSequenceRejections) attempt.sequenceConsumed = true
            throw DeviceClientException(DeviceFailure.UNCONFIRMED, reply.code)
        }
        pending = null
        // An idempotent replay can carry an older snapshot. Read /state again if current state is needed.
        snapshot = reply.state
        reply
    }

    private suspend fun newRequest(operation: Operation): Pending {
        if (operation is Operation.SetExpression && operation.durationMs !in 100..5000 ||
            operation is Operation.Panel && !operation.action.isValid()
        ) {
            throw DeviceClientException(DeviceFailure.INVALID_COMMAND)
        }
        val current = snapshot ?: readState()
        if (sequenceRejected) throw DeviceClientException(DeviceFailure.REJECTED, ErrorCode.STALE_SEQUENCE)
        if (operation == Operation.SelfRevoke) {
            val header = RequestHeader(Uuid.random().toString(), clientId, current.bootId, reserveSequence(current.bootId))
            return Pending(operation, header, null, "/v1/clients/revoke", header.encodeWith {
                put("target_client_id", clientId)
            })
        }
        val epoch = if (operation == Operation.Control(ControlAction.ACQUIRE)) null else
            current.leaseEpoch.takeIf { current.ownerClientId == clientId && it > 0 }
                ?: throw DeviceClientException(DeviceFailure.CONTROL_REQUIRED)
        val header = RequestHeader(Uuid.random().toString(), clientId, current.bootId, reserveSequence(current.bootId))
        val request = when (operation) {
            is Operation.Control -> ControlRequest(header, operation.action, epoch)
            is Operation.SetExpression -> Command(header, checkNotNull(epoch), operation.expression, operation.durationMs)
            is Operation.Panel -> PanelCommand(header, checkNotNull(epoch), operation.action)
            Operation.SelfRevoke -> error("Self revocation uses its own request")
        }
        if (!request.isValid()) throw DeviceClientException(DeviceFailure.INVALID_COMMAND)
        val path = when (request) {
            is Command, is PanelCommand -> "/v1/commands"
            is ControlRequest -> "/v1/control/${request.action.name.lowercase()}"
        }
        val body = if (request is ControlRequest) header.encodeWith {
            request.leaseEpoch?.let { put("lease_epoch", it) }
        } else ProtocolCodec.encodeCommand(request)
        return Pending(operation, header, request, path, body)
    }
}

private val beforeSendFailures = setOf(DeviceFailure.PAIRING_REQUIRED, DeviceFailure.STORAGE, DeviceFailure.TLS_IDENTITY)
private val bodyRejections = setOf(ErrorCode.INVALID_MESSAGE)
private val consumedSequenceRejections = setOf(
    ErrorCode.BUSY, ErrorCode.NOT_OWNER, ErrorCode.STALE_EPOCH, ErrorCode.LEASE_EXPIRED, ErrorCode.STALE_SEQUENCE,
    ErrorCode.WRONG_PHASE, ErrorCode.CONFIRMATION_BUSY,
)

private fun RequestHeader.encodeWith(fields: JsonObjectBuilder.() -> Unit): String = buildJsonObject {
    put("version", version)
    put("request_id", requestId)
    put("client_id", clientId)
    put("boot_id", bootId)
    put("sequence", sequence)
    fields()
}.toString()
