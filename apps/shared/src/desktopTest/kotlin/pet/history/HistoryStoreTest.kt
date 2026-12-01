package pet.history

import androidx.room.useWriterConnection
import androidx.sqlite.SQLiteException
import kotlinx.coroutines.test.runTest
import pet.auth.CredentialStore
import pet.auth.LocalLogin
import pet.auth.LoginResult
import pet.auth.RegisterResult
import pet.auth.StoredCredential
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class HistoryStoreTest {
    @Test
    fun replayedPageDoesNotDuplicate() = runTest {
        withDirectory { directory ->
            val first = page(1, 2)
            openHistoryStore(directory).use { store ->
                store.startBoot(device, null, boot)
                store.applyPage(device, initial, first)
                store.applyPage(device, first.nextCursor, page(3, 3))
            }
            openHistoryStore(directory).use { store ->
                store.applyPage(device, initial, first)
                assertEquals((1L..3L).toList(), store.events(device, boot).map { it.sequence })
                assertEquals(SyncCursor(boot, 3), store.cursor(device))
                assertNull(store.cursor(otherDevice))
                assertEquals(emptyList(), store.events(otherDevice, boot))
                val conflict = first.copy(events = first.events.map { it.copy(uptimeMs = it.uptimeMs + 1) })
                assertFailsWith<IllegalArgumentException> { store.applyPage(device, initial, conflict) }
                assertEquals(first.events, store.events(device, boot).take(2))
            }
        }
    }

    @Test
    fun deletedNoteDoesNotResurrect() = runTest {
        withDirectory { directory ->
            val note = ConfirmedNote(noteId, revision = 1, body = "Synthetic note")
            val tombstone = note.copy(revision = 2, body = null)
            openHistoryStore(directory).use { store ->
                store.applyConfirmedNote(note)
                assertEquals(listOf(note), store.visibleNotes())
                store.applyConfirmedNote(tombstone)
            }
            openHistoryStore(directory).use { store ->
                store.applyConfirmedNote(note)
                store.applyConfirmedNote(tombstone)
                assertFailsWith<IllegalArgumentException> {
                    store.applyConfirmedNote(note.copy(revision = 3))
                }
                assertEquals(emptyList(), store.visibleNotes())
            }
        }
    }

    @Test
    fun bufferGapIsVisible() = runTest {
        withDirectory { directory ->
            openHistoryStore(directory).use { store ->
                store.startBoot(device, null, boot)
                store.applyPage(device, initial, page(4, 5, gap = true))
            }
            openHistoryStore(directory).use { store ->
                store.applyPage(device, initial, page(4, 5, gap = true))
                assertEquals(listOf(EventGap(device, boot, 1, 3)), store.gaps(device, boot))
                assertEquals(listOf(4L, 5L), store.events(device, boot).map { it.sequence })
                assertEquals(SyncCursor(boot, 5), store.cursor(device))
            }
        }
    }

    @Test
    fun newBootDoesNotReuseCursor() = runTest {
        withDirectory { directory ->
            val next = SyncCursor(newBoot, 0)
            openHistoryStore(directory).use { store ->
                store.startBoot(device, null, boot)
                store.applyPage(device, initial, page(1, 2))
                val previous = SyncCursor(boot, 2)
                assertFailsWith<IllegalArgumentException> {
                    store.applyPage(device, previous, page(1, 1, bootId = newBoot))
                }
                assertEquals(previous, store.cursor(device))
                store.startBoot(device, previous, newBoot)
                assertEquals(next, store.cursor(device))
                assertFailsWith<IllegalArgumentException> { store.startBoot(device, next, boot) }
                assertFailsWith<IllegalArgumentException> { store.applyPage(device, initial, page(1, 2)) }
                store.applyPage(device, next, page(1, 1, bootId = newBoot))
            }
            openHistoryStore(directory).use { store ->
                assertEquals(listOf(boot, newBoot), store.bootIds(device))
                assertEquals(listOf(1L, 2L), store.events(device, boot).map { it.sequence })
                assertEquals(listOf(1L), store.events(device, newBoot).map { it.sequence })
                assertEquals(SyncCursor(newBoot, 1), store.cursor(device))
            }
        }
    }

    @Test
    fun wrongPasswordIsRejected() = runTest {
        val credentials = object : CredentialStore {
            private var record: StoredCredential? = null
            override fun read() = record
            override fun write(credential: StoredCredential) {
                record = credential
            }
        }
        val login = LocalLogin(credentials, { 0 }, iterations = 1_000)
        assertEquals(RegisterResult.Success, login.register("test-user", CharArray(8) { 'a' }))
        login.logout()
        val session = StudySession(device, boot, 1, StudyPhase.FINISHED, 60_000, 60_000)
        withDirectory { directory ->
            openHistoryStore(directory).use { store ->
                store.startBoot(device, null, boot)
                store.saveSession(session)
            }
            openHistoryStore(directory).use { store ->
                val reopenedLogin = LocalLogin(credentials, { 0 }, iterations = 1_000)
                assertEquals(LoginResult.InvalidCredentials, reopenedLogin.login("test-user", CharArray(8) { 'b' }))
                assertFalse(reopenedLogin.canControlDevice())
                assertEquals(listOf(session), store.sessions(device, boot))
            }
        }
    }

    @Test
    fun recoveredInterruptionDoesNotRewritePreviousSession() = runTest {
        withDirectory { directory ->
            val previous = StudySession(device, boot, 1, StudyPhase.RUNNING, 2_000, 60_000)
            val interruption = StudySession(device, newBoot, 0, StudyPhase.INTERRUPTED, 0, 0)
            openHistoryStore(directory).use { store ->
                store.startBoot(device, null, boot)
                store.saveSession(previous)
                store.startBoot(device, initial, newBoot)
                assertFailsWith<IllegalArgumentException> { store.saveSession(interruption.copy(elapsedMs = 1)) }
                assertFailsWith<IllegalArgumentException> { store.saveSession(interruption.copy(phase = StudyPhase.RUNNING)) }
                store.saveSession(interruption)
            }
            openHistoryStore(directory).use { store ->
                assertEquals(listOf(previous), store.sessions(device, boot))
                assertEquals(listOf(interruption), store.sessions(device, newBoot))
            }
        }
    }

    @Test
    fun invalidPageDoesNotChangeHistory() = runTest {
        withDirectory { directory ->
            openHistoryStore(directory).use { store ->
                store.startBoot(device, null, boot)
                val valid = page(1, 2)
                val invalidPages = listOf(
                    valid.copy(version = 2),
                    page(1, 33),
                    valid.copy(events = valid.events.reversed()),
                    valid.copy(events = listOf(event(1), event(3)), nextCursor = SyncCursor(boot, 3)),
                    valid.copy(nextCursor = SyncCursor(boot, 3)),
                    page(3, 3),
                    valid.copy(gap = true),
                    EventPage(emptyList(), initial, gap = true),
                    valid.copy(events = listOf(event(1).copy(uptimeMs = -1), event(2))),
                )
                for (invalid in invalidPages) {
                    assertFailsWith<IllegalArgumentException> { store.applyPage(device, initial, invalid) }
                    assertEquals(initial, store.cursor(device))
                    assertEquals(emptyList(), store.events(device, boot))
                    assertEquals(emptyList(), store.gaps(device, boot))
                }
                store.applyPage(device, initial, page(1, 32))
                val fullPageCursor = SyncCursor(boot, 32)
                store.applyPage(device, fullPageCursor, EventPage(emptyList(), fullPageCursor, gap = false))
                assertEquals(fullPageCursor, store.cursor(device))
                store.applyPage(device, fullPageCursor, page(33, 33))
                assertEquals(33, store.events(device, boot).size)
            }
        }
    }

    @Test
    fun failedCursorWriteRollsBackEventsAndGap() = runTest {
        withDirectory { directory ->
            val database = openHistoryDatabase(directory)
            HistoryStore(database).use { store ->
                store.startBoot(device, null, boot)
                database.useWriterConnection { connection ->
                    connection.usePrepared(
                        "CREATE TRIGGER fail_cursor BEFORE UPDATE ON sync_boots " +
                            "BEGIN SELECT RAISE(ABORT, 'test write failure'); END",
                    ) { it.step() }
                }
                assertFailsWith<SQLiteException> { store.applyPage(device, initial, page(4, 5, gap = true)) }
                assertEquals(initial, store.cursor(device))
                assertEquals(emptyList(), store.events(device, boot))
                assertEquals(emptyList(), store.gaps(device, boot))
                database.useWriterConnection { connection ->
                    connection.usePrepared("DROP TRIGGER fail_cursor") { it.step() }
                }
                store.applyPage(device, initial, page(4, 5, gap = true))
                assertEquals(SyncCursor(boot, 5), store.cursor(device))
            }
        }
    }

    private fun event(sequence: Long) = HistoryEvent(sequence, sequence * 1_000, EventKind.TOUCH, 1)

    private fun page(first: Long, last: Long, gap: Boolean = false, bootId: String = boot) =
        EventPage((first..last).map(::event), SyncCursor(bootId, last), gap)

    private suspend fun withDirectory(block: suspend (File) -> Unit) {
        val directory = Files.createTempDirectory("pet-history-test").toFile()
        try {
            block(directory)
        } finally {
            check(directory.deleteRecursively()) { "Could not clean up the test history directory" }
        }
    }

    private companion object {
        const val device = "11111111-1111-4111-8111-111111111111"
        const val otherDevice = "22222222-2222-4222-8222-222222222222"
        const val boot = "33333333-3333-4333-8333-333333333333"
        const val newBoot = "44444444-4444-4444-8444-444444444444"
        const val noteId = "55555555-5555-4555-8555-555555555555"
        val initial = SyncCursor(boot, 0)
    }
}
