package pet.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import pet.device.DeviceClient
import pet.device.DeviceClientException
import pet.device.DeviceFailure
import pet.pairing.PairedDevice
import pet.pairing.PairingClient
import pet.pairing.PairingException
import pet.pairing.PairingFailure
import pet.protocol.DeviceState
import pet.protocol.ErrorCode
import pet.protocol.canonicalUuid
import pet.security.SecretStore

enum class ConnectionStatus {
    UNPAIRED, CONNECTING, PAIRING, CONNECTED, REVOKING, REVOKED, FORGOTTEN, ALREADY_PAIRED,
    INVALID_OFFER, OFFER_EXPIRED, CONFIRMATION_EXPIRED, PAIRING_REJECTED, IDENTITY_CHANGED,
    ACCESS_DENIED, ACCESS_LOST, OFFLINE, INVALID_RESPONSE, UNCONFIRMED, STORAGE_ERROR, REJECTED,
}

class ConnectionViewState(
    val status: ConnectionStatus = ConnectionStatus.UNPAIRED,
    val device: PairedDevice? = null,
    val snapshot: DeviceState? = null,
    val busy: Boolean = false,
)

class ConnectionPresenter internal constructor(
    private val pairing: PairingClient,
    private val store: SecretStore,
    private val createClient: (PairedDevice) -> DeviceClient,
) {
    private val updates = MutableStateFlow(ConnectionViewState())
    val state = updates.asStateFlow()
    private val operation = Mutex()
    private var device: PairedDevice? = null
    private var client: DeviceClient? = null
    private var deniedOnce = false

    suspend fun connect() = act(ConnectionStatus.CONNECTING) { refresh() }

    suspend fun pair(payload: String) = act(ConnectionStatus.PAIRING) {
        if (restore() != null) {
            show(ConnectionStatus.ALREADY_PAIRED)
            return@act
        }
        val offer = pairing.decodeOffer(payload)
        // Write the reference first, so a restart can find the pairing even after an interrupted request.
        store.put(SELECTED_DEVICE, offer.deviceId.encodeToByteArray())
        val paired = try {
            pairing.pair(offer)
        } catch (error: PairingException) {
            store.delete(SELECTED_DEVICE)
            throw error
        }
        select(paired)
        refresh()
    }

    suspend fun revoke() = act(ConnectionStatus.REVOKING) {
        val paired = restore()
        if (paired == null) {
            show(ConnectionStatus.UNPAIRED)
        } else {
            checkNotNull(client).revokeSelf()
            forget(paired, ConnectionStatus.REVOKED)
        }
    }

    suspend fun forget() = act(ConnectionStatus.CONNECTING) {
        val paired = device
        if (paired != null) {
            forget(paired, ConnectionStatus.FORGOTTEN)
        } else {
            val id = selectedId()
            if (id == null) {
                show(ConnectionStatus.UNPAIRED)
            } else {
                // A damaged pin can make the pairing unreadable even when deletion is still possible.
                store.delete("pairing/$id/pin")
                store.delete("pairing/$id")
                clearSelection(ConnectionStatus.FORGOTTEN)
            }
        }
    }

    private fun restore(): PairedDevice? {
        if (device != null) return device
        val id = selectedId() ?: return null
        val paired = pairing.loadPaired(id)
        if (paired == null) store.delete(SELECTED_DEVICE) else select(paired)
        return paired
    }

    private fun selectedId() = store.get(SELECTED_DEVICE)?.decodeToString()?.takeIf(canonicalUuid::matches)

    private fun select(paired: PairedDevice) {
        client = createClient(paired)
        device = paired
        deniedOnce = false
    }

    private suspend fun refresh() {
        val paired = restore()
        if (paired == null) {
            show(ConnectionStatus.UNPAIRED)
            return
        }
        val snapshot = checkNotNull(client).state()
        deniedOnce = false
        show(ConnectionStatus.CONNECTED, snapshot)
    }

    private fun forget(paired: PairedDevice, status: ConnectionStatus) {
        pairing.forget(paired)
        clearSelection(status)
    }

    private fun clearSelection(status: ConnectionStatus) {
        device = null
        client = null
        deniedOnce = false
        store.delete(SELECTED_DEVICE)
        show(status)
    }

    private fun show(status: ConnectionStatus, snapshot: DeviceState? = null) {
        updates.update { ConnectionViewState(status, device, snapshot, it.busy) }
    }

    private suspend fun act(initial: ConnectionStatus, action: suspend () -> Unit) {
        if (!operation.tryLock()) return
        try {
            updates.value = ConnectionViewState(initial, device, busy = true)
            withContext(Dispatchers.IO) {
                try {
                    action()
                } catch (error: DeviceClientException) {
                    val paired = device
                    if (error.code != ErrorCode.UNAUTHENTICATED || paired == null) {
                        deniedOnce = false
                        throw error
                    }
                    if (deniedOnce) forget(paired, ConnectionStatus.ACCESS_LOST)
                    else {
                        deniedOnce = true
                        show(ConnectionStatus.ACCESS_DENIED)
                    }
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: PairingException) {
            show(when (error.failure) {
                PairingFailure.MALFORMED_OFFER -> ConnectionStatus.INVALID_OFFER
                PairingFailure.IDENTITY_MISMATCH -> ConnectionStatus.IDENTITY_CHANGED
                PairingFailure.LOCAL_OFFER_EXPIRED -> ConnectionStatus.OFFER_EXPIRED
                PairingFailure.UNCONFIRMED -> ConnectionStatus.UNCONFIRMED
                PairingFailure.SECRET_STORE_FAILED -> ConnectionStatus.STORAGE_ERROR
                PairingFailure.UNEXPECTED_RESPONSE -> ConnectionStatus.INVALID_RESPONSE
                PairingFailure.REJECTED -> when (error.code) {
                    ErrorCode.OFFER_EXPIRED -> ConnectionStatus.OFFER_EXPIRED
                    ErrorCode.CONFIRMATION_EXPIRED -> ConnectionStatus.CONFIRMATION_EXPIRED
                    else -> ConnectionStatus.PAIRING_REJECTED
                }
            })
        } catch (error: DeviceClientException) {
            show(when (error.failure) {
                DeviceFailure.TLS_IDENTITY -> ConnectionStatus.IDENTITY_CHANGED
                DeviceFailure.TRANSPORT -> ConnectionStatus.OFFLINE
                DeviceFailure.STORAGE, DeviceFailure.PAIRING_REQUIRED -> ConnectionStatus.STORAGE_ERROR
                DeviceFailure.UNCONFIRMED -> ConnectionStatus.UNCONFIRMED
                DeviceFailure.INVALID_RESPONSE -> ConnectionStatus.INVALID_RESPONSE
                else -> ConnectionStatus.REJECTED
            })
        } catch (_: Exception) {
            show(ConnectionStatus.STORAGE_ERROR)
        } finally {
            updates.update { ConnectionViewState(it.status, device, it.snapshot) }
            operation.unlock()
        }
    }

    private companion object {
        const val SELECTED_DEVICE = "ui/selected-device"
    }
}
