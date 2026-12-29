package vader4.core

import kotlin.test.*

class MacroTrackTest {
    @Test fun `passos viram apertos com inicio e duracao`() {
        val t = MacroTrack.from(listOf(press(4, 0), press(11, 30), release(4, 80), release(11, 200), press(4, 210), release(4, 250)))
        assertEquals(listOf(Press(4, 0, 80), Press(11, 30, 170), Press(4, 210, 40)), t.presses)
        assertEquals(250, t.durationMs)
    }

    @Test fun `apertos viram passos em ordem e soltam antes de apertar`() {
        val steps = MacroTrack(listOf(Press(5, 50, 20), Press(4, 0, 50), Press(4, 50, 10))).toSteps()
        assertEquals(listOf(press(4, 0), release(4, 50), press(5, 50), press(4, 50), release(4, 60), release(5, 70)).toSet(), steps.toSet())
        assertEquals(steps.map { it.ms }.sorted(), steps.map { it.ms })
        assertTrue(steps.indexOf(release(4, 50)) < steps.indexOf(press(4, 50)))
    }

    @Test fun `botao que nunca solta e solto no fim`() {
        assertEquals(listOf(Press(4, 0, 110)), MacroTrack.from(listOf(press(4, 0), press(5, 90), release(5, 100))).presses.filter { it.key == 4 })
    }

    @Test fun `passos que o app nao edita sobrevivem`() {
        val stick = MacroStep(40, 163, 2)
        val t = MacroTrack.from(listOf(press(4, 0), stick, release(4, 80)))
        assertEquals(listOf(stick), t.others)
        assertEquals(listOf(press(4, 0), stick, release(4, 80)), t.toSteps())
    }

    @Test fun `o mesmo botao nao pode ser apertado duas vezes ao mesmo tempo`() {
        assertNotNull(MacroTrack(listOf(Press(4, 0, 50), Press(4, 40, 50))).problem())
        assertNull(MacroTrack(listOf(Press(4, 0, 50), Press(4, 50, 50))).problem())
        assertNotNull(MacroTrack(emptyList()).problem())
    }
}
