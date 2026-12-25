package app.cairn.browser.ui

import android.webkit.CookieManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cairn.browser.browser.Browser
import app.cairn.browser.browser.DevLog
import app.cairn.browser.browser.Tab
import app.cairn.browser.data.Prefs
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * Developer tools for the current tab, docked under the page like F12 on a computer:
 * Console (logs + JavaScript prompt), Elements (DOM tree, pick element, edit HTML/attributes, computed styles),
 * Network (every request with method, type, status, timing and headers), Storage (cookies, local/session storage),
 * Sources (page HTML and loaded files), Performance (timings, memory) and a full in-page inspector (Eruda).
 */
object DevTools {
    var open by mutableStateOf(false)
    var tab by mutableStateOf("console")

    /** Runs [js] in the page and returns its value as a plain string (JSON strings are unwrapped). */
    suspend fun eval(t: Tab, js: String): String = suspendCancellableCoroutine { c ->
        val w = t.web ?: return@suspendCancellableCoroutine c.resume("")
        w.post {
            runCatching { w.evaluateJavascript("(function(){${HELPERS}\n$js})()") { r -> if (c.isActive) c.resume(unwrap(r)) } }
                .onFailure { if (c.isActive) c.resume("") }
        }
    }
    fun unwrap(r: String?): String = when {
        r == null || r == "null" || r == "undefined" -> ""
        r.startsWith("\"") -> runCatching { org.json.JSONTokener(r).nextValue() as String }.getOrDefault(r)
        else -> r
    }
    fun quote(s: String) = JSONObject.quote(s)

    /** Loads the bundled Eruda inspector (MIT) into the page: full DOM/Console/Network/Resources/Sources panels. */
    fun eruda(t: Tab) {
        val w = t.web ?: return
        val code = runCatching { w.context.assets.open("eruda.js").bufferedReader().use { it.readText() } }.getOrNull() ?: return act.toast("Inspector missing")
        w.evaluateJavascript("(function(){if(window.eruda){eruda.show();return}var define,exports,module;$code\n;try{eruda.init({useShadowDom:true,autoScale:true});eruda.show()}catch(e){console.error('Eruda: '+e)}})()", null)
        open = false
    }

    /** Small page-side helpers, prepended to every Developer tools script. Kept free of `$` for Kotlin. */
    private val HELPERS = """
var D=window.__cairnDev||(window.__cairnDev={});
D.fmt=D.fmt||function(v,d){d=d||0;try{if(v===undefined)return'undefined';if(v===null)return'null';var t=typeof v;
if(t==='string')return d?JSON.stringify(v):v;if(t==='function')return 'ƒ '+(v.name||'anonymous')+'()';if(t!=='object')return String(v);
if(v instanceof Error)return v.name+': '+v.message+(v.stack?'\n'+v.stack:'');if(v instanceof Element){var s='<'+v.tagName.toLowerCase();if(v.id)s+=' id="'+v.id+'"';if(v.className&&typeof v.className==='string')s+=' class="'+v.className+'"';return s+'>'}
if(d>2)return Array.isArray(v)?'[…]':'{…}';if(Array.isArray(v))return '['+v.slice(0,50).map(function(x){return D.fmt(x,d+1)}).join(', ')+(v.length>50?', …':'')+']';
var k=Object.keys(v).slice(0,50);return '{'+k.map(function(x){var y;try{y=v[x]}catch(e){y='?'}return x+': '+D.fmt(y,d+1)}).join(', ')+'}'}catch(e){return String(v)}};
D.node=D.node||function(p){var n=document.documentElement;for(var i=0;i<p.length&&n;i++)n=n.children[p[i]];return n};
D.path=D.path||function(el){var p=[];while(el&&el!==document.documentElement&&el.parentElement){p.unshift(Array.prototype.indexOf.call(el.parentElement.children,el));el=el.parentElement}return p};
D.label=D.label||function(n){var s='<'+n.tagName.toLowerCase();for(var i=0;i<n.attributes.length&&i<6;i++){var a=n.attributes[i];s+=' '+a.name+(a.value?'="'+a.value.slice(0,60)+'"':'')}return s+'>'};
D.hl=D.hl||function(n){var o=document.getElementById('__cairn_hl');if(o)o.remove();if(!n||!n.getBoundingClientRect)return;var r=n.getBoundingClientRect();o=document.createElement('div');o.id='__cairn_hl';
o.style.cssText='position:fixed;z-index:2147483647;pointer-events:none;background:rgba(111,168,220,.35);outline:2px solid #3b82f6;left:'+r.left+'px;top:'+r.top+'px;width:'+r.width+'px;height:'+r.height+'px';
var l=document.createElement('div');l.textContent=n.tagName.toLowerCase()+(n.id?'#'+n.id:'')+' '+Math.round(r.width)+'×'+Math.round(r.height);l.style.cssText='position:absolute;left:0;top:-18px;font:11px monospace;background:#1e293b;color:#fff;padding:1px 4px;white-space:nowrap';o.appendChild(l);
(document.body||document.documentElement).appendChild(o);clearTimeout(D.hlT);D.hlT=setTimeout(function(){o.remove()},3000)};
"""

