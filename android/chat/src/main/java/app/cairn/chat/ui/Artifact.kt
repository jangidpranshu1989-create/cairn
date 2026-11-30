package app.cairn.chat.ui

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.cairn.chat.data.Art
import app.cairn.chat.data.Chat
import org.json.JSONObject

private val RUNNABLE = setOf("html", "react", "svg", "mermaid")

fun artExt(a: Art) = when (a.type) {
    "html" -> "html"; "react" -> "jsx"; "svg" -> "svg"; "mermaid" -> "mmd"; "markdown" -> "md"
    else -> mapOf("python" to "py", "javascript" to "js", "typescript" to "ts", "kotlin" to "kt", "java" to "java", "sql" to "sql", "bash" to "sh", "c" to "c", "cpp" to "cpp", "go" to "go", "rust" to "rs").getOrElse(a.language.lowercase()) { "txt" }
}

/** Full-screen artifact viewer: live preview (sandboxed), code, versions, copy and share. */
@Composable
fun ArtifactViewer(start: Art, onDismiss: () -> Unit, onFix: (Art, String) -> Unit) {
    val ctx = LocalContext.current
    val versions = remember(start.id, Chat.messages.size) { Chat.versions(start.id).ifEmpty { listOf(start) } }
    var cur by remember(start) { mutableStateOf(versions.firstOrNull { it.version == start.version } ?: start) }
    var tab by remember(start) { mutableStateOf(if (cur.type in RUNNABLE || cur.type == "markdown") 0 else 1) }
    var error by remember(cur) { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BackHandler { onDismiss() }
        Column(Modifier.fillMaxSize().background(C.bg).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Ic.Close, "Close", tint = C.text) }
                Column(Modifier.weight(1f)) {
                    Text(cur.title, color = C.text, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${cur.type.replaceFirstChar { it.uppercase() }}${if (versions.size > 1) " · v${cur.version} of ${versions.size}" else ""}", color = C.muted, fontSize = 12.sp)
                }
                if (versions.size > 1) {
                    IconButton(onClick = { versions.getOrNull(versions.indexOf(cur) - 1)?.let { cur = it } }, enabled = versions.indexOf(cur) > 0) { Icon(Ic.ArrowBack, "Older version", tint = C.muted) }
                }
                if (tab == 0 && cur.type in RUNNABLE) IconButton(onClick = { error = null; reload++ }) { Icon(Ic.Refresh, "Reload preview", tint = C.muted) }
                IconButton(onClick = { copyText(ctx, cur.content) }) { Icon(Ic.Copy, "Copy", tint = C.muted) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Ic.MoreVert, "More", tint = C.muted) }
                    DropdownMenu(menu, { menu = false }, containerColor = C.surface2) {
                        DropdownMenuItem(text = { Text("Share code", color = C.text) }, leadingIcon = { Icon(Ic.Share, null, tint = C.muted) }, onClick = { menu = false; shareText(ctx, cur.content, cur.title) })
                        DropdownMenuItem(text = { Text("Save to Downloads", color = C.text) }, leadingIcon = { Icon(Ic.Download, null, tint = C.muted) }, onClick = { menu = false; saveText(ctx, "${cur.title}.${artExt(cur)}", cur.content) })
                        if (versions.size > 1 && cur != versions.last()) DropdownMenuItem(text = { Text("Latest version", color = C.text) }, leadingIcon = { Icon(Ic.Refresh, null, tint = C.muted) }, onClick = { menu = false; cur = versions.last() })
                    }
                }
            }
            if (cur.type in RUNNABLE || cur.type == "markdown") Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(C.surface2).padding(3.dp)) {
                listOf("Preview", "Code").forEachIndexed { i, t ->
                    Box(Modifier.clip(RoundedCornerShape(9.dp)).background(if (tab == i) C.surface else androidx.compose.ui.graphics.Color.Transparent).clickable { tab = i }.padding(horizontal = 18.dp, vertical = 7.dp)) {
                        Text(t, color = if (tab == i) C.text else C.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            error?.let { e ->
                Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.err.copy(alpha = .12f)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.WarningAmber, null, Modifier.size(16.dp), tint = C.err); Spacer(Modifier.width(8.dp))
                    Text(e, color = C.text, fontSize = 12.5.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onFix(cur, e) }) { Text("Ask Cairn to fix", color = C.agent, fontSize = 13.sp) }
                }
            }
            Box(Modifier.fillMaxSize().padding(top = 6.dp)) {
                when {
                    tab == 1 || cur.type == "code" -> Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) { CodeBlock(if (cur.type == "code") cur.language else artExt(cur), cur.content, preview = false) }
                    cur.type == "markdown" -> Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) { Markdown(cur.content, emptyList(), { openLink(ctx, it) }) }
                    else -> key(cur.id, cur.version, reload) { Sandbox(cur) { error = it } }
                }
            }
        }
    }
}

