package io.github.nycerozz.vader4.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nycerozz.vader4.PadViewModel
import io.github.nycerozz.vader4.UiState
import vader4.core.Backup
import vader4.core.Keys
import vader4.core.LedMode
import vader4.core.LedSettings
import vader4.core.MacroTrack
import vader4.core.Mapping
import vader4.core.PadConfig
import vader4.core.PlayMode
import vader4.core.Protocol
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

// ---------- Botões ----------

private fun PadConfig.describe(key: Int): String = when (val m = mapping(key)) {
    Mapping.Default -> "Padrão"
    Mapping.Macro -> "Macro"
    is Mapping.Button -> if (m.key in Keys.outputs) "Aperta ${Keys.name(m.key)}" else "Desativado"
    is Mapping.Other -> "Função feita em outro app"
}

private fun place(key: Int) = when (key) {
    Keys.C, Keys.Z -> "Na frente, abaixo do A"
    Keys.M1 -> "Atrás, mão direita, por fora"
    Keys.M2 -> "Atrás, mão esquerda, por fora"
    Keys.M3 -> "Atrás, mão direita, por dentro"
    else -> "Atrás, mão esquerda, por dentro"
}

@Composable
fun ButtonsPanel(st: UiState, onOpen: (Int) -> Unit) {
    for (key in listOf(Keys.M1, Keys.M2, Keys.M3, Keys.M4, Keys.C, Keys.Z)) {
        PanelRow({ onOpen(key) }) {
            KeyCap(key)
            Column(Modifier.weight(1f)) {
                Text(st.profile.config.describe(key), style = MaterialTheme.typography.titleMedium)
                Text(place(key), style = MaterialTheme.typography.bodySmall, color = Ink.quiet)
            }
            (st.profile.config.mapping(key) as? Mapping.Button)?.takeIf { it.key in Keys.outputs }?.let { KeyCap(it.key) }
        }
    }
    Note("No padrão, M1 a M4 não aparecem para os jogos. Escolha um botão ou uma macro para cada um.")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MappingSheet(st: UiState, key: Int, vm: PadViewModel, close: () -> Unit) {
    val config = st.profile.config
    val mapping = config.mapping(key)
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true), containerColor = Ink.raised, contentColor = Ink.bone) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding(), Arrangement.spacedBy(14.dp)) {
            Text("O que ${Keys.name(key)} faz", style = MaterialTheme.typography.titleLarge)
            KeyGrid((mapping as? Mapping.Button)?.key) { vm.remap(key, it); close() }
            if (mapping == Mapping.Macro) Note("${Keys.name(key)} tem uma macro. Escolher outra função apaga a macro deste perfil.")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SideButton("Voltar ao padrão", { vm.remap(key, null); close() }, Modifier.weight(1f), mapping != Mapping.Default)
                MainButton(if (mapping == Mapping.Macro) "Editar macro" else "Criar macro", { close(); vm.newMacro(key) }, Modifier.weight(1f), config.supportsMacros)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KeyGrid(selected: Int?, onPick: (Int) -> Unit) = FlowRow(
    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 4,
) {
    for (key in Keys.outputs) {
        val on = key == selected
        Box(
            Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (on) Ink.bone else Ink.ground)
                .clickable(role = Role.Button) { onPick(key) }.heightIn(min = 52.dp).padding(horizontal = 4.dp),
            Alignment.Center,
        ) { Text(Keys.name(key), style = MaterialTheme.typography.labelLarge, color = if (on) Ink.ground else keyColor(key), maxLines = 1) }
    }
}

// ---------- Macros ----------

fun modeName(m: PlayMode?) = when (m) {
    PlayMode.ONCE -> "Toca uma vez"
    PlayMode.WHILE_HELD -> "Repete enquanto segura"
    PlayMode.TOGGLE -> "Liga e desliga com um toque"
    null -> "Modo feito em outro app"
}

@Composable
fun MacrosPanel(st: UiState, vm: PadViewModel) {
    val config = st.profile.config
    if (!config.supportsMacros) {
        Note("Este controle guarda as macros em um formato que o app ainda não conhece. Para não estragar nada, a edição de macros fica desligada aqui.")
        return
    }
    for (m in config.macros) {
        val track = MacroTrack.from(m.steps)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Ink.raised).clickable(role = Role.Button) { vm.editMacro(m) }.padding(14.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                KeyCap(m.trigger)
                Column(Modifier.weight(1f)) {
                    Text(modeName(m.mode), style = MaterialTheme.typography.titleMedium)
                    Text("Dura ${seconds(track.durationMs)}" + if (track.others.isNotEmpty()) ", com analógico" else "", style = MaterialTheme.typography.bodySmall, color = Ink.quiet)
                }
            }
            if (track.presses.isNotEmpty()) Timeline(track)
        }
    }
    val room = config.macros.size < PadConfig.MAX_MACROS && config.freeSteps() >= 2
    if (config.macros.isEmpty()) {
        Text("Uma sequência inteira em um botão", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 6.dp))
        Note("Grave a sequência apertando o próprio controle, ou monte botão por botão. " + if (st.wireless) "Ela funciona durante o jogo, mesmo com o app fechado." else "A macro fica na memória do controle e funciona sem o app.")
    }
    MainButton("Nova macro", { vm.newMacro() }, Modifier.fillMaxWidth(), room)
    if (config.macros.isNotEmpty()) {
        Note(
            if (room) "${config.macros.size} de ${PadConfig.MAX_MACROS} macros neste perfil. Ainda cabem ${config.freeSteps() / 2} toques de botão."
            else "A memória de macros deste perfil está cheia. Apague uma macro para criar outra.",
        )
    }
}

