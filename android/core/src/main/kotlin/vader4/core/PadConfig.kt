package vader4.core

sealed interface Mapping {
    data object Default : Mapping
    data object Macro : Mapping
    data class Button(val key: Int) : Mapping

    /** Um valor que este app não conhece (tecla de teclado, por exemplo). */
    data class Other(val raw: Int) : Mapping
}

/**
 * Configuração de um perfil (840 bytes), imutável. O app só muda os campos que conhece
 * e devolve todo o resto igual.
 *
 *     0..1      versão do formato (3.1 é guardado como 01 03)
 *     13..108   32 entradas de 3 bytes: destino, tipo de turbo, turbo
 *     225..226  contador de gravação, mantido pelo controle
 *     230..767  macros: quantidade, posição de cada uma (em unidades de 4 bytes), registros
 *     820..824  intervalo de repetição de cada macro, em 10 ms
 */
class PadConfig private constructor(private val bytes: ByteArray) {
    private fun u8(i: Int) = bytes[i].toInt() and 0xFF
    private val parsed: List<Macro>? = parseMacros()

    fun toByteArray() = bytes.copyOf()

    /** Falso quando o formato não é o conhecido: aí é melhor não gravar macros. */
    val supportsMacros: Boolean get() = parsed != null
    val macros: List<Macro> get() = parsed.orEmpty()

    fun mapping(key: Int): Mapping = when (val raw = u8(KEYMAP + key * 3)) {
        UNMAPPED -> Mapping.Default
        MACRO -> Mapping.Macro
        in 0 until MACRO -> Mapping.Button(raw)
        else -> Mapping.Other(raw)
    }

    /** [target] nulo volta ao padrão. Se o botão tinha macro, ela é apagada. */
    fun remap(key: Int, target: Int?): PadConfig {
        val base = if (macros.any { it.trigger == key }) withoutMacro(key) else this
        return base.edit { it[KEYMAP + key * 3] = (target ?: UNMAPPED).toByte() }
    }

    fun withMacro(macro: Macro, replacing: Int = macro.trigger): PadConfig {
        val list = macros.toMutableList()
        val at = list.indexOfFirst { it.trigger == replacing }
        if (at >= 0) list[at] = macro else list += macro
        return withMacros(list)
    }

    fun withoutMacro(trigger: Int): PadConfig = withMacros(macros.filter { it.trigger != trigger })

    /** Quantos passos ainda cabem em uma macro nova, ou na do botão [ignoring] se ela for reescrita. */
    fun freeSteps(ignoring: Int? = null): Int {
        val used = macros.filter { it.trigger != ignoring }.sumOf { it.steps.size + 1 }
        return (MACRO_UNITS - used - 1).coerceAtLeast(0)
    }

    fun sameSettings(o: PadConfig) = bytes.indices.all { it in REVISION || bytes[it] == o.bytes[it] }

    override fun equals(other: Any?) = other is PadConfig && bytes.contentEquals(other.bytes)
    override fun hashCode() = bytes.contentHashCode()

    private fun edit(block: (ByteArray) -> Unit) = PadConfig(bytes.copyOf().also(block))

    private fun parseMacros(): List<Macro>? {
        if (u8(0) != 1 || u8(1) != 3) return null
        val count = u8(MACROS)
        if (count == 0 || count == 0xFF) return emptyList()
        if (count > MAX_MACROS) return null
        var end = MACROS + MACRO_HEADER
        return List(count) { i ->
            val start = MACROS + MACRO_HEADER + u8(MACROS + 1 + i) * 4
            if (start < end || start + 4 > MACROS_END) return null
            val n = u8(start + 1) or (u8(start + 2) shl 8)
            end = start + 4 + n * 4
            if (end > MACROS_END) return null
            val steps = List(n) { j ->
                val p = start + 4 + j * 4
                MacroStep((u8(p) or (u8(p + 1) shl 8)) * 10, u8(p + 2), u8(p + 3))
            }
            val mode = u8(start + 3)
            Macro(u8(start), PlayMode.entries.find { it.code == mode }, u8(INTERVALS + i) * 10, steps, mode)
        }
    }

