package vader4.core

import kotlin.math.max

/** Um passo como o controle guarda: em [ms], aconteceu [event] com [key]. */
data class MacroStep(val ms: Int, val key: Int, val event: Int) {
    companion object {
        const val UP = 0
        const val DOWN = 1
        const val MAX_MS = 655_350
    }
}

enum class PlayMode(val code: Int) { ONCE(1), WHILE_HELD(2), TOGGLE(3) }

/** [mode] nulo = um modo que este app não conhece; o código original fica em [rawMode]. */
data class Macro(
    val trigger: Int,
    val mode: PlayMode?,
    val intervalMs: Int,
    val steps: List<MacroStep>,
    val rawMode: Int = mode?.code ?: 0,
)

/** Um botão apertado em [startMs] por [durationMs]. É o que a tela de macro edita. */
data class Press(val key: Int, val startMs: Int, val durationMs: Int) {
    val endMs get() = startMs + durationMs
}

/** A macro vista como apertos. [others] guarda passos feitos em outros apps (analógicos, por exemplo). */
data class MacroTrack(val presses: List<Press>, val others: List<MacroStep> = emptyList()) {
    val durationMs: Int get() = max(presses.maxOfOrNull { it.endMs } ?: 0, others.maxOfOrNull { it.ms } ?: 0)

    fun toSteps(): List<MacroStep> {
        val buttons = presses.flatMap { listOf(MacroStep(it.startMs, it.key, MacroStep.DOWN), MacroStep(it.endMs, it.key, MacroStep.UP)) }
        // No mesmo instante, soltar vem antes de apertar: senão "A solta, A aperta" viraria o contrário.
        return (buttons + others).sortedWith(compareBy({ it.ms }, { if (it.event == MacroStep.UP) 0 else 1 }))
    }

    /** O que impede salvar, ou nulo se está tudo certo. */
    fun problem(): String? {
        if (presses.isEmpty() && others.isEmpty()) return "Adicione pelo menos um botão."
        for ((key, list) in presses.groupBy { it.key }) {
            val sorted = list.sortedBy { it.startMs }
            if (sorted.zipWithNext().any { (a, b) -> b.startMs < a.endMs }) {
                return "${Keys.name(key)} aparece apertado duas vezes ao mesmo tempo. Ajuste o início ou a duração."
            }
        }
        if (durationMs > MacroStep.MAX_MS) return "A macro passa do limite de ${MacroStep.MAX_MS / 1000} segundos."
        return null
    }

    companion object {
        fun from(steps: List<MacroStep>): MacroTrack {
            val end = steps.maxOfOrNull { it.ms } ?: 0
            val held = LinkedHashMap<Int, Int>()
            val presses = mutableListOf<Press>()
            val others = mutableListOf<MacroStep>()
            for (s in steps) when (s.event) {
                MacroStep.DOWN -> if (s.key !in held) held[s.key] = s.ms
                MacroStep.UP -> held.remove(s.key)?.let { presses += Press(s.key, it, max(10, s.ms - it)) }
                else -> others += s
            }
            for ((key, start) in held) presses += Press(key, start, end + 10 - start)
            return MacroTrack(presses.sortedBy { it.startMs }, others)
        }
    }
}

/** Transforma a leitura ao vivo dos botões em uma macro. Um bit por botão, na numeração de [Keys]. */
class MacroRecorder(baseline: Int, private val capacity: Int) {
    private var last = baseline
    private var startedAt: Long? = null
    private val held = LinkedHashMap<Int, Int>()
    private val done = mutableListOf<Press>()
    private val releasedAt = HashMap<Int, Int>()

    /** Devolve falso quando não cabe mais nada no controle e a gravação deve parar. */
    fun onButtons(mask: Int, timeMs: Long): Boolean {
        val changed = mask xor last
        last = mask
        var fits = true
        for (key in Keys.outputs) {
            if (changed ushr key and 1 == 0) continue
            if (mask ushr key and 1 == 0) {
                close(key, timeMs)
            } else if ((held.size + done.size + 1) * 2 <= capacity) {
                val start = startedAt ?: timeMs.also { startedAt = it }
                held[key] = max(tick(timeMs - start), releasedAt[key] ?: 0)
            } else {
                fits = false
            }
        }
        return fits
    }

    fun finish(timeMs: Long): MacroTrack {
        held.keys.toList().forEach { close(it, timeMs) }
        return MacroTrack(done.sortedBy { it.startMs })
    }

    private fun close(key: Int, timeMs: Long) {
        val start = held.remove(key) ?: return
        val press = Press(key, start, max(10, tick(timeMs - startedAt!!) - start))
        done += press
        releasedAt[key] = press.endMs
    }

    private fun tick(ms: Long) = ((ms + 5) / 10 * 10).toInt()
}
