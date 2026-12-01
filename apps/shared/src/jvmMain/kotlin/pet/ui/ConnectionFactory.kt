package pet.ui

import pet.device.createDeviceClient
import pet.device.pinnedPairingTransport
import pet.pairing.PairingClient
import pet.protocol.ClientPlatform
import pet.security.SecretStore
import kotlin.time.TimeSource

fun createConnectionPresenter(store: SecretStore, platform: ClientPlatform): ConnectionPresenter {
    val start = TimeSource.Monotonic.markNow()
    val pairing = PairingClient(
        pinnedPairingTransport,
        store,
        { start.elapsedNow().inWholeMilliseconds },
        System::currentTimeMillis,
        platform,
        if (platform == ClientPlatform.ANDROID) "Android" else "Windows",
        {},
    )
    return ConnectionPresenter(pairing, store) { device, address -> createDeviceClient(device, store, address) }
}
