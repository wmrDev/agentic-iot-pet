@file:OptIn(ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)

package pet.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import org.jetbrains.skia.EncodedImageFormat
import pet.ui.PanelContent
import pet.ui.PanelTab
import pet.ui.theme.ConfirmOnPetBanner
import pet.ui.theme.EmptyState
import pet.ui.theme.ErrorState
import pet.ui.theme.FeedbackBanner
import pet.ui.theme.PetCard
import pet.ui.theme.PetFace
import pet.ui.theme.PetLinkStatus
import pet.ui.theme.PetMood
import pet.ui.theme.PetSection
import pet.ui.theme.PetTheme
import pet.ui.theme.PetTone
import pet.ui.theme.SoundMeter
import pet.ui.theme.StatusChip
import pet.ui.theme.StudyTimerRing
import pet.ui.theme.label
import java.io.File

/**
 * Galería de estados para desarrollo. No se distribuye: vive en el source set `gallery`
 * de `desktopApp` y solo se abre con `./gradlew :desktopApp:runGallery`.
 *
 * Con `--capturas <carpeta>` no abre ventana: guarda un PNG por estado y termina.
 * Todos los datos son de muestra (ver [samples]).
 */
fun main(args: Array<String>) {
    val captureIndex = args.indexOf("--capturas")
    if (captureIndex >= 0) {
        val dir = File(args.getOrNull(captureIndex + 1) ?: "docs/pruebas/eva02/ui-design-system/despues/galeria")
        exportCaptures(dir)
        return
    }
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "Pet IoT · Galería de estados (solo desarrollo)",
            state = rememberWindowState(size = DpSize(1120.dp, 1000.dp)),
        ) {
            GalleryWindow()
        }
    }
}

/** Tamaño lógico del marco de teléfono (cercano al de un Galaxy S24 Ultra en dp). */
private val PhoneSize = DpSize(412.dp, 892.dp)

private const val COMPONENTS_KEY = "00-componentes"

