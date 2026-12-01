package pet.history

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.IOException
import java.net.Proxy
import java.net.URI
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import pet.device.PinnedTls
import pet.device.testing.TestTls
import pet.protocol.ErrorCode
import pet.sync.MAX_SYNTHETIC_BATCH_BYTES
import pet.sync.ReplicaAck
import pet.sync.ReplicaBatch
import pet.sync.ReplicaFailure
import pet.sync.ReplicaRecord
import pet.sync.ReplicaScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ReplicaStoreTest {
    private val android = "10000000-0000-4000-8000-000000000001"
    private val windows = "10000000-0000-4000-8000-000000000002"
    private val stream = "52000000-0000-4000-8000-000000000001"
    private val scope = ReplicaScope(android, windows, stream)
    private val batchId = "51000000-0000-4000-8000-000000000001"
    private val event = "53000000-0000-4000-8000-000000000001"
    private val note = ConfirmedNote("54000000-0000-4000-8000-000000000001", 1, "Synthetic note")
    private val batch = ReplicaBatch(batchId, stream, 0, listOf(ReplicaRecord(event, note)))

    @Test
    fun duplicateBatchIsAcknowledgedAfterReceiverReopens() = runTest {
        withStores { _, windowsDb ->
            val ack = open(windowsDb).use { it.receive(scope, android, batch) }
            open(windowsDb).use { receiver ->
                assertEquals(ack, receiver.receive(scope, android, batch))
                assertEquals(listOf(note), receiver.visibleNotes(scope))
                assertEquals(ErrorCode.ID_CONFLICT, assertFailsWith<ReplicaFailure> {
                    receiver.receive(scope, android, batch.copy(records = listOf(ReplicaRecord(event, note.copy(body = "Different")))))
                }.code)
            }
        }
    }

    @Test
    fun lostAcknowledgmentLeavesTheSamePendingBatch() = runTest {
        withStores { androidDb, windowsDb ->
            open(androidDb).use { sender ->
                sender.stage(scope, batch)
                open(windowsDb).use { it.receive(scope, android, batch) }
            }
            open(androidDb).use { sender ->
                assertEquals(batch, sender.pending(scope))
                open(windowsDb).use { receiver ->
                    val ack = receiver.receive(scope, android, sender.pending(scope)!!)
                    assertFailsWith<ReplicaFailure> { sender.confirm(scope, windows, ack.copy(confirmedSequence = 2)) }
                    assertEquals(batch, sender.pending(scope))
                    assertFailsWith<ReplicaFailure> { sender.confirm(scope, android, ack) }
                    assertEquals(batch, sender.pending(scope))
                    sender.confirm(scope, windows, ack)
                    assertNull(sender.pending(scope))
                    assertEquals(listOf(note), receiver.visibleNotes(scope))
                    assertFailsWith<ReplicaFailure> { sender.stage(scope, batch) }
                }
            }
        }
    }

    @Test
    fun incorrectOrMissingIdentityCannotApplyABatch() = runTest {
        withStores { _, windowsDb ->
            open(windowsDb).use { receiver ->
                for (identity in listOf(null, windows)) {
                    assertEquals(ErrorCode.UNAUTHENTICATED, assertFailsWith<ReplicaFailure> {
                        receiver.receive(scope, identity, batch)
                    }.code)
                    assertEquals(emptyList(), receiver.visibleNotes(scope))
                }
                assertEquals(1L, receiver.receive(scope, android, batch).confirmedSequence)
            }
        }
    }

    @Test
    fun conflictingRecordRollsBackEarlierWritesAndCursor() = runTest {
        withStores { _, windowsDb ->
            open(windowsDb).use { receiver ->
                receiver.receive(scope, android, batch)
                val first = ReplicaRecord(
                    "53000000-0000-4000-8000-000000000003",
                    note.copy(id = "54000000-0000-4000-8000-000000000002"),
                )
                val conflict = ReplicaRecord(event, note.copy(body = "Different"))
                val rejected = batch.copy(batchId = note.id, baseSequence = 1, records = listOf(first, conflict))
                assertEquals(ErrorCode.ID_CONFLICT, assertFailsWith<ReplicaFailure> {
                    receiver.receive(scope, android, rejected)
                }.code)
                assertEquals(listOf(note), receiver.visibleNotes(scope))
                val corrected = rejected.copy(records = listOf(first))
                assertEquals(2L, receiver.receive(scope, android, corrected).confirmedSequence)
                assertEquals(listOf(note, first.note), receiver.visibleNotes(scope))
            }
        }
    }

    @Test
    fun deletedNoteDoesNotResurrect() = runTest {
        withStores { _, windowsDb ->
            open(windowsDb).use { receiver ->
                receiver.receive(scope, android, batch)
                val delete = ReplicaRecord("53000000-0000-4000-8000-000000000002", note.copy(revision = 2, body = null))
                receiver.receive(scope, android, batch.copy(batchId = note.id, baseSequence = 1, records = listOf(delete)))
            }
            open(windowsDb).use { receiver ->
                val old = ReplicaRecord("53000000-0000-4000-8000-000000000003", note)
                val replay = batch.copy(batchId = event, baseSequence = 2, records = listOf(old))
                assertEquals(3L, receiver.receive(scope, android, replay).confirmedSequence)
                assertEquals(emptyList(), receiver.visibleNotes(scope))
                assertEquals(ErrorCode.ID_CONFLICT, assertFailsWith<ReplicaFailure> {
                    receiver.receive(scope, android, batch.copy(batchId = android, baseSequence = 3,
                        records = listOf(old.copy(eventId = windows, note = note.copy(revision = 3)))))
                }.code)
                assertEquals(replay.lastSequence, receiver.receive(scope, android, replay).confirmedSequence)
            }
        }
    }

    @Test
    fun pinnedHttpsRetriesAfterLostAckAndRejectsWrongServer() = runBlocking {
        withStores { androidDb, windowsDb ->
            open(androidDb).use { sender ->
                open(windowsDb).use { receiver ->
                    sender.stage(scope, batch)
                    val requests = AtomicInteger()
                    TestTls.serve({ exchange ->
                        check(exchange.requestMethod == "POST" && exchange.requestURI.path == "/v1/sync/batches")
                        val bytes = exchange.requestBody.readNBytes(MAX_SYNTHETIC_BATCH_BYTES + 1)
                        val request = ReplicaBatch.decode(bytes.decodeToString(throwOnInvalidSequence = true))
                        // The test harness supplies the sender identity. D13 enrollment is still disabled.
                        val ack = runBlocking { receiver.receive(scope, android, request) }
                        if (requests.incrementAndGet() > 1) {
                            val body = ack.encode().encodeToByteArray()
                            exchange.responseHeaders.set("Content-Type", "application/json")
                            exchange.sendResponseHeaders(200, body.size.toLong())
                            exchange.responseBody.use { it.write(body) }
                        }
                    }) { port ->
                        runBlocking {
                            val pending = sender.pending(scope)!!
                            assertFailsWith<IOException> { post(port, "0".repeat(64), pending) }
                            assertEquals(0, requests.get())
                            assertEquals(pending, sender.pending(scope))
                            assertFailsWith<IOException> { post(port, TestTls.fingerprint, pending) }
                            assertEquals(1, requests.get())
                            assertEquals(pending, sender.pending(scope))
                            val ack = post(port, TestTls.fingerprint, sender.pending(scope)!!)
                            sender.confirm(scope, windows, ack)
                            assertNull(sender.pending(scope))
                            assertEquals(2, requests.get())
                            assertEquals(listOf(note), receiver.visibleNotes(scope))
                        }
                    }
                }
            }
        }
    }

    private fun post(port: Int, pin: String, batch: ReplicaBatch): ReplicaAck {
        val url = URI("https://127.0.0.1:$port/v1/sync/batches").toURL()
        val tls = PinnedTls(pin)
        val connection = (url.openConnection(Proxy.NO_PROXY) as HttpsURLConnection).apply {
            sslSocketFactory = tls.socketFactory
            hostnameVerifier = tls.hostnameVerifier
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = 2_000
            readTimeout = 2_000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            val body = batch.encode().encodeToByteArray()
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            if (status == -1) throw IOException("No response")
            assertEquals(200, status)
            val reply = connection.inputStream.use { it.readNBytes(MAX_SYNTHETIC_BATCH_BYTES + 1) }
            return ReplicaAck.decode(reply.decodeToString(throwOnInvalidSequence = true))
        } finally {
            connection.disconnect()
        }
    }

    private fun open(path: String): ReplicaStore = ReplicaStore(
        Room.databaseBuilder<ReplicaDatabase>(path, ReplicaDatabaseConstructor::initialize)
            .setDriver(BundledSQLiteDriver()).build(),
    )

    private suspend fun withStores(block: suspend (String, String) -> Unit) {
        val directory = Files.createTempDirectory("pet-replica-test").toFile()
        try {
            block(directory.resolve("android.db").path, directory.resolve("windows.db").path)
        } finally {
            check(directory.deleteRecursively())
        }
    }
}
