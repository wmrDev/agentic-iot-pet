package pet.provisioning

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.zxing.common.BitMatrix
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import pet.device.pinnedPairingTransport
import pet.pairing.PairingClient
import pet.protocol.ClientPlatform
import pet.security.SecretStore
import pet.ui.ConnectionPresenter
import pet.ui.ConnectionStatus
import pet.ui.LocalUsbProvisioning
import kotlin.time.TimeSource

@Composable
fun WithUsbProvisioning(store: SecretStore, presenter: ConnectionPresenter, content: @Composable () -> Unit) {
    val clock = remember { TimeSource.Monotonic.markNow() }
    val nowMs: () -> Long = { clock.elapsedNow().inWholeMilliseconds }
    val provisioner = remember(store, presenter) {
        val androidParser = PairingClient(
            pinnedPairingTransport, store, nowMs, System::currentTimeMillis, ClientPlatform.ANDROID, "Android", {},
        )
        UsbProvisioner(::openSerialPort, { payload, kind ->
            if (kind == ClientPlatform.ANDROID) androidParser.decodeOffer(payload) else presenter.decodeOffer(payload)
        }, nowMs = nowMs)
    }
    CompositionLocalProvider(
        LocalUsbProvisioning provides { presenter -> UsbSection(provisioner, presenter, nowMs) },
        content = content,
    )
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun UsbSection(provisioner: UsbProvisioner, presenter: ConnectionPresenter, nowMs: () -> Long) {
    val scope = rememberCoroutineScope()
    val connection by presenter.state.collectAsState()
    var showDialog by remember { mutableStateOf(false) }
    var ports by remember { mutableStateOf(emptyList<SerialPortChoice>()) }
    var selected by remember { mutableStateOf<SerialPortChoice?>(null) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var offer by remember { mutableStateOf<UsbOffer?>(null) }

    fun dismiss() {
        showDialog = false
        offer = null
        feedback = null
    }

    fun execute(action: suspend () -> Unit) {
        busy = true
        feedback = null
        offer = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                action()
            } catch (error: UsbException) {
                feedback = error.failure.message
            } finally {
                busy = false
            }
        }
    }

    fun refreshPorts() = execute {
        ports = runInterruptible(Dispatchers.IO) { listSerialPorts() }
        selected = ports.firstOrNull { it.name == selected?.name }
        if (ports.isEmpty()) feedback = "No se detectó el puerto USB-Serial-JTAG de Espressif."
    }

    fun createOffer(port: String, kind: ClientPlatform) = execute {
        val created = runInterruptible(Dispatchers.IO) { provisioner.createOffer(port, kind) }
        if (kind == ClientPlatform.ANDROID) {
            offer = created
        } else {
            dismiss()
            if (!presenter.pair(created.offer)) {
                showDialog = true
                feedback = "Ocupado, reintenta."
            }
        }
    }

    OutlinedButton(enabled = !busy, onClick = {
        showDialog = true
        refreshPorts()
    }) { Text("Alta por USB") }

    if (showDialog) {
        var menuOpen by remember { mutableStateOf(false) }
        var ssid by remember { mutableStateOf("") }
        val password = remember { TextFieldState() }
        fun clearPassword() {
            password.edit { replace(0, length, "") }
            password.undoState.clearHistory()
        }
        DisposableEffect(password) { onDispose { clearPassword() } }
        val port = selected?.name
        val canPairWindows = connection.device == null && connection.status != ConnectionStatus.UNCONFIRMED
        val currentOffer = offer
        LaunchedEffect(currentOffer) {
            if (currentOffer != null) {
                delay((currentOffer.offer.expiresAt - nowMs()).coerceAtLeast(0))
                offer = null
                feedback = "La oferta venció. Genera otra para continuar."
            }
        }

        AlertDialog(
            onDismissRequest = { if (!busy) dismiss() },
            title = { Text("Alta por USB") },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                    val qr = currentOffer?.qr
                    if (qr != null) {
                        Text("Escanea el QR en Android y toca el sensor cuando la placa lo solicite.")
                        OfferQr(qr)
                        TextButton(onClick = { offer = null }) { Text("Volver") }
                    } else {
                        Text("Conecta la placa e iníciala sosteniendo el sensor táctil.")
                        OutlinedButton(enabled = !busy && ports.isNotEmpty(), onClick = { menuOpen = true }) {
                            Text(selected?.label ?: "Seleccionar puerto serie")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            ports.forEach { choice ->
                                DropdownMenuItem(text = { Text(choice.label) }, onClick = {
                                    selected = choice
                                    offer = null
                                    feedback = null
                                    clearPassword()
                                    menuOpen = false
                                })
                            }
                        }
                        TextButton(enabled = !busy, onClick = ::refreshPorts) { Text("Actualizar puertos") }
                        OutlinedTextField(
                            value = ssid,
                            onValueChange = { if (it.length <= 32) ssid = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Nombre de red Wi-Fi") },
                            singleLine = true,
                            enabled = !busy,
                        )
                        OutlinedSecureTextField(
                            state = password,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Contraseña Wi-Fi") },
                            textObfuscationMode = TextObfuscationMode.Hidden,
                            inputTransformation = InputTransformation { if (length > 63) revertAllChanges() },
                            enabled = !busy,
                        )
                        Button(enabled = !busy && port != null && ssid.isNotEmpty() && password.text.length >= 8, onClick = {
                            if (port != null) {
                                val network = ssid
                                val entered = CharArray(password.text.length) { password.text[it] }
                                clearPassword()
                                execute {
                                    try {
                                        runInterruptible(Dispatchers.IO) { provisioner.setWifi(port, network, entered) }
                                        feedback = "Wi-Fi configurado."
                                    } finally {
                                        entered.fill('\u0000')
                                    }
                                }
                            }
                        }) { Text("Configurar Wi-Fi") }
                        OutlinedButton(enabled = !busy && port != null, onClick = {
                            if (port != null) createOffer(port, ClientPlatform.ANDROID)
                        }) { Text("Generar QR para Android") }
                        if (canPairWindows) {
                            OutlinedButton(enabled = !busy && !connection.busy && port != null, onClick = {
                                if (port != null) createOffer(port, ClientPlatform.WINDOWS)
                            }) { Text("Emparejar este Windows") }
                        }
                    }
                    if (busy) LinearProgressIndicator()
                    feedback?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                }
            },
            confirmButton = { TextButton(enabled = !busy, onClick = ::dismiss) { Text("Cerrar") } },
        )
    }
}

@Composable
private fun OfferQr(matrix: BitMatrix) {
    Canvas(Modifier.size(248.dp).semantics { contentDescription = "Oferta de emparejamiento para Android" }) {
        val scale = (size.minDimension / (matrix.width + 8)).toInt().coerceAtLeast(1).toFloat()
        val x0 = ((size.width - matrix.width * scale) / 2).toInt().toFloat()
        val y0 = ((size.height - matrix.height * scale) / 2).toInt().toFloat()
        drawRect(Color.White)
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix[x, y]) drawRect(Color.Black, Offset(x0 + x * scale, y0 + y * scale), Size(scale, scale))
            }
        }
    }
}