// ---------- LEDs ----------

private val swatches = listOf(
    0xFF0000 to "Vermelho", 0xFF6A00 to "Laranja", 0xFFD000 to "Amarelo", 0x00E05A to "Verde",
    0x00D8FF to "Ciano", 0x2F7BFF to "Azul", 0x9A3BFF to "Roxo", 0xFFFFFF to "Branco",
)

@Composable
fun LedsPanel(st: UiState, onChange: (LedSettings) -> Unit) {
    val led = st.led
    if (led.mode == LedMode.OTHER) Note("Este perfil usa um efeito feito em outro app. Escolher um modo aqui substitui esse efeito.")
    Choice(listOf(LedMode.FIXED to "Cor fixa", LedMode.RAINBOW to "Arco-íris", LedMode.OFF to "Desligado"), led.mode, { onChange(led.copy(mode = it)) })

    if (led.mode == LedMode.FIXED) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
            for ((rgb, name) in swatches) {
                val on = padColor(led.rgb) == padColor(rgb)
                Box(
                    Modifier.weight(1f).aspectRatio(1f).clip(CircleShape).selectable(on, role = Role.RadioButton) { onChange(led.copy(rgb = rgb)) }
                        .semantics { contentDescription = name }.border(2.dp, if (on) Ink.bone else Color.Transparent, CircleShape).padding(5.dp)
                        .background(Color(0xFF000000 or rgb.toLong()), CircleShape),
                )
            }
        }
        // Matiz e saturação ficam aqui: voltar da cor para elas perderia a matiz no branco.
        var hs by remember(st.slot) { mutableStateOf(hueSat(led.rgb)) }
        if (rgbOf(hs) != led.rgb) hs = hueSat(led.rgb).let { if (it.second == 0f) hs.first to 0f else it }
        fun set(h: Float, s: Float) { hs = h to s; onChange(led.copy(rgb = rgbOf(hs))) }
        LabeledSlider("Cor", hs.first, 0f..359f, null, Brush.horizontalGradient(List(7) { Color.hsv(it * 60f % 360f, 1f, 1f) })) { set(it, if (hs.second == 0f) 1f else hs.second) }
        LabeledSlider("Intensidade da cor", hs.second * 100, 0f..100f, "${(hs.second * 100).roundToInt()}%", Brush.horizontalGradient(listOf(Color.White, Color.hsv(hs.first, 1f, 1f)))) { set(hs.first, it / 100) }
    }
    if (led.mode == LedMode.RAINBOW) LabeledSlider("Velocidade", led.speed.toFloat(), 0f..100f, "${led.speed}%") { onChange(led.copy(speed = it.roundToInt())) }
    if (led.mode == LedMode.FIXED || led.mode == LedMode.RAINBOW) LabeledSlider("Brilho", led.brightness.toFloat(), 0f..100f, "${led.brightness}%") { onChange(led.copy(brightness = it.roundToInt())) }
}

/** O controle guarda cada canal de 0 a 100, então cores muito próximas são a mesma. */
private fun padColor(rgb: Int) = listOf(16, 8, 0).map { ((rgb shr it and 0xFF) * 100 / 255.0).roundToInt() }

private fun hueSat(rgb: Int): Pair<Float, Float> {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(rgb or (0xFF shl 24), hsv)
    return hsv[0] to hsv[1]
}

private fun rgbOf(hs: Pair<Float, Float>) = Color.hsv(hs.first.coerceIn(0f, 359.9f), hs.second.coerceIn(0f, 1f), 1f).toArgb() and 0xFFFFFF

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LabeledSlider(name: String, value: Float, range: ClosedFloatingPointRange<Float>, shown: String?, track: Brush? = null, onChange: (Float) -> Unit) = Column {
    Row {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        if (shown != null) Text(shown, style = MaterialTheme.typography.titleMedium, color = Ink.quiet)
    }
    val colors = SliderDefaults.colors(thumbColor = Ink.bone, activeTrackColor = Ink.bone, inactiveTrackColor = Ink.line)
    Slider(
        value, onChange, Modifier.semantics { contentDescription = name }, valueRange = range, colors = colors,
        thumb = { Box(Modifier.size(26.dp).background(Ink.bone, CircleShape).border(5.dp, Ink.ground, CircleShape).border(1.dp, Ink.quiet, CircleShape)) },
        track = { state ->
            val fraction = ((state.value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).then(if (track != null) Modifier.background(track) else Modifier.background(Ink.line))) {
                if (track == null) Box(Modifier.fillMaxWidth(fraction).height(10.dp).background(Ink.bone))
            }
        },
    )
}

