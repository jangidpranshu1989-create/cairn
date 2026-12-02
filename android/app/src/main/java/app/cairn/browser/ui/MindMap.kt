package app.cairn.browser.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.cairn.browser.agent.MindmapItem
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Professional mind map: a balanced two-sided map (branches left and right of the topic) with colour-coded branches,
 * curved connectors, collapsible nodes, pinch-zoom / pan, a full-screen viewer, an outline view, and export as a
 * high-resolution PNG (gallery) or as a text outline.
 */
object MindMapKit {
    /** Branch colours that read well on both the dark and the light theme. */
    val PALETTE = listOf(0xFF5B8DEF, 0xFF27B3A0, 0xFFE3A43B, 0xFFE0607E, 0xFF8E7CF0, 0xFF62B857, 0xFFEE8A4A, 0xFF3FA7D6).map { Color(it) }

    class Node(val id: String, val title: String, val note: String, val depth: Int, val branch: Int, val kids: List<Node>)

    /** Cleans whatever the model returned into a bounded tree (max depth 4, max 8 children, short labels). */
    fun parse(j: JSONObject): Node {
        fun build(o: JSONObject, depth: Int, branch: Int, id: String): Node {
            val arr = o.optJSONArray("children") ?: JSONArray()
            val kids = (0 until minOf(arr.length(), 8)).mapNotNull { i -> arr.optJSONObject(i) }
                .filter { it.optString("title").isNotBlank() }
                .mapIndexed { i, k -> if (depth >= 3) null else build(k, depth + 1, if (depth == 0) i else branch, "$id.$i") }.filterNotNull()
            return Node(id, o.optString("title").trim().take(80).ifBlank { "Topic" }, o.optString("note").trim().take(140), depth, branch, kids)
        }
        return build(j, 0, 0, "0")
    }

    fun outline(n: Node, sb: StringBuilder = StringBuilder()): String {
        sb.append("  ".repeat(maxOf(0, n.depth - 1))).append(if (n.depth == 0) "# " else "- ").append(n.title)
        if (n.note.isNotBlank()) sb.append(" — ").append(n.note)
        sb.append('\n'); n.kids.forEach { outline(it, sb) }; return sb.toString()
    }

    fun count(n: Node): Int = 1 + n.kids.sumOf { count(it) }

    // ---------------------------------------------------------------- layout (dp units)
    class Box(val n: Node, var x: Float, var y: Float, val w: Float, val h: Float, val side: Int)
    class Edge(val from: Box, val to: Box)
    class Layout(val boxes: List<Box>, val edges: List<Edge>, val width: Float, val height: Float)

    private const val GAP_X = 46f; private const val GAP_Y = 12f; private const val PAD = 24f
    fun widthOf(d: Int) = when (d) { 0 -> 176f; 1 -> 168f; else -> 156f }
    private fun charsPerLine(d: Int) = ((widthOf(d) - 24f) / (if (d == 0) 8.6f else if (d == 1) 7.4f else 6.9f)).toInt().coerceAtLeast(8)
    private fun lines(s: String, cpl: Int, max: Int): Int {
        if (s.isBlank()) return 0
        var l = 1; var cur = 0
        s.split(' ').forEach { w -> val len = w.length + 1; if (cur + len > cpl && cur > 0) { l++; cur = len } else cur += len }
        return l.coerceAtMost(max)
    }
    fun heightOf(n: Node, showNotes: Boolean): Float {
        val t = lines(n.title, charsPerLine(n.depth), 3) * (if (n.depth == 0) 21f else if (n.depth == 1) 18.5f else 17f)
        val note = if (showNotes && n.note.isNotBlank() && n.depth in 1..2) lines(n.note, charsPerLine(n.depth) + 4, 3) * 15.5f + 4f else 0f
        return t + note + 20f
    }

