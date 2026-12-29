package vader4.core

/** O cabo até o controle. Falhas de conexão viram [PadException]. */
interface Link {
    fun write(packet: ByteArray)

    /** Próximo pacote do controle, ou nulo se nada chegou em [timeoutMs]. */
    fun read(timeoutMs: Int): ByteArray?
    fun close()
}

data class PadInfo(val model: Int, val firmware: String)

data class Profile(val config: PadConfig, val lighting: PadLighting) {
    fun sameSettings(o: Profile) = config.sameSettings(o.config) && lighting == o.lighting
}

/** O perfil no controle não é mais o que o app leu. [current] é o que está lá agora. */
class ChangedOnPadException(val current: Profile) : Exception()

object Protocol {
    const val SLOTS = 4
    const val VADER_4_PRO = 105

    const val INFO = 16
    const val ACTIVE_SLOT = 32
    const val READ_CONFIG = 33
    const val CONFIG_BLOCK = 34
    const val WRITE_CONFIG = 36
    const val START_CONFIG = 37
    const val READ_LED = 38
    const val LED_BLOCK = 39
    const val WRITE_LED = 41
    const val START_LED = 42

    /** Perfis do controle, na ordem em que ele os guarda. */
    fun slotName(slot: Int) = "ABXY"[slot].toString()

    fun packet(cmd: Int, vararg args: Int): ByteArray {
        val p = ByteArray(15)
        p[0] = 0xA5.toByte()
        p[1] = cmd.toByte()
        args.forEachIndexed { i, v -> p[2 + i] = v.toByte() }
        p[14] = p.sum().toByte()
        return p
    }
}

/** Conversa com o controle. Não é para uso simultâneo: chame sempre da mesma thread. */
class PadSession(private val link: Link, private val silenceMs: Int = 1500, private val saveMs: Long = 500) {
    /** Último estado dos botões que o controle mandou, um bit por botão. */
    var lastButtons = 0
        private set

    fun info(): PadInfo {
        val p = ask(Protocol.packet(Protocol.INFO)) { cmd(it) == Protocol.INFO }
            ?: throw PadException("O controle não respondeu. Confira se ele está ligado e no modo XInput, e reconecte o cabo.")
        val low = u8(p, 21)
        val high = u8(p, 22)
        return PadInfo(u8(p, 16), "${high shr 4}.${high and 15}.${low shr 4}.${low and 15}")
    }

    /** O perfil em uso no controle, ou nulo se ele não informar. */
    fun activeSlot(): Int? =
        ask(Protocol.packet(Protocol.ACTIVE_SLOT), tries = 1) { cmd(it) == Protocol.ACTIVE_SLOT && u8(it, 16) < Protocol.SLOTS }?.let { u8(it, 16) }

    fun readProfile(slot: Int) = Profile(
        PadConfig.of(readBlocks(Protocol.READ_CONFIG, Protocol.CONFIG_BLOCK, slot, PadConfig.SIZE)),
        PadLighting.of(readBlocks(Protocol.READ_LED, Protocol.LED_BLOCK, slot, PadLighting.SIZE)),
    )

    /**
     * Grava [wanted] e devolve o que ficou no controle, já conferido.
     * Só grava se o perfil ainda for [baseline] e depois que [backup] guardar o estado atual.
     */
    fun apply(slot: Int, baseline: Profile, wanted: Profile, backup: (Profile) -> Unit): Profile {
        val current = readProfile(slot)
        if (!current.sameSettings(baseline)) throw ChangedOnPadException(current)
        backup(current)
        repeat(2) {
            if (!current.config.sameSettings(wanted.config)) writeConfig(slot, wanted.config.toByteArray())
            if (current.lighting != wanted.lighting) writeLighting(slot, wanted.lighting.toByteArray())
            val saved = readSaved(slot)
            if (saved.sameSettings(wanted)) return saved
        }
        throw PadException("O controle guardou algo diferente do que foi enviado. Restaure o backup feito agora há pouco, na aba Mais.")
    }

    /** Espera uma leitura dos botões. Nulo se nada chegou em [timeoutMs]. */
    fun readButtons(timeoutMs: Int): Int? {
        val p = link.read(timeoutMs) ?: return null
        return if (noteButtons(p)) lastButtons else null
    }

