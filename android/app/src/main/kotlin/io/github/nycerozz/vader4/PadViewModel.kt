package io.github.nycerozz.vader4

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vader4.core.Backup
import vader4.core.BackupStore
import vader4.core.ChangedOnPadException
import vader4.core.Keys
import vader4.core.LedMode
import vader4.core.LedSettings
import vader4.core.Link
import vader4.core.Macro
import vader4.core.MacroRecorder
import vader4.core.MacroTrack
import vader4.core.PadException
import vader4.core.PadInfo
import vader4.core.PadLighting
import vader4.core.PadSession
import vader4.core.PhoneProfiles
import vader4.core.PlayMode
import vader4.core.Press
import vader4.core.Profile
import vader4.core.Protocol
import vader4.core.SimulatedPad
import vader4.core.WirelessEngine

/** A macro aberta na tela de edição. [original] é o botão dela no perfil, ou nulo se é nova. */
data class MacroEdit(
    val original: Int?,
    val macro: Macro,
    val track: MacroTrack,
    val changed: Boolean = false,
    val recording: Boolean = false,
    val pressed: Int = 0,
    val error: String? = null,
)

data class UiState(
    val connecting: String? = null,
    val info: PadInfo? = null,
    val demo: Boolean = false,
    val activeSlot: Int? = null,
    val slot: Int = 0,
    /** O que está no controle e o que o usuário editou, um por perfil. */
    val saved: List<Profile> = emptyList(),
    val draft: List<Profile> = emptyList(),
    val leds: List<LedSettings> = emptyList(),
    val busy: String? = null,
    val message: String? = null,
    val error: String? = null,
    val backups: List<Backup> = emptyList(),
    val editor: MacroEdit? = null,
    /** O passo a passo do Bluetooth está aberto. */
    val pairing: Boolean = false,
    val setup: Setup = Setup(),
    /** Ligado por Bluetooth: os perfis ficam no celular, que é quem toca as macros. Cada mudança vale na hora. */
    val wireless: Boolean = false,
    val engine: WirelessEngine.State = WirelessEngine.State.WAITING,
    val engineProblem: String? = null,
) {
    val ready get() = info != null || wireless
    val profile get() = draft[slot]
    val led get() = leds[slot]
    fun dirty(s: Int = slot) = !wireless && !draft[s].sameSettings(saved[s])
}

/** Os testes trocam por um celular simulado. */
internal var openWireless: (Application) -> Wireless = ::ShizukuWireless

class PadViewModel(app: Application) : AndroidViewModel(app) {
    private val usb = UsbPads(app)
    private val io = Executors.newSingleThreadExecutor().asCoroutineDispatcher() // o cabo só aceita uma conversa por vez
    private val state = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = state

    private var link: Link? = null
    private var session: PadSession? = null
    private var store = BackupStore(File(app.filesDir, "backups"))
    private var demoInput: Job? = null
    @Volatile private var recording = false

