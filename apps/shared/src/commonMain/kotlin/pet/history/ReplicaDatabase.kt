package pet.history

import androidx.room.ConstructedBy
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.Upsert

@Entity(tableName = "replica_flows")
internal data class ReplicaFlow(
    @PrimaryKey val key: String,
    val cursor: Long = 0,
    val lastBatchId: String? = null,
    val pendingJson: String? = null,
)

@Entity(tableName = "replica_receipts", primaryKeys = ["scope", "batch", "id"])
internal data class ReplicaReceipt(val scope: String, val batch: Boolean, val id: String, val fingerprint: String)

@Entity(tableName = "replica_notes", primaryKeys = ["scope", "id"])
internal data class ReplicaNote(val scope: String, val id: String, val revision: Long, val body: String?) {
    fun confirmed() = ConfirmedNote(id, revision, body)
}

// Synthetic D13 storage is isolated from the existing product history schema.
@Database(entities = [ReplicaFlow::class, ReplicaReceipt::class, ReplicaNote::class], version = 1, exportSchema = false)
@ConstructedBy(ReplicaDatabaseConstructor::class)
internal abstract class ReplicaDatabase : RoomDatabase() {
    abstract fun replica(): ReplicaDao
}

@Suppress("KotlinNoActualForExpect")
internal expect object ReplicaDatabaseConstructor : RoomDatabaseConstructor<ReplicaDatabase> {
    override fun initialize(): ReplicaDatabase
}

@Dao
internal interface ReplicaDao {
    @Query("SELECT * FROM replica_flows WHERE `key` = :key")
    suspend fun flow(key: String): ReplicaFlow?

    @Upsert
    suspend fun saveFlow(flow: ReplicaFlow)

    @Query("SELECT fingerprint FROM replica_receipts WHERE scope = :scope AND batch = :batch AND id = :id")
    suspend fun fingerprint(scope: String, batch: Boolean, id: String): String?

    @Insert
    suspend fun insertReceipt(receipt: ReplicaReceipt)

    @Query("SELECT * FROM replica_notes WHERE scope = :scope AND id = :id")
    suspend fun note(scope: String, id: String): ReplicaNote?

    @Upsert
    suspend fun saveNote(note: ReplicaNote)

    @Query("SELECT id, revision, body FROM replica_notes WHERE scope = :scope AND body IS NOT NULL ORDER BY id")
    suspend fun visibleNotes(scope: String): List<ConfirmedNote>
}
