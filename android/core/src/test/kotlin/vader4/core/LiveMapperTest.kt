package vader4.core

import kotlin.test.*

class LiveMapperTest {
    private val out = mutableListOf<Pair<Long, Int>>()
    private var now = 1000L
    private val mapper = LiveMapper()

    private fun bits(vararg keys: Int) = keys.fold(0) { m, k -> m or (1 shl k) }
    private fun use(c: PadConfig) = mapper.setConfig(c, now) { out += now to it }
    private fun hold(vararg keys: Int) = mapper.onButtons(bits(*keys), now) { out += now to it }

    /** Anda no tempo como o laço de verdade: dorme até o próximo passo. */
    private fun run(ms: Long) {
        val end = now + ms
        while (true) {
            val next = mapper.nextAt ?: break
            if (next > end) break
            now = maxOf(now, next)
            mapper.advance(now) { out += now to it }
        }
        now = end
    }

    private fun macro(mode: PlayMode, interval: Int = 0, vararg p: Press) = blankConfig().withMacro(Macro(Keys.M1, mode, interval, MacroTrack(p.toList()).toSteps()))

    @Test fun `botao comum passa direto e extra no padrao nao faz nada`() {
        use(blankConfig())
        hold(Keys.A); hold(Keys.A, Keys.M1); hold(Keys.M1); hold()
        assertEquals(listOf(bits(Keys.A), 0), out.map { it.second })
    }

    @Test fun `botao trocado aperta o outro`() {
        use(blankConfig().remap(Keys.M3, Keys.RB).remap(Keys.A, Keys.B))
        hold(Keys.M3); hold(Keys.M3, Keys.A); hold()
        assertEquals(listOf(bits(Keys.RB), bits(Keys.RB, Keys.B), 0), out.map { it.second })
    }

    @Test fun `dois botoes no mesmo destino so soltam quando os dois soltam`() {
        use(blankConfig().remap(Keys.M3, Keys.A))
        hold(Keys.M3); hold(Keys.M3, Keys.A); hold(Keys.A); hold()
        assertEquals(listOf(bits(Keys.A), 0), out.map { it.second })
    }

    @Test fun `macro toca uma vez nos tempos certos mesmo soltando o botao`() {
        use(macro(PlayMode.ONCE, 0, Press(Keys.DOWN, 0, 120), Press(Keys.X, 80, 90)))
        hold(Keys.M1); run(30); hold(); run(1000)
        assertEquals(
            listOf(1000L to bits(Keys.DOWN), 1080L to bits(Keys.DOWN, Keys.X), 1120L to bits(Keys.X), 1170L to 0),
            out,
        )
        assertNull(mapper.nextAt)
    }

    @Test fun `apertar de novo durante a macro nao recomeca`() {
        use(macro(PlayMode.ONCE, 0, Press(Keys.X, 0, 200)))
        hold(Keys.M1); run(50); hold(); run(10); hold(Keys.M1); run(1000)
        assertEquals(listOf(1000L to bits(Keys.X), 1200L to 0), out)
    }

    @Test fun `repete enquanto segura e solta tudo ao soltar`() {
        use(macro(PlayMode.WHILE_HELD, 50, Press(Keys.X, 0, 100)))
        hold(Keys.M1); run(320); hold(); run(500)
        assertEquals(listOf(1000L, 1100L, 1150L, 1250L, 1300L, 1320L), out.map { it.first })
        assertEquals(0, out.last().second)
    }

    @Test fun `repeticao sem intervalo ainda solta o botao entre as voltas`() {
        use(macro(PlayMode.WHILE_HELD, 0, Press(Keys.X, 0, 50)))
        hold(Keys.M1); run(200)
        assertTrue(out.size >= 5)
        out.zipWithNext().forEach { (a, b) -> assertTrue(b.first - a.first >= LiveMapper.MIN_GAP_MS); assertNotEquals(a.second, b.second) }
    }

    @Test fun `liga e desliga com um toque`() {
        use(macro(PlayMode.TOGGLE, 100, Press(Keys.X, 0, 100)))
        hold(Keys.M1); hold(); run(450)
        val whileOn = out.size
        assertTrue(whileOn >= 4)
        hold(Keys.M1); hold()
        assertEquals(0, out.last().second)
        val stopped = out.size
        run(1000)
        assertEquals(stopped, out.size)
    }

    @Test fun `macro soma com o que a mao aperta`() {
        use(macro(PlayMode.ONCE, 0, Press(Keys.X, 0, 100)))
        hold(Keys.LB); hold(Keys.LB, Keys.M1); run(200)
        assertEquals(listOf(bits(Keys.LB), bits(Keys.LB, Keys.X), bits(Keys.LB)), out.map { it.second })
    }

    @Test fun `atraso do sistema nao engole um toque`() {
        use(macro(PlayMode.ONCE, 0, Press(Keys.X, 100, 20), Press(Keys.Y, 200, 20)))
        hold(Keys.M1)
        now += 500
        mapper.advance(now) { out += now to it }
        assertEquals(listOf(bits(Keys.X), 0, bits(Keys.Y), 0), out.map { it.second })
    }

    @Test fun `trocar de perfil para as macros`() {
        use(macro(PlayMode.TOGGLE, 0, Press(Keys.X, 0, 500)))
        hold(Keys.M1); hold(); run(100)
        use(blankConfig())
        assertEquals(0, out.last().second)
        assertNull(mapper.nextAt)
    }

    @Test fun `trocar de perfil com o botao apertado nao dispara a macro nova`() {
        use(blankConfig())
        hold(Keys.M1)
        use(macro(PlayMode.ONCE, 0, Press(Keys.X, 0, 100)))
        run(300)
        assertEquals(emptyList(), out)
    }

    @Test fun `gatilho so passa a forca quando nao foi trocado`() {
        use(blankConfig().remap(Keys.LT, Keys.A))
        assertFalse(mapper.passes(Keys.LT))
        assertTrue(mapper.passes(Keys.RT))
    }

    @Test fun `gatilho comum fica com a forca e macro aperta ate o fim`() {
        use(macro(PlayMode.ONCE, 0, Press(Keys.RT, 0, 100)))
        hold(Keys.LT); hold()
        assertEquals(emptyList(), out) // quem manda é o eixo, não o botão
        hold(Keys.M1); run(200)
        assertEquals(listOf(bits(Keys.RT), 0), out.map { it.second })
    }

    @Test fun `toques colados do mesmo botao continuam sendo dois`() {
        use(macro(PlayMode.ONCE, 0, Press(Keys.X, 0, 100), Press(Keys.X, 100, 100)))
        hold(Keys.M1); run(500)
        assertEquals(listOf(bits(Keys.X), 0, bits(Keys.X), 0), out.map { it.second })
    }
}
