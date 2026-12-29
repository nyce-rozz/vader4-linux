package io.github.nycerozz.vader4

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import vader4.core.Keys
import vader4.core.PadConfig
import vader4.core.PadException
import vader4.core.PadPort
import vader4.core.WirelessEngine
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Um celular de mentira: o motor é o de verdade, só o controle e o Shizuku são simulados. */
class FakeWireless : Wireless {
    override val setup = MutableStateFlow(Setup())
    val input = LinkedBlockingQueue<IntArray>()
    val seen = java.util.Collections.synchronizedList(mutableListOf<Pair<Int, Int>>())
    @Volatile var present = true
    @Volatile var running = false
    @Volatile var broken = false
    var closed = mutableListOf<Boolean>()

    private val port = object : PadPort {
        override fun open() = present
        override fun read(timeoutMs: Int) = if (!present) null else input.poll(minOf(timeoutMs, 20).toLong(), TimeUnit.MILLISECONDS) ?: IntArray(0)
        override fun write(events: IntArray) { for (i in events.indices step 3) if (events[i] == 1) seen += events[i + 1] to events[i + 2] }
        override fun close() = Unit
    }
    private val engine = WirelessEngine(port) { System.nanoTime() / 1_000_000 }

    fun key(code: Int, down: Boolean) { input += intArrayOf(1, code, if (down) 1 else 0, 0, 0, 0) }

    override fun refresh() = Unit
    override fun release() = Unit
    override suspend fun askPermission(): Boolean { setup.value = setup.value.copy(helper = Setup.Helper.READY); return true }
    override suspend fun start(): WirelessLink {
        if (!running) thread(isDaemon = true) {
            running = true
            while (running) { engine.step(); if (engine.state != WirelessEngine.State.ON) Thread.sleep(20) }
        }
        return object : WirelessLink {
            private fun check() { if (broken) throw PadException("As macros pararam porque o Shizuku foi desligado.") }
            override fun setConfig(c: PadConfig) { check(); engine.setConfig(c) }
            override fun state(): Pair<WirelessEngine.State, String?> { check(); return engine.state to engine.problem }
            override fun record(): LongArray { check(); return engine.record() }
            override fun close(stop: Boolean) { closed += stop; if (stop) running = false }
        }
    }
}
