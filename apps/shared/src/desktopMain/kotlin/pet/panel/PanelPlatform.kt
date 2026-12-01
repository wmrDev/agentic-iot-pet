package pet.panel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import pet.connection.DeviceAddress
import pet.device.createDeviceClient
import pet.history.openHistoryStore
import pet.pairing.PairedDevice
import pet.security.WindowsSecretStore

@Composable
internal actual fun rememberPanelPresenter(device: PairedDevice, address: String?): PanelPresenter {
    val history = remember { openHistoryStore() }
    val secrets = remember { WindowsSecretStore() }
    DisposableEffect(history) { onDispose { history.close() } }
    val endpoint by rememberUpdatedState(address?.let(DeviceAddress::parse))
    return remember(device, history, secrets) {
        PanelPresenter(device.deviceId, createDeviceClient(device, secrets) { endpoint }, history)
    }
}
