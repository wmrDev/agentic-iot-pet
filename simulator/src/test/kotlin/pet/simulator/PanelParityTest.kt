package pet.simulator

import java.net.URI
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import pet.control.DeviceAuthority
import pet.device.testing.TestTls
import pet.device.testing.testBearer
import pet.device.testing.testClient
import pet.history.EventKind
import pet.protocol.AlertMode
import pet.protocol.ClientPlatform
import pet.protocol.ConfirmationState
import pet.protocol.ErrorCode
import pet.protocol.PanelAction
import pet.protocol.Principal
import pet.protocol.StudyPhase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PanelParityTest {
    private val clientId = "22222222-2222-4222-8222-222222222222"
    private val bearer = testBearer()

    @Test
    fun invalidParametersEchoOnlyAnIdReadFromStrictJson() = runBlocking {
        serve { server, client, _ ->
            val boot = client.state().bootId
            val id = "11111111-1111-4111-8111-111111111111"
            val body = """
                {"version":1,"request_id":"$id","client_id":"$clientId","boot_id":"$boot",
                 "sequence":1,"lease_epoch":1,"action":"config.set","params":{}}
            """.trimIndent()
            val wire = ConformanceWire(URI("https://localhost:${server.port}"), TestTls.fingerprint)
            val invalid = wire.request("/v1/commands", bearer, body)
            assertEquals(400, invalid.status)
            assertEquals(JsonPrimitive(id), invalid.json["request_id"])
            val duplicateKey = wire.request("/v1/commands", bearer, body.replace(
                "\"version\":1", "\"version\":1,\"version\":1",
            ))
            assertEquals(400, duplicateKey.status)
            assertEquals(JsonNull, duplicateKey.json["request_id"])
        }
    }
    @Test
    fun studyUsesDeviceTimeAndOutlivesLease() = runBlocking {
        serve { server, client, advance ->
            server.setSoundLevel(0.42)
            assertEquals(0.42, client.state().soundLevel)
            client.acquire()
            assertEquals(ErrorCode.WRONG_PHASE, client.pauseStudy().code)
            assertEquals(StudyPhase.RUNNING, client.startStudy(60_000).state?.study?.phase)
            advance(8_000)
            assertNull(client.state().ownerClientId)
            client.acquire()
            assertEquals(8000L, client.pauseStudy().state?.study?.elapsedMs)
            advance(1_000)
            assertEquals(8000L, client.resumeStudy().state?.study?.elapsedMs)
            advance(2_000)
            val finished = assertNotNull(client.finishStudy().state?.study)
            assertEquals(StudyPhase.FINISHED, finished.phase)
            assertEquals(10_000L, finished.elapsedMs)
            assertEquals(4, client.syncAfter(null).events.count { it.kind == EventKind.STUDY_CHANGED })
        }
    }

    @Test
    fun touchAppliesOnceAndReleaseOrExpiryCancel() = runBlocking {
        serve { server, client, advance ->
            client.acquire()
            val pending = client.setAlert(AlertMode.MANUAL)
            val confirmation = assertNotNull(pending.confirmation)
            assertEquals(AlertMode.AUTO, pending.state?.alertMode)
            assertEquals(confirmation.requestId, client.state().confirmation?.requestId)
            assertEquals(ErrorCode.CONFIRMATION_BUSY, client.setConfig(PanelAction.SetConfig(soundThreshold = 0.8)).code)
            server.confirmTouch()
            server.confirmTouch()
            assertEquals(ConfirmationState.APPLIED, client.state().confirmation?.state)
            assertEquals(AlertMode.MANUAL, client.state().alertMode)
            assertEquals(1, client.syncAfter(null).events.count { it.kind == EventKind.CONFIRMATION })

            client.setAlert(AlertMode.AUTO)
            client.release()
            assertEquals(ConfirmationState.CANCELLED, client.state().confirmation?.state)
            assertEquals(AlertMode.MANUAL, client.state().alertMode)
            client.acquire()
            client.setAlert(AlertMode.AUTO)
            advance(6000)
            server.confirmTouch()
            assertEquals(ConfirmationState.CANCELLED, client.state().confirmation?.state)
            assertEquals(AlertMode.MANUAL, client.state().alertMode)
        }
    }

    @Test
    fun configurationUsesCurrentThresholdAndAppliesMixedFieldsAtomically() = runBlocking {
        serve { server, client, _ ->
            client.acquire()
            assertEquals(ErrorCode.INVALID_MESSAGE, client.setConfig(PanelAction.SetConfig(soundHysteresis = 0.5)).code)
            assertNotNull(client.setConfig(PanelAction.SetConfig(soundThreshold = 0.8, soundHysteresis = 0.6, muted = true)).confirmation)
            server.confirmTouch()
            assertEquals(ErrorCode.INVALID_MESSAGE, client.setConfig(PanelAction.SetConfig(soundThreshold = 0.6)).code)
        }
    }

    private suspend fun serve(
        test: suspend (HttpsDeviceServer, pet.device.DeviceClient, (Long) -> Unit) -> Unit,
    ) {
        var now = 0L
        val principal = Principal(clientId, ClientPlatform.WINDOWS)
        HttpsDeviceServer(TestTls.bind(), TestTls.context, DeviceAuthority({ now })) {
            principal.takeIf { _ -> it == bearer }
        }.use { server -> test(server, testClient(server.port, principal, bearer)) { now += it } }
    }
}
