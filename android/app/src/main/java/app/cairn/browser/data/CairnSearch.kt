package app.cairn.browser.data

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import app.cairn.browser.R
import app.cairn.browser.agent.Lang
import app.cairn.browser.agent.Llm
import app.cairn.browser.agent.NoAiException
import app.cairn.browser.browser.Favicons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.TimeUnit

/** One web result. [n] is its citation number in answers. */
data class WebResult(val n: Int, val title: String, val url: String, val snippet: String) {
    val host get() = hostOf(url)
    fun json() = JSONObject().put("n", n).put("title", title).put("url", url).put("snippet", snippet).put("host", host).put("site", Sites.label(host).replaceFirstChar { it.uppercase() })
}

/**
 * Cairn Search: Cairn's own results page, served from inside the app at https://search.cairn/ (the host never reaches the network).
 * The page shows an AI answer streamed with numbered, linked sources, the web results and related searches —
 * all in Cairn's design. Results come from an independent index fetched on-device; nothing is branded by anyone else.
 */
object CairnSearch {
    const val HOST = "search.cairn"
    private lateinit var app: Context
    fun init(ctx: Context) { app = ctx.applicationContext }

    private val http = OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).callTimeout(7, TimeUnit.SECONDS).followRedirects(true).build()
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private val cache = object : LinkedHashMap<String, List<WebResult>>(32, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<WebResult>>?) = size > 30 }

    fun url(q: String) = "https://$HOST/?q=" + Uri.encode(q.trim())

    // ---------------------------------------------------------------- results
    fun results(q: String): List<WebResult> {
        val key = q.trim().lowercase()
        if (key.isEmpty()) return emptyList()
        synchronized(cache) { cache[key] }?.let { return it }
        // Two independent indexes in parallel, then fused: a page both DuckDuckGo and Bing rank high is far more likely
        // to be the right answer than the first hit of either one alone (reciprocal-rank fusion + consensus boost).
        val bingF = java.util.concurrent.CompletableFuture.supplyAsync { runCatching { bing(q) }.getOrDefault(emptyList()) }
        val ddg = runCatching { ddgHtml(q) }.getOrDefault(emptyList()).ifEmpty { runCatching { ddgLite(q) }.getOrDefault(emptyList()) }
        val bing = runCatching { bingF.get(if (ddg.isEmpty()) 9L else 4L, TimeUnit.SECONDS) }.getOrDefault(emptyList())
        var r = fuse(q, listOf(ddg, bing))
        // Nothing at all: retry once with a cleaner query (drops filler words like "please", "batao", "kya hai").
        if (r.isEmpty()) simplify(q).takeIf { it.isNotBlank() && it != q.trim() }?.let { q2 ->
            r = fuse(q2, listOf(runCatching { ddgHtml(q2) }.getOrDefault(emptyList()), runCatching { bing(q2) }.getOrDefault(emptyList())))
        }
        if (r.isNotEmpty()) synchronized(cache) { cache[key] = r }
        return r
    }

    /** Low-value hosts that rarely answer a question directly (pushed down, never removed). */
    private val WEAK = Regex("(^|\\.)(pinterest\\.[a-z.]+|facebook\\.com|instagram\\.com|tiktok\\.com|x\\.com|twitter\\.com|linkedin\\.com/posts|scribd\\.com|slideshare\\.net)$")
    /** Hosts that are usually reliable for facts. */
    private val STRONG = Regex("(^|\\.)(wikipedia\\.org|gov\\.in|nic\\.in|gov|edu|ac\\.in|who\\.int|britannica\\.com|reuters\\.com|thehindu\\.com|indianexpress\\.com|ndtv\\.com|bbc\\.com|bbc\\.co\\.uk|timesofindia\\.indiatimes\\.com|livemint\\.com|moneycontrol\\.com|github\\.com|stackoverflow\\.com|developer\\.android\\.com|mozilla\\.org)$")

    private fun canon(u: String) = u.substringBefore('#').removeSuffix("/").replace(Regex("^https?://(www\\.|m\\.)?"), "").lowercase()

    /** Reciprocal-rank fusion of several result lists, with a boost for consensus, reliable hosts and query-term matches. */
    internal fun fuse(q: String, lists: List<List<WebResult>>): List<WebResult> {
        val terms = q.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 }.toSet()
        data class Acc(var r: WebResult, var score: Double = 0.0, var hits: Int = 0)
        val acc = LinkedHashMap<String, Acc>()
        lists.forEach { list -> list.forEachIndexed { i, r ->
            val a = acc.getOrPut(canon(r.url)) { Acc(r) }
            a.score += 1.0 / (60 + i); a.hits++
            if (r.snippet.length > a.r.snippet.length) a.r = a.r.copy(snippet = r.snippet)
        } }
        return acc.values.onEach { a ->
            val h = a.r.host
            if (a.hits > 1) a.score *= 1.35
            if (STRONG.containsMatchIn(h)) a.score *= 1.15
            if (WEAK.containsMatchIn(h)) a.score *= 0.7
            if (terms.isNotEmpty()) {
                val text = (a.r.title + " " + a.r.snippet).lowercase()
                a.score *= 1.0 + 0.25 * terms.count { text.contains(it) } / terms.size
            }
        }.sortedByDescending { it.score }.take(10).mapIndexed { i, a -> a.r.copy(n = i + 1) }
    }

    private val FILLER = Regex("(?i)\\b(please|pls|plz|kindly|can you|could you|tell me|batao|bata do|btao|bta do|kya hai|kya h|kaun hai|kon hai|ke baare me|ke bare me|about|what is|who is|search|find|dhundo|dhoondo)\\b")
    internal fun simplify(q: String) = q.replace(FILLER, " ").replace(Regex("[?!.]+"), " ").replace(Regex("\\s+"), " ").trim()

    private fun strip(s: String) = android.text.Html.fromHtml(s, 0).toString().replace(Regex("\\s+"), " ").trim()
    private fun clean(u0: String): String? {
        var u = u0.replace("&amp;", "&")
        Regex("uddg=([^&]+)").find(u)?.let { u = Uri.decode(it.groupValues[1]) }
        if (u.startsWith("//")) u = "https:$u"
        if (!u.startsWith("http") || u.contains("duckduckgo.com/y.js") || u.contains("duckduckgo.com/l/?") && !u.contains("uddg")) return null
        return u
    }

    private fun get(url: String): String = http.newCall(Request.Builder().url(url).header("User-Agent", UA).header("Accept-Language", acceptLanguage()).build()).execute().use { it.body?.string().orEmpty() }
    private fun acceptLanguage() = java.util.Locale.getDefault().toLanguageTag() + ",en;q=0.8"

    private fun ddgHtml(q: String): List<WebResult> {
        val html = get("https://html.duckduckgo.com/html/?q=" + Uri.encode(q) + "&kl=" + region())
        val out = ArrayList<WebResult>()
        Regex("<a[^>]+class=\"result__a\"[^>]+href=\"([^\"]+)\"[^>]*>([\\s\\S]*?)</a>[\\s\\S]*?(?:<a[^>]+class=\"result__snippet\"[^>]*>([\\s\\S]*?)</a>|</div>)").findAll(html).forEach { m ->
            val u = clean(m.groupValues[1]) ?: return@forEach
            if (out.any { it.url == u }) return@forEach
            out += WebResult(out.size + 1, strip(m.groupValues[2]), u, strip(m.groupValues[3]).take(300))
        }
        return out.take(10)
    }

    private fun ddgLite(q: String): List<WebResult> {
        val html = get("https://lite.duckduckgo.com/lite/?q=" + Uri.encode(q) + "&kl=" + region())
        val links = Regex("<a[^>]+href=\"([^\"]+)\"[^>]+class=['\"]result-link['\"][^>]*>([\\s\\S]*?)</a>").findAll(html).toList()
        val snippets = Regex("<td class=['\"]result-snippet['\"][^>]*>([\\s\\S]*?)</td>").findAll(html).map { strip(it.groupValues[1]) }.toList()
        val out = ArrayList<WebResult>()
        links.forEachIndexed { i, m -> val u = clean(m.groupValues[1]) ?: return@forEachIndexed; if (out.none { it.url == u }) out += WebResult(out.size + 1, strip(m.groupValues[2]), u, snippets.getOrElse(i) { "" }.take(300)) }
        return out.take(10)
    }

    private fun bing(q: String): List<WebResult> {
        val html = get("https://www.bing.com/search?q=" + Uri.encode(q).replace("%20", "+") + "&form=QBLH&cc=" + Prefs.shoppingCountry.uppercase().ifBlank { "IN" })
        val out = ArrayList<WebResult>()
        Regex("<li class=\"b_algo\"[\\s\\S]*?</li>").findAll(html).forEach { li ->
            val h = Regex("<h2[^>]*>\\s*<a[^>]+href=\"([^\"]+)\"[^>]*>([\\s\\S]*?)</a>").find(li.value) ?: return@forEach
            var u = h.groupValues[1].replace("&amp;", "&")
            Regex("[?&]u=a1([^&]+)").find(u)?.let { m -> u = runCatching { String(android.util.Base64.decode(m.groupValues[1], android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP)) }.getOrDefault("") }
            if (!u.startsWith("http") || u.contains("bing.com/") || out.any { it.url == u }) return@forEach
            val p = Regex("<p[^>]*>([\\s\\S]*?)</p>").find(li.value)?.groupValues?.get(1).orEmpty()
            out += WebResult(out.size + 1, strip(h.groupValues[2]), u, strip(p).removePrefix("Web ").take(300))
            if (out.size >= 10) return out
        }
        return out
    }

    private fun region(): String = when (Prefs.shoppingCountry.uppercase()) { "IN" -> "in-en"; "US" -> "us-en"; "GB", "UK" -> "uk-en"; "CA" -> "ca-en"; "AU" -> "au-en"; "DE" -> "de-de"; "FR" -> "fr-fr"; else -> "wt-wt" }

    fun suggestions(q: String): List<String> = runCatching {
        val body = get("https://duckduckgo.com/ac/?type=list&q=" + Uri.encode(q))
        val a = JSONArray(body); val l = if (a.length() > 1 && a.get(1) is JSONArray) a.getJSONArray(1) else a
        (0 until l.length()).mapNotNull { l.optString(it).takeIf { s -> s.isNotBlank() && !s.equals(q, true) } }.take(6)
    }.getOrDefault(emptyList())

    /** Readable text of a page, for grounding answers. Small and fast: 4 s, 600 KB. */
    fun pageText(url: String, max: Int = 3500): String = runCatching {
        http.newBuilder().callTimeout(4, TimeUnit.SECONDS).build().newCall(Request.Builder().url(url).header("User-Agent", UA).header("Accept-Language", acceptLanguage()).build()).execute().use { r ->
            if (!r.isSuccessful || r.body?.contentType()?.subtype?.contains("html") != true) return@use ""
            val src = r.body!!.source(); src.request(600_000); val html = src.buffer.readUtf8(minOf(src.buffer.size, 600_000))
            val body = html.replace(Regex("(?is)<(script|style|noscript|svg|nav|footer|header|form|aside)[^>]*>.*?</\\1>"), " ")
            val main = Regex("(?is)<(article|main)[^>]*>(.*?)</\\1>").find(body)?.groupValues?.get(2) ?: body
            strip(main.replace(Regex("(?i)<(br|p|li|h[1-6]|div|tr)[^>]*>"), "\n")).take(max)
        }
    }.getOrDefault("")

    // ---------------------------------------------------------------- answer
    fun answerMessages(q: String, results: List<WebResult>, pages: Map<Int, String>): JSONArray {
        val lang = Llm.langInstruction(q)
        val today = java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG, java.util.Locale.ENGLISH).format(java.util.Date())
        val ctx = results.take(6).joinToString("\n\n") { r ->
            "[${r.n}] ${r.title}\nURL: ${r.url}\n" + (pages[r.n]?.takeIf { it.length > 200 } ?: r.snippet)
        }
        val sys = """You are Cairn, the answer engine inside the Cairn browser. Today is $today.
Answer the user's search using ONLY the numbered sources below. Cite every factual sentence with the source number in square brackets right after it, like [1] or [2][4]. Never invent sources, numbers or links.
Start with a direct 1–2 sentence answer. Then add short sections or bullets only if they help. Use **bold** for key facts. Keep it under 220 words.
Accuracy rules: prefer official, recent and well-known sources; for numbers, dates and prices use only values that appear in a source and mention when sources disagree. Answer exactly what was asked (the right person, product, model, year and place), not something similar.
If the sources do NOT clearly answer the question, do not guess: reply with the single word NO_ANSWER on the first line, then one short line (in the user's language) saying what is missing.
$lang"""
        return JSONArray().put(JSONObject().put("role", "system").put("content", sys))
            .put(JSONObject().put("role", "user").put("content", "Search: $q\n\nSources:\n$ctx"))
    }

    /** Fetches the top pages in parallel (bounded) so answers are grounded in more than snippets. */
    fun readTop(results: List<WebResult>, n: Int = 5): Map<Int, String> = runBlocking(Dispatchers.IO) {
        // Each page gets its own deadline, so one slow site can't throw away the pages that already arrived.
        results.take(n).map { r -> async { r.n to (withTimeoutOrNull(6_000) { pageText(r.url) } ?: "") } }.awaitAll()
            .filter { it.second.isNotBlank() }.toMap()
    }

    // ---------------------------------------------------------------- WebView integration
    fun handles(req: WebResourceRequest) = req.url.host == HOST
    fun intercept(req: WebResourceRequest, dark: Boolean): WebResourceResponse? {
        val u = req.url
        if (u.host != HOST) return null
        // Only Cairn's own page may call the API (no cross-site use of the user's AI quota).
        val origin = req.requestHeaders["Origin"] ?: req.requestHeaders["origin"]
        val path = u.path.orEmpty()
        if (path.startsWith("/api/")) {
            // Cross-site GETs (<img>, <script>, no-cors fetch) carry no Origin, so also require same-origin fetch metadata.
            val h = req.requestHeaders.mapKeys { it.key.lowercase() }
            val site = h["sec-fetch-site"]; val ref = h["referer"].orEmpty()
            val same = origin == "https://$HOST" || (origin == null && (site == "same-origin" || (site == null && ref.startsWith("https://$HOST/"))))
            if (!same) return text(403, "text/plain", "Forbidden")
        }
        return when {
            path == "/" || path.isEmpty() -> page(u.getQueryParameter("q").orEmpty(), dark)
            path == "/api/results" -> {
                val q = u.getQueryParameter("q").orEmpty()
                val r = results(q)
                val nav = r.firstOrNull()?.takeIf { q.trim().split(Regex("\\s+")).size <= 2 && Sites.isNavigational(q, it.host) }?.url
                val j = JSONObject().put("results", JSONArray(r.map { it.json() })).put("nav", nav ?: JSONObject.NULL)
                    .put("related", JSONArray(suggestions(q))).put("answers", Prefs.searchAnswers && Llm.configured)
                text(200, "application/json", j.toString())
            }
            path == "/api/answer" -> stream(u.getQueryParameter("q").orEmpty())
            path == "/icon" -> icon(u.getQueryParameter("h").orEmpty())
            path.startsWith("/font/") -> font(path.removePrefix("/font/"))
            else -> text(404, "text/plain", "Not found")
        }
    }

    private fun text(code: Int, mime: String, body: String) = WebResourceResponse(mime, "utf-8", code, if (code == 200) "OK" else "Error",
        mapOf("Cache-Control" to "no-store", "Access-Control-Allow-Origin" to "https://$HOST"), ByteArrayInputStream(body.toByteArray()))

    private fun page(q: String, dark: Boolean): WebResourceResponse {
        val tpl = app.assets.open("search.html").bufferedReader().use { it.readText() }
        val esc = q.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        val html = tpl.replace("{{Q}}", esc).replace("{{THEME}}", if (dark) "dark" else "light")
            .replace("{{LANG}}", if (Lang.detect(q) == "Hindi") "hi" else "en")
        return text(200, "text/html", html)
    }

    private fun stream(q: String): WebResourceResponse {
        val pin = PipedInputStream(16 * 1024); val out = PipedOutputStream(pin)
        Thread {
            try {
                val results = results(q)
                if (results.isEmpty()) { out.write("\u0000ERR:No results to answer from.".toByteArray()); return@Thread }
                val pages = readTop(results)
                Llm.streamBlocking(answerMessages(q, results, pages), tier = "smart", maxTokens = 900) { d -> out.write(d.toByteArray()); out.flush() }
            } catch (e: NoAiException) { runCatching { out.write("\u0000ERR:Cairn's AI isn't reachable right now. Check your connection.".toByteArray()) } }
            catch (e: Exception) { runCatching { out.write("\u0000ERR:${e.message ?: "The answer couldn't be generated."}".toByteArray()) } }
            finally { runCatching { out.close() } }
        }.apply { isDaemon = true }.start()
        return WebResourceResponse("text/plain", "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff"), pin)
    }

    private fun icon(host: String): WebResourceResponse {
        val b = runCatching { Favicons.fetchNow("https://$host") }.getOrNull() ?: return text(404, "text/plain", "")
        val o = ByteArrayOutputStream(); b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o)
        return WebResourceResponse("image/png", null, 200, "OK", mapOf("Cache-Control" to "max-age=604800"), ByteArrayInputStream(o.toByteArray()))
    }

    private fun font(name: String): WebResourceResponse {
        val id = when (name) { "regular" -> R.font.inter_regular; "medium" -> R.font.inter_medium; "semibold" -> R.font.inter_semibold; "display" -> R.font.inter_display_semibold; else -> return text(404, "text/plain", "") }
        return WebResourceResponse("font/ttf", null, 200, "OK", mapOf("Cache-Control" to "max-age=31536000", "Access-Control-Allow-Origin" to "*"), app.resources.openRawResource(id))
    }
}
