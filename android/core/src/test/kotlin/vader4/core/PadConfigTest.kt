package vader4.core

import kotlin.test.*

class PadConfigTest {
    @Test fun `le o destino de cada botao`() {
        val c = blankConfigBytes().also { it[13 + Keys.M1 * 3] = Keys.A.toByte(); it[13 + Keys.M2 * 3] = 32 }
        val cfg = PadConfig.of(c)
        assertEquals(Mapping.Button(Keys.A), cfg.mapping(Keys.M1))
        assertEquals(Mapping.Macro, cfg.mapping(Keys.M2))
        assertEquals(Mapping.Default, cfg.mapping(Keys.C))
    }

    @Test fun `remapear muda so a entrada do botao`() {
        val before = blankConfig()
        val after = before.remap(Keys.M1, Keys.RB)
        assertEquals(listOf(13 + 18 * 3), diff(before.toByteArray(), after.toByteArray()))
        assertEquals(Mapping.Button(Keys.RB), after.mapping(Keys.M1))
        assertEquals(Mapping.Default, before.mapping(Keys.M1))
    }

    @Test fun `remapear um botao com macro apaga a macro`() {
        val m1 = Macro(Keys.M1, PlayMode.ONCE, 0, listOf(press(4, 0), release(4, 50)))
        val m2 = m1.copy(trigger = Keys.M2)
        val cfg = blankConfig().withMacro(m1).withMacro(m2).remap(Keys.M1, Keys.B)
        assertEquals(listOf(m2), cfg.macros)
        assertEquals(Mapping.Button(Keys.B), cfg.mapping(Keys.M1))
        assertEquals(Mapping.Macro, cfg.mapping(Keys.M2))
    }

    @Test fun `grava a macro no formato do controle`() {
        val macro = Macro(Keys.M1, PlayMode.WHILE_HELD, 30, listOf(press(4, 0), release(4, 2560), press(7, 2570), release(7, 2600)))
        val b = blankConfig().withMacro(macro).toByteArray()
        // cabeçalho: quantidade + posição de cada macro
        assertContentEquals(bytesOf(1, 0, 0, 0, 0, 0), b.copyOfRange(230, 236))
        // gatilho, nº de passos (16 bits), modo; depois tempo/10 (16 bits), botão, evento
        assertContentEquals(
            bytesOf(18, 4, 0, 2, 0, 0, 4, 1, 0, 1, 4, 0, 1, 1, 7, 1, 4, 1, 7, 0, 255),
            b.copyOfRange(236, 257),
        )
        assertEquals(32, b[13 + 18 * 3].toInt())
        assertEquals(3, b[820].toInt())
    }

    @Test fun `le de volta varias macros com seus intervalos`() {
        val a = Macro(Keys.M1, PlayMode.WHILE_HELD, 30, listOf(press(4, 0), release(4, 50)))
        val b = Macro(Keys.C, PlayMode.TOGGLE, 120, listOf(press(7, 0), release(7, 50), press(8, 60), release(8, 90)))
        val cfg = blankConfig().withMacro(a).withMacro(b)
        assertEquals(listOf(a, b), cfg.macros)
        val onlyB = cfg.withoutMacro(Keys.M1)
        assertEquals(listOf(b), onlyB.macros)
        assertEquals(Mapping.Default, onlyB.mapping(Keys.M1))
    }

    @Test fun `gravar por cima substitui a macro do mesmo botao`() {
        val a = Macro(Keys.M1, PlayMode.ONCE, 0, listOf(press(4, 0), release(4, 50)))
        val novo = a.copy(steps = listOf(press(5, 0), release(5, 10)))
        assertEquals(listOf(novo), blankConfig().withMacro(a).withMacro(novo).macros)
    }

    @Test fun `mudar o botao de uma macro libera o antigo`() {
        val a = Macro(Keys.M1, PlayMode.ONCE, 0, listOf(press(4, 0), release(4, 50)))
        val cfg = blankConfig().withMacro(a).withMacro(a.copy(trigger = Keys.Z), replacing = Keys.M1)
        assertEquals(listOf(Keys.Z), cfg.macros.map { it.trigger })
        assertEquals(Mapping.Default, cfg.mapping(Keys.M1))
    }

