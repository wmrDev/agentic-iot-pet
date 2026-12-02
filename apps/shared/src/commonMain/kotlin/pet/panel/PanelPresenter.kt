package pet.panel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pet.device.DeviceClient
import pet.device.DeviceClientException
import pet.device.DeviceFailure
import pet.history.EventGap
import pet.history.HistoryEvent
import pet.history.HistoryStore
import pet.protocol.Confirmation
import pet.protocol.ConfirmationState
import pet.protocol.DeviceState
import pet.protocol.ErrorCode
import pet.protocol.PanelAction
import pet.protocol.isValid
import pet.sync.HistorySync

enum class PanelFeedback {
    SENDING, INVALID_THRESHOLD, INVALID_DURATION, WAITING_FOR_TOUCH, APPLIED, REJECTED, CANCELLED, UNCONFIRMED,
}

data class PanelHistory(val bootId: String, val events: List<HistoryEvent>, val gaps: List<EventGap>)

data class PanelViewState(
    val snapshot: DeviceState? = null,
    val history: List<PanelHistory> = emptyList(),
    val readingError: DeviceFailure? = null,
    val historyError: Boolean = false,
    val busy: Boolean = false,
    val feedback: PanelFeedback? = null,
    val rejection: ErrorCode? = null,
    val confirmationAction: PanelAction? = null,
    val releaseUnconfirmed: Boolean = false,
)

class PanelPresenter(
    private val deviceId: String,
    private val client: DeviceClient,
    private val history: HistoryStore,
) {
    private val sync = HistorySync(deviceId, client, history)
    private val operation = Mutex()
    private val updates = MutableStateFlow(PanelViewState())
    val state = updates.asStateFlow()

    suspend fun monitor() {
        while (true) {
            refresh()
            delay(2_000)
        }
    }

    suspend fun refresh() {
        if (!operation.tryLock()) return
        try {
            val connected = try {
                showSnapshot(client.state())
                true
            } catch (error: DeviceClientException) {
                updates.update { it.copy(readingError = error.failure) }
                false
            }
            var failed = false
            if (connected) {
                try {
                    // Bound each poll even if events arrive as fast as they are read.
                    for (page in 1..4) {
                        if (sync.syncNext().events.isEmpty()) break
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    failed = true
                }
            }
            try {
                val boots = history.bootIds(deviceId).asReversed().map { boot ->
                    PanelHistory(boot, history.recentEvents(deviceId, boot), history.gaps(deviceId, boot))
                }
                updates.update { it.copy(history = boots, historyError = failed) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                updates.update { it.copy(historyError = true) }
            }
        } finally {
            operation.unlock()
        }
    }

    suspend fun setThreshold(input: String) {
        val value = input.trim().replace(',', '.').toDoubleOrNull()
        if (value == null || !PanelAction.SetConfig(soundThreshold = value).isValid()) {
            if (!state.value.busy) feedback(PanelFeedback.INVALID_THRESHOLD)
            return
        }
        act(PanelAction.SetConfig(soundThreshold = value))
    }

    suspend fun startStudy(input: String) {
        val minutes = input.trim().toIntOrNull()
        if (minutes == null || minutes !in 1..120) {
            if (!state.value.busy) feedback(PanelFeedback.INVALID_DURATION)
            return
        }
        act(PanelAction.StartStudy(minutes * 60_000))
    }

    suspend fun act(action: PanelAction) {
        require(action.isValid())
        val alreadyBusy = updates.getAndUpdate {
            if (it.busy) it else it.copy(
                busy = true, feedback = PanelFeedback.SENDING, rejection = null, releaseUnconfirmed = false,
            )
        }.busy
        if (alreadyBusy) return

        var locked = false
        var lease: DeviceState? = null
        try {
            operation.lock()
            locked = true
            val acquired = client.acquire()
            acquired.code?.let {
                feedback(PanelFeedback.REJECTED, it)
                return
            }
            val owned = checkNotNull(acquired.state)
            lease = owned
            showSnapshot(owned)

            val reply = client.send(action)
            reply.code?.let {
                feedback(PanelFeedback.REJECTED, it)
                return
            }
            val snapshot = checkNotNull(reply.state)
            showSnapshot(snapshot)
            val confirmation = reply.confirmation
            val outcome = if (confirmation == null) PanelFeedback.APPLIED else {
                feedback(PanelFeedback.WAITING_FOR_TOUCH, action = action)
                awaitTouch(snapshot, confirmation)
            }
            feedback(outcome)
        } catch (error: CancellationException) {
            feedback(PanelFeedback.UNCONFIRMED)
            throw error
        } catch (error: DeviceClientException) {
            if (error.failure == DeviceFailure.REJECTED) feedback(PanelFeedback.REJECTED, error.code)
            else feedback(PanelFeedback.UNCONFIRMED)
        } finally {
            try {
                val owned = lease
                if (owned != null && state.value.snapshot?.let { sameLease(it, owned) } == true) {
                    withContext(NonCancellable) {
                        val released = try {
                            withTimeoutOrNull(4_500) { client.release() }
                        } catch (_: DeviceClientException) {
                            null
                        }
                        released?.state?.let(::showSnapshot)
                        if (released == null || released.code != null) {
                            updates.update { it.copy(releaseUnconfirmed = true) }
                        }
                    }
                }
            } finally {
                updates.update { it.copy(busy = false) }
                if (locked) operation.unlock()
            }
        }
    }

    private suspend fun awaitTouch(original: DeviceState, pending: Confirmation): PanelFeedback {
        return withTimeoutOrNull(pending.expiresInMs.toLong() + 1_000) {
            while (true) {
                delay(500)
                val snapshot = client.state()
                showSnapshot(snapshot)
                if (snapshot.bootId != original.bootId) break
                val current = snapshot.confirmation ?: break
                if (current.id != pending.id || current.requestId != pending.requestId ||
                    current.leaseEpoch != pending.leaseEpoch
                ) break
                when (current.state) {
                    ConfirmationState.APPLIED -> return@withTimeoutOrNull PanelFeedback.APPLIED
                    ConfirmationState.CANCELLED -> return@withTimeoutOrNull PanelFeedback.CANCELLED
                    ConfirmationState.PENDING -> Unit
                }
                if (!sameLease(snapshot, original)) break
                if (snapshot.leaseRemainingMs <= 4_000 && client.renew().code != null) break
            }
            PanelFeedback.UNCONFIRMED
        } ?: PanelFeedback.UNCONFIRMED
    }

    private fun showSnapshot(snapshot: DeviceState) {
        updates.update { previous ->
            val state = previous.snapshot
            // Legacy acquire/renew/release ACKs carry lease data only. Preserve the last known panel fields.
            val current = if (snapshot.study == null && state?.bootId == snapshot.bootId) {
                snapshot.copy(study = state.study, alertMode = state.alertMode, soundLevel = snapshot.soundLevel ?: state.soundLevel, soundThreshold = state.soundThreshold)
            } else snapshot
            previous.copy(snapshot = current, readingError = null)
        }
    }

    private fun feedback(feedback: PanelFeedback, code: ErrorCode? = null, action: PanelAction? = null) {
        updates.update { it.copy(feedback = feedback, rejection = code, confirmationAction = action) }
    }

    private fun sameLease(snapshot: DeviceState, original: DeviceState): Boolean =
        snapshot.bootId == original.bootId && snapshot.leaseEpoch == original.leaseEpoch &&
            snapshot.ownerClientId != null && snapshot.ownerClientId == original.ownerClientId
}
