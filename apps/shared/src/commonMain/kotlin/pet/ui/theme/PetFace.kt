package pet.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import pet.protocol.Expression

/** Expresiones que la app sabe dibujar; corresponden 1:1 con las del protocolo. */
enum class PetMood { REST, HAPPY, THINKING, ALERT }

/** Traduce la expresión que informa la placa a la que dibuja la app. */
fun Expression.toMood(): PetMood = when (this) {
    Expression.IDLE -> PetMood.REST
    Expression.HAPPY -> PetMood.HAPPY
    Expression.THINKING -> PetMood.THINKING
    Expression.ALERT -> PetMood.ALERT
}

/** Nombre que lee el lector de pantalla y que acompaña a la cara en pantalla. */
fun PetMood.label(): String = when (this) {
    PetMood.REST -> "En reposo"
    PetMood.HAPPY -> "Contenta"
    PetMood.THINKING -> "Pensando"
    PetMood.ALERT -> "Aviso"
}

/**
 * La cara de la mascota tal como se ve en el OLED de 128×64: fondo negro, tinta blanca y
 * marco #222, en ambos temas. Se dibuja en coordenadas del OLED y se escala, así que las
 * proporciones coinciden con docs/diseno/cara-mascota.html. Es estática a propósito
 * (sin animación), lo que también respeta «reducir movimiento».
 */
@Composable
fun PetFace(mood: PetMood, modifier: Modifier = Modifier) {
    val colors = PetTheme.colors
    Canvas(
        modifier
            .aspectRatio(2f)
            .semantics {
                role = Role.Image
                contentDescription = "Cara de la mascota: ${mood.label().lowercase()}"
            },
    ) {
        val bezel = size.minDimension * 0.06f
        drawRoundRect(colors.faceBezel, cornerRadius = CornerRadius(bezel * 1.2f))
        val screenSize = Size(size.width - bezel * 2, size.height - bezel * 2)
        drawRoundRect(colors.faceScreen, topLeft = Offset(bezel, bezel), size = screenSize, cornerRadius = CornerRadius(bezel * 0.4f))
        // Una unidad = un píxel del OLED.
        val px = screenSize.width / 128f
        val origin = Offset(bezel, bezel)
        drawMood(mood, origin, px, colors.faceInk, colors.faceScreen)
    }
}

private fun DrawScope.drawMood(
    mood: PetMood,
    origin: Offset,
    px: Float,
    ink: androidx.compose.ui.graphics.Color,
    screen: androidx.compose.ui.graphics.Color,
) {
    fun at(x: Float, y: Float) = Offset(origin.x + x * px, origin.y + y * px)
    // Ojo liso: bloque redondeado centrado en (cx, cy), como `box()` del boceto.
    fun eye(cx: Float, cy: Float, w: Float, h: Float, r: Float = 10f, color: androidx.compose.ui.graphics.Color = ink) =
        drawRoundRect(color, at(cx - w / 2, cy - h / 2), Size(w * px, h * px), CornerRadius(minOf(r, w / 2, h / 2) * px))
    fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float) =
        drawLine(ink, at(x0, y0), at(x1, y1), strokeWidth = width * px, cap = StrokeCap.Round)

    when (mood) {
        PetMood.REST -> {
            eye(40f, 32f, 28f, 36f)
            eye(88f, 32f, 28f, 36f)
        }
        PetMood.HAPPY -> {
            // Ojos en arco (un bloque recortado por una elipse) y mejillas sonrojadas.
            for (x in listOf(40f, 88f)) {
                eye(x, 30f, 30f, 28f, r = 12f)
                drawOval(screen, at(x - 23f, 46f - 17f), Size(46f * px, 34f * px))
            }
            for (x in listOf(14f, 114f)) for (i in 0 until 3) line(x - 6 + i * 5, 50f, x - 9 + i * 5, 55f, 1.5f)
        }
        PetMood.THINKING -> {
            // «Concentrada»: párpados casi horizontales y cejas, sin parecer enojo.
            eye(40f, 30f, 28f, 30f)
            eye(88f, 30f, 28f, 30f)
            drawPath(Path().apply {
                moveTo(at(24f, 11f).x, at(24f, 11f).y); lineTo(at(58f, 14f).x, at(58f, 14f).y)
                lineTo(at(58f, 25f).x, at(58f, 25f).y); lineTo(at(24f, 22f).x, at(24f, 22f).y); close()
                moveTo(at(70f, 14f).x, at(70f, 14f).y); lineTo(at(104f, 11f).x, at(104f, 11f).y)
                lineTo(at(104f, 22f).x, at(104f, 22f).y); lineTo(at(70f, 25f).x, at(70f, 25f).y); close()
            }, screen)
            line(24f, 9f, 56f, 12f, 3f)
            line(72f, 12f, 104f, 9f, 3f)
        }
        PetMood.ALERT -> {
            // «Sorprendida» con signo de exclamación: llama la atención sin asustar.
            eye(40f, 33f, 30f, 44f)
            eye(88f, 33f, 30f, 44f)
            line(64f, 4f, 64f, 14f, 3f)
            drawCircle(ink, 2f * px, at(64f, 21f))
        }
    }
}
