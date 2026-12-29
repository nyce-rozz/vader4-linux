package io.github.nycerozz.vader4.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nycerozz.vader4.PadViewModel
import io.github.nycerozz.vader4.UiState
import kotlinx.coroutines.delay
import vader4.core.LedMode
import vader4.core.LedSettings
import vader4.core.Protocol
import vader4.core.WirelessEngine

@Composable
fun App(vm: PadViewModel) {
    val st by vm.ui.collectAsStateWithLifecycle()
    Surface(Modifier.fillMaxSize(), color = Ink.ground) {
        val editor = st.editor
        var tab by rememberSaveable { mutableStateOf(Tab.BUTTONS) } // aqui para sobreviver à ida ao editor de macro
        when {
            !st.ready && st.pairing -> Box(Modifier.safeDrawingPadding()) { Pairing(st, vm) }
            !st.ready -> Box(Modifier.safeDrawingPadding()) { Connect(st, vm) }
            editor != null -> Box(Modifier.safeDrawingPadding()) { MacroEditor(st, editor, vm) }
            else -> Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) { Home(st, vm, tab) { tab = it } }
        }
        if (st.ready) st.error?.let { text ->
            AlertDialog(
                onDismissRequest = vm::dismiss, containerColor = Ink.raised, textContentColor = Ink.bone,
                text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
                confirmButton = { TextButton(vm::dismiss) { Text("Entendi") } },
            )
        }
    }
}

