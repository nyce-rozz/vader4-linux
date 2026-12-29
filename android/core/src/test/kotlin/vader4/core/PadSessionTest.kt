package vader4.core

import java.io.File
import java.nio.file.Files
import kotlin.test.*

class PadSessionTest {
    private val pad = SimulatedPad(realTime = false)
    private val session = PadSession(pad, silenceMs = 100, saveMs = 0)
    private val macro = Macro(Keys.M1, PlayMode.ONCE, 0, listOf(press(4, 0), release(4, 50)))

    /** Um cabo ruim: deixa o teste mexer no que vai e no que volta. */
    private class Wire(val inner: Link, val out: (ByteArray) -> ByteArray? = { it }, val back: (ByteArray) -> ByteArray? = { it }) : Link by inner {
        override fun write(packet: ByteArray) { out(packet)?.let(inner::write) }
        override fun read(timeoutMs: Int) = inner.read(timeoutMs)?.let(back)
    }

    @Test fun `pacote tem 15 bytes e soma de verificacao`() {
        assertContentEquals(bytesOf(0xA5, 33, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xA5 + 33 + 2), Protocol.packet(33, 2))
    }

    @Test fun `identifica o controle`() {
        assertEquals(PadInfo(105, "6.9.5.9"), session.info())
        assertEquals(0, session.activeSlot())
    }

    @Test fun `controle que nao informa o perfil ativo nao trava`() {
        val mute = PadSession(Wire(pad, out = { p -> p.takeIf { it[1].toInt() != 0x20 } }), silenceMs = 100, saveMs = 0)
        assertNull(mute.activeSlot())
    }

    @Test fun `le perfis diferentes`() {
        val p0 = session.readProfile(0)
        val p2 = session.readProfile(2)
        assertEquals(pad.profile(0), p0)
        assertEquals(pad.profile(2), p2)
        assertNotEquals(p0, p2)
    }

    @Test fun `leitura repete quando um pedaco se perde`() {
        var lost = false
        val s = PadSession(Wire(pad, back = { p -> if (!lost && p[15].toInt() == 34 && p[16].toInt() == 40) { lost = true; null } else p }), silenceMs = 100, saveMs = 0)
        assertEquals(pad.profile(1), s.readProfile(1))
        assertTrue(lost)
    }

    @Test fun `aplica em cada perfil sem tocar nos outros`() {
        for (slot in 0..3) {
            val before = (0..3).map(pad::profile)
            val base = session.readProfile(slot)
            val wanted = Profile(base.config.withMacro(macro), base.lighting.apply(LedSettings(LedMode.FIXED, 0xFF0000, 50, 50)))
            val got = session.apply(slot, base, wanted) {}
            assertTrue(got.sameSettings(wanted))
            assertTrue(pad.profile(slot).sameSettings(wanted))
            for (other in (0..3) - slot) assertEquals(before[other], pad.profile(other))
        }
    }

    @Test fun `faz backup do que estava no controle antes de gravar`() {
        val base = session.readProfile(0)
        var saved: Profile? = null
        session.apply(0, base, base.copy(config = base.config.withMacro(macro))) {
            saved = it
            assertEquals(base, pad.profile(0))
        }
        assertEquals(base, saved)
    }

    @Test fun `se o backup falha nada e gravado`() {
        val base = session.readProfile(0)
        assertFailsWith<PadException> { session.apply(0, base, base.copy(config = base.config.remap(Keys.C, Keys.A))) { throw PadException("disco cheio") } }
        assertEquals(base, pad.profile(0))
    }

    @Test fun `nao grava por cima de mudanca feita em outro lugar`() {
        val base = session.readProfile(0)
        pad.setProfile(0, base.copy(config = base.config.remap(Keys.Z, Keys.B)))
        assertFailsWith<ChangedOnPadException> { session.apply(0, base, base.copy(config = base.config.remap(Keys.C, Keys.A))) {} }
        assertEquals(Mapping.Button(Keys.B), pad.profile(0).config.mapping(Keys.Z))
        assertEquals(Mapping.Default, pad.profile(0).config.mapping(Keys.C))
    }

