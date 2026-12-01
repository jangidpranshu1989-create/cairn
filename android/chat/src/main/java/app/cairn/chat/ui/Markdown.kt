package app.cairn.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.cairn.chat.data.Source
import app.cairn.chat.data.Art
import app.cairn.chat.data.Chat

/** Markdown for answers: headings, lists, tables, code with copy, quotes, callouts, maths and [n] source chips. */
sealed class MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock()
    data class Para(val text: String) : MdBlock()
    data class Bullet(val indent: Int, val text: String, val task: Boolean? = null) : MdBlock()
    data class Num(val indent: Int, val marker: String, val text: String) : MdBlock()
    data class Table(val head: List<String>, val rows: List<List<String>>) : MdBlock()
    data class Code(val lang: String, val code: String) : MdBlock()
    data class Math(val tex: String) : MdBlock()
    data class Quote(val text: String) : MdBlock()
    object Rule : MdBlock()
}

private val BARE_UI = Regex("^\\{\\s*\"type\"\\s*:")

/** End (exclusive) of the JSON object that starts at s[0], string-aware; -1 while it is still open. */
internal fun jsonEnd(s: CharSequence): Int {
    var depth = 0; var str = false; var esc = false
    for (k in s.indices) {
        val c = s[k]
        if (str) { if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') str = false; continue }
        when (c) { '"' -> str = true; '{' -> depth++; '}' -> if (--depth == 0) return k + 1 }
    }
    return -1
}

private fun cells(l: String) = l.trim().trim('|').split("|").map { it.trim() }

fun parseMd(md: String): List<MdBlock> {
    val out = mutableListOf<MdBlock>()
    val lines = md.replace("\r", "").lines()
    var i = 0
    val para = StringBuilder()
    fun flush() { if (para.isNotBlank()) out += MdBlock.Para(para.toString().trim()); para.clear() }
    while (i < lines.size) {
        val raw0 = lines[i].trimEnd()
        // Weak models sometimes write "## ```ui" — treat it as a plain fence.
        val raw = if (Regex("^\\s*#{1,6}\\s*```").containsMatchIn(raw0)) raw0.trimStart().trimStart('#', ' ') else raw0
        val t = raw.trimStart()
        val indent = ((raw.length - t.length) / 2).coerceAtMost(3)
        when {
            t.startsWith("```") -> {
                flush()
                val lang = t.removePrefix("```").trim().lowercase()
                val body = StringBuilder(); i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) { body.append(lines[i]).append('\n'); i++ }
                out += MdBlock.Code(lang, body.toString().trimEnd('\n'))
            }
            // A widget written as bare JSON (no ```ui fence): draw it instead of showing raw code.
            BARE_UI.containsMatchIn(t) -> {
                flush()
                val sb = StringBuilder(t); var end = jsonEnd(sb)
                while (end < 0 && i + 1 < lines.size) { i++; sb.append('\n').append(lines[i]); end = jsonEnd(sb) }
                if (end < 0) out += MdBlock.Code("ui", sb.toString())
                else {
                    val json = sb.substring(0, end); val rest = sb.substring(end).trim()
                    out += if (isUiSpec(json)) MdBlock.Code("ui", json) else MdBlock.Code("json", json)
                    if (rest.isNotEmpty()) para.append(rest)
                }
            }
            t.startsWith("$$") || t.startsWith("\\[") -> {
                flush()
                val close = if (t.startsWith("$$")) "$$" else "\\]"
                val first = t.removePrefix(if (close == "$$") "$$" else "\\[")
                val body = StringBuilder()
                if (first.trimEnd().endsWith(close) && first.isNotBlank()) body.append(first.trimEnd().removeSuffix(close))
                else {
                    body.append(first); i++
                    while (i < lines.size && !lines[i].trimEnd().endsWith(close)) { body.append('\n').append(lines[i]); i++ }
                    if (i < lines.size) body.append('\n').append(lines[i].trimEnd().removeSuffix(close))
                }
                out += MdBlock.Math(body.toString().trim())
            }
            t.isBlank() -> flush()
            Regex("^#{1,6}\\s").containsMatchIn(t) -> { flush(); out += MdBlock.Heading(t.takeWhile { it == '#' }.length, t.trimStart('#', ' ')) }
            Regex("^(-{3,}|\\*{3,}|_{3,})$").matches(t) -> { flush(); out += MdBlock.Rule }
            t.startsWith("|") && i + 1 < lines.size && Regex("^\\|?\\s*:?-{2,}").containsMatchIn(lines[i + 1].trim()) -> {
                flush()
                val head = cells(t); i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].trim().startsWith("|")) { rows += cells(lines[i]); i++ }
                out += MdBlock.Table(head, rows); continue
            }
            t.startsWith(">") -> {
                flush()
                val q = StringBuilder(t.removePrefix(">").trim())
                while (i + 1 < lines.size && lines[i + 1].trimStart().startsWith(">")) { i++; q.append('\n').append(lines[i].trimStart().removePrefix(">").trim()) }
                out += MdBlock.Quote(q.toString().trim().replace(Regex("^\\[!(NOTE|TIP|WARNING|CAUTION|IMPORTANT)]\\s*", RegexOption.IGNORE_CASE), ""))
            }
            Regex("^[-*•+]\\s+").containsMatchIn(t) -> {
                flush()
                val rest = t.replaceFirst(Regex("^[-*•+]\\s+"), "")
                val task = Regex("^\\[([ xX])]\\s+").find(rest)
                out += if (task != null) MdBlock.Bullet(indent, rest.substring(task.range.last + 1), task.groupValues[1] != " ") else MdBlock.Bullet(indent, rest)
            }
            Regex("^\\d+[.)]\\s+").containsMatchIn(t) -> { flush(); out += MdBlock.Num(indent, t.substringBefore(' '), t.substringAfter(' ')) }
            else -> { if (para.isNotEmpty()) para.append(' '); para.append(t) }
        }
        i++
    }
    flush()
    return out
}

