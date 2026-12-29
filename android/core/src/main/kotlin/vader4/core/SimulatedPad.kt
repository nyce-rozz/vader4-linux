package vader4.core

/**
 * Um Vader 4 Pro de mentira, para a demonstração do app e para os testes.
 *
 * Como o de verdade, ele trabalha numa cópia temporária do perfil em uso. Pedir outro perfil
 * joga a cópia fora e carrega o que está salvo, e só alguns comandos de gravação salvam a cópia.
 */
class SimulatedPad(private val realTime: Boolean = true) : Link {
    private val configs = Array(Protocol.SLOTS) { sampleConfig(it) }
    private val lights = Array(Protocol.SLOTS) { sampleLighting(it) }
    private val replies = ArrayDeque<ByteArray>()
    private var configSlot = 0
    private var lightSlot = 0
    private var liveConfig = configs[0].copyOf()
    private var liveLight = lights[0].copyOf()
    private var saves = false
    private var reported = 0

    /** Botões apertados agora, um bit por botão. */
    @Volatile var buttons = 0

    /** O que está salvo no perfil, e continua lá depois de desligar. */
    fun profile(slot: Int) = Profile(PadConfig.of(configs[slot]), PadLighting.of(lights[slot]))

    fun setProfile(slot: Int, p: Profile) {
        configs[slot] = p.config.toByteArray()
        lights[slot] = p.lighting.toByteArray()
        if (slot == configSlot) liveConfig = configs[slot].copyOf()
        if (slot == lightSlot) liveLight = lights[slot].copyOf()
    }

    private fun useConfig(slot: Int) {
        if (slot != configSlot) liveConfig = configs[slot].copyOf()
        configSlot = slot
    }

    private fun useLight(slot: Int) {
        if (slot != lightSlot) liveLight = lights[slot].copyOf()
        lightSlot = slot
    }

    override fun write(packet: ByteArray) {
        fun arg(i: Int) = packet[2 + i].toInt() and 0xFF
        when (val cmd = packet[1].toInt() and 0xFF) {
            Protocol.INFO -> reply(cmd, Protocol.VADER_4_PRO, 0, 0, 0, 0, 0x59, 0x69)
            Protocol.ACTIVE_SLOT -> reply(cmd, configSlot)
            Protocol.READ_CONFIG -> { useConfig(arg(0)); sendBlocks(Protocol.CONFIG_BLOCK, liveConfig) }
            Protocol.READ_LED -> { useLight(arg(0)); sendBlocks(Protocol.LED_BLOCK, liveLight) }
            Protocol.START_CONFIG -> { useConfig(arg(2)); saves = true; reply(cmd) }
            Protocol.START_LED -> { useLight(arg(0)); saves = true; reply(cmd) }
            TRY_CONFIG -> { useConfig(arg(3)); saves = false; reply(cmd) }
            TRY_LED -> { useLight(arg(3)); saves = false; reply(cmd) }
            Protocol.WRITE_CONFIG, Protocol.WRITE_LED -> {
                val isConfig = cmd == Protocol.WRITE_CONFIG
                val live = if (isConfig) liveConfig else liveLight
                val block = arg(11)
                packet.copyInto(live, block * 10, 2, 12)
                if (block == live.size / 10 - 1) {
                    if (isConfig) live[225]++ // o controle conta as gravações
                    if (saves) live.copyInto(if (isConfig) configs[configSlot] else lights[lightSlot])
                }
                reply(cmd, block + 1, *IntArray(10) { arg(it) })
            }
        }
    }

    override fun read(timeoutMs: Int): ByteArray? {
        replies.removeFirstOrNull()?.let {
            if (realTime) Thread.sleep(2)
            return it
        }
        val now = buttons
        if (now != reported) {
            reported = now
            return ByteArray(32).also { p ->
                p[1] = 20
                for (i in 0 until 4) p[17 + i] = (now ushr (8 * i)).toByte()
            }
        }
        if (realTime) Thread.sleep(minOf(timeoutMs, 5).toLong())
        return null
    }

    override fun close() = Unit

    private fun sendBlocks(cmd: Int, data: ByteArray) {
        for (i in 0 until data.size / 10) reply(cmd, i, *IntArray(10) { data[i * 10 + it].toInt() })
    }

    private fun reply(cmd: Int, vararg body: Int) {
        val p = ByteArray(32)
        p[1] = 20
        p[14] = 0xA5.toByte()
        p[15] = cmd.toByte()
        body.forEachIndexed { i, v -> p[16 + i] = v.toByte() }
        replies += p
    }

    private companion object {
        // Aplicam na hora, mas não salvam.
        const val TRY_CONFIG = 35
        const val TRY_LED = 40

        fun sampleConfig(slot: Int): ByteArray {
            val b = ByteArray(PadConfig.SIZE)
            b[0] = 1
            b[1] = 3
            for (key in 0 until 32) b[13 + key * 3] = 0xFF.toByte()
            b.fill(0xFF.toByte(), 230, 768)
            b[770] = Protocol.slotName(slot)[0].code.toByte()
            val blank = PadConfig.of(b)
            if (slot != 0) return blank.toByteArray()
            val combo = MacroTrack(
                listOf(
                    Press(Keys.LB, 0, 620), Press(Keys.X, 80, 90), Press(Keys.X, 240, 90),
                    Press(Keys.Y, 400, 140), Press(Keys.A, 600, 80), Press(Keys.B, 720, 160),
                ),
            )
            return blank.remap(Keys.M1, Keys.A)
                .withMacro(Macro(Keys.M2, PlayMode.ONCE, 0, combo.toSteps()))
                .toByteArray()
        }

        fun sampleLighting(slot: Int): ByteArray {
            val blank = PadLighting.of(ByteArray(PadLighting.SIZE).also { it[1] = 2 })
            val led = when (slot) {
                0 -> LedSettings(LedMode.FIXED, 0x2F7BFF, 80, 50)
                1 -> LedSettings(LedMode.RAINBOW, 0, 70, 60)
                2 -> LedSettings(LedMode.FIXED, 0xFF6A1F, 60, 50)
                else -> LedSettings(LedMode.OFF, 0, 0, 50)
            }
            return blank.apply(led).toByteArray()
        }
    }
}
