package app.cairn.chat.data

import android.net.Uri
import android.os.Bundle
import app.cairn.chat.ChatApp
import app.cairn.chat.ui.browserTrusted
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Cairn Chat × Cairn browser. When the Cairn browser (same signing key) is on this phone, the server asks it to run
 * web searches and live browsing for the answer: Cairn Search and a real WebView on the user's own network, so
 * JavaScript sites work and results match their region. Results go back to the server; it falls back on its own.
 */
object BrowserBridge {
    private const val AUTHORITY = "app.cairn.browser.web"
    private val uri = Uri.parse("content://$AUTHORITY")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val seen = java.util.Collections.synchronizedSet(LinkedHashSet<String>())

    /** The Cairn browser is installed, trusted, and new enough to have the bridge. */
    fun available(): Boolean = runCatching {
        val ctx = ChatApp.instance
        browserTrusted(ctx) && ctx.packageManager.resolveContentProvider(AUTHORITY, 0) != null
    }.getOrDefault(false)

    /** One {t:'client'} request from the answer stream (replays after a reconnect are ignored). */
    fun handle(ev: JSONObject) {
        val id = ev.optString("id"); if (id.isBlank() || !seen.add(id)) return
        if (ev.optLong("until") in 1 until System.currentTimeMillis()) return
        scope.launch {
            val out = runCatching { run(ev.optString("tool"), ev.optJSONObject("args") ?: JSONObject()) }
            val body = out.getOrNull()?.let { JSONObject().put("result", it) } ?: JSONObject().put("error", out.exceptionOrNull()?.message ?: "failed")
            runCatching { Api.clientResult(id, body) }
        }
    }

    private fun run(tool: String, args: JSONObject): JSONObject? {
        val r: Bundle = ChatApp.instance.contentResolver.call(uri, tool, args.toString(), null) ?: return null
        r.getString("error")?.let { throw IllegalStateException(it) }
        return r.getString("json")?.let { JSONObject(it) }
    }
}