/** Common TeX turned into readable Unicode (Android has no KaTeX). */
fun texToText(s0: String): String {
    var s = s0
    val sym = mapOf("\\times" to "×", "\\cdot" to "·", "\\div" to "÷", "\\pm" to "±", "\\mp" to "∓", "\\leq" to "≤", "\\le" to "≤", "\\geq" to "≥", "\\ge" to "≥",
        "\\neq" to "≠", "\\ne" to "≠", "\\approx" to "≈", "\\equiv" to "≡", "\\infty" to "∞", "\\sum" to "∑", "\\prod" to "∏", "\\int" to "∫", "\\partial" to "∂",
        "\\nabla" to "∇", "\\rightarrow" to "→", "\\to" to "→", "\\leftarrow" to "←", "\\Rightarrow" to "⇒", "\\iff" to "⇔", "\\in" to "∈", "\\notin" to "∉",
        "\\subset" to "⊂", "\\cup" to "∪", "\\cap" to "∩", "\\forall" to "∀", "\\exists" to "∃", "\\alpha" to "α", "\\beta" to "β", "\\gamma" to "γ", "\\delta" to "δ",
        "\\Delta" to "Δ", "\\epsilon" to "ε", "\\theta" to "θ", "\\lambda" to "λ", "\\mu" to "μ", "\\pi" to "π", "\\rho" to "ρ", "\\sigma" to "σ", "\\Sigma" to "Σ",
        "\\tau" to "τ", "\\phi" to "φ", "\\omega" to "ω", "\\Omega" to "Ω", "\\degree" to "°", "\\circ" to "°", "\\ldots" to "…", "\\dots" to "…", "\\quad" to "  ",
        "\\," to " ", "\\;" to " ", "\\!" to "", "\\left" to "", "\\right" to "", "\\displaystyle" to "")
    repeat(3) { s = s.replace(Regex("\\\\[dt]?frac\\{([^{}]*)\\}\\{([^{}]*)\\}")) { m -> "(${m.groupValues[1]})/(${m.groupValues[2]})" } }
    s = s.replace(Regex("\\\\sqrt\\{([^{}]*)\\}")) { "√(${it.groupValues[1]})" }
    s = s.replace(Regex("\\\\(?:text|mathrm|mathbf|operatorname)\\{([^{}]*)\\}")) { it.groupValues[1] }
    sym.entries.sortedByDescending { it.key.length }.forEach { (k, v) -> s = s.replace(Regex(Regex.escape(k) + "(?![A-Za-z])"), Regex.escapeReplacement(v)) }
    val sup = mapOf('0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴', '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹', '+' to '⁺', '-' to '⁻', 'n' to 'ⁿ', 'i' to 'ⁱ')
    val sub = mapOf('0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄', '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉')
    s = s.replace(Regex("\\^\\{([^{}]*)\\}|\\^(.)")) { m -> val v = m.groupValues[1].ifEmpty { m.groupValues[2] }; if (v.all { it in sup }) v.map { sup[it] }.joinToString("") else "^($v)" }
    s = s.replace(Regex("_\\{([^{}]*)\\}|_(\\d)")) { m -> val v = m.groupValues[1].ifEmpty { m.groupValues[2] }; if (v.all { it in sub }) v.map { sub[it] }.joinToString("") else "_($v)" }
    return s.replace("{", "").replace("}", "")
}