    fun js(path: List<Int>) = JSONArray(path).toString()
}

private val MonoF = FontFamily.Monospace

@Composable
fun DevToolsPanel() {
    val t = Browser.current ?: return
    if (!DevTools.open) return
    val screenH = LocalConfiguration.current.screenHeightDp
    var frac by remember { mutableFloatStateOf(.52f) }
    BackHandler { DevTools.open = false }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height((screenH * frac).dp).clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
            .background(C.surface).border(1.dp, C.line, RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)).navigationBarsPadding()) {
            // Drag the handle to resize, like the DevTools splitter on a computer.
            Box(Modifier.fillMaxWidth().height(18.dp).pointerInput(Unit) {
                detectVerticalDragGestures { _, dy -> frac = (frac - dy / (screenH * density)).coerceIn(.25f, .92f) }
            }, contentAlignment = Alignment.Center) { Box(Modifier.size(40.dp, 4.dp).clip(CircleShape).background(C.line2)) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                    listOf("console" to "Console", "elements" to "Elements", "network" to "Network", "storage" to "Storage", "sources" to "Sources", "perf" to "Performance", "more" to "More").forEach { (k, v) ->
                        val sel = DevTools.tab == k
                        Text(v, color = if (sel) C.text else C.muted, fontSize = 13.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (sel) C.surface2 else Color.Transparent).clickable { DevTools.tab = k }.padding(horizontal = 10.dp, vertical = 7.dp))
                    }
                }
                IconBtn(Ic.Close, "Close developer tools", tint = C.muted, size = 36.dp) { DevTools.open = false }
            }
            HorizontalDivider(color = C.line)
            Box(Modifier.fillMaxSize()) {
                when (DevTools.tab) {
                    "console" -> ConsolePane(t)
                    "elements" -> ElementsPane(t)
                    "network" -> NetworkPane(t)
                    "storage" -> StoragePane(t)
                    "sources" -> SourcesPane(t)
                    "perf" -> PerfPane(t)
                    else -> MorePane(t)
                }
            }
        }
    }
}

@Composable
private fun SmallBtn(text: String, onClick: () -> Unit) {
    Text(text, color = C.text, fontSize = 12.sp, modifier = Modifier.padding(end = 6.dp).clip(RoundedCornerShape(8.dp)).background(C.surface2).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp))
}

@Composable
private fun Mono(text: String, color: Color = C.text, size: Float = 12f, maxLines: Int = Int.MAX_VALUE, modifier: Modifier = Modifier) =
    Text(text, color = color, fontSize = size.sp, lineHeight = (size + 4).sp, fontFamily = MonoF, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = modifier)

@Composable
private fun Prompt(hint: String, onRun: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    Row(Modifier.fillMaxWidth().background(C.surface2).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("›", color = C.agent, fontSize = 16.sp, fontFamily = MonoF); Spacer(Modifier.width(8.dp))
        BasicTextField(code, { code = it }, Modifier.weight(1f), textStyle = TextStyle(color = C.text, fontSize = 13.sp, fontFamily = MonoF), cursorBrush = SolidColor(C.agent),
            maxLines = 6, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send, autoCorrectEnabled = false), keyboardActions = KeyboardActions(onSend = { if (code.isNotBlank()) { onRun(code); code = "" } }),
            decorationBox = { inner -> if (code.isEmpty()) Text(hint, color = C.faint, fontSize = 13.sp, fontFamily = MonoF); inner() })
        IconBtn(Ic.ArrowForward, "Run", tint = C.agent, size = 34.dp) { if (code.isNotBlank()) { onRun(code); code = "" } }
    }
}