    @Test fun `avisa quando a conferencia nao bate`() {
        // O controle confirma, mas guarda outra coisa.
        val s = PadSession(Wire(pad, out = { p -> if (p[1].toInt() == 36 && p[13].toInt() == 1) p.copyOf().also { it[5] = 7 } else p }), silenceMs = 100, saveMs = 0)
        val base = s.readProfile(0)
        val e = assertFailsWith<PadException> { s.apply(0, base, base.copy(config = base.config.remap(Keys.M1, Keys.RB))) {} }
        assertContains(e.message!!, "backup")
    }

    @Test fun `avisa quando o controle aplica mas nao salva`() {
        // Troca o comando que salva pelo que só aplica: a cópia temporária fica certa e a salva não.
        val s = PadSession(Wire(pad, out = { p -> if (p[1].toInt() == 37) bytesOf(0xA5, 35, 0, 84, 0xA0, p[4].toInt(), 0, 0, 0, 0, 0, 0, 0, 0, 0) else p }), silenceMs = 100, saveMs = 0)
        val base = s.readProfile(2)
        assertFailsWith<PadException> { s.apply(2, base, base.copy(config = base.config.withMacro(macro))) {} }
    }

    @Test fun `termina no perfil que foi gravado`() {
        val base = session.readProfile(3)
        session.apply(3, base, base.copy(config = base.config.withMacro(macro))) {}
        assertEquals(3, session.activeSlot())
    }

    @Test fun `controle mudo da erro claro`() {
        val s = PadSession(Wire(pad, out = { null }), silenceMs = 100, saveMs = 0)
        assertFailsWith<PadException> { s.info() }
    }

    @Test fun `le os botoes ao vivo e lembra o ultimo estado`() {
        pad.buttons = 1 shl Keys.A
        assertEquals(1 shl Keys.A, session.readButtons(50))
        assertEquals(1 shl Keys.A, session.lastButtons)
        pad.buttons = 0
        assertEquals(0, session.readButtons(50))
    }

    @Test fun `backup vai e volta, guarda o original so uma vez`() {
        val dir = Files.createTempDirectory("v4").toFile()
        val store = BackupStore(dir)
        val a = session.readProfile(0)
        val b = a.copy(config = a.config.remap(Keys.C, Keys.A))
        assertTrue(store.saveOriginal(0, a))
        assertFalse(store.saveOriginal(0, b))
        val id = store.save(0, b, timeMs = 1_700_000_000_000)
        store.save(1, a, timeMs = 1_700_000_000_000)
        val list = store.list()
        assertEquals(3, list.size)
        assertTrue(list.last().original)
        assertEquals(b, store.load(id))
        assertEquals(a, store.load(list.last()))
        assertEquals(840L, File(dir, id.name + "-config.bin").length())
        assertEquals(500L, File(dir, id.name + "-led.bin").length())
        dir.deleteRecursively()
    }

    @Test fun `dois backups no mesmo segundo nao se apagam`() {
        val dir = Files.createTempDirectory("v4").toFile()
        val store = BackupStore(dir)
        val a = session.readProfile(0)
        store.save(0, a, 1_700_000_000_000); store.save(0, session.readProfile(1), 1_700_000_000_500)
        assertEquals(2, store.list().size)
        dir.deleteRecursively()
    }

    @Test fun `backup pela metade nao aparece`() {
        val dir = Files.createTempDirectory("v4").toFile()
        val store = BackupStore(dir)
        val id = store.save(0, session.readProfile(0), 1_700_000_000_000)
        File(dir, id.name + "-led.bin").delete()
        assertEquals(emptyList(), store.list())
        dir.deleteRecursively()
    }
}
