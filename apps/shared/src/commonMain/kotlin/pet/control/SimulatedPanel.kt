package pet.control

import pet.protocol.AlertMode
import pet.protocol.CONFIRMATION_TIMEOUT_MS
import pet.protocol.Confirmation
import pet.protocol.ConfirmationState
import pet.protocol.ErrorCode
import pet.protocol.PanelAction
import pet.protocol.PanelCommand
import pet.protocol.StudyPhase
import pet.protocol.StudyState

internal class SimulatedPanel {
    var study = StudyState(0, StudyPhase.IDLE, 0, 0)
        private set
    var alertMode = AlertMode.AUTO
        private set
    var confirmation: Confirmation? = null
        private set

    val soundThreshold: Double
        get() = checkNotNull(config.soundThreshold)

    private var lastTick = 0L
    private var config = PanelAction.SetConfig(0.5, 0.05, 1_500_000, 30, false)
    private var pending: PanelAction? = null
    private var deadline = 0L

    fun advance(now: Long, activeEpoch: Int?) {
        if (study.phase == StudyPhase.RUNNING) {
            val elapsed = (study.elapsedMs + (now - lastTick)).coerceAtMost(study.targetMs)
            study = study.copy(
                elapsedMs = elapsed,
                phase = if (elapsed == study.targetMs) StudyPhase.FINISHED else StudyPhase.RUNNING,
            )
        }
        lastTick = now
        if (pending != null) {
            val current = checkNotNull(confirmation)
            if (activeEpoch != current.leaseEpoch || now >= deadline) complete(ConfirmationState.CANCELLED)
            else confirmation = current.copy(expiresInMs = (deadline - now).toInt())
        }
    }

    fun apply(request: PanelCommand, now: Long): ErrorCode? {
        val action = request.action
        if (action is PanelAction.SetConfig && !validSoundConfig(action)) return ErrorCode.INVALID_MESSAGE
        // As in the firmware: while a protected configuration waits for the touch, no other configuration applies.
        if (action is PanelAction.SetConfig && pending is PanelAction.SetConfig) return ErrorCode.CONFIRMATION_BUSY
        if (action.requiresTouch) {
            if (pending != null) return ErrorCode.CONFIRMATION_BUSY
            val id = (confirmation?.id ?: 0) + 1
            pending = action
            deadline = now + CONFIRMATION_TIMEOUT_MS
            confirmation = Confirmation(id, request.header.requestId, request.leaseEpoch, CONFIRMATION_TIMEOUT_MS)
            return null
        }

        when (action) {
            is PanelAction.StartStudy -> {
                if (study.phase == StudyPhase.RUNNING || study.phase == StudyPhase.PAUSED) return ErrorCode.WRONG_PHASE
                study = StudyState(study.sessionId + 1, StudyPhase.RUNNING, 0, action.durationMs.toLong())
            }
            PanelAction.PauseStudy -> {
                if (study.phase != StudyPhase.RUNNING) return ErrorCode.WRONG_PHASE
                study = study.copy(phase = StudyPhase.PAUSED)
            }
            PanelAction.ResumeStudy -> {
                if (study.phase != StudyPhase.PAUSED) return ErrorCode.WRONG_PHASE
                study = study.copy(phase = StudyPhase.RUNNING)
            }
            PanelAction.FinishStudy -> {
                if (study.phase != StudyPhase.RUNNING && study.phase != StudyPhase.PAUSED) return ErrorCode.WRONG_PHASE
                study = study.copy(phase = StudyPhase.FINISHED)
            }
            is PanelAction.SetConfig -> saveConfig(action)
            is PanelAction.SetAlert -> error("Alert changes require confirmation")
        }
        return null
    }

    fun confirm() {
        when (val action = pending) {
            is PanelAction.SetConfig -> saveConfig(action)
            is PanelAction.SetAlert -> alertMode = action.mode
            else -> return
        }
        complete(ConfirmationState.APPLIED)
    }

    private fun complete(state: ConfirmationState) {
        confirmation = checkNotNull(confirmation).copy(state = state, expiresInMs = 0)
        pending = null
    }

    private fun validSoundConfig(action: PanelAction.SetConfig): Boolean =
        (action.soundThreshold ?: checkNotNull(config.soundThreshold)) >
            (action.soundHysteresis ?: checkNotNull(config.soundHysteresis))

    private fun saveConfig(action: PanelAction.SetConfig) {
        config = PanelAction.SetConfig(
            action.soundThreshold ?: config.soundThreshold,
            action.soundHysteresis ?: config.soundHysteresis,
            action.studyDefaultMs ?: config.studyDefaultMs,
            action.volumePct ?: config.volumePct,
            action.muted ?: config.muted,
        )
    }
}
