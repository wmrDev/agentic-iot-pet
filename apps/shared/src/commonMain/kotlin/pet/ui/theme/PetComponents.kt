package pet.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Componentes del design system. No conocen presentadores ni red: reciben valores ya
// listos y avisan con lambdas. Así se pueden mostrar en la galería sin placa.

/** Chip de estado del enlace con la mascota. Icono + texto: el color no es la única señal. */
@Composable
fun StatusChip(status: PetLinkStatus, modifier: Modifier = Modifier) {
    val tone = PetTheme.colors.of(status.tone())
    Surface(
        modifier = modifier.heightIn(min = 32.dp),
        shape = CircleShape,
        color = tone.container,
        contentColor = tone.content,
    ) {
        Row(
            Modifier.padding(horizontal = PetTheme.spacing.md, vertical = PetTheme.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PetTheme.spacing.sm),
        ) {
            PetIcon(status.glyph(), contentDescription = null, size = 18.dp)
            Text(status.label(), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * Tarjeta con título de sección. El título se marca como encabezado para la navegación por lector.
 * Si el título y [trailing] no caben en una línea (letra grande, pantalla angosta), [trailing]
 * baja a la línea siguiente en vez de partir el título a mitad de palabra.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PetSection(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val spacing = PetTheme.spacing
    Card(
        modifier = modifier.widthIn(max = spacing.contentMaxWidth).fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(spacing.lg), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                trailing?.invoke()
            }
            content()
        }
    }
}

/** Tarjeta de la mascota: la cara dibujada, su expresión en texto y el chip de estado. */
@Composable
fun PetCard(
    mood: PetMood?,
    status: PetLinkStatus,
    modifier: Modifier = Modifier,
    caption: String? = null,
) {
    PetSection("Tu mascota", modifier, trailing = { StatusChip(status) }) {
        PetFace(mood ?: PetMood.REST, Modifier.fillMaxWidth())
        Text(
            if (mood == null) "Expresión sin datos" else "Expresión: ${mood.label().lowercase()}",
            style = MaterialTheme.typography.bodyLarge,
        )
        caption?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Temporizador circular de estudio. El anillo muestra el avance; el texto central, el tiempo.
 * Para lectores de pantalla expone una barra de progreso con el tiempo en palabras.
 */
@Composable
fun StudyTimerRing(
    elapsedMs: Long,
    targetMs: Long,
    phaseLabel: String,
    modifier: Modifier = Modifier,
    diameter: Dp = 200.dp,
) {
    val progress = studyProgress(elapsedMs, targetMs)
    val track = MaterialTheme.colorScheme.surfaceVariant
    val accent = MaterialTheme.colorScheme.secondary
    Box(
        modifier
            .size(diameter)
            .clearAndSetSemantics {
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                stateDescription = "$phaseLabel. ${clockText(elapsedMs)} de ${clockText(targetMs)}"
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(diameter)) {
            val width = size.minDimension * 0.08f
            val inset = width / 2
            val arcSize = Size(size.width - width, size.height - width)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(width))
            if (progress > 0f) {
                drawArc(accent, -90f, 360f * progress, false, Offset(inset, inset), arcSize, style = Stroke(width, cap = StrokeCap.Round))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(clockText(elapsedMs), style = MaterialTheme.typography.displaySmall)
            Text(
                if (targetMs > 0) "de ${clockText(targetMs)}" else "sin duración",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(phaseLabel, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * Medidor del nivel de sonido relativo (0 a 1). Con `level == null` muestra «Sin lectura»
 * en vez de una barra vacía, para no confundir «silencio» con «sin datos».
 */
@Composable
fun SoundMeter(level: Double?, threshold: Double?, modifier: Modifier = Modifier) {
    val spacing = PetTheme.spacing
    val track = MaterialTheme.colorScheme.surfaceVariant
    val fill = MaterialTheme.colorScheme.secondary
    val mark = MaterialTheme.colorScheme.onSurface
    Column(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            if (level != null) progressBarRangeInfo = ProgressBarRangeInfo(level.toFloat().coerceIn(0f, 1f), 0f..1f)
            stateDescription = soundLevelText(level)
        },
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            PetIcon(PetGlyph.SOUND, contentDescription = null, size = 20.dp)
            Text("Sonido relativo", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(soundLevelText(level), style = MaterialTheme.typography.titleMedium)
        }
        if (level != null) {
            Canvas(Modifier.fillMaxWidth().height(12.dp)) {
                val radius = CornerRadius(size.height / 2)
                drawRoundRect(track, cornerRadius = radius)
                val value = level.toFloat().coerceIn(0f, 1f)
                if (value > 0f) drawRoundRect(fill, size = Size(size.width * value, size.height), cornerRadius = radius)
                threshold?.let {
                    // Marca vertical del umbral: se ve aunque no se distinga el color.
                    val x = size.width * it.toFloat().coerceIn(0f, 1f)
                    drawLine(mark, Offset(x, -size.height * 0.4f), Offset(x, size.height * 1.4f), strokeWidth = 3.dp.toPx())
                }
            }
        }
        Text(
            threshold?.let { "Umbral de aviso: ${percentText(it)}" } ?: "Sin umbral informado",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Aviso «Confirma en la mascota». Deja claro que la app espera un toque físico en el
 * sensor de la placa y que no puede confirmar por su cuenta. Se anuncia como región viva.
 */
@Composable
fun ConfirmOnPetBanner(message: String, modifier: Modifier = Modifier) {
    val tone = PetTheme.colors.info
    val spacing = PetTheme.spacing
    Surface(
        modifier = modifier.widthIn(max = spacing.contentMaxWidth).fillMaxWidth()
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.medium,
        color = tone.container,
        contentColor = tone.content,
        border = BorderStroke(2.dp, tone.accent),
    ) {
        Row(Modifier.padding(spacing.lg), horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
            PetIcon(PetGlyph.TOUCH, contentDescription = null, size = 32.dp)
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text("Confirma en la mascota", style = MaterialTheme.typography.titleMedium)
                Text(message, style = MaterialTheme.typography.bodyLarge)
                Text(
                    "El LED de la mascota parpadea: toca el sensor una vez antes de 15 s. La app no puede confirmarlo por ti.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/** Mensaje de resultado o aviso breve, con tono, icono y región viva para el lector. */
@Composable
fun FeedbackBanner(text: String, tone: PetTone, modifier: Modifier = Modifier, glyph: PetGlyph = tone.glyph()) {
    val colors = PetTheme.colors.of(tone)
    val spacing = PetTheme.spacing
    Surface(
        modifier = modifier.widthIn(max = spacing.contentMaxWidth).fillMaxWidth()
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.medium,
        color = colors.container,
        contentColor = colors.content,
    ) {
        Row(
            Modifier.padding(horizontal = spacing.lg, vertical = spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            PetIcon(glyph, contentDescription = null, size = 22.dp)
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/**
 * Estado vacío o de error de una sección. `action` es opcional; cuando existe, su botón
 * cumple el área táctil mínima.
 */
@Composable
fun EmptyState(
    title: String,
    body: String?,
    modifier: Modifier = Modifier,
    glyph: PetGlyph = PetGlyph.HISTORY,
    tone: PetTone = PetTone.NEUTRAL,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val spacing = PetTheme.spacing
    val colors = PetTheme.colors.of(tone)
    Column(
        modifier.fillMaxWidth().padding(vertical = spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Surface(shape = CircleShape, color = colors.container, contentColor = colors.content) {
            PetIcon(glyph, contentDescription = null, modifier = Modifier.padding(spacing.md), size = 28.dp)
        }
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        body?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (actionLabel != null && onAction != null) {
            OutlinedButton(onClick = onAction, modifier = Modifier.heightIn(min = spacing.touchTarget)) { Text(actionLabel) }
        }
    }
}

/** Estado de error de una sección: mismo patrón que el vacío, con tono de peligro. */
@Composable
fun ErrorState(
    title: String,
    body: String?,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) = EmptyState(title, body, modifier, PetGlyph.WARNING, PetTone.DANGER, actionLabel, onAction)

/** Botón principal de pantalla completa: alto mínimo de 48 dp y ancho acotado. */
internal val PrimaryButtonModifier: Modifier
    @Composable get() = Modifier.heightIn(min = PetTheme.spacing.touchTarget).widthIn(max = PetTheme.spacing.contentMaxWidth).fillMaxWidth()

/** Glifo por defecto de cada tono, para que el icono refuerce lo que dice el color. */
fun PetTone.glyph(): PetGlyph = when (this) {
    PetTone.NEUTRAL -> PetGlyph.CLOCK
    PetTone.INFO -> PetGlyph.CLOCK
    PetTone.SUCCESS -> PetGlyph.CHECK
    PetTone.WARNING -> PetGlyph.WARNING
    PetTone.DANGER -> PetGlyph.WARNING
}