// ---------------------------------------------------------------- Console
@Composable
private fun ConsolePane(t: Tab) {
    val scope = rememberCoroutineScope()
    val tick = DevLog.tick.intValue
    var filter by remember { mutableStateOf("all") }
    val all = remember(tick, t.id) { synchronized(DevLog.of(t).console) { DevLog.of(t).console.toList() } }
    val list = all.filter { filter == "all" || it.level == filter || (filter == "error" && it.level == "error") }
    val state = rememberLazyListState()
    LaunchedEffect(list.size) { if (list.isNotEmpty()) state.scrollToItem(list.size - 1) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(6.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            listOf("all" to "All", "error" to "Errors ${all.count { it.level == "error" }}", "warning" to "Warnings ${all.count { it.level == "warning" }}", "log" to "Logs", "debug" to "Debug").forEach { (k, v) ->
                Text(v, color = if (filter == k) C.text else C.faint, fontSize = 12.sp, modifier = Modifier.padding(end = 4.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (filter == k) C.surface2 else Color.Transparent).clickable { filter = k }.padding(horizontal = 8.dp, vertical = 5.dp))
            }
            SmallBtn("Clear") { DevLog.clearConsole(t) }
        }
        SelectionContainer(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), state) {
                items(list) { m ->
                    val col = when (m.level) { "error" -> C.err; "warning" -> C.warn; "debug" -> C.faint; "tip" -> C.agent; else -> C.text }
                    Column(Modifier.fillMaxWidth().background(when (m.level) { "error" -> C.err.copy(alpha = .08f); "warning" -> C.warn.copy(alpha = .08f); else -> Color.Transparent }).padding(horizontal = 10.dp, vertical = 4.dp)) {
                        Mono(m.text, col)
                        if (m.source.isNotBlank()) Mono("${m.source.substringAfterLast('/').take(60)}:${m.line}", C.faint, 10.5f, 1)
                    }
                    HorizontalDivider(color = C.line.copy(alpha = .5f))
                }
                if (list.isEmpty()) item { Mono("No console messages yet. Type JavaScript below, e.g. document.title", C.faint, modifier = Modifier.padding(12.dp)) }
            }
        }
        Prompt("JavaScript…") { code ->
            DevLog.console(t, "tip", "› $code")
            scope.launch {
                val r = DevTools.eval(t, "try{var __r=(0,eval)(${DevTools.quote(code)});if(__r&&typeof __r.then==='function'){__r.then(function(v){console.log('Promise → '+D.fmt(v))},function(e){console.error('Promise ✕ '+D.fmt(e))});return 'Promise {pending}'}return '\u2190 '+D.fmt(__r,0)}catch(e){return '✕ '+(e&&e.stack||e)}")
                DevLog.console(t, if (r.startsWith("✕")) "error" else "log", r.ifEmpty { "← undefined" })
            }
        }
    }
}

// ---------------------------------------------------------------- Elements
private data class DomNode(val path: List<Int>, val label: String, val kids: Int, val text: String)

