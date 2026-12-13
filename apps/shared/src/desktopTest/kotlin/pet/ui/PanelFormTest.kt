package pet.ui

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/**
 * Lo escrito en «Umbral» y «Duración» no se pierde al cambiar de pestaña. Composición sin
 * interfaz (solo el runtime de Compose): el formulario está por encima de las pestañas, como
 * en [PanelContent], y cada pestaña guarda su propio `remember`, como hacían los campos antes.
 */
class PanelFormTest {
    @Test
    fun formSurvivesTabChangesAndResetsOnlyForAnotherPresenter() = composeHeadless { recompose ->
        var tab by mutableStateOf(PanelTab.HOME)
        var key by mutableStateOf<Any>("presentador A")
        val forms = mutableListOf<PanelForm>()
        val tabLocals = mutableListOf<Any>()

        setContent {
            val form = rememberPanelForm(key)
            forms += form
            when (tab) {
                PanelTab.HOME -> TabLocal(tabLocals)
                PanelTab.STUDY -> TabLocal(tabLocals)
                PanelTab.HISTORY, PanelTab.CONNECTION -> Unit
            }
        }
        val first = forms.last()
        val homeLocal = tabLocals.last()
        first.threshold = "0,5"
        first.duration = "40"

        for (next in listOf(PanelTab.STUDY, PanelTab.HISTORY, PanelTab.CONNECTION, PanelTab.HOME)) {
            tab = next
            recompose()
        }
        // Control: lo recordado dentro de una pestaña sí se pierde (la causa del defecto).
        assertNotSame(homeLocal, tabLocals.last())
        assertSame(first, forms.last())
        assertEquals("0,5", forms.last().threshold)
        assertEquals("40", forms.last().duration)

        key = "presentador B"
        recompose()
        assertNotSame(first, forms.last())
        assertEquals("", forms.last().threshold)
        assertEquals(PanelForm.DEFAULT_DURATION, forms.last().duration)
    }

    @Test
    fun saverKeepsTypedText() {
        val form = PanelForm(threshold = "0,35", duration = "90")
        val saved = with(PanelForm.Saver) { SaverScope { true }.save(form) }!!
        val restored = PanelForm.Saver.restore(saved)!!
        assertEquals("0,35", restored.threshold)
        assertEquals("90", restored.duration)
    }
}

@Composable
private fun TabLocal(seen: MutableList<Any>) {
    seen += remember { Any() }
}

private class NoNodes : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
}

/** Compone sin interfaz y entrega una función que aplica los cambios de estado pendientes. */
private fun composeHeadless(block: suspend Composition.(recompose: suspend () -> Unit) -> Unit) = runBlocking {
    val clock = BroadcastFrameClock()
    withContext(clock) {
        val recomposer = Recomposer(coroutineContext)
        val runner = launch { recomposer.runRecomposeAndApplyChanges() }
        val composition = Composition(NoNodes(), recomposer)
        try {
            composition.block {
                Snapshot.sendApplyNotifications()
                repeat(5) { yield() }
                clock.sendFrame(System.nanoTime())
                repeat(5) { yield() }
            }
        } finally {
            composition.dispose()
            recomposer.cancel()
            runner.cancel()
        }
    }
}
