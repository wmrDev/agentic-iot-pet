package pet.history

import android.content.Context
import androidx.room.Room

fun openHistoryStore(context: Context): HistoryStore {
    val appContext = context.applicationContext
    val database = Room.databaseBuilder<HistoryDatabase>(
        context = appContext,
        name = appContext.getDatabasePath(HISTORY_DATABASE_NAME).absolutePath,
        factory = HistoryDatabaseConstructor::initialize,
    ).buildHistoryDatabase()
    return HistoryStore(database)
}
