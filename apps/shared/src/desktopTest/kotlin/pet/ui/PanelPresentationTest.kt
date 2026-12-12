package pet.ui

import pet.device.DeviceFailure
import pet.panel.PanelFeedback
import pet.panel.PanelViewState
import pet.protocol.AlertMode
import pet.protocol.DeviceState
import pet.protocol.ErrorCode
import pet.protocol.Expression
import pet.protocol.PanelAction
import pet.protocol.StudyPhase
import pet.protocol.StudyState
import pet.ui.theme.PetGlyph
import pet.ui.theme.PetLinkStatus
import pet.ui.theme.PetMood
import pet.ui.theme.PetTone
import pet.ui.theme.clockText
import pet.ui.theme.glyph
import pet.ui.theme.label
import pet.ui.theme.percentText
import pet.ui.theme.soundLevelText
import pet.ui.theme.studyProgress
import pet.ui.theme.tone
import pet.ui.theme.toMood
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Mapeo de estado a chip, textos y tonos del rediseño. Solo presentación, sin red. */
class PanelPresentationTest {
    private val snapshot = DeviceState(
        bootId = "arranque",
        expression = Expression.IDLE,
        ownerClientId = null,
        leaseEpoch = 1,
        leaseRemainingMs = 0,
        uptimeMs = 1_000,
        study = StudyState(sessionId = 1, phase = StudyPhase.RUNNING, elapsedMs = 60_000, targetMs = 1_500_000),
        alertMode = AlertMode.AUTO,
        soundLevel = 0.2,
        soundThreshold = 0.6,
    )

    @Test
    fun linkStatusFollowsReadingState() {
        assertEquals(PetLinkStatus.CHECKING, panelLinkStatus(PanelViewState(), online = true))
        assertEquals(PetLinkStatus.CONNECTED, panelLinkStatus(PanelViewState(snapshot = snapshot), online = true))
        assertEquals(PetLinkStatus.OFFLINE, panelLinkStatus(PanelViewState(snapshot = snapshot), online = false))
        assertEquals(
            PetLinkStatus.OFFLINE,
            panelLinkStatus(PanelViewState(snapshot = snapshot, readingError = DeviceFailure.TRANSPORT), online = true),
        )
        assertEquals(
            PetLinkStatus.IDENTITY_CHANGED,
            panelLinkStatus(PanelViewState(snapshot = snapshot, readingError = DeviceFailure.TLS_IDENTITY), online = false),
        )
        assertEquals(
            PetLinkStatus.ERROR,
            panelLinkStatus(PanelViewState(snapshot = snapshot, readingError = DeviceFailure.INVALID_RESPONSE), online = true),
        )
    }

    @Test
    fun statusTextKeepsPreviousWording() {
        assertEquals("Consultando el estado de la mascota…", panelStatusText(PanelViewState(), online = true))
        assertEquals("Conectada · identidad verificada", panelStatusText(PanelViewState(snapshot = snapshot), online = true))
        assertEquals("Sin conexión · últimos datos disponibles", panelStatusText(PanelViewState(snapshot = snapshot), online = false))
        assertEquals(
            "La identidad de la mascota cambió.",
            panelStatusText(PanelViewState(readingError = DeviceFailure.TLS_IDENTITY), online = true),
        )
    }

    @Test
    fun controlsNeedOnlineStudyDataAndNoPendingOrder() {
        assertTrue(PanelViewState(snapshot = snapshot).controlsEnabled(online = true))
        assertFalse(PanelViewState(snapshot = snapshot).controlsEnabled(online = false))
        assertFalse(PanelViewState(snapshot = snapshot, busy = true).controlsEnabled(online = true))
        assertFalse(PanelViewState(snapshot = snapshot.copy(study = null)).controlsEnabled(online = true))
        assertFalse(
            PanelViewState(snapshot = snapshot, readingError = DeviceFailure.TRANSPORT).controlsEnabled(online = true),
        )
    }

    @Test
    fun feedbackToneMatchesOutcome() {
        fun tone(feedback: PanelFeedback?) = PanelViewState(feedback = feedback).feedbackTone()
        assertEquals(PetTone.SUCCESS, tone(PanelFeedback.APPLIED))
        assertEquals(PetTone.INFO, tone(PanelFeedback.WAITING_FOR_TOUCH))
        assertEquals(PetTone.INFO, tone(PanelFeedback.SENDING))
        assertEquals(PetTone.WARNING, tone(PanelFeedback.CANCELLED))
        assertEquals(PetTone.WARNING, tone(PanelFeedback.UNCONFIRMED))
        assertEquals(PetTone.DANGER, tone(PanelFeedback.REJECTED))
        assertEquals(PetTone.DANGER, tone(PanelFeedback.INVALID_DURATION))
        assertEquals(PetTone.NEUTRAL, tone(null))
    }

