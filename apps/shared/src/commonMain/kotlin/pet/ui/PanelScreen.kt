package pet.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import pet.device.DeviceFailure
import pet.history.EventKind
import pet.panel.PanelFeedback
import pet.panel.PanelPresenter
import pet.panel.PanelViewState
import pet.protocol.AlertMode
import pet.protocol.ErrorCode
import pet.protocol.Expression
import pet.protocol.PanelAction
import pet.protocol.StudyPhase
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PanelScreen(presenter: PanelPresenter, online: Boolean) {
    val view by presenter.state.collectAsState()
    val scope = rememberCoroutineScope()
    val snapshot = view.snapshot
    val study = snapshot?.study
    val enabled = online && study != null && view.readingError == null && !view.busy
    var threshold by remember(presenter) { mutableStateOf("") }
    var duration by remember(presenter) { mutableStateOf("25") }

    view.feedbackText()?.let {
        Text(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
    if (view.releaseUnconfirmed) Text("No se confirmó la liberación del permiso. El permiso vence en la mascota.")

    ScrollableContent {
        PanelCard("Estado de la mascota") {
            Text(when {
                view.readingError == DeviceFailure.TLS_IDENTITY -> "La identidad de la mascota cambió."
                !online || view.readingError == DeviceFailure.TRANSPORT -> "Sin conexión · últimos datos disponibles"
                view.readingError != null -> "No se pudo verificar el estado de la mascota."
                snapshot == null -> "Consultando el estado de la mascota…"
                else -> "Conectada · identidad verificada"
            })
            if (snapshot == null && online && view.readingError == null) LinearProgressIndicator()
            snapshot?.let {
                Text("Expresión · ${it.expression.label()}")
                val level = it.soundLevel
                if (level == null) Text("Nivel de sonido relativo · sin lectura")
                else {
                    Text("Nivel de sonido relativo · ${(level * 100).roundToInt()} %")
                    LinearProgressIndicator(progress = { level.toFloat() }, modifier = Modifier.fillMaxWidth())
                }
                it.soundThreshold?.let { threshold -> Text("Umbral activo · ${(threshold * 100).roundToInt()} %") }
                Text("Modo de aviso · ${when (it.alertMode) {
                    AlertMode.AUTO -> "automático"
                    AlertMode.MANUAL -> "manual"
                    null -> "sin datos"
                }}")
                if (study == null) Text("Esta versión de la mascota aún no informa los controles del panel.")
            }
        }

        PanelCard("Temporizador de estudio") {
            Text(study?.phase?.label() ?: "Sin datos de la sesión")
            if (study != null && study.targetMs > 0) {
                Text("${clock(study.elapsedMs)} / ${clock(study.targetMs)}")
                LinearProgressIndicator(
                    progress = { study.elapsedMs.toFloat() / study.targetMs },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            when (study?.phase) {
                StudyPhase.RUNNING, StudyPhase.PAUSED -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (study.phase == StudyPhase.RUNNING) {
                        Button(enabled = enabled, onClick = { scope.launch { presenter.act(PanelAction.PauseStudy) } }) {
                            Text("Pausar")
                        }
                    } else {
                        Button(enabled = enabled, onClick = { scope.launch { presenter.act(PanelAction.ResumeStudy) } }) {
                            Text("Reanudar")
                        }
                    }
                    OutlinedButton(enabled = enabled, onClick = { scope.launch { presenter.act(PanelAction.FinishStudy) } }) {
                        Text("Terminar")
                    }
                }
                else -> {
                    OutlinedTextField(
                        duration, { duration = it.take(3) }, enabled = enabled, singleLine = true,
                        label = { Text("Duración (1–120 minutos)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = view.feedback == PanelFeedback.INVALID_DURATION,
                    )
                    Button(enabled = enabled, onClick = { scope.launch { presenter.startStudy(duration) } }) {
                        Text("Iniciar estudio")
                    }
                }
            }
        }

        PanelCard("Umbral y avisos") {
            OutlinedTextField(
                threshold, { threshold = it.take(16) }, enabled = enabled, singleLine = true,
                label = { Text("Umbral relativo (> 0 y ≤ 1)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                isError = view.feedback == PanelFeedback.INVALID_THRESHOLD,
            )
            Button(enabled = enabled, onClick = { scope.launch { presenter.setThreshold(threshold) } }) {
                Text("Cambiar umbral")
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = enabled && snapshot?.alertMode == AlertMode.AUTO,
                    onClick = { scope.launch { presenter.act(PanelAction.SetAlert(AlertMode.MANUAL)) } },
                ) { Text("Activar aviso manual") }
                OutlinedButton(
                    enabled = enabled && snapshot?.alertMode == AlertMode.MANUAL,
                    onClick = { scope.launch { presenter.act(PanelAction.SetAlert(AlertMode.AUTO)) } },
                ) { Text("Volver a automático") }
            }
        }

        PanelCard("Historial · últimos eventos por arranque") {
            if (view.historyError) Text("No se pudo actualizar el historial.")
            if (view.history.none { it.events.isNotEmpty() || it.gaps.isNotEmpty() }) Text("Aún no hay eventos guardados.")
            for ((index, boot) in view.history.withIndex()) {
                if (index > 0) Text("Arranque anterior", style = MaterialTheme.typography.titleSmall)
                for (gap in boot.gaps) {
                    Text("Brecha de historial · faltan los eventos ${gap.firstMissing} a ${gap.lastMissing}")
                }
                for (event in boot.events) Text("${clock(event.uptimeMs)} · ${event.kind.label(event.value)}")
            }
        }
    }
}

@Composable
private fun PanelCard(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

private fun PanelViewState.feedbackText(): String? = when (feedback) {
    PanelFeedback.SENDING -> "Enviando orden…"
    PanelFeedback.INVALID_THRESHOLD -> "Ingresa un umbral mayor que 0 y menor o igual a 1."
    PanelFeedback.INVALID_DURATION -> "Ingresa una duración entera de 1 a 120 minutos."
    PanelFeedback.WAITING_FOR_TOUCH -> when (val action = confirmationAction) {
        is PanelAction.SetAlert -> if (action.mode == AlertMode.MANUAL) {
            "Confirma en la mascota la activación del aviso manual."
        } else "Confirma en la mascota el retorno a automático."
        is PanelAction.SetConfig -> action.soundThreshold?.let {
            "Confirma en la mascota el cambio de umbral a ${it.toString().replace('.', ',')}."
        } ?: "Confirma en la mascota el cambio de configuración."
        else -> "Confirma en la mascota"
    }
    PanelFeedback.APPLIED -> "La mascota aplicó la orden."
    PanelFeedback.REJECTED -> when (rejection) {
        ErrorCode.BUSY -> "Otro cliente tiene el permiso de control."
        ErrorCode.WRONG_PHASE -> "La orden no corresponde a la fase de estudio actual."
        ErrorCode.CONFIRMATION_BUSY -> "Ya hay una confirmación pendiente en la mascota."
        ErrorCode.INVALID_MESSAGE -> "La mascota rechazó los valores de la orden."
        else -> "La mascota rechazó la orden."
    }
    PanelFeedback.CANCELLED -> "La confirmación se canceló."
    PanelFeedback.UNCONFIRMED -> "No se pudo confirmar el resultado de la orden."
    null -> null
}

private fun clock(milliseconds: Long): String =
    "${milliseconds / 60_000}:${(milliseconds / 1_000 % 60).toString().padStart(2, '0')}"

private fun StudyPhase.label() = when (this) {
    StudyPhase.IDLE -> "Sin sesión"
    StudyPhase.RUNNING -> "En curso"
    StudyPhase.PAUSED -> "En pausa"
    StudyPhase.FINISHED -> "Terminada"
    StudyPhase.INTERRUPTED -> "Interrumpida"
}

private fun Expression.label() = when (this) {
    Expression.IDLE -> "En reposo"
    Expression.HAPPY -> "Contenta"
    Expression.THINKING -> "Pensando"
    Expression.ALERT -> "Aviso"
}

private fun EventKind.label(value: Long) = when (this) {
    EventKind.TOUCH -> "Toque"
    EventKind.SOUND_REACTION -> "Reacción al sonido"
    EventKind.STUDY_CHANGED -> "Estudio · ${StudyPhase.entries.getOrNull(value.toInt())?.label() ?: "cambio de fase"}"
    EventKind.CONFIRMATION -> "Confirmación física"
    EventKind.CONFIG_CHANGED -> "Configuración cambiada"
    EventKind.ALERT_CHANGED -> if (value == 1L) "Aviso manual" else "Aviso automático"
}
