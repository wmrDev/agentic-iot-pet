package pet.protocol

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val MAX_REPLY_BYTES = 4096
internal const val CONFIRMATION_TIMEOUT_MS = 15_000
internal val STUDY_DURATION_MS = 60_000..7_200_000
private const val MAX_DEVICE_COUNTER = 4_294_967_295L

data class PanelCommand(
    override val header: RequestHeader,
    override val leaseEpoch: Int,
    val action: PanelAction,
) : Request

sealed class PanelAction(val wireName: String) {
    data class StartStudy(val durationMs: Int) : PanelAction("study.start")
    data object PauseStudy : PanelAction("study.pause")
    data object ResumeStudy : PanelAction("study.resume")
    data object FinishStudy : PanelAction("study.finish")
    data class SetConfig(
        val soundThreshold: Double? = null,
        val soundHysteresis: Double? = null,
        val studyDefaultMs: Int? = null,
        val volumePct: Int? = null,
        val muted: Boolean? = null,
    ) : PanelAction("config.set")

    data class SetAlert(val mode: AlertMode) : PanelAction("alert.set")

    val requiresTouch: Boolean get() = this is SetAlert ||
        this is SetConfig && (soundThreshold != null || soundHysteresis != null)
}

enum class StudyPhase(val wireName: String) {
    IDLE("idle"), RUNNING("running"), PAUSED("paused"), FINISHED("finished"), INTERRUPTED("interrupted"),
}

data class StudyState(val sessionId: Long, val phase: StudyPhase, val elapsedMs: Long, val targetMs: Long)

enum class AlertMode(val wireName: String) { AUTO("auto"), MANUAL("manual") }

enum class ConfirmationState(val wireName: String) {
    PENDING("pending"), APPLIED("applied"), CANCELLED("cancelled"),
}

data class Confirmation(
    val id: Long,
    val requestId: String,
    val leaseEpoch: Int,
    val expiresInMs: Int,
    val state: ConfirmationState = ConfirmationState.PENDING,
)

internal fun PanelAction.isValid(): Boolean = when (this) {
    is PanelAction.StartStudy -> durationMs in STUDY_DURATION_MS
    is PanelAction.SetConfig ->
        (soundThreshold != null || soundHysteresis != null || studyDefaultMs != null || volumePct != null || muted != null) &&
            (soundThreshold == null || soundThreshold.isFinite() && soundThreshold > 0 && soundThreshold <= 1) &&
            (soundHysteresis == null || soundHysteresis.isFinite() && soundHysteresis >= 0 && soundHysteresis < 1) &&
            (soundThreshold == null || soundHysteresis == null || soundThreshold > soundHysteresis) &&
            (studyDefaultMs == null || studyDefaultMs in STUDY_DURATION_MS) &&
            (volumePct == null || volumePct in 0..100)
    else -> true
}

private val configFields = setOf("sound_threshold", "sound_hysteresis", "study_default_ms", "volume_pct", "muted")

internal fun decodePanelAction(action: String, params: JsonObject): PanelAction = when (action) {
    "study.start" -> params.exact("duration_ms").let { PanelAction.StartStudy(it.integer("duration_ms")) }
    "study.pause" -> params.exact().let { PanelAction.PauseStudy }
    "study.resume" -> params.exact().let { PanelAction.ResumeStudy }
    "study.finish" -> params.exact().let { PanelAction.FinishStudy }
    "config.set" -> {
        if (!configFields.containsAll(params.keys)) invalid()
        PanelAction.SetConfig(
            params.optional("sound_threshold") { number(it) },
            params.optional("sound_hysteresis") { number(it) },
            params.optional("study_default_ms") { integer(it) },
            params.optional("volume_pct") { integer(it) },
            params.optional("muted") {
                when (this[it]) {
                    JsonPrimitive(true) -> true
                    JsonPrimitive(false) -> false
                    else -> invalid()
                }
            },
        )
    }
    "alert.set" -> PanelAction.SetAlert(params.exact("mode").alertMode("mode"))
    else -> invalid()
}

internal fun PanelAction.params(): JsonObject = buildJsonObject {
    when (val action = this@params) {
        is PanelAction.StartStudy -> put("duration_ms", action.durationMs)
        is PanelAction.SetAlert -> put("mode", action.mode.wireName)
        is PanelAction.SetConfig -> {
            action.soundThreshold?.let { put("sound_threshold", it) }
            action.soundHysteresis?.let { put("sound_hysteresis", it) }
            action.studyDefaultMs?.let { put("study_default_ms", it) }
            action.volumePct?.let { put("volume_pct", it) }
            action.muted?.let { put("muted", it) }
        }
        else -> Unit
    }
}

internal fun confirmationJson(value: Confirmation, includeState: Boolean): JsonObject = buildJsonObject {
    put("id", value.id)
    put("request_id", value.requestId)
    put("lease_epoch", value.leaseEpoch)
    put("expires_in_ms", value.expiresInMs)
    if (includeState) put("state", value.state.wireName)
}

private val baseStateFields =
    setOf("version", "boot_id", "expression", "owner_client_id", "lease_epoch", "lease_remaining_ms", "uptime_ms")
private val studyStateFields = setOf("study", "alert_mode", "sound_threshold", "confirmation")
private val baseReplyFields = setOf("version", "request_id", "status", "state", "code")
private val confirmationFields = setOf("id", "request_id", "lease_epoch", "expires_in_ms")
private val unsigned = Regex("0|[1-9][0-9]*")
private val numeric = Regex("""-?(?:0|[1-9][0-9]*)(?:\.[0-9]+)?(?:[eE][+-]?[0-9]+)?""")