    fun layout(root: Node, collapsed: Set<String>, showNotes: Boolean): Layout {
        val boxes = ArrayList<Box>(); val edges = ArrayList<Edge>()
        val branches = root.kids
        val right = branches.filterIndexed { i, _ -> i < (branches.size + 1) / 2 }
        val left = branches.filterIndexed { i, _ -> i >= (branches.size + 1) / 2 }
        // Lays one side out top-down. Returns the side's total height; x is distance from the root's edge (mirrored later).
        fun side(list: List<Node>, dir: Int): Pair<List<Box>, Float> {
            val out = ArrayList<Box>(); var cursor = 0f
            fun place(n: Node, x: Float): Box {
                val w = widthOf(n.depth); val h = heightOf(n, showNotes)
                val open = n.kids.isNotEmpty() && n.id !in collapsed
                val b: Box
                if (!open) { b = Box(n, x, cursor, w, h, dir); cursor += h + GAP_Y }
                else {
                    val kids = n.kids.map { place(it, x + w + GAP_X) }
                    val mid = (kids.first().y + kids.first().h / 2 + kids.last().y + kids.last().h / 2) / 2
                    b = Box(n, x, mid - h / 2, w, h, dir)
                    if (b.y < 0f) { /* never above the side's top */ }
                    kids.forEach { edges += Edge(b, it) }
                }
                out += b; return b
            }
            list.forEach { place(it, 0f); cursor += GAP_Y * 1.6f }
            return out to (cursor - GAP_Y * 2.6f).coerceAtLeast(0f)
        }
        val (rb, rh) = side(right, 1); val (lb, lh) = side(left, -1)
        val rootW = widthOf(0); val rootH = heightOf(root, showNotes)
        val sideH = maxOf(rh, lh, rootH)
        fun extent(list: List<Box>) = (list.maxOfOrNull { it.x + it.w } ?: 0f)
        val lw = extent(lb); val rw = extent(rb)
        val rootX = PAD + (if (lb.isEmpty()) 0f else lw + GAP_X); val rootY = PAD + sideH / 2 - rootH / 2
        val rootBox = Box(root, rootX, rootY, rootW, rootH, 0)
        rb.forEach { it.x = rootX + rootW + GAP_X + it.x; it.y += PAD + (sideH - rh) / 2 }
        lb.forEach { it.x = rootX - GAP_X - it.x - it.w; it.y += PAD + (sideH - lh) / 2 }
        boxes += rootBox; boxes += rb; boxes += lb
        (rb + lb).filter { it.n.depth == 1 }.forEach { edges += Edge(rootBox, it) }
        val width = rootX + rootW + (if (rb.isEmpty()) 0f else GAP_X + rw) + PAD
        val minY = boxes.minOf { it.y }
        if (minY < PAD) boxes.forEach { it.y += PAD - minY }
        val height = boxes.maxOf { it.y + it.h } + PAD
        return Layout(boxes, edges, width, height)
    }

    /** Connector between two boxes: from the parent's outer edge to the child's inner edge, as a smooth S-curve. */
    fun anchors(e: Edge): Pair<Offset, Offset> {
        val dir = if (e.to.side != 0) e.to.side else 1
        val a = if (dir > 0) Offset(e.from.x + e.from.w, e.from.y + e.from.h / 2) else Offset(e.from.x, e.from.y + e.from.h / 2)
        val b = if (dir > 0) Offset(e.to.x, e.to.y + e.to.h / 2) else Offset(e.to.x + e.to.w, e.to.y + e.to.h / 2)
        return a to b
    }