    private val wireless = openWireless(app)
    private val phone = PhoneProfiles(File(app.filesDir, "bluetooth"))
    private val prefs = app.getSharedPreferences("bluetooth", 0)
    private var live: WirelessLink? = null
    private var liveJob: Job? = null

    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (link != null && !state.value.demo && usb.find() == null) release("O cabo foi desconectado.")
        }
    }

    init {
        ContextCompat.registerReceiver(app, unplugged, IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED), ContextCompat.RECEIVER_NOT_EXPORTED)
        viewModelScope.launch {
            // As macros ficaram ligadas da última vez: volta direto para elas assim que o Shizuku responder.
            var resume = prefs.getBoolean(KEEP_ON, false)
            wireless.setup.collect { setup ->
                state.update { it.copy(setup = setup) }
                if (resume && setup.helper == Setup.Helper.READY) {
                    resume = false
                    startWireless()
                }
            }
        }
    }

    // ---------- Bluetooth ----------

    fun openPairing() {
        wireless.refresh()
        state.update { it.copy(pairing = true, error = null, message = null) }
    }

    fun closePairing() = state.update { it.copy(pairing = false, error = null) }

    /** Voltou de outro app: o Shizuku pode ter sido instalado ou ligado. */
    fun refresh() = wireless.refresh()

    fun allowHelper() {
        viewModelScope.launch {
            try {
                if (!wireless.askPermission()) state.update { it.copy(error = "Sem essa autorização, o app não consegue tocar macros por Bluetooth. Toque em Autorizar e aceite.") }
                else state.update { it.copy(error = null) }
            } catch (e: PadException) {
                state.update { it.copy(error = e.message) }
            }
        }
    }

    fun startWireless() {
        if (state.value.connecting != null || state.value.ready) return
        state.update { it.copy(connecting = "Ligando as macros…", error = null) }
        viewModelScope.launch {
            try {
                val opened = wireless.start()
                val slot = phone.slot
                val profiles = withContext(io) { phone.load() }.map { Profile(it, PHONE_LIGHTS) }
                withContext(io) { opened.setConfig(profiles[slot].config) }
                live = opened
                prefs.edit().putBoolean(KEEP_ON, true).apply()
                state.update { UiState(wireless = true, setup = it.setup, slot = slot, saved = profiles, draft = profiles, leds = profiles.map(::ledsOf)) }
                liveJob = viewModelScope.launch { watch(opened) }
            } catch (e: PadException) {
                release(e.message)
            }
        }
    }

    private suspend fun watch(service: WirelessLink) = try {
        coroutineScope {
            launch {
                var before = state.value.let { it.slot to it.draft }
                state.filter { it.wireless }.map { it.slot to it.draft }.distinctUntilChanged().collect { (slot, profiles) ->
                    val old = before
                    before = slot to profiles
                    withContext(io) {
                        try {
                            for (i in profiles.indices) if (profiles[i] != old.second[i]) phone.save(i, profiles[i].config)
                            if (slot != old.first) phone.slot = slot
                        } catch (e: PadException) {
                            state.update { it.copy(error = e.message) }
                        }
                        service.setConfig(profiles[slot].config)
                    }
                }
            }
            launch {
                while (true) {
                    val (engine, problem) = withContext(io) { service.state() }
                    state.update { it.copy(engine = engine, engineProblem = problem) }
                    delay(1000)
                }
            }
        }
    } catch (e: PadException) {
        release(e.message)
    }

    // ---------- cabo ----------

    fun connect() = start {
        val device = usb.find() ?: throw PadException(
            "Não encontrei o Vader 4 Pro. Ligue o controle, coloque no modo XInput e conecte o cabo USB. " +
                "O celular precisa aceitar acessórios USB (OTG).",
        )
        progress("Aguardando sua permissão…")
        if (!usb.askPermission(device)) throw PadException("Sem a permissão de USB, o app não consegue falar com o controle. Toque em Conectar e aceite o pedido.")
        progress("Conectando…")
        withContext(io) { usb.open(device) }
    }

    fun demo() = start(demo = true) { SimulatedPad() }

    private fun start(demo: Boolean = false, open: suspend () -> Link) {
        if (state.value.connecting != null || state.value.ready) return
        state.update { it.copy(connecting = "Procurando o controle…", error = null, message = null) }
        viewModelScope.launch {
            try {
                val opened = open()
                link = opened
                val s = PadSession(opened)
                session = s
                store = BackupStore(File(getApplication<Application>().filesDir, if (demo) "demo" else "backups"))
                withContext(io) {
                    val info = s.info()
                    if (info.model != Protocol.VADER_4_PRO) throw PadException("Este controle não é um Vader 4 Pro (modelo ${info.model}). Para não estragar nada, o app não continua.")
                    val active = s.activeSlot()
                    val profiles = List(Protocol.SLOTS) { slot ->
                        progress("Lendo o perfil ${Protocol.slotName(slot)}…")
                        s.readProfile(slot).also { store.saveOriginal(slot, it) }
                    }
                    val backups = store.list()
                    state.update { old ->
                        // Reconectou o mesmo controle sem ele mudar: as edições não gravadas continuam.
                        val keep = old.demo == demo && old.saved.size == profiles.size
                        val draft = profiles.mapIndexed { i, p -> if (keep && old.saved[i].sameSettings(p)) old.draft[i] else p }
                        UiState(
                            setup = old.setup, info = info, demo = demo, activeSlot = active, slot = if (keep) old.slot else active ?: 0,
                            saved = profiles, draft = draft, leds = draft.map(::ledsOf), backups = backups, editor = old.editor.takeIf { keep },
                        )
                    }
                }
            } catch (e: PadException) {
                release(e.message)
            }
        }
    }

    fun disconnect() {
        if (state.value.wireless) prefs.edit().putBoolean(KEEP_ON, false).apply()
        val done = when {
            state.value.demo -> null
            state.value.wireless -> "Macros desligadas. O controle voltou ao normal."
            else -> "Controle solto. Para jogar, desconecte e reconecte o cabo."
        }
        release(null)
        state.update { it.copy(message = done) }
    }

    private fun release(reason: String?) {
        recording = false
        demoInput?.cancel()
        live?.close(stop = true)
        live = null
        liveJob?.cancel()
        val old = link
        link = null
        session = null
        if (old != null) CoroutineScope(io).launch { runCatching { old.close() } }
        state.update { it.copy(connecting = null, info = null, wireless = false, busy = null, message = null, error = reason, editor = it.editor?.copy(recording = false, pressed = 0)) }
    }

    override fun onCleared() {
        getApplication<Application>().unregisterReceiver(unplugged)
        live?.close(stop = false) // o serviço continua tocando as macros sem o app
        live = null
        wireless.release()
        release(null)
    }

    private fun progress(text: String) = state.update { it.copy(connecting = text) }

    // ---------- edição ----------

    fun selectSlot(slot: Int) = state.update { it.copy(slot = slot) }

    fun remap(key: Int, target: Int?) = edit { it.copy(config = it.config.remap(key, target)) }

    fun setLeds(s: LedSettings) = state.update { st ->
        val p = st.profile
        st.copy(
            leds = st.leds.toMutableList().also { it[st.slot] = s },
            draft = st.draft.toMutableList().also { it[st.slot] = p.copy(lighting = p.lighting.apply(s)) },
        )
    }

    fun discard() = state.update { it.withDraft(it.slot, it.saved[it.slot]) }

    fun discardAll() = state.update { st -> st.copy(draft = st.saved, leds = st.saved.map(::ledsOf)) }

    fun dismiss() = state.update { it.copy(message = null, error = null) }

    private fun edit(change: (Profile) -> Profile) {
        try {
            val st = state.value
            val next = change(st.profile)
            state.update { s -> s.copy(draft = s.draft.toMutableList().also { it[st.slot] = next }) }
        } catch (e: PadException) {
            state.update { it.copy(error = e.message) }
        }
    }

    // ---------- gravar no controle ----------

    fun apply() = write(state.value.slot, state.value.profile) { "Perfil ${Protocol.slotName(it)} gravado e conferido." }

    fun restore(b: Backup) = task("Abrindo o backup…") {
        val profile = store.load(b)
        writeNow(b.slot, profile) { "Backup restaurado no perfil ${Protocol.slotName(it)}." }
        state.update { it.copy(slot = b.slot) }
    }

    fun backupNow() = task("Lendo o controle…") { s ->
        for (slot in 0 until Protocol.SLOTS) store.save(slot, s.readProfile(slot), System.currentTimeMillis())
        state.update { it.copy(backups = store.list(), message = "Backup dos quatro perfis salvo no celular.") }
    }

    private fun write(slot: Int, wanted: Profile, done: (Int) -> String) =
        task("Gravando o perfil ${Protocol.slotName(slot)}…") { writeNow(slot, wanted, done) }

    private fun writeNow(slot: Int, wanted: Profile, done: (Int) -> String) {
        val s = session ?: return
        try {
            val saved = s.apply(slot, state.value.saved[slot], wanted) { store.save(slot, it, System.currentTimeMillis()) }
            state.update { it.copy(saved = it.saved.with(slot, saved), message = done(slot)).withDraft(slot, saved) }
        } catch (e: ChangedOnPadException) {
            state.update {
                it.copy(
                    saved = it.saved.with(slot, e.current), draft = it.draft.with(slot, wanted), leds = it.leds.with(slot, ledsOf(wanted)),
                    error = "O perfil ${Protocol.slotName(slot)} mudou no controle depois que o app leu. Nada foi gravado. " +
                        "Toque em Aplicar de novo para gravar por cima, ou em Descartar para ficar com o que está no controle.",
                )
            }
        } catch (e: PadException) {
            // Mostra o que realmente ficou no controle, se ele ainda responder.
            runCatching { s.readProfile(slot) }.onSuccess { now -> state.update { it.copy(saved = it.saved.with(slot, now)) } }
            throw e
        } finally {
            state.update { it.copy(backups = store.list()) }
        }
    }

    private fun task(label: String, block: suspend (PadSession) -> Unit) {
        val s = session ?: return
        if (state.value.busy != null) return
        state.update { it.copy(busy = label, message = null) }
        viewModelScope.launch(io) {
            try {
                block(s)
            } catch (e: PadException) {
                state.update { it.copy(error = e.message) }
            } finally {
                state.update { it.copy(busy = null) }
            }
        }
    }

    // ---------- macros ----------

    fun editMacro(m: Macro) = state.update { it.copy(editor = MacroEdit(m.trigger, m, MacroTrack.from(m.steps))) }

    fun newMacro(trigger: Int? = null) = state.update { st ->
        val used = st.profile.config.macros.map { it.trigger }
        val existing = st.profile.config.macros.find { it.trigger == trigger }
        if (existing != null) return@update st.copy(editor = MacroEdit(existing.trigger, existing, MacroTrack.from(existing.steps)))
        val free = trigger ?: listOf(Keys.M1, Keys.M2, Keys.M3, Keys.M4, Keys.C, Keys.Z).firstOrNull { it !in used } ?: return@update st
        st.copy(editor = MacroEdit(null, Macro(free, PlayMode.ONCE, 0, emptyList()), MacroTrack(emptyList())))
    }

    fun changeMacro(change: (Macro) -> Macro) = state.update { st ->
        st.copy(editor = st.editor?.let { it.copy(macro = change(it.macro), changed = true, error = null) })
    }

    fun setPresses(presses: List<Press>) = state.update { st ->
        st.copy(editor = st.editor?.let { it.copy(track = it.track.copy(presses = presses.sortedBy(Press::startMs)), changed = true, error = null) })
    }

    fun closeEditor() {
        recording = false
        state.update { it.copy(editor = null) }
    }

    fun saveMacro() = state.update { st ->
        val e = st.editor ?: return@update st
        e.track.problem()?.let { return@update st.copy(editor = e.copy(error = it)) }
        try {
            // Se só o nome do botão ou o modo mudou, os passos voltam exatamente como estavam.
            val untouched = MacroTrack.from(e.macro.steps) == e.track && e.macro.steps.isNotEmpty()
            val macro = if (untouched) e.macro else e.macro.copy(steps = e.track.toSteps())
            val config = st.profile.config.withMacro(macro, replacing = e.original ?: macro.trigger)
            st.copy(draft = st.draft.with(st.slot, st.profile.copy(config = config)), editor = null)
        } catch (x: PadException) {
            st.copy(editor = e.copy(error = x.message))
        }
    }

    fun deleteMacro() = state.update { st ->
        val key = st.editor?.original ?: return@update st.copy(editor = null)
        st.copy(draft = st.draft.with(st.slot, st.profile.copy(config = st.profile.config.withoutMacro(key))), editor = null)
    }

    /** De onde a gravação lê os botões: o cabo ou o serviço do Bluetooth. */
    private interface Source {
        /** O que já está apertado antes de começar. */
        fun settle(): Int
        fun next(each: (mask: Int, timeMs: Long) -> Unit)
    }

    private fun source(): Source? {
        val s = session
        val service = live
        return when {
            s != null -> object : Source {
                override fun settle(): Int {
                    // O que ficou na fila do cabo é passado: serve só para saber o que já está apertado.
                    val settled = SystemClock.elapsedRealtime() + 150
                    while (SystemClock.elapsedRealtime() < settled) s.readButtons(30)
                    return s.lastButtons
                }
                override fun next(each: (Int, Long) -> Unit) {
                    s.readButtons(50)?.let { each(it, SystemClock.elapsedRealtime()) }
                }
            }
            service != null -> object : Source {
                override fun settle(): Int = service.record().last().toInt()
                override fun next(each: (Int, Long) -> Unit) {
                    Thread.sleep(40)
                    service.record().toList().chunked(2) { (time, mask) -> each(mask.toInt(), time) }
                }
            }
            else -> null
        }
    }

    fun startRecording() {
        val from = source() ?: return
        val before = state.value.editor ?: return
        if (recording || state.value.busy != null) return
        if (state.value.wireless && state.value.engine != WirelessEngine.State.ON) {
            state.update { it.copy(editor = before.copy(error = "O controle não está conectado. Ligue-o com a luz azul e tente de novo.")) }
            return
        }
        val room = state.value.profile.config.freeSteps(ignoring = before.original)
        recording = true
        state.update { it.copy(editor = before.copy(recording = true, error = null)) }
        if (state.value.demo) demoInput = viewModelScope.launch { playDemoInput() }
        viewModelScope.launch(io) {
            var problem: String? = null
            var track = MacroTrack(emptyList())
            try {
                val recorder = MacroRecorder(from.settle(), room)
                val limit = SystemClock.elapsedRealtime() + MAX_RECORDING_MS
                while (recording && problem == null) {
                    if (SystemClock.elapsedRealtime() > limit) { problem = "A gravação parou em 1 minuto."; break }
                    from.next { mask, time ->
                        if (problem != null) return@next
                        if (!recorder.onButtons(mask, time)) problem = "A memória de macros deste perfil encheu, então a gravação parou aqui."
                        state.update { st -> st.copy(editor = st.editor?.copy(pressed = mask)) }
                    }
                }
                track = recorder.finish(SystemClock.elapsedRealtime())
            } catch (e: PadException) {
                problem = e.message
            }
            recording = false
            demoInput?.cancel()
            state.update { st ->
                val e = st.editor ?: return@update st
                val got = track.presses.isNotEmpty()
                st.copy(
                    editor = e.copy(
                        recording = false, pressed = 0,
                        track = if (got) track else before.track, changed = e.changed || got,
                        error = problem ?: if (got) null else "Nenhum botão foi apertado. A sequência continua como estava.",
                    ),
                )
            }
        }
    }

    fun stopRecording() {
        recording = false
    }

    private suspend fun playDemoInput() {
        val pad = link as? SimulatedPad ?: return
        fun bits(vararg keys: Int) = keys.fold(0) { m, k -> m or (1 shl k) }
        try {
            for ((mask, ms) in listOf(0 to 500L, bits(Keys.DOWN) to 120L, bits(Keys.DOWN, Keys.RIGHT) to 90L, bits(Keys.RIGHT) to 110L, bits(Keys.RIGHT, Keys.X) to 140L, 0 to 160L, bits(Keys.RB) to 300L, bits(Keys.RB, Keys.Y) to 180L)) {
                pad.buttons = mask
                delay(ms)
            }
        } finally {
            pad.buttons = 0
        }
    }

    private companion object {
        const val MAX_RECORDING_MS = 60_000L
        const val DEFAULT_RGB = 0x2F7BFF
        const val KEEP_ON = "ligado"

        /** Por Bluetooth o controle não aceita mudar os LEDs; no desenho eles ficam azuis, como no modo certo. */
        val PHONE_LIGHTS = PadLighting.of(ByteArray(PadLighting.SIZE)).apply(LedSettings(LedMode.FIXED, DEFAULT_RGB, 80, 50))

        fun <T> List<T>.with(i: Int, value: T) = toMutableList().also { it[i] = value }

        /** Arco-íris e desligado não guardam uma cor escolhida; a tela precisa de uma para começar. */
        fun ledsOf(p: Profile) = p.lighting.settings.let { if (it.mode == LedMode.FIXED) it else it.copy(rgb = DEFAULT_RGB, brightness = if (it.brightness == 0) 50 else it.brightness) }

        fun UiState.withDraft(slot: Int, p: Profile) = copy(draft = draft.with(slot, p), leds = leds.with(slot, ledsOf(p)))
    }
}
