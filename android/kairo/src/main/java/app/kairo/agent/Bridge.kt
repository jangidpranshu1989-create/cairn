package app.kairo.agent

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Kairo × Cairn Browser. The browser's bridge (a signature-protected ContentProvider) runs live web search and real
 * WebView browsing on this phone, with the user's own logins in that browser: open, click, search, type, scroll,
 * read, plus `sessions` (which sites are logged in, cookie counts only) and `clear_site` (log out of one site).
 * "Login in secure browser" and "Take over" open the page in the Cairn browser itself.
 */
class Bridge(private val ctx: Context) : BridgeApi {
    companion object {
        const val PKG = "app.cairn.browser"
        const val AUTHORITY = "app.cairn.browser.web"
        /** The browser's APK on the project's GitHub releases (signed with the same key). */
        const val DOWNLOAD = "https://github.com/jangidpranshu1989-create/cairn/releases/latest/download/Cairn-Android.apk"
    }
    private val uri = Uri.parse("content://$AUTHORITY")

    fun installed(): Boolean = runCatching { ctx.packageManager.getPackageInfo(PKG, 0); true }.getOrDefault(false)
    /** Installed, signed with the same key, and new enough to have the bridge. */
    fun available(): Boolean = runCatching {
        installed() && ctx.packageManager.checkSignatures(ctx.packageName, PKG) == PackageManager.SIGNATURE_MATCH && ctx.packageManager.resolveContentProvider(AUTHORITY, 0) != null
    }.getOrDefault(false)

    class BridgeException(msg: String) : Exception(msg)

    suspend fun call(method: String, args: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        if (!available()) throw BridgeException("bridge: browser not installed")
        val r = runCatching { ctx.contentResolver.call(uri, method, args.toString(), null) }.getOrElse { throw BridgeException("bridge: ${it.message}") }
            ?: throw BridgeException("bridge: no answer")
        r.getString("error")?.let { throw BridgeException(it) }
        JSONObject(r.getString("json") ?: "{}")
    }

    override suspend fun search(query: String) = search(query, 2)
    suspend fun search(query: String, read: Int) = call("search", JSONObject().put("query", query).put("read", read))
    override suspend fun browse(session: String, action: String, extra: JSONObject) = call("browse", extra.put("session", session).put("action", action))
    suspend fun sessions(domains: List<String>): Map<String, Int> {
        val out = call("sessions", JSONObject().put("domains", JSONArray(domains)))
        val a = out.optJSONArray("sites") ?: JSONArray()
        return (0 until a.length()).associate { a.getJSONObject(it).optString("domain") to a.getJSONObject(it).optInt("cookies") }
    }
    suspend fun clearSite(domain: String) = call("clear_site", JSONObject().put("domain", domain))

    /** Opens [url] in the Cairn browser (secure login, captcha, take over). Falls back to any browser. */
    fun install() = open(DOWNLOAD)
    fun open(url: String) {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(Intent(i).setPackage(PKG)) }.onFailure { runCatching { ctx.startActivity(i) } }
    }
}