    // ---------------------------------------------------------------- PNG export (drawn natively, crisp at 2.5x)
    fun render(l: Layout, title: String, dark: Boolean, accent: Color): Bitmap {
        val s = 2.5f; val header = 54f
        val bmp = Bitmap.createBitmap((l.width * s).toInt().coerceIn(1, 9000), ((l.height + header) * s).toInt().coerceIn(1, 9000), Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val bg = if (dark) 0xFF17171A.toInt() else 0xFFFAFAF8.toInt(); val text = if (dark) 0xFFEEEDEA.toInt() else 0xFF1E1E20.toInt()
        val muted = if (dark) 0xFFA3A19B.toInt() else 0xFF5F5D58.toInt(); val card = if (dark) 0xFF232326.toInt() else 0xFFFFFFFF.toInt()
        c.drawColor(bg)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = text; textSize = 17f * s; isFakeBoldText = true }
        c.drawText(title.take(70), 24f * s, 34f * s, tp)
        tp.apply { textSize = 11f * s; isFakeBoldText = false; color = muted }; c.drawText("Mind map · Cairn", 24f * s, 49f * s, tp)
        c.translate(0f, header * s)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        l.edges.forEach { e ->
            val (a, b) = anchors(e); val col = PALETTE[e.to.n.branch % PALETTE.size]
            p.color = col.copy(alpha = if (e.to.n.depth == 1) .85f else .6f).toArgb(); p.strokeWidth = (if (e.to.n.depth == 1) 2.4f else 1.6f) * s
            val mx = (a.x + b.x) / 2
            c.drawPath(android.graphics.Path().apply { moveTo(a.x * s, a.y * s); cubicTo(mx * s, a.y * s, mx * s, b.y * s, b.x * s, b.y * s) }, p)
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        l.boxes.forEach { bx ->
            val col = PALETTE[bx.n.branch % PALETTE.size]; val r = RectF(bx.x * s, bx.y * s, (bx.x + bx.w) * s, (bx.y + bx.h) * s)
            when (bx.n.depth) {
                0 -> { fill.style = Paint.Style.FILL; fill.color = accent.toArgb(); c.drawRoundRect(r, 16f * s, 16f * s, fill) }
                1 -> { fill.style = Paint.Style.FILL; fill.color = card; c.drawRoundRect(r, 13f * s, 13f * s, fill)
                       fill.color = col.copy(alpha = .16f).toArgb(); c.drawRoundRect(r, 13f * s, 13f * s, fill)
                       fill.style = Paint.Style.STROKE; fill.strokeWidth = 1.4f * s; fill.color = col.toArgb(); c.drawRoundRect(r, 13f * s, 13f * s, fill) }
                else -> { fill.style = Paint.Style.FILL; fill.color = card; c.drawRoundRect(r, 11f * s, 11f * s, fill)
                          fill.color = col.toArgb(); c.drawRoundRect(RectF(r.left, r.top + 8f * s, r.left + 3.5f * s, r.bottom - 8f * s), 2f * s, 2f * s, fill) }
            }
            val t = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (bx.n.depth == 0) (if (dark) 0xFF1C1C1F.toInt() else 0xFFFFFFFF.toInt()) else text
                textSize = (if (bx.n.depth == 0) 16f else if (bx.n.depth == 1) 14f else 13f) * s; isFakeBoldText = bx.n.depth < 2
            }
            val inner = ((bx.w - 24f) * s).toInt().coerceAtLeast(10)
            val sl = StaticLayout.Builder.obtain(bx.n.title, 0, bx.n.title.length, t, inner)
                .setAlignment(if (bx.n.depth == 0) android.text.Layout.Alignment.ALIGN_CENTER else android.text.Layout.Alignment.ALIGN_NORMAL).setMaxLines(3).setEllipsize(android.text.TextUtils.TruncateAt.END).build()
            c.save(); c.translate((bx.x + 12f) * s, (bx.y + 10f) * s); sl.draw(c); c.restore()
        }
        return bmp
    }
}

private fun nodeColor(n: MindMapKit.Node) = MindMapKit.PALETTE[n.branch % MindMapKit.PALETTE.size]

/** One map canvas (inline card or full screen). */
@Composable
private fun MapCanvas(root: MindMapKit.Node, collapsed: SnapshotStateList<String>, showNotes: Boolean, modifier: Modifier, fitKey: Int) {
    val layout = remember(root, collapsed.toList(), showNotes) { MindMapKit.layout(root, collapsed.toSet(), showNotes) }
    val density = LocalDensity.current
    BoxWithConstraints(modifier.clipToBounds().background(C.bg)) {
        val vw = with(density) { maxWidth.toPx() }; val vh = with(density) { maxHeight.toPx() }
        val lw = with(density) { layout.width.dp.toPx() }; val lh = with(density) { layout.height.dp.toPx() }
        val fit = minOf(vw / lw, vh / lh, 1f).coerceAtLeast(.25f)
        var scale by remember(fitKey) { mutableFloatStateOf(fit) }
        var off by remember(fitKey) { mutableStateOf(Offset((vw - lw * fit) / 2, (vh - lh * fit) / 2)) }
        Box(Modifier.fillMaxSize().pointerInput(fitKey) {
            detectTransformGestures { centroid, pan, zoom, _ ->
                val ns = (scale * zoom).coerceIn(.25f, 2.8f)
                off = (off - centroid) * (ns / scale) + centroid + pan; scale = ns
            }
        }) {
            Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)
                .graphicsLayer { translationX = off.x; translationY = off.y; scaleX = scale; scaleY = scale; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f) }
                .size(layout.width.dp, layout.height.dp)) {
                Canvas(Modifier.fillMaxSize()) {
                    layout.edges.forEach { e ->
                        val (a0, b0) = MindMapKit.anchors(e); val a = Offset(a0.x.dp.toPx(), a0.y.dp.toPx()); val b = Offset(b0.x.dp.toPx(), b0.y.dp.toPx())
                        val mx = (a.x + b.x) / 2
                        drawPath(Path().apply { moveTo(a.x, a.y); cubicTo(mx, a.y, mx, b.y, b.x, b.y) }, nodeColor(e.to.n).copy(alpha = if (e.to.n.depth == 1) .85f else .55f),
                            style = Stroke(width = (if (e.to.n.depth == 1) 2.4f else 1.6f).dp.toPx(), cap = StrokeCap.Round))
                    }
                }
                layout.boxes.forEach { bx -> MapNode(bx, collapsed, showNotes) }
            }
        }
    }
}

