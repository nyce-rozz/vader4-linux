package vader4.core

/** O controle de verdade e o virtual, vistos pelo Linux do celular. Eventos vêm em trios: tipo, código, valor. */
interface PadPort {
    /** Pega o controle só para o app e cria o virtual. Falso se ele não está conectado. */
    fun open(): Boolean

    /** Espera até [timeoutMs]. Vazio se nada chegou, nulo se o controle sumiu. */
    fun read(timeoutMs: Int): IntArray?
    fun write(events: IntArray)
    fun close()
}

/**
 * Lê o Vader 4 Pro no Bluetooth (luz azul), aplica o perfil e entrega o resultado como um controle de Xbox 360.
 * [step] roda sempre na mesma linha de execução; o resto pode ser chamado de qualquer uma.
 */
class WirelessEngine(private val port: PadPort, private val clock: () -> Long) {
    enum class State { WAITING, ON, FAILED }

    @Volatile var state = State.WAITING
        private set
    @Volatile var problem: String? = null
        private set

    @Volatile private var wanted: PadConfig? = null
    private var used: PadConfig? = null
    private var mapper = LiveMapper()

    // O controle de verdade.
    private var mask = 0
    private var guide = false
    private val axes = IntArray(18)

    // O que o jogo já recebeu.
    private var output = 0
    private val sent = HashMap<Int, Int>()

    private val recorded = ArrayDeque<Long>()
    private var recordedUntil = 0L

    fun setConfig(c: PadConfig) { wanted = c }

    fun step() {
        if (state != State.ON && !connect()) return
        val before = clock()
        wanted?.let { if (it !== used) { used = it; mapper.setConfig(it, before, ::emit) } }
        mapper.advance(before, ::emit)
        val wait = mapper.nextAt?.let { (it - before).coerceIn(0, IDLE_MS) } ?: IDLE_MS
        val events = port.read(wait.toInt())
        if (events == null) {
            port.close()
            state = State.WAITING
            return
        }
        val now = clock()
        mapper.advance(now, ::emit)
        for (i in events.indices step 3) {
            when (events[i]) {
                EV_KEY -> key(events[i + 1], events[i + 2] != 0)
                EV_ABS -> axis(events[i + 1], events[i + 2])
                EV_SYN -> frame(now)
            }
        }
        flush(now) // também percebe quando a gravação acabou
    }

    /**
     * Os botões crus desde a última chamada, em pares de hora e máscara. A primeira chamada devolve o que está
     * apertado agora. Enquanto alguém continuar chamando, o jogo (e a própria tela do app) não recebe nada.
     */
    fun record(): LongArray = synchronized(recorded) {
        val now = clock()
        if (now > recordedUntil) {
            recorded.clear()
            recorded += now; recorded += mask.toLong()
        }
        recordedUntil = now + RECORD_KEEP_MS
        recorded.toLongArray().also { recorded.clear() }
    }

    fun close() {
        if (state == State.ON) port.close()
        state = State.WAITING
    }

    private fun connect(): Boolean {
        val found = try {
            port.open()
        } catch (e: PadException) {
            problem = e.message
            state = State.FAILED
            return false
        }
        problem = null
        state = if (found) State.ON else State.WAITING
        mask = 0; guide = false; axes.fill(0); output = 0; sent.clear(); used = null
        mapper = LiveMapper()
        return found
    }

    private fun key(code: Int, down: Boolean) {
        if (code == KEY_RED) { guide = down; return }
        val key = BUTTONS[code] ?: return
        set(key, down)
    }

    private fun axis(code: Int, value: Int) {
        if (code !in axes.indices) return
        axes[code] = value
        if (code == HAT_X) { set(Keys.LEFT, value < 0); set(Keys.RIGHT, value > 0) }
        if (code == HAT_Y) { set(Keys.UP, value < 0); set(Keys.DOWN, value > 0) }
    }

    private fun set(key: Int, down: Boolean) {
        mask = if (down) mask or (1 shl key) else mask and (1 shl key).inv()
    }

