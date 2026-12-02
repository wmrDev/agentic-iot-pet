package pet.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class PanelProtocolTest {
    @Test
    fun newCommandsRoundTrip() {
        val cases = listOf(
            Triple("study.start", """{"duration_ms":60000}""", PanelAction.StartStudy(60_000)),
            Triple("study.pause", "{}", PanelAction.PauseStudy),
            Triple("study.resume", "{}", PanelAction.ResumeStudy),
            Triple("study.finish", "{}", PanelAction.FinishStudy),
            Triple("config.set", """{"sound_threshold":0.6,"sound_hysteresis":0.1,"study_default_ms":7200000,"volume_pct":0,"muted":true}""",
                PanelAction.SetConfig(0.6, 0.1, 7_200_000, 0, true)),
            Triple("alert.set", """{"mode":"manual"}""", PanelAction.SetAlert(AlertMode.MANUAL)),
            Triple("alert.set", """{"mode":"auto"}""", PanelAction.SetAlert(AlertMode.AUTO)),
        )
        for ((name, params, action) in cases) {
            val request = assertIs<PanelCommand>(ProtocolCodec.decodeMutation(command(name, params)))
            assertEquals(action, request.action)
            assertEquals(request, ProtocolCodec.decodeMutation(ProtocolCodec.encodeCommand(request)))
        }
    }

    @Test
    fun rejectsMalformedParameters() {
        val cases = listOf(
            "study.start" to """{"duration_ms":59999}""",
            "study.start" to """{"duration_ms":7200001}""",
            "study.start" to """{"duration_ms":6e4}""",
            "study.start" to """{"duration_ms":60000.0}""",
            "study.start" to """{"duration_ms":60000,"duration_ms":60000}""",
            "study.pause" to """{"duration_ms":60000}""",
            "study.resume" to "null",
            "study.finish" to "[]",
            "config.set" to "{}",
            "config.set" to """{"sound_threshold":0}""",
            "config.set" to """{"sound_threshold":1.001}""",
            "config.set" to """{"sound_threshold":1e999}""",
            "config.set" to """{"sound_threshold":0.1,"sound_hysteresis":0.1}""",
            "config.set" to """{"sound_hysteresis":-0.01}""",
            "config.set" to """{"study_default_ms":true}""",
            "config.set" to """{"volume_pct":101}""",
            "config.set" to """{"muted":"true"}""",
            "alert.set" to """{"mode":"off"}""",
            "alert.set" to """{"mode":"auto","extra":0}""",
        )
        for ((name, params) in cases) {
            assertEquals(ErrorCode.INVALID_MESSAGE, assertFailsWith<ProtocolException>("$name $params") {
                ProtocolCodec.decodeMutation(command(name, params))
            }.code)
        }
    }

    private fun command(action: String, params: String) = """
        {"version":1,"request_id":"11111111-1111-4111-8111-111111111111",
        "client_id":"22222222-2222-4222-8222-222222222222","boot_id":"33333333-3333-4333-8333-333333333333",
        "sequence":2,"lease_epoch":1,"action":"$action","params":$params}
    """.trimIndent()
}
