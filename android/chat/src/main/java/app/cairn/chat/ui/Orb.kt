package app.cairn.chat.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class OrbMode { Idle, Listening, Thinking, Speaking, Muted }

/** Colour moods: aqua when listening, violet swirl while thinking, warm coral when Cairn speaks, the full aurora at rest. */
private fun moodColors(m: OrbMode): List<Color> = when (m) {
    OrbMode.Listening -> listOf(Color(0xFF0B1E3F), Color(0xFF2F7BFF), Color(0xFF39D5FF), Color(0xFF8C7CFF), Color(0xFFB8F1FF))
    OrbMode.Thinking -> listOf(Color(0xFF1A0F33), Color(0xFF7A4DFF), Color(0xFFD06BFF), Color(0xFF3F7BFF), Color(0xFFFFC7F2))
    OrbMode.Speaking -> listOf(Color(0xFF2B1236), Color(0xFFFF8A6B), Color(0xFFFFC08A), Color(0xFF9B7BFF), Color(0xFFFFF0E6))
    OrbMode.Muted -> listOf(Color(0xFF17171A), Color(0xFF4A4A52), Color(0xFF6E6E78), Color(0xFF3A3A42), Color(0xFFBDBDC6))
    OrbMode.Idle -> listOf(Color(0xFF1C1745), Color(0xFF8B7BFF), Color(0xFF45D4E8), Color(0xFFFF9E7D), Color(0xFFF1EDFF))
}

/**
 * A living 3D orb: a shaded sphere with glowing colour clouds moving inside it, a specular highlight and an outer halo.
 * [level] (0..1) is the live voice loudness: the orb swells, the clouds speed up and the halo brightens.
 */
@Composable
fun Orb(modifier: Modifier = Modifier, level: Float = 0f, mode: OrbMode = OrbMode.Idle, halo: Boolean = true) {
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { time = (it - start) / 1_000_000_000f }
    }
    // Speaking has no mic level, so give it a natural talking pulse.
    val target = when (mode) {
        OrbMode.Speaking -> (0.35f + 0.35f * abs(sin(time * 6.3f)) * (0.6f + 0.4f * sin(time * 2.1f))).coerceIn(0f, 1f)
        OrbMode.Thinking -> 0.18f + 0.08f * sin(time * 3f)
        OrbMode.Muted -> 0f
        else -> level.coerceIn(0f, 1f)
    }
    val lvl by animateFloatAsState(target, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow), label = "lvl")
    val cs = moodColors(mode)
    val c0 by animateColorAsState(cs[0], tween(700), label = "c0")
    val c1 by animateColorAsState(cs[1], tween(700), label = "c1")
    val c2 by animateColorAsState(cs[2], tween(700), label = "c2")
    val c3 by animateColorAsState(cs[3], tween(700), label = "c3")
    val c4 by animateColorAsState(cs[4], tween(700), label = "c4")
    val speed = if (mode == OrbMode.Thinking) 1.9f else 1f + lvl * 1.2f

    Canvas(modifier) {
        val base = size.minDimension / 2f * (if (halo) 0.72f else 0.96f)
        val breathe = 1f + 0.018f * sin(time * 1.4f)
        val r = base * breathe * (1f + 0.10f * lvl)
        val c = center
        val t = time * speed

        if (halo) {
            // Soft halo and, while there is sound, ripples spreading outwards.
            drawCircle(Brush.radialGradient(listOf(c1.copy(alpha = 0.30f + 0.35f * lvl), c3.copy(alpha = 0.10f), Color.Transparent), c, r * 1.75f), r * 1.75f, c)
            if (mode == OrbMode.Speaking || mode == OrbMode.Listening) for (k in 0 until 2) {
                val p = ((time * 0.55f + k * 0.5f) % 1f)
                drawCircle(c2.copy(alpha = (1f - p) * 0.18f * (0.4f + lvl)), r * (1.02f + p * 0.55f), c, style = Stroke(width = 1.5f + 2f * (1f - p)))
            }
        }

        val sphere = Path().apply { addOval(Rect(c, r)) }
        clipPath(sphere) {
            // Body: lit from the top-left.
            drawCircle(Brush.radialGradient(listOf(c1, c0), c + Offset(-r * 0.35f, -r * 0.4f), r * 1.7f), r, c)
            // Moving colour clouds inside the glass.
            val clouds = listOf(c2, c3, c4, c1)
            clouds.forEachIndexed { i, col ->
                val a = t * (0.42f + i * 0.17f) + i * 1.9f
                val wob = 0.38f + 0.12f * sin(t * 0.7f + i)
                val p = c + Offset(cos(a) * r * wob, sin(a * 1.27f + i) * r * (wob * 0.9f))
                val cr = r * (0.62f + 0.18f * sin(t * 0.9f + i * 2f) + 0.22f * lvl)
                drawCircle(Brush.radialGradient(listOf(col.copy(alpha = if (i == 2) 0.55f else 0.8f), col.copy(alpha = 0f)), p, cr), cr, p, blendMode = BlendMode.Screen)
            }
            // Shade the far side for depth.
            drawCircle(Brush.radialGradient(listOf(Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.42f)), c + Offset(-r * 0.22f, -r * 0.28f), r * 1.32f), r, c)
            // Bounce light along the bottom rim.
            drawCircle(Brush.radialGradient(listOf(c2.copy(alpha = 0.35f), Color.Transparent), c + Offset(r * 0.25f, r * 1.05f), r * 0.75f), r, c, blendMode = BlendMode.Screen)
            // Specular highlight.
            val hl = Offset(c.x - r * 0.38f, c.y - r * 0.46f)
            drawOval(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.75f), Color.White.copy(alpha = 0f)), hl, r * 0.36f),
                topLeft = Offset(hl.x - r * 0.36f, hl.y - r * 0.24f), size = Size(r * 0.72f, r * 0.48f))
        }
        // Glass rim.
        drawCircle(Brush.sweepGradient(listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.04f), Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.35f)), c), r, c, style = Stroke(width = 1.2f))
    }
}