@Composable
private fun ElementsPane(t: Tab) {
    val scope = rememberCoroutineScope()
    val children = remember(t.url) { mutableStateMapOf<String, List<DomNode>>() }
    val expanded = remember(t.url) { mutableStateListOf<String>() }
    var selected by remember(t.url) { mutableStateOf<List<Int>?>(null) }
    var detail by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("html") } // html | attrs | styles
    var editing by remember { mutableStateOf<String?>(null) }
    suspend fun load(p: List<Int>) {
        val r = DevTools.eval(t, "var n=D.node(${DevTools.js(p)});if(!n)return '[]';var o=[];for(var i=0;i<n.children.length&&i<400;i++){var c=n.children[i];var tx='';if(!c.children.length)tx=(c.textContent||'').trim().slice(0,80);o.push({i:i,l:D.label(c),k:c.children.length,t:tx})}return JSON.stringify(o)")
        val a = runCatching { JSONArray(r) }.getOrDefault(JSONArray())
        children[p.joinToString(",")] = (0 until a.length()).map { val o = a.getJSONObject(it); DomNode(p + o.getInt("i"), o.getString("l"), o.getInt("k"), o.optString("t")) }
    }
    suspend fun inspect(p: List<Int>) {
        selected = p
        DevTools.eval(t, "D.hl(D.node(${DevTools.js(p)}));return ''")
        detail = when (mode) {
            "attrs" -> DevTools.eval(t, "var n=D.node(${DevTools.js(p)});var o=[];for(var i=0;i<n.attributes.length;i++)o.push(n.attributes[i].name+' = '+n.attributes[i].value);var r=n.getBoundingClientRect();o.push('');o.push('box: '+Math.round(r.width)+' × '+Math.round(r.height)+' at '+Math.round(r.left)+','+Math.round(r.top));return o.join('\\n')||'(no attributes)'")
            "styles" -> DevTools.eval(t, "var s=getComputedStyle(D.node(${DevTools.js(p)}));var k=['display','position','box-sizing','width','height','margin','padding','border','color','background-color','background-image','font-family','font-size','font-weight','line-height','text-align','flex','flex-direction','justify-content','align-items','gap','grid-template-columns','overflow','z-index','opacity','transform','top','left','right','bottom','visibility','cursor'];return k.map(function(x){return x+': '+s.getPropertyValue(x)+';'}).join('\\n')")
            else -> DevTools.eval(t, "return D.node(${DevTools.js(p)}).outerHTML.slice(0,60000)")
        }
    }
    LaunchedEffect(t.url) { children.clear(); expanded.clear(); load(emptyList()); expanded.add("") }
    // Picked from the page (tap an element after "Pick").
    val picked = PickBridge.picked
    LaunchedEffect(picked) { picked?.let { p ->
        for (k in 0..p.size) { val key = p.take(k).joinToString(","); if (key !in expanded) expanded.add(key); if (children[key] == null) load(p.take(k)) }
        inspect(p); PickBridge.picked = null
    } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(6.dp).horizontalScroll(rememberScrollState())) {
            SmallBtn("Pick element") { scope.launch { PickBridge.arm(t) } }
            SmallBtn("Refresh") { scope.launch { children.clear(); expanded.clear(); load(emptyList()); expanded.add("") } }
            if (selected != null) {
                SmallBtn("HTML") { mode = "html"; scope.launch { inspect(selected!!) } }
                SmallBtn("Attributes") { mode = "attrs"; scope.launch { inspect(selected!!) } }
                SmallBtn("Styles") { mode = "styles"; scope.launch { inspect(selected!!) } }
                SmallBtn("Edit HTML") { scope.launch { editing = DevTools.eval(t, "return D.node(${DevTools.js(selected!!)}).outerHTML") } }
                SmallBtn("Hide") { scope.launch { DevTools.eval(t, "var n=D.node(${DevTools.js(selected!!)});n.style.display=n.style.display==='none'?'':'none';return ''") } }
                SmallBtn("Delete") { scope.launch { DevTools.eval(t, "D.node(${DevTools.js(selected!!)}).remove();return ''"); val parent = selected!!.dropLast(1); selected = null; detail = ""; load(parent) } }
                SmallBtn("Scroll to") { scope.launch { DevTools.eval(t, "var n=D.node(${DevTools.js(selected!!)});n.scrollIntoView({block:'center'});setTimeout(function(){D.hl(n)},300);return ''") } }
            }
        }
        Row(Modifier.fillMaxSize()) {
            // DOM tree
            val rows = buildList {
                fun walk(key: String, depth: Int) {
                    children[key]?.forEach { n ->
                        add(depth to n)
                        val k = n.path.joinToString(",")
                        if (k in expanded) walk(k, depth + 1)
                    }
                }
                add(0 to DomNode(emptyList(), "<html>", 1, "")); if ("" in expanded) walk("", 1)
            }
            LazyColumn(Modifier.weight(1f).fillMaxHeight()) {
                items(rows) { (depth, n) ->
                    val k = n.path.joinToString(",")
                    val open = k in expanded
                    Row(Modifier.fillMaxWidth().background(if (selected == n.path) C.agent.copy(alpha = .14f) else Color.Transparent)
                        .clickable { scope.launch { inspect(n.path) } }.padding(start = (6 + depth * 12).dp, end = 6.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (n.kids > 0) (if (open) "▾" else "▸") else " ", color = C.faint, fontSize = 12.sp, fontFamily = MonoF,
                            modifier = Modifier.clickable(enabled = n.kids > 0) { scope.launch { if (open) expanded.remove(k) else { if (children[k] == null) load(n.path); expanded.add(k) } } }.padding(end = 4.dp))
                        Column {
                            Mono(n.label, Color(0xFF7FB2F0), 11.5f, 2)
                            if (n.text.isNotBlank()) Mono(n.text, C.muted, 11f, 1)
                        }
                    }
                }
            }
            if (selected != null) {
                Box(Modifier.width(1.dp).fillMaxHeight().background(C.line))
                SelectionContainer(Modifier.weight(1f).fillMaxHeight()) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(8.dp)) { Mono(detail, C.text, 11f) }
                }
            }
        }
    }
    editing?.let { html ->
        var v by remember(html) { mutableStateOf(html) }
        AlertDialog(onDismissRequest = { editing = null }, containerColor = C.surface,
            title = { Text("Edit as HTML", color = C.text) },
            text = { OutlinedTextField(v, { v = it }, Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 360.dp), textStyle = TextStyle(fontFamily = MonoF, fontSize = 12.sp, color = C.text), colors = fieldColors()) },
            confirmButton = { TextButton({ val p = selected; editing = null; if (p != null) scope.launch { DevTools.eval(t, "D.node(${DevTools.js(p)}).outerHTML=${DevTools.quote(v)};return ''"); load(p.dropLast(1)) } }) { Text("Apply", color = C.agent) } },
            dismissButton = { TextButton({ editing = null }) { Text("Cancel", color = C.muted) } })
    }
}

