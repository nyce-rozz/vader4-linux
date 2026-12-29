package io.github.nycerozz.vader4.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.nycerozz.vader4.R
import vader4.core.Keys
import vader4.core.LedMode
import vader4.core.LedSettings

/** A interface é grafite e osso. Cor só aparece no que tem cor no controle: a luz e os botões A, B, X e Y. */
object Ink {
    val ground = Color(0xFF1D2029)
    val raised = Color(0xFF282C38)
    val line = Color(0xFF3D4353)
    val quiet = Color(0xFFA9AFBF)
    val bone = Color(0xFFECEAE4)
    val alert = Color(0xFFFF9A8F)
}

private val saira = FontFamily(
    Font(R.font.saira_regular, FontWeight.Normal),
    Font(R.font.saira_medium, FontWeight.Medium),
    Font(R.font.saira_semibold, FontWeight.SemiBold),
)

private fun type(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = saira, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

private val typography = Typography(
    headlineMedium = type(30, 36, FontWeight.SemiBold),
    headlineSmall = type(24, 30, FontWeight.SemiBold),
    titleLarge = type(20, 26, FontWeight.SemiBold),
    titleMedium = type(17, 24, FontWeight.Medium),
    bodyLarge = type(17, 25),
    bodyMedium = type(15, 22),
    bodySmall = type(14, 20),
    labelLarge = type(16, 22, FontWeight.SemiBold),
    labelMedium = type(14, 18, FontWeight.Medium),
    labelSmall = type(12, 16, FontWeight.Medium),
)

@Composable
fun VaderTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Ink.bone, onPrimary = Ink.ground, secondary = Ink.bone, onSecondary = Ink.ground,
        background = Ink.ground, onBackground = Ink.bone, surface = Ink.ground, onSurface = Ink.bone,
        surfaceVariant = Ink.raised, onSurfaceVariant = Ink.quiet, surfaceContainerLow = Ink.raised,
        surfaceContainer = Ink.raised, surfaceContainerHigh = Ink.raised, surfaceContainerHighest = Ink.line,
        outline = Ink.line, outlineVariant = Ink.line, error = Ink.alert, onError = Ink.ground,
    ),
    typography = typography,
    content = content,
)

/** Cor do botão no próprio controle; os que não têm cor ficam em osso. */
fun keyColor(key: Int): Color = when (key) {
    Keys.A -> Color(0xFF63C58F)
    Keys.B -> Color(0xFFEC6A66)
    Keys.X -> Color(0xFF669FF0)
    Keys.Y -> Color(0xFFEFC654)
    else -> Color(0xFFC6C9D2)
}

fun keyGlyph(key: Int): String = when (key) {
    Keys.UP -> "▲"
    Keys.DOWN -> "▼"
    Keys.LEFT -> "◀"
    Keys.RIGHT -> "▶"
    Keys.SELECT -> "Sel"
    Keys.START -> "Sta"
    else -> Keys.name(key)
}

/** A luz em V, do canto esquerdo ao direito, no instante [phase] (0 a 1) da animação. */
fun lightColors(led: LedSettings, phase: Float): List<Color> {
    val strength = 0.35f + 0.65f * led.brightness / 100f
    return when (led.mode) {
        LedMode.FIXED -> List(5) { Color(0xFF000000 or led.rgb.toLong()).copy(alpha = strength) }
        LedMode.RAINBOW -> List(5) { Color.hsv((it * 60f + phase * 360f) % 360f, 0.75f, 1f).copy(alpha = strength) }
        LedMode.OFF -> List(5) { Color(0xFF4A5060) }
        LedMode.OTHER -> List(5) { Ink.bone.copy(alpha = 0.5f) }
    }
}
