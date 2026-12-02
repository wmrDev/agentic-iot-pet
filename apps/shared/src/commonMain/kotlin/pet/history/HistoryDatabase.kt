package pet.history

import androidx.room.ConstructedBy
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.Upsert
import androidx.sqlite.driver.bundled.BundledSQLiteDriver

data class SyncCursor(val bootId: String, val lastSequence: Long)

enum class EventKind { TOUCH, SOUND_REACTION, STUDY_CHANGED, CONFIRMATION, CONFIG_CHANGED, ALERT_CHANGED }

data class HistoryEvent(val sequence: Long, val uptimeMs: Long, val kind: EventKind, val value: Long)

data class EventPage(
    val events: List<HistoryEvent>,
    val nextCursor: SyncCursor,
    val gap: Boolean,
    val version: Int = 1,
)

@Entity(tableName = "event_gaps", primaryKeys = ["deviceId", "bootId", "firstMissing"])
data class EventGap(val deviceId: String, val bootId: String, val firstMissing: Long, val lastMissing: Long)

enum class StudyPhase { RUNNING, PAUSED, FINISHED, INTERRUPTED }

@Entity(tableName = "study_sessions", primaryKeys = ["deviceId", "bootId", "sessionId"])
data class StudySession(
    val deviceId: String,
    val bootId: String,
    val sessionId: Long,
    val phase: StudyPhase,
    val elapsedMs: Long,
    val targetMs: Long,
)

/** A center-confirmed revision. A null body is a durable tombstone. */
@Entity(tableName = "confirmed_notes")
data class ConfirmedNote(@PrimaryKey val id: String, val revision: Long, val body: String?)

@Entity(
    tableName = "sync_boots",
    primaryKeys = ["deviceId", "bootId"],
    indices = [Index(value = ["deviceId", "position"], unique = true)],
)
internal data class SyncBoot(val deviceId: String, val bootId: String, val position: Long, val lastSequence: Long) {
    fun cursor() = SyncCursor(bootId, lastSequence)
}

@Entity(tableName = "history_events", primaryKeys = ["deviceId", "bootId", "sequence"])
internal data class StoredEvent(val deviceId: String, val bootId: String, @Embedded val event: HistoryEvent)

@Database(
    entities = [SyncBoot::class, StoredEvent::class, EventGap::class, StudySession::class, ConfirmedNote::class],
    version = 1,
    exportSchema = true,
)
@ConstructedBy(HistoryDatabaseConstructor::class)
internal abstract class HistoryDatabase : RoomDatabase() {
    abstract fun history(): HistoryDao
}

@Suppress("KotlinNoActualForExpect")
internal expect object HistoryDatabaseConstructor : RoomDatabaseConstructor<HistoryDatabase> {
    override fun initialize(): HistoryDatabase
}

internal const val HISTORY_DATABASE_NAME = "pet-history.db"

internal fun RoomDatabase.Builder<HistoryDatabase>.buildHistoryDatabase(): HistoryDatabase =
    setDriver(BundledSQLiteDriver()).build()

@Dao
internal interface HistoryDao {
    @Query("SELECT * FROM sync_boots WHERE deviceId = :deviceId ORDER BY position DESC LIMIT 1")
    suspend fun activeBoot(deviceId: String): SyncBoot?

    @Query("SELECT bootId FROM sync_boots WHERE deviceId = :deviceId ORDER BY position")
    suspend fun bootIds(deviceId: String): List<String>

    @Query("SELECT EXISTS(SELECT 1 FROM sync_boots WHERE deviceId = :deviceId AND bootId = :bootId)")
    suspend fun hasBoot(deviceId: String, bootId: String): Boolean

    @Insert
    suspend fun insertBoot(boot: SyncBoot)

    @Query("UPDATE sync_boots SET lastSequence = :sequence WHERE deviceId = :deviceId AND bootId = :bootId")
    suspend fun advanceCursor(deviceId: String, bootId: String, sequence: Long)

    @Query(
        "SELECT sequence, uptimeMs, kind, value FROM history_events WHERE deviceId = :deviceId " +
            "AND bootId = :bootId AND sequence > :after AND sequence <= :through ORDER BY sequence",
    )
    suspend fun events(deviceId: String, bootId: String, after: Long, through: Long): List<HistoryEvent>

    @Query("SELECT sequence, uptimeMs, kind, value FROM history_events WHERE deviceId = :deviceId AND bootId = :bootId ORDER BY sequence DESC LIMIT 20")
    suspend fun recentEvents(deviceId: String, bootId: String): List<HistoryEvent>

    @Insert
    suspend fun insertEvents(events: List<StoredEvent>)

    @Query("SELECT * FROM event_gaps WHERE deviceId = :deviceId AND bootId = :bootId ORDER BY firstMissing")
    suspend fun gaps(deviceId: String, bootId: String): List<EventGap>

    @Query("SELECT * FROM event_gaps WHERE deviceId = :deviceId AND bootId = :bootId AND firstMissing = :first")
    suspend fun gap(deviceId: String, bootId: String, first: Long): EventGap?

    @Insert
    suspend fun insertGap(gap: EventGap)

    @Query("SELECT * FROM study_sessions WHERE deviceId = :deviceId AND bootId = :bootId ORDER BY sessionId")
    suspend fun sessions(deviceId: String, bootId: String): List<StudySession>

    @Query("SELECT * FROM study_sessions WHERE deviceId = :deviceId AND bootId = :bootId AND sessionId = :sessionId")
    suspend fun session(deviceId: String, bootId: String, sessionId: Long): StudySession?

    @Upsert
    suspend fun saveSession(session: StudySession)

    @Query("SELECT * FROM confirmed_notes WHERE body IS NOT NULL ORDER BY id")
    suspend fun visibleNotes(): List<ConfirmedNote>

    @Query("SELECT * FROM confirmed_notes WHERE id = :id")
    suspend fun note(id: String): ConfirmedNote?

    @Upsert
    suspend fun saveNote(note: ConfirmedNote)
}