/** "Pick element": the next tap on the page selects that element in Elements instead of clicking it. */
object PickBridge {
    var picked by mutableStateOf<List<Int>?>(null)
    class Js { @android.webkit.JavascriptInterface fun picked(p: String) { val a = runCatching { JSONArray(p) }.getOrNull() ?: return; val l = (0 until a.length()).map { a.getInt(it) }; android.os.Handler(android.os.Looper.getMainLooper()).post { picked = l } } }
    suspend fun arm(t: Tab) {
        t.web ?: return
        act.toast("Tap any element on the page")
        DevTools.eval(t, "if(!window.CairnDevPick)return '';var mv=function(e){var x=e.touches?e.touches[0]:e;D.hl(document.elementFromPoint(x.clientX,x.clientY))};" +
            "var h=function(e){e.preventDefault();e.stopPropagation();document.removeEventListener('click',h,true);document.removeEventListener('touchmove',mv,true);var el=e.target;D.hl(el);CairnDevPick.picked(JSON.stringify(D.path(el)))};" +
            "document.addEventListener('click',h,true);document.addEventListener('touchmove',mv,true);return ''")
    }
}

// ---------------------------------------------------------------- Network
@Composable
private fun NetworkPane(t: Tab) {
    val scope = rememberCoroutineScope()
    val tick = DevLog.tick.intValue
    var filter by remember { mutableStateOf("all") }
    var q by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<DevLog.Req?>(null) }
    var timing by remember(t.url) { mutableStateOf<Map<String, JSONObject>>(emptyMap()) }
    val all = remember(tick, t.id) { synchronized(DevLog.of(t).net) { DevLog.of(t).net.toList() } }
    LaunchedEffect(tick / 8, t.url) {
        val r = DevTools.eval(t, "return JSON.stringify(performance.getEntriesByType('resource').concat(performance.getEntriesByType('navigation')).slice(-500).map(function(e){return {u:e.name,d:Math.round(e.duration),s:e.transferSize||0,b:e.decodedBodySize||0,st:e.responseStatus||0,p:e.nextHopProtocol||''}}))")
        val a = runCatching { JSONArray(r) }.getOrNull()
        if (a != null) timing = (0 until a.length()).associate { a.getJSONObject(it).let { o -> o.getString("u") to o } }
    }
    val list = all.filter { (filter == "all" || it.type == filter || (filter == "blocked" && it.blocked) || (filter == "errors" && (it.status >= 400 || it.status < 0))) && (q.isBlank() || it.url.contains(q, true)) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(6.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            listOf("all", "document", "fetch", "script", "stylesheet", "image", "font", "media", "errors", "blocked").forEach { k ->
                Text(k.replaceFirstChar { it.uppercase() }, color = if (filter == k) C.text else C.faint, fontSize = 12.sp, modifier = Modifier.padding(end = 4.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (filter == k) C.surface2 else Color.Transparent).clickable { filter = k }.padding(horizontal = 8.dp, vertical = 5.dp))
            }
            SmallBtn("Clear") { DevLog.clearNet(t) }
            SmallBtn("Reload") { Browser.reload(t) }
        }
        BasicTextField(q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp).clip(RoundedCornerShape(8.dp)).background(C.surface2).padding(8.dp),
            textStyle = TextStyle(color = C.text, fontSize = 12.sp, fontFamily = MonoF), singleLine = true, cursorBrush = SolidColor(C.agent),
            decorationBox = { inner -> if (q.isEmpty()) Text("Filter URLs", color = C.faint, fontSize = 12.sp); inner() })
        val totalKb = all.sumOf { (timing[it.url]?.optLong("s") ?: 0L) } / 1024
        Mono("${list.size} / ${all.size} requests · ${totalKb} kB transferred · ${all.count { it.blocked }} blocked by Shield", C.faint, 11f, 1, Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            items(list.asReversed(), key = { it.id }) { r ->
                val tm = timing[r.url]
                val st = when { r.blocked -> "blocked"; r.status != 0 -> if (r.status < 0) "failed" else r.status.toString(); (tm?.optInt("st") ?: 0) > 0 -> tm!!.optInt("st").toString(); tm != null -> "200"; else -> "…" }
                val bad = r.blocked || r.status >= 400 || r.status < 0
                Row(Modifier.fillMaxWidth().clickable { open = r }.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Mono(st, if (bad) C.err else C.ok, 11f, 1, Modifier.width(52.dp))
                    Column(Modifier.weight(1f)) {
                        Mono(r.url.substringAfterLast('/').substringBefore('?').ifBlank { r.url.removePrefix("https://") }.take(80), if (bad) C.err else C.text, 11.5f, 1)
                        Mono("${r.method} · ${r.type} · ${app.cairn.browser.data.hostOf(r.url)}", C.faint, 10.5f, 1)
                    }
                    Mono(tm?.let { "${it.optInt("d")} ms\n${(it.optLong("s").takeIf { s -> s > 0 } ?: it.optLong("b")) / 1024} kB" } ?: "", C.muted, 10.5f, 2)
                }
                HorizontalDivider(color = C.line.copy(alpha = .5f))
            }
        }
    }
    open?.let { r ->
        val tm = timing[r.url]
        AlertDialog(onDismissRequest = { open = null }, containerColor = C.surface,
            title = { Text("${r.method} ${r.type}", color = C.text, fontSize = 16.sp) },
            text = { SelectionContainer { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Mono(r.url, C.text, 11.5f)
                Spacer(Modifier.height(8.dp))
                Mono("Status: ${if (r.blocked) "blocked by Shield" else if (r.status != 0) "${r.status} ${r.note}" else (tm?.optInt("st")?.takeIf { it > 0 }?.toString() ?: "ok")}", C.muted, 11.5f)
                tm?.let { Mono("Time: ${it.optInt("d")} ms · transfer ${it.optLong("s")} B · body ${it.optLong("b")} B · ${it.optString("p")}", C.muted, 11.5f) }
                Spacer(Modifier.height(8.dp)); Text("Request headers", color = C.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                if (r.headers.isEmpty()) Mono("(none exposed)", C.faint, 11f)
                r.headers.forEach { (k, v) -> Mono("$k: $v", C.muted, 11f) }
            } } },
            confirmButton = {
                Row {
                    TextButton({ copy("curl '${r.url}' -X ${r.method}" + r.headers.entries.joinToString("") { " -H '${it.key}: ${it.value}'" }); open = null }) { Text("Copy as cURL", color = C.agent) }
                    TextButton({ copy(r.url); open = null }) { Text("Copy URL", color = C.agent) }
                }
            },
            dismissButton = { TextButton({ Browser.newTab(r.url); open = null; DevTools.open = false }) { Text("Open", color = C.muted) } })
    }
}

