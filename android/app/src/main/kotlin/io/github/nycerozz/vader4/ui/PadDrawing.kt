package io.github.nycerozz.vader4.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.material3.MaterialTheme
import vader4.core.Keys
import vader4.core.LedMode
import vader4.core.LedSettings

enum class Face { FRONT, BACK }

fun faceOf(key: Int) = if (key == Keys.C || key == Keys.Z) Face.FRONT else Face.BACK

// O desenho usa uma folha de 1200 × 840. Atrás, a direita e a esquerda se invertem: M1 e M3 ficam na mão direita.
private const val W = 1200f
private const val H = 840f

private class Spot(val key: Int, val face: Face, val x: Float, val y: Float, val w: Float, val h: Float, val angle: Float = 0f)

private val spots = listOf(
    Spot(Keys.C, Face.FRONT, 945f, 420f, 72f, 72f),
    Spot(Keys.Z, Face.FRONT, 1016f, 360f, 72f, 72f),
    Spot(Keys.M1, Face.BACK, 312f, 480f, 84f, 140f, 14f),
    Spot(Keys.M2, Face.BACK, 888f, 480f, 84f, 140f, -14f),
    Spot(Keys.M3, Face.BACK, 476f, 465f, 128f, 92f),
    Spot(Keys.M4, Face.BACK, 724f, 465f, 128f, 92f),
)

/** O controle, visto de frente ou por trás, com a luz na cor do perfil. Tocar em um botão extra chama [onKey]. */
@Composable
fun PadDrawing(face: Face, led: LedSettings, modifier: Modifier = Modifier, highlighted: Int? = null, onKey: ((Int) -> Unit)? = null) {
    val turn by animateFloatAsState(if (face == Face.FRONT) 0f else 180f, tween(420), label = "virar")
    val phase by if (led.mode == LedMode.RAINBOW) {
        rememberInfiniteTransition(label = "luz").animateFloat(
            0f, 1f, infiniteRepeatable(tween(9000 - led.speed * 75, easing = LinearEasing), RepeatMode.Restart), label = "fase",
        )
    } else remember { mutableFloatStateOf(0f) }
    val text = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val shown = if (turn < 90f) Face.FRONT else Face.BACK
    val tap by rememberUpdatedState(onKey)

    Canvas(
        modifier
            .semantics { contentDescription = if (face == Face.FRONT) "Desenho do controle, frente" else "Desenho do controle, parte de trás" }
            .pointerInput(shown) {
                detectTapGestures { at ->
                    val k = minOf(size.width / W, size.height / H)
                    val p = Offset((at.x - (size.width - W * k) / 2) / k, (at.y - (size.height - H * k) / 2) / k)
                    spots.filter { it.face == shown }
                        .minByOrNull { (Offset(it.x, it.y) - p).getDistance() }
                        ?.takeIf { (Offset(it.x, it.y) - p).getDistance() < 95f }
                        ?.let { tap?.invoke(it.key) }
                }
            }
            .graphicsLayer {
                rotationY = if (turn < 90f) turn else turn - 180f
                cameraDistance = 14f * density
            },
    ) {
        val lights = lightColors(led, phase)
        val k = minOf(size.width / W, size.height / H)
        withTransform({
            translate((size.width - W * k) / 2, (size.height - H * k) / 2)
            scale(k, k, Offset.Zero)
        }) {
            halo(lights, led.mode != LedMode.OFF)
            shell()
            if (shown == Face.FRONT) front(lights, led.mode != LedMode.OFF, text, style) else back(text, style)
            for (s in spots) if (s.face == shown) spot(s, s.key == highlighted, text, style)
        }
    }
}

private fun DrawScope.halo(lights: List<Color>, on: Boolean) {
    if (!on) return
    lights.forEachIndexed { i, c ->
        val at = Offset(280f + i * 160f, 150f)
        drawCircle(Brush.radialGradient(listOf(c.copy(alpha = c.alpha * 0.22f), Color.Transparent), at, 430f), 430f, at)
    }
}

private val body = Path().apply {
    moveTo(380f, 33f)
    cubicTo(300f, 36f, 208f, 72f, 188f, 112f)
    cubicTo(110f, 280f, 27f, 480f, 27f, 670f)
    cubicTo(27f, 760f, 90f, 812f, 152f, 812f)
    cubicTo(195f, 806f, 265f, 598f, 355f, 598f)
    lineTo(845f, 598f)
    cubicTo(935f, 598f, 1005f, 806f, 1048f, 812f)
    cubicTo(1110f, 812f, 1173f, 760f, 1173f, 670f)
    cubicTo(1173f, 480f, 1090f, 280f, 1012f, 112f)
    cubicTo(992f, 72f, 900f, 36f, 820f, 33f)
    close()
}
private val edge = Color(0xFF697086)
private val part = Color(0xFF252933)
private val hollow = Color(0xFF181B23)

private fun DrawScope.shell() {
    // Gatilhos aparecendo por trás do corpo.
    for (x in listOf(230f, 790f)) drawRoundRect(Color(0xFF343947), Offset(x, 14f), Size(180f, 90f), CornerRadius(44f))
    drawPath(body, Brush.verticalGradient(listOf(Color(0xFF454B5B), Color(0xFF2B2F3B)), 30f, 812f))
    drawPath(body, edge, style = Stroke(4f))
}

