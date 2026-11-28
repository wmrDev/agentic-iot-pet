package pet.pairing

import pet.control.MonotonicClock
import pet.protocol.ClientPlatform
import pet.security.SecretStore

/**
 * App side of contracts/EMPAREJAMIENTO.md: validates the offer locally, pins the key fingerprint during the
 * handshake, sends `POST /v1/pair` and repeats the exact request every 1 000 ms while it receives 202.
 * Only after a 200 it writes `pairing/<device_id>/pin` and then `pairing/<device_id>` (the credential); if a
 * write fails, both aliases are deleted (D15). A pinned fingerprint is never replaced.
 */
class PairingClient(
    private val transport: TlsTransport,
    private val store: SecretStore,
    private val clock: MonotonicClock,
    private val civilClock: CivilClock,
    private val clientKind: ClientPlatform,
    private val clientName: String,
    private val log: PairingLog,
) {
    /** Strictly parses the QR/USB offer before any connection. Throws [PairingException] with `MALFORMED_OFFER`. */
    fun decodeOffer(payload: String): PairingOffer = TODO("T02 paso 3")

    /** Pairs with the device named by [offer]. Throws [PairingException] on any outcome other than 200 `applied`. */
    suspend fun pair(offer: PairingOffer): PairedDevice = TODO("T02 paso 3")

    /**
     * Loads a pairing. It counts only with both aliases and a `/pin` that parses with [deviceId]; otherwise the
     * remaining alias is deleted and null is returned (D15).
     */
    fun loadPaired(deviceId: String): PairedDevice? = TODO("T02 paso 3")

    /**
     * Reads `GET /v1/state` over the pinned identity and returns whether it was authorised. Both aliases are
     * deleted only after two consecutive 401 on distinct requests with a correct handshake (D15). A different
     * fingerprint replaces nothing and keeps the aliases.
     */
    suspend fun checkAccess(device: PairedDevice): Boolean = TODO("T02 paso 3")

    /** Manual forget: deletes both aliases of [device]. */
    fun forget(device: PairedDevice): Unit = TODO("T02 paso 3")
}
