package pet.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import kotlinx.coroutines.launch
import pet.ui.theme.ErrorState
import pet.ui.theme.FeedbackBanner
import pet.ui.theme.PetLinkStatus
import pet.ui.theme.PetSection
import pet.ui.theme.PetTheme
import pet.ui.theme.PetTone
import pet.ui.theme.PrimaryButtonModifier
import pet.ui.theme.StatusChip
import pet.ui.theme.label as moodLabel
import pet.ui.theme.toMood

typealias OfferScanner = @Composable (enabled: Boolean, onOffer: (String) -> Unit) -> Unit
internal val LocalUsbProvisioning = staticCompositionLocalOf<(@Composable (ConnectionPresenter) -> Unit)?> { null }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ConnectionScreen(presenter: ConnectionPresenter, offerScanner: OfferScanner?) {
    val state by presenter.state.collectAsState()
    val scope = rememberCoroutineScope()
    val spacing = PetTheme.spacing
    var confirmation by remember { mutableStateOf<Removal?>(null) }
    var pairingBusy by remember { mutableStateOf(false) }

    PetSection("Conexión con la mascota", trailing = { StatusChip(state.status.toLinkStatus()) }) {
        Text(
            state.status.label(),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyLarge,
        )
        state.retry?.let { retry ->
            val seconds = (presenter.remainingRetryMs(retry) + 999) / 1000
            Text(
                if (state.busy) "Intento ${retry.attempt} en curso" else "Intento ${retry.attempt} · reintento en un máximo de $seconds s",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.busy && state.status != ConnectionStatus.CONNECTED) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (pairingBusy) FeedbackBanner("La app está terminando otra operación. Reintenta en unos segundos.", PetTone.WARNING)
    }
    LocalUsbProvisioning.current?.invoke(presenter)

    val device = state.device
    if (device != null) {
        DeviceScreen(state, presenter) { confirmation = it }
    } else if (state.status == ConnectionStatus.UNCONFIRMED) {
        PetSection("Resultado sin confirmar") {
            Text("El alta pudo completarse en la placa. Si hay una credencial local, puedes volver a consultar el estado.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                OutlinedButton(onClick = { scope.launch { presenter.connect() } }, modifier = Modifier.heightIn(min = spacing.touchTarget)) {
                    Text("Reintentar ahora")
                }
                DangerTextButton("Olvidar en esta app", enabled = true) { confirmation = Removal.FORGET }
            }
        }
    } else {
        var payload by remember { mutableStateOf("") }
        fun submit(offer: String) {
            payload = ""
            scope.launch { pairingBusy = !presenter.pair(offer) }
        }

        PetSection("Emparejar") {
            Text(
                "Pide una oferta a la mascota y escanea su QR, o pega su contenido. Después, cuando el LED de la mascota se encienda, toca el sensor una vez antes de 15 s.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            offerScanner?.invoke(!state.busy, ::submit)
            OutlinedTextField(
                value = payload,
                onValueChange = { if (it.length <= 512) payload = it },
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.busy,
                label = { Text("Contenido del QR") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            )
            Button(enabled = !state.busy && payload.isNotBlank(), onClick = { submit(payload) }, modifier = PrimaryButtonModifier) {
                Text("Emparejar")
            }
        }
        if (state.status == ConnectionStatus.STORAGE_ERROR) {
            PetSection("Almacén seguro") {
                ErrorState("No se pudo leer el emparejamiento.", "Reintenta la lectura antes de olvidar el dispositivo.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    OutlinedButton(
                        onClick = { scope.launch { presenter.connect() } },
                        enabled = !state.busy,
                        modifier = Modifier.heightIn(min = spacing.touchTarget),
                    ) { Text("Reintentar lectura local") }
                    DangerTextButton("Olvidar en esta app", enabled = !state.busy) { confirmation = Removal.FORGET }
                }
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
                TextButton(
                    onClick = {
                        confirmation = null
                        scope.launch { if (revoke) presenter.revoke() else presenter.forget() }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(if (revoke) "Revocar" else "Olvidar") }
            },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("Cancelar") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceScreen(
    state: ConnectionViewState,
    presenter: ConnectionPresenter,
    confirm: (Removal) -> Unit,
) {
    val device = checkNotNull(state.device)
    val scope = rememberCoroutineScope()
    val spacing = PetTheme.spacing
    val currentAddress = state.address.orEmpty()
    var address by remember(device.deviceId, currentAddress) { mutableStateOf(currentAddress) }
    var invalidAddress by remember { mutableStateOf(false) }

    PetSection("Dispositivo emparejado") {
        InfoRow("Dirección", currentAddress.ifEmpty { "sin dirección" })
        InfoRow("Cliente", device.clientId)
        state.snapshot?.let { InfoRow("Expresión actual", it.expression.toMood().moodLabel()) }
        Button(enabled = !state.busy, onClick = { scope.launch { presenter.connect() } }, modifier = PrimaryButtonModifier) {
            Text("Reintentar ahora")
        }
    }
    PetSection("Dirección manual") {
        OutlinedTextField(
            value = address,
            onValueChange = {
                if (it.length <= 69) {
                    address = it
                    invalidAddress = false
                }
            },
            modifier = Modifier.fillMaxWidth(),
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
            modifier = Modifier.heightIn(min = spacing.touchTarget),
        ) { Text("Verificar dirección") }
    }
    PetSection("Acceso de esta app") {
        Text(
            "Revocar quita el acceso en la placa. Olvidar solo borra el emparejamiento de esta app.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            OutlinedButton(
                enabled = !state.busy,
                onClick = { confirm(Removal.REVOKE) },
                modifier = Modifier.heightIn(min = spacing.touchTarget),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Revocar este cliente") }
            DangerTextButton("Olvidar en esta app", enabled = !state.busy) { confirm(Removal.FORGET) }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun DangerTextButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.heightIn(min = PetTheme.spacing.touchTarget),
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) { Text(label) }
}

private enum class Removal { REVOKE, FORGET }

internal fun ConnectionStatus.label(): String = when (this) {
    ConnectionStatus.UNPAIRED -> "Escanea o pega una oferta autorizada para emparejar."
    ConnectionStatus.CONNECTING -> "Consultando la conexión…"
    ConnectionStatus.PAIRING -> "Emparejamiento en curso. Cuando el LED de la mascota se encienda, toca el sensor una vez antes de 15 s."
    ConnectionStatus.CONNECTED -> "Conectado · identidad verificada"
    ConnectionStatus.REVOKING -> "Revocando el acceso…"
    ConnectionStatus.REVOKED -> "La mascota quitó el acceso de esta app. Para volver a usarla, empareja con una oferta nueva."
    ConnectionStatus.FORGOTTEN -> "Se borró el emparejamiento en esta app. Puedes emparejar de nuevo con una oferta nueva."
    ConnectionStatus.ALREADY_PAIRED -> "Esta app ya tiene una mascota emparejada. Olvídala antes de emparejar otra."
    ConnectionStatus.INVALID_OFFER -> "El QR no contiene una oferta válida para esta plataforma. Pide una oferta nueva a la mascota y vuelve a escanearla."
    ConnectionStatus.OFFER_EXPIRED -> "La oferta venció. Pide una oferta nueva a la mascota y vuelve a escanearla."
    ConnectionStatus.CONFIRMATION_EXPIRED -> "Pasaron los 15 s sin tocar el sensor. Pide una oferta nueva a la mascota."
    ConnectionStatus.PAIRING_REJECTED -> "La mascota rechazó la oferta. Pide una oferta nueva y vuelve a intentarlo."
    ConnectionStatus.IDENTITY_CHANGED -> "La identidad de la mascota no coincide con la emparejada. Por seguridad no se envían órdenes. Comprueba que sea tu mascota."
    ConnectionStatus.ACCESS_DENIED -> "La mascota rechazó el acceso. Pulsa «Reintentar ahora»; si vuelve a pasar, empareja de nuevo."
    ConnectionStatus.ACCESS_LOST -> "La mascota rechazó el acceso dos veces y se borró el emparejamiento en esta app. Empareja de nuevo con una oferta nueva."
    ConnectionStatus.OFFLINE -> "Sin conexión con la mascota. Comprueba que esté encendida y en la misma red, o revisa la dirección."
    ConnectionStatus.RECONNECTING -> "Se perdió la conexión. Reconectando…"
    ConnectionStatus.INVALID_RESPONSE -> "La mascota respondió algo que la app no entiende. Reintenta en unos segundos."
    ConnectionStatus.UNCONFIRMED -> "No se supo si la mascota completó la operación. Pulsa «Reintentar ahora» para consultar su estado."
    ConnectionStatus.STORAGE_ERROR -> "No se pudo leer el emparejamiento guardado en este equipo. Reintenta la lectura."
    ConnectionStatus.REJECTED -> "La mascota rechazó la operación. Revisa su estado y vuelve a intentarlo."
}

/** Resume el estado de la conexión para el chip. */
internal fun ConnectionStatus.toLinkStatus(): PetLinkStatus = when (this) {
    ConnectionStatus.CONNECTED -> PetLinkStatus.CONNECTED
    ConnectionStatus.CONNECTING, ConnectionStatus.PAIRING, ConnectionStatus.REVOKING,
    ConnectionStatus.RECONNECTING -> PetLinkStatus.CHECKING
    ConnectionStatus.OFFLINE -> PetLinkStatus.OFFLINE
    ConnectionStatus.IDENTITY_CHANGED -> PetLinkStatus.IDENTITY_CHANGED
    ConnectionStatus.UNPAIRED, ConnectionStatus.FORGOTTEN, ConnectionStatus.REVOKED,
    ConnectionStatus.ACCESS_LOST -> PetLinkStatus.UNPAIRED
    ConnectionStatus.ALREADY_PAIRED, ConnectionStatus.INVALID_OFFER, ConnectionStatus.OFFER_EXPIRED,
    ConnectionStatus.CONFIRMATION_EXPIRED, ConnectionStatus.PAIRING_REJECTED, ConnectionStatus.ACCESS_DENIED,
    ConnectionStatus.INVALID_RESPONSE, ConnectionStatus.UNCONFIRMED, ConnectionStatus.STORAGE_ERROR,
    ConnectionStatus.REJECTED -> PetLinkStatus.ERROR
}