    @Test fun `macro nao toca em bytes de outros recursos`() {
        val before = blankConfig()
        val after = before.withMacro(Macro(Keys.M1, PlayMode.ONCE, 0, listOf(press(4, 0), release(4, 50))))
        val allowed = (13 + 54 until 13 + 57) + (230 until 768) + (820 until 825)
        assertTrue(diff(before.toByteArray(), after.toByteArray()).all { it in allowed })
    }

    @Test fun `preserva passos de analogico feitos por outro app`() {
        val a = Macro(Keys.M1, PlayMode.ONCE, 0, listOf(MacroStep(0, 163, 2), MacroStep(100, 160, 2)))
        assertEquals(listOf(a), blankConfig().withMacro(a).macros)
    }

    @Test fun `recusa a sexta macro`() {
        val steps = listOf(press(4, 0), release(4, 50))
        val five = listOf(Keys.C, Keys.Z, Keys.M1, Keys.M2, Keys.M3).fold(blankConfig()) { c, k -> c.withMacro(Macro(k, PlayMode.ONCE, 0, steps)) }
        assertFailsWith<PadException> { five.withMacro(Macro(Keys.M4, PlayMode.ONCE, 0, steps)) }
    }

    @Test fun `limita os passos ao espaco do controle`() {
        fun steps(n: Int) = List(n) { MacroStep(it * 10, 4, if (it % 2 == 0) 1 else 0) }
        val full = blankConfig().withMacro(Macro(Keys.M1, PlayMode.ONCE, 0, steps(132)))
        assertEquals(132, full.macros.single().steps.size)
        assertEquals(0, full.freeSteps())
        assertEquals(132, full.freeSteps(ignoring = Keys.M1))
        assertFailsWith<PadException> { blankConfig().withMacro(Macro(Keys.M1, PlayMode.ONCE, 0, steps(133))) }
        assertFailsWith<PadException> { full.withMacro(Macro(Keys.M2, PlayMode.ONCE, 0, steps(2))) }
    }

    @Test fun `recusa tempos fora de ordem e macro vazia`() {
        assertFailsWith<PadException> { blankConfig().withMacro(Macro(Keys.M1, PlayMode.ONCE, 0, listOf(press(4, 50), release(4, 0)))) }
        assertFailsWith<PadException> { blankConfig().withMacro(Macro(Keys.M1, PlayMode.ONCE, 0, emptyList())) }
    }

    @Test fun `formato desconhecido nao aceita macro mas aceita botoes`() {
        val other = PadConfig.of(blankConfigBytes().also { it[1] = 4 })
        assertFalse(other.supportsMacros)
        assertEquals(emptyList(), other.macros)
        assertFailsWith<PadException> { other.withMacro(Macro(Keys.M1, PlayMode.ONCE, 0, listOf(press(4, 0), release(4, 10)))) }
        assertEquals(Mapping.Button(4), other.remap(Keys.M1, 4).mapping(Keys.M1))
    }

    @Test fun `area de macros corrompida nao aceita macro`() {
        val cut = PadConfig.of(blankConfigBytes().also { it[230] = 1; it[231] = 0; it[236] = 18; it[237] = 200.toByte(); it[238] = 0 })
        assertFalse(cut.supportsMacros)
        assertFalse(PadConfig.of(blankConfigBytes().also { it[230] = 9 }).supportsMacros)
    }

    @Test fun `comparacao ignora so o contador de gravacao`() {
        val a = blankConfigBytes()
        val rev = a.copyOf().also { it[225] = 99; it[226] = 98 }
        val other = a.copyOf().also { it[300] = 1 }
        assertTrue(PadConfig.of(a).sameSettings(PadConfig.of(rev)))
        assertFalse(PadConfig.of(a).sameSettings(PadConfig.of(other)))
    }

    @Test fun `recusa tamanho errado`() {
        assertFailsWith<PadException> { PadConfig.of(ByteArray(839)) }
    }
}
