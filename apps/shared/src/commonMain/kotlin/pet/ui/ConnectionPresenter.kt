package pet.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pet.connection.DeviceAddress
import pet.device.DeviceClient
import pet.device.DeviceClientException
import pet.device.DeviceFailure
import pet.pairing.PairedDevice
import pet.pairing.PairingClient
import pet.pairing.PairingException
import pet.pairing.PairingFailure
import pet.pairing.PairingOffer
import pet.protocol.DeviceState
import pet.protocol.ErrorCode
import pet.protocol.canonicalUuid
import pet.security.SecretStore
import kotlin.random.Random
import kotlin.time.TimeSource

enum class ConnectionStatus {
    UNPAIRED, CONNECTING, PAIRING, CONNECTED, REVOKING, REVOKED, FORGOTTEN, ALREADY_PAIRED,
    INVALID_OFFER, OFFER_EXPIRED, CONFIRMATION_EXPIRED, PAIRING_REJECTED, IDENTITY_CHANGED,
    ACCESS_DENIED, ACCESS_LOST, OFFLINE, RECONNECTING, INVALID_RESPONSE, UNCONFIRMED, STORAGE_ERROR, REJECTED,
}

data class ConnectionRetry(val attempt: Int, val atMs: Long)

class ConnectionViewState(
    val status: ConnectionStatus = ConnectionStatus.UNPAIRED,
    val device: PairedDevice? = null,
    val snapshot: DeviceState? = null,
    val busy: Boolean = false,
    val retry: ConnectionRetry? = null,
    val address: String? = null,
)

