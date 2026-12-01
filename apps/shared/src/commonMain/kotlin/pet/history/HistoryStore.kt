package pet.history

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import pet.protocol.canonicalUuid

private const val MAX_SEQUENCE = 4_294_967_295L
private const val MAX_REVISION = 9_007_199_254_740_991L
private const val PAGE_LIMIT = 32

/** Local persistence. Callers supply the device and boot identity from the authenticated connection. */
class HistoryStore internal constructor(private val database: HistoryDatabase) : AutoCloseable {
    private val dao = database.history()

    suspend fun cursor(deviceId: String): SyncCursor? = dao.activeBoot(deviceId)?.cursor()

    suspend fun bootIds(deviceId: String): List<String> = dao.bootIds(deviceId)

    suspend fun events(deviceId: String, bootId: String): List<HistoryEvent> =
        dao.events(deviceId, bootId, after = 0, through = MAX_SEQUENCE)

    suspend fun gaps(deviceId: String, bootId: String): List<EventGap> = dao.gaps(deviceId, bootId)

    suspend fun sessions(deviceId: String, bootId: String): List<StudySession> = dao.sessions(deviceId, bootId)

    suspend fun visibleNotes(): List<ConfirmedNote> = dao.visibleNotes()

    /** Call after authenticated state discovery or STALE_BOOT recovery, with the current durable cursor. */
    suspend fun startBoot(deviceId: String, previous: SyncCursor?, bootId: String) {
        require(canonicalUuid.matches(deviceId) && canonicalUuid.matches(bootId)) { "Invalid device or boot ID" }
        write {
            val current = dao.activeBoot(deviceId)
            require(current?.cursor() == previous) { "Boot transition used a stale cursor" }
            if (current?.bootId == bootId) return@write
            require(!dao.hasBoot(deviceId, bootId)) { "Cannot return to a previous boot" }
            dao.insertBoot(SyncBoot(deviceId, bootId, (current?.position ?: 0) + 1, lastSequence = 0))
        }
    }

    /** A response can advance only the cursor used to request it. Exact stored replays are no-ops. */
    suspend fun applyPage(deviceId: String, requested: SyncCursor, page: EventPage) {
        require(canonicalUuid.matches(deviceId) && canonicalUuid.matches(requested.bootId)) { "Invalid device or boot ID" }
        require(page.version == 1 && page.events.size <= PAGE_LIMIT) { "Invalid event page version or size" }
        val events = page.events.toList()
        val bootId = requested.bootId
        val after = requested.lastSequence
        val first = events.firstOrNull()?.sequence
        val through = page.nextCursor.lastSequence
        require(after in 0..MAX_SEQUENCE && through in after..MAX_SEQUENCE && page.nextCursor.bootId == bootId) {
            "Invalid event page cursor"
        }
        require(through == (events.lastOrNull()?.sequence ?: after)) { "Cursor does not match the page" }
        require(page.gap == (first != null && first > after + 1)) { "Invalid event gap" }
        if (first != null) {
            require(first > after && events.withIndex().all { (index, event) ->
                event.sequence == first + index && event.uptimeMs >= 0 && event.value in 0..MAX_SEQUENCE
            }) { "Invalid event order or value" }
        }
        val gap = if (page.gap && first != null) EventGap(deviceId, bootId, after + 1, first - 1) else null

        write {
            val current = dao.activeBoot(deviceId)
            require(current != null && current.bootId == bootId && after <= current.lastSequence) {
                "Event page used an inactive boot or a future cursor"
            }
            if (after < current.lastSequence) {
                require(through <= current.lastSequence &&
                    events == dao.events(deviceId, bootId, after, through) &&
                    (gap == null || gap == dao.gap(deviceId, bootId, gap.firstMissing))
                ) { "Event page conflicts with the confirmed history" }
                return@write
            }
            if (events.isEmpty()) return@write
            dao.insertEvents(events.map { StoredEvent(deviceId, bootId, it) })
            if (gap != null) dao.insertGap(gap)
            dao.advanceCursor(deviceId, bootId, through)
        }
    }

    /** Saves an authenticated study snapshot in boot uptime order, including the firmware's interruption marker. */
    suspend fun saveSession(session: StudySession) {
        val valid = if (session.phase == StudyPhase.INTERRUPTED) {
            // The reboot marker does not identify a prior session or provide any timing data.
            session.sessionId == 0L && session.elapsedMs == 0L && session.targetMs == 0L
        } else {
            session.sessionId in 1..MAX_SEQUENCE && session.targetMs in 60_000..7_200_000 &&
                session.elapsedMs in 0..session.targetMs
        }
        require(valid && canonicalUuid.matches(session.deviceId) && canonicalUuid.matches(session.bootId)) {
            "Invalid study session"
        }
        write {
            require(dao.activeBoot(session.deviceId)?.bootId == session.bootId) { "Study session used an inactive boot" }
            val existing = dao.session(session.deviceId, session.bootId, session.sessionId)
            if (existing == session) return@write
            require(existing == null || (
                existing.targetMs == session.targetMs && existing.elapsedMs <= session.elapsedMs &&
                    (existing.phase == StudyPhase.RUNNING || existing.phase == StudyPhase.PAUSED)
                )
            ) { "Study session conflicts with the confirmed snapshot" }
            dao.saveSession(session)
        }
    }

    /** Accepts an authorized revision only, after the caller has checked the center's authority. */
    suspend fun applyConfirmedNote(note: ConfirmedNote) {
        require(canonicalUuid.matches(note.id) && note.revision in 1..MAX_REVISION) { "Invalid note revision" }
        write {
            val existing = dao.note(note.id)
            if (existing != null) {
                if (note.revision < existing.revision || note == existing) return@write
                require(note.revision > existing.revision) { "Conflicting note revision" }
                require(existing.body != null || note.body == null) { "A deleted note ID cannot be reused" }
            }
            dao.saveNote(note)
        }
    }

    override fun close() = database.close()

    private suspend fun write(block: suspend () -> Unit) {
        database.useWriterConnection { it.immediateTransaction { block() } }
    }
}
