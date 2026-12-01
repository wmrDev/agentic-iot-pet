package pet.history

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import pet.protocol.ErrorCode
import pet.security.sha256
import pet.sync.ReplicaAck
import pet.sync.ReplicaBatch
import pet.sync.ReplicaFailure
import pet.sync.ReplicaScope

/** Internal D13 storage. A transport must establish the authorized scope and peer before use. */
internal class ReplicaStore(private val database: ReplicaDatabase) : AutoCloseable {
    private val dao = database.replica()

    suspend fun stage(scope: ReplicaScope, batch: ReplicaBatch) {
        val json = batch.encode()
        requireStream(scope, batch)
        write {
            val flow = dao.flow(scope.outbox) ?: ReplicaFlow(scope.outbox)
            if (batch.baseSequence != flow.cursor) throw ReplicaFailure(ErrorCode.STALE_SEQUENCE)
            if (flow.pendingJson != null && flow.pendingJson != json) throw ReplicaFailure(ErrorCode.ID_CONFLICT)
            dao.saveFlow(flow.copy(pendingJson = json))
        }
    }

    suspend fun pending(scope: ReplicaScope): ReplicaBatch? =
        dao.flow(scope.outbox)?.pendingJson?.let(ReplicaBatch::decode)

    suspend fun confirm(scope: ReplicaScope, verifiedWindows: String?, ack: ReplicaAck) {
        if (verifiedWindows != scope.windowsId) throw ReplicaFailure(ErrorCode.UNAUTHENTICATED)
        write {
            val flow = dao.flow(scope.outbox) ?: throw ReplicaFailure(ErrorCode.STALE_SEQUENCE)
            val pending = flow.pendingJson?.let(ReplicaBatch::decode) ?: throw ReplicaFailure(ErrorCode.STALE_SEQUENCE)
            if (ack != pending.ack()) throw ReplicaFailure(ErrorCode.INVALID_MESSAGE)
            dao.saveFlow(flow.copy(cursor = ack.confirmedSequence, pendingJson = null))
        }
    }

    suspend fun receive(scope: ReplicaScope, verifiedAndroid: String?, batch: ReplicaBatch): ReplicaAck {
        if (verifiedAndroid != scope.androidId) throw ReplicaFailure(ErrorCode.UNAUTHENTICATED)
        val stable = batch.copy(records = batch.records.toList())
        val json = stable.encode()
        requireStream(scope, stable)
        val key = scope.inbox
        return write {
            val flow = dao.flow(key) ?: ReplicaFlow(key)
            val fingerprint = json.digest()
            val previous = dao.fingerprint(key, true, stable.batchId)
            if (previous != null && previous != fingerprint) throw ReplicaFailure(ErrorCode.ID_CONFLICT)
            if (flow.lastBatchId == stable.batchId) {
                check(previous != null && flow.cursor == stable.lastSequence)
                return@write stable.ack()
            }
            if (previous != null || stable.baseSequence != flow.cursor) throw ReplicaFailure(ErrorCode.STALE_SEQUENCE)

            for (record in stable.records) {
                val recordHash = record.json().toString().digest()
                val known = dao.fingerprint(key, false, record.eventId)
                if (known != null) {
                    if (known != recordHash) throw ReplicaFailure(ErrorCode.ID_CONFLICT)
                    continue
                }
                val note = record.note
                val apply = try {
                    note.shouldReplace(dao.note(key, note.id)?.confirmed())
                } catch (_: IllegalArgumentException) {
                    throw ReplicaFailure(ErrorCode.ID_CONFLICT)
                }
                if (apply) dao.saveNote(ReplicaNote(key, note.id, note.revision, note.body))
                dao.insertReceipt(ReplicaReceipt(key, false, record.eventId, recordHash))
            }
            dao.insertReceipt(ReplicaReceipt(key, true, stable.batchId, fingerprint))
            dao.saveFlow(flow.copy(cursor = stable.lastSequence, lastBatchId = stable.batchId))
            stable.ack()
        }
    }

    suspend fun visibleNotes(scope: ReplicaScope): List<ConfirmedNote> = dao.visibleNotes(scope.inbox)

    override fun close() = database.close()

    private suspend fun <T> write(block: suspend () -> T): T =
        database.useWriterConnection { it.immediateTransaction { block() } }
}

private fun requireStream(scope: ReplicaScope, batch: ReplicaBatch) {
    if (batch.streamId != scope.streamId) throw ReplicaFailure(ErrorCode.INVALID_MESSAGE)
}

private fun ReplicaBatch.ack() = ReplicaAck(batchId, streamId, lastSequence)

private fun String.digest() = sha256(encodeToByteArray()).toHexString()