    @Test
    fun rejectionsKeepTheirOwnText() {
        fun text(code: ErrorCode) = PanelViewState(feedback = PanelFeedback.REJECTED, rejection = code).feedbackText()
        assertEquals("Otro equipo está controlando la mascota. Espera a que termine y vuelve a intentarlo.", text(ErrorCode.BUSY))
        assertEquals(
            "La orden no corresponde a la fase de estudio actual. Revisa el estado del temporizador.",
            text(ErrorCode.WRONG_PHASE),
        )
        assertEquals(
            "La mascota ya espera otra confirmación. Espera 15 s y vuelve a intentarlo.",
            text(ErrorCode.CONFIRMATION_BUSY),
        )
        // Un toque ahora aprobaría la confirmación pendiente, que puede ser de otro equipo.
        assertFalse(Regex("[Tt][oó]ca").containsMatchIn(text(ErrorCode.CONFIRMATION_BUSY)!!))
        assertNull(PanelViewState().feedbackText())
    }

    @Test
    fun cancelledOrderSaysItWasNotApplied() {
        val text = PanelViewState(feedback = PanelFeedback.CANCELLED).feedbackText()!!
        assertTrue(text.startsWith("La orden no se aplicó"), text)
        assertTrue("enviarla de nuevo" in text, text)
    }

    @Test
    fun pairingTextsMatchTheBoard() {
        // Firmware: el LED se enciende y hay 15 s (TOUCH_MS) para un toque al emparejar.
        val pairing = ConnectionStatus.PAIRING.label()
        assertTrue("LED" in pairing && "15 s" in pairing && "una vez" in pairing, pairing)
        assertTrue("15 s" in ConnectionStatus.CONFIRMATION_EXPIRED.label())
    }

    @Test
    fun touchRequestNamesTheOrder() {
        val waiting = PanelViewState(
            feedback = PanelFeedback.WAITING_FOR_TOUCH,
            confirmationAction = PanelAction.SetAlert(AlertMode.MANUAL),
        )
        assertEquals("Confirma en la mascota la activación del aviso manual.", waiting.feedbackText())
    }

    @Test
    fun connectionStatusMapsToChip() {
        assertEquals(PetLinkStatus.CONNECTED, ConnectionStatus.CONNECTED.toLinkStatus())
        assertEquals(PetLinkStatus.CHECKING, ConnectionStatus.RECONNECTING.toLinkStatus())
        assertEquals(PetLinkStatus.OFFLINE, ConnectionStatus.OFFLINE.toLinkStatus())
        assertEquals(PetLinkStatus.IDENTITY_CHANGED, ConnectionStatus.IDENTITY_CHANGED.toLinkStatus())
        assertEquals(PetLinkStatus.UNPAIRED, ConnectionStatus.FORGOTTEN.toLinkStatus())
        assertEquals(PetLinkStatus.ERROR, ConnectionStatus.ACCESS_DENIED.toLinkStatus())
        // Cada estado de conexión cae en algún chip (el `when` es exhaustivo, pero se deja constancia).
        ConnectionStatus.entries.forEach { it.toLinkStatus() }
    }

    @Test
    fun chipNeverReliesOnColorAlone() {
        val labels = PetLinkStatus.entries.map { it.label() }
        val glyphs = PetLinkStatus.entries.map { it.glyph() }
        assertEquals(labels.size, labels.toSet().size, "cada estado tiene su propio texto")
        assertEquals(glyphs.size, glyphs.toSet().size, "cada estado tiene su propio icono")
        assertEquals(PetTone.SUCCESS, PetLinkStatus.CONNECTED.tone())
        assertEquals(PetGlyph.LOCK, PetLinkStatus.IDENTITY_CHANGED.glyph())
    }

    @Test
    fun soundAndTimerTexts() {
        assertEquals("Sin lectura", soundLevelText(null))
        assertEquals("0 %", soundLevelText(0.0), "0 % es una lectura, no «Sin lectura»")
        assertEquals("42 %", soundLevelText(0.42))
        assertEquals("100 %", percentText(1.0))
        assertEquals("25:00", clockText(1_500_000))
        assertEquals("0:00", clockText(-5))
        assertEquals("9:05", clockText(545_000))
        assertEquals(0f, studyProgress(10, 0))
        assertEquals(0.5f, studyProgress(750_000, 1_500_000))
        assertEquals(1f, studyProgress(2_000_000, 1_500_000))
    }

    @Test
    fun expressionMapsToFace() {
        assertEquals(PetMood.REST, Expression.IDLE.toMood())
        assertEquals(PetMood.HAPPY, Expression.HAPPY.toMood())
        assertEquals(PetMood.THINKING, Expression.THINKING.toMood())
        assertEquals(PetMood.ALERT, Expression.ALERT.toMood())
        assertEquals("En reposo", PetMood.REST.label())
    }

    @Test
    fun studyPhaseLabels() {
        assertEquals("En pausa", StudyPhase.PAUSED.label())
        assertEquals("Terminada", StudyPhase.FINISHED.label())
    }
}
