package pet.sync

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pet.history.ConfirmedNote
import pet.history.MAX_REVISION
import pet.protocol.ErrorCode
import pet.protocol.ProtocolException
import pet.protocol.canonicalUuid
import pet.protocol.integer
import pet.protocol.readStrictObject
import pet.protocol.string

/** Only the synthetic note schema is supported while D13 enrollment and schemas remain open. */
internal const val MAX_SYNTHETIC_BATCH_BYTES = 4096

internal data class ReplicaScope(val androidId: String, val windowsId: String, val streamId: String) {
    init {
        require(listOf(androidId, windowsId, streamId).all(canonicalUuid::matches) && androidId != windowsId)
    }

    private val key = "$androidId/$windowsId/$streamId"
    val inbox get() = "$key/in"
    val outbox get() = "$key/out"
}

internal data class ReplicaRecord(val eventId: String, val note: ConfirmedNote) {
    fun json() = buildJsonObject {
        put("event_id", eventId)
        put("entity_type", "note")
        put("entity_id", note.id)
        put("revision", note.revision)
        val body = note.body
        put("operation", if (body == null) "delete" else "upsert")
        if (body != null) put("value", buildJsonObject { put("text", body) })
    }
}

internal data class ReplicaBatch(
    val batchId: String,
    val streamId: String,
    val baseSequence: Long,
    val records: List<ReplicaRecord>,
) {
    val lastSequence get() = baseSequence + records.size

    fun encode(): String {
        if (!canonicalUuid.matches(batchId) || !canonicalUuid.matches(streamId) || records.size !in 1..32 ||
            baseSequence !in 0..(MAX_REVISION - records.size) || records.any {
                !canonicalUuid.matches(it.eventId) || !canonicalUuid.matches(it.note.id) ||
                    it.note.revision !in 1..MAX_REVISION
            }
        ) throw ReplicaFailure(ErrorCode.INVALID_MESSAGE)
        return buildJsonObject {
            put("version", 1)
            put("batch_id", batchId)
            put("stream_id", streamId)
            put("base_sequence", baseSequence)
            put("records", buildJsonArray { records.forEach { add(it.json()) } })
        }.toString().also {
            if (it.encodeToByteArray().size > MAX_SYNTHETIC_BATCH_BYTES) {
                throw ReplicaFailure(ErrorCode.MESSAGE_TOO_LARGE)
            }
        }
    }

    companion object {
        fun decode(json: String): ReplicaBatch = parseReplica {
            val fields = setOf("version", "batch_id", "stream_id", "base_sequence", "records")
            val body = readStrictObject(json, fields, MAX_SYNTHETIC_BATCH_BYTES)
            if (body.integer("version") != 1) invalid()
            val records = (body["records"] as? JsonArray)?.takeIf { it.size in 1..32 } ?: invalid()
            ReplicaBatch(
                body.string("batch_id"), body.string("stream_id"), body.unsignedLong("base_sequence"),
                records.map { (it as? JsonObject)?.record() ?: invalid() },
            ).also { it.encode() }
        }

        private fun JsonObject.record(): ReplicaRecord {
            val operation = string("operation")
            val fields = setOf("event_id", "entity_type", "entity_id", "revision", "operation")
            if (string("entity_type") != "note") invalid()
            val text = when (operation) {
                "delete" -> {
                    if (keys != fields) invalid()
                    null
                }
                "upsert" -> {
                    if (keys != fields + "value") invalid()
                    val value = (this["value"] as? JsonObject)?.takeIf { it.keys == setOf("text") } ?: invalid()
                    value.string("text")
                }
                else -> invalid()
            }
            return ReplicaRecord(string("event_id"), ConfirmedNote(string("entity_id"), unsignedLong("revision"), text))
        }
    }
}

internal data class ReplicaAck(val batchId: String, val streamId: String, val confirmedSequence: Long) {
    fun encode(): String = buildJsonObject {
        put("version", 1)
        put("batch_id", batchId)
        put("stream_id", streamId)
        put("confirmed_sequence", confirmedSequence)
    }.toString()

    companion object {
        fun decode(json: String): ReplicaAck = parseReplica {
            val fields = setOf("version", "batch_id", "stream_id", "confirmed_sequence")
            val body = readStrictObject(json, fields, MAX_SYNTHETIC_BATCH_BYTES)
            val batchId = body.string("batch_id")
            val streamId = body.string("stream_id")
            val cursor = body.unsignedLong("confirmed_sequence")
            if (body.integer("version") != 1 || !canonicalUuid.matches(batchId) || !canonicalUuid.matches(streamId) ||
                cursor !in 1..MAX_REVISION
            ) invalid()
            ReplicaAck(batchId, streamId, cursor)
        }
    }
}

internal class ReplicaFailure(val code: ErrorCode) : Exception(code.name)

private inline fun <T> parseReplica(parse: () -> T): T = try {
    parse()
} catch (failure: ProtocolException) {
    throw ReplicaFailure(failure.code)
}

private fun invalid(): Nothing = throw ReplicaFailure(ErrorCode.INVALID_MESSAGE)
