package io.github.nycerozz.vader4.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nycerozz.vader4.MacroEdit
import io.github.nycerozz.vader4.PadViewModel
import io.github.nycerozz.vader4.UiState
import vader4.core.Keys
import vader4.core.MacroStep
import vader4.core.Mapping
import vader4.core.PadConfig
import vader4.core.PlayMode
import vader4.core.Press

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MacroEditor(st: UiState, e: MacroEdit, vm: PadViewModel) {
    var leaving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<Press?>(null) } // aperto aberto na folha; durationMs 0 = novo
    val config = st.profile.config
    val m = e.macro
    val room = config.freeSteps(ignoring = e.original) - e.track.presses.size * 2 - e.track.others.size
    val leave = { if (e.changed) leaving = true else vm.closeEditor() }
    BackHandler { if (e.recording) vm.stopRecording() else leave() }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Macro em ${Keys.name(m.trigger)}", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            if (e.original != null) TextButton({ deleting = true }, enabled = !e.recording) { Text("Apagar", style = MaterialTheme.typography.labelLarge, color = Ink.alert) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
            if (e.recording) {
                PadDrawing(Face.FRONT, st.led, Modifier.padding(top = 56.dp).fillMaxWidth().height(250.dp))
                Recording(e, vm)
            } else {
                Text("Botão que dispara", style = MaterialTheme.typography.titleMedium, color = Ink.quiet)
                val taken = config.macros.map { it.trigger } - setOfNotNull(e.original).toSet()
                val triggers = (listOf(Keys.M1, Keys.M2, Keys.M3, Keys.M4, Keys.C, Keys.Z) + m.trigger).distinct()
                Choice(triggers.map { it to Keys.name(it) }, m.trigger, { k -> vm.changeMacro { it.copy(trigger = k) } }) { it !in taken }
                (config.mapping(m.trigger) as? Mapping.Button)?.let { Note("Hoje ${Keys.name(m.trigger)} faz ${Keys.name(it.key)}. A macro entra no lugar.") }

                Text("Como toca", style = MaterialTheme.typography.titleMedium, color = Ink.quiet)
                Choice(
                    listOf(PlayMode.ONCE to "Uma vez", PlayMode.WHILE_HELD to "Enquanto segura", PlayMode.TOGGLE to "Liga e desliga"), m.mode,
                    { mode -> vm.changeMacro { it.copy(mode = mode, rawMode = mode.code) } },
                )
                if (m.mode == PlayMode.WHILE_HELD || m.mode == PlayMode.TOGGLE) {
                    MsStepper("Pausa entre repetições", m.intervalMs, 0..PadConfig.MAX_INTERVAL, { v -> vm.changeMacro { it.copy(intervalMs = v) } })
                }

                Text("Sequência", style = MaterialTheme.typography.titleMedium, color = Ink.quiet)
                if (e.track.presses.isEmpty() && e.track.others.isEmpty()) {
                    Note("Toque em Gravar e faça a sequência no controle, no ritmo que você quer. Se preferir, adicione botão por botão.")
                } else {
                    Timeline(e.track, Modifier.padding(vertical = 4.dp))
                    Note("Dura ${seconds(e.track.durationMs)}. Toque em um botão para mudar o tempo.")
                }
                if (e.track.others.isNotEmpty()) Note("Esta macro também mexe o analógico (${e.track.others.size} passos, feitos em outro app). Esses passos continuam, a menos que você grave de novo.")
                e.error?.let { Note(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Ink.alert) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MainButton(if (e.track.presses.isEmpty()) "Gravar" else "Gravar de novo", vm::startRecording, Modifier.weight(1f), st.busy == null)
                    SideButton("Adicionar botão", { open = Press(Keys.A, if (e.track.presses.isEmpty()) 0 else e.track.durationMs + 50, 0) }, Modifier.weight(1f), room >= 2)
                }
                for (p in e.track.presses) PanelRow({ open = p }) {
                    KeyCap(p.key)
                    Text("Aos ${seconds(p.startMs)}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text("por ${seconds(p.durationMs)}", style = MaterialTheme.typography.bodyMedium, color = Ink.quiet)
                }
            }
        }
        if (!e.recording) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp)) {
            SideButton("Cancelar", leave, Modifier.weight(1f))
            MainButton("Guardar macro", vm::saveMacro, Modifier.weight(1.6f), e.track.presses.isNotEmpty() || e.track.others.isNotEmpty())
        }
    }

    open?.let { p ->
        PressSheet(p, close = { open = null }) { changed ->
            val list = e.track.presses.toMutableList()
            val at = list.indexOf(p)
            if (at >= 0) list.removeAt(at)
            if (changed != null) list += changed
            vm.setPresses(list)
            open = null
        }
    }
    if (leaving) Ask("Sair sem guardar a macro?", "As mudanças desta macro serão perdidas.", "Sair", { leaving = false }) { vm.closeEditor() }
    if (deleting) Ask("Apagar esta macro?", "${Keys.name(e.original ?: m.trigger)} volta ao padrão. O controle só muda quando você tocar em Aplicar.", "Apagar", { deleting = false }) { vm.deleteMacro() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Recording(e: MacroEdit, vm: PadViewModel) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Ink.raised).padding(20.dp), Arrangement.spacedBy(16.dp),
) {
    Text("Gravando. Faça a sequência no controle.", style = MaterialTheme.typography.titleLarge)
    Note("O tempo começa no primeiro botão. Analógicos e botões extras não entram.")
    val held = Keys.outputs.filter { e.pressed ushr it and 1 == 1 }
    FlowRow(Modifier.heightIn(min = 40.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { held.forEach { KeyCap(it) } }
    MainButton("Parar", vm::stopRecording, Modifier.fillMaxWidth())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PressSheet(initial: Press, close: () -> Unit, done: (Press?) -> Unit) {
    val isNew = initial.durationMs == 0
    var p by remember(initial) { mutableStateOf(if (isNew) initial.copy(durationMs = 50) else initial) }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true), containerColor = Ink.raised, contentColor = Ink.bone) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding(), Arrangement.spacedBy(14.dp)) {
            Text(if (isNew) "Novo botão na sequência" else "Botão na sequência", style = MaterialTheme.typography.titleLarge)
            KeyGrid(p.key) { p = p.copy(key = it) }
            MsStepper("Começa em", p.startMs, 0..(MacroStep.MAX_MS - 10), { p = p.copy(startMs = it) })
            MsStepper("Fica apertado por", p.durationMs, 10..60_000, { p = p.copy(durationMs = it) })
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SideButton(if (isNew) "Cancelar" else "Tirar", { if (isNew) close() else done(null) }, Modifier.weight(1f), color = if (isNew) Ink.bone else Ink.alert)
                MainButton(if (isNew) "Adicionar" else "Pronto", { done(p) }, Modifier.weight(1.6f))
            }
        }
    }
}

@Composable
private fun Ask(title: String, text: String, yes: String, close: () -> Unit, onYes: () -> Unit) = AlertDialog(
    close, containerColor = Ink.raised,
    title = { Text(title, style = MaterialTheme.typography.titleLarge) }, text = { Note(text) },
    confirmButton = { TextButton({ close(); onYes() }) { Text(yes) } },
    dismissButton = { TextButton(close) { Text("Voltar") } },
)
