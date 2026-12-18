package app.kairo.ui.md

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.kairo.core.MdText
import app.kairo.data.Source
import app.kairo.ui.components.Lucide
import app.kairo.ui.components.Skeleton
import app.kairo.ui.theme.*

/**
 * Markdown for Kairo's answers and Make outputs (Section 8). Never shows raw syntax: headings, lists, checklists,
 * tables, quotes, callouts (`> [!warning]`), code, links. Numbers followed by [n] link to source n. Inline math is
 * turned into Unicode; display math is drawn by KaTeX (bundled, offline). Half-written math while streaming shows
 * a placeholder instead of raw LaTeX.
 */
sealed interface Block {
    data class H(val level: Int, val text: String) : Block
    data class P(val text: String) : Block
    data class Li(val items: List<Pair<String, Boolean?>>, val ordered: Boolean) : Block
    data class Quote(val kind: String?, val text: String) : Block
    data class Code(val lang: String, val text: String) : Block
    data class Table(val head: List<String>, val rows: List<List<String>>) : Block
    data class Math(val tex: String) : Block
    object Rule : Block
}

object MdParse {
    private val LI = Regex("^\\s*([-*+]|\\d+[.)])\\s+(\\[( |x|X)\\]\\s+)?(.*)$")
    fun blocks(src: String): List<Block> {
        val out = ArrayList<Block>(); val lines = src.replace("\r\n", "\n").split('\n'); var i = 0
        val para = StringBuilder()
        fun flush() { if (para.isNotBlank()) out += Block.P(para.toString().trim()); para.clear() }
        while (i < lines.size) {
            val l = lines[i]; val t = l.trim()
            when {
                t.startsWith("```") -> { flush(); val lang = t.removePrefix("```").trim(); val b = StringBuilder(); i++
                    while (i < lines.size && !lines[i].trim().startsWith("```")) { b.append(lines[i]).append('\n'); i++ }
                    out += Block.Code(lang, b.toString().trimEnd()) }
                t.startsWith("$$") || t.startsWith("\\[") -> { flush(); val close = if (t.startsWith("$$")) "$$" else "\\]"; val b = StringBuilder(t.removePrefix("$$").removePrefix("\\["))
                    if (b.endsWith(close) && b.length >= close.length) { out += Block.Math(b.removeSuffix(close).toString().trim()) }
                    else { i++; while (i < lines.size && !lines[i].trim().endsWith(close)) { b.append('\n').append(lines[i]); i++ }
                        if (i < lines.size) b.append('\n').append(lines[i].trim().removeSuffix(close)); out += Block.Math(b.toString().trim()) } }
                Regex("^#{1,6}\\s").containsMatchIn(t) -> { flush(); out += Block.H(t.takeWhile { it == '#' }.length, t.dropWhile { it == '#' }.trim()) }
                t.matches(Regex("^(-{3,}|\\*{3,}|_{3,})$")) -> { flush(); out += Block.Rule }
                t.startsWith(">") -> { flush(); val b = ArrayList<String>()
                    while (i < lines.size && lines[i].trim().startsWith(">")) { b += lines[i].trim().removePrefix(">").trim(); i++ }; i--
                    val m = Regex("^\\[!(\\w+)\\]\\s*(.*)").find(b.first())
                    out += if (m != null) Block.Quote(m.groupValues[1].lowercase(), (listOf(m.groupValues[2]) + b.drop(1)).joinToString("\n").trim()) else Block.Quote(null, b.joinToString("\n")) }
                t.startsWith("|") && i + 1 < lines.size && lines[i + 1].trim().matches(Regex("^\\|?\\s*:?-{2,}.*")) -> { flush()
                    fun cells(s: String) = s.trim().removePrefix("|").removeSuffix("|").split('|').map { it.trim() }
                    val head = cells(t); i += 2; val rows = ArrayList<List<String>>()
                    while (i < lines.size && lines[i].trim().startsWith("|")) { rows += cells(lines[i]); i++ }; i--
                    out += Block.Table(head, rows) }
                LI.matches(l) -> { flush(); val items = ArrayList<Pair<String, Boolean?>>(); val ordered = LI.find(l)!!.groupValues[1].first().isDigit()
                    while (i < lines.size && LI.matches(lines[i])) { val m = LI.find(lines[i])!!; items += m.groupValues[4] to (if (m.groupValues[2].isEmpty()) null else m.groupValues[3].lowercase() == "x"); i++ }; i--
                    out += Block.Li(items, ordered) }
                t.isEmpty() -> flush()
                else -> { if (para.isNotEmpty()) para.append('\n'); para.append(l) }
            }
            i++
        }
        flush(); return out
    }
}