// ---------- Mais ----------

@Composable
fun MorePanel(st: UiState, vm: PadViewModel) {
    var asking by remember { mutableStateOf<Backup?>(null) }
    var leaving by remember { mutableStateOf(false) }

    if (st.wireless) {
        WirelessMore(vm)
        return
    }

    Text("Controle", style = MaterialTheme.typography.titleLarge)
    Note(if (st.demo) "Controle de demonstração. Nada aqui muda um controle de verdade." else "Vader 4 Pro, firmware ${st.info?.firmware}, por cabo USB.")
    SideButton(if (st.demo) "Sair da demonstração" else "Soltar o controle", {
        if ((0 until Protocol.SLOTS).any(st::dirty)) leaving = true else vm.disconnect()
    }, Modifier.fillMaxWidth())
    if (!st.demo) Note("Para voltar a jogar neste celular, solte o controle e reconecte o cabo.")

    Spacer(Modifier.height(10.dp))
    Text("Backups", style = MaterialTheme.typography.titleLarge)
    Note("O app guarda o perfil antes de cada gravação. Os originais são de quando você conectou o controle pela primeira vez.")
    MainButton("Salvar backup agora", vm::backupNow, Modifier.fillMaxWidth(), st.busy == null)
    for (b in st.backups) PanelRow({ asking = b }) {
        KeyCap("ABXY"[b.slot].let { mapOf('A' to Keys.A, 'B' to Keys.B, 'X' to Keys.X, 'Y' to Keys.Y).getValue(it) })
        Column(Modifier.weight(1f)) {
            Text(if (b.original) "Original do perfil ${Protocol.slotName(b.slot)}" else "Perfil ${Protocol.slotName(b.slot)}", style = MaterialTheme.typography.titleMedium)
            Text(whenText(b), style = MaterialTheme.typography.bodySmall, color = Ink.quiet)
        }
    }

    About()

    asking?.let { b ->
        AlertDialog(
            { asking = null }, containerColor = Ink.raised,
            title = { Text("Restaurar o perfil ${Protocol.slotName(b.slot)}?", style = MaterialTheme.typography.titleLarge) },
            text = { Note("Botões, macros e LEDs deste perfil voltam a ser os de ${whenText(b)}. O que está no controle agora vira um novo backup.") },
            confirmButton = { TextButton({ asking = null; vm.restore(b) }) { Text("Restaurar") } },
            dismissButton = { TextButton({ asking = null }) { Text("Cancelar") } },
        )
    }
    if (leaving) AlertDialog(
        { leaving = false }, containerColor = Ink.raised,
        title = { Text("Sair sem gravar?", style = MaterialTheme.typography.titleLarge) },
        text = { Note("Há mudanças que ainda não foram para o controle. Toque em Aplicar em cada perfil marcado com um ponto para gravá-las.") },
        confirmButton = { TextButton({ leaving = false; vm.discardAll(); vm.disconnect() }) { Text("Sair sem gravar") } },
        dismissButton = { TextButton({ leaving = false }) { Text("Voltar") } },
    )
}

@Composable
private fun WirelessMore(vm: PadViewModel) {
    Text("Bluetooth", style = MaterialTheme.typography.titleLarge)
    Note("As macros continuam funcionando com o app fechado. Elas param quando você desliga aqui ou quando o celular reinicia. Depois de reiniciar, inicie o Shizuku e abra este app.")
    SideButton("Desligar macros", vm::disconnect, Modifier.fillMaxWidth())

    Spacer(Modifier.height(10.dp))
    Text("Se o jogo não responder", style = MaterialTheme.typography.titleLarge)
    Note("O jogo recebe os botões por um controle chamado Microsoft X-Box 360 pad. Se ele deixar escolher, use esse. Feche e abra o jogo se ele já estava aberto quando você ligou as macros.")

    Spacer(Modifier.height(10.dp))
    Text("LEDs e perfis do controle", style = MaterialTheme.typography.titleLarge)
    Note("Os perfis daqui ficam no celular e não mudam os do controle. Para mudar os LEDs ou gravar macros no próprio controle, desligue e conecte pelo cabo.")
    About()
}

@Composable
private fun About() {
    Spacer(Modifier.height(10.dp))
    Text("Sobre", style = MaterialTheme.typography.titleLarge)
    Note("Projeto não oficial, sem ligação com a Flydigi. Código aberto sob a GPL-3.0 em github.com/nyce-rozz/vader4-linux. Protocolo baseado no flydigictl, de pipe01, e no vader-studio. O modo Bluetooth usa o Shizuku. Fonte Saira, sob a licença OFL.")
}

private fun whenText(b: Backup) = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, java.util.Locale.forLanguageTag("pt-BR")).format(Date(b.timeMs))
