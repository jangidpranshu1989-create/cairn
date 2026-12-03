package app.cairn.study.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixNormal
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.HorizontalRule
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.cairn.study.data.Attachment
import app.cairn.study.data.Repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.hypot

class Ink(val tool: Int, val color: Int, val width: Float, val pts: MutableList<Offset> = mutableListOf()) // tool 0 pen, 1 highlighter, 2 line

private val INKS = listOf(0xFFF5F7FA, 0xFF111318, 0xFF4C8DFF, 0xFFFF5C6C, 0xFF34D399, 0xFFFFB547, 0xFFA78BFA, 0xFFFF7AC6).map { Color(it) }

@Composable
fun CanvasScreen(nav: Nav, id: Long, arg: String) {
    val p = P; val scope = rememberCoroutineScope()
    val strokes = remember { mutableStateListOf<Ink>() }
    val redo = remember { mutableStateListOf<Ink>() }
    var tool by remember { mutableIntStateOf(0) } // 0 pen 1 hl 2 line 3 eraser
    var width by remember { mutableFloatStateOf(6f) }
    val darkUi = P.dark
    var color by remember { mutableStateOf(if (darkUi) INKS[0] else INKS[1]) }
    var paper by remember { mutableIntStateOf(if (darkUi) 0 else 1) } // 0 dark, 1 white, 2 grid
    var live by remember { mutableStateOf<Ink?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    var size by remember { mutableStateOf(IntSize(1080, 1600)) }
    var existing by remember { mutableStateOf<Attachment?>(null) }
    var name by remember { mutableStateOf("Canvas ${java.time.LocalDate.now()}") }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        if (id <= 0) return@LaunchedEffect
        val a = Repo.db.attachments().get(id) ?: return@LaunchedEffect
        existing = a; name = a.name
        val js = File(Repo.attDir(), a.path.removeSuffix(".png") + ".json")
        runCatching {
            val o = JSONObject(withContext(Dispatchers.IO) { js.readText() }); paper = o.optInt("paper")
            val arr = o.getJSONArray("strokes")
            for (i in 0 until arr.length()) { val s = arr.getJSONObject(i); val pts = s.getJSONArray("p")
                strokes += Ink(s.getInt("t"), s.getInt("c"), s.getDouble("w").toFloat(), MutableList(pts.length() / 2) { k -> Offset(pts.getDouble(2 * k).toFloat(), pts.getDouble(2 * k + 1).toFloat()) }) }
        }
    }

    fun save() {
        if (saving) return; saving = true
        scope.launch {
            val base = existing?.path?.removeSuffix(".png") ?: "canvas-${System.currentTimeMillis()}"
            withContext(Dispatchers.IO) {
                val o = JSONObject().put("paper", paper).put("w", size.width).put("h", size.height).put("strokes", JSONArray().apply {
                    strokes.forEach { s -> put(JSONObject().put("t", s.tool).put("c", s.color).put("w", s.width.toDouble()).put("p", JSONArray().apply { s.pts.forEach { pt -> put(pt.x.toDouble()); put(pt.y.toDouble()) } })) }
                })
                File(Repo.attDir(), "$base.json").writeText(o.toString())
                val bmp = Bitmap.createBitmap(size.width.coerceAtLeast(1), size.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                val c = android.graphics.Canvas(bmp)
                c.drawColor(if (paper == 0) 0xFF0E1014.toInt() else 0xFFFFFFFF.toInt())
                if (paper == 2) { val g = android.graphics.Paint().apply { this.color = 0x22000000; strokeWidth = 1f }; var x = 0f; while (x < size.width) { c.drawLine(x, 0f, x, size.height.toFloat(), g); x += 40f }; var y = 0f; while (y < size.height) { c.drawLine(0f, y, size.width.toFloat(), y, g); y += 40f } }
                strokes.forEach { s ->
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
                        this.color = s.color; strokeWidth = s.width; if (s.tool == 1) alpha = 90
                    }
                    val path = android.graphics.Path(); s.pts.forEachIndexed { i, pt -> if (i == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y) }
                    if (s.pts.size == 1) c.drawPoint(s.pts[0].x, s.pts[0].y, paint) else c.drawPath(path, paint)
                }
                File(Repo.attDir(), "$base.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            val ex = existing
            if (ex != null) Repo.db.attachments().update(ex.copy(name = name)) else {
                val noteId = arg.removePrefix("note:").toLongOrNull()
                val a = Attachment(noteId = noteId, kind = "canvas", path = "$base.png", name = name)
                existing = a.copy(id = Repo.db.attachments().insert(a))
            }
            saving = false; toast("Canvas saved"); nav.back()
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(name, onBack = { nav.back() }, subtitle = "${strokes.size} strokes") {
            IconBtn(Icons.AutoMirrored.Rounded.Undo, "Undo", { strokes.removeLastOrNull()?.let { redo += it } }, tint = if (strokes.isEmpty()) p.faint else p.text)
            IconBtn(Icons.AutoMirrored.Rounded.Redo, "Redo", { redo.removeLastOrNull()?.let { strokes += it } }, tint = if (redo.isEmpty()) p.faint else p.text)
            IconBtn(Icons.Rounded.Check, "Save", { save() }, tint = p.bg, bg = p.accent)
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp).clip(RoundedCornerShape(22.dp)).border(1.dp, p.line, RoundedCornerShape(22.dp))) {
            Canvas(Modifier.fillMaxSize().onSizeChanged { size = it }.pointerInput(tool, color, width) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    redo.clear()
                    if (tool == 3) {
                        fun erase(o: Offset) { strokes.removeAll { s -> s.pts.any { hypot(it.x - o.x, it.y - o.y) < 18f + s.width / 2 } } }
                        erase(down.position)
                        while (true) { val ev = awaitPointerEvent(); val ch = ev.changes.firstOrNull() ?: break; if (!ch.pressed) break; erase(ch.position); ch.consume() }
                    } else {
                        val ink = Ink(tool, color.toArgb(), if (tool == 1) width * 3 else width, mutableListOf(down.position)); live = ink
                        while (true) {
                            val ev = awaitPointerEvent(); val ch = ev.changes.firstOrNull() ?: break
                            if (!ch.pressed) break
                            if (ch.positionChange() != Offset.Zero) { if (tool == 2) { if (ink.pts.size > 1) ink.pts[1] = ch.position else ink.pts += ch.position } else ink.pts += ch.position; tick++ }
                            ch.consume()
                        }
                        strokes += ink; live = null
                    }
                }
            }) {
                @Suppress("UNUSED_EXPRESSION") tick
                drawRect(if (paper == 0) Color(0xFF0E1014) else Color.White)
                if (paper == 2) { var x = 0f; while (x < this.size.width) { drawLine(Color(0x22000000), Offset(x, 0f), Offset(x, this.size.height)); x += 40f }; var y = 0f; while (y < this.size.height) { drawLine(Color(0x22000000), Offset(0f, y), Offset(this.size.width, y)); y += 40f } }
                strokes.forEach { drawInk(it) }
                live?.let { drawInk(it) }
            }
        }
        // Tool dock
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(10.dp).clip(RoundedCornerShape(24.dp)).background(p.surface).padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(Icons.Rounded.Create to "Pen", Icons.Rounded.BorderColor to "Highlighter", Icons.Rounded.HorizontalRule to "Line", Icons.Rounded.AutoFixNormal to "Eraser").forEachIndexed { i, (ic, d) ->
                    IconBtn(ic, d, { tool = i }, tint = if (tool == i) p.bg else p.text, bg = if (tool == i) p.accent else Color.Transparent, size = 40.dp)
                }
                IconBtn(Icons.Rounded.GridOn, "Paper", { paper = (paper + 1) % 3; if (paper != 0 && color == INKS[0]) color = INKS[1]; if (paper == 0 && color == INKS[1]) color = INKS[0] }, size = 40.dp)
                Slider(width, { width = it }, valueRange = 2f..28f, modifier = Modifier.weight(1f).padding(horizontal = 6.dp), colors = SliderDefaults.colors(thumbColor = color, activeTrackColor = color))
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                INKS.forEach { c -> Box(Modifier.size(30.dp).clip(CircleShape).background(c).border(if (c == color) 3.dp else 1.dp, if (c == color) p.accent else p.edge, CircleShape).clickable { color = c; if (tool == 3) tool = 0 }) }
                Spacer(Modifier.width(6.dp))
                Text(if (saving) "Saving…" else "", style = MaterialTheme.typography.labelSmall, color = p.muted, modifier = Modifier.height(30.dp))
            }
        }
    }
}

private fun DrawScope.drawInk(s: Ink) {
    val c = Color(s.color).copy(alpha = if (s.tool == 1) 0.35f else 1f)
    if (s.pts.size == 1) { drawCircle(c, s.width / 2, s.pts[0]); return }
    val path = Path().apply { s.pts.forEachIndexed { i, pt -> if (i == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y) } }
    drawPath(path, c, style = Stroke(s.width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
