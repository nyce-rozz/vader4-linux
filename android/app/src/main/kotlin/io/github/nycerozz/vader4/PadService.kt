package io.github.nycerozz.vader4

import android.os.SystemClock
import vader4.core.PadConfig
import vader4.core.PadException
import vader4.core.PadPort
import vader4.core.WirelessEngine
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/** As funções de pad.c. */
internal object NativePad {
    init { System.loadLibrary("vaderpad") }

    @JvmStatic external fun open(): Int
    @JvmStatic external fun read(timeoutMs: Int, buffer: IntArray): Int
    @JvmStatic external fun write(events: IntArray): Boolean
    @JvmStatic external fun close()
}

private class EvdevPort : PadPort {
    private val buffer = IntArray(768)

    override fun open(): Boolean {
        val r = NativePad.open()
        if (r < 0) {
            val error = -r and 0xFFFF
            throw PadException(
                when (-r shr 16) {
                    1 -> "Este celular não deixa o Shizuku ler controles (erro $error)."
                    2 -> "Outro app está segurando o controle (erro $error). Desative-o, por exemplo o Key Mapper, e o app tenta de novo sozinho."
                    else -> "Este celular não deixa o Shizuku criar o controle virtual (erro $error)."
                },
            )
        }
        return r != 0
    }

    override fun read(timeoutMs: Int): IntArray? = NativePad.read(timeoutMs, buffer).let { if (it < 0) null else buffer.copyOf(it) }

    override fun write(events: IntArray) { NativePad.write(events) }

    override fun close() = NativePad.close()
}

/**
 * Roda fora do app, no processo que o Shizuku abre com as permissões de depuração. Continua ligado com o app
 * fechado, então as macros funcionam durante o jogo.
 */
class PadService : IPadService.Stub() {
    private val engine = WirelessEngine(EvdevPort(), SystemClock::elapsedRealtime)
    @Volatile private var stopping = false
    private var loop: Thread? = null

    @Synchronized override fun setConfig(config: ByteArray) {
        engine.setConfig(PadConfig.of(config))
        if (loop == null) loop = thread(name = "pad", priority = Thread.MAX_PRIORITY) {
            while (!stopping) {
                engine.step()
                if (engine.state != WirelessEngine.State.ON) SystemClock.sleep(700)
            }
            engine.close()
        }
    }

    override fun state() = engine.state.ordinal
    override fun problem() = engine.problem
    override fun record(): LongArray = engine.record()

    override fun destroy() {
        stopping = true
        loop?.join(1500)
        exitProcess(0)
    }
}