private val INLINE = Regex(
    "\\\\\\((.+?)\\\\\\)" +                       // 1 maths \( \)
    "|`([^`]+)`" +                                 // 2 code
    "|\\*\\*(.+?)\\*\\*|__(.+?)__" +               // 3,4 bold
    "|~~(.+?)~~" +                                 // 5 strike
    "|(?<![\\w*])\\*(?!\\s)(.+?)(?<!\\s)\\*(?!\\w)" + // 6 italic
    "|!?\\[([^\\]]+)]\\(((?:https?:|mailto:)[^\\s)]+)\\)" + // 7,8 link
    "|\\[(\\d{1,2}(?:\\s*,\\s*\\d{1,2})*)]" +      // 9 citations
    "|(https?://[^\\s<>()]+[^\\s<>().,;:!?'\"])"     // 10 bare URL
)

fun siteName(url: String) = runCatching { java.net.URI(url).host.orEmpty().removePrefix("www.") }.getOrDefault("")

fun inlineMd(s: String, cites: Map<Int, Source>, link: Color, codeBg: Color, onLink: (String) -> Unit): AnnotatedString = buildAnnotatedString {
    var i = 0
    val linkStyle = TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.Underline))
    for (m in INLINE.findAll(s)) {
        append(s.substring(i, m.range.first))
        val g = m.groupValues
        when {
            g[1].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic, fontFamily = FontFamily.Serif)) { append(texToText(g[1])) }
            g[2].isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg, fontSize = 0.9.em)) { append("\u2009${g[2]}\u2009") }
            g[3].isNotEmpty() || g[4].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(inlineMd(g[3].ifEmpty { g[4] }, cites, link, codeBg, onLink)) }
            g[5].isNotEmpty() -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(g[5]) }
            g[6].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(inlineMd(g[6], cites, link, codeBg, onLink)) }
            g[7].isNotEmpty() -> { val u = g[8]; withLink(LinkAnnotation.Clickable(u, linkStyle) { onLink(u) }) { append(g[7]) } }
            g[9].isNotEmpty() -> {
                val ns = g[9].split(',').mapNotNull { it.trim().toIntOrNull() }
                ns.forEach { n ->
                    val c = cites[n]
                    if (c == null) { if (cites.isEmpty()) append("[$n]") }
                    else {
                        append("\u2009")
                        withLink(LinkAnnotation.Clickable("cite$n", TextLinkStyles(SpanStyle(color = link, background = link.copy(alpha = .14f), fontSize = 0.78.em, fontWeight = FontWeight.Medium))) { onLink(c.url) }) {
                            append("\u2009${siteName(c.url).substringBeforeLast('.').ifBlank { "$n" }.take(18)}\u2009")
                        }
                    }
                }
            }
            g[10].isNotEmpty() -> { val u = g[10]; withLink(LinkAnnotation.Clickable(u, linkStyle) { onLink(u) }) { append(u) } }
        }
        i = m.range.last + 1
    }
    append(s.substring(i))
}

