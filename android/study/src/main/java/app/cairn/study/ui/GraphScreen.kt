package app.cairn.study.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cairn.study.data.Repo
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.random.Random

private class GNode(val key: String, val label: String, val noteId: Long, val hub: Boolean, val weak: Boolean) {
    var x = Random.nextFloat() * 600 - 300; var y = Random.nextFloat() * 600 - 300
    var vx = 0f; var vy = 0f; var deg = 0; var pinned = false
}

@Composable
fun GraphScreen(nav: Nav) {
    val p = P
    val notes by Repo.db.notes().all().collectAsState(initial = emptyList())
    val weak by produceState(initialValue = emptyList<app.cairn.study.data.Weak>(), notes) { value = Repo.weak() }
    var showHubs by remember { mutableStateOf(true) }
    val graph = remember(notes, weak, showHubs) {
        val nodes = LinkedHashMap<String, GNode>(); val edges = mutableListOf<Pair<GNode, GNode>>()
        notes.forEach { n -> nodes["n" + n.id] = GNode("n" + n.id, n.title.ifBlank { "Untitled" }, n.id, false, Repo.weakFor(n, weak) != null) }
        val byTitle = notes.associateBy { it.title.lowercase() }
        notes.forEach { n ->
            val a = nodes["n" + n.id]!!
            Repo.links(n.body).forEach { t ->
                val target = byTitle[t.lowercase()]
                val b = if (target != null) nodes["n" + target.id]!! else nodes.getOrPut("g$t") { GNode("g$t", t, 0, false, false) }
                if (a !== b) edges += a to b
            }
            if (showHubs && n.subject.isNotBlank()) {
                val h = nodes.getOrPut("s" + n.subject.lowercase()) { GNode("s" + n.subject.lowercase(), n.subject, 0, true, weak.any { it.subject.equals(n.subject, true) }) }
                edges += a to h
            }
        }
        edges.forEach { (a, b) -> a.deg++; b.deg++ }
        nodes.values.toList() to edges.toList()
    }
    val (nodes, edges) = graph
    var frame by remember { mutableIntStateOf(0) }
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var drag by remember { mutableStateOf<GNode?>(null) }
    var energy by remember(graph) { mutableFloatStateOf(1f) }
    val tm = rememberTextMeasurer()

    LaunchedEffect(graph) {
        var steps = 0
        while (true) {
            withFrameNanos { }
            if (energy < 0.02f && drag == null) { kotlinx.coroutines.delay(120); continue }
            val k = 90f
            for (i in nodes.indices) { val a = nodes[i]
                for (j in i + 1 until nodes.size) { val b = nodes[j]
                    var dx = a.x - b.x; var dy = a.y - b.y; var d2 = dx * dx + dy * dy
                    if (d2 < 1f) { dx = Random.nextFloat(); dy = Random.nextFloat(); d2 = 1f }
                    if (d2 > 250_000f) continue
                    val f = k * k / d2
                    a.vx += dx * f * 0.05f; a.vy += dy * f * 0.05f; b.vx -= dx * f * 0.05f; b.vy -= dy * f * 0.05f
                }
            }
            edges.forEach { (a, b) ->
                val dx = b.x - a.x; val dy = b.y - a.y; val d = max(1f, sqrt(dx * dx + dy * dy))
                val f = (d - k) / d * 0.04f
                a.vx += dx * f; a.vy += dy * f; b.vx -= dx * f; b.vy -= dy * f
            }
            var e = 0f
            nodes.forEach { n ->
                n.vx -= n.x * 0.004f; n.vy -= n.y * 0.004f
                if (n.pinned) { n.vx = 0f; n.vy = 0f } else { n.vx *= 0.82f; n.vy *= 0.82f; n.x += n.vx.coerceIn(-30f, 30f); n.y += n.vy.coerceIn(-30f, 30f) }
                e += n.vx * n.vx + n.vy * n.vy
            }
            energy = if (nodes.isEmpty()) 0f else e / nodes.size
            steps++; frame++
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Knowledge graph", onBack = { nav.back() }, subtitle = "${notes.size} notes • ${edges.size} links") {
            IconBtn(Icons.Rounded.Hub, if (showHubs) "Hide subjects" else "Show subjects", { showHubs = !showHubs }, tint = if (showHubs) p.accent else p.muted)
            IconBtn(Icons.Rounded.CenterFocusStrong, "Recenter", { scale = 1f; pan = Offset.Zero })
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("Note", color = p.accent, selected = true); Pill("Subject", color = p.violet, selected = true); Pill("Weak", color = p.err, selected = true); Pill("Unwritten", color = p.faint, selected = true)
        }
        if (notes.isEmpty()) { Empty(Icons.Rounded.Hub, "Graph is empty", "Link notes with [[Note Title]] and they connect here."); return@Column }
        Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize()
                .pointerInput(graph) { detectTransformGestures { _, pn, zoom, _ -> if (drag == null) { scale = (scale * zoom).coerceIn(0.3f, 4f); pan += pn } } }
                .pointerInput(graph) {
                    fun hit(o: Offset): GNode? { val c = Offset(size.width / 2f, size.height / 2f) + pan
                        return nodes.minByOrNull { val dx = c.x + it.x * scale - o.x; val dy = c.y + it.y * scale - o.y; dx * dx + dy * dy }
                            ?.takeIf { val dx = c.x + it.x * scale - o.x; val dy = c.y + it.y * scale - o.y; dx * dx + dy * dy < 1600 } }
                    detectDragGestures(onDragStart = { o -> drag = hit(o)?.also { it.pinned = true } }, onDragEnd = { drag?.pinned = false; drag = null }, onDragCancel = { drag?.pinned = false; drag = null }) { ch, d ->
                        drag?.let { ch.consume(); it.x += d.x / scale; it.y += d.y / scale; energy = 1f }
                    }
                }
                .pointerInput(graph) {
                    detectTapGestures { o ->
                        val c = Offset(size.width / 2f, size.height / 2f) + pan
                        nodes.firstOrNull { val dx = c.x + it.x * scale - o.x; val dy = c.y + it.y * scale - o.y; dx * dx + dy * dy < 1600 }?.let { n ->
                            when { n.noteId > 0 -> nav.go("note", n.noteId); else -> nav.go("search", arg = n.label) }
                        }
                    }
                }) {
                @Suppress("UNUSED_EXPRESSION") frame
                val c = Offset(size.width / 2f, size.height / 2f) + pan
                withTransform({ translate(c.x, c.y); scale(scale, scale, Offset.Zero) }) {
                    edges.forEach { (a, b) -> drawLine(if (b.hub) p.violet.copy(alpha = 0.25f) else p.accent.copy(alpha = 0.35f), Offset(a.x, a.y), Offset(b.x, b.y), 1.6f / scale.coerceAtMost(1.5f)) }
                    nodes.forEach { n ->
                        val col = when { n.weak -> p.err; n.hub -> p.violet; n.noteId == 0L -> p.faint; else -> p.accent }
                        val r = (if (n.hub) 14f else 7f) + sqrt(n.deg.toFloat()) * 2.5f
                        drawCircle(col.copy(alpha = 0.18f), r * 2.1f, Offset(n.x, n.y))
                        drawCircle(col, r, Offset(n.x, n.y))
                        if (n.noteId == 0L && !n.hub) drawCircle(p.bg, r - 2.5f, Offset(n.x, n.y))
                        if (n === drag) drawCircle(Color.White, r + 4f, Offset(n.x, n.y), style = Stroke(2f))
                    }
                    if (scale > 0.55f) nodes.forEach { n ->
                        val r = (if (n.hub) 14f else 7f) + sqrt(n.deg.toFloat()) * 2.5f
                        val lay = tm.measure(n.label.take(28), TextStyle(color = if (n.hub) p.text else p.muted, fontSize = (if (n.hub) 12 else 10).sp))
                        drawText(lay, topLeft = Offset(n.x - lay.size.width / 2f, n.y + r + 4f))
                    }
                }
            }
            Text("Pinch to zoom • drag nodes • tap to open", style = MaterialTheme.typography.labelSmall, color = p.faint, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 104.dp))
        }
    }
}