private const val LINK = "url"

/** Inline markdown -> styled text. [n] after a number becomes a tappable link to source n. */
@Composable
fun inline(src: String, sources: List<Source>, base: SpanStyle = SpanStyle()): AnnotatedString {
    val c = K.c
    return remember(src, sources, c) {
        buildAnnotatedString {
            val segs = MdText.split(src)
            for (seg in segs) when (seg) {
                is MdText.Seg.InlineMath -> withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = c.ink)) { append(MdText.latexToUnicode(seg.text) ?: seg.text) }
                is MdText.Seg.BlockMath -> append(MdText.latexToUnicode(seg.text) ?: seg.text)
                is MdText.Seg.PendingMath -> withStyle(SpanStyle(color = c.inkFaint)) { append("…") }
                is MdText.Seg.Prose -> spans(seg.text, sources, c)
            }
        }
    }
}

private val INLINE = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__|(?<![\\w*])\\*(?!\\s)(.+?)(?<!\\s)\\*(?![\\w*])|(?<!\\w)_(?!\\s)(.+?)(?<!\\s)_(?!\\w)|`([^`]+)`|\\[([^\\]]+)\\]\\((https?://[^)\\s]+)\\)|\\[(\\d{1,2})\\]|~~(.+?)~~|(https?://[^\\s)]+)")

private fun AnnotatedString.Builder.spans(s: String, sources: List<Source>, c: KairoColors) {
    var at = 0
    for (m in INLINE.findAll(s)) {
        append(s.substring(at, m.range.first))
        val g = m.groupValues
        when {
            g[1].isNotEmpty() || g[2].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { spans(g[1].ifEmpty { g[2] }, sources, c) }
            g[3].isNotEmpty() || g[4].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { spans(g[3].ifEmpty { g[4] }, sources, c) }
            g[5].isNotEmpty() -> withStyle(SpanStyle(fontFamily = Fonts.Mono, background = c.surfaceAlt)) { append(g[5]) }
            g[6].isNotEmpty() -> link(g[7]) { withStyle(SpanStyle(color = c.primaryInk, textDecoration = TextDecoration.Underline)) { append(g[6]) } }
            g[8].isNotEmpty() -> { val n = g[8].toInt(); val src = sources.getOrNull(n - 1)
                if (src != null) link(src.url) { withStyle(SpanStyle(color = c.accentAI, fontWeight = FontWeight.SemiBold, baselineShift = androidx.compose.ui.text.style.BaselineShift(0.3f), fontSize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp))) { append("[$n]") } }
                else append("[$n]") }
            g[9].isNotEmpty() -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(g[9]) }
            g[10].isNotEmpty() -> link(g[10]) { withStyle(SpanStyle(color = c.primaryInk, textDecoration = TextDecoration.Underline)) { append(Source(g[10], "").domain.ifBlank { g[10] }) } }
        }
        at = m.range.last + 1
    }
    append(s.substring(at))
}

private inline fun AnnotatedString.Builder.link(url: String, body: AnnotatedString.Builder.() -> Unit) {
    pushLink(LinkAnnotation.Url(url)); body(); pop()
}

@Composable
fun Markdown(md: String, modifier: Modifier = Modifier, sources: List<Source> = emptyList(), style: TextStyle = K.t.chatBody, onToggle: ((Int, Boolean) -> Unit)? = null,
             onClash: ((app.kairo.core.BriefComposer.Clash, Boolean) -> Unit)? = null) {
    val c = K.c; val blocks = remember(md) { MdParse.blocks(md) }
    SelectionContainer(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.x3)) {
            var checkIndex = 0
            for (b in blocks) when (b) {
                is Block.H -> Text(inline(b.text, sources), style = (if (b.level <= 1) K.t.title1 else if (b.level == 2) K.t.title2 else K.t.bodyStrong).forText(b.text), color = c.ink, modifier = Modifier.semantics { heading() })
                is Block.P -> Text(inline(b.text, sources), style = style.forText(b.text), color = c.ink)
                is Block.Li -> Column(verticalArrangement = Arrangement.spacedBy(Space.x1)) {
                    b.items.forEachIndexed { idx, (t, checked) ->
                        val myIndex = if (checked != null) checkIndex++ else -1
                        Row(verticalAlignment = Alignment.Top) {
                            when {
                                checked != null -> Box(Modifier.padding(top = 3.dp).size(20.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                                    .background(if (checked) c.accentAI else Color.Transparent).border(1.5.dp, if (checked) c.accentAI else c.inkFaint, androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                                    .then(if (onToggle != null) Modifier.clickable(role = androidx.compose.ui.semantics.Role.Checkbox) { onToggle(myIndex, !checked) } else Modifier), contentAlignment = Alignment.Center) {
                                    if (checked) Icon(Lucide.check, null, tint = c.surface, modifier = Modifier.size(14.dp)) }
                                b.ordered -> Text("${idx + 1}.", style = style, color = c.inkSoft, modifier = Modifier.width(24.dp))
                                else -> Box(Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp).size(6.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c.inkSoft))
                            }
                            Spacer(Modifier.width(Space.x2))
                            Text(inline(t, sources), style = style.forText(t), color = if (checked == true) c.inkSoft else c.ink, textDecoration = if (checked == true) TextDecoration.LineThrough else null)
                        }
                    }
                }
                is Block.Quote -> if (b.kind == "clash") app.kairo.core.BriefComposer.parseClash(b.text)?.let { ClashCard(it, onClash) } ?: Unit else Callout(b.kind, b.text, sources, style)
                is Block.Code -> Box(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(c.surfaceAlt).horizontalScroll(rememberScrollState()).padding(Space.x3)) {
                    Text(b.text, style = K.t.mono, color = c.ink) }
                is Block.Table -> MdTable(b, sources)
                is Block.Math -> MathBlock(b.tex)
                Block.Rule -> Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
            }
        }
    }
}

/** A calendar clash, shown once: both events and "Kaunsi rakhun?" with one button per event. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClashCard(k: app.kairo.core.BriefComposer.Clash, onChoose: ((app.kairo.core.BriefComposer.Clash, Boolean) -> Unit)?) {
    val c = K.c
    Column(Modifier.fillMaxWidth().clip(Radii.card).background(c.warningInk.copy(alpha = 0.08f))
        .border(1.dp, c.warningInk.copy(alpha = 0.25f), Radii.card).padding(Space.x4), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.triangleAlert, null, tint = c.warningInk, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(Space.x2))
            Text(app.kairo.l10n.S.briefConflictLine(k.a, k.b, k.at), style = K.t.bodyStrong.forText(k.a + k.b), color = c.ink)
        }
        if (onChoose != null) {
            Text(app.kairo.l10n.S.clashWhich(), style = K.t.body, color = c.inkSoft)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.x2), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                app.kairo.ui.components.KButton(k.a, { onChoose(k, true) }, kind = app.kairo.ui.components.BtnKind.Secondary)
                app.kairo.ui.components.KButton(k.b, { onChoose(k, false) }, kind = app.kairo.ui.components.BtnKind.Secondary)
            }
        }
    }
}

@Composable
private fun Callout(kind: String?, text: String, sources: List<Source>, style: TextStyle) {
    val c = K.c
    val (tint, icon) = when (kind) {
        "warning", "caution" -> c.warningInk to Lucide.triangleAlert
        "tip", "success" -> c.successInk to Lucide.circleCheck
        "danger", "error" -> c.dangerInk to Lucide.circleAlert
        "note", "info" -> c.infoInk to Lucide.info
        null -> c.inkSoft to null
        else -> c.accentAI to Lucide.sparkles
    }
    Row(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.08f)).padding(Space.x3)) {
        if (icon != null) { Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp).padding(top = 2.dp)); Spacer(Modifier.width(Space.x2)) }
        else Box(Modifier.width(3.dp).height(24.dp).background(c.line))
        Text(inline(text, sources), style = style.forText(text), color = c.ink)
    }
}

@Composable
private fun MdTable(t: Block.Table, sources: List<Source>) {
    val c = K.c
    // One fixed width per column, so every row lines up and the header band spans the whole table.
    val widths = t.head.indices.map { i -> val n = (listOf(t.head[i]) + t.rows.map { it.getOrElse(i) { "" } }).maxOf { MdText.strip(it).length }; (n * 9 + 24).coerceIn(80, 220).dp }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).border(1.dp, c.line, androidx.compose.foundation.shape.RoundedCornerShape(12.dp))) {
        // Narrow tables stretch to the full width; wide ones scroll sideways.
        val total = widths.fold(0.dp) { a, b -> a + b }; val scale = if (total < maxWidth) maxWidth / total else 1f
        // Too wide to read side by side (4+ columns that don't fit): one card per row instead, nothing cut off.
        if (MdText.tableAsCards(t.head.size, total.value, maxWidth.value)) { TableCards(t, sources); return@BoxWithConstraints }
        val w = widths.map { it * scale }
        Column(Modifier.horizontalScroll(rememberScrollState()).width(IntrinsicSize.Max)) {
            Row(Modifier.fillMaxWidth().background(c.surfaceAlt)) { t.head.forEachIndexed { i, h -> Text(inline(h, sources), style = K.t.bodyStrong, color = c.ink, modifier = Modifier.width(w[i]).padding(Space.x3)) } }
            t.rows.forEach { r -> Box(Modifier.fillMaxWidth().height(1.dp).background(c.line)); Row { t.head.indices.forEach { i -> val v = r.getOrElse(i) { "" }
                Text(inline(v, sources), style = K.t.body.forText(v), color = c.ink, modifier = Modifier.width(w[i]).padding(Space.x3)) } } }
        }
    }
}

/** A wide table as cards: the first column is the card title, every other column is a "Header: value" line. */
@Composable
private fun TableCards(t: Block.Table, sources: List<Source>) {
    val c = K.c
    Column(Modifier.fillMaxWidth().background(c.surface).padding(Space.x2), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
        t.rows.forEach { r ->
            Column(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(c.surfaceAlt).padding(Space.x3), verticalArrangement = Arrangement.spacedBy(Space.x1)) {
                val first = r.getOrElse(0) { "" }
                Text(inline(first, sources), style = K.t.bodyStrong.forText(first), color = c.ink)
                t.head.indices.drop(1).forEach { i -> val v = r.getOrElse(i) { "" }; if (v.isNotBlank()) Row {
                    Text(MdText.strip(t.head[i]) + ": ", style = K.t.body, color = c.inkSoft)
                    Text(inline(v, sources), style = K.t.body.forText(v), color = c.ink)
                } }
            }
        }
    }
}

/** Display math with the bundled KaTeX (assets/katex). Falls back to Unicode in previews and screenshots. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MathBlock(tex: String) {
    val c = K.c
    if (LocalInspectionMode.current) { Text(MdText.latexToUnicode(tex) ?: tex, style = K.t.body.copy(fontStyle = FontStyle.Italic), color = c.ink); return }
    var h by remember(tex) { mutableIntStateOf(0) }
    Box(Modifier.fillMaxWidth().heightIn(min = 40.dp)) {
        if (h == 0) Skeleton(Modifier.fillMaxWidth().height(40.dp))
        val ink = String.format("#%06X", 0xFFFFFF and c.ink.toArgb())
        AndroidView(factory = { ctx -> WebView(ctx).apply {
            setBackgroundColor(0); settings.javaScriptEnabled = true; settings.allowFileAccess = false; settings.blockNetworkLoads = true
            isVerticalScrollBarEnabled = false
            addJavascriptInterface(object { @android.webkit.JavascriptInterface fun size(px: Int) { post { h = px } } }, "K")
        } }, update = { w ->
            val html = "<html><head><meta name=viewport content='width=device-width'><link rel=stylesheet href='katex/katex.min.css'><script src='katex/katex.min.js'></script>" +
                "<style>body{margin:0;color:$ink;background:transparent;overflow-x:auto}</style></head><body><div id=m></div><script>" +
                "try{katex.render(" + org.json.JSONObject.quote(tex) + ",document.getElementById('m'),{displayMode:true,throwOnError:false})}catch(e){document.getElementById('m').textContent=" + org.json.JSONObject.quote(tex) + "}" +
                "K.size(Math.ceil(document.body.scrollHeight));</script></body></html>"
            if (w.tag != html) { w.tag = html; w.loadDataWithBaseURL("file:///android_asset/", html, "text/html", "utf-8", null) }
        }, modifier = Modifier.fillMaxWidth().height((if (h == 0) 40 else h + 4).dp)) // CSS px == dp with width=device-width
    }
}
