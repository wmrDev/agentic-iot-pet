package pet.gallery

import pet.device.DeviceFailure
import pet.history.EventGap
import pet.history.EventKind
import pet.history.HistoryEvent
import pet.panel.PanelFeedback
import pet.panel.PanelHistory
import pet.panel.PanelViewState
import pet.protocol.AlertMode
import pet.protocol.DeviceState
import pet.protocol.ErrorCode
import pet.protocol.Expression
import pet.protocol.PanelAction
import pet.protocol.StudyPhase
import pet.protocol.StudyState
import pet.ui.PanelTab

/**
 * Estados de muestra del panel. Todo es inventado: no hay placa, red ni credenciales.
 * Los identificadores son de ejemplo y no corresponden a ningún dispositivo real.
 */
data class Sample(
    val key: String,
    val title: String,
    val view: PanelViewState,
    val online: Boolean = true,
    val tab: PanelTab = PanelTab.HOME,
)

private const val BOOT = "arranque-muestra-2"
private const val MINUTE = 60_000L

private fun snapshot(
    expression: Expression = Expression.IDLE,
    study: StudyState? = StudyState(sessionId = 7, phase = StudyPhase.IDLE, elapsedMs = 0, targetMs = 0),
    alertMode: AlertMode? = AlertMode.AUTO,
    soundLevel: Double? = 0.18,
    soundThreshold: Double? = 0.6,
) = DeviceState(
    bootId = BOOT,
    expression = expression,
    ownerClientId = null,
    leaseEpoch = 3,
    leaseRemainingMs = 0,
    uptimeMs = 42 * MINUTE,
    study = study,
    alertMode = alertMode,
    soundLevel = soundLevel,
    soundThreshold = soundThreshold,
)

private fun running(elapsedMin: Long = 9) =
    StudyState(sessionId = 7, phase = StudyPhase.RUNNING, elapsedMs = elapsedMin * MINUTE + 25_000, targetMs = 25 * MINUTE)

private val history = listOf(
    PanelHistory(
        BOOT,
        events = listOf(
            HistoryEvent(sequence = 14, uptimeMs = 41 * MINUTE + 12_000, kind = EventKind.TOUCH, value = 0),
            HistoryEvent(sequence = 13, uptimeMs = 33 * MINUTE, kind = EventKind.STUDY_CHANGED, value = 1),
            HistoryEvent(sequence = 12, uptimeMs = 32 * MINUTE + 40_000, kind = EventKind.CONFIRMATION, value = 0),
            HistoryEvent(sequence = 11, uptimeMs = 32 * MINUTE + 30_000, kind = EventKind.ALERT_CHANGED, value = 1),
            HistoryEvent(sequence = 10, uptimeMs = 20 * MINUTE + 5_000, kind = EventKind.SOUND_REACTION, value = 0),
        ),
        gaps = emptyList(),
    ),
)

private val historyWithGap = listOf(
    history.first(),
    PanelHistory(
        "arranque-muestra-1",
        events = listOf(
            HistoryEvent(sequence = 9, uptimeMs = 58 * MINUTE, kind = EventKind.STUDY_CHANGED, value = 3),
            HistoryEvent(sequence = 3, uptimeMs = 4 * MINUTE, kind = EventKind.CONFIG_CHANGED, value = 0),
        ),
        gaps = listOf(EventGap(deviceId = "mascota-muestra", bootId = "arranque-muestra-1", firstMissing = 4, lastMissing = 8)),
    ),
)

private fun rejected(code: ErrorCode, tab: PanelTab, key: String, title: String) = Sample(
    key, title,
    PanelViewState(snapshot = snapshot(Expression.ALERT, running()), history = history, feedback = PanelFeedback.REJECTED, rejection = code),
    tab = tab,
)