internal fun JsonObject.deviceState(): DeviceState {
    val extended = "study" in this
    val fields = if (extended) baseStateFields + studyStateFields else baseStateFields
    if ((keys - "sound_level") != fields || integer("version") != PROTOCOL_VERSION) invalid()

    val owner = if (this["owner_client_id"] == JsonNull) null else uuid("owner_client_id")
    val epoch = integer("lease_epoch")
    val remaining = integer("lease_remaining_ms")
    if (remaining !in 0..6000 || (owner == null) != (remaining == 0) || (owner != null && epoch == 0)) invalid()
    val confirmation = if (!extended || this["confirmation"] == JsonNull) null
        else objectField("confirmation").confirmation(includeState = true)
    if (confirmation != null && (confirmation.leaseEpoch > epoch ||
            confirmation.state == ConfirmationState.PENDING && (owner == null || confirmation.leaseEpoch != epoch))
    ) invalid()

    val expressionName = string("expression")
    return DeviceState(
        uuid("boot_id"),
        Expression.entries.firstOrNull { it.wireName == expressionName } ?: invalid(),
        owner, epoch, remaining.toLong(), unsignedLong("uptime_ms"),
        study = if (extended) objectField("study").studyState() else null,
        alertMode = if (extended) alertMode("alert_mode") else null,
        confirmation = confirmation,
        soundLevel = optional("sound_level") { number(it).takeIf { level -> level in 0.0..1.0 } ?: invalid() },
        soundThreshold = if (extended) number("sound_threshold").takeIf { it > 0.0 && it <= 1.0 } ?: invalid() else null,
    )
}

internal fun JsonObject.deviceReply(): Reply {
    if ((keys - "confirmation") != baseReplyFields || integer("version") != PROTOCOL_VERSION) invalid()
    val id = if (this["request_id"] == JsonNull) null else uuid("request_id")
    val noConfirmation = "confirmation" !in this || this["confirmation"] == JsonNull
    return when (string("status")) {
        "rejected" -> {
            if (!noConfirmation || this["state"] != JsonNull) invalid()
            val code = string("code")
            Reply(id, null, ErrorCode.entries.firstOrNull { it.name == code } ?: invalid())
        }
        "applied" -> {
            if (!noConfirmation || id == null || this["code"] != JsonNull) invalid()
            Reply(id, objectField("state").deviceState(), null)
        }
        "pending_confirmation" -> {
            if (noConfirmation || id == null || this["code"] != JsonNull) invalid()
            val confirmation = objectField("confirmation").confirmation(includeState = false)
            val state = objectField("state").deviceState()
            if (confirmation.requestId != id || confirmation.leaseEpoch != state.leaseEpoch ||
                state.ownerClientId == null || state.confirmation?.let { it != confirmation } == true
            ) invalid()
            Reply(id, state, null, confirmation)
        }
        else -> invalid()
    }
}

private fun JsonObject.studyState(): StudyState {
    exact("session_id", "phase", "elapsed_ms", "target_ms")
    val phaseName = string("phase")
    val phase = StudyPhase.entries.firstOrNull { it.wireName == phaseName } ?: invalid()
    val id = unsignedLong("session_id")
    val elapsed = integer("elapsed_ms")
    val target = integer("target_ms")
    if (phase == StudyPhase.IDLE || phase == StudyPhase.INTERRUPTED) {
        if (id != 0L || elapsed != 0 || target != 0) invalid()
    } else {
        if (id !in 1..MAX_DEVICE_COUNTER || target !in STUDY_DURATION_MS || elapsed !in 0..target) invalid()
    }
    return StudyState(id, phase, elapsed.toLong(), target.toLong())
}

private fun JsonObject.confirmation(includeState: Boolean): Confirmation {
    if (keys != if (includeState) confirmationFields + "state" else confirmationFields) invalid()
    val state = if (includeState) {
        val name = string("state")
        ConfirmationState.entries.firstOrNull { it.wireName == name } ?: invalid()
    } else ConfirmationState.PENDING
    val id = unsignedLong("id").takeIf { it in 1..MAX_DEVICE_COUNTER } ?: invalid()
    val epoch = integer("lease_epoch").takeIf { it > 0 } ?: invalid()
    val expires = integer("expires_in_ms")
    // A pending confirmation can report 0 ms left: the touch was accepted and the board is still storing.
    if (state == ConfirmationState.PENDING && expires !in 0..CONFIRMATION_TIMEOUT_MS ||
        state != ConfirmationState.PENDING && expires != 0
    ) invalid()
    return Confirmation(id, uuid("request_id"), epoch, expires, state)
}

private fun JsonObject.alertMode(key: String): AlertMode {
    val name = string(key)
    return AlertMode.entries.firstOrNull { it.wireName == name } ?: invalid()
}

private fun JsonObject.uuid(key: String) = string(key).takeIf(canonicalUuid::matches) ?: invalid()

private fun JsonObject.objectField(key: String) = this[key] as? JsonObject ?: invalid()

private fun JsonObject.exact(vararg fields: String): JsonObject = takeIf { keys == fields.toSet() } ?: invalid()

private inline fun <T> JsonObject.optional(key: String, parseValue: JsonObject.(String) -> T): T? =
    if (key in this) parseValue(this, key) else null

private fun JsonObject.number(key: String): Double =
    (this[key] as? JsonPrimitive)?.takeIf { !it.isString && numeric.matches(it.content) }
        ?.content?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: invalid()

private fun JsonObject.unsignedLong(key: String): Long =
    (this[key] as? JsonPrimitive)?.takeIf { !it.isString && unsigned.matches(it.content) }
        ?.content?.toLongOrNull() ?: invalid()