    /**
     * O que está salvo em [slot], e não a cópia temporária em que o controle trabalha:
     * ele só relê a memória permanente quando troca de perfil.
     */
    private fun readSaved(slot: Int): Profile {
        Thread.sleep(saveMs) // trocar antes de ele terminar de salvar perderia a gravação
        readProfile((slot + 1) % Protocol.SLOTS)
        return readProfile(slot)
    }

    // Os comandos 35 e 40 também começam uma gravação, mas ela some ao trocar de perfil ou desligar.
    private fun writeConfig(slot: Int, data: ByteArray) =
        writeBlocks(data, Protocol.START_CONFIG, Protocol.packet(Protocol.START_CONFIG, data.size / BLOCK, 0xA0, slot), Protocol.WRITE_CONFIG)

    private fun writeLighting(slot: Int, data: ByteArray) =
        writeBlocks(data, Protocol.START_LED, Protocol.packet(Protocol.START_LED, slot, data.size / BLOCK), Protocol.WRITE_LED)

    private fun readBlocks(request: Int, reply: Int, slot: Int, size: Int): ByteArray {
        val count = size / BLOCK
        repeat(TRIES) {
            drain()
            link.write(Protocol.packet(request, slot))
            val out = ByteArray(size)
            val seen = HashSet<Int>()
            while (seen.size < count) {
                val p = await(silenceMs) { cmd(it) == reply && u8(it, 16) < count && u8(it, 16) !in seen } ?: break
                val i = u8(p, 16)
                p.copyInto(out, i * BLOCK, 17, 17 + BLOCK)
                seen += i
            }
            if (seen.size == count) return out
        }
        throw PadException("A leitura do controle ficou incompleta. Reconecte o cabo e tente de novo.")
    }

    private fun writeBlocks(data: ByteArray, startCmd: Int, start: ByteArray, dataCmd: Int) {
        drain()
        ask(start) { cmd(it) == startCmd }
            ?: throw PadException("O controle não aceitou a gravação. Confira o cabo e tente de novo.")
        for (i in 0 until data.size / BLOCK) {
            val p = ByteArray(15)
            p[0] = 0xA5.toByte()
            p[1] = dataCmd.toByte()
            data.copyInto(p, 2, i * BLOCK, (i + 1) * BLOCK)
            p[12] = 0xA0.toByte()
            p[13] = i.toByte()
            p[14] = p.sum().toByte()
            // Algumas versões confirmam com o número do bloco e outras com o seguinte.
            // A leitura de conferência, no fim, é o que garante o resultado.
            ask(p) { cmd(it) == dataCmd && u8(it, 16) >= i }
                ?: throw PadException("A gravação parou no meio (bloco ${i + 1}). Reconecte o cabo e restaure o último backup, na aba Mais.")
        }
    }

    private fun ask(packet: ByteArray, tries: Int = TRIES, accept: (ByteArray) -> Boolean): ByteArray? {
        repeat(tries) {
            link.write(packet)
            await(silenceMs, accept)?.let { return it }
        }
        return null
    }

    private fun await(timeoutMs: Int, accept: (ByteArray) -> Boolean): ByteArray? {
        val end = now() + timeoutMs
        while (true) {
            val left = end - now()
            if (left <= 0) return null
            val p = link.read(left.toInt()) ?: continue
            if (isReply(p)) { if (accept(p)) return p } else noteButtons(p)
        }
    }

    /** Descarta respostas atrasadas de pedidos anteriores. */
    private fun drain() {
        val end = now() + 1500
        while (now() < end && await(DRAIN_MS) { true } != null) Unit
    }

    private fun noteButtons(p: ByteArray): Boolean {
        if (isReply(p) || p.size < 20 || p[0].toInt() != 0 || p[1].toInt() != 20) return false
        lastButtons = u8(p, 17) or (u8(p, 18) shl 8) or (u8(p, 19) shl 16) or (if (p.size > 20) u8(p, 20) shl 24 else 0)
        return true
    }

    private fun isReply(p: ByteArray) =
        p.size >= 27 && (u8(p, 14) == 0xA5 || u8(p, 14) == 0x5A) && (cmd(p) == Protocol.INFO || cmd(p) in 0x20..0x2A)

    private fun cmd(p: ByteArray) = u8(p, 15)
    private fun u8(p: ByteArray, i: Int) = p[i].toInt() and 0xFF
    private fun now() = System.nanoTime() / 1_000_000

    private companion object {
        const val BLOCK = 10
        const val TRIES = 3
        const val DRAIN_MS = 60
    }
}
