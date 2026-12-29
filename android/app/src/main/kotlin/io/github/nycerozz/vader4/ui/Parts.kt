package io.github.nycerozz.vader4.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private val soft = RoundedCornerShape(10.dp)

@Composable
fun MainButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    Button(onClick, modifier.heightIn(min = 50.dp), enabled, soft) { Text(text, style = MaterialTheme.typography.labelLarge) }

@Composable
fun SideButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = Ink.bone) =
    OutlinedButton(
        onClick, modifier.heightIn(min = 50.dp), enabled, soft,
        ButtonDefaults.outlinedButtonColors(contentColor = color), border = BorderStroke(1.dp, Ink.line),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }

/** Escolha única entre poucas opções, lado a lado. */
@Composable
fun <T> Choice(options: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit, modifier: Modifier = Modifier, enabled: (T) -> Boolean = { true }) {
    Row(modifier.fillMaxWidth().clip(soft).background(Ink.raised).padding(4.dp).height(IntrinsicSize.Min).selectableGroup(), Arrangement.spacedBy(4.dp)) {
        for ((value, label) in options) {
            val on = value == selected
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(7.dp)).background(if (on) Ink.bone else Color.Transparent)
                    .selectable(on, enabled(value), Role.RadioButton) { onSelect(value) }.heightIn(min = 44.dp).padding(horizontal = 4.dp),
                Alignment.Center,
            ) {
                Text(
                    label, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium,
                    color = if (on) Ink.ground else if (enabled(value)) Ink.bone else Ink.quiet.copy(alpha = 0.5f),
                )
            }
        }
    }
}

/** O botão do controle como peça: redondo para A/B/X/Y, tecla para o resto. */
@Composable
fun KeyCap(key: Int, modifier: Modifier = Modifier) {
    val face = keyColor(key) != keyColor(Int.MAX_VALUE)
    val shape = if (face) CircleShape else RoundedCornerShape(9.dp)
    Box(
        modifier.size(width = if (face) 36.dp else 46.dp, height = 36.dp).background(Ink.ground, shape).border(1.5.dp, keyColor(key).copy(alpha = if (face) 0.9f else 0.45f), shape),
        Alignment.Center,
    ) { Text(keyGlyph(key), style = MaterialTheme.typography.labelMedium, color = keyColor(key), maxLines = 1) }
}

@Composable
fun PanelRow(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) = Row(
    modifier.fillMaxWidth().clip(soft).background(Ink.raised).clickable(role = Role.Button, onClick = onClick).heightIn(min = 58.dp).padding(horizontal = 14.dp, vertical = 10.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically, content,
)

/** Um tempo em ms, de 10 em 10: − e + para ajustar, ou toque no número para digitar. */
@Composable
fun MsStepper(name: String, value: Int, range: IntRange, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    var typed by remember(value) { mutableStateOf(value.toString()) }
    val focus = LocalFocusManager.current
    fun commit() {
        val n = typed.toIntOrNull()
        if (n == null) typed = value.toString() else {
            val fixed = ((n.toLong() + 5) / 10 * 10).coerceIn(range.first.toLong(), range.last.toLong()).toInt()
            typed = fixed.toString()
            if (fixed != value) onChange(fixed)
        }
    }
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        StepButton("−", "Diminuir $name", value > range.first) { onChange((value - 10).coerceAtLeast(range.first)) }
        Row(
            Modifier.clip(soft).background(Ink.ground).border(1.dp, Ink.line, soft).heightIn(min = 46.dp).widthIn(min = 104.dp).padding(horizontal = 12.dp),
            Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
        ) {
            BasicTextField(
                typed, { new -> typed = new.filter(Char::isDigit).take(6) },
                Modifier.width(52.dp).semantics { contentDescription = "$name em milissegundos" }.onFocusChanged { if (!it.isFocused) commit() },
                textStyle = MaterialTheme.typography.titleMedium.copy(color = Ink.bone, textAlign = TextAlign.End),
                singleLine = true, cursorBrush = SolidColor(Ink.bone),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            )
            Text("ms", style = MaterialTheme.typography.bodySmall, color = Ink.quiet)
        }
        StepButton("+", "Aumentar $name", value < range.last) { onChange((value + 10).coerceAtMost(range.last)) }
    }
}

@Composable
private fun StepButton(sign: String, name: String, enabled: Boolean, onClick: () -> Unit) = Box(
    Modifier.size(46.dp).clip(soft).border(1.dp, Ink.line, soft).clickable(enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = name },
    Alignment.Center,
) { Text(sign, style = MaterialTheme.typography.titleLarge, color = if (enabled) Ink.bone else Ink.line) }

/** Frase curta de ajuda. */
@Composable
fun Note(text: String, modifier: Modifier = Modifier, color: Color = Ink.quiet) = Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = color)
