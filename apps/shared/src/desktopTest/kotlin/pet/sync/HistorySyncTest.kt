package pet.sync

import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import pet.device.testing.TestTls
import pet.device.testing.testClient
import pet.device.testing.testBearer
import pet.history.EventGap
import pet.history.SyncCursor
import pet.history.openHistoryStore
import pet.protocol.ClientPlatform
import pet.protocol.Principal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import pet.device.DeviceClientException
import pet.device.DeviceFailure

class HistorySyncTest {
    private val boot = "11111111-1111-4111-8111-111111111111"
    private val nextBoot = "22222222-2222-4222-8222-222222222222"
    private val device = "33333333-3333-4333-8333-333333333333"
    private val principal = Principal(device, ClientPlatform.WINDOWS)

    @Test
    fun storesGapAndRecoversAfterRealWireStaleBoot() {
        val directory = Files.createTempDirectory("pet-history-sync").toFile()
        try {
            var current = boot
            var breakPage = false
            var staleWithSameBoot = false
            TestTls.serve({ exchange ->
                val path = exchange.requestURI.path
                val query = exchange.requestURI.rawQuery
                val (status, body) = when {
                    path == "/v1/state" -> 200 to state(current)
                    path != "/v1/events" -> 404 to "{}"
                    query == "boot_id=$boot&last_sequence=3" && (current == nextBoot || staleWithSameBoot) -> 409 to
                        """{"version":1,"request_id":null,"status":"rejected","state":null,"code":"STALE_BOOT"}"""
                    query != "boot_id=$current&last_sequence=0" -> 400 to "{}"
                    breakPage -> 200 to page(boot, 3)
                    else -> 200 to page(current, if (current == boot) 3 else 1)
                }
                val bytes = body.encodeToByteArray()
                exchange.responseHeaders.set("Content-Type", "application/json")
                exchange.sendResponseHeaders(status, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }) { port ->
                val client = testClient(port, principal, testBearer())
                runBlocking {
                    openHistoryStore(directory).use { history ->
                        val sync = HistorySync(device, client, history)
                        assertEquals(SyncCursor(boot, 3), sync.syncNext().nextCursor)
                        assertEquals(listOf(EventGap(device, boot, 1, 2)), history.gaps(device, boot))

                        staleWithSameBoot = true
                        assertEquals(DeviceFailure.INVALID_RESPONSE, assertFailsWith<DeviceClientException> {
                            sync.syncNext()
                        }.failure)
                        assertEquals(SyncCursor(boot, 3), history.cursor(device))
                        staleWithSameBoot = false
                        current = nextBoot
                        breakPage = true
                        assertEquals(DeviceFailure.INVALID_RESPONSE, assertFailsWith<DeviceClientException> {
                            sync.syncNext()
                        }.failure)
                        assertEquals(SyncCursor(boot, 3), history.cursor(device))
                        breakPage = false
                        assertEquals(SyncCursor(nextBoot, 1), sync.syncNext().nextCursor)
                        assertEquals(listOf(boot, nextBoot), history.bootIds(device))
                        assertEquals(listOf(3L), history.events(device, boot).map { it.sequence })
                    }
                    openHistoryStore(directory).use { history ->
                        assertEquals(SyncCursor(nextBoot, 1), history.cursor(device))
                    }
                }
            }
        } finally {
            check(directory.deleteRecursively())
        }
    }

    private fun state(bootId: String) =
        """{"version":1,"boot_id":"$bootId","expression":"idle","owner_client_id":null,"lease_epoch":0,"lease_remaining_ms":0,"uptime_ms":10}"""

    private fun page(bootId: String, sequence: Int) =
        """{"version":1,"events":[{"sequence":$sequence,"uptime_ms":5,"kind":"touch","value":1}],"next_cursor":{"boot_id":"$bootId","last_sequence":$sequence},"gap":${sequence > 1}}"""
}
