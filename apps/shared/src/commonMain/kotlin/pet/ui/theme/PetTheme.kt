package pet.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Paleta base tomada de la cara de la mascota (docs/diseno/cara-mascota.html):
 * pantalla OLED negra, tinta blanca y marco #222. La app usa esa «tinta» como color
 * principal y añade un acento turquesa y tres colores de estado. Todos los pares de
 * texto cumplen AA (4,5:1) en su tema; las razones están en docs/diseno/design-system.md.
 */
object PetPalette {
    // Cara de la mascota: iguales en claro y oscuro, como el OLED real.
    val FaceScreen = Color(0xFF000000)
    val FaceInk = Color(0xFFFFFFFF)
    val FaceBezel = Color(0xFF222222)

    // Tema claro.
    val InkLight = Color(0xFF1D1F24)
    val PaperLight = Color(0xFFF5F5F2)
    val SurfaceLight = Color(0xFFFFFFFF)
    val SurfaceMutedLight = Color(0xFFECEDEF)
    val TextLight = Color(0xFF16181C)
    val TextMutedLight = Color(0xFF4A4F57)
    val OutlineLight = Color(0xFF6B7078)
    val AccentLight = Color(0xFF0B6E63)
    val AccentContainerLight = Color(0xFFCFEFE9)
    val OnAccentContainerLight = Color(0xFF053F38)
    val SuccessLight = Color(0xFF1B6E36)
    val SuccessContainerLight = Color(0xFFD7F0DE)
    val OnSuccessContainerLight = Color(0xFF0F3D1F)
    val WarningLight = Color(0xFF8A5300)
    val WarningContainerLight = Color(0xFFFCE7C4)
    val OnWarningContainerLight = Color(0xFF4A2C00)
    val ErrorLight = Color(0xFFB3261E)
    val ErrorContainerLight = Color(0xFFF9DEDC)
    val OnErrorContainerLight = Color(0xFF5F1410)

    // Tema oscuro.
    val InkDark = Color(0xFFF2F3F5)
    val OnInkDark = Color(0xFF111214)
    val PaperDark = Color(0xFF0E0F11)
    val SurfaceDark = Color(0xFF17191C)
    val SurfaceMutedDark = Color(0xFF22252A)
    val TextDark = Color(0xFFECEDEF)
    val TextMutedDark = Color(0xFFB7BBC2)
    val OutlineDark = Color(0xFF8E939B)
    val AccentDark = Color(0xFF5BD3C2)
    val OnAccentDark = Color(0xFF00332D)
    val AccentContainerDark = Color(0xFF123B36)
    val OnAccentContainerDark = Color(0xFFC4F3EA)
    val SuccessDark = Color(0xFF7DD99A)
    val SuccessContainerDark = Color(0xFF1C3B26)
    val OnSuccessContainerDark = Color(0xFFC9F2D4)
    val WarningDark = Color(0xFFF5BE6B)
    val WarningContainerDark = Color(0xFF3F2E10)
    val OnWarningContainerDark = Color(0xFFFFE2B8)
    val ErrorDark = Color(0xFFFFB4AB)
    val OnErrorDark = Color(0xFF690005)
    val ErrorContainerDark = Color(0xFF4A1714)
    val OnErrorContainerDark = Color(0xFFFFDAD6)
}

/** Tonos semánticos. Siempre van con icono y texto: el color nunca es la única señal. */
enum class PetTone { NEUTRAL, INFO, SUCCESS, WARNING, DANGER }

/** Par contenedor/contenido de un tono, listo para chips, banners y estados. */
@Immutable
data class ToneColors(val container: Color, val content: Color, val accent: Color)

/** Colores que Material 3 no cubre: estados y cara de la mascota. */
@Immutable
data class PetExtraColors(
    val success: ToneColors,
    val warning: ToneColors,
    val danger: ToneColors,
    val info: ToneColors,
    val neutral: ToneColors,
    val faceScreen: Color = PetPalette.FaceScreen,
    val faceInk: Color = PetPalette.FaceInk,
    val faceBezel: Color = PetPalette.FaceBezel,
) {
    fun of(tone: PetTone): ToneColors = when (tone) {
        PetTone.NEUTRAL -> neutral
        PetTone.INFO -> info
        PetTone.SUCCESS -> success
        PetTone.WARNING -> warning
        PetTone.DANGER -> danger
    }
}

internal val LightPetColors: ColorScheme = lightColorScheme(
    primary = PetPalette.InkLight,
    onPrimary = PetPalette.SurfaceLight,
    primaryContainer = PetPalette.SurfaceMutedLight,
    onPrimaryContainer = PetPalette.InkLight,
    secondary = PetPalette.AccentLight,
    onSecondary = PetPalette.SurfaceLight,
    secondaryContainer = PetPalette.AccentContainerLight,
    onSecondaryContainer = PetPalette.OnAccentContainerLight,
    tertiary = PetPalette.AccentLight,
    onTertiary = PetPalette.SurfaceLight,
    background = PetPalette.PaperLight,
    onBackground = PetPalette.TextLight,
    surface = PetPalette.SurfaceLight,
    onSurface = PetPalette.TextLight,
    surfaceVariant = PetPalette.SurfaceMutedLight,
    onSurfaceVariant = PetPalette.TextMutedLight,
    surfaceContainerLowest = PetPalette.SurfaceLight,
    surfaceContainerLow = PetPalette.SurfaceLight,
    surfaceContainer = PetPalette.SurfaceLight,
    surfaceContainerHigh = PetPalette.SurfaceMutedLight,
    surfaceContainerHighest = PetPalette.SurfaceMutedLight,
    outline = PetPalette.OutlineLight,
    outlineVariant = Color(0xFFD5D7DB),
    error = PetPalette.ErrorLight,
    onError = PetPalette.SurfaceLight,
    errorContainer = PetPalette.ErrorContainerLight,
    onErrorContainer = PetPalette.OnErrorContainerLight,
)