/** While streaming, hide half-written markers on the last line (a lone "**", an open "[") so raw syntax never flashes. */
fun tidyStreaming(md: String): String {
    var s = md.replace(Regex("(\\n|^)[ \\t]*\\*{1,2}$"), "$1").replace(Regex("\\[[^\\]\\n]*$"), "")
    val last = s.substring(s.lastIndexOf('\n') + 1)
    if (Regex("\\*\\*").findAll(last).count() % 2 == 1) s += "**"
    else if (!s.trimStart().startsWith("```") && last.count { it == '`' } % 2 == 1) s += "`"
    return s
}

/** The newest [tail] characters fade in: full ink a few words back, almost clear at the very end (ChatGPT-style). */
fun fadeTail(a: AnnotatedString, tail: Int, color: Color): AnnotatedString {
    if (tail <= 0 || a.isEmpty()) return a
    val n = minOf(tail, a.length); val start = a.length - n
    return AnnotatedString.Builder(a).apply {
        val steps = 6
        for (k in 0 until steps) {
            val from = start + n * k / steps; val to = start + n * (k + 1) / steps
            if (to > from) addStyle(SpanStyle(color = color.copy(alpha = color.alpha * (1f - (k + 1) * 0.13f))), from, to)
        }
    }.toAnnotatedString()
}

@Composable
fun Markdown(md: String, sources: List<Source>, onLink: (String) -> Unit, modifier: Modifier = Modifier, color: Color = C.text, streaming: Boolean = false, fresh: Int = 0) {
    val blocks = remember(md, streaming) { parseMd(if (streaming) tidyStreaming(md) else md) }
    val cites = remember(sources.size) { sources.associateBy { it.n } }
    val link = C.agent; val codeBg = C.surface3
    val body = MaterialTheme.typography.bodyLarge
    val lastIdx = blocks.lastIndex
    var cur = -1
    @Composable fun T(s: String, style: TextStyle = body, c: Color = color, mod: Modifier = Modifier) {
        val base = remember(s, cites, link) { inlineMd(s, cites, link, codeBg, onLink) }
        val tail = if (streaming && cur == lastIdx) fresh else 0
        Text(if (tail > 0) fadeTail(base, tail, c) else base, modifier = mod, style = style, color = c)
    }
    // Text selection is only offered once the answer is complete: a SelectionContainer around
    // text that changes every frame is expensive and can crash when selection spans shrink.
    val content: @Composable () -> Unit = {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            blocks.forEachIndexed { idx, b ->
                cur = idx
                when (b) {
                    is MdBlock.Heading -> T(b.text, if (b.level <= 1) MaterialTheme.typography.titleLarge else if (b.level == 2) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        mod = Modifier.padding(top = if (idx == 0) 0.dp else 6.dp))
                    is MdBlock.Para -> T(b.text)
                    is MdBlock.Bullet -> Row(Modifier.padding(start = (b.indent * 16).dp)) {
                        if (b.task != null) Text(if (b.task) "☑" else "☐", color = if (b.task) C.ok else C.muted, style = body, modifier = Modifier.padding(end = 8.dp))
                        else Box(Modifier.padding(top = 9.dp, end = 10.dp).size(if (b.indent == 0) 5.dp else 4.dp).clip(RoundedCornerShape(50)).background(if (b.indent == 0) C.agent else C.muted))
                        T(b.text, mod = Modifier.weight(1f))
                    }
                    is MdBlock.Num -> Row(Modifier.padding(start = (b.indent * 16).dp)) {
                        Text(b.marker.trimEnd('.', ')'), color = C.agent, style = body.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.widthIn(min = 22.dp))
                        T(b.text, mod = Modifier.weight(1f))
                    }
                    is MdBlock.Table -> MdTable(b) { s, st, m -> T(s, st, mod = m) }
                    is MdBlock.Code -> if (b.lang == "ui" || b.lang == "intelligent-ui" || ((b.lang == "json" || b.lang.isEmpty()) && remember(b.code) { isUiSpec(b.code) })) UiBlock(b.code, streaming) { CodeBlock("json", b.code) } else CodeBlock(b.lang, b.code)
                    is MdBlock.Math -> Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.surface).horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                        Text(remember(b.tex) { texToText(b.tex) }, color = color, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontSize = 17.sp, textAlign = TextAlign.Center)
                    }
                    is MdBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                        Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(C.agent.copy(alpha = .6f))); Spacer(Modifier.width(12.dp))
                        T(b.text, c = C.muted)
                    }
                    MdBlock.Rule -> HorizontalDivider(color = C.line, modifier = Modifier.padding(vertical = 4.dp))
                }
            }
        }
    }
    if (streaming) content() else SelectionContainer { content() }
}

