package app.cairn.chat.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cairn.chat.data.Api
import app.cairn.chat.data.Chat
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Intelligent UI: the model writes a ```ui block with one JSON object and Cairn draws it natively inside the answer
 * (calculator, chart, compare, checklist, steps, quiz, stats, choices). Everything reacts on-device, no extra model call.
 */
@Composable
fun UiBlock(json: String, streaming: Boolean, fallback: @Composable () -> Unit) {
    val raw = remember(json) { runCatching { JSONObject(json.trim()) }.getOrNull() }
    if (raw == null) { if (streaming) UiPlaceholder() else fallback(); return }
    val spec = remember(raw) { normalizeUiSpec(raw) }
    if (spec == null) { fallback(); return }
    val type = spec.optString("type")
    val shape = RoundedCornerShape(20.dp)
    // Enter once: fade up (like ChatGPT's widgets), then stay put while the answer keeps streaming around it.
    val still = androidx.compose.ui.platform.LocalInspectionMode.current
    val shown = remember(json) { androidx.compose.animation.core.Animatable(if (still) 1f else 0f) }
    LaunchedEffect(json) { shown.animateTo(1f, tween(420, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    val card = Modifier.fillMaxWidth().glass(shape).padding(16.dp)
    Column(if (still) card else Modifier.graphicsLayer { alpha = shown.value; translationY = (1f - shown.value) * 24f }.then(card).animateContentSize(tween(180)),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val title = spec.optString("title").ifBlank { spec.optString("prompt") }
        if (title.isNotBlank() && type != "choices") Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(C.agentSoft), contentAlignment = Alignment.Center) {
                Icon(iconFor(type), null, Modifier.size(15.dp), tint = C.agent)
            }
            Spacer(Modifier.width(10.dp))
            Text(title, color = C.text, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        when (type) {
            "calculator" -> UiCalculator(spec)
            "chart" -> UiChart(spec)
            "compare" -> UiCompare(spec)
            "checklist" -> UiChecklist(spec, json)
            "steps" -> UiSteps(spec)
            "quiz" -> UiQuiz(spec, json)
            "stats" -> UiStats(spec)
            "choices" -> UiChoices(spec)
            "recipe" -> UiRecipe(spec)
            "places" -> UiPlaces(spec)
            "cards", "carousel" -> UiCards(spec)
            "timeline" -> UiTimeline(spec)
            "table" -> UiTable(spec)
            "flashcards" -> UiFlashcards(spec)
            "form" -> UiForm(spec)
            "game" -> UiGame(spec)
            "formulas" -> UiFormulas(spec, json)
            "match" -> UiMatch(spec, json)
            "order" -> UiOrder(spec, json)
            "mindmap" -> UiMindmap(spec, json)
            "fill" -> UiFill(spec, json)
        }
    }
}

private val UI_TYPES = setOf("calculator", "chart", "compare", "checklist", "steps", "quiz", "stats", "choices",
    "recipe", "places", "cards", "carousel", "timeline", "table", "flashcards", "form", "game",
    "formulas", "match", "order", "mindmap", "fill")

private val GAME_ALIAS = Regex("^(tictactoe|tictac|noughtsandcrosses|xo|xogame|zerokata|zerokaata|zerokatta|zerocross)$")

/** Same rules as the server's normalizeSpec(): invented names for a widget ("tic-tac-toe") map to the real one; null = not a widget. */
fun normalizeUiSpec(s: JSONObject): JSONObject? {
    val raw = s.optString("type").lowercase(); val flat = raw.replace(Regex("[^a-z]"), "")
    if (GAME_ALIAS.matches(flat)) return JSONObject().put("type", "game").put("game", "tictactoe")
        .put("title", s.optString("title").ifBlank { "Tic-tac-toe" })
        .put("you", if (s.optString("player").ifBlank { s.optString("you") }.equals("O", true)) "O" else "X")
        .put("level", s.optString("level").ifBlank { "medium" })
    if (raw == "game") return if (GAME_ALIAS.matches(s.optString("game", "tictactoe").lowercase().replace(Regex("[^a-z]"), ""))) JSONObject(s.toString()).put("game", "tictactoe") else null
    return if (raw in UI_TYPES) JSONObject(s.toString()).put("type", raw) else null
}

/** True when a ```json block is really a widget spec, so Markdown draws it instead of showing raw JSON. */
fun isUiSpec(body: String): Boolean = body.trim().let { t -> t.startsWith("{") && runCatching { normalizeUiSpec(JSONObject(t)) != null }.getOrDefault(false) }

private fun iconFor(type: String) = when (type) {
    "calculator" -> Ic.Tune; "chart" -> Ic.TrendingUp; "compare" -> Ic.Sheet; "checklist" -> Ic.Check; "steps" -> Ic.CornerDownRight
    "quiz" -> Ic.QuestionAnswer; "stats" -> Ic.Zap; "recipe" -> Ic.Check; "places" -> Ic.Globe; "table" -> Ic.Sheet
    "timeline" -> Ic.CornerDownRight; "flashcards" -> Ic.Lightbulb; "form" -> Ic.Edit; "game" -> Ic.Zap
    "formulas" -> Ic.Type; "match" -> Ic.Link; "order" -> Ic.CornerDownRight; "mindmap" -> Ic.Brain; "fill" -> Ic.Edit; else -> Ic.Sparkle
}

@Composable
private fun UiPlaceholder() {
    val shape = RoundedCornerShape(18.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(C.surface).border(1.dp, C.line2, shape).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Ic.Sparkle, null, Modifier.size(16.dp), tint = C.agent); Spacer(Modifier.width(10.dp))
        Text("Building an interactive view…", color = C.muted, fontSize = 13.5.sp)
    }
}

private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).mapNotNull { i ->
    when (val v = opt(i)) { is String -> v; is JSONObject -> v.optString("text").ifBlank { v.optString("title") }; null -> null; else -> v.toString() }.takeIf { !it.isNullOrBlank() }
}
private fun JSONArray?.doubles(): List<Double> = if (this == null) emptyList() else (0 until length()).map { optDouble(it, 0.0).let { d -> if (d.isNaN()) 0.0 else d } }

private val PALETTE get() = listOf(C.agent, Color(0xFF14B8A6), Color(0xFFF59E0B), Color(0xFFEF4444), Color(0xFF8B5CF6), Color(0xFF22C55E), Color(0xFFEC4899))

/** Number formatting: Indian grouping for rupees, otherwise US; whole numbers for big values. */
fun fmtNum(v: Double, decimals: Int? = null, prefix: String = "", suffix: String = ""): String {
    if (v.isNaN() || v.isInfinite()) return "—"
    val d = decimals ?: if (abs(v) >= 100 || v == v.roundToInt().toDouble()) 0 else 2
    val nf = NumberFormat.getNumberInstance(if (prefix.contains('₹') || suffix.contains("₹")) Locale("en", "IN") else Locale.US)
    nf.maximumFractionDigits = d; nf.minimumFractionDigits = 0
    val sep = if (suffix.isNotEmpty() && suffix.first().isLetter()) " " else ""
    return prefix + nf.format(v) + sep + suffix
}

// ---------- Calculator ----------