class ConnectionPresenter internal constructor(
    private val pairing: PairingClient,
    private val store: SecretStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val nowMs: () -> Long = TimeSource.Monotonic.markNow().let { clock ->
        { clock.elapsedNow().inWholeMilliseconds }
    },
    private val random: Random = Random.Default,
    private val createClient: (PairedDevice, () -> DeviceAddress?) -> DeviceClient,
) {
    private val updates = MutableStateFlow(ConnectionViewState())
    val state = updates.asStateFlow()
    private val operation = Mutex()
    private var device: PairedDevice? = null
    private var client: DeviceClient? = null
    private var manualAddress: DeviceAddress? = null
    private var deniedOnce = false

    suspend fun connect() = act(ConnectionStatus.CONNECTING, waitForLock = true) { refresh() }

    /** Runs while the signed-in connection screen is active. Automatic probes only read state. */
    suspend fun monitor() {
        probe()
        while (true) {
            val current = state.first { !it.busy && (it.status == ConnectionStatus.CONNECTED || it.retry != null) }
            val waitMs = current.retry?.let(::remainingRetryMs) ?: PROBE_INTERVAL_MS
            val changed = withTimeoutOrNull(waitMs.coerceAtLeast(1)) { state.first { it !== current } }
            if (changed == null) probe(current)
        }
    }

    private suspend fun probe(expected: ConnectionViewState? = null) = act(
        if (expected?.status == ConnectionStatus.CONNECTED) ConnectionStatus.CONNECTED else ConnectionStatus.CONNECTING,
        waitForLock = true,
        shouldStart = { it.status != ConnectionStatus.IDENTITY_CHANGED && (expected == null || it === expected) },
    ) { refresh() }

    internal fun remainingRetryMs(retry: ConnectionRetry): Long = (retry.atMs - nowMs()).coerceAtLeast(0)

    /** Returns false for invalid syntax. A valid address is saved after a pinned, authenticated state read. */
    suspend fun setManualAddress(input: String): Boolean {
        val candidate = DeviceAddress.parse(input) ?: return false
        act(ConnectionStatus.CONNECTING, waitForLock = true) {
            if (restore() == null) {
                showMissingPairing()
                return@act
            }
            val previous = manualAddress
            if (candidate == previous) {
                refresh()
                return@act
            }
            manualAddress = candidate
            var verified = false
            try {
                refresh(saveAddress = candidate)
                verified = true
            } catch (error: DeviceClientException) {
                if (error.code != ErrorCode.UNAUTHENTICATED) throw error
                show(ConnectionStatus.ACCESS_DENIED)
            } finally {
                if (!verified) manualAddress = previous
            }
        }
        return true
    }

    /** Returns false when another connection operation already holds the lock. */
    suspend fun pair(payload: String): Boolean = pairWithOffer { decodeOffer(payload) }

    internal fun decodeOffer(payload: String): PairingOffer = pairing.decodeOffer(payload)

    internal suspend fun pair(offer: PairingOffer): Boolean = pairWithOffer { offer }

    private suspend fun pairWithOffer(decode: () -> PairingOffer) = act(ConnectionStatus.PAIRING) {
        if (restore() != null) {
            show(ConnectionStatus.ALREADY_PAIRED)
            return@act
        }
        if (selectedId() != null) {
            show(ConnectionStatus.UNCONFIRMED)
            return@act
        }
        val offer = decode()
        // Write the reference first, so a restart can find the pairing even after an interrupted request.
        store.put(SELECTED_DEVICE, offer.deviceId.encodeToByteArray())
        val paired = try {
            pairing.pair(offer)
        } catch (error: PairingException) {
            if (error.failure != PairingFailure.UNCONFIRMED) store.delete(SELECTED_DEVICE)
            throw error
        }
        select(paired)
        refresh()
    }

    suspend fun revoke() = act(ConnectionStatus.REVOKING, waitForLock = true) {
        val paired = restore()
        if (paired == null) {
            showMissingPairing()
        } else {
            checkNotNull(client).revokeSelf()
            forget(paired, ConnectionStatus.REVOKED)
        }
    }

    suspend fun forget() = act(ConnectionStatus.CONNECTING, waitForLock = true) {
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
                clearSelection(id, ConnectionStatus.FORGOTTEN)
            }
        }
    }

    private fun restore(): PairedDevice? {
        if (device != null) return device
        val id = selectedId() ?: return null
        return pairing.loadPaired(id)?.also(::select)
    }

    private fun selectedId() = store.get(SELECTED_DEVICE)?.decodeToString()?.takeIf(canonicalUuid::matches)

    private fun select(paired: PairedDevice) {
        manualAddress = try {
            store.get(addressAlias(paired.deviceId))?.decodeToString()?.let(DeviceAddress::parse)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // An unreadable address hint does not invalidate the pairing.
            null
        }
        client = createClient(paired) { manualAddress }
        device = paired
        deniedOnce = false
    }

    private suspend fun refresh(saveAddress: DeviceAddress? = null) {
        val paired = restore()
        if (paired == null) {
            showMissingPairing()
            return
        }
        val snapshot = checkNotNull(client).state()
        if (saveAddress != null) {
            store.put(addressAlias(paired.deviceId), saveAddress.toString().encodeToByteArray())
        }
        deniedOnce = false
        show(ConnectionStatus.CONNECTED, snapshot)
    }

    private fun showMissingPairing() {
        show(if (selectedId() == null) ConnectionStatus.UNPAIRED else ConnectionStatus.UNCONFIRMED)
    }

    private fun forget(paired: PairedDevice, status: ConnectionStatus) {
        pairing.forget(paired)
        clearSelection(paired.deviceId, status)
    }

    private fun clearSelection(id: String, status: ConnectionStatus) {
        device = null
        client = null
        manualAddress = null
        deniedOnce = false
        store.delete(addressAlias(id))
        store.delete(SELECTED_DEVICE)
        show(status)
    }

    private fun addressLabel() = device?.let { manualAddress?.toString() ?: "${it.host}:${it.port}" }

    private fun show(status: ConnectionStatus, snapshot: DeviceState? = null, retry: ConnectionRetry? = null) {
        updates.update { ConnectionViewState(status, device, snapshot, it.busy, retry, addressLabel()) }
    }

    private fun scheduleRetry(previous: ConnectionRetry?) {
        val attempt = (previous?.attempt ?: 0).coerceAtMost(Int.MAX_VALUE - 1) + 1
        val ceilingMs = minOf(30_000L, 1000L shl (attempt - 1).coerceAtMost(5))
        val delayMs = ceilingMs - random.nextLong(ceilingMs / 2 + 1)
        val status = if (attempt == 1) ConnectionStatus.OFFLINE else ConnectionStatus.RECONNECTING
        show(status, retry = ConnectionRetry(attempt, nowMs() + delayMs))
    }

    private suspend fun act(
        initial: ConnectionStatus,
        waitForLock: Boolean = false,
        shouldStart: (ConnectionViewState) -> Boolean = { true },
        action: suspend () -> Unit,
    ): Boolean {
        if (waitForLock) operation.lock() else if (!operation.tryLock()) return false
        val previous = updates.value
        if (!shouldStart(previous)) {
            operation.unlock()
            return false
        }
        val scheduled = previous.retry?.takeIf { initial == ConnectionStatus.CONNECTING }
        val starting = ConnectionViewState(
            if (scheduled == null) initial else ConnectionStatus.RECONNECTING,
            device,
            snapshot = previous.snapshot.takeIf { initial == ConnectionStatus.CONNECTED },
            busy = true,
            retry = scheduled,
            address = addressLabel(),
        )
        try {
            updates.value = starting
            withContext(io) {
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
            updates.compareAndSet(starting, previous)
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
            if (error.failure == DeviceFailure.TRANSPORT && device != null) {
                scheduleRetry(scheduled)
            } else show(when (error.failure) {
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
            updates.update { ConnectionViewState(it.status, device, it.snapshot, retry = it.retry, address = addressLabel()) }
            operation.unlock()
        }
        return true
    }

    private companion object {
        const val SELECTED_DEVICE = "ui/selected-device"
        const val PROBE_INTERVAL_MS = 10_000L

        fun addressAlias(id: String) = "ui/address/$id"
    }
}
