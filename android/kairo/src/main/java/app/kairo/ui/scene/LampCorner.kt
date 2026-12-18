package app.kairo.ui.scene

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import app.kairo.ui.mascot.Mascot
import app.kairo.ui.mascot.MascotState
import app.kairo.ui.theme.K
import app.kairo.ui.theme.KairoColors
import kotlin.math.PI
import kotlin.math.sin

/** Time of day for the lamp-lit corner: the window, light and lamp change with it. */
enum class DayPart { Morning, Day, Evening, Night;
    companion object { fun of(hour: Int) = when (hour) { in 5..10 -> Morning; in 11..16 -> Day; in 17..19 -> Evening; else -> Night } }
}

private data class SceneColors(val wall: Color, val wallGlow: Color, val skyTop: Color, val skyBottom: Color, val frame: Color, val lamp: Float, val shelf: Color, val cup: Color)

private fun scene(p: DayPart, c: KairoColors): SceneColors {
    val dark = c.dark
    val wall = if (dark) Color(0xFF211914) else Color(0xFFFFF4E6)
    val frame = if (dark) Color(0xFF3A2C22) else Color(0xFFE6D2BA)
    val shelf = if (dark) Color(0xFF3B2A1F) else Color(0xFFD9BC98)
    val cup = if (dark) Color(0xFFE9D9C4) else Color(0xFFFFFBF5)
    return when (p) {
        DayPart.Morning -> SceneColors(wall, Color(0xFFFFD9A8), Color(0xFFFFC98F), Color(0xFFFFEBCF), frame, 0.25f, shelf, cup)
        DayPart.Day -> SceneColors(wall, Color(0xFFFFE6C2), Color(0xFF9CC9E8), Color(0xFFE3F1F7), frame, 0.15f, shelf, cup)
        DayPart.Evening -> SceneColors(wall, Color(0xFFFFB877), Color(0xFF8E5B8C), Color(0xFFF59E64), frame, 0.75f, shelf, cup)
        DayPart.Night -> SceneColors(wall, Color(0xFFFFB45E), Color(0xFF1C1830), Color(0xFF3A2E4E), frame, 1f, shelf, cup)
    }
}

/**
 * The one bold element (master prompt §2): a lamp-lit corner of a room on Today. A window shows the sky for the time of
 * day, a lamp hangs over a shelf with chai, and the mascot lives in the lamp's light. Drawn with Canvas (no image
 * assets or SDKs). Reduce motion keeps the scene still. Decorative only: screen readers skip it; the text is separate.
 */
@Composable
fun LampCorner(part: DayPart, mascot: MascotState, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit = {}) {
    val c = K.c; val sc = scene(part, c); val reduce = K.prefs.reduceMotion
    val inf = rememberInfiniteTransition(label = "lamp")
    val t by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(4000, easing = LinearEasing), RepeatMode.Restart), label = "t")
    val phase = if (reduce) 0.25f else t
    Box(modifier.fillMaxWidth().heightIn(min = 232.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(28.dp))) {
        Canvas(Modifier.matchParentSize().clearAndSetSemantics { }) { drawRoom(part, sc, phase, c.dark) }
        // The mascot sits on the shelf, inside the lamp's pool of light.
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 70.dp, bottom = 42.dp)) { Mascot(mascot, 64.dp) }
        content()
    }
}

