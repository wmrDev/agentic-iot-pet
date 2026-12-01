package pet.sync

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pet.device.DeviceClient
import pet.device.DeviceClientException
import pet.device.createDeviceClient
import pet.device.invalidResponse
import pet.history.EventPage
import pet.history.HistoryStore
import pet.history.SyncCursor
import pet.pairing.PairedDevice
import pet.protocol.ErrorCode
import pet.security.SecretStore

/** One page at a time for a single pairing. Poll again while pages contain events. */
class HistorySync internal constructor(
    private val deviceId: String,
    private val client: DeviceClient,
    private val history: HistoryStore,
) {
    constructor(device: PairedDevice, secrets: SecretStore, history: HistoryStore) :
        this(device.deviceId, createDeviceClient(device, secrets), history)

    private val mutex = Mutex()

    suspend fun syncNext(): EventPage = mutex.withLock {
        val previous = history.cursor(deviceId)
        if (previous == null) return@withLock readBoot(previous)
        val page = try {
            client.syncAfter(previous)
        } catch (failure: DeviceClientException) {
            if (failure.code != ErrorCode.STALE_BOOT) throw failure
            return@withLock readBoot(previous)
        }
        history.applyPage(deviceId, previous, page)
        page
    }

    private suspend fun readBoot(previous: SyncCursor?): EventPage {
        val initial = SyncCursor(client.state().bootId, 0)
        val page = client.syncAfter(initial)
        try {
            history.applyNewBootPage(deviceId, previous, initial, page)
        } catch (_: IllegalArgumentException) {
            invalidResponse()
        }
        return page
    }
}
