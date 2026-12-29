package vader4.core

import kotlin.math.min
import kotlin.math.roundToInt

enum class LedMode { FIXED, RAINBOW, OFF, OTHER }

/** [brightness] e [speed] vão de 0 a 100; [rgb] é 0xRRGGBB. */
data class LedSettings(val mode: LedMode, val rgb: Int, val brightness: Int, val speed: Int)

/** Luzes de um perfil (500 bytes): 20 de cabeçalho e 16 linhas de 10 cores em escala 0–100. */
class PadLighting private constructor(private val bytes: ByteArray) {
    private fun u8(i: Int) = bytes[i].toInt() and 0xFF

    fun toByteArray() = bytes.copyOf()

    val settings: LedSettings
        get() {
            val dark = (HEADER until SIZE).all { bytes[it].toInt() == 0 }
            val mode = when (u8(MODE)) {
                MODE_FIXED -> LedMode.FIXED
                MODE_FLOW -> LedMode.RAINBOW
                MODE_OFF -> LedMode.OFF
                else -> if (dark) LedMode.OFF else LedMode.OTHER
            }
            fun channel(i: Int) = (min(u8(HEADER + i), 100) * 255 / 100.0).roundToInt()
            val rgb = (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
            return LedSettings(mode, rgb, min(u8(BRIGHTNESS), 100), 100 - min(u8(PERIOD), 100))
        }

    fun apply(s: LedSettings): PadLighting {
        if (s.mode == LedMode.OTHER) return this
        val b = bytes.copyOf()
        b[2] = 0
        b[3] = 0
        b[BRIGHTNESS] = s.brightness.toByte()
        when (s.mode) {
            LedMode.FIXED -> {
                b[4] = 0
                b[MODE] = MODE_FIXED.toByte()
                val color = ByteArray(3) { ((s.rgb shr (16 - it * 8) and 0xFF) * 100 / 255.0).roundToInt().toByte() }
                paint(b) { _, i -> if (i < 6) color else BLACK }
            }
            LedMode.RAINBOW -> {
                b[4] = RAINBOW.size.toByte()
                b[PERIOD] = (100 - s.speed).toByte() // no controle, valor menor = mais rápido
                b[7] = RAINBOW.size.toByte()
                b[MODE] = MODE_FLOW.toByte()
                paint(b) { row, i -> RAINBOW.getOrNull(row)?.getOrNull(i) ?: FILLER }
            }
            else -> {
                b[4] = 0
                b[MODE] = MODE_OFF.toByte()
                paint(b) { _, _ -> BLACK } // apagado mesmo se o firmware não conhecer o modo 6
            }
        }
        return PadLighting(b)
    }

    private fun paint(b: ByteArray, color: (row: Int, i: Int) -> ByteArray) {
        for (row in 0 until 16) for (i in 0 until 10) color(row, i).copyInto(b, HEADER + (row * 10 + i) * 3)
    }

    override fun equals(other: Any?) = other is PadLighting && bytes.contentEquals(other.bytes)
    override fun hashCode() = bytes.contentHashCode()

    companion object {
        const val SIZE = 500
        private const val PERIOD = 5
        private const val BRIGHTNESS = 6
        private const val MODE = 8
        private const val HEADER = 20
        private const val MODE_FLOW = 1
        private const val MODE_FIXED = 5
        private const val MODE_OFF = 6

        private fun rgb(r: Int, g: Int, b: Int) = byteArrayOf(r.toByte(), g.toByte(), b.toByte())
        private val BLACK = rgb(0, 0, 0)
        private val FILLER = rgb(0, 116, 255)

        /** Arco-íris de fábrica, lido do controle. */
        private val RAINBOW = listOf(
            listOf(rgb(50, 50, 0), rgb(0, 100, 0), rgb(0, 50, 50), rgb(0, 0, 100), rgb(50, 0, 50), rgb(100, 0, 0)),
            listOf(rgb(24, 76, 0), rgb(0, 76, 24), rgb(0, 0, 100), rgb(24, 0, 76), rgb(76, 0, 24), rgb(76, 24, 0)),
            listOf(rgb(0, 100, 0), rgb(0, 50, 50), rgb(0, 50, 50), rgb(50, 0, 50), rgb(100, 0, 0), rgb(50, 50, 0)),
            listOf(rgb(100, 0, 0), rgb(50, 50, 0), rgb(0, 100, 0), rgb(0, 50, 50), rgb(0, 0, 100), rgb(50, 0, 50)),
            listOf(rgb(76, 24, 0), rgb(24, 76, 0), rgb(0, 76, 24), rgb(0, 76, 24), rgb(24, 0, 76), rgb(76, 0, 24)),
        )

        fun of(bytes: ByteArray): PadLighting {
            if (bytes.size != SIZE) throw PadException("Luzes com ${bytes.size} bytes; o esperado é $SIZE.")
            return PadLighting(bytes.copyOf())
        }
    }
}