private fun copy(s: String) {
    val cm = act.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    cm.setPrimaryClip(android.content.ClipData.newPlainText("Cairn DevTools", s)); act.toast("Copied")
}

// ---------------------------------------------------------------- Storage
@Composable
private fun StoragePane(t: Tab) {
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf("local") } // local | session | cookies | indexeddb
    var rows by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var edit by remember { mutableStateOf<Pair<String, String>?>(null) }
    suspend fun load() {
        rows = when (kind) {
            "cookies" -> (CookieManager.getInstance().getCookie(t.url) ?: "").split(';').map { it.trim() }.filter { it.isNotEmpty() }.map { it.substringBefore('=') to it.substringAfter('=', "") }
            "indexeddb" -> DevTools.eval(t, "if(!indexedDB.databases)return '[]';indexedDB.databases().then(function(d){console.info('IndexedDB: '+JSON.stringify(d))});return '[]'").let { listOf("Database list" to "sent to Console (asynchronous)") }
            else -> {
                val r = DevTools.eval(t, "try{var s=${if (kind == "local") "localStorage" else "sessionStorage"},o=[];for(var i=0;i<s.length;i++){var k=s.key(i);o.push([k,String(s.getItem(k)).slice(0,4000)])}return JSON.stringify(o)}catch(e){return '[]'}")
                val a = runCatching { JSONArray(r) }.getOrDefault(JSONArray())
                (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } }
            }
        }
    }
    LaunchedEffect(kind, t.url) { load() }
    val store = if (kind == "local") "localStorage" else "sessionStorage"
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(6.dp).horizontalScroll(rememberScrollState())) {
            listOf("local" to "Local storage", "session" to "Session storage", "cookies" to "Cookies", "indexeddb" to "IndexedDB").forEach { (k, v) ->
                Text(v, color = if (kind == k) C.text else C.faint, fontSize = 12.sp, modifier = Modifier.padding(end = 4.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (kind == k) C.surface2 else Color.Transparent).clickable { kind = k }.padding(horizontal = 8.dp, vertical = 5.dp))
            }
            SmallBtn("Refresh") { scope.launch { load() } }
            SmallBtn("Add") { edit = "" to "" }
            SmallBtn("Clear all") { scope.launch {
                if (kind == "cookies") CookieManager.getInstance().let { cm -> rows.forEach { (k, _) -> cm.setCookie(t.url, "$k=; Max-Age=0; path=/") }; cm.flush() }
                else DevTools.eval(t, "try{$store.clear()}catch(e){};return ''")
                load()
            } }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(rows) { (k, v) ->
                Row(Modifier.fillMaxWidth().clickable { edit = k to v }.padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Mono(k, Color(0xFF7FB2F0), 11.5f, 2, Modifier.weight(.4f)); Spacer(Modifier.width(8.dp)); Mono(v, C.muted, 11.5f, 3, Modifier.weight(.6f))
                }
                HorizontalDivider(color = C.line.copy(alpha = .5f))
            }
            if (rows.isEmpty()) item { Mono("Empty", C.faint, modifier = Modifier.padding(12.dp)) }
        }
    }
    edit?.let { (k0, v0) ->
        var k by remember(k0) { mutableStateOf(k0) }; var v by remember(v0) { mutableStateOf(v0) }
        AlertDialog(onDismissRequest = { edit = null }, containerColor = C.surface, title = { Text(if (k0.isEmpty()) "Add item" else "Edit item", color = C.text) },
            text = { Column {
                OutlinedTextField(k, { k = it }, Modifier.fillMaxWidth(), label = { Text("Key") }, singleLine = true, colors = fieldColors())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(v, { v = it }, Modifier.fillMaxWidth().heightIn(max = 240.dp), label = { Text("Value") }, colors = fieldColors(), textStyle = TextStyle(fontFamily = MonoF, fontSize = 12.sp, color = C.text))
            } },
            confirmButton = { TextButton({ edit = null; scope.launch {
                if (kind == "cookies") { CookieManager.getInstance().setCookie(t.url, "$k=$v; path=/"); CookieManager.getInstance().flush() }
                else DevTools.eval(t, "try{${if (k0.isNotEmpty() && k0 != k) "$store.removeItem(${DevTools.quote(k0)});" else ""}$store.setItem(${DevTools.quote(k)},${DevTools.quote(v)})}catch(e){};return ''")
                load()
            } }) { Text("Save", color = C.agent) } },
            dismissButton = { Row {
                if (k0.isNotEmpty()) TextButton({ edit = null; scope.launch {
                    if (kind == "cookies") CookieManager.getInstance().setCookie(t.url, "$k0=; Max-Age=0; path=/") else DevTools.eval(t, "try{$store.removeItem(${DevTools.quote(k0)})}catch(e){};return ''")
                    load()
                } }) { Text("Delete", color = C.err) }
                TextButton({ edit = null }) { Text("Cancel", color = C.muted) }
            } })
    }
}

