package pet.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import pet.device.DeviceFailure
import pet.history.EventKind
import pet.history.HistoryEvent
import pet.panel.PanelFeedback
import pet.panel.PanelPresenter
import pet.panel.PanelViewState
import pet.protocol.AlertMode
import pet.protocol.ErrorCode
import pet.protocol.PanelAction
import pet.protocol.StudyPhase
import pet.ui.theme.ConfirmOnPetBanner
import pet.ui.theme.EmptyState
import pet.ui.theme.ErrorState
import pet.ui.theme.FeedbackBanner
import pet.ui.theme.PetCard
import pet.ui.theme.PetGlyph
import pet.ui.theme.PetIcon
import pet.ui.theme.PetLinkStatus
import pet.ui.theme.PetSection
import pet.ui.theme.PetTheme
import pet.ui.theme.PetTone
import pet.ui.theme.PrimaryButtonModifier
import pet.ui.theme.SoundMeter
import pet.ui.theme.StatusChip
import pet.ui.theme.StudyTimerRing
import pet.ui.theme.clockText
import pet.ui.theme.toMood

/** Pestañas de la navegación inferior del panel. */
enum class PanelTab(val label: String, val glyph: PetGlyph) {
    HOME("Inicio", PetGlyph.HOME),
    STUDY("Estudio", PetGlyph.TIMER),
    HISTORY("Historial", PetGlyph.HISTORY),
    CONNECTION("Conexión", PetGlyph.LINK),
}

/**
 * Texto que se está escribiendo en «Umbral» y «Duración». Vive sobre las pestañas para que
 * cambiar de pestaña no lo borre, y se guarda con el estado de la Activity (rotación).
 */
@Stable
class PanelForm(threshold: String = "", duration: String = DEFAULT_DURATION) {
    var threshold by mutableStateOf(threshold)
    var duration by mutableStateOf(duration)

    companion object {
        const val DEFAULT_DURATION = "25"
        val Saver: Saver<PanelForm, Any> = Saver(
            save = { listOf(it.threshold, it.duration) },
            restore = { saved -> (saved as List<*>).let { PanelForm(it[0] as String, it[1] as String) } },
        )
    }
}

/** Un formulario por [key]: con la misma clave que antes (el presentador), otra mascota empieza vacía. */
@Composable
fun rememberPanelForm(key: Any?): PanelForm = rememberSaveable(key, saver = PanelForm.Saver) { PanelForm() }

/**
 * Envoltorio con estado: conecta [PanelPresenter] con [PanelContent]. No agrega lógica;
 * cada acción llama al mismo método del presentador que llamaba la pantalla anterior.
 */
@Composable
internal fun PanelScreen(
    presenter: PanelPresenter,
    online: Boolean,
    tab: PanelTab,
    onTabChange: (PanelTab) -> Unit,
    onLogout: () -> Unit,
    connectionTab: @Composable () -> Unit,
) {
    val view by presenter.state.collectAsState()
    val scope = rememberCoroutineScope()
    PanelContent(
        view = view,
        online = online,
        tab = tab,
        onTabChange = onTabChange,
        onAction = { action -> scope.launch { presenter.act(action) } },
        onStartStudy = { minutes -> scope.launch { presenter.startStudy(minutes) } },
        onSetThreshold = { value -> scope.launch { presenter.setThreshold(value) } },
        onLogout = onLogout,
        connectionTab = connectionTab,
        form = rememberPanelForm(presenter),
    )
}

/**
 * Panel sin estado de negocio: todo sale de [view] y [online]. El texto de los campos está
 * en [form]. Es lo que muestra la galería de estados.
 */
