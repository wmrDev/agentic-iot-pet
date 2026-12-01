package pet.history

import androidx.room.Room
import pet.security.WindowsSecretStore
import java.io.File
import java.nio.file.Files

fun openHistoryStore(directory: File = WindowsSecretStore.dataDirectory()): HistoryStore =
    HistoryStore(openHistoryDatabase(directory))

internal fun openHistoryDatabase(directory: File): HistoryDatabase {
    Files.createDirectories(directory.toPath())
    return Room.databaseBuilder<HistoryDatabase>(
        name = directory.resolve(HISTORY_DATABASE_NAME).absolutePath,
        factory = HistoryDatabaseConstructor::initialize,
    ).buildHistoryDatabase()
}