@Composable
private fun MdTable(b: MdBlock.Table, cell: @Composable (String, TextStyle, Modifier) -> Unit) {
    val cols = maxOf(b.head.size, b.rows.maxOfOrNull { it.size } ?: 0)
    val widths = (0 until cols).map { c ->
        val longest = (listOf(b.head.getOrElse(c) { "" }) + b.rows.map { it.getOrElse(c) { "" } }).maxOf { it.replace(Regex("\\[\\d+]|\\*\\*"), "").length }
        (longest * 7.2f + 26f).coerceIn(84f, 230f).dp
    }
    val shape = RoundedCornerShape(14.dp)
    Box(Modifier.fillMaxWidth().clip(shape).border(1.dp, C.line2, shape).background(C.surface)) {
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            Row(Modifier.background(C.surface2)) {
                (0 until cols).forEach { c -> Box(Modifier.width(widths[c]).padding(horizontal = 12.dp, vertical = 10.dp)) {
                    cell(b.head.getOrElse(c) { "" }, MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), Modifier)
                } }
            }
            b.rows.forEach { row ->
                HorizontalDivider(color = C.line, modifier = Modifier.width(widths.fold(0.dp) { a, w -> a + w }))
                Row {
                    (0 until cols).forEach { c -> Box(Modifier.width(widths[c]).padding(horizontal = 12.dp, vertical = 10.dp)) {
                        cell(row.getOrElse(c) { "" }, MaterialTheme.typography.bodyMedium, Modifier)
                    } }
                }
            }
        }
    }
}

private val KEYWORDS = setOf(
    "fun", "val", "var", "class", "object", "interface", "return", "if", "else", "when", "for", "while", "do", "in", "is", "as", "import", "package",
    "private", "public", "protected", "override", "suspend", "data", "enum", "true", "false", "null", "this", "super", "new",
    "function", "const", "let", "async", "await", "export", "default", "from", "def", "self", "None", "True", "False", "lambda", "try", "catch",
    "except", "finally", "throw", "raise", "with", "yield", "static", "void", "int", "string", "bool", "boolean", "float", "double", "long", "char",
    "struct", "impl", "pub", "mut", "match", "use", "fn", "func", "type", "select", "where", "SELECT", "FROM", "WHERE", "INSERT", "UPDATE", "DELETE",
    "CREATE", "TABLE", "JOIN", "ON", "AND", "OR", "NOT", "echo", "then", "fi", "print", "elif", "include", "using", "namespace", "std",
)
private val TOKEN = Regex("(//[^\\n]*|#(?![!{])[^\\n]*|/\\*[\\s\\S]*?\\*/)|(\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|`[^`]*`)|(\\b\\d+(?:\\.\\d+)?\\b)|(\\b[A-Za-z_][A-Za-z0-9_]*\\b)(\\s*\\()?")

