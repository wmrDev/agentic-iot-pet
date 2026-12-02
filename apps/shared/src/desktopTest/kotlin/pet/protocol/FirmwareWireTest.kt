package pet.protocol

import kotlinx.coroutines.test.runTest
import pet.control.SimulatedPanel
import pet.device.DeviceResponse
import pet.history.EventKind
import pet.history.SyncCursor
import pet.sync.syncAfter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/**
 * Wire shapes copied from the firmware (`authority_format_state` and `events_format` in
 * firmware/main). The app must accept exactly what the board sends.
 */
class FirmwareWireTest {
    @Test
    fun firmwareStateWithThresholdIsAccepted() {
        val state = ProtocolCodec.decodeState(firmwareState(confirmation = "null"))
        assertEquals(0.5, state.soundThreshold)
        assertEquals(0.021, state.soundLevel)
    }

    @Test
    fun thresholdOutOfRangeIsRejected() {
        for (bad in listOf("0", "1.5", "\"0.5\"")) {
            assertFailsWith<ProtocolException> {
                ProtocolCodec.decodeState(firmwareState(confirmation = "null", threshold = bad))
            }
        }
    }

    @Test
    fun pendingConfirmationWithZeroRemainingIsAcceptedWhileTheBoardStores() {
        val confirmation = """{"id":1,"request_id":"$request","lease_epoch":2,"expires_in_ms":0,"state":"pending"}"""
        val state = ProtocolCodec.decodeState(firmwareState(confirmation = confirmation))
        assertEquals(ConfirmationState.PENDING, state.confirmation?.state)
        assertEquals(0, state.confirmation?.expiresInMs)
    }

    @Test
    fun configAndAlertEventsAreAccepted() = runTest {
        val page = """
            {"version":1,"events":[
            {"sequence":1,"uptime_ms":10,"kind":"config_changed","value":1},
            {"sequence":2,"uptime_ms":20,"kind":"alert_changed","value":1}],
            "next_cursor":{"boot_id":"$boot","last_sequence":2},"gap":false}
        """.trimIndent().replace("\n", "")
        val result = syncAfter(SyncCursor(boot, 0)) { _, _ -> DeviceResponse(200, page) }
        assertEquals(listOf(EventKind.CONFIG_CHANGED, EventKind.ALERT_CHANGED), result.events.map { it.kind })
    }

    @Test
    fun simulatorRejectsAnyConfigWhileProtectedConfigIsPending() {
        val panel = SimulatedPanel()
        assertNull(panel.apply(command(1, PanelAction.SetConfig(soundThreshold = 0.4)), now = 0))
        assertEquals(ErrorCode.CONFIRMATION_BUSY, panel.apply(command(2, PanelAction.SetConfig(volumePct = 10)), now = 1))
    }

    private fun command(sequence: Int, action: PanelAction) = PanelCommand(
        RequestHeader("11111111-1111-4111-8111-00000000000$sequence", client, boot, sequence), 2, action,
    )

    private fun firmwareState(confirmation: String, threshold: String = "0.5") = (
        "{\"version\":1,\"boot_id\":\"$boot\",\"expression\":\"idle\"," +
            "\"owner_client_id\":\"$client\",\"lease_epoch\":2,\"lease_remaining_ms\":6000," +
            "\"uptime_ms\":1000,\"study\":{\"session_id\":0,\"phase\":\"idle\"," +
            "\"elapsed_ms\":0,\"target_ms\":0},\"alert_mode\":\"auto\"," +
            "\"sound_threshold\":$threshold,\"sound_level\":0.021,\"confirmation\":$confirmation}"
        )

    private companion object {
        const val boot = "33333333-3333-4333-8333-333333333333"
        const val client = "22222222-2222-4222-8222-222222222222"
        const val request = "11111111-1111-4111-8111-000000000001"
    }
}
