package pet.history

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import pet.protocol.canonicalUuid
import pet.sync.validatePage

private const val MAX_SEQUENCE = 4_294_967_295L
internal const val MAX_REVISION = 9_007_199_254_740_991L

/** Local persistence. Callers supply the device and boot identity from the authenticated connection. */
class HistoryStore internal constructor(private val database: HistoryDatabase) : AutoCloseable {
    private val dao = database.history()

    suspend fun cursor(deviceId: String): SyncCursor? = dao.activeBoot(deviceId)?.cursor()

    suspend fun bootIds(deviceId: String): List<String> = dao.bootIds(deviceId)

    suspend fun events(deviceId: String, bootId: String): List<HistoryEvent> =
        dao.events(deviceId, bootId, after = 0, through = MAX_SEQUENCE)

    internal suspend fun recentEvents(deviceId: String, bootId: String): List<HistoryEvent> =
        dao.recentEvents(deviceId, bootId)

    suspend fun gaps(deviceId: String, bootId: String): List<EventGap> = dao.gaps(deviceId, bootId)

    suspend fun sessions(deviceId: String, bootId: String): List<StudySession> = dao.sessions(deviceId, bootId)

    suspend fun visibleNotes(): List<ConfirmedNote> = dao.visibleNotes()

    /** Call after authenticated state discovery or STALE_BOOT recovery, with the current durable cursor. */
    suspend fun startBoot(deviceId: String, previous: SyncCursor?, bootId: String) {
        require(canonicalUuid.matches(deviceId) && canonicalUuid.matches(bootId)) { "Invalid device or boot ID" }
        write { startBootInTransaction(deviceId, previous, bootId) }
    }

    private suspend fun startBootInTransaction(deviceId: String, previous: SyncCursor?, bootId: String) {
        val current = dao.activeBoot(deviceId)
        require(current?.cursor() == previous) { "Boot transition used a stale cursor" }
        if (current?.bootId == bootId) return
        require(!dao.hasBoot(deviceId, bootId)) { "Cannot return to a previous boot" }
        dao.insertBoot(SyncBoot(deviceId, bootId, (current?.position ?: 0) + 1, lastSequence = 0))
    }

    internal suspend fun applyNewBootPage(deviceId: String, previous: SyncCursor?, initial: SyncCursor, page: EventPage) {
        require(initial.lastSequence == 0L && previous?.bootId != initial.bootId) { "Invalid boot transition" }
        applyPage(deviceId, initial, page) { startBootInTransaction(deviceId, previous, initial.bootId) }
    }

    /** A response can advance only the cursor used to request it. Exact stored replays are no-ops. */
    suspend fun applyPage(deviceId: String, requested: SyncCursor, page: EventPage) =
        applyPage(deviceId, requested, page, beforeApply = {})

    private suspend fun applyPage(
        deviceId: String, requested: SyncCursor, page: EventPage, beforeApply: suspend () -> Unit,
    ) {
        require(canonicalUuid.matches(deviceId)) { "Invalid device ID" }
        val events = page.events.toList()
        validatePage(requested, page.copy(events = events))
        val bootId = requested.bootId
        val after = requested.lastSequence
        val first = events.firstOrNull()?.sequence
        val through = page.nextCursor.lastSequence
        val gap = if (page.gap && first != null) EventGap(deviceId, bootId, after + 1, first - 1) else null

        write {
            beforeApply()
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
            if (note.shouldReplace(dao.note(note.id))) dao.saveNote(note)
        }
    }

    override fun close() = database.close()

    private suspend fun write(block: suspend () -> Unit) {
        database.useWriterConnection { it.immediateTransaction { block() } }
    }
}

internal fun ConfirmedNote.shouldReplace(existing: ConfirmedNote?): Boolean {
    if (existing == null) return true
    if (revision < existing.revision || this == existing) return false
    require(revision > existing.revision) { "Conflicting note revision" }
    require(existing.body != null || body == null) { "A deleted note ID cannot be reused" }
    return true
}
