package vader4.core

import kotlin.test.*

class PadLightingTest {
    private val base = PadLighting.of(ByteArray(500) { (it % 91).toByte() }.also { it[0] = 0; it[1] = 2; it[8] = 2 })

    @Test fun `cor fixa grava os mesmos bytes do app de Linux`() {
        val b = base.apply(LedSettings(LedMode.FIXED, 0xFF8000, 80, 50)).toByteArray()
        assertContentEquals(bytesOf(0, 0, 0), b.copyOfRange(2, 5))
        assertEquals(80, b[6].toInt())
        assertEquals(5, b[8].toInt())
        for (row in 0 until 16) {
            val s = 20 + row * 30
            for (i in 0 until 6) assertContentEquals(bytesOf(100, 50, 0), b.copyOfRange(s + i * 3, s + i * 3 + 3))
            assertTrue(b.copyOfRange(s + 18, s + 30).all { it.toInt() == 0 })
        }
        assertEquals(base.toByteArray()[12], b[12])
    }

    @Test fun `arco-iris grava os mesmos bytes do app de Linux`() {
        val b = base.apply(LedSettings(LedMode.RAINBOW, 0, 60, 85)).toByteArray()
        assertContentEquals(bytesOf(0, 0, 5, 15, 60, 5, 1), b.copyOfRange(2, 9))
        assertContentEquals(bytesOf(50, 50, 0, 0, 100, 0), b.copyOfRange(20, 26))
        assertContentEquals(bytesOf(76, 0, 24, 0, 116, 255), b.copyOfRange(20 + 4 * 30 + 15, 20 + 4 * 30 + 21))
        assertContentEquals(bytesOf(0, 116, 255), b.copyOfRange(497, 500))
    }

    @Test fun `desligado usa o modo 6 e apaga as cores`() {
        val b = base.apply(LedSettings(LedMode.OFF, 0xFF0000, 60, 50)).toByteArray()
        assertEquals(6, b[8].toInt())
        assertTrue(b.copyOfRange(20, 500).all { it.toInt() == 0 })
    }

    @Test fun `le de volta o que foi aplicado`() {
        for (s in listOf(LedSettings(LedMode.FIXED, 0xFF0000, 70, 50), LedSettings(LedMode.RAINBOW, 0xFF0000, 70, 20))) {
            val r = base.apply(s).settings
            assertEquals(s.mode, r.mode); assertEquals(70, r.brightness)
            if (s.mode == LedMode.FIXED) assertEquals(0xFF0000, r.rgb) else assertEquals(20, r.speed)
        }
        assertEquals(LedMode.OFF, base.apply(LedSettings(LedMode.OFF, 0, 0, 0)).settings.mode)
        assertEquals(LedMode.OTHER, base.settings.mode)
    }

    @Test fun `outro efeito fica intocado`() {
        assertEquals(base, base.apply(LedSettings(LedMode.OTHER, 0, 0, 0)))
    }
}
