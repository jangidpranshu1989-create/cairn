package app.kairo.ui.mascot

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.kairo.ui.theme.K
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class MascotState { Idle, Listening, Thinking, Working, NeedsYou, Happy, Sleeping }

private val Plum = Color(0xFF5B3F7A)
private val Cheek = Color(0xFFF4A99A)
private val Amber = Color(0xFFFFB866)

/**
 * Kairo, the cozy blob-ghost: cream body, rosy cheeks, round plum glasses, a small amber glow underneath.
 * Drawn natively with Compose Canvas instead of Lottie/Rive, so no animation SDK is added (Section 14) and every
 * state is crisp at 40dp (header) and 120dp (empty states). Reduce-motion keeps the pose and drops the movement.
 */
@Composable
fun Mascot(state: MascotState, size: Dp = 40.dp, modifier: Modifier = Modifier, label: String = "Kairo") {
    val reduce = K.prefs.reduceMotion
    val inf = rememberInfiniteTransition(label = "mascot")
    val t by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(if (state == MascotState.Sleeping) 4200 else 2800, easing = LinearEasing), RepeatMode.Restart), label = "t")
    // One-shot pulses for needsYou (amber ring) and happy (bounce), restarted when the state changes.
    val once = remember(state) { Animatable(0f) }
    LaunchedEffect(state) { if (!reduce && (state == MascotState.NeedsYou || state == MascotState.Happy)) once.animateTo(1f, tween(900)) }
    val phase = if (reduce) 0f else t
    val body = K.c.mascot; val dark = K.c.dark
    Canvas(modifier.size(size).semantics { contentDescription = "$label: ${state.name}" }) { drawGhost(state, phase, once.value, body, reduce, dark) }
}