/**
 * Isolated origin per artifact: never Cairn Cloud's, and never shared between artifacts, so one artifact's code can't read
 * another's localStorage (or the app's or the server's).
 */
fun artOrigin(id: String): String = "https://${id.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.take(40).ifBlank { "a" }}.artifact.cairn.invalid/"

/**
 * Runs an artifact on-device: the bundled copy of Cairn Cloud's sandbox runner (server/web/chat/sandbox.html, copied into
 * assets at build time) is loaded top-level in an isolated origin with the artifact inlined, so previews work instantly,
 * offline and while the server is asleep. There is no JavaScript bridge into the app; errors come back as console lines.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun Sandbox(a: Art, onError: (String) -> Unit) {
    val ctx = LocalContext.current
    val html = remember(a.id, a.version, a.content) { runnerPage(ctx, a) }
    AndroidView(factory = { c ->
        WebView(c).apply {
            setBackgroundColor(android.graphics.Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mediaPlaybackRequiresUserGesture = true
            settings.setSupportMultipleWindows(false)
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                    val t = m.message()
                    if (t.startsWith("CAIRN_ERR:")) onError(t.removePrefix("CAIRN_ERR:").take(600))
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                    if (!req.isForMainFrame) return false
                    val u = req.url.toString()
                    if (u.startsWith(artOrigin(a.id))) return false // in-page anchors (#section) stay in the preview
                    if (u.startsWith("http://") || u.startsWith("https://")) openLink(ctx, u)
                    return true
                }
            }
            loadDataWithBaseURL(artOrigin(a.id), html, "text/html", "utf-8", null)
        }
    }, modifier = Modifier.fillMaxSize(), onRelease = { it.destroy() })
}

private var runnerCache: String? = null

/** The sandbox runner with `window.__CAIRN_ART` set before it runs, so it renders the artifact straight away. */
private fun runnerPage(ctx: android.content.Context, a: Art): String {
    val runner = runnerCache ?: ctx.assets.open("sandbox.html").bufferedReader().use { it.readText() }.also { runnerCache = it }
    // Escape every '<' so nothing in the artifact (</script>, <!--) can break out of the inline script.
    val json = JSONObject().put("type", a.type).put("title", a.title).put("content", a.content).toString().replace("<", "\\u003c")
    val inject = "<script>window.__CAIRN_ART=$json;</script>"
    val i = runner.indexOf("<script>")
    return if (i >= 0) runner.substring(0, i) + inject + runner.substring(i) else inject + runner
}

/** Writes text to Downloads/Cairn through MediaStore (no storage permission needed on Android 10+). */
fun saveText(ctx: android.content.Context, name: String, text: String) {
    runCatching {
        val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120)
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val v = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Downloads.DISPLAY_NAME, safe)
                put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/Cairn")
            }
            val uri = ctx.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: error("no uri")
            ctx.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
        } else {
            val dir = java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "Cairn").apply { mkdirs() }
            java.io.File(dir, safe).writeText(text)
        }
        toast("Saved to Downloads/Cairn")
    }.onFailure { toast("Couldn't save the file") }
}
