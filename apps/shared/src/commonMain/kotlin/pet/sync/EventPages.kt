package pet.sync

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pet.device.DeviceClientException
import pet.device.DeviceFailure
import pet.device.DeviceResponse
import pet.device.MAX_DEVICE_REPLY_BYTES
import pet.device.invalidResponse
import pet.history.EventKind
import pet.history.EventPage
import pet.history.HistoryEvent
import pet.history.SyncCursor
import pet.protocol.ErrorCode
import pet.protocol.ProtocolException
import pet.protocol.canonicalUuid
import pet.protocol.integer
import pet.protocol.readStrictObject
import pet.protocol.string

internal const val MAX_EVENT_SEQUENCE = 4_294_967_295L
internal const val EVENT_PAGE_LIMIT = 32
internal val unsignedDecimal = Regex("0|[1-9][0-9]*")
private val terms = EventKind.entries.associateBy { it.name.lowercase() }

internal fun JsonObject.unsignedLong(field: String): Long =
    (this[field] as? JsonPrimitive)?.takeIf { !it.isString && unsignedDecimal.matches(it.content) }
        ?.content?.toLongOrNull() ?: throw ProtocolException(ErrorCode.INVALID_MESSAGE)

internal fun SyncCursor.isValid() = canonicalUuid.matches(bootId) && lastSequence in 0..MAX_EVENT_SEQUENCE

internal fun validatePage(requested: SyncCursor, page: EventPage) {
    require(requested.isValid() && page.nextCursor.isValid() && page.nextCursor.bootId == requested.bootId) {
        "Invalid event page cursor"
    }
    val events = page.events
    require(page.version == 1 && events.size <= EVENT_PAGE_LIMIT) { "Invalid event page version or size" }
    val after = requested.lastSequence
    val first = events.firstOrNull()?.sequence
    require(page.nextCursor.lastSequence == (events.lastOrNull()?.sequence ?: after)) {
        "Cursor does not match the page"
    }
    require(page.gap == (first != null && first > after + 1)) { "Invalid event gap" }
    if (first != null) {
        require(first > after && events.withIndex().all { (index, event) ->
            event.sequence == first + index && event.uptimeMs >= 0 && event.value in 0..MAX_EVENT_SEQUENCE
        }) { "Invalid event order or value" }
    }
}

/** JSON page shared with the simulated device. */
object EventPageCodec {
    fun encode(page: EventPage): String = buildJsonObject {
        put("version", page.version)
        put("events", buildJsonArray {
            for (event in page.events) add(buildJsonObject {
                put("sequence", event.sequence)
                put("uptime_ms", event.uptimeMs)
                put("kind", event.kind.name.lowercase())
                put("value", event.value)
            })
        })
        put("next_cursor", buildJsonObject {
            put("boot_id", page.nextCursor.bootId)
            put("last_sequence", page.nextCursor.lastSequence)
        })
        put("gap", page.gap)
    }.toString()
}

internal suspend fun syncAfter(cursor: SyncCursor?, exchange: suspend (String, String?) -> DeviceResponse): EventPage {
    if (cursor != null && !cursor.isValid()) throw DeviceClientException(DeviceFailure.INVALID_COMMAND)
    val path = "/v1/events" + (cursor?.let { "?boot_id=${it.bootId}&last_sequence=${it.lastSequence}" } ?: "")
    val response = exchange(path, null)
    try {
        if (response.status != 200) {
            val code = when (response.status) {
                400 -> ErrorCode.INVALID_MESSAGE
                401 -> ErrorCode.UNAUTHENTICATED
                409 -> ErrorCode.STALE_BOOT
                else -> invalidResponse()
            }
            val fields = setOf("version", "request_id", "status", "state", "code")
            val rejection = readStrictObject(response.body, fields, MAX_DEVICE_REPLY_BYTES)
            if (rejection.integer("version") != 1 || rejection["request_id"] != JsonNull ||
                rejection["state"] != JsonNull || rejection.string("status") != "rejected" ||
                rejection.string("code") != code.name
            ) invalidResponse()
            throw DeviceClientException(DeviceFailure.REJECTED, code)
        }
        val json = readStrictObject(response.body, setOf("version", "events", "next_cursor", "gap"), MAX_DEVICE_REPLY_BYTES)
        val rows = (json["events"] as? JsonArray)?.takeIf { it.size <= EVENT_PAGE_LIMIT } ?: invalidResponse()
        val events = rows.map { row ->
            val event = (row as? JsonObject)?.takeIf {
                it.keys == setOf("sequence", "uptime_ms", "kind", "value")
            } ?: invalidResponse()
            HistoryEvent(
                event.unsignedLong("sequence"), event.unsignedLong("uptime_ms"),
                terms[event.string("kind")] ?: invalidResponse(), event.unsignedLong("value"),
            )
        }
        val next = (json["next_cursor"] as? JsonObject)?.takeIf { it.keys == setOf("boot_id", "last_sequence") }
            ?: invalidResponse()
        val nextCursor = SyncCursor(next.string("boot_id"), next.unsignedLong("last_sequence"))
        val gap = when (json["gap"]) {
            JsonPrimitive(true) -> true
            JsonPrimitive(false) -> false
            else -> invalidResponse()
        }
        return EventPage(events, nextCursor, gap, json.integer("version")).also {
            validatePage(cursor ?: SyncCursor(nextCursor.bootId, 0), it)
        }
    } catch (_: ProtocolException) {
        invalidResponse()
    } catch (_: IllegalArgumentException) {
        invalidResponse()
    }
}