@Composable
private fun GalleryWindow() {
    var selected by remember { mutableStateOf(COMPONENTS_KEY) }
    var dark by remember { mutableStateOf(false) }
    var largeText by remember { mutableStateOf(false) }
    val sample = samples.firstOrNull { it.key == selected }
    var tab by remember(selected) { mutableStateOf(sample?.tab ?: PanelTab.HOME) }

    PetTheme(dark = false) {
        Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Column(
                Modifier.width(300.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("Galería de estados", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Datos de muestra, sin placa. Solo para desarrollo.",
                    style = MaterialTheme.typography.bodySmall,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = dark, onClick = { dark = !dark }, label = { Text("Tema oscuro") })
                    FilterChip(selected = largeText, onClick = { largeText = !largeText }, label = { Text("Texto 200 %") })
                }
                GalleryEntry("Componentes", selected == COMPONENTS_KEY) { selected = COMPONENTS_KEY }
                for (item in samples) {
                    GalleryEntry(item.title, selected == item.key) { selected = item.key }
                }
            }
            Box(Modifier.fillMaxSize().padding(24.dp)) {
                PhoneFrame(dark, if (largeText) 2f else 1f) {
                    if (sample == null) {
                        ComponentsPage()
                    } else {
                        PanelContent(
                            view = sample.view,
                            online = sample.online,
                            tab = tab,
                            onTabChange = { tab = it },
                            onAction = {},
                            onStartStudy = {},
                            onSetThreshold = {},
                            onLogout = {},
                            connectionTab = { ConnectionPlaceholder() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryEntry(title: String, active: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(if (active) "▸ $title" else title, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun PhoneFrame(dark: Boolean, fontScale: Float, content: @Composable () -> Unit) {
    Box(Modifier.size(PhoneSize).border(1.dp, Color(0xFF6B7078))) {
        ScaledTheme(dark, fontScale, content)
    }
}

@Composable
private fun ScaledTheme(dark: Boolean, fontScale: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
        PetTheme(dark = dark) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
        }
    }
}

/** La pestaña Conexión real necesita el presentador; en la galería se muestra un aviso. */
@Composable
private fun ConnectionPlaceholder() {
    PetSection("Conexión con la mascota", trailing = { StatusChip(PetLinkStatus.CONNECTED) }) {
        Text(
            "En la app esta pestaña muestra la pantalla de Conexión (QR o pegado, dirección manual, revocar, olvidar). " +
                "La galería no la dibuja porque depende del presentador de conexión.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** Catálogo de componentes del design system con datos de muestra. */
@Composable
private fun ComponentsPage() {
    val spacing = PetTheme.spacing
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.lg),
    ) {
        Text("Componentes", style = MaterialTheme.typography.headlineSmall)
        PetSection("Chip de estado") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                for (status in PetLinkStatus.entries) StatusChip(status)
            }
        }
        PetSection("Expresiones de la mascota") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                for (mood in PetMood.entries) {
                    Column(Modifier.width(150.dp), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                        PetFace(mood, Modifier.fillMaxWidth())
                        Text(mood.label(), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        PetCard(PetMood.HAPPY, PetLinkStatus.CONNECTED, caption = "Conectada. Datos de muestra.")
        PetSection("Temporizador de estudio") {
            StudyTimerRing(elapsedMs = 565_000, targetMs = 1_500_000, phaseLabel = "En curso")
        }
        PetSection("Medidor de sonido") {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                SoundMeter(level = 0.42, threshold = 0.6)
                SoundMeter(level = null, threshold = null)
            }
        }
        ConfirmOnPetBanner("Toca el sensor para confirmar el cambio del modo de aviso.")
        for (tone in PetTone.entries) {
            FeedbackBanner("Aviso de tono ${tone.name.lowercase()}", tone)
        }
        PetSection("Vacío y error") {
            EmptyState("Aún no hay eventos guardados.", "Aparecerán cuando la mascota registre actividad.")
            ErrorState("No se pudo actualizar el historial.", "Revisa la conexión y vuelve a intentarlo.", actionLabel = "Reintentar", onAction = {})
        }
    }
}

/** Una captura: qué estado, con qué tema y con qué escala de texto. */
private data class Capture(val name: String, val dark: Boolean, val fontScale: Float, val sample: Sample?)

private fun captureList(): List<Capture> = buildList {
    add(Capture("$COMPONENTS_KEY-claro", dark = false, fontScale = 1f, sample = null))
    add(Capture("$COMPONENTS_KEY-oscuro", dark = true, fontScale = 1f, sample = null))
    for (sample in samples) add(Capture("${sample.key}-claro", dark = false, fontScale = 1f, sample = sample))
    for (key in listOf("03-inicio-conectada", "02-conectada-en-curso", "16-historial-con-brecha")) {
        val sample = samples.first { it.key == key }
        add(Capture("$key-oscuro", dark = true, fontScale = 1f, sample = sample))
        add(Capture("$key-texto-200", dark = false, fontScale = 2f, sample = sample))
    }
}

private fun exportCaptures(dir: File) {
    dir.mkdirs()
    val scale = 2f
    for (capture in captureList()) {
        val scene = ImageComposeScene(
            width = (PhoneSize.width.value * scale).toInt(),
            height = (PhoneSize.height.value * scale).toInt(),
            density = Density(scale),
        ) {
            ScaledTheme(capture.dark, capture.fontScale) {
                val sample = capture.sample
                if (sample == null) {
                    ComponentsPage()
                } else {
                    PanelContent(
                        view = sample.view,
                        online = sample.online,
                        tab = sample.tab,
                        onTabChange = {},
                        onAction = {},
                        onStartStudy = {},
                        onSetThreshold = {},
                        onLogout = {},
                        connectionTab = { ConnectionPlaceholder() },
                    )
                }
            }
        }
        try {
            scene.render(0)
            val image = scene.render(1_000_000_000L)
            val png = image.encodeToData(EncodedImageFormat.PNG) ?: error("No se pudo codificar ${capture.name}")
            File(dir, "${capture.name}.png").writeBytes(png.bytes)
            println("Captura: ${capture.name}.png")
        } finally {
            scene.close()
        }
    }
}
