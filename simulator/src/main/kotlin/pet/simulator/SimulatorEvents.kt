package pet.simulator

import pet.history.EventKind
import pet.history.EventPage
import pet.history.HistoryEvent
import pet.history.SyncCursor
import pet.protocol.ErrorCode
import pet.protocol.ProtocolException

internal class SimulatorEvents {
    private val ring = ArrayDeque<HistoryEvent>(64)
    private var sequence = 0L

    @Synchronized
    fun record(uptimeMs: Long, kind: EventKind, value: Long) {
        require(value in 0..MAX_SEQUENCE)
        if (sequence == MAX_SEQUENCE) return
        if (ring.size == 64) ring.removeFirst()
        ring.addLast(HistoryEvent(++sequence, uptimeMs, kind, value))
    }

    @Synchronized
    fun read(bootId: String, query: String?): EventPage {
        val requested = query?.let(::parse)
        if (requested != null && requested.bootId != bootId) throw ProtocolException(ErrorCode.STALE_BOOT)
        val after = requested?.lastSequence ?: 0
        if (after > sequence) invalid()
        val page = ring.asSequence().dropWhile { it.sequence <= after }.take(32).toList()
        return EventPage(
            page,
            SyncCursor(bootId, page.lastOrNull()?.sequence ?: after),
            gap = page.firstOrNull()?.let { it.sequence > after + 1 } ?: false,
        )
    }

    private fun parse(query: String): SyncCursor {
        val fields = query.split('&', limit = 3)
        if (fields.size != 2) invalid()
        val boot = fields.singleOrNull { it.startsWith("boot_id=") }?.substringAfter('=')
            ?.takeIf(uuid::matches) ?: invalid()
        val after = fields.singleOrNull { it.startsWith("last_sequence=") }?.substringAfter('=')
            ?.takeIf(decimal::matches)?.toLongOrNull()?.takeIf { it in 0..MAX_SEQUENCE } ?: invalid()
        return SyncCursor(boot, after)
    }

    private fun invalid(): Nothing = throw ProtocolException(ErrorCode.INVALID_MESSAGE)

    private companion object {
        const val MAX_SEQUENCE = 4_294_967_295L
        val uuid = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
        val decimal = Regex("0|[1-9][0-9]{0,9}")
    }
}