@Composable
private fun MapNode(bx: MindMapKit.Box, collapsed: SnapshotStateList<String>, showNotes: Boolean) {
    val n = bx.n; val col = nodeColor(n); val hidden = n.kids.isNotEmpty() && n.id in collapsed
    val shape = RoundedCornerShape(if (n.depth == 0) 16.dp else if (n.depth == 1) 13.dp else 11.dp)
    val base = Modifier.offset(bx.x.dp, bx.y.dp).width(bx.w.dp).height(bx.h.dp).clip(shape)
    val styled = when (n.depth) {
        0 -> base.background(C.accent)
        1 -> base.background(C.surface).background(col.copy(alpha = .16f)).border(1.4.dp, col, shape)
        else -> base.background(C.surface).border(1.dp, C.line, shape)
    }
    Box(styled.clickable(enabled = n.kids.isNotEmpty()) { if (n.id in collapsed) collapsed.remove(n.id) else collapsed.add(n.id) }) {
        if (n.depth >= 2) Box(Modifier.padding(vertical = 8.dp).width(3.5.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(col))
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.Center,
            horizontalAlignment = if (n.depth == 0) Alignment.CenterHorizontally else Alignment.Start) {
            Text(n.title, color = if (n.depth == 0) C.accentInk else C.text, maxLines = 3, overflow = TextOverflow.Ellipsis,
                textAlign = if (n.depth == 0) TextAlign.Center else TextAlign.Start,
                fontSize = if (n.depth == 0) 16.sp else if (n.depth == 1) 14.sp else 13.sp, lineHeight = if (n.depth == 0) 20.sp else 17.sp,
                fontFamily = if (n.depth == 0) InterDisplay else Inter, fontWeight = if (n.depth < 2) FontWeight.SemiBold else FontWeight.Medium)
            if (showNotes && n.note.isNotBlank() && n.depth in 1..2)
                Text(n.note, color = C.muted, fontSize = 11.5.sp, lineHeight = 15.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
        }
        if (hidden) Text("+${n.kids.size}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).clip(CircleShape).background(col).padding(horizontal = 6.dp, vertical = 1.dp))
    }
}

/** Outline view: the same tree as a clean, indented, colour-coded list (good for reading and copying). */
@Composable
private fun Outline(n: MindMapKit.Node, collapsed: SnapshotStateList<String>) {
    val col = nodeColor(n); val open = n.id !in collapsed
    Column(Modifier.padding(start = if (n.depth <= 1) 0.dp else 16.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = n.kids.isNotEmpty()) { if (open) collapsed.add(n.id) else collapsed.remove(n.id) }
            .padding(vertical = 6.dp, horizontal = 2.dp), verticalAlignment = Alignment.Top) {
            if (n.depth > 0) Box(Modifier.padding(top = 6.dp).size(if (n.depth == 1) 9.dp else 6.dp).clip(CircleShape).background(if (n.depth == 1) col else col.copy(alpha = .6f)))
            if (n.depth > 0) Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(n.title, color = C.text, fontSize = if (n.depth == 0) 17.sp else if (n.depth == 1) 14.5.sp else 13.5.sp,
                    fontWeight = if (n.depth < 2) FontWeight.SemiBold else FontWeight.Normal, fontFamily = if (n.depth == 0) InterDisplay else Inter)
                if (n.note.isNotBlank()) Text(n.note, color = C.muted, fontSize = 12.5.sp, lineHeight = 17.sp)
            }
            if (n.kids.isNotEmpty() && n.depth > 0) Icon(if (open) Ic.ExpandLess else Ic.ExpandMore, null, Modifier.size(16.dp), tint = C.faint)
        }
        if (open) n.kids.forEach { Outline(it, collapsed) }
    }
}

