package vader4.core

import kotlin.test.*

class WirelessEngineTest {
    private var now = 5000L

    private inner class FakePort : PadPort {
        var present = true
        var failure: String? = null
        var opened = false
        val input = ArrayDeque<IntArray>()
        val seen = HashMap<Pair<Int, Int>, Int>() // o que o jogo vê agora
        val history = mutableListOf<Triple<Long, Int, Int>>()

        override fun open(): Boolean { failure?.let { throw PadException(it) }; opened = present; return present }
        override fun read(timeoutMs: Int): IntArray? {
            if (!present) return null
            input.removeFirstOrNull()?.let { return it }
            now += timeoutMs
            return IntArray(0)
        }
        override fun write(events: IntArray) {
            assertTrue(opened)
            assertEquals(listOf(0, 0, 0), events.takeLast(3), "todo grupo termina com SYN")
            for (i in events.indices step 3) if (events[i] != 0) {
                seen[events[i] to events[i + 1]] = events[i + 2]
                history += Triple(now, events[i + 1], events[i + 2])
            }
        }
        override fun close() { opened = false }
    }

    private val port = FakePort()
    private val engine = WirelessEngine(port) { now }
    private fun send(vararg e: Int) { port.input += e + intArrayOf(0, 0, 0); engine.step() }
    private fun key(code: Int, down: Boolean) = send(1, code, if (down) 1 else 0)
    private fun axis(code: Int, v: Int) = send(3, code, v)
    private fun seenKey(code: Int) = port.seen[1 to code] ?: 0
    private fun seenAxis(code: Int) = port.seen[3 to code] ?: 0
    private fun run(ms: Long) { val end = now + ms; repeat(1000) { if (now < end) engine.step() }; assertTrue(now >= end, "o laço não anda") }
    private fun start(c: PadConfig = blankConfig()) { engine.setConfig(c); engine.step() }

    @Test fun `botoes, direcional e guide chegam ao jogo`() {
        start()
        assertEquals(WirelessEngine.State.ON, engine.state)
        for ((from, to) in listOf(304 to 304, 305 to 305, 307 to 307, 308 to 308, 310 to 310, 311 to 311, 314 to 314, 315 to 315, 317 to 317, 318 to 318, 398 to 316)) {
            key(from, true); assertEquals(1, seenKey(to), "botão $from")
            key(from, false); assertEquals(0, seenKey(to), "botão $from")
        }
        axis(16, -1); assertEquals(-1, seenAxis(16))
        axis(16, 1); assertEquals(1, seenAxis(16))
        axis(16, 0); assertEquals(0, seenAxis(16))
        axis(17, 1); assertEquals(1, seenAxis(17))
    }

    @Test fun `analogicos e gatilhos vao inteiros nos eixos do Xbox`() {
        start()
        axis(0, -128); assertEquals(-32768, seenAxis(0))
        axis(1, 127); assertEquals(32767, seenAxis(1))
        axis(2, 64); assertTrue(seenAxis(3) in 16000..17000)
        axis(5, 0); assertEquals(0, seenAxis(4))
        axis(10, 90); assertEquals(90, seenAxis(2))
        axis(9, 255); assertEquals(255, seenAxis(5))
    }

    @Test fun `extra trocado aperta o botao e gatilho trocado nao vaza a forca`() {
        start(blankConfig().remap(Keys.M1, Keys.RT).remap(Keys.LT, Keys.A).remap(Keys.C, Keys.L3).remap(Keys.Z, Keys.UP))
        key(161, true); assertEquals(255, seenAxis(5))
        key(161, false); assertEquals(0, seenAxis(5))
        send(3, 10, 200, 1, 312, 1)
        assertEquals(0, seenAxis(2)); assertEquals(1, seenKey(304))
        key(256, true); assertEquals(1, seenKey(317))
        key(28, true); assertEquals(-1, seenAxis(17))
    }

    @Test fun `os quatro botoes de tras sao reconhecidos`() {
        start(blankConfig().remap(Keys.M1, Keys.A).remap(Keys.M2, Keys.B).remap(Keys.M3, Keys.X).remap(Keys.M4, Keys.Y))
        for ((from, to) in listOf(161 to 304, 402 to 305, 403 to 307, 377 to 308)) {
            key(from, true); assertEquals(1, seenKey(to), "tecla $from")
        }
    }

    @Test fun `macro toca no tempo certo pelo laco`() {
        start(blankConfig().withMacro(Macro(Keys.M2, PlayMode.ONCE, 0, MacroTrack(listOf(Press(Keys.X, 0, 60), Press(Keys.RB, 100, 60))).toSteps())))
        val t = now
        key(402, true); run(400)
        assertEquals(listOf(Triple(t, 307, 1), Triple(t + 60, 307, 0), Triple(t + 100, 311, 1), Triple(t + 160, 311, 0)), port.history)
    }

    @Test fun `gravar devolve os botoes crus e cala o jogo ate parar`() {
        start(blankConfig().remap(Keys.M1, Keys.B))
        val first = engine.record()
        assertEquals(listOf(now, 0L), first.toList())
        val t = now
        key(304, true)
        now += 40; key(304, false)
        assertEquals(listOf(t, 1L shl Keys.A, t + 40, 0L), engine.record().toList())
        assertEquals(0, seenKey(304)); assertTrue(port.history.isEmpty())
        axis(0, 100); assertEquals(0, seenAxis(0))
        run(2000) // parou de pedir: o jogo volta a receber
        key(304, true); assertEquals(1, seenKey(304))
        assertTrue(seenAxis(0) > 20000)
    }

    @Test fun `controle some e volta`() {
        start()
        key(304, true)
        port.present = false
        engine.step()
        assertFalse(port.opened)
        assertEquals(WirelessEngine.State.WAITING, engine.state)
        port.seen.clear(); port.present = true
        engine.step()
        assertEquals(WirelessEngine.State.ON, engine.state)
        assertEquals(0, seenKey(304)) // o aperto antigo não fica preso
        key(305, true); assertEquals(1, seenKey(305))
    }

    @Test fun `falha ao abrir aparece com o motivo e tenta de novo`() {
        port.failure = "sem acesso"
        start()
        assertEquals(WirelessEngine.State.FAILED, engine.state)
        assertEquals("sem acesso", engine.problem)
        port.failure = null
        engine.step()
        assertEquals(WirelessEngine.State.ON, engine.state)
        assertNull(engine.problem)
    }

    @Test fun `troca de perfil vale na hora`() {
        start(blankConfig().remap(Keys.M1, Keys.A))
        key(161, true); key(161, false)
        engine.setConfig(blankConfig().remap(Keys.M1, Keys.B))
        key(161, true)
        assertEquals(1, seenKey(305)); assertEquals(0, seenKey(304))
    }

    @Test fun `fechar solta o controle`() {
        start(); engine.close()
        assertFalse(port.opened)
    }
}
