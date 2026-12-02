package pet.panel

import java.nio.file.Files
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import pet.device.DeviceClient
import pet.history.EventKind
import pet.history.EventPage
import pet.history.HistoryEvent
import pet.history.SyncCursor
import pet.history.openHistoryStore
import pet.protocol.AlertMode
import pet.protocol.Confirmation
import pet.protocol.ConfirmationState
import pet.protocol.DeviceState
import pet.protocol.ErrorCode
import pet.protocol.Expression
import pet.protocol.PanelAction
import pet.protocol.Reply
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PanelPresenterTest {
    @Test
    fun invalidThresholdNeverAcquiresOrSends() = withPanel { panel, client ->
        panel.setThreshold("NaN")
        assertEquals(PanelFeedback.INVALID_THRESHOLD, panel.state.value.feedback)
        assertTrue(client.calls.isEmpty())
    }

    @Test
    fun rejectionRemainsVisibleAndReleasesControl() = withPanel { panel, client ->
        panel.act(PanelAction.PauseStudy)
        assertEquals(ErrorCode.WRONG_PHASE, panel.state.value.rejection)
        assertEquals(PanelFeedback.REJECTED, panel.state.value.feedback)
        assertEquals(listOf("acquire", "send", "release"), client.calls)
    }

    @Test
    fun persistedHistoryIncludesMissingEvents() = withPanel { panel, _ ->
        panel.refresh()
        assertEquals(3L, panel.state.value.history.single().events.single().sequence)
        assertEquals(1L, panel.state.value.history.single().gaps.single().firstMissing)
        assertEquals(2L, panel.state.value.history.single().gaps.single().lastMissing)
    }

    @Test
    fun waitsForMatchingConfirmationAndReleasesAfterResult() {
        for ((terminal, feedback) in listOf(
            ConfirmationState.APPLIED to PanelFeedback.APPLIED,
            ConfirmationState.CANCELLED to PanelFeedback.CANCELLED,
        )) {
            withPanel { panel, client ->
                client.answer = Reply(id, client.owned, null, client.confirmation)
                val task = launch { panel.act(PanelAction.SetAlert(AlertMode.MANUAL)) }
                delay(1)
                assertEquals(PanelFeedback.WAITING_FOR_TOUCH, panel.state.value.feedback)
                assertEquals(PanelAction.SetAlert(AlertMode.MANUAL), panel.state.value.confirmationAction)
                assertEquals(listOf("acquire", "send"), client.calls)
                client.result = client.confirmation.copy(state = terminal, expiresInMs = 0)
                advanceUntilIdle()
                task.join()
                assertEquals(feedback, panel.state.value.feedback)
                assertEquals(null, panel.state.value.confirmationAction)
                assertEquals("release", client.calls.last())
            }
        }
    }

    private fun withPanel(test: suspend kotlinx.coroutines.test.TestScope.(PanelPresenter, FakeClient) -> Unit) = runTest {
        val directory = Files.createTempDirectory("pet-panel-test").toFile()
        try {
            openHistoryStore(directory).use { history ->
                val client = FakeClient()
                test(PanelPresenter(id, client, history), client)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    private class FakeClient : DeviceClient {
        val calls = mutableListOf<String>()
        val owned = DeviceState(id, Expression.IDLE, id, 1, 6000, 0, alertMode = AlertMode.AUTO)
        val confirmation = Confirmation(1, id, 1, 15_000)
        var result: Confirmation? = confirmation
        var answer = Reply(id, null, ErrorCode.WRONG_PHASE)

        override suspend fun state() = owned.copy(confirmation = result)
        override suspend fun acquire() = Reply(id, owned, null).also { calls += "acquire" }
        override suspend fun release() = Reply(id, owned.copy(ownerClientId = null, leaseRemainingMs = 0), null)
            .also { calls += "release" }
        override suspend fun renew() = Reply(id, owned, null).also { calls += "renew" }
        override suspend fun send(action: PanelAction) = answer.also { calls += "send" }
        override suspend fun setExpression(expression: Expression, durationMs: Int): Reply = error("Unexpected expression")
        override suspend fun revokeSelf(): Unit = error("Unexpected revocation")
        override suspend fun syncAfter(cursor: SyncCursor?): EventPage {
            val next = SyncCursor(id, 3)
            return if (cursor == next) EventPage(emptyList(), next, false)
            else EventPage(listOf(HistoryEvent(3, 200, EventKind.TOUCH, 1)), next, true)
        }
    }

    private companion object {
        const val id = "11111111-1111-4111-8111-111111111111"
    }
}
