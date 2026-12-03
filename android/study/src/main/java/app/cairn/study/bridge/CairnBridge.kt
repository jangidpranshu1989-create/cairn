package app.cairn.study.bridge

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

/**
 * Cairn Study × Cairn browser. The Cairn browser exposes a signature-checked ContentProvider
 * (`content://app.cairn.browser.web`) that runs Cairn Search and live browsing in a real background WebView on this
 * phone. Cairn Study is signed with the same key as the browser and Cairn Chat, so it can use the same bridge: the
 * AI teacher gets fresh, region-correct pages (CBSE circulars, NCERT chapters, board date sheets) instead of guesses.
 */
object CairnBridge {
    const val BROWSER = "app.cairn.browser"
    const val CHAT = "app.cairn.chat"
    private const val AUTHORITY = "app.cairn.browser.web"
    private val uri: Uri = Uri.parse("content://$AUTHORITY")

    fun installed(ctx: Context, pkg: String = BROWSER) = runCatching { ctx.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    /** Same signing key as this app (required by the browser before it answers). */
    fun trusted(ctx: Context) = installed(ctx) && ctx.packageManager.checkSignatures(ctx.packageName, BROWSER) == PackageManager.SIGNATURE_MATCH

    fun available(ctx: Context): Boolean = runCatching { trusted(ctx) && ctx.packageManager.resolveContentProvider(AUTHORITY, 0) != null }.getOrDefault(false)

    /** Status line for Settings / the teacher header. */
    fun status(ctx: Context): String = when {
        available(ctx) -> "Connected — live web through Cairn browser"
        installed(ctx) -> "Cairn browser found, but it's signed with a different key (install both from the same Cairn release)"
        else -> "Cairn browser not installed — live web falls back to Groq search"
    }

    private suspend fun call(ctx: Context, method: String, args: JSONObject, ms: Long): JSONObject = withContext(Dispatchers.IO) {
        withTimeout(ms) {
            val b = ctx.contentResolver.call(uri, method, args.toString(), null) ?: throw IllegalStateException("Cairn browser didn't answer")
            b.getString("error")?.let { throw IllegalStateException(it) }
            JSONObject(b.getString("json") ?: "{}")
        }
    }

    /** Cairn Search; [read] = how many top results to also read in full (0..3). */
    suspend fun search(ctx: Context, query: String, read: Int = 2): JSONObject = call(ctx, "search", JSONObject().put("query", query).put("read", read.coerceIn(0, 3)), 15_000)

    /** Live browsing in a background WebView: action = open | click | search | back. */
    suspend fun browse(ctx: Context, action: String, url: String? = null, target: String? = null, query: String? = null, session: String = "study"): JSONObject {
        val a = JSONObject().put("action", action).put("session", session)
        url?.let { a.put("url", it) }; target?.let { a.put("target", it) }; query?.let { a.put("query", it) }
        return call(ctx, "browse", a, 26_000).also { it.remove("shot") }
    }

    /** Opens a link in the Cairn browser (falls back to any browser). */
    fun open(ctx: Context, url: String) {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (installed(ctx)) runCatching { ctx.startActivity(Intent(i).setPackage(BROWSER)); return }
        runCatching { ctx.startActivity(i) }
    }

    /** Hands a question to Cairn Chat when the student wants the full chat experience. */
    fun askChat(ctx: Context, text: String): Boolean = runCatching {
        ctx.startActivity(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).setPackage(CHAT).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    }.getOrDefault(false)
}
