package app.cairn.browser.browser

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableIntStateOf
import java.util.concurrent.ConcurrentHashMap

/**
 * What Developer tools shows for each tab: console messages and every network request the page made.
 * Filled from WebView callbacks (any thread) and kept small (newest 400 of each per tab).
 */
object DevLog {
    data class Console(val level: String, val text: String, val source: String, val line: Int, val at: Long = System.currentTimeMillis())
    data class Req(val id: Int, val url: String, val method: String, val type: String, val headers: Map<String, String>, val at: Long,
                   @Volatile var status: Int = 0, @Volatile var blocked: Boolean = false, @Volatile var note: String = "")

    class TabLog {
        val console = java.util.Collections.synchronizedList(ArrayList<Console>())
        val net = java.util.Collections.synchronizedList(ArrayList<Req>())
    }

    private val logs = ConcurrentHashMap<Long, TabLog>()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var pending = false
    private var ids = 0
    /** Bumped (at most every 250 ms) whenever something new was logged, so the open panel refreshes. */
    val tick = mutableIntStateOf(0)

    fun of(t: Tab): TabLog = logs.getOrPut(t.id) { TabLog() }
    fun drop(t: Tab) { logs.remove(t.id) }

    private fun changed() {
        if (pending) return
        pending = true
        main.postDelayed({ pending = false; tick.intValue++ }, 250)
    }
    private fun <T> MutableList<T>.cap(n: Int) { synchronized(this) { while (size > n) removeAt(0) } }

    fun console(t: Tab, level: String, text: String, source: String = "", line: Int = 0) {
        val l = of(t).console; l.add(Console(level, text.take(20_000), source, line)); l.cap(400); changed()
    }
    fun request(t: Tab, url: String, method: String, mainFrame: Boolean, headers: Map<String, String>, blocked: Boolean = false): Req {
        val type = if (mainFrame) "document" else guessType(url, headers["Accept"].orEmpty())
        val r = Req(synchronized(this) { ++ids }, url, method, type, headers, System.currentTimeMillis(), blocked = blocked)
        val l = of(t).net
        if (mainFrame) synchronized(l) { l.clear() } // a new page starts a fresh list, like "Preserve log" off in Chrome
        l.add(r); l.cap(400); changed(); return r
    }
    fun httpError(t: Tab, url: String, status: Int, reason: String) {
        val l = of(t).net
        synchronized(l) { l.lastOrNull { it.url == url && it.status == 0 }?.let { it.status = status; it.note = reason } }
        changed()
    }
    fun failed(t: Tab, url: String, why: String) {
        val l = of(t).net
        synchronized(l) { l.lastOrNull { it.url == url }?.let { it.status = -1; it.note = why } }
        changed()
    }
    fun clearConsole(t: Tab) { of(t).console.clear(); changed() }
    fun clearNet(t: Tab) { of(t).net.clear(); changed() }

    private fun guessType(url: String, accept: String): String {
        val p = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            p.endsWith(".js") || p.endsWith(".mjs") -> "script"
            p.endsWith(".css") -> "stylesheet"
            Regex("\\.(png|jpe?g|gif|webp|avif|svg|ico|bmp)$").containsMatchIn(p) || accept.startsWith("image/") -> "image"
            Regex("\\.(woff2?|ttf|otf|eot)$").containsMatchIn(p) -> "font"
            Regex("\\.(mp4|webm|m3u8|mp3|m4a|ogg|ts)$").containsMatchIn(p) -> "media"
            accept.contains("text/html") -> "frame"
            accept.contains("json") || p.contains("/api/") || p.endsWith(".json") -> "fetch"
            else -> "other"
        }
    }
}