// ---------------------------------------------------------------- Sources
@Composable
private fun SourcesPane(t: Tab) {
    val scope = rememberCoroutineScope()
    var files by remember(t.url) { mutableStateOf<List<String>>(emptyList()) }
    var shown by remember(t.url) { mutableStateOf("(page)") }
    var body by remember(t.url) { mutableStateOf("") }
    LaunchedEffect(t.url) {
        val r = DevTools.eval(t, "var o=[];document.querySelectorAll('script[src]').forEach(function(s){o.push(s.src)});document.querySelectorAll('link[rel=stylesheet][href]').forEach(function(s){o.push(s.href)});return JSON.stringify(o)")
        files = runCatching { JSONArray(r).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())
        body = DevTools.eval(t, "return '<!DOCTYPE html>\\n'+document.documentElement.outerHTML.slice(0,200000)")
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(6.dp).horizontalScroll(rememberScrollState())) {
            (listOf("(page)") + files).forEach { f ->
                Text(if (f == "(page)") "Page HTML" else f.substringAfterLast('/').substringBefore('?').take(32).ifBlank { f.take(32) }, color = if (shown == f) C.text else C.faint, fontSize = 12.sp,
                    modifier = Modifier.padding(end = 4.dp).clip(RoundedCornerShape(8.dp)).background(if (shown == f) C.surface2 else Color.Transparent).clickable {
                        shown = f; scope.launch {
                            body = if (f == "(page)") DevTools.eval(t, "return '<!DOCTYPE html>\\n'+document.documentElement.outerHTML.slice(0,200000)")
                            else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                runCatching { okhttp3.OkHttpClient().newCall(okhttp3.Request.Builder().url(f).header("User-Agent", Browser.mobileUa()).build()).execute().use { it.body?.string().orEmpty().take(300_000) } }.getOrElse { "Couldn't load: ${it.message}" }
                            }
                        }
                    }.padding(horizontal = 8.dp, vertical = 5.dp))
            }
            SmallBtn("Copy") { copy(body) }
        }
        SelectionContainer(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(8.dp)) { Mono(body.take(120_000), C.text, 11f) }
        }
    }
}