fun highlight(code: String, lang: String, kw: Color, str: Color, num: Color, com: Color, fn: Color): AnnotatedString = buildAnnotatedString {
    val hashComments = lang in setOf("python", "py", "bash", "sh", "shell", "ruby", "rb", "yaml", "yml", "toml", "r", "") || lang.isBlank()
    var i = 0
    for (m in TOKEN.findAll(code)) {
        append(code.substring(i, m.range.first))
        val v = m.value
        when {
            m.groups[1] != null -> if (v.startsWith("#") && !hashComments) append(v) else withStyle(SpanStyle(color = com)) { append(v) }
            m.groups[2] != null -> withStyle(SpanStyle(color = str)) { append(v) }
            m.groups[3] != null -> withStyle(SpanStyle(color = num)) { append(v) }
            m.groups[4] != null -> {
                val w = m.groupValues[4]
                when {
                    w in KEYWORDS -> withStyle(SpanStyle(color = kw, fontWeight = FontWeight.Medium)) { append(w) }
                    m.groups[5] != null || w.firstOrNull()?.isUpperCase() == true -> withStyle(SpanStyle(color = fn)) { append(w) }
                    else -> append(w)
                }
                m.groups[5]?.let { append(it.value) }
            }
        }
        i = m.range.last + 1
    }
    append(code.substring(i))
}

@Composable
fun CodeBlock(lang: String, code: String, maxHeight: Boolean = false, preview: Boolean = true) {
    val ctx = LocalContext.current
    val dark = C.dark
    val kw = if (dark) Color(0xFFC792EA) else Color(0xFF7A3E9D); val str = if (dark) Color(0xFFA5D6A7) else Color(0xFF2E7D32)
    val num = if (dark) Color(0xFFF2B880) else Color(0xFFB55A00); val com = C.faint; val fn = if (dark) Color(0xFF82AAFF) else Color(0xFF1F5FBF)
    val hl = remember(code, lang, dark) { if (code.length > 30_000) AnnotatedString(code) else highlight(code, lang, kw, str, num, com, fn) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { kotlinx.coroutines.delay(1600); copied = false } }
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(if (dark) Color(0xFF111215) else Color(0xFFF3F4F6)).border(1.dp, C.line, shape)) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp).height(38.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.Code, null, Modifier.size(14.dp), tint = C.faint); Spacer(Modifier.width(8.dp))
            Text(lang.ifBlank { "code" }, color = C.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            // Web code (HTML, SVG, React) can run right here, like an artifact.
            val runType = if (preview) previewType(lang, code) else null
            if (runType != null) Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                Chat.openArt = Art("inline_" + code.hashCode().toUInt().toString(16), 1, runType, previewTitle(code, runType), if (runType == "react") "jsx" else runType, code)
            }.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Eye, null, Modifier.size(14.dp), tint = C.agent); Spacer(Modifier.width(6.dp))
                Text("Preview", color = C.agent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable { copyText(ctx, code); copied = true }.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (copied) Ic.Check else Ic.Copy, null, Modifier.size(14.dp), tint = if (copied) C.ok else C.muted); Spacer(Modifier.width(6.dp))
                Text(if (copied) "Copied" else "Copy", color = if (copied) C.ok else C.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
        HorizontalDivider(color = C.line)
        Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(14.dp)) {
            Text(hl, color = C.text, fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, lineHeight = 19.sp, softWrap = false)
        }
    }
}

/** Which artifact type a fenced block can be previewed as, or null when it isn't runnable on its own. */
fun previewType(lang: String, code: String): String? {
    val l = lang.lowercase().trim()
    return when {
        l in setOf("html", "htm") || (l.isBlank() && Regex("(?i)<!doctype html|<html").containsMatchIn(code)) -> "html"
        (l == "svg" || l == "xml") && code.contains("<svg", ignoreCase = true) -> "svg"
        l in setOf("jsx", "tsx", "react") && Regex("return\\s*\\(?\\s*<").containsMatchIn(code) -> "react"
        l == "mermaid" -> "mermaid"
        else -> null
    }
}

private fun previewTitle(code: String, type: String): String =
    Regex("(?i)<title>([^<]{2,80})</title>").find(code)?.groupValues?.get(1)?.trim()
        ?: when (type) { "svg" -> "SVG preview"; "react" -> "React preview"; "mermaid" -> "Diagram"; else -> "Web preview" }