@Composable
fun PanelContent(
    view: PanelViewState,
    online: Boolean,
    tab: PanelTab,
    onTabChange: (PanelTab) -> Unit,
    onAction: (PanelAction) -> Unit,
    onStartStudy: (String) -> Unit,
    onSetThreshold: (String) -> Unit,
    onLogout: (() -> Unit)? = null,
    connectionTab: @Composable () -> Unit = {},
    form: PanelForm = rememberPanelForm(Unit),
) {
    val status = panelLinkStatus(view, online)
    Scaffold(
        topBar = { PanelHeader(status, onLogout) },
        bottomBar = {
            NavigationBar {
                for (item in PanelTab.entries) {
                    NavigationBarItem(
                        selected = item == tab,
                        onClick = { onTabChange(item) },
                        icon = { PetIcon(item.glyph, contentDescription = null) },
                        // Con texto al 200 % la etiqueta se corta, pero el lector la lee completa.
                        label = { Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        },
    ) { padding ->
        PanelBody(view, online, tab, padding, form, onAction, onStartStudy, onSetThreshold, connectionTab)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PanelHeader(status: PetLinkStatus, onLogout: (() -> Unit)?) {
    val spacing = PetTheme.spacing
    Surface(color = MaterialTheme.colorScheme.background) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = spacing.lg, end = spacing.xs, top = spacing.sm, bottom = spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            // Con letra grande el chip baja bajo el nombre; cerrar sesión queda siempre a la derecha.
            FlowRow(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Pet IoT", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                StatusChip(status)
            }
            if (onLogout != null) {
                IconButton(onClick = onLogout) { PetIcon(PetGlyph.LOGOUT, contentDescription = "Cerrar sesión") }
            }
        }
    }
}

@Composable
private fun PanelBody(
    view: PanelViewState,
    online: Boolean,
    tab: PanelTab,
    padding: PaddingValues,
    form: PanelForm,
    onAction: (PanelAction) -> Unit,
    onStartStudy: (String) -> Unit,
    onSetThreshold: (String) -> Unit,
    connectionTab: @Composable () -> Unit,
) {
    val spacing = PetTheme.spacing
    // Con edge-to-edge la ventana no se encoge al abrir el teclado: se resta su alto aquí
    // (descontando la barra inferior que ya cubre) para que «Umbral» y su botón queden a la vista.
    Column(
        Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = spacing.lg, vertical = spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.lg),
    ) {
        // Avisos arriba en todas las pestañas: la respuesta a una orden se ve desde cualquiera.
        PanelNotices(view)
        when (tab) {
            PanelTab.HOME -> HomeTab(view, online, form, onAction, onSetThreshold)
            PanelTab.STUDY -> StudyTab(view, online, form, onAction, onStartStudy)
            PanelTab.HISTORY -> HistoryTab(view)
            PanelTab.CONNECTION -> Column(
                Modifier.widthIn(max = spacing.contentMaxWidth).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(spacing.md),
            ) { connectionTab() }
        }
    }
}

@Composable
private fun PanelNotices(view: PanelViewState) {
    val text = view.feedbackText()
    if (text != null) {
        if (view.feedback == PanelFeedback.WAITING_FOR_TOUCH) ConfirmOnPetBanner(text)
        else FeedbackBanner(text, view.feedbackTone())
    }
    if (view.releaseUnconfirmed) {
        FeedbackBanner("No se confirmó la liberación del permiso. El permiso vencerá por sí solo en la mascota; no hace falta hacer nada.", PetTone.WARNING)
    }
}

/** Habilita las órdenes solo con enlace, datos del panel y sin otra orden en curso (igual que antes). */
internal fun PanelViewState.controlsEnabled(online: Boolean): Boolean =
    online && snapshot?.study != null && readingError == null && !busy

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeTab(
    view: PanelViewState,
    online: Boolean,
    form: PanelForm,
    onAction: (PanelAction) -> Unit,
    onSetThreshold: (String) -> Unit,
) {
    val spacing = PetTheme.spacing
    val snapshot = view.snapshot
    val enabled = view.controlsEnabled(online)

    PetCard(
        mood = snapshot?.expression?.toMood(),
        status = panelLinkStatus(view, online),
        caption = panelStatusText(view, online),
    )
    if (snapshot == null && online && view.readingError == null) {
        LinearProgressIndicator(Modifier.widthIn(max = spacing.contentMaxWidth).fillMaxWidth())
    }
    if (snapshot != null && snapshot.study == null) {
        FeedbackBanner("Esta versión de la mascota aún no informa los controles del panel.", PetTone.INFO)
    }

    PetSection("Sonido y avisos") {
        // Siempre visible: sin datos dice «Sin lectura», que no es lo mismo que «0 %».
        SoundMeter(snapshot?.soundLevel, snapshot?.soundThreshold)
        Text("Modo de aviso: ${alertModeText(snapshot?.alertMode)}", style = MaterialTheme.typography.bodyLarge)
        HorizontalDivider()
        OutlinedTextField(
            value = form.threshold,
            onValueChange = { form.threshold = it.take(16) },
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            singleLine = true,
            label = { Text("Umbral relativo (> 0 y ≤ 1)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            isError = view.feedback == PanelFeedback.INVALID_THRESHOLD,
        )
        Button(enabled = enabled, onClick = { onSetThreshold(form.threshold) }, modifier = PrimaryButtonModifier) {
            Text("Cambiar umbral")
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            OutlinedButton(
                enabled = enabled && snapshot?.alertMode == AlertMode.AUTO,
                onClick = { onAction(PanelAction.SetAlert(AlertMode.MANUAL)) },
                modifier = Modifier.heightIn(min = spacing.touchTarget),
            ) { Text("Activar aviso manual") }
            OutlinedButton(
                enabled = enabled && snapshot?.alertMode == AlertMode.MANUAL,
                onClick = { onAction(PanelAction.SetAlert(AlertMode.AUTO)) },
                modifier = Modifier.heightIn(min = spacing.touchTarget),
            ) { Text("Volver a automático") }
        }
        Text(
            "Cambiar el umbral o el aviso pide un toque en el sensor de la mascota.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StudyTab(
    view: PanelViewState,
    online: Boolean,
    form: PanelForm,
    onAction: (PanelAction) -> Unit,
    onStartStudy: (String) -> Unit,
) {
    val spacing = PetTheme.spacing
    val study = view.snapshot?.study
    val enabled = view.controlsEnabled(online)

    PetSection("Temporizador de estudio") {
        when {
            study == null -> EmptyState(
                "Sin datos de la sesión",
                if (online) "La mascota todavía no informa el temporizador." else "Sin conexión con la mascota.",
                glyph = PetGlyph.TIMER,
            )
            study.targetMs > 0 -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                StudyTimerRing(study.elapsedMs, study.targetMs, study.phase.label())
            }
            else -> EmptyState(study.phase.label(), "Elige la duración e inicia una sesión.", glyph = PetGlyph.TIMER)
        }
        if (study != null && (study.phase == StudyPhase.RUNNING || study.phase == StudyPhase.PAUSED)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                if (study.phase == StudyPhase.RUNNING) {
                    Button(
                        enabled = enabled,
                        onClick = { onAction(PanelAction.PauseStudy) },
                        modifier = Modifier.heightIn(min = spacing.touchTarget),
                    ) {
                        PetIcon(PetGlyph.PAUSE, contentDescription = null, size = 18.dp)
                        Text("Pausar", Modifier.padding(start = spacing.sm))
                    }
                } else {
                    Button(
                        enabled = enabled,
                        onClick = { onAction(PanelAction.ResumeStudy) },
                        modifier = Modifier.heightIn(min = spacing.touchTarget),
                    ) { Text("Reanudar") }
                }
                OutlinedButton(
                    enabled = enabled,
                    onClick = { onAction(PanelAction.FinishStudy) },
                    modifier = Modifier.heightIn(min = spacing.touchTarget),
                ) { Text("Terminar") }
            }
        } else {
            OutlinedTextField(
                value = form.duration,
                onValueChange = { form.duration = it.take(3) },
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
                singleLine = true,
                label = { Text("Duración (1–120 minutos)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = view.feedback == PanelFeedback.INVALID_DURATION,
            )
            Button(enabled = enabled, onClick = { onStartStudy(form.duration) }, modifier = PrimaryButtonModifier) {
                Text("Iniciar estudio")
            }
        }
    }
}

@Composable
private fun HistoryTab(view: PanelViewState) {
    val spacing = PetTheme.spacing
    PetSection("Historial por arranque") {
        if (view.historyError) {
            ErrorState("No se pudo actualizar el historial.", "Se muestran los últimos eventos guardados en esta app.")
        }
        if (view.history.none { it.events.isNotEmpty() || it.gaps.isNotEmpty() }) {
            EmptyState("Aún no hay eventos guardados.", "Los toques, avisos y sesiones de estudio aparecen aquí.")
        } else {
            for ((index, boot) in view.history.withIndex()) {
                Text(
                    if (index == 0) "Arranque actual" else "Arranque anterior",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() },
                )
                for (gap in boot.gaps) {
                    FeedbackBanner(
                        "Brecha de historial: faltan los eventos ${gap.firstMissing} a ${gap.lastMissing}",
                        PetTone.WARNING,
                    )
                }
                for (event in boot.events) HistoryRow(event)
                if (index < view.history.lastIndex) HorizontalDivider(Modifier.padding(vertical = spacing.xs))
            }
        }
    }
}

@Composable
private fun HistoryRow(event: HistoryEvent) {
    val spacing = PetTheme.spacing
    Row(
        Modifier.fillMaxWidth().heightIn(min = spacing.touchTarget).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        PetIcon(event.kind.glyph(), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(event.kind.label(event.value), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(clockText(event.uptimeMs), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Resume el enlace para el chip, con el mismo orden de prioridad que el texto de estado anterior. */
internal fun panelLinkStatus(view: PanelViewState, online: Boolean): PetLinkStatus = when {
    view.readingError == DeviceFailure.TLS_IDENTITY -> PetLinkStatus.IDENTITY_CHANGED
    !online || view.readingError == DeviceFailure.TRANSPORT -> PetLinkStatus.OFFLINE
    view.readingError != null -> PetLinkStatus.ERROR
    view.snapshot == null -> PetLinkStatus.CHECKING
    else -> PetLinkStatus.CONNECTED
}

/** Frase completa bajo la mascota: los mismos textos de la versión anterior. */
internal fun panelStatusText(view: PanelViewState, online: Boolean): String = when (panelLinkStatus(view, online)) {
    PetLinkStatus.IDENTITY_CHANGED -> "La identidad de la mascota cambió."
    PetLinkStatus.OFFLINE -> "Sin conexión · últimos datos disponibles"
    PetLinkStatus.ERROR -> "No se pudo verificar el estado de la mascota."
    PetLinkStatus.CHECKING -> "Consultando el estado de la mascota…"
    PetLinkStatus.CONNECTED, PetLinkStatus.UNPAIRED -> "Conectada · identidad verificada"
}

internal fun alertModeText(mode: AlertMode?): String = when (mode) {
    AlertMode.AUTO -> "automático"
    AlertMode.MANUAL -> "manual"
    null -> "sin datos"
}

internal fun PanelViewState.feedbackText(): String? = when (feedback) {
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
        ErrorCode.BUSY -> "Otro equipo está controlando la mascota. Espera a que termine y vuelve a intentarlo."
        ErrorCode.WRONG_PHASE -> "La orden no corresponde a la fase de estudio actual. Revisa el estado del temporizador."
        ErrorCode.CONFIRMATION_BUSY -> "La mascota ya espera otra confirmación. Espera 15 s y vuelve a intentarlo."
        ErrorCode.INVALID_MESSAGE -> "La mascota rechazó los valores de la orden. Revisa lo que escribiste."
        else -> "La mascota rechazó la orden. Vuelve a intentarlo."
    }
    PanelFeedback.CANCELLED -> "La orden no se aplicó: no se tocó el sensor a tiempo o se canceló. Puedes enviarla de nuevo."
    PanelFeedback.UNCONFIRMED -> "No se supo si la mascota aplicó la orden. Revisa su estado antes de repetirla."
    null -> null
}

/** Tono del aviso de una orden: éxito, espera, advertencia o error. */
internal fun PanelViewState.feedbackTone(): PetTone = when (feedback) {
    PanelFeedback.APPLIED -> PetTone.SUCCESS
    PanelFeedback.SENDING, PanelFeedback.WAITING_FOR_TOUCH -> PetTone.INFO
    PanelFeedback.CANCELLED, PanelFeedback.UNCONFIRMED -> PetTone.WARNING
    PanelFeedback.INVALID_THRESHOLD, PanelFeedback.INVALID_DURATION, PanelFeedback.REJECTED -> PetTone.DANGER
    null -> PetTone.NEUTRAL
}

internal fun StudyPhase.label(): String = when (this) {
    StudyPhase.IDLE -> "Sin sesión"
    StudyPhase.RUNNING -> "En curso"
    StudyPhase.PAUSED -> "En pausa"
    StudyPhase.FINISHED -> "Terminada"
    StudyPhase.INTERRUPTED -> "Interrumpida"
}

internal fun EventKind.label(value: Long): String = when (this) {
    EventKind.TOUCH -> "Toque"
    EventKind.SOUND_REACTION -> "Reacción al sonido"
    EventKind.STUDY_CHANGED -> "Estudio · ${StudyPhase.entries.getOrNull(value.toInt())?.label() ?: "cambio de fase"}"
    EventKind.CONFIRMATION -> "Confirmación física"
    EventKind.CONFIG_CHANGED -> "Configuración cambiada"
    EventKind.ALERT_CHANGED -> if (value == 1L) "Aviso manual" else "Aviso automático"
}

private fun EventKind.glyph(): PetGlyph = when (this) {
    EventKind.TOUCH, EventKind.CONFIRMATION -> PetGlyph.TOUCH
    EventKind.SOUND_REACTION -> PetGlyph.SOUND
    EventKind.STUDY_CHANGED -> PetGlyph.TIMER
    EventKind.CONFIG_CHANGED -> PetGlyph.CHECK
    EventKind.ALERT_CHANGED -> PetGlyph.WARNING
}