private fun DrawScope.front(lights: List<Color>, on: Boolean, text: TextMeasurer, style: TextStyle) {
    val visor = Path().apply { moveTo(390f, 40f); lineTo(600f, 216f); lineTo(810f, 40f); close() }
    drawPath(visor, hollow)
    // A luz em V tem cinco partes; a do meio fica no vértice.
    val v = listOf(Offset(392f, 46f), Offset(476f, 116f), Offset(560f, 186f), Offset(600f, 214f), Offset(640f, 186f), Offset(724f, 116f), Offset(808f, 46f))
    val segments = listOf(listOf(v[0], v[1]), listOf(v[1], v[2]), listOf(v[2], v[3], v[4]), listOf(v[4], v[5]), listOf(v[5], v[6]))
    for ((width, alpha) in if (on) listOf(52f to 0.16f, 30f to 0.3f, 13f to 1f) else listOf(13f to 1f)) {
        segments.forEachIndexed { i, points ->
            val path = Path().apply { moveTo(points[0].x, points[0].y); points.drop(1).forEach { lineTo(it.x, it.y) } }
            drawPath(path, lights[i].copy(alpha = lights[i].alpha * alpha), style = Stroke(width, cap = if (alpha == 1f) StrokeCap.Round else StrokeCap.Butt))
        }
    }
    stick(302f, 235f)
    stick(742f, 418f)
    drawCircle(hollow, 104f, Offset(448f, 418f))
    for (vertical in listOf(true, false)) {
        val s = if (vertical) Size(74f, 188f) else Size(188f, 74f)
        drawRoundRect(Color(0xFF3B4150), Offset(448f - s.width / 2, 418f - s.height / 2), s, CornerRadius(14f))
    }
    for ((x, angle) in listOf(457f to 40f, 743f to -40f)) {
        rotate(angle, Offset(x, 155f)) { drawRoundRect(part, Offset(x - 40f, 138f), Size(80f, 34f), CornerRadius(17f)) }
    }
    for (x in listOf(520f, 600f + 14f)) drawRoundRect(part, Offset(x, 526f), Size(66f, 28f), CornerRadius(12f))
    for ((key, at) in listOf(Keys.Y to Offset(897f, 151f), Keys.X to Offset(818f, 229f), Keys.B to Offset(976f, 229f), Keys.A to Offset(897f, 307f))) {
        drawCircle(part, 38f, at)
        label(Keys.name(key), at, 40f, keyColor(key), text, style)
    }
}

private fun DrawScope.back(text: TextMeasurer, style: TextStyle) {
    val panel = Path().apply {
        moveTo(248f, 200f); lineTo(282f, 440f); cubicTo(292f, 520f, 310f, 546f, 340f, 546f)
        lineTo(860f, 546f); cubicTo(890f, 546f, 908f, 520f, 918f, 440f); lineTo(952f, 200f)
        cubicTo(860f, 60f, 340f, 60f, 248f, 200f); close()
    }
    drawPath(panel, Color(0xFF343947))
    drawPath(panel, Color(0xFF232732), style = Stroke(4f))
    for ((x, name) in listOf(275f to "RT", 925f to "LT")) {
        drawRoundRect(part, Offset(x - 72f, 48f), Size(144f, 128f), CornerRadius(52f))
        label(name, Offset(x, 114f), 34f, Ink.quiet, text, style)
    }
    drawRoundRect(hollow, Offset(508f, 40f), Size(184f, 70f), CornerRadius(20f))
    drawRoundRect(Ink.quiet, Offset(566f, 62f), Size(68f, 26f), CornerRadius(13f), style = Stroke(4f))
}

private fun DrawScope.stick(x: Float, y: Float) {
    val c = Offset(x, y)
    drawCircle(hollow, 112f, c)
    drawCircle(Color(0xFF8A91A5), 100f, c, style = Stroke(7f))
    drawCircle(Color(0xFF3B4150), 62f, c)
}

private fun DrawScope.spot(s: Spot, on: Boolean, text: TextMeasurer, style: TextStyle) {
    val at = Offset(s.x, s.y)
    val fill = if (on) Ink.bone else lerp(part, Ink.line, 0.55f)
    rotate(s.angle, at) {
        val corner = CornerRadius(if (s.w == s.h) s.w / 2 else 26f)
        val origin = Offset(s.x - s.w / 2, s.y - s.h / 2)
        drawRoundRect(fill, origin, Size(s.w, s.h), corner)
        drawRoundRect(if (on) Ink.bone else Ink.quiet, origin, Size(s.w, s.h), corner, style = Stroke(4f))
    }
    label(Keys.name(s.key), at, 38f, if (on) Ink.ground else Ink.bone, text, style)
}

/** Texto em unidades do desenho, que independe do tamanho de fonte do sistema. */
private fun DrawScope.label(value: String, at: Offset, height: Float, color: Color, text: TextMeasurer, style: TextStyle) {
    val laid = text.measure(value, style.copy(color = color, fontSize = height.toSp(), lineHeight = height.toSp(), fontWeight = FontWeight.SemiBold))
    drawText(laid, topLeft = Offset(at.x - laid.size.width / 2f, at.y - laid.size.height / 2f))
}