@Composable
private fun UiCalculator(spec: JSONObject) {
    val inputs = remember(spec) { spec.optJSONArray("inputs").objects().filter { it.optString("id").isNotBlank() } }
    val outputs = remember(spec) { spec.optJSONArray("outputs").objects() }
    val values = remember(spec) { mutableStateMapOf<String, Double>().apply { inputs.forEach { put(it.optString("id"), it.optDouble("value", it.optDouble("min", 0.0))) } } }
    inputs.forEach { inp ->
        val id = inp.optString("id")
        val v0 = inp.optDouble("value", 0.0)
        val min = inp.optDouble("min", 0.0).takeIf { !it.isNaN() } ?: 0.0
        val max = inp.optDouble("max", max(v0 * 4, min + 10)).takeIf { !it.isNaN() && it > min } ?: (min + 10)
        val step = inp.optDouble("step", 0.0).takeIf { !it.isNaN() && it > 0 } ?: ((max - min) / 100)
        val v = values[id] ?: v0
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(inp.optString("label", id), color = C.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text(fmtNum(v, if (step < 1) (if (step < 0.1) 2 else 1) else 0, inp.optString("prefix"), inp.optString("suffix")), color = C.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Slider(value = v.toFloat().coerceIn(min.toFloat(), max.toFloat()), onValueChange = { f ->
                val snapped = min + ((f - min) / step).roundToInt() * step
                values[id] = (snapped.coerceIn(min, max) * 1e6).roundToInt() / 1e6
            }, valueRange = min.toFloat()..max.toFloat(), colors = SliderDefaults.colors(thumbColor = C.agent, activeTrackColor = C.agent, inactiveTrackColor = C.surface3),
                modifier = Modifier.height(34.dp))
        }
    }
    if (outputs.isNotEmpty()) {
        val shape = RoundedCornerShape(14.dp)
        Column(Modifier.fillMaxWidth().clip(shape).background(C.surface2).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            outputs.forEach { o ->
                val res = remember(values.toMap(), o) { runCatching { Expr.eval(o.optString("expr"), values) }.getOrDefault(Double.NaN) }
                val dec = if (o.has("decimals")) o.optInt("decimals") else null
                if (o.optBoolean("big")) Column {
                    Text(o.optString("label"), color = C.muted, fontSize = 12.5.sp)
                    Text(fmtNum(res, dec, o.optString("prefix"), o.optString("suffix")), color = C.agent, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.headlineSmall)
                } else Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(o.optString("label"), color = C.muted, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                    Text(fmtNum(res, dec, o.optString("prefix"), o.optString("suffix")), color = C.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Tiny safe arithmetic evaluator for calculator outputs: + - * / % ^, parentheses, variables and a few functions. */
object Expr {
    fun eval(src: String, vars: Map<String, Double>): Double = P(src.replace("**", "^").replace("×", "*").replace("÷", "/"), vars).run()
    private class P(val s: String, val vars: Map<String, Double>) {
        var i = 0
        fun run(): Double { val v = expr(); ws(); require(i >= s.length) { "Unexpected '${s[i]}'" }; return v }
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun eat(c: Char): Boolean { ws(); if (i < s.length && s[i] == c) { i++; return true }; return false }
        fun expr(): Double { var v = term(); while (true) { v = if (eat('+')) v + term() else if (eat('-')) v - term() else return v } }
        fun term(): Double { var v = unary(); while (true) { v = if (eat('*')) v * unary() else if (eat('/')) v / unary() else if (eat('%')) v % unary() else return v } }
        fun unary(): Double = if (eat('-')) -unary() else if (eat('+')) unary() else power()
        fun power(): Double { val b = atom(); return if (eat('^')) b.pow(unary()) else b }
        fun atom(): Double {
            ws()
            if (eat('(')) { val v = expr(); require(eat(')')) { "Missing )" }; return v }
            val st = i
            if (i < s.length && (s[i].isDigit() || s[i] == '.')) {
                while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                if (i < s.length && (s[i] == 'e' || s[i] == 'E') && i + 1 < s.length && (s[i + 1].isDigit() || s[i + 1] == '-' || s[i + 1] == '+')) { i += 2; while (i < s.length && s[i].isDigit()) i++ }
                return s.substring(st, i).toDouble()
            }
            while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_')) i++
            val name = s.substring(st, i)
            require(name.isNotEmpty()) { "Bad expression" }
            if (eat('(')) {
                val args = mutableListOf<Double>()
                if (!eat(')')) { do { args += expr() } while (eat(',')); require(eat(')')) { "Missing )" } }
                val a = args.getOrElse(0) { 0.0 }
                return when (name.lowercase()) {
                    "min" -> args.minOrNull() ?: 0.0; "max" -> args.maxOrNull() ?: 0.0
                    "round" -> if (args.size > 1) (a * 10.0.pow(args[1])).let { Math.round(it) / 10.0.pow(args[1]) } else Math.round(a).toDouble()
                    "floor" -> kotlin.math.floor(a); "ceil" -> kotlin.math.ceil(a); "abs" -> abs(a); "sqrt" -> kotlin.math.sqrt(a)
                    "pow" -> a.pow(args.getOrElse(1) { 1.0 }); "log", "log10" -> kotlin.math.log10(a); "ln" -> kotlin.math.ln(a); "exp" -> kotlin.math.exp(a)
                    "sin" -> kotlin.math.sin(a); "cos" -> kotlin.math.cos(a); "tan" -> kotlin.math.tan(a)
                    "asin" -> kotlin.math.asin(a); "acos" -> kotlin.math.acos(a); "atan" -> kotlin.math.atan(a); "atan2" -> kotlin.math.atan2(a, args.getOrElse(1) { 1.0 })
                    "sind" -> kotlin.math.sin(Math.toRadians(a)); "cosd" -> kotlin.math.cos(Math.toRadians(a)); "tand" -> kotlin.math.tan(Math.toRadians(a))
                    "asind" -> Math.toDegrees(kotlin.math.asin(a)); "acosd" -> Math.toDegrees(kotlin.math.acos(a)); "atand" -> Math.toDegrees(kotlin.math.atan(a))
                    "rad" -> Math.toRadians(a); "deg" -> Math.toDegrees(a); "cbrt" -> kotlin.math.cbrt(a); "hypot" -> kotlin.math.hypot(a, args.getOrElse(1) { 0.0 }); "sign" -> kotlin.math.sign(a)
                    else -> error("Unknown function $name")
                }
            }
            return when (name) { "pi", "PI" -> Math.PI; "e", "E" -> Math.E; else -> vars[name] ?: error("Unknown value $name") }
        }
    }
}

// ---------- Chart ----------

@Composable
private fun UiChart(spec: JSONObject) {
    val labels = remember(spec) { spec.optJSONArray("labels").strings() }
    val series = remember(spec) {
        spec.optJSONArray("series").objects().map { it.optString("name") to it.optJSONArray("values").doubles() }
            .ifEmpty { listOf("" to spec.optJSONArray("values").doubles()) }.filter { it.second.isNotEmpty() }
    }
    if (series.isEmpty()) return
    val kind = spec.optString("kind", spec.optString("chart", "bar")).lowercase()
    val unit = spec.optString("unit")
    val colors = PALETTE
    val grow = 1f
    val line = C.line2; val faint = C.faint
    if (kind == "pie" || kind == "donut") {
        val vals = series.first().second
        val total = vals.sum().takeIf { it > 0 } ?: 1.0
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(120.dp)) {
                var start = -90f
                vals.forEachIndexed { i, v ->
                    val sweep = (v / total * 360f).toFloat() * grow
                    drawArc(colors[i % colors.size], start, sweep, false, style = Stroke(width = size.minDimension * .22f, cap = StrokeCap.Butt),
                        topLeft = Offset(size.minDimension * .11f, size.minDimension * .11f), size = Size(size.minDimension * .78f, size.minDimension * .78f))
                    start += sweep
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                vals.forEachIndexed { i, v ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(colors[i % colors.size])); Spacer(Modifier.width(8.dp))
                        Text(labels.getOrElse(i) { "#${i + 1}" }, color = C.text, fontSize = 13.sp, modifier = Modifier.weight(1f, false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(6.dp))
                        Text("${(v / total * 100).roundToInt()}%", color = C.muted, fontSize = 12.5.sp)
                    }
                }
            }
        }
        return
    }
    val maxV = series.maxOf { it.second.maxOrNull() ?: 0.0 }.takeIf { it > 0 } ?: 1.0
    val minV = minOf(0.0, series.minOf { it.second.minOrNull() ?: 0.0 })
    val n = maxOf(labels.size, series.maxOf { it.second.size })
    Column {
        Row {
            Column(Modifier.height(150.dp).padding(end = 6.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text(fmtNum(maxV, null, "", unit), color = faint, fontSize = 10.sp)
                Text(fmtNum((maxV + minV) / 2, null), color = faint, fontSize = 10.sp)
                Text(fmtNum(minV, null), color = faint, fontSize = 10.sp)
            }
            Canvas(Modifier.weight(1f).height(150.dp)) {
                val h = size.height; val w = size.width
                for (k in 0..2) drawLine(line, Offset(0f, h * k / 2f), Offset(w, h * k / 2f), strokeWidth = 1f)
                val span = (maxV - minV).takeIf { it > 0 } ?: 1.0
                fun y(v: Double) = (h - ((v - minV) / span * h) * grow).toFloat()
                val slot = w / n
                if (kind == "line" || kind == "area") {
                    series.forEachIndexed { si, (_, vals) ->
                        val c = colors[si % colors.size]
                        val path = Path()
                        vals.forEachIndexed { i, v -> val x = slot * i + slot / 2; if (i == 0) path.moveTo(x, y(v)) else path.lineTo(x, y(v)) }
                        drawPath(path, c, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
                        vals.forEachIndexed { i, v -> drawCircle(c, 3.5.dp.toPx(), Offset(slot * i + slot / 2, y(v))) }
                    }
                } else {
                    val group = slot * .7f; val bw = group / series.size
                    series.forEachIndexed { si, (_, vals) ->
                        vals.forEachIndexed { i, v ->
                            val x = slot * i + (slot - group) / 2 + bw * si
                            val top = y(maxOf(v, 0.0)); val bottom = y(minOf(v, 0.0).coerceAtLeast(minV))
                            drawRoundRect(colors[si % colors.size], Offset(x + bw * .08f, minOf(top, bottom)), Size(bw * .84f, abs(bottom - top).coerceAtLeast(1f)),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx(), 4.dp.toPx()))
                        }
                    }
                }
            }
        }
        Row(Modifier.padding(start = 34.dp, top = 6.dp)) {
            (0 until n).forEach { i -> Text(labels.getOrElse(i) { "" }, color = C.muted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
        if (series.size > 1 || series.first().first.isNotBlank()) Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            series.forEachIndexed { si, (name, vals) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(colors[si % colors.size])); Spacer(Modifier.width(6.dp))
                    Text(name.ifBlank { "Series ${si + 1}" } + if (series.size == 1 && vals.size <= 1) "" else "", color = C.muted, fontSize = 12.sp)
                }
            }
        }
    }
}

// ---------- Compare ----------

@Composable
private fun UiCompare(spec: JSONObject) {
    val items = remember(spec) { spec.optJSONArray("items").objects() }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items.forEachIndexed { i, it ->
            val shape = RoundedCornerShape(14.dp)
            Column(Modifier.width(if (items.size <= 2) 232.dp else 214.dp).clip(shape).background(C.surface2).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(it.optString("name"), color = C.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                it.optString("tag").takeIf { t -> t.isNotBlank() }?.let { t ->
                    Text(t, color = PALETTE[i % PALETTE.size], fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(PALETTE[i % PALETTE.size].copy(alpha = .12f)).padding(horizontal = 8.dp, vertical = 3.dp))
                }
                it.optString("price").takeIf { p -> p.isNotBlank() }?.let { p -> Text(p, color = C.text, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
                it.optJSONArray("points").strings().forEach { p -> Line("•", C.faint, p) }
                it.optJSONArray("pros").strings().forEach { p -> Line("+", C.ok, p) }
                it.optJSONArray("cons").strings().forEach { p -> Line("–", C.err, p) }
            }
        }
    }
    spec.optString("verdict").takeIf { it.isNotBlank() }?.let { v ->
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.agentSoft).padding(12.dp)) {
            Icon(Ic.Lightbulb, null, Modifier.size(16.dp).padding(top = 1.dp), tint = C.agent); Spacer(Modifier.width(8.dp))
            Text(v, color = C.text, fontSize = 13.5.sp, lineHeight = 19.sp)
        }
    }
}

@Composable
private fun Line(mark: String, c: Color, text: String) = Row {
    Text(mark, color = c, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(14.dp))
    Text(text, color = C.text, fontSize = 13.sp, lineHeight = 18.sp)
}

// ---------- Checklist ----------

@Composable
private fun UiChecklist(spec: JSONObject, key: String) {
    val items = remember(spec) { spec.optJSONArray("items").strings() }
    val done = remember(key) { mutableStateListOf<Int>() }
    Text("${done.size} of ${items.size} done", color = C.muted, fontSize = 12.sp)
    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(C.surface3)) {
        Box(Modifier.fillMaxWidth(if (items.isEmpty()) 0f else done.size / items.size.toFloat()).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(C.ok))
    }
    Column {
        items.forEachIndexed { i, t ->
            val on = i in done
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { if (on) done.remove(i) else done.add(i) }.padding(vertical = 9.dp, horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(20.dp).clip(RoundedCornerShape(6.dp)).background(if (on) C.ok else Color.Transparent).border(1.5.dp, if (on) C.ok else C.line2, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                    if (on) Icon(Ic.Check, null, Modifier.size(13.dp), tint = Color.White)
                }
                Spacer(Modifier.width(12.dp))
                Text(t, color = if (on) C.faint else C.text, fontSize = 14.5.sp, textDecoration = if (on) androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
            }
        }
    }
}

// ---------- Steps ----------

@Composable
private fun UiSteps(spec: JSONObject) {
    val items = remember(spec) { spec.optJSONArray("items").let { a -> a.objects().ifEmpty { a.strings().map { JSONObject().put("title", it) } } } }
    Column {
        items.forEachIndexed { i, s ->
            Row(Modifier.height(IntrinsicSize.Min)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(24.dp).clip(CircleShape).background(C.agentSoft), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", color = C.agent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (i < items.lastIndex) Box(Modifier.width(2.dp).weight(1f).background(C.line2))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f).padding(bottom = if (i < items.lastIndex) 14.dp else 0.dp, top = 2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(s.optString("title"), color = C.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, false))
                        s.optString("time").takeIf { it.isNotBlank() }?.let { t -> Spacer(Modifier.width(8.dp)); Text(t, color = C.muted, fontSize = 11.5.sp, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(C.surface2).padding(horizontal = 7.dp, vertical = 2.dp)) }
                    }
                    s.optString("detail").takeIf { it.isNotBlank() }?.let { d -> Text(d, color = C.muted, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 2.dp)) }
                }
            }
        }
    }
}

// ---------- Quiz ----------

@Composable
private fun UiQuiz(spec: JSONObject, key: String) {
    val qs = remember(spec) { spec.optJSONArray("questions").objects() }
    val picked = remember(key) { mutableStateMapOf<Int, Int>() }
    qs.forEachIndexed { qi, q ->
        val opts = q.optJSONArray("options").strings()
        val ans = q.optInt("answer", -1)
        val my = picked[qi]
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${qi + 1}. ${q.optString("q").ifBlank { q.optString("question") }}", color = C.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp)
            opts.forEachIndexed { oi, o ->
                val state = when { my == null -> 0; oi == ans -> 1; oi == my -> 2; else -> 3 }
                val c = when (state) { 1 -> C.ok; 2 -> C.err; else -> C.line2 }
                val shape = RoundedCornerShape(12.dp)
                Row(Modifier.fillMaxWidth().clip(shape).background(if (state == 1) C.ok.copy(alpha = .1f) else if (state == 2) C.err.copy(alpha = .1f) else C.surface2)
                    .border(1.dp, if (state == 0 || state == 3) Color.Transparent else c, shape).clickable(enabled = my == null) { picked[qi] = oi }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(('A' + oi).toString(), color = if (state == 1 || state == 2) c else C.muted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(20.dp))
                    Text(o, color = if (state == 3) C.faint else C.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    if (state == 1) Icon(Ic.Check, null, Modifier.size(16.dp), tint = C.ok)
                }
            }
            if (my != null) q.optString("explain").takeIf { it.isNotBlank() }?.let { Text(it, color = C.muted, fontSize = 13.sp, lineHeight = 18.sp) }
        }
    }
    if (qs.isNotEmpty() && picked.size == qs.size) {
        val score = qs.indices.count { picked[it] == qs[it].optInt("answer", -1) }
        Text("Score: $score / ${qs.size}", color = C.agent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ---------- Stats ----------

@Composable
private fun UiStats(spec: JSONObject) {
    val items = remember(spec) { spec.optJSONArray("items").objects() }
    items.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { s ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(C.surface2).padding(12.dp)) {
                    Text(s.optString("label"), color = C.muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(s.optString("value"), color = C.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    s.optString("note").takeIf { it.isNotBlank() }?.let { Text(it, color = C.faint, fontSize = 11.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

// ---------- Choices ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UiChoices(spec: JSONObject) {
    val opts = remember(spec) { spec.optJSONArray("options").strings() }
    var sent by remember(spec) { mutableStateOf<String?>(null) }
    spec.optString("prompt").ifBlank { spec.optString("title") }.takeIf { it.isNotBlank() }?.let {
        Text(it, color = C.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        opts.forEach { o ->
            val on = sent == o
            val shape = RoundedCornerShape(14.dp)
            Text(o, color = if (on) C.accentInk else C.text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(shape).background(if (on) C.agent else C.surface2).border(1.dp, if (on) C.agent else C.line2, shape)
                    .clickable(enabled = sent == null && !Chat.busy) { sent = o; Chat.send(o) }.padding(horizontal = 14.dp, vertical = 9.dp))
        }
    }
}

// ---------- Intelligent UI 2.0: recipe, places, cards, timeline, table, flashcards, form ----------

/** Rows that slide in one after another (0.42 s each, staggered), like ChatGPT's intelligent UI. */
@Composable
private fun Stagger(i: Int, content: @Composable () -> Unit) {
    val still = androidx.compose.ui.platform.LocalInspectionMode.current
    val a = remember { androidx.compose.animation.core.Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(60L * minOf(i, 10)); a.animateTo(1f, tween(420, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    Box(if (still) Modifier else Modifier.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 14f }) { content() }
}

private fun qtyText(q: Double): String {
    val r = if (q >= 10) kotlin.math.round(q) else kotlin.math.round(q * 4) / 4
    val w = kotlin.math.floor(r).toInt(); val f = r - w
    val fr = when { abs(f - .25) < .01 -> "¼"; abs(f - .5) < .01 -> "½"; abs(f - .75) < .01 -> "¾"; f > .01 -> String.format(Locale.US, "%.2f", f).trimEnd('0').removePrefix("0"); else -> "" }
    return if (w == 0 && fr.isNotEmpty()) fr else if (fr.isEmpty()) "$w" else "$w $fr"
}

@Composable
private fun UiRecipe(spec: JSONObject) {
    val base = max(1, spec.optInt("servings", 2)); var n by remember(spec) { mutableIntStateOf(base) }
    val ings = remember(spec) { spec.optJSONArray("ingredients").let { a -> a.objects().ifEmpty { a.strings().map { JSONObject().put("item", it) } } } }
    val steps = remember(spec) { spec.optJSONArray("steps").strings() }
    val got = remember(spec) { mutableStateListOf<Int>() }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        spec.optString("time").takeIf { it.isNotBlank() }?.let { Text(it, color = C.muted, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(C.surface2).padding(horizontal = 8.dp, vertical = 3.dp)) }
        Spacer(Modifier.weight(1f))
        Row(Modifier.clip(CircleShape).background(C.surface2), verticalAlignment = Alignment.CenterVertically) {
            Text("−", color = C.text, fontSize = 18.sp, modifier = Modifier.clickable { if (n > 1) { n--; haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) } }.padding(horizontal = 14.dp, vertical = 4.dp))
            Text("$n serving${if (n > 1) "s" else ""}", color = C.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text("+", color = C.text, fontSize = 18.sp, modifier = Modifier.clickable { if (n < 50) { n++; haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) } }.padding(horizontal = 14.dp, vertical = 4.dp))
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        ings.forEachIndexed { k, x ->
            Stagger(k) {
                val on = k in got
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { if (on) got.remove(k) else got.add(k) }.padding(vertical = 7.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(18.dp).clip(RoundedCornerShape(5.dp)).background(if (on) C.agent else Color.Transparent).border(1.5.dp, if (on) C.agent else C.line2, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
                        if (on) Icon(Ic.Check, null, Modifier.size(12.dp), tint = Color.White)
                    }
                    Spacer(Modifier.width(10.dp))
                    val q = if (x.has("qty") || x.has("amount")) x.optDouble("qty", x.optDouble("amount")).takeIf { !it.isNaN() } else null
                    val qt = q?.let { qtyText(it * n / base) }.orEmpty()
                    Text(buildString { if (qt.isNotEmpty()) append("$qt "); x.optString("unit").takeIf { it.isNotBlank() }?.let { append("$it ") }; append(x.optString("item").ifBlank { x.optString("name") }) },
                        color = if (on) C.faint else C.text, fontSize = 14.sp)
                }
            }
        }
    }
    if (steps.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        steps.forEachIndexed { k, t ->
            Stagger(ings.size + k) {
                Row {
                    Text("${k + 1}", color = C.agent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.widthIn(min = 22.dp))
                    Text(t, color = C.text, fontSize = 14.sp, lineHeight = 20.sp)
                }
            }
        }
    }
}

@Composable
private fun RailCard(k: Int, img: String, onClick: (() -> Unit)?, body: @Composable ColumnScope.() -> Unit) {
    Stagger(k) {
        val shape = RoundedCornerShape(16.dp)
        Column(Modifier.width(220.dp).clip(shape).background(C.surface2).border(1.dp, C.line, shape).then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)) {
            if (img.startsWith("http") || img.startsWith("blob/")) NetImage(Api.abs(img), Modifier.fillMaxWidth().height(124.dp).background(C.surface3), placeholder = { ShimmerBox() })
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp), content = body)
        }
    }
}

@Composable
private fun UiPlaces(spec: JSONObject) {
    val ctx = LocalContext.current
    val items = remember(spec) { spec.optJSONArray("items").objects() }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items.forEachIndexed { k, x ->
            val q = java.net.URLEncoder.encode(listOf(x.optString("name"), x.optString("area").ifBlank { x.optString("city") }).filter { it.isNotBlank() }.joinToString(", "), "UTF-8")
            RailCard(k, x.optString("img"), { openLink(ctx, "https://www.google.com/maps/search/?api=1&query=$q") }) {
                Text(x.optString("name"), color = C.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                x.optString("area").takeIf { it.isNotBlank() }?.let { Text(it, color = C.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (x.has("rating")) Text("★ ${x.optString("rating")}", color = C.warn, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    x.optString("price").takeIf { it.isNotBlank() }?.let { Text(it, color = C.muted, fontSize = 12.sp) }
                }
                x.optString("note").takeIf { it.isNotBlank() }?.let { Text(it, color = C.muted, fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                Text("Open in Maps", color = C.agent, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun UiCards(spec: JSONObject) {
    val ctx = LocalContext.current
    val items = remember(spec) { spec.optJSONArray("items").objects() }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items.forEachIndexed { k, x ->
            val url = x.optString("url").takeIf { it.startsWith("http") }
            RailCard(k, x.optString("img"), url?.let { u -> { openLink(ctx, u) } }) {
                x.optString("badge").takeIf { it.isNotBlank() }?.let { Text(it, color = C.agent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(C.agentSoft).padding(horizontal = 7.dp, vertical = 2.dp)) }
                Text(x.optString("title").ifBlank { x.optString("name") }, color = C.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                x.optString("subtitle").takeIf { it.isNotBlank() }?.let { Text(it, color = C.muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                x.optString("price").takeIf { it.isNotBlank() }?.let { Text(it, color = C.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                x.optJSONArray("points").strings().take(4).forEach { Text("• $it", color = C.muted, fontSize = 12.5.sp, lineHeight = 17.sp) }
            }
        }
    }
}

@Composable
private fun UiTimeline(spec: JSONObject) {
    val items = remember(spec) { spec.optJSONArray("items").objects() }
    Column {
        items.forEachIndexed { i, x ->
            Stagger(i) {
                Row(Modifier.height(IntrinsicSize.Min)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.padding(top = 4.dp).size(10.dp).clip(CircleShape).background(C.agent))
                        if (i < items.lastIndex) Box(Modifier.width(2.dp).weight(1f).background(C.line2))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f).padding(bottom = if (i < items.lastIndex) 14.dp else 0.dp)) {
                        x.optString("date").ifBlank { x.optString("time") }.takeIf { it.isNotBlank() }?.let { Text(it, color = C.agent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                        Text(x.optString("title"), color = C.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                        x.optString("detail").takeIf { it.isNotBlank() }?.let { Text(it, color = C.muted, fontSize = 13.5.sp, lineHeight = 19.sp) }
                    }
                }
            }
        }
    }
}

@Composable
private fun UiTable(spec: JSONObject) {
    val cols = remember(spec) { spec.optJSONArray("columns").strings() }
    val rows0 = remember(spec) { spec.optJSONArray("rows").let { a -> if (a == null) emptyList() else (0 until a.length()).map { i -> a.optJSONArray(i).strings() } } }
    var by by remember(spec) { mutableIntStateOf(-1) }; var dir by remember(spec) { mutableIntStateOf(1) }
    fun num(v: String) = Regex("-?\\d+(\\.\\d+)?").find(v.replace(",", ""))?.value?.toDoubleOrNull()
    val rows = remember(rows0, by, dir) {
        if (by < 0) rows0 else rows0.sortedWith { a, b ->
            val x = a.getOrElse(by) { "" }; val y = b.getOrElse(by) { "" }
            val nx = num(x); val ny = num(y)
            (if (nx != null && ny != null) nx.compareTo(ny) else x.compareTo(y, true)) * dir
        }
    }
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        Row {
            cols.forEachIndexed { k, c ->
                Text(c + if (by == k) (if (dir > 0) " ↑" else " ↓") else "", color = C.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.width(128.dp).clickable { dir = if (by == k) -dir else 1; by = k }.padding(vertical = 8.dp, horizontal = 6.dp))
            }
        }
        HorizontalDividerLine()
        rows.forEach { r ->
            Row { cols.indices.forEach { k -> Text(r.getOrElse(k) { "" }, color = C.text, fontSize = 13.5.sp, modifier = Modifier.width(128.dp).padding(vertical = 8.dp, horizontal = 6.dp)) } }
            HorizontalDividerLine()
        }
    }
}

@Composable private fun HorizontalDividerLine() = Box(Modifier.width(2000.dp).height(1.dp).background(C.line))

/** One flashcard: front/back plus the optional hint, example and pronunciation the model can add. */
internal data class Flash(val front: String, val back: String, val hint: String, val example: String, val say: String, val lang: String)

internal fun flashCards(spec: JSONObject): List<Flash> = spec.optJSONArray("cards").objects().mapNotNull { c ->
    val f = c.optString("front").ifBlank { c.optString("q").ifBlank { c.optString("term").ifBlank { c.optString("question") } } }
    val b = c.optString("back").ifBlank { c.optString("a").ifBlank { c.optString("definition").ifBlank { c.optString("answer") } } }
    if (f.isBlank() && b.isBlank()) null else Flash(f, b, c.optString("hint"), c.optString("example"), c.optString("say").ifBlank { c.optString("pronunciation") }, c.optString("lang").ifBlank { spec.optString("lang") })
}

/**
 * Flashcards like a study app: tap to flip (3D), swipe right = know it, left = again (or use the buttons), a hint
 * before you flip, an example and pronunciation on the back, a speaker that reads the side you are looking at, a
 * progress bar, shuffle, and a score at the end with "review the ones I missed".
 */
@Composable
private fun UiFlashcards(spec: JSONObject) {
    val all = remember(spec) { flashCards(spec) }
    if (all.isEmpty()) return
    var deck by remember(spec) { mutableStateOf(all.indices.toList()) }
    var pos by remember(spec) { mutableIntStateOf(0) }
    var back by remember(spec) { mutableStateOf(false) }
    var hint by remember(spec) { mutableStateOf(false) }
    val known = remember(spec) { mutableStateListOf<Int>() }
    val again = remember(spec) { mutableStateListOf<Int>() }
    val scope = rememberCoroutineScope()
    val dx = remember(spec) { androidx.compose.animation.core.Animatable(0f) }
    val rot by animateFloatAsState(if (back) 180f else 0f, tween(420, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "flip")
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val done = pos >= deck.size

    fun grade(ok: Boolean) {
        if (done) return
        val id = deck[pos]
        known.remove(id); again.remove(id)
        if (ok) known += id else again += id
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
        Speaker.stop()
        scope.launch {
            dx.animateTo(if (ok) 900f else -900f, tween(200))
            back = false; hint = false; pos++
            dx.snapTo(0f)
        }
    }

    // Progress
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (done) "Deck complete" else "Card ${pos + 1} of ${deck.size}", color = C.muted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("✓ ${known.size}", color = C.ok, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(10.dp))
            Text("↺ ${again.size}", color = C.warn, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)).background(C.surface3)) {
            val f by animateFloatAsState((pos.toFloat() / deck.size).coerceIn(0f, 1f), tween(300), label = "p")
            Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(RoundedCornerShape(50)).background(C.agent))
        }
    }

    if (done) {
        val score = known.count { it in deck }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.surface2).padding(vertical = 22.dp, horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
                val pct = score.toFloat() / deck.size
                val track = C.surface3; val ring = if (pct >= .8f) C.ok else if (pct >= .5f) C.agent else C.warn
                Canvas(Modifier.fillMaxSize()) {
                    drawArc(track, 0f, 360f, false, style = Stroke(9.dp.toPx(), cap = StrokeCap.Round))
                    drawArc(ring, -90f, 360f * pct, false, style = Stroke(9.dp.toPx(), cap = StrokeCap.Round))
                }
                Text("$score/${deck.size}", color = C.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(12.dp))
            Text(when { score == deck.size -> "Perfect. You know this deck."; score * 2 >= deck.size -> "Nice. A few more rounds and it sticks."; else -> "Good start. Let's go over the tricky ones." },
                color = C.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val missed = deck.filter { it !in known }
                if (missed.isNotEmpty()) Pill("Review ${missed.size} missed", primary = true) { deck = missed; pos = 0; again.clear(); back = false }
                Pill("Restart") { deck = all.indices.toList(); pos = 0; known.clear(); again.clear(); back = false }
            }
        }
        return
    }

    val c = all[deck[pos]]
    val showBack = rot > 90f
    val shape = RoundedCornerShape(20.dp)
    Box(Modifier.fillMaxWidth().heightIn(min = 200.dp)
        .graphicsLayer { translationX = dx.value; rotationZ = dx.value / 60f; alpha = 1f - (kotlin.math.abs(dx.value) / 1400f) }
        .pointerInput(spec, pos) {
            detectHorizontalDragGestures(
                onDragEnd = { val v = dx.value; if (v > 220f) grade(true) else if (v < -220f) grade(false) else scope.launch { dx.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = .7f)) } },
                onDragCancel = { scope.launch { dx.animateTo(0f) } },
            ) { ch, d -> ch.consume(); scope.launch { dx.snapTo(dx.value + d) } }
        }) {
        Box(Modifier.matchParentSize().graphicsLayer { rotationY = rot; cameraDistance = 14f * density }
            .clip(shape).background(if (showBack) C.agentSoft else C.surface2).border(1.dp, if (showBack) C.agent.copy(alpha = .35f) else C.line2, shape))
        Column(Modifier.fillMaxWidth().heightIn(min = 200.dp).clip(shape).clickable { back = !back; Speaker.stop() }.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (showBack) "ANSWER" else "QUESTION", color = if (showBack) C.agent else C.faint, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = Modifier.weight(1f))
                val speakText = if (showBack) listOf(c.back, c.example).filter { it.isNotBlank() }.joinToString(". ") else c.front
                val sid = "flash-${spec.hashCode()}-${deck[pos]}-$showBack"
                Box(Modifier.size(32.dp).clip(CircleShape).background(if (Speaker.speakingId == sid) C.agent else C.surface3).clickable { Speaker.toggle(sid, speakText, c.lang.ifBlank { null }) }, contentAlignment = Alignment.Center) {
                    Icon(Ic.Volume, "Read aloud", Modifier.size(16.dp), tint = if (Speaker.speakingId == sid) Color.White else C.text)
                }
            }
            Spacer(Modifier.weight(1f, fill = false).heightIn(min = 10.dp))
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (showBack) c.back else c.front, color = C.text, fontSize = if ((if (showBack) c.back else c.front).length > 80) 16.sp else 20.sp,
                    lineHeight = 27.sp, fontWeight = if (showBack) FontWeight.SemiBold else FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                if (!showBack && c.say.isNotBlank()) Text("/ ${c.say} /", color = C.muted, fontSize = 13.5.sp, modifier = Modifier.padding(top = 6.dp))
                if (showBack && c.example.isNotBlank()) Text(c.example, color = C.muted, fontSize = 13.5.sp, lineHeight = 19.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(top = 10.dp).clip(RoundedCornerShape(12.dp)).background(C.surface).padding(horizontal = 12.dp, vertical = 8.dp))
                if (!showBack && hint && c.hint.isNotBlank()) Text("Hint: ${c.hint}", color = C.agent, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (!showBack && c.hint.isNotBlank() && !hint) Text("Show hint", color = C.agent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { hint = true }.padding(vertical = 4.dp, horizontal = 2.dp))
                Spacer(Modifier.weight(1f))
                Text(if (showBack) "Tap to see the question" else "Tap to flip", color = C.faint, fontSize = 11.5.sp)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        GradeButton("Again", C.warn, Modifier.weight(1f)) { grade(false) }
        GradeButton("Know it", C.ok, Modifier.weight(1f)) { grade(true) }
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(C.surface2).clickable {
            deck = deck.take(pos) + deck.drop(pos).shuffled(); back = false; hint = false
        }, contentAlignment = Alignment.Center) { Icon(Ic.Refresh, "Shuffle", Modifier.size(17.dp), tint = C.muted) }
    }
}

@Composable
private fun GradeButton(label: String, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.height(42.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = .14f)).border(1.dp, tint.copy(alpha = .35f), RoundedCornerShape(12.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center) { Text(label, color = tint, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun Pill(label: String, primary: Boolean = false, onClick: () -> Unit) {
    Text(label, color = if (primary) C.accentInk else C.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (primary) C.accent else C.surface3).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UiForm(spec: JSONObject) {
    val fields = remember(spec) { spec.optJSONArray("fields").objects().filter { it.optString("id").isNotBlank() } }
    val vals = remember(spec) { mutableStateMapOf<String, String>().apply { fields.forEach { f -> put(f.optString("id"), f.optString("value").ifBlank { f.optJSONArray("options").strings().firstOrNull().takeIf { f.optString("kind") == "select" }.orEmpty() }) } } }
    var sent by remember(spec) { mutableStateOf(false) }
    fields.forEachIndexed { k, f ->
        val id = f.optString("id"); val opts = f.optJSONArray("options").strings()
        Stagger(k) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(f.optString("label").ifBlank { id }, color = C.muted, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                if (opts.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    opts.forEach { o -> val on = vals[id] == o
                        Text(o, color = if (on) Color.White else C.text, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (on) C.agent else C.surface2)
                            .clickable(enabled = !sent) { vals[id] = o }.padding(horizontal = 12.dp, vertical = 7.dp)) }
                } else androidx.compose.foundation.text.BasicTextField(vals[id].orEmpty(), { if (!sent) vals[id] = it.take(200) }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = C.text), cursorBrush = androidx.compose.ui.graphics.SolidColor(C.agent),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = if (f.optString("kind") == "number") androidx.compose.ui.text.input.KeyboardType.Number else androidx.compose.ui.text.input.KeyboardType.Text),
                    decorationBox = { inner -> Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.surface2).border(1.dp, C.line, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
                        if (vals[id].isNullOrEmpty()) Text(f.optString("placeholder"), color = C.faint, fontSize = 14.sp); inner() } })
            }
        }
    }
    val tpl = spec.optString("template")
    Text(if (sent) "Sent" else spec.optString("submit").ifBlank { "Send" }, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (sent || Chat.busy) C.faint else C.agent).clickable(enabled = !sent && !Chat.busy) {
            val text = if (tpl.isNotBlank()) Regex("\\{(\\w+)\\}").replace(tpl) { vals[it.groupValues[1]].orEmpty().ifBlank { "—" } }
                else fields.joinToString("\n") { "${it.optString("label").ifBlank { it.optString("id") }}: ${vals[it.optString("id")].orEmpty().ifBlank { "—" }}" }
            sent = true; Chat.send(text)
        }.padding(vertical = 12.dp))
}

// ---------- Game: tic-tac-toe, played on-device (Cairn's moves are a small minimax, no model call) ----------

private val TTT_LINES = listOf(listOf(0, 1, 2), listOf(3, 4, 5), listOf(6, 7, 8), listOf(0, 3, 6), listOf(1, 4, 7), listOf(2, 5, 8), listOf(0, 4, 8), listOf(2, 4, 6))

/** Winner of a board: "X"/"O" with its line, "draw" with no line, or null while still playing. */
internal fun tttWinner(b: List<String>): Pair<String, List<Int>>? {
    for (l in TTT_LINES) if (b[l[0]].isNotEmpty() && b[l[0]] == b[l[1]] && b[l[1]] == b[l[2]]) return b[l[0]] to l
    return if (b.all { it.isNotEmpty() }) "draw" to emptyList() else null
}

/** Best move for [ai] by minimax (ties broken at random). */
internal fun tttBest(board: List<String>, ai: String, me: String): Int {
    val b = board.toMutableList()
    fun score(turn: String, depth: Int): Int {
        tttWinner(b)?.let { (p, _) -> return if (p == ai) 10 - depth else if (p == me) depth - 10 else 0 }
        var v = if (turn == ai) -99 else 99
        for (i in 0 until 9) if (b[i].isEmpty()) { b[i] = turn; val x = score(if (turn == ai) me else ai, depth + 1); b[i] = ""; v = if (turn == ai) max(v, x) else minOf(v, x) }
        return v
    }
    var top = -99; val moves = mutableListOf<Int>()
    for (i in 0 until 9) if (b[i].isEmpty()) { b[i] = ai; val x = score(me, 1); b[i] = ""; if (x > top) { top = x; moves.clear(); moves += i } else if (x == top) moves += i }
    return moves.random()
}

@Composable
private fun UiGame(spec: JSONObject) {
    val me = if (spec.optString("you") == "O") "O" else "X"; val ai = if (me == "X") "O" else "X"
    val skill = when (spec.optString("level").lowercase()) { "easy" -> .35; "hard" -> 1.0; else -> .75 }
    val board = remember(spec) { mutableStateListOf(*Array(9) { "" }) }
    var round by remember(spec) { mutableIntStateOf(1) }
    var thinking by remember(spec) { mutableStateOf(false) }
    var score by remember(spec) { mutableStateOf(Triple(0, 0, 0)) }
    val result = tttWinner(board)
    LaunchedEffect(result?.first, round) {
        result?.first?.let { p -> score = Triple(score.first + if (p == me) 1 else 0, score.second + if (p == ai) 1 else 0, score.third + if (p == "draw") 1 else 0) }
    }
    // Cairn moves when it's its turn: after the user's move, or first on even rounds.
    val aiTurn = result == null && board.count { it == me } > board.count { it == ai } - if (round % 2 == 0) 1 else 0
    LaunchedEffect(aiTurn, round, board.count { it.isNotEmpty() }) {
        if (!aiTurn) return@LaunchedEffect
        thinking = true; kotlinx.coroutines.delay(420)
        val free = (0 until 9).filter { board[it].isEmpty() }
        if (free.isNotEmpty()) board[if (Math.random() < skill) tttBest(board, ai, me) else free.random()] = ai
        thinking = false
    }
    val status = when {
        result?.first == me -> "You win. Nice one"; result?.first == ai -> "Cairn wins this round"; result != null -> "It's a draw"
        thinking || aiTurn -> "Cairn is thinking…"; board.all { it.isEmpty() } -> "Your turn — you're $me"; else -> "Your turn"
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(status, color = C.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
        Column(Modifier.widthIn(max = 264.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (r in 0 until 3) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in 0 until 3) {
                    val i = r * 3 + c; val v = board[i]; val win = result?.second?.contains(i) == true
                    val shape = RoundedCornerShape(16.dp)
                    val pop by animateFloatAsState(if (v.isEmpty()) .4f else 1f, tween(260), label = "pop")
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(shape).background(if (win) C.accent.copy(alpha = .14f) else C.surface2)
                        .border(1.dp, if (win) C.accent else C.line2, shape)
                        .clickable(enabled = v.isEmpty() && result == null && !thinking && !aiTurn) { board[i] = me }, contentAlignment = Alignment.Center) {
                        if (v.isNotEmpty()) Text(v, color = if (v == me) C.agent else C.accent, fontSize = 34.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.graphicsLayer { scaleX = pop; scaleY = pop })
                    }
                }
            }
        }
        Row(Modifier.widthIn(max = 264.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("You ${score.first} · Cairn ${score.second} · Draw ${score.third}", color = C.muted, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
            val shape = RoundedCornerShape(12.dp)
            Text("Play again", color = C.text, fontSize = 13.sp, modifier = Modifier.clip(shape).background(C.surface2).border(1.dp, C.line2, shape)
                .clickable { for (k in 0 until 9) board[k] = ""; round++ }.padding(horizontal = 12.dp, vertical = 7.dp))
        }
    }
}


// ---------- Formula sheet ----------
// Chapter-wise formulas; tap a chapter to open it, tap a formula for its meaning, and "Try it" formulas compute live.

@Composable
private fun UiFormulas(spec: JSONObject, key: String) {
    val groups = remember(spec) {
        val g = spec.optJSONArray("groups").objects()
        if (g.isNotEmpty()) g else listOf(JSONObject().put("name", "").put("items", spec.optJSONArray("items") ?: JSONArray()))
    }
    var open by remember(key) { mutableStateOf(0) }
    var query by remember(key) { mutableStateOf("") }
    val q = query.trim().lowercase()
    val total = groups.sumOf { it.optJSONArray("items")?.length() ?: 0 }
    if (total > 8) androidx.compose.foundation.text.BasicTextField(query, { query = it }, singleLine = true,
        textStyle = androidx.compose.ui.text.TextStyle(color = C.text, fontSize = 14.sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(C.agent),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.surface2).padding(horizontal = 12.dp, vertical = 10.dp),
        decorationBox = { inner -> Row(verticalAlignment = Alignment.CenterVertically) { Icon(Ic.Search, null, Modifier.size(15.dp), tint = C.faint); Spacer(Modifier.width(8.dp)); Box { if (query.isEmpty()) Text("Search $total formulas", color = C.faint, fontSize = 14.sp); inner() } } })
    groups.forEachIndexed { gi, g ->
        val items = g.optJSONArray("items").objects().filter { q.isEmpty() || (it.optString("name") + " " + it.optString("f") + " " + it.optString("note")).lowercase().contains(q) }
        if (items.isEmpty()) return@forEachIndexed
        val expanded = q.isNotEmpty() || open == gi || groups.size == 1
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.surface2).animateContentSize(tween(220))) {
            if (g.optString("name").isNotBlank()) Row(Modifier.fillMaxWidth().clickable { open = if (open == gi) -1 else gi }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(C.agentSoft), contentAlignment = Alignment.Center) { Text("${gi + 1}", color = C.agent, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.width(10.dp))
                Text(g.optString("name"), color = C.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("${items.size}", color = C.faint, fontSize = 12.sp); Spacer(Modifier.width(6.dp))
                Icon(if (expanded) Ic.ExpandLess else Ic.ExpandMore, null, Modifier.size(18.dp), tint = C.muted)
            }
            if (expanded) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { items.forEach { FormulaRow(it) } }
        }
    }
}

@Composable
private fun FormulaRow(it: JSONObject) {
    var more by remember(it.toString()) { mutableStateOf(false) }
    val inputs = it.optJSONArray("inputs").objects()
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(C.surface).border(1.dp, C.line, shape).clickable { more = !more }.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (it.optString("name").isNotBlank()) Text(it.optString("name"), color = C.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(it.optString("f").ifBlank { it.optString("formula") }, color = C.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, fontFamily = androidx.compose.ui.text.font.FontFamily.Serif, lineHeight = 24.sp)
        if (more) {
            it.optString("note").takeIf { n -> n.isNotBlank() }?.let { n -> Text(n, color = C.muted, fontSize = 13.sp, lineHeight = 18.sp) }
            it.optString("example").takeIf { n -> n.isNotBlank() }?.let { n -> Text("e.g. $n", color = C.agent, fontSize = 13.sp, lineHeight = 18.sp) }
            if (inputs.isNotEmpty() && it.optString("expr").isNotBlank()) {
                val vals = remember(it.toString()) { mutableStateMapOf<String, Double>().apply { inputs.forEach { x -> put(x.optString("id"), x.optDouble("value", 1.0)) } } }
                inputs.forEach { x ->
                    val id = x.optString("id"); val mn = x.optDouble("min", 0.0); val mx = x.optDouble("max", maxOf(10.0, (vals[id] ?: 1.0) * 4))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(x.optString("label").ifBlank { id }, color = C.muted, fontSize = 12.5.sp, modifier = Modifier.width(96.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        androidx.compose.material3.Slider(value = (vals[id] ?: mn).toFloat(), onValueChange = { v -> vals[id] = if (x.optDouble("step", 0.0) >= 1) Math.round(v).toDouble() else v.toDouble() }, valueRange = mn.toFloat()..mx.toFloat(), modifier = Modifier.weight(1f),
                            colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = C.agent, activeTrackColor = C.agent))
                        Text(fmtNum(vals[id] ?: 0.0, if ((vals[id] ?: 0.0) % 1.0 == 0.0) 0 else 2), color = C.text, fontSize = 12.5.sp, modifier = Modifier.width(44.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                    }
                }
                val r = runCatching { Expr.eval(it.optString("expr"), vals.toMap()) }.getOrDefault(Double.NaN)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.agentSoft).padding(10.dp)) {
                    Text(it.optString("result").ifBlank { "Result" }, color = C.agent, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(if (r.isNaN() || r.isInfinite()) "—" else fmtNum(r, it.optInt("decimals", 2)) + it.optString("unit"), color = C.agent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        } else if (it.optString("note").isNotBlank() || inputs.isNotEmpty()) Text(if (inputs.isNotEmpty()) "Tap to try it" else "Tap for meaning", color = C.faint, fontSize = 11.5.sp)
    }
}

// ---------- Match the pairs ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UiMatch(spec: JSONObject, key: String) {
    val pairs = remember(spec) { spec.optJSONArray("pairs").objects().map { it.optString("left").ifBlank { it.optString("a") } to it.optString("right").ifBlank { it.optString("b") } }.filter { it.first.isNotBlank() && it.second.isNotBlank() }.take(8) }
    var seed by remember(key) { mutableStateOf(0) }
    val rights = remember(pairs, seed) { pairs.indices.shuffled(java.util.Random(31L + seed)) }
    val done = remember(key, seed) { mutableStateMapOf<Int, Boolean>() }
    var pick by remember(key, seed) { mutableStateOf<Int?>(null) }
    var wrong by remember(key, seed) { mutableStateOf<Pair<Int, Int>?>(null) }
    var misses by remember(key, seed) { mutableStateOf(0) }
    LaunchedEffect(wrong) { if (wrong != null) { kotlinx.coroutines.delay(650); wrong = null } }
    Text(if (done.size == pairs.size) "All matched · ${misses} miss${if (misses == 1) "" else "es"}" else "Tap one on the left, then its match on the right", color = C.muted, fontSize = 12.5.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            pairs.forEachIndexed { i, p -> MatchTile(p.first, when { done[i] == true -> 2; wrong?.first == i -> 3; pick == i -> 1; else -> 0 }) { if (done[i] != true) pick = i } }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rights.forEach { j -> MatchTile(pairs[j].second, when { done[j] == true -> 2; wrong?.second == j -> 3; else -> 0 }) {
                val l = pick ?: return@MatchTile
                if (done[j] == true) return@MatchTile
                if (l == j) { done[j] = true; pick = null } else { wrong = l to j; misses++; pick = null }
            } }
        }
    }
    if (done.size == pairs.size && pairs.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pill("Play again", primary = true) { seed++ } }
}

@Composable
private fun MatchTile(text: String, state: Int, onClick: () -> Unit) {
    val c = when (state) { 1 -> C.agent; 2 -> C.ok; 3 -> C.err; else -> C.line2 }
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(shape).background(if (state == 0) C.surface2 else c.copy(alpha = .12f)).border(1.dp, if (state == 0) Color.Transparent else c, shape)
        .clickable(enabled = state != 2, onClick = onClick).padding(horizontal = 10.dp, vertical = 9.dp), contentAlignment = Alignment.CenterStart) {
        Text(text, color = if (state == 2) C.ok else C.text, fontSize = 13.5.sp, fontWeight = if (state == 1) FontWeight.SemiBold else FontWeight.Medium, lineHeight = 18.sp)
    }
}

// ---------- Put in order ----------

@Composable
private fun UiOrder(spec: JSONObject, key: String) {
    val correct = remember(spec) { spec.optJSONArray("items").strings().take(9) }
    var seed by remember(key) { mutableStateOf(0) }
    val list = remember(key, seed) { mutableStateListOf<String>().apply { var sh = correct.shuffled(java.util.Random(7L + seed)); if (sh == correct && correct.size > 1) sh = correct.reversed(); addAll(sh) } }
    var checked by remember(key, seed) { mutableStateOf(false) }
    spec.optString("prompt").takeIf { it.isNotBlank() }?.let { Text(it, color = C.muted, fontSize = 13.sp) }
    list.forEachIndexed { i, t ->
        val ok = checked && correct.getOrNull(i) == t
        val c = if (!checked) C.line2 else if (ok) C.ok else C.err
        val shape = RoundedCornerShape(12.dp)
        Row(Modifier.fillMaxWidth().clip(shape).background(if (checked) c.copy(alpha = .1f) else C.surface2).border(1.dp, if (checked) c else Color.Transparent, shape).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("${i + 1}", color = if (checked) c else C.agent, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
            Text(t, color = C.text, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(vertical = 6.dp), lineHeight = 19.sp)
            if (!checked) {
                IconButtonSmall(Ic.ExpandLess, "Move up", i > 0) { list.add(i - 1, list.removeAt(i)) }
                IconButtonSmall(Ic.ExpandMore, "Move down", i < list.lastIndex) { list.add(i + 1, list.removeAt(i)) }
            } else if (!ok) Text("→ ${correct.indexOf(t) + 1}", color = C.err, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 8.dp))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!checked) Pill("Check order", primary = true) { checked = true }
        else {
            val n = list.indices.count { list[it] == correct[it] }
            Text(if (n == correct.size) "Perfect order!" else "$n / ${correct.size} in place", color = if (n == correct.size) C.ok else C.agent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f)); Pill("Try again") { seed++ }
        }
    }
}

@Composable
private fun IconButtonSmall(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(34.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, Modifier.size(18.dp), tint = if (enabled) C.muted else C.faint.copy(alpha = .4f))
    }
}

// ---------- Mind map ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UiMindmap(spec: JSONObject, key: String) {
    val branches = remember(spec) { spec.optJSONArray("branches").objects().take(8) }
    var open by remember(key) { mutableStateOf<Int?>(null) }
    val palette = listOf(Color(0xFF60A5FA), Color(0xFFF472B6), Color(0xFF34D399), Color(0xFFFBBF24), Color(0xFFA78BFA), Color(0xFFF87171), Color(0xFF22D3EE), Color(0xFFA3E635))
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(spec.optString("center").ifBlank { spec.optString("title") }, color = C.accentInk, fontSize = 16.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(C.accent).padding(horizontal = 20.dp, vertical = 10.dp))
    }
    branches.forEachIndexed { i, b ->
        val col = palette[i % palette.size]
        val kids = b.optJSONArray("children").strings()
        val isOpen = open == i
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(col))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(col.copy(alpha = .08f)).clickable { open = if (isOpen) null else i }.padding(12.dp).animateContentSize(tween(200)),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(b.optString("name"), color = col, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (b.optString("detail").isNotBlank()) Icon(if (isOpen) Ic.ExpandLess else Ic.ExpandMore, null, Modifier.size(16.dp), tint = col)
                }
                if (kids.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    kids.forEach { k -> Text(k, color = C.text, fontSize = 12.5.sp, modifier = Modifier.clip(RoundedCornerShape(50)).background(C.surface).border(1.dp, col.copy(alpha = .35f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 5.dp)) }
                }
                if (isOpen) b.optString("detail").takeIf { it.isNotBlank() }?.let { Text(it, color = C.muted, fontSize = 13.sp, lineHeight = 18.sp) }
            }
        }
    }
}

// ---------- Fill in the blanks ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UiFill(spec: JSONObject, key: String) {
    val items = remember(spec) { spec.optJSONArray("items").objects().filter { it.optString("text").contains("___") || it.optString("text").contains("__") }.take(8) }
    val picked = remember(key) { mutableStateMapOf<Int, String>() }
    items.forEachIndexed { i, it ->
        val ans = it.optString("answer")
        val opts = remember(it.toString()) { it.optJSONArray("options").strings().ifEmpty { listOf(ans) }.let { o -> if (ans in o) o else o + ans }.shuffled(java.util.Random(i * 13L + 5)) }
        val my = picked[i]
        val ok = my != null && my.equals(ans, true)
        val parts = it.optString("text").split(Regex("_{2,}"), limit = 2)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(androidx.compose.ui.text.buildAnnotatedString {
                append("${i + 1}. "); append(parts.getOrElse(0) { "" })
                withStyle(androidx.compose.ui.text.SpanStyle(color = if (my == null) C.agent else if (ok) C.ok else C.err, fontWeight = FontWeight.Bold, background = (if (my == null) C.agent else if (ok) C.ok else C.err).copy(alpha = .12f))) {
                    append(if (my == null) " ______ " else " $my ")
                }
                append(parts.getOrElse(1) { "" })
            }, color = C.text, fontSize = 14.5.sp, lineHeight = 22.sp)
            if (my == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                opts.forEach { o -> Text(o, color = C.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clip(RoundedCornerShape(50)).background(C.surface2).border(1.dp, C.line2, RoundedCornerShape(50)).clickable { picked[i] = o }.padding(horizontal = 12.dp, vertical = 7.dp)) }
            } else if (!ok) Text("Answer: $ans" + it.optString("explain").let { e -> if (e.isNotBlank()) " · $e" else "" }, color = C.muted, fontSize = 12.5.sp, lineHeight = 17.sp)
            else it.optString("explain").takeIf { e -> e.isNotBlank() }?.let { e -> Text(e, color = C.muted, fontSize = 12.5.sp, lineHeight = 17.sp) }
        }
    }
    if (items.isNotEmpty() && picked.size == items.size) {
        val n = items.indices.count { picked[it].equals(items[it].optString("answer"), true) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Score: $n / ${items.size}", color = C.agent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Pill("Retry") { picked.clear() }
        }
    }
}
