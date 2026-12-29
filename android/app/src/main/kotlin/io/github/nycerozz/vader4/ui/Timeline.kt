package io.github.nycerozz.vader4.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import vader4.core.Keys
import vader4.core.MacroTrack

fun seconds(ms: Int): String = if (ms < 1000) "$ms ms" else "%.2f s".format(java.util.Locale.forLanguageTag("pt-BR"), ms / 1000.0)

/** A macro como um rolo de pianola: uma faixa por botão, uma barra por aperto. */
@Composable
fun Timeline(track: MacroTrack, modifier: Modifier = Modifier) {
    val lanes = track.presses.map { it.key }.distinct()
    val text = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall
    val summary = track.presses.joinToString { "${Keys.name(it.key)} aos ${it.startMs} ms por ${it.durationMs} ms" }
    Canvas(modifier.fillMaxWidth().height((lanes.size * 22).dp).semantics { contentDescription = "Sequência: $summary" }) {
        val left = 34.dp.toPx()
        val lane = 22.dp.toPx()
        val bar = 12.dp.toPx()
        val scale = (size.width - left) / track.durationMs.coerceAtLeast(1)
        lanes.forEachIndexed { row, key ->
            val mid = row * lane + lane / 2
            val name = text.measure(keyGlyph(key), style.copy(color = keyColor(key)))
            drawText(name, topLeft = Offset(0f, mid - name.size.height / 2f))
            drawLine(Ink.line, Offset(left, mid), Offset(size.width, mid), 1.dp.toPx())
            for (p in track.presses) if (p.key == key) {
                val x = left + p.startMs * scale
                val w = (p.durationMs * scale).coerceAtLeast(3.dp.toPx()).coerceAtMost(size.width - x)
                drawRoundRect(keyColor(key), Offset(x, mid - bar / 2), Size(w, bar), CornerRadius(3.dp.toPx()))
            }
        }
    }
}
