package pet.panel

import androidx.compose.runtime.Composable
import pet.pairing.PairedDevice

@Composable
internal expect fun rememberPanelPresenter(device: PairedDevice, address: String?): PanelPresenter
