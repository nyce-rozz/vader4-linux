package vader4.core

import kotlin.test.*

class MacroRecorderTest {
    private fun mask(vararg keys: Int) = keys.fold(0) { m, k -> m or (1 shl k) }

    @Test fun `o primeiro aperto e o instante zero`() {
        val r = MacroRecorder(baseline = 0, capacity = 100)
        r.onButtons(0, 1000)
        r.onButtons(mask(4), 5003)
        r.onButtons(mask(4, 11), 5049)
        r.onButtons(mask(11), 5101)
        r.onButtons(0, 5203)
        assertEquals(listOf(Press(4, 0, 100), Press(11, 50, 150)), r.finish(6000).presses)
    }

    @Test fun `ignora botao ja apertado ao comecar e botoes que uma macro nao aperta`() {
        val r = MacroRecorder(baseline = mask(5), capacity = 100)
        r.onButtons(mask(5, Keys.M1), 100)
        r.onButtons(mask(Keys.M1), 200)
        r.onButtons(mask(4), 300)
        r.onButtons(0, 350)
        assertEquals(listOf(Press(4, 0, 50)), r.finish(400).presses)
    }

    @Test fun `parar com botao apertado solta no momento da parada`() {
        val r = MacroRecorder(0, 100)
        r.onButtons(mask(4), 0)
        assertEquals(listOf(Press(4, 0, 300)), r.finish(300).presses)
    }

    @Test fun `toque muito curto ainda dura 10 ms`() {
        val r = MacroRecorder(0, 100)
        r.onButtons(mask(4), 0)
        r.onButtons(0, 2)
        assertEquals(listOf(Press(4, 0, 10)), r.finish(300).presses)
    }

    @Test fun `toques rapidos do mesmo botao nao se sobrepoem`() {
        val r = MacroRecorder(0, 100)
        r.onButtons(mask(4), 0); r.onButtons(0, 2); r.onButtons(mask(4), 4); r.onButtons(0, 30)
        val t = r.finish(300)
        assertEquals(2, t.presses.size)
        assertNull(t.problem())
    }

    @Test fun `avisa quando enche e nunca passa da capacidade`() {
        val r = MacroRecorder(0, capacity = 4)
        assertTrue(r.onButtons(mask(4), 0))
        assertTrue(r.onButtons(mask(4, 5), 10))
        assertFalse(r.onButtons(mask(4, 5, 7), 20))
        val steps = r.finish(50).toSteps()
        assertEquals(4, steps.size)
        assertFalse(steps.any { it.key == 7 })
    }
}
