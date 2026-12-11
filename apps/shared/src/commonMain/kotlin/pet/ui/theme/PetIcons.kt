package pet.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Iconos de trazo simple dibujados con Canvas, en una cuadrícula de 24×24 como los del
 * mockup aprobado. Así no se agrega `material-icons-extended` ni otra dependencia.
 */
enum class PetGlyph { HOME, TIMER, HISTORY, LINK, CHECK, PAUSE, CLOCK, OFFLINE, WARNING, TOUCH, LOGOUT, SOUND, LOCK }

/**
 * Dibuja un [PetGlyph]. Con `contentDescription = null` el icono es decorativo y el texto
 * que lo acompaña da el significado; con descripción, el lector de pantalla la anuncia.
 */
@Composable
fun PetIcon(
    glyph: PetGlyph,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    size: Dp = 24.dp,
) {
    val described = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else Modifier
    Canvas(modifier.size(size).then(described)) {
        // Escala la cuadrícula de 24 unidades al tamaño real.
        val u = this.size.minDimension / 24f
        val stroke = Stroke(width = 2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawGlyph(glyph, u, tint, stroke)
    }
}

private fun DrawScope.drawGlyph(glyph: PetGlyph, u: Float, tint: Color, stroke: Stroke) {
    fun p(x: Float, y: Float) = Offset(x * u, y * u)
    fun line(x0: Float, y0: Float, x1: Float, y1: Float) =
        drawLine(tint, p(x0, y0), p(x1, y1), strokeWidth = stroke.width, cap = StrokeCap.Round)
    fun path(build: Path.() -> Unit) = drawPath(Path().apply(build), tint, style = stroke)
    fun circle(cx: Float, cy: Float, r: Float) = drawCircle(tint, r * u, p(cx, cy), style = stroke)

    when (glyph) {
        PetGlyph.HOME -> path {
            moveTo(3f * u, 11f * u); lineTo(12f * u, 4f * u); lineTo(21f * u, 11f * u)
            moveTo(5.5f * u, 9.5f * u); lineTo(5.5f * u, 20f * u); lineTo(18.5f * u, 20f * u); lineTo(18.5f * u, 9.5f * u)
            moveTo(10f * u, 20f * u); lineTo(10f * u, 14f * u); lineTo(14f * u, 14f * u); lineTo(14f * u, 20f * u)
        }
        PetGlyph.TIMER -> {
            circle(12f, 13.5f, 7.5f)
            line(12f, 13.5f, 12f, 9.5f)
            line(10f, 2.5f, 14f, 2.5f)
            line(12f, 2.5f, 12f, 6f)
        }
        PetGlyph.HISTORY -> {
            line(8f, 6f, 20f, 6f); line(8f, 12f, 20f, 12f); line(8f, 18f, 20f, 18f)
            drawCircle(tint, 1.4f * u, p(4f, 6f)); drawCircle(tint, 1.4f * u, p(4f, 12f)); drawCircle(tint, 1.4f * u, p(4f, 18f))
        }
        PetGlyph.LINK -> {
            // Dos eslabones: la conexión con la mascota.
            drawRoundRect(tint, p(2.5f, 8f), Size(11f * u, 8f * u), CornerRadius(4f * u), style = stroke)
            drawRoundRect(tint, p(10.5f, 8f), Size(11f * u, 8f * u), CornerRadius(4f * u), style = stroke)
        }
        PetGlyph.CHECK -> path { moveTo(4f * u, 13f * u); lineTo(9f * u, 18f * u); lineTo(20f * u, 6f * u) }
        PetGlyph.PAUSE -> { line(9f, 5f, 9f, 19f); line(15f, 5f, 15f, 19f) }
        PetGlyph.CLOCK -> { circle(12f, 12f, 9f); line(12f, 7f, 12f, 12f); line(12f, 12f, 16f, 14f) }
        PetGlyph.OFFLINE -> { circle(12f, 12f, 9f); line(5.5f, 18.5f, 18.5f, 5.5f) }
        PetGlyph.WARNING -> {
            path { moveTo(12f * u, 3f * u); lineTo(22f * u, 21f * u); lineTo(2f * u, 21f * u); close() }
            line(12f, 10f, 12f, 15f)
            drawCircle(tint, 1.1f * u, p(12f, 18f))
        }
        PetGlyph.TOUCH -> {
            // Dedo sobre el sensor táctil: anillos y punta.
            circle(12f, 9f, 3f)
            path {
                moveTo(6f * u, 9f * u)
                cubicTo(6f * u, 2f * u, 18f * u, 2f * u, 18f * u, 9f * u)
            }
            line(12f, 12f, 12f, 21f)
            line(9f, 18f, 12f, 21f); line(15f, 18f, 12f, 21f)
        }
        PetGlyph.LOGOUT -> {
            path { moveTo(10f * u, 4f * u); lineTo(5f * u, 4f * u); lineTo(5f * u, 20f * u); lineTo(10f * u, 20f * u) }
            line(10f, 12f, 20f, 12f)
            path { moveTo(16f * u, 8f * u); lineTo(20f * u, 12f * u); lineTo(16f * u, 16f * u) }
        }
        PetGlyph.SOUND -> {
            line(5f, 10f, 5f, 14f); line(9f, 7f, 9f, 17f); line(13f, 4f, 13f, 20f); line(17f, 8f, 17f, 16f); line(21f, 11f, 21f, 13f)
        }
        PetGlyph.LOCK -> {
            drawRoundRect(tint, p(5f, 10.5f), Size(14f * u, 10f * u), CornerRadius(2f * u), style = stroke)
            path { moveTo(8f * u, 10.5f * u); lineTo(8f * u, 7.5f * u); cubicTo(8f * u, 2.5f * u, 16f * u, 2.5f * u, 16f * u, 7.5f * u); lineTo(16f * u, 10.5f * u) }
        }
    }
}
