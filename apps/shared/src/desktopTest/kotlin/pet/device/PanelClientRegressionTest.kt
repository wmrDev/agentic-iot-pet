package pet.device

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import pet.protocol.AlertMode
import pet.protocol.ConfirmationState
import pet.protocol.ControlAction
import pet.protocol.ErrorCode
import pet.protocol.PanelAction
import pet.protocol.PanelCommand
import pet.protocol.ProtocolCodec
import pet.protocol.ProtocolException
import pet.protocol.Reply
import pet.protocol.RequestHeader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PanelClientRegressionTest {
    @Test
    fun eventReadWaitsForTheStateRead() = runTest {
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        var eventsWereRead = false
        val client = ProtocolDeviceClient(clientId, { 1 }) { path, _ ->
            when (path) {
                "/v1/state" -> {
                    entered.complete(Unit)
                    resume.await()
                    DeviceResponse(200, """
                        {"version":1,"boot_id":"$boot","expression":"idle","owner_client_id":null,
                         "lease_epoch":0,"lease_remaining_ms":0,"uptime_ms":0}
                    """.trimIndent())
                }
                "/v1/events" -> {
                    eventsWereRead = true
                    DeviceResponse(200, """{"version":1,"events":[],"next_cursor":{"boot_id":"$boot","last_sequence":0},"gap":false}""")
                }
                else -> error("Unexpected route")
            }
        }
        launch { client.state() }
        entered.await()
        val sync = launch { client.syncAfter(null) }
        runCurrent()
        val overlapped = eventsWereRead
        resume.complete(Unit)
        sync.join()
        assertFalse(overlapped)
        assertEquals(true, eventsWereRead)
    }

    @Test
    fun pendingReplyChecksHttpStatusAndRequestIdentity() {
        val header = RequestHeader(id, clientId, boot, 2)
        val request = PanelCommand(header, 2, PanelAction.SetAlert(AlertMode.MANUAL))
        val confirmation = """{"id":12,"request_id":"$id","lease_epoch":2,"expires_in_ms":15000}"""
        val body = """
            {"version":1,"request_id":"$id","status":"pending_confirmation",
             "code":null,"state":$state,"confirmation":$confirmation}
        """.trimIndent()
        assertEquals(ConfirmationState.PENDING, DeviceResponse(202, body).reply(request).confirmation?.state)
        assertFailsWith<DeviceClientException> { DeviceResponse(200, body).reply(request) }
        assertFailsWith<DeviceClientException> { DeviceResponse(202, body.replace(confirmation, confirmation.replace(id, boot))).reply(request) }
        assertFailsWith<DeviceClientException> { DeviceResponse(202, body).reply(request.copy(leaseEpoch = 3)) }
    }

    @Test
    fun cachedPanelRejectionReleasesOnlyWhenCorrelatedAfterLostResponse() = runTest {
        val owned = ProtocolCodec.decodeState(state)
        for (echoId in listOf(true, false)) {
            var sequence = 0
            var originalBody: String? = null
            var released = false
            val client = ProtocolDeviceClient(clientId, { ++sequence }) { path, body ->
                when (path) {
                    "/v1/state" -> DeviceResponse(200, state)
                    "/v1/control/acquire" -> {
                        val request = ProtocolCodec.decodeControl(ControlAction.ACQUIRE, checkNotNull(body))
                        DeviceResponse(200, ProtocolCodec.encodeReply(Reply(request.header.requestId, owned, null)))
                    }
                    "/v1/commands" -> {
                        val json = checkNotNull(body)
                        if (originalBody == null) {
                            originalBody = json
                            throw DeviceClientException(DeviceFailure.TRANSPORT, requestMayHaveReachedServer = true)
                        }
                        assertEquals(originalBody, json)
                        val requestId = ProtocolCodec.decodeMutation(json).header.requestId.takeIf { echoId }
                        val rejection = Reply(requestId, null, ErrorCode.INVALID_MESSAGE)
                        DeviceResponse(400, ProtocolCodec.encodeReply(rejection))
                    }
                    "/v1/control/release" -> {
                        released = true
                        val request = ProtocolCodec.decodeControl(ControlAction.RELEASE, checkNotNull(body))
                        val free = owned.copy(ownerClientId = null, leaseRemainingMs = 0)
                        DeviceResponse(200, ProtocolCodec.encodeReply(Reply(request.header.requestId, free, null)))
                    }
                    else -> error("Unexpected route")
                }
            }
            client.acquire()
            val config = PanelAction.SetConfig(soundThreshold = 0.04)
            if (echoId) {
                assertEquals(ErrorCode.INVALID_MESSAGE, client.setConfig(config).code)
                assertEquals(null, client.release().state?.ownerClientId)
                assertTrue(released)
            } else {
                assertEquals(DeviceFailure.UNCONFIRMED, assertFailsWith<DeviceClientException> {
                    client.setConfig(config)
                }.failure)
                assertEquals(DeviceFailure.UNCONFIRMED, assertFailsWith<DeviceClientException> {
                    client.release()
                }.failure)
                assertFalse(released)
            }
        }
    }

    @Test
    fun extendedStateRejectsUnknownKeysAndInvalidReadingOrSession() {
        assertEquals(0.42, ProtocolCodec.decodeState(state).soundLevel)
        for (invalid in listOf(
            state.replace("0.42", "1.01"),
            state.replace("0.42", "\"0.42\""),
            state.replace("\"alert_mode\":\"auto\"", "\"alert_mode\":\"unknown\""),
            state.replace("\"elapsed_ms\":0", "\"elapsed_ms\":1"),
            state.replace("\"elapsed_ms\":0", "\"elapsed_ms\":0,\"elapsed_ms\":0"),
            state.replace("\"elapsed_ms\":0", "\"elapsed_ms\":0,\"extra\":0"),
        )) {
            assertFailsWith<ProtocolException> { ProtocolCodec.decodeState(invalid) }
        }
    }

    private companion object {
        const val id = "11111111-1111-4111-8111-111111111111"
        const val clientId = "22222222-2222-4222-8222-222222222222"
        const val boot = "33333333-3333-4333-8333-333333333333"
        val state = """
            {"version":1,"boot_id":"$boot","expression":"idle","owner_client_id":"$clientId","lease_epoch":2,
            "lease_remaining_ms":6000,"uptime_ms":0,"study":{"session_id":0,"phase":"idle","elapsed_ms":0,"target_ms":0},
            "alert_mode":"auto","sound_threshold":0.5,"confirmation":null,"sound_level":0.42}
        """.trimIndent()
    }
}