@Composable
private fun Connect(st: UiState, vm: PadViewModel) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        PadDrawing(Face.FRONT, LedSettings(if (st.connecting != null) LedMode.RAINBOW else LedMode.FIXED, 0x2F7BFF, 80, 100), Modifier.fillMaxWidth().height(250.dp))
        Spacer(Modifier.height(28.dp))
        Text("Conecte seu Vader 4 Pro", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Note("Por Bluetooth, o celular toca as macros durante o jogo. Pelo cabo, elas ficam gravadas no controle e dá para mudar os LEDs.", Modifier.padding(horizontal = 8.dp))
        (st.error ?: st.message)?.let {
            Spacer(Modifier.height(18.dp))
            Note(it, Modifier.fillMaxWidth().padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, if (st.error != null) Ink.alert else Ink.bone)
        }
        Spacer(Modifier.height(26.dp))
        if (st.connecting != null) {
            Working(st.connecting, Modifier.heightIn(min = 174.dp))
        } else {
            MainButton("Conectar por Bluetooth", vm::openPairing, Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            SideButton("Conectar pelo cabo", vm::connect, Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            TextButton(vm::demo, Modifier.fillMaxWidth().heightIn(min = 50.dp)) { Text("Explorar sem o controle", style = MaterialTheme.typography.labelLarge, color = Ink.quiet) }
        }
    }
}

@Composable
fun Working(text: String, modifier: Modifier = Modifier) = Row(modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
    Text(text, style = MaterialTheme.typography.titleMedium)
}

enum class Tab(val label: String) { BUTTONS("Botões"), MACROS("Macros"), LEDS("LEDs"), MORE("Mais") }

@Composable
private fun Home(st: UiState, vm: PadViewModel, tab: Tab, onTab: (Tab) -> Unit) {
    var face by rememberSaveable { mutableStateOf(if (tab == Tab.LEDS) Face.FRONT else Face.BACK) }
    var chosen by rememberSaveable { mutableStateOf<Int?>(null) } // botão com a folha de opções aberta

    fun open(key: Int) {
        face = faceOf(key)
        chosen = key
    }

    BoxWithConstraints {
        val wide = maxWidth > 680.dp
        Column(Modifier.fillMaxSize()) {
            Header(st)
            if (st.engineProblem != null) Note(st.engineProblem, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, Ink.alert)
            SlotTabs(st, vm::selectSlot)
            val pad: @Composable (Modifier) -> Unit = { m ->
                Column(m, horizontalAlignment = Alignment.CenterHorizontally) {
                    PadDrawing(face, st.led, Modifier.fillMaxWidth().weight(1f), chosen, onKey = ::open)
                    TextButton({ face = if (face == Face.FRONT) Face.BACK else Face.FRONT }) {
                        Text(if (face == Face.FRONT) "Ver parte de trás" else "Ver frente", style = MaterialTheme.typography.labelMedium, color = Ink.quiet)
                    }
                }
            }
            val panel: @Composable (Modifier) -> Unit = { m ->
                Column(m.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp)) {
                    when (tab) {
                        Tab.BUTTONS -> ButtonsPanel(st, ::open)
                        Tab.MACROS -> MacrosPanel(st, vm)
                        Tab.LEDS -> LedsPanel(st, vm::setLeds)
                        Tab.MORE -> MorePanel(st, vm)
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
            if (wide) Row(Modifier.weight(1f)) { pad(Modifier.weight(1f).fillMaxHeight()); panel(Modifier.weight(1f).fillMaxHeight()) }
            else {
                if (tab != Tab.MORE) pad(Modifier.fillMaxWidth().height(if (this@BoxWithConstraints.maxHeight < 700.dp) 200.dp else 262.dp))
                panel(Modifier.weight(1f).fillMaxWidth())
            }
            ApplyBar(st, vm)
            NavBar(tab, if (st.wireless) Tab.entries - Tab.LEDS else Tab.entries) {
                onTab(it)
                if (it == Tab.LEDS) face = Face.FRONT else if (it != Tab.MORE) face = Face.BACK
            }
        }
    }
    chosen?.let { key -> MappingSheet(st, key, vm) { chosen = null } }
}

@Composable
private fun Header(st: UiState) = Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Text("Vader 4 Pro", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
    val live = keyColor(vader4.core.Keys.A)
    val (color, text) = when {
        st.demo -> Ink.quiet to "Demonstração"
        !st.wireless -> live to "Conectado"
        st.engine == WirelessEngine.State.ON -> live to "Macros ligadas"
        st.engine == WirelessEngine.State.FAILED -> Ink.alert to "Macros paradas"
        else -> Ink.quiet to "Esperando o controle"
    }
    Box(Modifier.size(8.dp).background(color, CircleShape))
    Spacer(Modifier.width(8.dp))
    Text(text, style = MaterialTheme.typography.labelMedium, color = Ink.quiet)
}

@Composable
private fun SlotTabs(st: UiState, onSelect: (Int) -> Unit) = Column(Modifier.padding(horizontal = 20.dp).zIndex(1f)) { // por cima do brilho da luz
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Perfil", style = MaterialTheme.typography.titleMedium, color = Ink.quiet)
        Spacer(Modifier.width(14.dp))
        Choice(List(Protocol.SLOTS) { it to Protocol.slotName(it) + if (st.dirty(it)) " •" else "" }, st.slot, onSelect)
    }
    if (st.activeSlot != null && st.activeSlot != st.slot) {
        Note("O controle está usando o perfil ${Protocol.slotName(st.activeSlot)}.", Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun ApplyBar(st: UiState, vm: PadViewModel) {
    LaunchedEffect(st.message) {
        if (st.message != null) {
            delay(4000)
            vm.dismiss()
        }
    }
    val text = st.busy ?: st.message
    Column(Modifier.fillMaxWidth().background(if (st.dirty() || text != null) Ink.raised else Color.Transparent).padding(horizontal = 20.dp)) {
        if (text != null) Row(Modifier.heightIn(min = 66.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (st.busy != null) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(text, style = MaterialTheme.typography.titleMedium)
        } else if (st.dirty()) Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            SideButton("Descartar", vm::discard, Modifier.weight(1f))
            MainButton("Aplicar no perfil ${Protocol.slotName(st.slot)}", vm::apply, Modifier.weight(1.6f))
        }
    }
}

@Composable
private fun NavBar(tab: Tab, tabs: List<Tab>, onSelect: (Tab) -> Unit) = Row(Modifier.fillMaxWidth().background(Ink.raised).navigationBarsPadding().selectableGroup()) {
    for (t in tabs) {
        val on = t == tab
        Column(
            Modifier.weight(1f).selectable(on, role = Role.Tab) { onSelect(t) }.heightIn(min = 60.dp),
            Arrangement.Center, Alignment.CenterHorizontally,
        ) {
            Text(t.label, style = MaterialTheme.typography.labelLarge, color = if (on) Ink.bone else Ink.quiet)
            Spacer(Modifier.height(5.dp))
            Box(Modifier.size(width = 22.dp, height = 3.dp).background(if (on) Ink.bone else Color.Transparent, CircleShape))
        }
    }
}
