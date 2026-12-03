package app.cairn.study.ui

import android.annotation.SuppressLint
import android.graphics.Color as AColor
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONArray
import org.json.JSONObject

/** JS → Kotlin bridge for the note renderer (only local assets are ever loaded in this WebView). */
class MdBridge(val onToggle: (Int) -> Unit, val onWiki: (String) -> Unit, val onUrl: (String) -> Unit, val onHeight: (Int) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    @JavascriptInterface fun toggle(i: Int) = main.post { onToggle(i) }.let { }
    @JavascriptInterface fun wiki(t: String) = main.post { onWiki(t) }.let { }
    @JavascriptInterface fun url(u: String) = main.post { onUrl(u) }.let { }
    @JavascriptInterface fun height(px: Int) = main.post { onHeight(px) }.let { }
}

/**
 * Renders Markdown + LaTeX (KaTeX) + highlighted code + clickable checklists + [[wiki links]].
 * [wrap] = size to content (for chat bubbles); otherwise it fills and scrolls itself.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MdView(
    text: String, modifier: Modifier = Modifier, wrap: Boolean = false, titles: List<String> = emptyList(),
    onToggle: (Int) -> Unit = {}, onWiki: (String) -> Unit = {}, onUrl: (String) -> Unit = {},
) {
    val light = !P.dark
    var heightPx by remember { mutableIntStateOf(0) }
    val toggle by rememberUpdatedState(onToggle); val wiki by rememberUpdatedState(onWiki); val url by rememberUpdatedState(onUrl)
    val state = remember { object { var ready = false; var pending: String? = null } }
    val payload = "show(${JSONObject.quote(text)},${JSONObject().put("light", light).put("compact", wrap).put("titles", JSONArray(titles))})"
    val m = if (wrap) modifier.fillMaxWidth().height(((heightPx.coerceAtLeast(20)) + 4).dp) else modifier
    AndroidView(
        modifier = m,
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(AColor.TRANSPARENT)
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                isVerticalScrollBarEnabled = !wrap
                if (wrap) { isHorizontalScrollBarEnabled = false; overScrollMode = WebView.OVER_SCROLL_NEVER }
                addJavascriptInterface(MdBridge({ toggle(it) }, { wiki(it) }, { url(it) }, { h -> heightPx = (h).toInt() }), "Study")
                androidx.webkit.WebViewAssetLoader.Builder().addPathHandler("/assets/", androidx.webkit.WebViewAssetLoader.AssetsPathHandler(ctx)).build().let { loader ->
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(view: WebView, request: android.webkit.WebResourceRequest) = loader.shouldInterceptRequest(request.url)
                        override fun onPageFinished(view: WebView, u: String) { state.ready = true; state.pending?.let { view.evaluateJavascript(it, null) } }
                        override fun shouldOverrideUrlLoading(view: WebView, req: android.webkit.WebResourceRequest) = true
                    }
                }
                loadUrl("https://appassets.androidplatform.net/assets/md/note.html")
            }
        },
        update = { w -> state.pending = payload; if (state.ready) w.evaluateJavascript(payload, null) },
    )
}