private fun DrawScope.drawGhost(state: MascotState, t: Float, once: Float, body: Color, reduce: Boolean, dark: Boolean) {
    val w = size.width; val h = size.height
    val wave = sin(t * 2 * PI).toFloat()
    val bob = when (state) {
        MascotState.Sleeping -> wave * h * 0.01f
        MascotState.Happy -> -sin(once * PI).toFloat() * h * 0.08f + wave * h * 0.015f
        else -> wave * h * 0.03f
    }
    val lean = if (state == MascotState.Listening) 6f else 0f

    // Amber glow underneath.
    drawOval(Brush.radialGradient(listOf(Amber.copy(alpha = 0.55f), Amber.copy(alpha = 0f)), center = Offset(w / 2, h * 0.92f), radius = w * 0.42f),
        topLeft = Offset(w * 0.12f, h * 0.84f), size = Size(w * 0.76f, h * 0.16f))

    // needsYou: one amber ring pulse.
    if (state == MascotState.NeedsYou && once in 0.01f..0.99f) drawCircle(Amber.copy(alpha = 1f - once), radius = w * (0.36f + once * 0.16f), center = Offset(w / 2, h * 0.48f), style = Stroke(w * 0.03f))

    translate(top = bob) {
        rotate(lean, pivot = Offset(w / 2, h * 0.8f)) {
            // Body: a soft dome with a wavy hem.
            val p = Path().apply {
                val l = w * 0.2f; val r = w * 0.8f; val top = h * 0.14f; val hem = h * 0.8f
                moveTo(l, hem)
                lineTo(l, h * 0.46f)
                cubicTo(l, top, r, top, r, h * 0.46f)
                lineTo(r, hem)
                val n = 3; val seg = (r - l) / n
                val sway = if (reduce) 0f else wave * h * 0.02f
                for (i in 0 until n) {
                    val x0 = r - seg * i; val x1 = x0 - seg
                    quadraticBezierTo((x0 + x1) / 2, hem + h * 0.07f + if (i % 2 == 0) sway else -sway, x1, hem)
                }
                close()
            }
            // Soft depth: lit from the top left, a warm shade at the bottom right, and a small highlight.
            drawPath(p, body)
            drawPath(p, Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0f)), center = Offset(w * 0.36f, h * 0.3f), radius = w * 0.36f))
            drawPath(p, Brush.radialGradient(listOf(Color(0x00C98A55), Color(0x40C98A55)), center = Offset(w * 0.4f, h * 0.4f), radius = w * 0.55f))
            drawOval(Color.White.copy(alpha = 0.7f), topLeft = Offset(w * 0.3f, h * 0.22f), size = Size(w * 0.1f, h * 0.06f))
            drawPath(p, if (dark) Color(0x1A7A4A1E) else Color(0x667A4A1E), style = Stroke(w * if (dark) 0.015f else 0.022f)) // light theme: visible edge on cream

            // Cheeks.
            drawCircle(Cheek.copy(alpha = 0.55f), radius = w * 0.05f, center = Offset(w * 0.33f, h * 0.55f))
            drawCircle(Cheek.copy(alpha = 0.55f), radius = w * 0.05f, center = Offset(w * 0.67f, h * 0.55f))

            // Listening: side glows ("ears").
            if (state == MascotState.Listening) {
                val a = 0.35f + 0.25f * ((wave + 1) / 2)
                drawCircle(Amber.copy(alpha = a), radius = w * 0.06f, center = Offset(w * 0.17f, h * 0.42f))
                drawCircle(Amber.copy(alpha = a), radius = w * 0.06f, center = Offset(w * 0.83f, h * 0.42f))
            }

            // Eyes behind round plum glasses.
            val ey = h * 0.44f; val ex1 = w * 0.39f; val ex2 = w * 0.61f; val gr = w * 0.085f
            val blink = state != MascotState.Sleeping && state != MascotState.Thinking && !reduce && t in 0.46f..0.5f
            val closed = state == MascotState.Sleeping || blink
            for (ex in listOf(ex1, ex2)) {
                if (closed) drawArc(Plum, 20f, 140f, false, topLeft = Offset(ex - gr * 0.5f, ey - gr * 0.5f), size = Size(gr, gr * 0.8f), style = Stroke(w * 0.022f, cap = StrokeCap.Round))
                else drawCircle(Plum, radius = w * 0.03f, center = Offset(ex, ey))
                drawCircle(Plum, radius = gr, center = Offset(ex, ey), style = Stroke(w * 0.02f))
            }
            drawLine(Plum, Offset(ex1 + gr, ey), Offset(ex2 - gr, ey), strokeWidth = w * 0.02f)
            // Thinking: glasses glint.
            if (state == MascotState.Thinking) {
                val g = ((t * 2) % 1f)
                drawLine(Color.White.copy(alpha = 0.9f * (1 - g)), Offset(ex1 - gr * 0.5f, ey - gr * 0.2f), Offset(ex1 - gr * 0.1f, ey - gr * 0.6f), strokeWidth = w * 0.02f, cap = StrokeCap.Round)
            }
            // Mouth.
            val mouthW = if (state == MascotState.Happy) w * 0.12f else w * 0.07f
            if (state == MascotState.Sleeping) drawCircle(Plum.copy(alpha = 0.7f), radius = w * 0.018f, center = Offset(w / 2, h * 0.6f))
            else drawArc(Plum, 10f, 160f, false, topLeft = Offset(w / 2 - mouthW / 2, h * 0.55f), size = Size(mouthW, mouthW * 0.7f), style = Stroke(w * 0.02f, cap = StrokeCap.Round))

            // needsYou: a little waving arm.
            if (state == MascotState.NeedsYou) rotate(wave * 18f, pivot = Offset(w * 0.8f, h * 0.55f)) {
                drawLine(body, Offset(w * 0.8f, h * 0.56f), Offset(w * 0.93f, h * 0.38f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
            }
            // Working: a tiny lantern with a flickering flame.
            if (state == MascotState.Working) {
                val lx = w * 0.86f; val ly = h * 0.62f
                drawLine(Plum, Offset(w * 0.78f, h * 0.56f), Offset(lx, ly - w * 0.06f), strokeWidth = w * 0.015f)
                drawRoundRect(Plum, topLeft = Offset(lx - w * 0.05f, ly - w * 0.05f), size = Size(w * 0.1f, w * 0.12f), style = Stroke(w * 0.015f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.02f))
                drawCircle(Amber.copy(alpha = 0.7f + 0.3f * ((wave + 1) / 2)), radius = w * 0.03f, center = Offset(lx, ly + w * 0.01f))
            }
        }
    }

    // Thinking: three soft dots orbit.
    if (state == MascotState.Thinking) for (i in 0 until 3) {
        val a = (t + i / 3f) * 2 * PI
        drawCircle(Plum.copy(alpha = 0.55f), radius = w * 0.03f, center = Offset(w / 2 + cos(a).toFloat() * w * 0.42f, h * 0.45f + sin(a).toFloat() * h * 0.12f))
    }
    // Happy: sparkle.
    if (state == MascotState.Happy) {
        val s = w * 0.05f * (0.6f + 0.4f * ((wave + 1) / 2)); val c = Offset(w * 0.84f, h * 0.18f)
        drawLine(Amber, Offset(c.x - s, c.y), Offset(c.x + s, c.y), strokeWidth = w * 0.02f, cap = StrokeCap.Round)
        drawLine(Amber, Offset(c.x, c.y - s), Offset(c.x, c.y + s), strokeWidth = w * 0.02f, cap = StrokeCap.Round)
    }
    // Sleeping: a small "z".
    if (state == MascotState.Sleeping) {
        val zx = w * 0.78f; val zy = h * 0.16f - t * h * 0.05f; val z = w * 0.07f
        val zp = Path().apply { moveTo(zx, zy); lineTo(zx + z, zy); lineTo(zx, zy + z); lineTo(zx + z, zy + z) }
        drawPath(zp, Plum.copy(alpha = 0.6f * (1 - t * 0.5f)), style = Stroke(w * 0.018f, cap = StrokeCap.Round))
    }
}