    private var lastMask = 0
    private fun frame(now: Long) {
        if (mask != lastMask) synchronized(recorded) {
            if (now <= recordedUntil && recorded.size < 20_000) { recorded += now; recorded += mask.toLong() }
            lastMask = mask
        }
        mapper.onButtons(mask, now, ::emit)
        flush(now)
    }

    private fun emit(buttons: Int) {
        output = buttons
        flush(clock())
    }

    private fun flush(now: Long) {
        val muted = synchronized(recorded) { now <= recordedUntil }
        val out = if (muted) 0 else output
        val events = ArrayList<Int>()
        fun put(type: Int, code: Int, value: Int) {
            val id = type shl 16 or code
            if ((sent[id] ?: 0) == value) return
            sent[id] = value
            events += type; events += code; events += value
        }
        fun on(key: Int) = out ushr key and 1
        for ((key, code) in XBOX) put(EV_KEY, code, on(key))
        put(EV_KEY, BTN_MODE, if (guide && !muted) 1 else 0)
        put(EV_ABS, HAT_X, on(Keys.RIGHT) - on(Keys.LEFT))
        put(EV_ABS, HAT_Y, on(Keys.DOWN) - on(Keys.UP))
        fun stick(from: Int, to: Int) = put(EV_ABS, to, if (muted) 0 else wide(axes[from]))
        stick(ABS_X, XBOX_LX); stick(ABS_Y, XBOX_LY); stick(ABS_Z, XBOX_RX); stick(ABS_RZ, XBOX_RY)
        fun trigger(key: Int, from: Int, to: Int) =
            put(EV_ABS, to, if (on(key) == 1) 255 else if (!muted && mapper.passes(key)) axes[from].coerceIn(0, 255) else 0)
        trigger(Keys.LT, ABS_BRAKE, XBOX_LT); trigger(Keys.RT, ABS_GAS, XBOX_RT)
        if (events.isEmpty()) return
        events += EV_SYN; events += 0; events += 0
        port.write(events.toIntArray())
    }

    private companion object {
        const val IDLE_MS = 250L
        const val RECORD_KEEP_MS = 700L

        const val EV_SYN = 0
        const val EV_KEY = 1
        const val EV_ABS = 3
        const val ABS_X = 0
        const val ABS_Y = 1
        const val ABS_Z = 2
        const val ABS_RZ = 5
        const val ABS_GAS = 9
        const val ABS_BRAKE = 10
        const val HAT_X = 16
        const val HAT_Y = 17
        const val XBOX_LX = 0
        const val XBOX_LY = 1
        const val XBOX_LT = 2
        const val XBOX_RX = 3
        const val XBOX_RY = 4
        const val XBOX_RT = 5
        const val KEY_RED = 398
        const val BTN_MODE = 316

        /** −128..127 para −32768..32767, com o centro em zero. */
        fun wide(v: Int) = if (v >= 0) (v.coerceAtMost(127) * 32767) / 127 else v.coerceAtLeast(-128) * 256

        /** Teclas do Vader 4 Pro com a luz azul, conferidas em um controle de verdade. */
        val BUTTONS = mapOf(
            304 to Keys.A, 305 to Keys.B, 307 to Keys.X, 308 to Keys.Y, 310 to Keys.LB, 311 to Keys.RB,
            312 to Keys.LT, 313 to Keys.RT, 314 to Keys.SELECT, 315 to Keys.START, 317 to Keys.L3, 318 to Keys.R3,
            256 to Keys.C, 28 to Keys.Z, 161 to Keys.M1, 402 to Keys.M2, 403 to Keys.M3, 377 to Keys.M4,
        )
        val XBOX = mapOf(
            Keys.A to 304, Keys.B to 305, Keys.X to 307, Keys.Y to 308, Keys.LB to 310, Keys.RB to 311,
            Keys.SELECT to 314, Keys.START to 315, Keys.L3 to 317, Keys.R3 to 318,
        )
    }
}
