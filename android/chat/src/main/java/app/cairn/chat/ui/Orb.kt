package app.cairn.chat.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.sin

enum class OrbMode { Idle, Listening, Thinking, Speaking, Muted }

/**
 * Minimal live-voice visualizer: five rounded bars in one accent colour. They follow your voice while listening,
 * ripple gently while Cairn thinks, pulse while it speaks and rest as short dots when idle or muted.
 */
@Composable
fun VoiceBars(modifier: Modifier = Modifier, level: Float = 0f, mode: OrbMode = OrbMode.Idle, color: Color = Color(0xFF4C8DFF)) {
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { val t0 = withFrameNanos { it }; while (true) withFrameNanos { time = (it - t0) / 1e9f } }
    val lvl by animateFloatAsState(level, spring(0.8f, 300f), label = "lvl")
    val tint by animateColorAsState(when (mode) { OrbMode.Muted, OrbMode.Idle -> Color(0xFF5A606A); else -> color }, tween(300), label = "tint")
    val weights = floatArrayOf(0.55f, 0.8f, 1f, 0.8f, 0.55f)
    Canvas(modifier) {
        val n = weights.size
        val gap = size.width / (n * 2f - 1f)
        val w = gap
        for (i in 0 until n) {
            val v = when (mode) {
                OrbMode.Listening -> 0.14f + 0.86f * lvl * weights[i] * (0.8f + 0.2f * abs(sin(time * 9f + i)))
                OrbMode.Speaking -> 0.25f + 0.6f * weights[i] * abs(sin(time * 6.5f + i * 0.9f))
                OrbMode.Thinking -> 0.14f + 0.22f * (0.5f + 0.5f * sin(time * 4f - i * 0.8f))
                else -> 0f
            }
            val h = (size.height * v).coerceAtLeast(w)
            drawRoundRect(tint, topLeft = Offset(i * 2f * gap, (size.height - h) / 2f), size = Size(w, h), cornerRadius = CornerRadius(w / 2f))
        }
    }
}