val samples: List<Sample> = listOf(
    Sample("01-cargando", "Cargando", PanelViewState()),
    Sample(
        "02-conectada-en-curso", "Conectada con sesión en curso",
        PanelViewState(snapshot = snapshot(Expression.THINKING, running(), soundLevel = 0.42), history = history),
        tab = PanelTab.STUDY,
    ),
    Sample(
        "03-inicio-conectada", "Inicio conectada",
        PanelViewState(snapshot = snapshot(Expression.HAPPY, running(), soundLevel = 0.42), history = history),
    ),
    Sample(
        "04-en-pausa", "En pausa",
        PanelViewState(snapshot = snapshot(Expression.IDLE, running().copy(phase = StudyPhase.PAUSED)), history = history),
        tab = PanelTab.STUDY,
    ),
    Sample(
        "05-terminada", "Terminada",
        PanelViewState(
            snapshot = snapshot(Expression.HAPPY, StudyState(7, StudyPhase.FINISHED, 25 * MINUTE, 25 * MINUTE)),
            history = history,
        ),
        tab = PanelTab.STUDY,
    ),
    Sample(
        "06-sin-conexion", "Sin conexión",
        PanelViewState(snapshot = snapshot(Expression.IDLE, running()), history = history, readingError = DeviceFailure.TRANSPORT),
        online = false,
    ),
    Sample(
        "07-identidad-cambiada", "Identidad cambiada",
        PanelViewState(snapshot = snapshot(Expression.IDLE, running()), history = history, readingError = DeviceFailure.TLS_IDENTITY),
    ),
    Sample(
        "08-esperando-toque", "Esperando toque",
        PanelViewState(
            snapshot = snapshot(Expression.THINKING, running()),
            history = history,
            busy = true,
            feedback = PanelFeedback.WAITING_FOR_TOUCH,
            confirmationAction = PanelAction.SetAlert(AlertMode.MANUAL),
        ),
    ),
    Sample(
        "09-orden-aplicada", "Orden aplicada",
        PanelViewState(
            snapshot = snapshot(Expression.HAPPY, running(), alertMode = AlertMode.MANUAL),
            history = history,
            feedback = PanelFeedback.APPLIED,
        ),
    ),
    rejected(ErrorCode.BUSY, PanelTab.HOME, "10-rechazada-busy", "Rechazada: BUSY"),
    rejected(ErrorCode.WRONG_PHASE, PanelTab.STUDY, "11-rechazada-wrong-phase", "Rechazada: WRONG_PHASE"),
    rejected(ErrorCode.CONFIRMATION_BUSY, PanelTab.HOME, "12-rechazada-confirmation-busy", "Rechazada: CONFIRMATION_BUSY"),
    Sample(
        "13-cancelada", "Cancelada",
        PanelViewState(snapshot = snapshot(Expression.IDLE, running()), history = history, feedback = PanelFeedback.CANCELLED),
    ),
    Sample(
        "14-sin-confirmar", "Sin confirmar",
        PanelViewState(
            snapshot = snapshot(Expression.IDLE, running()),
            history = history,
            feedback = PanelFeedback.UNCONFIRMED,
            releaseUnconfirmed = true,
        ),
    ),
    Sample("15-historial-vacio", "Historial vacío", PanelViewState(snapshot = snapshot()), tab = PanelTab.HISTORY),
    Sample(
        "16-historial-con-brecha", "Historial con brecha",
        PanelViewState(snapshot = snapshot(), history = historyWithGap),
        tab = PanelTab.HISTORY,
    ),
    Sample(
        "17-historial-con-error", "Historial con error",
        PanelViewState(snapshot = snapshot(), history = history, historyError = true),
        tab = PanelTab.HISTORY,
    ),
    Sample(
        "18-sonido-sin-lectura", "Sonido sin lectura",
        PanelViewState(snapshot = snapshot(Expression.IDLE, soundLevel = null), history = history),
    ),
    Sample(
        "18b-sonido-cero", "Sonido en 0 % (lectura real, no «Sin lectura»)",
        PanelViewState(snapshot = snapshot(Expression.IDLE, soundLevel = 0.0), history = history),
    ),
    Sample(
        "19-placa-sin-panel", "Placa sin controles del panel",
        PanelViewState(snapshot = snapshot(study = null, alertMode = null, soundLevel = null, soundThreshold = null)),
    ),
    Sample(
        "20-umbral-invalido", "Umbral inválido",
        PanelViewState(snapshot = snapshot(), history = history, feedback = PanelFeedback.INVALID_THRESHOLD),
    ),
)