    private fun withMacros(list: List<Macro>): PadConfig {
        if (!supportsMacros) throw PadException("As macros deste controle estão em um formato que o app ainda não conhece. Nada foi mudado.")
        if (list.size > MAX_MACROS) throw PadException("Cada perfil guarda até $MAX_MACROS macros. Apague uma para criar outra.")
        if (list.map { it.trigger }.toSet().size != list.size) throw PadException("Esse botão já tem uma macro.")
        list.forEach(::check)
        if (list.sumOf { it.steps.size + 1 } > MACRO_UNITS) throw PadException("As macros deste perfil não cabem no controle. Use menos botões na sequência.")

        return edit { b ->
            b.fill(0xFF.toByte(), MACROS, MACROS_END)
            b.fill(0, MACROS, MACROS + MACRO_HEADER)
            b[MACROS] = list.size.toByte()
            var p = MACROS + MACRO_HEADER
            fun put(v: Int) { b[p++] = v.toByte() }
            list.forEachIndexed { i, m ->
                b[MACROS + 1 + i] = ((p - MACROS - MACRO_HEADER) / 4).toByte()
                b[INTERVALS + i] = (m.intervalMs / 10).toByte()
                put(m.trigger); put(m.steps.size); put(m.steps.size shr 8); put(m.rawMode)
                for (s in m.steps) { put(s.ms / 10); put(s.ms / 10 shr 8); put(s.key); put(s.event) }
            }
            for (old in macros) {
                val at = KEYMAP + old.trigger * 3
                if (old.trigger < MACRO && list.none { it.trigger == old.trigger } && b[at].toInt() == MACRO) b[at] = UNMAPPED.toByte()
            }
            for (m in list) {
                val at = KEYMAP + m.trigger * 3
                if (m.trigger < MACRO && b[at].toInt() != MACRO) { b[at] = MACRO.toByte(); b[at + 1] = 0; b[at + 2] = 0 }
            }
        }
    }

    private fun check(m: Macro) {
        if (m.steps.isEmpty()) throw PadException("A macro está vazia.")
        if (m.intervalMs !in 0..MAX_INTERVAL || m.intervalMs % 10 != 0) throw PadException("O intervalo vai de 0 a $MAX_INTERVAL ms, de 10 em 10.")
        val times = m.steps.map { it.ms }
        if (times.any { it !in 0..MacroStep.MAX_MS || it % 10 != 0 } || times != times.sorted()) {
            throw PadException("Os tempos da macro precisam estar em ordem, de 10 em 10 ms.")
        }
    }

    companion object {
        const val SIZE = 840
        const val MAX_MACROS = 5
        const val MAX_INTERVAL = 2550
        private const val KEYMAP = 13
        private const val UNMAPPED = 0xFF
        private const val MACRO = 32
        private val REVISION = 225..226
        private const val MACROS = 230
        private const val MACROS_END = 768
        private const val MACRO_HEADER = 6
        private const val MACRO_UNITS = (MACROS_END - MACROS - MACRO_HEADER) / 4
        private const val INTERVALS = 820

        /** Um perfil em que todo botão faz o padrão. */
        fun blank(): PadConfig {
            val b = ByteArray(SIZE)
            b[0] = 1
            b[1] = 3
            for (key in 0 until 32) b[KEYMAP + key * 3] = UNMAPPED.toByte()
            b.fill(0xFF.toByte(), MACROS, MACROS_END)
            return PadConfig(b)
        }

        fun of(bytes: ByteArray): PadConfig {
            if (bytes.size != SIZE) throw PadException("Configuração com ${bytes.size} bytes; o esperado é $SIZE.")
            return PadConfig(bytes.copyOf())
        }
    }
}
