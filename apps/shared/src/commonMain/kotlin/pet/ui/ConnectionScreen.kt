package pet.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

typealias OfferScanner = @Composable (enabled: Boolean, onOffer: (String) -> Unit) -> Unit
internal val LocalUsbProvisioning = staticCompositionLocalOf<(@Composable (ConnectionPresenter) -> Unit)?> { null }

@Composable
internal fun ConnectionScreen(presenter: ConnectionPresenter, offerScanner: OfferScanner?) {
    val state by presenter.state.collectAsState()
    val scope = rememberCoroutineScope()
    var confirmation by remember { mutableStateOf<Removal?>(null) }
    var pairingBusy by remember { mutableStateOf(false) }
    Text("Conexión al dispositivo", style = MaterialTheme.typography.titleLarge)
    Text(
        state.status.label(),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        textAlign = TextAlign.Center,
    )
    state.retry?.let { retry ->
        val seconds = (presenter.remainingRetryMs(retry) + 999) / 1000
        Text(if (state.busy) "Intento ${retry.attempt} en curso" else "Intento ${retry.attempt} · reintento en un máximo de $seconds s")
    }
    if (state.busy && state.status != ConnectionStatus.CONNECTED) LinearProgressIndicator()
    if (pairingBusy) Text("Ocupado, reintenta.", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    LocalUsbProvisioning.current?.invoke(presenter)

    val device = state.device
    if (device != null) {
        DeviceScreen(state, presenter) { confirmation = it }
    } else if (state.status == ConnectionStatus.UNCONFIRMED) {
        Text("El alta pudo completarse en la placa. Si hay una credencial local, puedes volver a consultar el estado.")
        OutlinedButton(onClick = { scope.launch { presenter.connect() } }) { Text("Reintentar ahora") }
        TextButton(onClick = { confirmation = Removal.FORGET }) { Text("Olvidar en esta app") }
    } else {
        var payload by remember { mutableStateOf("") }
        fun submit(offer: String) {
            payload = ""
            scope.launch { pairingBusy = !presenter.pair(offer) }
        }

        offerScanner?.invoke(!state.busy, ::submit)
        OutlinedTextField(
            value = payload,
            onValueChange = { if (it.length <= 512) payload = it },
            modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
            enabled = !state.busy,
            label = { Text("Contenido del QR") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        )
        Button(enabled = !state.busy && payload.isNotBlank(), onClick = { submit(payload) }) { Text("Emparejar") }
        if (state.status == ConnectionStatus.STORAGE_ERROR) {
            OutlinedButton(onClick = { scope.launch { presenter.connect() } }, enabled = !state.busy) {
                Text("Reintentar lectura local")
            }
            TextButton(enabled = !state.busy, onClick = { confirmation = Removal.FORGET }) {
                Text("Olvidar en esta app")
            }
        }
    }

    confirmation?.let { action ->
        val revoke = action == Removal.REVOKE
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text(if (revoke) "¿Revocar este cliente?" else "¿Olvidar este dispositivo?") },
            text = {
                Text(if (revoke) "La placa quitará el acceso de esta app." else
                    "El registro seguirá en la placa. Si era el único cliente, tendrás que restablecer la placa para volver a emparejar.")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmation = null
                    scope.launch { if (revoke) presenter.revoke() else presenter.forget() }
                }) { Text(if (revoke) "Revocar" else "Olvidar") }
            },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun DeviceScreen(
    state: ConnectionViewState,
    presenter: ConnectionPresenter,
    confirm: (Removal) -> Unit,
) {
    val device = checkNotNull(state.device)
    val scope = rememberCoroutineScope()
    val currentAddress = state.address.orEmpty()
    var address by remember(device.deviceId, currentAddress) { mutableStateOf(currentAddress) }
    var invalidAddress by remember { mutableStateOf(false) }
    Text("Dirección $currentAddress")
    Text("Cliente emparejado · ${device.clientId}")
    state.snapshot?.let { Text("Expresión actual · ${it.expression.wireName}") }
    Button(enabled = !state.busy, onClick = { scope.launch { presenter.connect() } }) { Text("Reintentar ahora") }
    OutlinedTextField(
        value = address,
        onValueChange = {
            if (it.length <= 69) {
                address = it
                invalidAddress = false
            }
        },
        modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
        enabled = !state.busy,
        singleLine = true,
        label = { Text("Dirección manual (host:puerto)") },
        isError = invalidAddress,
        supportingText = if (invalidAddress) {
            { Text("Usa una IPv4 o un nombre .local con puerto de 1 a 65535.") }
        } else null,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
    )
    OutlinedButton(
        enabled = !state.busy && address.isNotBlank() && address != currentAddress,
        onClick = { scope.launch { invalidAddress = !presenter.setManualAddress(address) } },
    ) { Text("Verificar dirección") }
    OutlinedButton(enabled = !state.busy, onClick = { confirm(Removal.REVOKE) }) { Text("Revocar este cliente") }
    TextButton(enabled = !state.busy, onClick = { confirm(Removal.FORGET) }) { Text("Olvidar en esta app") }
}

private enum class Removal { REVOKE, FORGET }

private fun ConnectionStatus.label(): String = when (this) {
    ConnectionStatus.UNPAIRED -> "Escanea o pega una oferta autorizada para emparejar."
    ConnectionStatus.CONNECTING -> "Consultando la conexión…"
    ConnectionStatus.PAIRING -> "Emparejamiento en curso. Toca el sensor cuando la placa lo solicite."
    ConnectionStatus.CONNECTED -> "Conectado · identidad verificada"
    ConnectionStatus.REVOKING -> "Revocando el acceso…"
    ConnectionStatus.REVOKED -> "La placa revocó este cliente."
    ConnectionStatus.FORGOTTEN -> "Se borró el emparejamiento local."
    ConnectionStatus.ALREADY_PAIRED -> "Ya hay un dispositivo emparejado en esta app."
    ConnectionStatus.INVALID_OFFER -> "El QR no contiene una oferta válida para esta plataforma."
    ConnectionStatus.OFFER_EXPIRED -> "La oferta venció. Solicita una nueva."
    ConnectionStatus.CONFIRMATION_EXPIRED -> "Venció el plazo para tocar el sensor. Solicita una nueva oferta."
    ConnectionStatus.PAIRING_REJECTED -> "La placa rechazó la oferta. Comprueba que siga disponible."
    ConnectionStatus.IDENTITY_CHANGED -> "La huella de la placa no coincide. Comprueba que sea tu dispositivo."
    ConnectionStatus.ACCESS_DENIED -> "La placa rechazó el acceso. Vuelve a consultar el estado."
    ConnectionStatus.ACCESS_LOST -> "La placa rechazó el acceso dos veces. Se borró el emparejamiento local."
    ConnectionStatus.OFFLINE -> "Sin conexión. Comprueba la dirección y la red local."
    ConnectionStatus.RECONNECTING -> "Reconectando…"
    ConnectionStatus.INVALID_RESPONSE -> "La placa devolvió una respuesta inválida."
    ConnectionStatus.UNCONFIRMED -> "La placa no confirmó el resultado. Comprueba el estado del dispositivo."
    ConnectionStatus.STORAGE_ERROR -> "No se pudo acceder al emparejamiento en el almacén seguro."
    ConnectionStatus.REJECTED -> "La placa rechazó la operación."
}