private fun DrawScope.drawRoom(part: DayPart, sc: SceneColors, t: Float, dark: Boolean) {
    val w = size.width; val h = size.height
    val sy = h - 42.dp.toPx() // shelf top: the mascot sits here (see LampCorner)
    // Wall with a soft vignette.
    drawRect(sc.wall)
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = if (dark) 0.25f else 0.05f)), startY = h * 0.5f, endY = h))

    // Window (top right) with the sky.
    val win = Offset(w * 0.72f, h * 0.1f); val ws = Size(w * 0.22f, h * 0.38f)
    drawRoundRect(sc.frame, win - Offset(6f, 6f), Size(ws.width + 12f, ws.height + 12f), CornerRadius(22f))
    drawRoundRect(Brush.verticalGradient(listOf(sc.skyTop, sc.skyBottom), startY = win.y, endY = win.y + ws.height), win, ws, CornerRadius(16f))
    val inWin = Offset(win.x + ws.width * 0.68f, win.y + ws.height * 0.32f)
    when (part) {
        DayPart.Morning -> { drawCircle(Color(0xFFFFF1C9), ws.width * 0.16f, inWin); drawCircle(Color(0x55FFF1C9), ws.width * 0.26f, inWin) }
        DayPart.Day -> { drawCircle(Color(0xFFFFF6D6), ws.width * 0.13f, inWin); cloud(Offset(win.x + ws.width * 0.3f, win.y + ws.height * 0.62f), ws.width * 0.14f) }
        DayPart.Evening -> drawCircle(Color(0xFFFFD08A), ws.width * 0.15f, Offset(inWin.x, win.y + ws.height * 0.8f))
        DayPart.Night -> {
            drawCircle(Color(0xFFF6EBD0), ws.width * 0.12f, inWin)
            drawCircle(sc.skyTop, ws.width * 0.11f, inWin + Offset(ws.width * 0.06f, -ws.width * 0.04f)) // crescent
            val stars = listOf(0.18f to 0.2f, 0.35f to 0.5f, 0.22f to 0.75f, 0.55f to 0.65f, 0.82f to 0.82f)
            stars.forEachIndexed { i, (x, y) -> val a = 0.5f + 0.5f * sin((t + i * 0.2f) * 2 * PI).toFloat()
                drawCircle(Color.White.copy(alpha = 0.35f + 0.5f * a), 2.2f, Offset(win.x + ws.width * x, win.y + ws.height * y)) }
        }
    }
    // Mullions.
    drawLine(sc.frame, Offset(win.x + ws.width / 2, win.y), Offset(win.x + ws.width / 2, win.y + ws.height), 6f)
    drawLine(sc.frame, Offset(win.x, win.y + ws.height / 2), Offset(win.x + ws.width, win.y + ws.height / 2), 6f)
    // Morning/day sun patch on the wall.
    if (part == DayPart.Morning || part == DayPart.Day) {
        val p = Path().apply { moveTo(win.x, win.y + ws.height); lineTo(win.x + ws.width, win.y + ws.height); lineTo(w * 0.9f, h * 0.98f); lineTo(w * 0.62f, h * 0.98f); close() }
        drawPath(p, Brush.verticalGradient(listOf(sc.wallGlow.copy(alpha = 0.45f), sc.wallGlow.copy(alpha = 0f)), startY = win.y + ws.height, endY = h))
    }

    // Lamp: cord, shade, bulb and its pool of light. Brighter in the evening and at night, with a faint flicker.
    val lx = w * 0.64f; val shadeY = h * 0.16f // between the text and the window, never over either
    val flick = 0.96f + 0.04f * sin(t * 2 * PI * 3).toFloat()
    val glow = sc.lamp * flick
    drawCircle(Brush.radialGradient(listOf(sc.wallGlow.copy(alpha = 0.75f * glow), sc.wallGlow.copy(alpha = 0f)), Offset(lx - w * 0.02f, sy - 40f), w * 0.42f), w * 0.42f, Offset(lx - w * 0.02f, sy - 40f))
    drawLine(if (dark) Color(0xFF5A4636) else Color(0xFF8C6E52), Offset(lx - w * 0.02f, 0f), Offset(lx - w * 0.02f, shadeY), 3f)
    val cx = lx - w * 0.02f
    val shade = Path().apply { moveTo(cx - 18f, shadeY); lineTo(cx + 18f, shadeY); lineTo(cx + 46f, shadeY + 44f); lineTo(cx - 46f, shadeY + 44f); close() }
    drawPath(shade, if (dark) Color(0xFFC9773A) else Color(0xFFE38C48))
    drawPath(shade, Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.18f), Color.Transparent), startX = cx - 46f, endX = cx + 10f))
    drawCircle(Color(0xFFFFE3A8).copy(alpha = 0.4f + 0.6f * glow), 11f, Offset(cx, shadeY + 48f))
    if (glow > 0.3f) {
        val cone = Path().apply { moveTo(cx - 44f, shadeY + 44f); lineTo(cx + 44f, shadeY + 44f); lineTo(cx + w * 0.2f, sy); lineTo(cx - w * 0.2f, sy); close() }
        drawPath(cone, Brush.verticalGradient(listOf(Color(0xFFFFE0A0).copy(alpha = 0.32f * glow), Color(0xFFFFE0A0).copy(alpha = 0f)), startY = shadeY + 44f, endY = sy))
    }

    // Shelf with chai (steam rises) and a small plant.
    drawRoundRect(sc.shelf, Offset(w * 0.56f, sy), Size(w * 0.44f, 14f), CornerRadius(7f))
    drawRect(Color.Black.copy(alpha = if (dark) 0.25f else 0.08f), Offset(w * 0.56f, sy + 14f), Size(w * 0.44f, 8f))
    val cupX = w * 0.6f
    drawRoundRect(sc.cup, Offset(cupX, sy - 30f), Size(30f, 30f), CornerRadius(6f, 10f))
    drawArc(sc.cup, -90f, 180f, false, Offset(cupX + 22f, sy - 24f), Size(16f, 16f), style = Stroke(4f))
    drawRect(Color(0xFFB0703F), Offset(cupX + 3f, sy - 27f), Size(24f, 5f))
    for (i in 0 until 2) {
        val k = ((t + i * 0.5f) % 1f)
        val sx = cupX + 9f + i * 11f; val y0 = sy - 34f - k * 30f
        val steam = Path().apply { moveTo(sx, y0 + 14f); cubicTo(sx - 6f, y0 + 8f, sx + 6f, y0 + 4f, sx, y0) }
        drawPath(steam, (if (dark) Color.White else Color(0xFF8C6E52)).copy(alpha = 0.35f * (1f - k)), style = Stroke(3f, cap = StrokeCap.Round))
    }
    val px = w * 0.92f
    drawRoundRect(if (dark) Color(0xFF8A5536) else Color(0xFFC77B4E), Offset(px - 14f, sy - 24f), Size(28f, 24f), CornerRadius(5f))
    for ((dx, dy) in listOf(-10f to -40f, 0f to -50f, 10f to -40f)) drawOval(Color(0xFF6E9A5C), Offset(px + dx - 7f, sy + dy), Size(14f, 22f))
}

private fun DrawScope.cloud(at: Offset, r: Float) {
    val c = Color.White.copy(alpha = 0.85f)
    drawCircle(c, r, at); drawCircle(c, r * 0.8f, at + Offset(r, r * 0.2f)); drawCircle(c, r * 0.7f, at + Offset(-r, r * 0.3f))
}