@Composable
private fun MapTool(icon: ImageVector, label: String, selected: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.padding(end = 6.dp).clip(RoundedCornerShape(10.dp)).background(if (selected) C.agent.copy(alpha = .16f) else C.surface2)
        .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(15.dp), tint = if (selected) C.agent else C.muted); Spacer(Modifier.width(6.dp))
        Text(label, color = if (selected) C.agent else C.muted, fontSize = 12.5.sp)
    }
}

/** The mind map card shown in the assistant. */
@Composable
fun MindMapCard(item: MindmapItem) {
    val ctx = LocalContext.current
    val root = remember(item) { MindMapKit.parse(item.tree) }
    // Professional default: topic + branches + their children open, deeper levels folded (tap a node to unfold).
    val collapsed = remember(item) { mutableStateListOf<String>().apply {
        fun walk(n: MindMapKit.Node) { if (n.depth >= 2 && n.kids.isNotEmpty()) add(n.id); n.kids.forEach { walk(it) } }; walk(root)
    } }
    var outline by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf(true) }
    var full by remember { mutableStateOf(false) }
    var fitKey by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    fun all(open: Boolean) { collapsed.clear(); if (!open) { fun w(n: MindMapKit.Node) { if (n.depth >= 1 && n.kids.isNotEmpty()) collapsed.add(n.id); n.kids.forEach { w(it) } }; w(root) }; fitKey++ }
    fun savePng() = scope.launch {
        runCatching {
            val bmp = MindMapKit.render(MindMapKit.layout(root, emptySet(), notes), root.title, C.dark, C.accent)
            app.cairn.browser.agent.PageTools.saveImage(bmp, "mindmap-${root.title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40)}-${System.currentTimeMillis() / 1000}.png")
        }.onSuccess { act.toast("Mind map saved to Pictures/Cairn") }.onFailure { act.toast("Couldn't save the mind map") }
    }
    val tools: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            MapTool(Ic.AccountTree, "Map", selected = !outline) { outline = false }
            MapTool(Ic.Summarize, "Outline", selected = outline) { outline = true }
            if (!full) MapTool(Ic.Maximize, "Full screen") { full = true }
            MapTool(Ic.Plus, "Expand all") { all(true) }
            MapTool(Ic.Minus, "Collapse") { all(false) }
            MapTool(Ic.EditNote, if (notes) "Hide notes" else "Notes", selected = notes) { notes = !notes; fitKey++ }
            if (!outline) MapTool(Ic.Refresh, "Fit") { fitKey++ }
            MapTool(Ic.Image, "Save PNG") { savePng() }
            MapTool(Ic.ContentCopy, "Copy") { copyText(ctx, "Mind map", MindMapKit.outline(root)) }
            MapTool(Ic.Share, "Share") { shareText(ctx, MindMapKit.outline(root) + "\n" + item.url) }
        }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.surface).border(1.dp, C.line, RoundedCornerShape(16.dp)).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.AccountTree, null, Modifier.size(16.dp), tint = C.agent); Spacer(Modifier.width(8.dp))
            Text("Mind map", color = C.muted, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
            Text("${root.kids.size} branches · ${MindMapKit.count(root) - 1} ideas", color = C.faint, fontSize = 11.5.sp)
        }
        Text(root.title, color = C.text, fontSize = 16.sp, fontFamily = InterDisplay, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
        tools()
        if (outline) Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState())) { Outline(root, collapsed) }
        else MapCanvas(root, collapsed, notes, Modifier.fillMaxWidth().height(340.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, C.line, RoundedCornerShape(12.dp)), fitKey)
        Text(if (outline) "Tap a branch to fold it." else "Pinch to zoom, drag to move, tap a node to fold or unfold.", color = C.faint, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
    }
    if (full) Dialog(onDismissRequest = { full = false }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(C.bg).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(root.title, color = C.text, fontSize = 17.sp, fontFamily = InterDisplay, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconBtn(Ic.Close, "Close", tint = C.muted) { full = false }
            }
            Box(Modifier.padding(horizontal = 12.dp)) { tools() }
            if (outline) Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).verticalScroll(rememberScrollState())) { Outline(root, collapsed) }
            else MapCanvas(root, collapsed, notes, Modifier.fillMaxSize(), fitKey + 1000)
        }
    }
}
