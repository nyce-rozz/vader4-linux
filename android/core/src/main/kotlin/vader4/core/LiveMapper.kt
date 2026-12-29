package vader4.core

/**
 * Aplica os botões trocados e as macros de um perfil no próprio celular, para quando o controle está
 * no Bluetooth. Recebe os botões apertados de verdade e diz quais o jogo deve ver, um bit por botão
 * na numeração de [Keys]. Não tem relógio: quem chama informa a hora e acorda em [nextAt].
 *
 * LT e RT sem troca não viram bit, porque a força deles vai direto pelo eixo ([passes]).
 */
class LiveMapper {
    private class Run(val macro: Macro, var startedAt: Long) {
        val steps = macro.steps.filter { it.event == MacroStep.DOWN || it.event == MacroStep.UP }.sortedBy { it.ms }
        var next = 0
        var pressed = 0
        val dueAt get() = startedAt + steps[next].ms
    }

    private var config: PadConfig? = null
    private var macros = emptyMap<Int, Macro>()
    private var mapping = IntArray(32) // o bit que cada botão aperta, ou 0
    private val running = LinkedHashMap<Int, Run>()
    private var held = 0
    private var shown = 0

    /** Quando [advance] precisa ser chamado de novo, ou nulo se nenhuma macro está tocando. */
    val nextAt: Long? get() = running.values.minOfOrNull { it.dueAt }

    /** Um botão que já estava apertado não dispara a macro do perfil novo. */
    fun setConfig(c: PadConfig, now: Long, emit: (Int) -> Unit) {
        config = c
        macros = c.macros.filter { m -> m.steps.any { it.event == MacroStep.DOWN } }.associateBy { it.trigger }
        mapping = IntArray(32) { key ->
            when (val m = c.mapping(key)) {
                Mapping.Default -> if (key in Keys.outputs && key != Keys.LT && key != Keys.RT) 1 shl key else 0
                is Mapping.Button -> if (m.key in Keys.outputs) 1 shl m.key else 0
                else -> 0
            }
        }
        running.clear()
        show(emit)
    }

    fun passes(key: Int) = config?.mapping(key) == Mapping.Default

    fun onButtons(mask: Int, now: Long, emit: (Int) -> Unit) {
        advance(now, emit)
        val changed = mask xor held
        held = mask
        for ((key, macro) in macros) {
            if (changed ushr key and 1 == 0) continue
            val down = mask ushr key and 1 == 1
            when (macro.mode) {
                PlayMode.WHILE_HELD -> if (down) running[key] = Run(macro, now) else running.remove(key)
                PlayMode.TOGGLE -> if (down && running.remove(key) == null) running[key] = Run(macro, now)
                else -> if (down && key !in running) running[key] = Run(macro, now)
            }
        }
        advance(now, emit)
        show(emit)
    }

    /** Faz tudo o que venceu até [now], na ordem, mesmo que o sistema tenha acordado atrasado. */
    fun advance(now: Long, emit: (Int) -> Unit) {
        while (true) {
            val at = nextAt?.takeIf { it <= now } ?: return
            var released = 0
            for ((key, run) in running.entries.toList()) {
                while (run.next < run.steps.size && run.dueAt == at) {
                    val step = run.steps[run.next++]
                    val bit = if (step.key in Keys.outputs) 1 shl step.key else 0
                    if (step.event == MacroStep.UP) {
                        run.pressed = run.pressed and bit.inv()
                        released = released or bit
                    } else {
                        if (released and bit != 0) show(emit) // solta e aperta no mesmo instante são dois toques
                        run.pressed = run.pressed or bit
                    }
                }
                if (run.next == run.steps.size) finish(key, run, at, now)
            }
            show(emit)
        }
    }

    private fun finish(key: Int, run: Run, at: Long, now: Long) {
        run.pressed = 0
        if (run.macro.mode != PlayMode.WHILE_HELD && run.macro.mode != PlayMode.TOGGLE) {
            running.remove(key)
            return
        }
        // Muito atrasado, recomeça de agora em vez de tocar as voltas perdidas de uma vez.
        val from = if (now - at > LATE_MS) now else at
        run.startedAt = from + maxOf(run.macro.intervalMs, MIN_GAP_MS)
        run.next = 0
    }

    private fun show(emit: (Int) -> Unit) {
        var out = 0
        for (key in 0 until 32) if (held ushr key and 1 == 1) out = out or mapping[key]
        for (run in running.values) out = out or run.pressed
        if (out == shown) return
        shown = out
        emit(out)
    }

    companion object {
        /** Tempo mínimo solto entre duas voltas: menos que isso, muitos jogos não percebem. */
        const val MIN_GAP_MS = 20
        private const val LATE_MS = 200
    }
}