internal val DarkPetColors: ColorScheme = darkColorScheme(
    primary = PetPalette.InkDark,
    onPrimary = PetPalette.OnInkDark,
    primaryContainer = PetPalette.SurfaceMutedDark,
    onPrimaryContainer = PetPalette.InkDark,
    secondary = PetPalette.AccentDark,
    onSecondary = PetPalette.OnAccentDark,
    secondaryContainer = PetPalette.AccentContainerDark,
    onSecondaryContainer = PetPalette.OnAccentContainerDark,
    tertiary = PetPalette.AccentDark,
    onTertiary = PetPalette.OnAccentDark,
    background = PetPalette.PaperDark,
    onBackground = PetPalette.TextDark,
    surface = PetPalette.SurfaceDark,
    onSurface = PetPalette.TextDark,
    surfaceVariant = PetPalette.SurfaceMutedDark,
    onSurfaceVariant = PetPalette.TextMutedDark,
    surfaceContainerLowest = PetPalette.PaperDark,
    surfaceContainerLow = PetPalette.SurfaceDark,
    surfaceContainer = PetPalette.SurfaceDark,
    surfaceContainerHigh = PetPalette.SurfaceMutedDark,
    surfaceContainerHighest = PetPalette.SurfaceMutedDark,
    outline = PetPalette.OutlineDark,
    outlineVariant = Color(0xFF3A3E45),
    error = PetPalette.ErrorDark,
    onError = PetPalette.OnErrorDark,
    errorContainer = PetPalette.ErrorContainerDark,
    onErrorContainer = PetPalette.OnErrorContainerDark,
)

internal val LightExtraColors = PetExtraColors(
    success = ToneColors(PetPalette.SuccessContainerLight, PetPalette.OnSuccessContainerLight, PetPalette.SuccessLight),
    warning = ToneColors(PetPalette.WarningContainerLight, PetPalette.OnWarningContainerLight, PetPalette.WarningLight),
    danger = ToneColors(PetPalette.ErrorContainerLight, PetPalette.OnErrorContainerLight, PetPalette.ErrorLight),
    info = ToneColors(PetPalette.AccentContainerLight, PetPalette.OnAccentContainerLight, PetPalette.AccentLight),
    neutral = ToneColors(PetPalette.SurfaceMutedLight, PetPalette.TextLight, PetPalette.TextMutedLight),
)

internal val DarkExtraColors = PetExtraColors(
    success = ToneColors(PetPalette.SuccessContainerDark, PetPalette.OnSuccessContainerDark, PetPalette.SuccessDark),
    warning = ToneColors(PetPalette.WarningContainerDark, PetPalette.OnWarningContainerDark, PetPalette.WarningDark),
    danger = ToneColors(PetPalette.ErrorContainerDark, PetPalette.OnErrorContainerDark, PetPalette.ErrorDark),
    info = ToneColors(PetPalette.AccentContainerDark, PetPalette.OnAccentContainerDark, PetPalette.AccentDark),
    neutral = ToneColors(PetPalette.SurfaceMutedDark, PetPalette.TextDark, PetPalette.TextMutedDark),
)

/** Espaciado en una escala de 4 dp. Se usa por nombre, nunca con números sueltos en las pantallas. */
@Immutable
data class PetSpacing(
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
    /** Mínimo de área táctil (WCAG 2.5.8 y pauta de Android). */
    val touchTarget: Dp = 48.dp,
    /** Ancho máximo del contenido en pantallas anchas (escritorio y tablet). */
    val contentMaxWidth: Dp = 560.dp,
)

/** Formas: esquinas redondeadas como los ojos de la mascota. */
val PetShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Tipografía del sistema (sin fuentes nuevas) con pesos y tamaños ajustados. */
val PetTypography: Typography = Typography().let { base ->
    base.copy(
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.SemiBold),
    )
}

internal val LocalPetExtraColors = staticCompositionLocalOf { LightExtraColors }
internal val LocalPetSpacing = staticCompositionLocalOf { PetSpacing() }

/** Acceso a los tokens propios: `PetTheme.colors.success`, `PetTheme.spacing.lg`. */
object PetTheme {
    val colors: PetExtraColors
        @Composable @ReadOnlyComposable get() = LocalPetExtraColors.current
    val spacing: PetSpacing
        @Composable @ReadOnlyComposable get() = LocalPetSpacing.current
}

/** Tema de la app. Sigue el modo del sistema salvo que se indique `dark`. */
@Composable
fun PetTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalPetExtraColors provides if (dark) DarkExtraColors else LightExtraColors,
        LocalPetSpacing provides PetSpacing(),
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkPetColors else LightPetColors,
            typography = PetTypography,
            shapes = PetShapes,
            content = content,
        )
    }
}
