package app.kairo.live

import app.kairo.agent.*
import app.kairo.core.CalEvent
import app.kairo.data.*
import app.kairo.l10n.L
import app.kairo.l10n.Lang
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.URLDecoder
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * Live run against the real Kairo Cloud model (no scripted answers). Off by default; run with KAIRO_LIVE=1.
 * Search here is DuckDuckGo's HTML page (the JVM has no phone browser); on the phone the same agent uses the browser app.
 * Transcripts are written to build/live/ as proof.
 */
class LiveBehaviourTest {
    private val server = System.getenv("KAIRO_SERVER") ?: "https://cairn-cloud-zzhe.onrender.com"
    private val http = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(150, TimeUnit.SECONDS).callTimeout(180, TimeUnit.SECONDS).build()
    private val J = "application/json".toMediaType()
    private val out = File("build/live").apply { mkdirs() }
    private var token: String? = null

    private fun llm(m: JSONArray, t: JSONArray?): JSONObject {
        val tok = token ?: http.newCall(Request.Builder().url("$server/api/ai/device").post(JSONObject().put("platform", "kairo-android").toString().toRequestBody(J)).build()).execute()
            .use { JSONObject(it.body!!.string()).getString("token") }.also { token = it }
        val body = JSONObject().put("messages", m).put("tier", "smart").put("maxTokens", 1800).put("temperature", 0.2).put("stream", false).put("noTraining", true)
        if (t != null) body.put("tools", t)
        http.newCall(Request.Builder().url("$server/api/ai/chat").header("Authorization", "Bearer $tok").header("X-No-Training", "1").post(body.toString().toRequestBody(J)).build()).execute().use { r ->
            val s = r.body!!.string(); check(r.isSuccessful) { "AI ${r.code}: ${s.take(300)}" }
            val j = JSONObject(s); return j.optJSONObject("message") ?: j.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message") ?: j
        }
    }

    /** Real web search: DuckDuckGo HTML results, and the text of the first two pages. */
    private inner class WebBridge : BridgeApi {
        private fun get(u: String) = runCatching { http.newCall(Request.Builder().url(u).header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) Chrome/124 Safari/537.36").build()).execute().use { if (it.isSuccessful) it.body?.string().orEmpty() else "" } }.getOrDefault("")
        private fun text(html: String) = html.replace(Regex("(?is)<(script|style|noscript)[^>]*>.*?</\\1>"), " ").replace(Regex("<[^>]+>"), " ").replace(Regex("&nbsp;|&amp;|&#\\d+;"), " ").replace(Regex("\\s+"), " ").trim()
        override suspend fun search(query: String): JSONObject {
            val html = get("https://html.duckduckgo.com/html/?q=" + java.net.URLEncoder.encode(query, "UTF-8"))
            val res = JSONArray()
            Regex("(?s)<a[^>]*class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>.*?class=\"result__snippet\"[^>]*>(.*?)</a>").findAll(html).take(6).forEachIndexed { i, m ->
                var u = m.groupValues[1].replace("&amp;", "&"); Regex("uddg=([^&]+)").find(u)?.let { u = URLDecoder.decode(it.groupValues[1], "UTF-8") }
                if (u.startsWith("//")) u = "https:$u"
                if ("duckduckgo.com/y.js" in u) return@forEachIndexed
                val o = JSONObject().put("title", text(m.groupValues[2])).put("url", u).put("snippet", text(m.groupValues[3]))
                if (i < 2) o.put("text", text(get(u)).take(1800))
                res.put(o)
            }
            return JSONObject().put("results", res)
        }
        override suspend fun browse(session: String, action: String, extra: JSONObject): JSONObject {
            val u = extra.optString("url"); val h = get(u)
            return JSONObject().put("url", u).put("title", Regex("(?is)<title>(.*?)</title>").find(h)?.groupValues?.get(1)?.trim().orEmpty()).put("text", text(h).take(4000))
        }
    }
    private class NoVault : VaultApi { override fun has(handle: String) = false; override fun resolve(ref: String): String? = null; override fun secretValues() = emptyList<String>()
        override fun putOtp(code: String) = ""; override fun dropOtp(h: String) {} }
    private inner class Host(val dir: File) : AgentHost {
        override fun schedule(runId: String, delayMs: Long) {}; override fun needsYou(run: Run) {}; override fun finished(run: Run) {}
        override fun calendar(fromDays: Int, days: Int) = emptyList<CalEvent>(); override fun calendarAllowed() = false; override fun addGoal(g: Goal) {}
        /** A real file, written the way the phone's exporter writes Markdown (PDF needs Android's PdfDocument). */
        override fun export(d: Doc, format: String) = File(dir, d.title.replace(Regex("[^A-Za-z0-9 _-]"), "").trim() + "." + format).apply { writeText("# " + d.title + "\n\n" + d.md) }
    }

    private fun agent(): Pair<Agent, Store> { val st = Store(Files.createTempDirectory("live").toFile()); return Agent(st, NoVault(), ::llm, WebBridge(), Host(out), waiter = {}) to st }
    private fun ask(vararg t: String) = t.map { Msg(Store.id(), "user", it, Store.now()) }
    private fun save(name: String, q: String, r: Agent.ChatReply) = File(out, "$name.md").writeText("**User:** $q\n\n**Live steps:**\n" + r.steps.joinToString("\n") { "- [${it.kind}] ${it.text}" } +
        "\n\n**Kairo:**\n${r.text}\n\n**Sources (${r.sources.size}):**\n" + r.sources.mapIndexed { i, s -> "[${i + 1}] ${s.title} — ${s.url}" }.joinToString("\n") +
        "\n\n**Files:** " + r.files.joinToString { "${it.name} (${it.size} bytes)" })

    @Test fun live() = runBlocking {
        assumeTrue("set KAIRO_LIVE=1 to run against the real model", System.getenv("KAIRO_LIVE") == "1")
        L.lang = Lang.English // the app setting is English on purpose: replies must still follow the user
        // 1. Language mirror
        for ((name, q, want) in listOf(Triple("lang_hinglish", "yaar mujhe kal subah jaldi uthna hai, koi tips do", Lang.Hinglish), Triple("lang_english", "Give me three tips to wake up early", Lang.English),
            Triple("lang_hindi", "मुझे सुबह जल्दी उठने के तीन तरीके बताओ", Lang.Hindi))) {
            val (a, _) = agent(); val r = a.chatTurn("c", ask(q), null); save(name, q, r)
            assertEquals("$name: ${r.text}", want, app.kairo.core.LangDetect.of(r.text))
        }
        // 3. Research
        val rq = "Rajasthan mein PM Surya Ghar solar subsidy 2026 ka research karo: kitni subsidy, kaun eligible, apply kaise"
        val (ra, _) = agent(); val rr = ra.chatTurn("c", ask(rq), null); save("research", rq, rr)
        assertTrue("plan step", rr.steps.any { it.kind == "plan" })
        assertTrue("8+ sources, got ${rr.sources.size}", rr.sources.map { it.url }.distinct().size >= 8)
        assertTrue("cited", Regex("\\[\\d{1,2}]").containsMatchIn(rr.text))
        assertEquals("Hinglish reply", Lang.Hinglish, app.kairo.core.LangDetect.of(rr.text))
        // 4. File
        val fq = "photosynthesis pe ek chhota notes file bana do (md format)"
        val (fa, st) = agent(); val fr = fa.chatTurn("c", ask(fq), null); save("file", fq, fr)
        assertEquals(1, fr.files.size); assertTrue(File(fr.files[0].path).length() > 0); assertEquals(1, st.docs.value.size)
    }
}