// ---------------------------------------------------------------- Performance
@Composable
private fun PerfPane(t: Tab) {
    val scope = rememberCoroutineScope()
    var info by remember(t.url) { mutableStateOf("") }
    suspend fun load() {
        info = DevTools.eval(t, """var n=performance.getEntriesByType('navigation')[0]||{};var r=performance.getEntriesByType('resource');var p=performance.getEntriesByType('paint');
var o=[];function f(x){return x?Math.round(x)+' ms':'—'}
o.push('URL: '+location.href);o.push('Protocol: '+(n.nextHopProtocol||'?'));o.push('');
o.push('DNS lookup: '+f(n.domainLookupEnd-n.domainLookupStart));o.push('Connect + TLS: '+f(n.connectEnd-n.connectStart));o.push('Time to first byte: '+f(n.responseStart-n.requestStart));
o.push('Download HTML: '+f(n.responseEnd-n.responseStart));o.push('DOM interactive: '+f(n.domInteractive));o.push('DOMContentLoaded: '+f(n.domContentLoadedEventEnd));o.push('Load event: '+f(n.loadEventEnd));
p.forEach(function(x){o.push(x.name+': '+f(x.startTime))});o.push('');
var tot=0,b={};r.forEach(function(x){tot+=x.transferSize||0;b[x.initiatorType]=(b[x.initiatorType]||0)+1});
o.push('Resources: '+r.length+' ('+Object.keys(b).map(function(k){return k+' '+b[k]}).join(', ')+')');o.push('Transferred: '+Math.round(tot/1024)+' kB');
var slow=r.slice().sort(function(a,b){return b.duration-a.duration}).slice(0,8);o.push('');o.push('Slowest:');slow.forEach(function(x){o.push('  '+Math.round(x.duration)+' ms  '+x.name.slice(0,90))});
if(performance.memory)o.push('','JS heap: '+Math.round(performance.memory.usedJSHeapSize/1048576)+' / '+Math.round(performance.memory.jsHeapSizeLimit/1048576)+' MB');
o.push('','DOM nodes: '+document.getElementsByTagName('*').length);o.push('Viewport: '+innerWidth+'×'+innerHeight+' @'+devicePixelRatio+'x');o.push('User agent: '+navigator.userAgent);
o.push('Cookies enabled: '+navigator.cookieEnabled+' · Online: '+navigator.onLine+' · Language: '+navigator.language);
o.push('Service worker: '+(navigator.serviceWorker&&navigator.serviceWorker.controller?'active':'none'));
return o.join('\n')""")
    }
    LaunchedEffect(t.url) { load() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(6.dp)) { SmallBtn("Refresh") { scope.launch { load() } }; SmallBtn("Copy") { copy(info) } }
        SelectionContainer(Modifier.fillMaxSize()) { Column(Modifier.verticalScroll(rememberScrollState()).padding(10.dp)) { Mono(info, C.text, 11.5f) } }
    }
}

// ---------------------------------------------------------------- More
@Composable
private fun MorePane(t: Tab) {
    var remote by remember { mutableStateOf(Prefs.remoteDebug) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
        Row2(Ic.Code, "Full in-page inspector", "Eruda: DOM, console, network, resources, snippets and more, inside the page", onClick = { DevTools.eruda(t) })
        Toggle(Ic.DesktopWindows, "Remote debugging over USB", if (remote) "On · open chrome://inspect on your computer, connect the phone with USB debugging" else "Inspect Cairn tabs from Chrome on a computer", remote) {
            remote = it; Prefs.remoteDebug = it; runCatching { android.webkit.WebView.setWebContentsDebuggingEnabled(it) }
        }
        Row2(Ic.DesktopWindows, if (t.desktop) "Switch to mobile site" else "Request desktop site", "Responsive check: reloads with a desktop user agent and viewport", onClick = { Browser.setDesktop(t, !t.desktop) })
        Row2(Ic.Refresh, "Hard reload", "Reloads the page bypassing the cache", onClick = { t.web?.let { w -> w.clearCache(false); w.reload() } })
        Row2(Ic.DeleteSweep, "Clear site data", "Cookies, local and session storage for ${t.host}", onClick = {
            CookieManager.getInstance().let { cm -> cm.getCookie(t.url)?.split(';')?.forEach { c -> cm.setCookie(t.url, c.substringBefore('=').trim() + "=; Max-Age=0; path=/") }; cm.flush() }
            t.web?.evaluateJavascript("try{localStorage.clear();sessionStorage.clear()}catch(e){}", null); act.toast("Site data cleared"); Browser.reload(t)
        })
        Row2(Ic.ContentCopy, "Copy page URL", t.url, onClick = { copy(t.url) })
    }
}
