package app.cairn.browser.agent

import app.cairn.browser.data.Api
import app.cairn.browser.data.ApiException
import app.cairn.browser.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

open class NoAiException(msg: String = "NO_AI") : Exception(msg)

/**
 * Every AI route failed. [attempts] lists each provider with its exact HTTP status / reason (e.g. "Cairn Cloud 404",
 * "Kilo 429"), so the UI can show a real diagnosis instead of a bare "Not found".
 */
class AiUnavailableException(val attempts: List<String>) : NoAiException("AI unavailable — " + attempts.joinToString(" · ")) {
    val summary get() = attempts.joinToString(" · ")
}

/**
 * Chat completions with OpenAI-format tool calling. Zero setup, no keys on the device (like Comet):
 *  1. Cairn server AI (your account quota when signed in, otherwise an anonymous per-install token). The server
 *     holds the provider keys (Groq → NVIDIA NIM → keyless fallback), so they never ship inside the APK.
 *  2. If the server is unreachable, a keyless OpenAI-compatible endpoint called straight from this phone.
 */
object Llm {
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).callTimeout(150, TimeUnit.SECONDS).build()
    private val JSON_T = "application/json".toMediaType()

    var lastProvider = ""; private set
    /** Always true: Cairn's AI is built in. Kept for callers that check before showing AI features. */
    val configured get() = true

    private fun body(messages: JSONArray, tools: JSONArray?, tier: String, json: Boolean, maxTokens: Int, temperature: Double, stream: Boolean) =
        JSONObject().put("messages", messages).put("tier", tier).put("maxTokens", maxTokens).put("temperature", temperature).put("stream", stream).also { b ->
            if (tools != null) b.put("tools", tools); if (json) b.put("json", true) }

    /** Server addresses to try: the configured one first, then the built-in default (covers a stale/mistyped address). */
    private fun bases(): List<String> {
        val cur = Prefs.server.trim().trimEnd('/').removeSuffix("/api").trimEnd('/')
        return listOf(cur, app.cairn.browser.BuildConfig.DEFAULT_SERVER.trimEnd('/')).filter { it.startsWith("http") }.distinct()
    }
    /** Anonymous device tokens for servers other than [Prefs.server] (that one lives in Prefs.anonAiToken). */
    private val altTokens = java.util.concurrent.ConcurrentHashMap<String, String>()
    private fun altToken(base: String): String? = altTokens[base] ?: runCatching {
        http.newCall(Request.Builder().url("$base/api/ai/device").post(JSONObject().put("platform", "android").toString().toRequestBody(JSON_T)).build()).execute().use { r ->
            if (!r.isSuccessful) throw ApiException(r.code, "device token ${r.code}")
            JSONObject(r.body?.string().orEmpty()).optString("token").takeIf { it.startsWith("anon_") }?.also { altTokens[base] = it }
        }
    }.getOrElse { if (it is ApiException) throw it; null }

    /** Opens a request to the Cairn server AI with the right credentials (account or anonymous device token). */
    private fun cloudCall(path: String, base: String = Prefs.server.trimEnd('/'), build: Request.Builder.() -> Unit): okhttp3.Response {
        if (base != Prefs.server.trimEnd('/')) {
            val t = altToken(base) ?: throw ApiException(503, "Cairn AI is unreachable")
            val r = http.newCall(Request.Builder().url("$base/api$path").header("Authorization", "Bearer $t").apply(build).build()).execute()
            if (r.code == 401) altTokens.remove(base)
            return r
        }
        if (Prefs.isSignedIn) return try { Api.authed { url(Api.ep(path)); build() } } catch (e: ApiException) { if (e.status == 401) anonCall(path, build) else throw e }
        return anonCall(path, build)
    }
    private fun anonCall(path: String, build: Request.Builder.() -> Unit): okhttp3.Response {
        val t = Api.anonToken() ?: throw ApiException(503, "Cairn AI is unreachable")
        val r = http.newCall(Request.Builder().url(Api.ep(path)).header("Authorization", "Bearer $t").apply(build).build()).execute()
        if (r.code == 401) { Prefs.anonAiToken = "" }
        return r
    }

    /** Progress line for the UI while Cairn waits for the server to wake ("Waking up Cairn Cloud…"). Set by Agent. */
    @Volatile var onStatus: ((String) -> Unit)? = null
    @Volatile private var lastWarm = 0L
    @Volatile private var lastCloudOk = 0L
    @Volatile private var downAt = 0L
    /**
     * Wakes Cairn Cloud in the background (app start, assistant opened, task started). Render's free tier sleeps
     * after 15 idle minutes and its edge answers 404 (x-render-routing: no-server) for the ~30-60 s it takes to
     * wake, so pinging early means the server is up by the time the first real AI request goes out.
     */
    fun warm() {
        val now = System.currentTimeMillis()
        if (now - lastWarm < 60_000 || now - lastCloudOk < 5 * 60_000) return
        lastWarm = now
        Thread {
            for (b in bases()) runCatching {
                http.newCall(Request.Builder().url("$b/api/health").header("Cache-Control", "no-cache").build()).execute().use { if (it.isSuccessful) lastCloudOk = System.currentTimeMillis() }
            }
        }.apply { isDaemon = true }.start()
    }

    private fun okText(r: okhttp3.Response): String = r.use {
        val t = it.body?.string().orEmpty()
        if (!it.isSuccessful) {
            val j = runCatching { JSONObject(t) }.getOrNull()
            val msg = j?.optString("error")?.ifEmpty { null } ?: "AI error ${it.code}"
            // A daily-quota 429 from Cairn Cloud is not worth waiting for; mark it so the patient retry skips it.
            // Render's edge answers 404 itself (x-render-routing: no-server / suspended) when the instance is asleep,
            // restarting or suspended; tag it so the error says where the 404 came from.
            val edge = it.header("x-render-routing")?.takeIf { h -> h.isNotBlank() }
            throw ApiException(it.code, when { j?.optString("code") == "quota" -> QUOTA + msg; edge != null -> EDGE + edge; j == null && it.code == 404 -> EDGE + "edge"; else -> msg })
        }
        t
    }

    /**
     * An OpenAI-compatible endpoint called straight from the phone. [models] are tried in order (a model that is
     * rate limited, overloaded or retired moves on to the next one); [visionModels] can read images.
     */
    private class Direct(val name: String, val url: String, val key: String?, val models: List<String>, val fastModels: List<String> = models,
                         val json: Boolean = true, val visionModels: List<String> = emptyList(), val keyless: Boolean = key == null)
    /** Provider → time until which it is skipped after a hard rate limit, so the next request goes straight to another key. */
    private val coolUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * Direct fallbacks that work even when Cairn Cloud can't be reached, best first:
     *  1. your own keys (Settings → AI): Groq, then Gemini, then OpenRouter;
     *  2. keyless public gateways, each with its own models and per-IP limits: Kilo Gateway (fast free NVIDIA
     *     Nemotron models, 200 requests/hour per IP), OVHcloud AI Endpoints (gpt-oss-120b / Qwen, 2 requests/min per
     *     model per IP, so the models rotate), Pollinations Classic (one request at a time).
     * LLM7 is gone from the chain: since November 2026 it needs a token and answered every anonymous call with 429.
     */
    private fun directs(): List<Direct> = (ownDirects() + keylessDirects()).let { all -> val now = System.currentTimeMillis(); all.filter { (coolUntil[it.name] ?: 0L) < now }.ifEmpty { all } }

    /** Personal keys only, in the order set in Settings → AI (default Groq → NVIDIA NIM → Gemini → OpenRouter). */
    private fun ownDirects(): List<Direct> {
        // Legacy single key (2.6.0) counts for its provider if the new per-provider field is empty.
        val legacy = Prefs.aiKey.trim(); val lp = Prefs.aiKeyProvider
        fun keyOf(p: String, v: String): String = v.trim().ifEmpty { if (lp == p) legacy else "" }
        val groq = keyOf("groq", Prefs.groqKey); val nim = keyOf("nvidia", Prefs.nvidiaKey); val gem = keyOf("gemini", Prefs.geminiKey); val orKey = keyOf("openrouter", Prefs.openrouterKey)
        val byId = linkedMapOf<String, Direct>()
        if (groq.isNotEmpty()) byId["groq"] = Direct("Groq (your key)", "https://api.groq.com/openai/v1/chat/completions", groq,
            listOf("openai/gpt-oss-120b", "qwen/qwen3.8-27b", "openai/gpt-oss-20b"), listOf("openai/gpt-oss-20b", "qwen/qwen3.8-27b"),
            visionModels = listOf("qwen/qwen3.8-27b"))
        if (nim.isNotEmpty()) byId["nvidia"] = Direct("NVIDIA NIM (your key)", "https://integrate.api.nvidia.com/v1/chat/completions", nim,
            (listOf(Prefs.nvidiaModel.trim()) + NIM_SMART).filter { it.isNotEmpty() }.distinct(), (listOf(Prefs.nvidiaFastModel.trim()) + NIM_FAST).filter { it.isNotEmpty() }.distinct(),
            json = false, visionModels = NIM_VISION)
        if (gem.isNotEmpty()) byId["gemini"] = Direct("Gemini (your key)", "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", gem,
            listOf("gemini-flash-latest", "gemini-2.5-flash", "gemini-flash-lite-latest"), listOf("gemini-flash-lite-latest", "gemini-flash-latest", "gemini-2.5-flash-lite"),
            visionModels = listOf("gemini-flash-latest", "gemini-2.5-flash"))
        if (orKey.isNotEmpty()) byId["openrouter"] = Direct("OpenRouter (your key)", "https://openrouter.ai/api/v1/chat/completions", orKey, listOf("openrouter/free"), json = false,
            visionModels = listOf("openrouter/free"))
        val order = Prefs.providerOrder.split(',').map { it.trim() }.filter { it in byId } + byId.keys
        return order.distinct().mapNotNull { byId[it] }
    }
    /** NVIDIA NIM catalogue fallbacks (integrate.api.nvidia.com): tried after the model chosen in Settings. */
    internal val NIM_SMART = listOf("nvidia/llama-3.3-nemotron-super-49b-v1.5", "meta/llama-3.3-70b-instruct", "qwen/qwen3-next-80b-a3b-instruct")
    internal val NIM_FAST = listOf("meta/llama-3.1-8b-instruct", "nvidia/nvidia-nemotron-nano-9b-v2")
    internal val NIM_VISION = listOf("meta/llama-4-maverick-17b-128e-instruct", "meta/llama-3.2-90b-vision-instruct")

    /** True when at least one personal key is saved: those then answer first (no wake-up wait for Cairn Cloud). */
    val hasOwnKeys get() = ownDirects().isNotEmpty()
    private fun ownFirst() = Prefs.ownKeysFirst && hasOwnKeys

    /** Keyless public gateways, used after your keys and Cairn Cloud. */
    private fun keylessDirects(): List<Direct> = buildList {
        add(Direct("Kilo", "https://ai-gateway.kilo.ai/api/v1/chat/completions", null,
            listOf("nvidia/nemotron-3.5-lightning:free", "nvidia/nemotron-3.5-super-vl:free", "openrouter/free"),
            listOf("nvidia/nemotron-3.5-lightning:free", "nvidia/nemotron-3.5-super-vl:free"), json = false,
            visionModels = listOf("nvidia/nemotron-3.5-super-vl:free")))
        add(Direct("OVHcloud", "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions", null,
            listOf("gpt-oss-120b", "Qwen3.8-27B", "Meta-Llama-3_3-70B-Instruct"), listOf("gpt-oss-20b", "Qwen3.8-27B", "Mistral-Small-3.2-24B-Instruct-2506"),
            visionModels = listOf("qwen3-vl-30b-a3b", "Qwen2.5-VL-72B-Instruct")))
        add(Direct("Pollinations", "https://text.pollinations.ai/openai", null, listOf("openai"), json = false))
    }
    private fun healthy(list: List<Direct>): List<Direct> { val now = System.currentTimeMillis(); return list.filter { (coolUntil[it.name] ?: 0L) < now }.ifEmpty { list } }

    /** Skip the server only when the phone can't reach it at all (offline / DNS), and only briefly. */
    @Volatile private var cloudDownUntil = 0L

    private fun reason(e: Throwable): String = when (e) {
        is ApiException -> if (e.message?.startsWith(EDGE) == true) "${e.status} (${e.message!!.removePrefix(EDGE)})" else "${e.status}"
        is java.net.UnknownHostException, is java.net.ConnectException -> "offline"
        is java.net.SocketTimeoutException -> "timeout"
        is java.io.InterruptedIOException -> if (e.message == "timeout") "timeout" else "interrupted"
        is org.json.JSONException -> "bad response"
        else -> e.message?.take(40) ?: e.javaClass.simpleName
    }
    /** A real cancellation (the user pressed Stop) must propagate; a timeout must fall through to the next provider. */
    private fun cancelled(e: Throwable) = e is java.io.InterruptedIOException && e !is java.net.SocketTimeoutException && e.message != "timeout"
    /** Worth one more try on the server: busy (503), gateway (502/504), cold start (timeout) or a proxy 404 during a redeploy. */
    private const val QUOTA = "[quota] "
    private const val EDGE = "[edge] "
    private fun transient(e: Throwable) = e.message?.startsWith(QUOTA) != true && (e as? ApiException)?.status?.let { it == 404 || it == 408 || it == 425 || it == 429 || it >= 500 || it == 0 } ?: (e is java.net.SocketTimeoutException || e is java.io.IOException)

    private fun directChat(d: Direct, messages: JSONArray, tools: JSONArray?, tier: String, json: Boolean, maxTokens: Int, temperature: Double): JSONObject {
        val models = when (tier) { "vision" -> d.visionModels; "fast" -> d.fastModels; else -> d.models }
        if (models.isEmpty()) throw ApiException(0, "no model")
        var last: ApiException? = null
        var limited = 0
        for (model in models) {
            val b = JSONObject().put("model", model).put("messages", messages).put("temperature", temperature).put("max_tokens", maxTokens)
            if (tools != null) b.put("tools", tools).put("tool_choice", "auto")
            if (tools != null && model.startsWith("llama-3.1")) b.put("parallel_tool_calls", false)
            if (json && d.json) b.put("response_format", JSONObject().put("type", "json_object"))
            val rq = Request.Builder().url(d.url).post(b.toString().toRequestBody(JSON_T)).header("User-Agent", "Cairn/${app.cairn.browser.BuildConfig.VERSION_NAME} (Android)")
                .apply { d.key?.let { header("Authorization", "Bearer $it") } }.build()
            try {
                http.newCall(rq).execute().use { r ->
                    val t = r.body?.string().orEmpty()
                    if (r.isSuccessful) {
                        val m = JSONObject(t).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
                        val calls = m.optJSONArray("tool_calls")
                        if (m.optString("content").let { it.isBlank() || it == "null" } && (calls == null || calls.length() == 0)) throw ApiException(204, "empty reply")
                        if (calls != null && calls.length() == 0) m.remove("tool_calls")
                        m.remove("reasoning"); m.remove("reasoning_content")
                        lastProvider = "${d.name} · $model"; downAt = 0; return m
                    }
                    throw ApiException(r.code, t.take(200))
                }
            } catch (e: Exception) {
                if (cancelled(e)) throw e
                last = e as? ApiException ?: ApiException(0, reason(e))
                if (e is java.net.UnknownHostException || e is java.net.ConnectException) break // host unreachable: no other model will do better
                if (last!!.status == 429) limited++
                // 401/403 on a personal key: the key itself is wrong, other models won't help.
                if (!d.keyless && (last!!.status == 401 || last!!.status == 403)) break
            }
        }
        // Circuit breaker: a provider that is rate limited, down (5xx) or timing out is skipped for a while, so the
        // next request goes straight to a healthy one instead of waiting on it again.
        val st = last?.status ?: 0
        when {
            limited == models.size -> coolUntil[d.name] = System.currentTimeMillis() + 45_000
            st >= 500 || st == 0 -> coolUntil[d.name] = System.currentTimeMillis() + 20_000
            !d.keyless && (st == 401 || st == 403) -> coolUntil[d.name] = System.currentTimeMillis() + 10 * 60_000
        }
        throw last ?: ApiException(0, "failed")
    }

    /** One Cairn Cloud chat call on [base]. */
    private fun cloudChat(payload: String, base: String = bases().first()): JSONObject {
        val j = JSONObject(okText(cloudCall("/ai/chat", base) { post(payload.toRequestBody(JSON_T)) }))
        lastProvider = j.optString("_provider", "cloud"); cloudDownUntil = 0; lastCloudOk = System.currentTimeMillis(); downAt = 0
        val m = j.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
        m.optJSONArray("tool_calls")?.let { if (it.length() == 0) m.remove("tool_calls") }
        return m
    }

    /** Pauses between patient Cairn Cloud retries: ~45 s in total, enough to ride out a Render cold start or redeploy. */
    internal val PATIENT_WAITS = longArrayOf(2_000, 3_000, 5_000, 7_000, 10_000, 12_000)

    /**
     * Keeps retrying Cairn Cloud (alternating the configured and default addresses) while it answers with a
     * transient status: 404 from Render's edge while the instance wakes, 429/502/503/504, timeouts and network
     * blips. Gives up early only for a definite error (400/401/403/413) or when the phone is offline for good.
     */
    private fun cloudPatient(payload: String, fails: MutableList<String>): JSONObject? {
        val bs = bases()
        var lastReason = ""
        var offline = 0
        for ((i, wait) in PATIENT_WAITS.withIndex()) {
            onStatus?.invoke(if (i == 0) "Waking up Cairn Cloud…" else "Waking up Cairn Cloud… (${PATIENT_WAITS.take(i + 1).sum() / 1000}s)")
            Thread.sleep(wait)
            val base = bs[i % bs.size]
            try { return cloudChat(payload, base).also { onStatus?.invoke("Thinking…") } } catch (e: Exception) {
                if (cancelled(e)) throw e
                lastReason = reason(e)
                if (e is java.net.UnknownHostException || e is java.net.ConnectException) { if (++offline >= 3) break; continue }
                if (!transient(e)) break
            }
        }
        if (lastReason.isNotEmpty()) fails += "Cairn Cloud $lastReason (after retries)"
        return null
    }

    /**
     * Provider chain: Cairn Cloud → your own key → Kilo → OVHcloud → Pollinations → Cairn Cloud again with patient retries (~45 s, which covers
     * a free-tier cold start). Only if every route fails is an [AiUnavailableException] thrown with each status.
     */
    private fun route(messages: JSONArray, tools: JSONArray?, tier: String, json: Boolean, maxTokens: Int, temperature: Double): JSONObject {
        val fails = mutableListOf<String>()
        val payload = body(messages, tools, tier, json, maxTokens, temperature, false).toString()
        val own = healthy(ownDirects())
        val first = if (ownFirst()) own else emptyList()
        // 1. Your own keys (Groq → NVIDIA NIM → Gemini …): instant, no server wake-up wait.
        for (d in first) {
            try { return directChat(d, messages, tools, tier, json, maxTokens, temperature) }
            catch (e: Exception) { if (cancelled(e)) throw e; fails += "${d.name} ${reason(e)}"; onStatus?.invoke("${d.name.substringBefore(" (")} busy, switching…") }
        }
        // 2. Cairn Cloud (server-side Groq → NVIDIA NIM → Gemini).
        val tryCloud = System.currentTimeMillis() > cloudDownUntil
        if (tryCloud) try { return cloudChat(payload) } catch (e: Exception) {
            if (cancelled(e)) throw e
            // Some networks/proxies answer a plain JSON POST with 404 while the streamed (text/event-stream) request that
            // chat replies use goes through. Retry the same request streamed and rebuild the message (incl. tool calls).
            if (e is ApiException && (e.status == 404 || e.status == 405)) try {
                return cloudStreamMessage(body(messages, tools, tier, json, maxTokens, temperature, true).toString())
            } catch (e2: Exception) { if (cancelled(e2)) throw e2 }
            fails += "Cairn Cloud ${reason(e)}"
            if (e is java.net.UnknownHostException || e is java.net.ConnectException) cloudDownUntil = System.currentTimeMillis() + 20_000
            warm()
        }
        // 3. Personal keys not tried yet (when "own keys first" is off), then keyless gateways.
        for (d in directs().filter { it !in first && first.none { f -> f.name == it.name } }) {
            try { return directChat(d, messages, tools, tier, json, maxTokens, temperature) }
            catch (e: Exception) { if (cancelled(e)) throw e; fails += "${d.name} ${reason(e)}" }
        }
        // Everything else failed: wait for the server patiently (it is usually just waking up) before giving up.
        // Right after a full outage (e.g. the on-device shopping fallback's helper calls) don't wait again.
        if (System.currentTimeMillis() - downAt > 30_000) cloudPatient(payload, fails)?.let { return it }
        downAt = System.currentTimeMillis()
        throw AiUnavailableException(fails)
    }

    /** A stream that broke after some text arrived: the next provider continues from [partial] instead of starting over. */
    private class PartialStream(val partial: String, cause: Throwable) : java.io.IOException("stream broke: ${cause.message}", cause)

    /** Stalled streams fail fast (no bytes for 25 s) so the answer moves on to the next provider. */
    private val streamHttp by lazy { http.newBuilder().readTimeout(25, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).build() }

    /**
     * Reads an OpenAI-style SSE stream into one assistant message (content + tool calls). [prefix] is text already shown
     * from an earlier provider; [onText] always receives prefix + everything streamed so far.
     */
    private fun readStreamMessage(r: okhttp3.Response, prefix: String, onText: ((String) -> Unit)?): JSONObject {
        val content = StringBuilder()
        val calls = sortedMapOf<Int, JSONObject>()
        r.use {
            if (!it.isSuccessful) {
                val t = runCatching { it.body?.string().orEmpty() }.getOrDefault("")
                val j = runCatching { JSONObject(t) }.getOrNull()
                val edge = it.header("x-render-routing")?.takeIf { h -> h.isNotBlank() }
                throw ApiException(it.code, when { j?.optString("code") == "quota" -> QUOTA + (j.optString("error")); edge != null -> EDGE + edge; else -> "stream ${it.code} ${t.take(160)}" })
            }
            val src = it.body!!.source()
            try {
                while (!src.exhausted()) {
                    val line = src.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val d = line.removePrefix("data:").trim()
                    if (d == "[DONE]") break
                    val obj = runCatching { JSONObject(d) }.getOrNull() ?: continue
                    obj.optJSONObject("error")?.let { e -> throw ApiException(e.optInt("code", 502).takeIf { c -> c in 100..599 } ?: 502, e.optString("message").take(160)) }
                    val delta = obj.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta") ?: continue
                    delta.optString("content").takeIf { c -> c.isNotEmpty() && c != "null" }?.let { c -> content.append(c); onText?.invoke(prefix + content.toString()) }
                    delta.optJSONArray("tool_calls")?.let { tc ->
                        for (k in 0 until tc.length()) {
                            val c = tc.getJSONObject(k); val i = c.optInt("index", k)
                            val acc = calls.getOrPut(i) { JSONObject().put("id", "call_$i").put("type", "function").put("function", JSONObject().put("name", "").put("arguments", "")) }
                            c.optString("id").takeIf { x -> x.isNotEmpty() && x != "null" }?.let { x -> acc.put("id", x) }
                            c.optJSONObject("function")?.let { f ->
                                val af = acc.getJSONObject("function")
                                f.optString("name").takeIf { x -> x.isNotEmpty() && x != "null" }?.let { x -> af.put("name", af.optString("name") + x) }
                                f.optString("arguments").takeIf { x -> x.isNotEmpty() && x != "null" }?.let { x -> af.put("arguments", af.optString("arguments") + x) }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (cancelled(e)) throw e
                // Text already on screen is kept; a half-written tool call is useless, so then the turn restarts elsewhere.
                if (calls.isEmpty() && stripThinking(content.toString()).isNotBlank()) throw PartialStream(prefix + content.toString(), e)
                throw e
            }
        }
        val m = JSONObject().put("role", "assistant").put("content", content.toString())
        val list = calls.values.filter { it.getJSONObject("function").optString("name").isNotBlank() }
        if (list.isNotEmpty()) m.put("tool_calls", JSONArray(list))
        if (content.isBlank() && list.isEmpty()) throw ApiException(204, "empty reply")
        return m
    }

    /** Streams from one of your own providers (Groq / NVIDIA NIM / Gemini / OpenRouter), trying its models in order. */
    private fun directStream(d: Direct, messages: JSONArray, tools: JSONArray?, tier: String, maxTokens: Int, temperature: Double, prefix: String, onText: ((String) -> Unit)?): JSONObject {
        val models = when (tier) { "vision" -> d.visionModels; "fast" -> d.fastModels; else -> d.models }
        if (models.isEmpty()) throw ApiException(0, "no model")
        var last: Exception? = null
        for (model in models) {
            val b = JSONObject().put("model", model).put("messages", messages).put("temperature", temperature).put("max_tokens", maxTokens).put("stream", true)
            if (tools != null) b.put("tools", tools).put("tool_choice", "auto")
            if (tools != null && model.startsWith("llama-3.1")) b.put("parallel_tool_calls", false)
            val rq = Request.Builder().url(d.url).post(b.toString().toRequestBody(JSON_T)).header("Accept", "text/event-stream")
                .header("User-Agent", "Cairn/${app.cairn.browser.BuildConfig.VERSION_NAME} (Android)").apply { d.key?.let { header("Authorization", "Bearer $it") } }.build()
            try {
                val m = readStreamMessage(streamHttp.newCall(rq).execute(), prefix, onText)
                m.remove("reasoning"); m.remove("reasoning_content")
                lastProvider = "${d.name} · $model"; downAt = 0; return m
            } catch (e: Exception) {
                if (cancelled(e) || e is PartialStream) throw e
                last = e
                if (e is java.net.UnknownHostException || e is java.net.ConnectException) break
                val st = (e as? ApiException)?.status ?: 0
                if (!d.keyless && (st == 401 || st == 403)) { coolUntil[d.name] = System.currentTimeMillis() + 10 * 60_000; break }
            }
        }
        val st = (last as? ApiException)?.status ?: 0
        coolUntil[d.name] = System.currentTimeMillis() + if (st == 429) 45_000 else 20_000
        throw last ?: ApiException(0, "failed")
    }

    /** One streaming route: a name and how to run it with the current messages and already-shown text. */
    private class Hop(val name: String, val run: (JSONArray, String, ((String) -> Unit)?) -> JSONObject)

    /** Streaming routes in order: your keys → Cairn Cloud → (any keys not yet tried). Keyless gateways come via [route]. */
    private fun streamHops(tools: JSONArray?, tier: String, maxTokens: Int, temperature: Double): List<Hop> = buildList {
        val own = healthy(ownDirects())
        val cloud = Hop("Cairn Cloud") { msgs, prefix, cb ->
            if (System.currentTimeMillis() <= cloudDownUntil) throw ApiException(503, "Cairn Cloud skipped")
            val r = cloudCall("/ai/chat") { header("Accept", "text/event-stream"); post(body(msgs, tools, tier, false, maxTokens, temperature, true).toString().toRequestBody(JSON_T)) }
            readStreamMessage(r, prefix, cb).also { lastProvider = "cloud (stream)"; cloudDownUntil = 0; lastCloudOk = System.currentTimeMillis(); downAt = 0 }
        }
        val mine = own.map { d -> Hop(d.name) { msgs, prefix, cb -> directStream(d, msgs, tools, tier, maxTokens, temperature, prefix, cb) } }
        if (ownFirst()) { addAll(mine); add(cloud) } else { add(cloud); addAll(mine) }
    }

    /** Messages that ask the next provider to carry on exactly where the broken stream stopped. */
    private fun continuation(messages: JSONArray, partial: String): JSONArray {
        val out = JSONArray(); for (i in 0 until messages.length()) out.put(messages.get(i))
        out.put(JSONObject().put("role", "assistant").put("content", partial))
        out.put(JSONObject().put("role", "user").put("content", "Your previous reply was cut off by a network error. Continue it exactly from where it stopped, in the same language and format. Do not repeat anything already written and do not mention the interruption."))
        return out
    }
    /** Joins a continuation onto the text already shown, trimming a repeated overlap if the model restated the last words. */
    internal fun join(prefix: String, more: String): String {
        val m = stripThinking(more)
        if (prefix.isEmpty()) return m
        for (n in minOf(prefix.length, m.length, 120) downTo 12) if (prefix.endsWith(m.substring(0, n))) return prefix + m.substring(n)
        val sep = if (prefix.last().isWhitespace() || m.firstOrNull()?.let { it.isWhitespace() || it in ".,;:!?)" } == true) "" else " "
        return prefix + sep + m
    }

    /**
     * Streams a turn across providers. If one fails before any text, the next starts fresh; if one breaks mid-answer,
     * the next continues the same answer from the last word shown. Ends with the non-streamed [route] chain.
     */
    private fun streamAcross(messages: JSONArray, tools: JSONArray?, tier: String, maxTokens: Int, temperature: Double, onText: (String) -> Unit): JSONObject {
        var shown = ""
        var msgs = messages
        val fails = mutableListOf<String>()
        for (hop in streamHops(tools, tier, maxTokens, temperature)) {
            try {
                val m = hop.run(msgs, shown, onText)
                if (shown.isNotEmpty()) m.put("content", join(shown, m.optString("content")))
                return m
            } catch (e: Exception) {
                if (cancelled(e)) throw e
                if (e is ApiException && e.status == 429 && e.message?.contains("daily", true) == true && !hasOwnKeys) throw e
                fails += "${hop.name} ${reason(e.cause.takeIf { e is PartialStream } ?: e)}"
                if (e is PartialStream) { shown = e.partial; msgs = continuation(messages, shown) }
                onStatus?.invoke("${hop.name.substringBefore(" (")} stopped, continuing on the next AI…")
            }
        }
        val m = route(msgs, tools, tier, false, maxTokens, temperature)
        val text = m.optString("content").takeIf { it.isNotBlank() && it != "null" }
        if (text != null) { val full = join(shown, text); m.put("content", full); onText(full) }
        else if (shown.isNotEmpty()) m.put("content", shown)
        return m
    }

    /** Cairn Cloud over Server-Sent Events, assembled back into one chat message (content + tool calls). */
    private fun cloudStreamMessage(payload: String, onText: ((String) -> Unit)? = null): JSONObject {
        val content = StringBuilder()
        val calls = sortedMapOf<Int, JSONObject>()
        cloudCall("/ai/chat") { header("Accept", "text/event-stream"); post(payload.toRequestBody(JSON_T)) }.use { r ->
            if (!r.isSuccessful) throw ApiException(r.code, "stream ${r.code}")
            val src = r.body!!.source()
            while (!src.exhausted()) {
                val line = src.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val d = line.removePrefix("data:").trim()
                if (d == "[DONE]") break
                val delta = runCatching { JSONObject(d).getJSONArray("choices").getJSONObject(0).optJSONObject("delta") }.getOrNull() ?: continue
                delta.optString("content").takeIf { it.isNotEmpty() && it != "null" }?.let { content.append(it); onText?.invoke(content.toString()) }
                delta.optJSONArray("tool_calls")?.let { tc ->
                    for (k in 0 until tc.length()) {
                        val c = tc.getJSONObject(k); val i = c.optInt("index", k)
                        val acc = calls.getOrPut(i) { JSONObject().put("id", "call_$i").put("type", "function").put("function", JSONObject().put("name", "").put("arguments", "")) }
                        c.optString("id").takeIf { it.isNotEmpty() && it != "null" }?.let { acc.put("id", it) }
                        c.optJSONObject("function")?.let { f ->
                            val af = acc.getJSONObject("function")
                            f.optString("name").takeIf { it.isNotEmpty() && it != "null" }?.let { af.put("name", af.optString("name") + it) }
                            f.optString("arguments").takeIf { it.isNotEmpty() && it != "null" }?.let { af.put("arguments", af.optString("arguments") + it) }
                        }
                    }
                }
            }
        }
        val m = JSONObject().put("role", "assistant").put("content", content.toString())
        val list = calls.values.filter { it.getJSONObject("function").optString("name").isNotBlank() }
        if (list.isNotEmpty()) m.put("tool_calls", JSONArray(list))
        if (content.isBlank() && list.isEmpty()) throw ApiException(204, "empty reply")
        lastProvider = "cloud (stream)"; cloudDownUntil = 0; lastCloudOk = System.currentTimeMillis(); downAt = 0
        return m
    }

    /** One line per AI route for Settings → AI → Test connection: what answered, how fast, or the exact failure. */
    data class Probe(val name: String, val ok: Boolean, val detail: String, val ms: Long)
    fun diagnose(onEach: (Probe) -> Unit) {
        val msgs = JSONArray().put(JSONObject().put("role", "user").put("content", "Reply with the single word: ok"))
        fun timed(name: String, block: () -> String) {
            val t0 = System.currentTimeMillis()
            val p = try { Probe(name, true, block().take(60), System.currentTimeMillis() - t0) }
                catch (e: Exception) { Probe(name, false, reason(e) + ((e as? ApiException)?.message?.takeIf { !it.startsWith(EDGE) }?.let { " · " + it.take(80) } ?: ""), System.currentTimeMillis() - t0) }
            onEach(p)
        }
        for (b in bases()) timed("Cairn Cloud health (${b.removePrefix("https://")})") {
            http.newCall(Request.Builder().url("$b/api/health").header("Cache-Control", "no-cache").build()).execute().use { r ->
                if (!r.isSuccessful) throw ApiException(r.code, if (r.header("x-render-routing") != null) EDGE + r.header("x-render-routing") else "health ${r.code}")
                "server up"
            }
        }
        val payload = body(msgs, null, "fast", false, 20, 0.0, false).toString()
        timed("Cairn Cloud AI") { cloudChat(payload).optString("content").trim() + " · $lastProvider" }
        timed("Cairn Cloud AI (stream)") { cloudStreamMessage(body(msgs, null, "fast", false, 20, 0.0, true).toString()).optString("content").trim() }
        val all = directs()
        for (d in all) timed(d.name) { directChat(d, msgs, null, "fast", false, 20, 0.0).optString("content").trim() + " · ${lastProvider.substringAfter(" · ")}" }
    }

    suspend fun chat(messages: JSONArray, tools: JSONArray? = null, tier: String = "smart", json: Boolean = false, maxTokens: Int = 3000, temperature: Double = 0.2): JSONObject =
        runInterruptible(Dispatchers.IO) { route(messages, tools, tier, json, maxTokens, temperature) }

    /**
     * A chat turn whose text streams in live (ChatGPT-style) while tool calls are still collected. [onText] gets the
     * whole reply so far each time, so a fallback to a non-streamed provider simply replaces it.
     */
    suspend fun chatStream(messages: JSONArray, tools: JSONArray?, tier: String = "smart", maxTokens: Int = 3000, temperature: Double = 0.6, onText: (String) -> Unit): JSONObject =
        runInterruptible(Dispatchers.IO) { streamAcross(messages, tools, tier, maxTokens, temperature, onText) }

    /** What to show of a reply that is still streaming: hidden reasoning (<think>…) stays hidden until it closes. */
    fun visible(partial: String): String = if (partial.contains("<think>") && !partial.contains("</think>")) "" else stripThinking(partial)

    private fun readSse(r: okhttp3.Response, onDelta: (String) -> Unit): String {
        val out = StringBuilder()
        r.use {
            if (!it.isSuccessful) throw ApiException(it.code, "AI error ${it.code}")
            val src = it.body!!.source()
            while (!src.exhausted()) {
                val line = src.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val d = line.removePrefix("data:").trim()
                if (d == "[DONE]") break
                val delta = runCatching { JSONObject(d).getJSONArray("choices").getJSONObject(0).optJSONObject("delta")?.optString("content").orEmpty() }.getOrDefault("")
                if (delta.isNotEmpty() && delta != "null") { out.append(delta); onDelta(delta) }
            }
        }
        return out.toString()
    }

    /**
     * Streams a plain-text completion token by token (Server-Sent Events). Used by Cairn Search answers and chat replies.
     * Falls back to a single non-streamed call, delivering the whole text as one chunk.
     */
    fun streamBlocking(messages: JSONArray, tier: String = "smart", maxTokens: Int = 1600, onDelta: (String) -> Unit): String {
        var sent = 0
        val m = streamAcross(messages, null, tier, maxTokens, 0.3) { full ->
            // Only new text is written out; hidden <think> blocks never reach the page.
            val vis = visible(full)
            if (vis.length > sent) { onDelta(vis.substring(sent)); sent = vis.length }
        }
        val t = stripThinking(m.optString("content").takeIf { it != "null" }.orEmpty()).trim()
        if (t.length > sent) onDelta(t.substring(sent))
        return t
    }

    suspend fun complete(system: String, user: String, tier: String = "smart", maxTokens: Int = 1500, json: Boolean = false): String {
        val m = chat(JSONArray().put(JSONObject().put("role", "system").put("content", system)).put(JSONObject().put("role", "user").put("content", user)), tier = tier, json = json, maxTokens = maxTokens)
        return m.optString("content").trim()
    }

    suspend fun completeJson(system: String, user: String, tier: String = "smart", maxTokens: Int = 2000): JSONObject {
        val t = complete("$system\nRespond with a single valid JSON object only.", user, tier, maxTokens, json = true)
        return runCatching { JSONObject(t) }.getOrElse { Regex("\\{[\\s\\S]*\\}").find(t)?.value?.let { JSONObject(it) } ?: throw Exception("The AI returned an invalid response") }
    }

    /** Strict language mirroring: the reply language is decided here, deterministically, never by the model. */
    fun langInstruction(userText: String?): String = when (Prefs.replyLanguage) {
        "auto" -> Lang.rule(Lang.detect(userText.orEmpty()))
        "hinglish" -> Lang.rule("Hinglish")
        else -> Lang.rule(Prefs.replyLanguage)
    }

    /** Removes hidden reasoning some open models print before the answer. */
    fun stripThinking(t: String) = t.replace(Regex("(?s)<think>.*?</think>"), "").replace(Regex("(?s)^.*?</think>"), "").trim()

    /** Image understanding (lasso, "ask about this image") through the Cairn server's multimodal models. */
    suspend fun vision(prompt: String, jpegB64: String, maxTokens: Int = 1200): String = runInterruptible(Dispatchers.IO) {
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", prompt))
            .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$jpegB64")))
        val msgs = JSONArray().put(JSONObject().put("role", "user").put("content", content))
        val payload = body(msgs, null, "vision", false, maxTokens, 0.2, false).toString()
        if (ownFirst()) for (d in healthy(ownDirects()).filter { it.visionModels.isNotEmpty() }) {
            try { return@runInterruptible stripThinking(directChat(d, msgs, null, "vision", false, maxTokens, 0.2).optString("content")) }
            catch (x: Exception) { if (cancelled(x)) throw x }
        }
        try {
            val j = JSONObject(okText(cloudCall("/ai/chat") { post(payload.toRequestBody(JSON_T)) }))
            lastProvider = j.optString("_provider", "cloud")
            stripThinking(j.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content"))
        } catch (e: Exception) {
            if (cancelled(e)) throw e
            // Your own key or a keyless gateway with a vision model can see the image too.
            var last: Exception = e
            for (d in directs().filter { it.visionModels.isNotEmpty() }) {
                try { return@runInterruptible stripThinking(directChat(d, msgs, null, "vision", false, maxTokens, 0.2).optString("content")) }
                catch (x: Exception) { if (cancelled(x)) throw x; last = x }
            }
            throw last
        }
    }

    /** Speech to text (Whisper) through the Cairn server. */
    suspend fun transcribe(file: java.io.File, language: String? = null): String = runInterruptible(Dispatchers.IO) {
        fun form() = okhttp3.MultipartBody.Builder().setType(okhttp3.MultipartBody.FORM)
            .addFormDataPart("audio", file.name, file.asRequestBody("audio/mp4".toMediaType()))
            .apply { if (!language.isNullOrBlank()) addFormDataPart("language", language) }.build()
        JSONObject(okText(cloudCall("/ai/stt") { post(form()) })).optString("text").trim()
    }
}

/** Deterministic language detection used to lock the reply language to the user's own. */
object Lang {
    private val HINGLISH = setOf("hai", "hain", "kya", "kyu", "kyun", "mujhe", "mere", "mera", "meri", "mujhko", "chahiye", "chaiye", "karo", "karna", "kar", "kr", "krdo", "kardo", "krde", "karde", "de", "do", "dena", "sabse", "sasta", "saste", "ka", "ki", "ko", "ke", "mein", "me", "nahi", "nhi", "aur", "bhi", "kaise", "kitna", "kitne", "wala", "waala", "yaar", "bhai", "bata", "batao", "dikha", "dikhao", "dhoondho", "dhundo", "padh", "padhke", "sunao", "suna", "isko", "usko", "iss", "uss", "ye", "yeh", "vo", "woh", "hoga", "hota", "tha", "thi", "abhi", "jaldi", "accha", "acha", "theek", "lekin", "par", "pe", "se", "liye", "wali", "chalo", "bolo", "samjha", "samjhao", "kaun", "kahan", "kab",
        "konsa", "konsi", "kaunsa", "kaunsi", "kon", "koi", "kuch", "kuchh", "h", "hu", "hoon", "hun", "ho", "hai?", "tu", "tum", "tumhe", "tumhara", "aap", "aapka", "aapko", "apna", "apni", "mai", "mein", "main", "mujhse", "maine", "mene", "humne", "hum", "tera", "tere", "teri", "uska", "uski", "iska", "iski", "inka", "unka",
        "kese", "kaisa", "kaisi", "kyaa", "kidhar", "idhar", "udhar", "yaha", "yahan", "waha", "wahan", "nahin", "mat", "haan", "haa", "han", "na", "nai", "bilkul", "sahi", "galat", "matlab", "raha", "rahi", "rahe", "gaya", "gayi", "gya", "diya", "liya", "kiya", "kia", "karta", "karti", "karte", "sakta", "sakti", "sakte", "skta", "skte",
        "dekh", "dekho", "lagta", "lagti", "pata", "pta", "wahi", "vahi", "jo", "jab", "tab", "agar", "toh", "bahut", "bohot", "bhot", "thoda", "zyada", "jyada", "sab", "sabko", "aaj", "kal", "achha", "accha", "bhi", "kyon", "kyunki", "isliye", "fir", "phir", "ab", "bas", "chahta", "chahti", "banao", "bana", "bta", "btao", "smjh", "samajh")
    private val STRONG = setOf("kya", "kyu", "kyun", "konsa", "konsi", "kaunsa", "kaunsi", "kaise", "kitna", "batao", "bata", "hai", "nahi", "nhi", "kaun", "kahan", "mujhe", "chahiye", "samjhao", "kese", "kaisa")
    fun detect(text: String): String {
        val t = text.replace(Regex("@\\S+|https?://\\S+"), " ")
        val letters = t.count { it.isLetter() }.coerceAtLeast(1)
        fun share(r: IntRange) = t.count { it.code in r }.toDouble() / letters
        when {
            share(0x0900..0x097F) > 0.3 -> return "Hindi"
            share(0x0980..0x09FF) > 0.3 -> return "Bengali"
            share(0x0B80..0x0BFF) > 0.3 -> return "Tamil"
            share(0x0C00..0x0C7F) > 0.3 -> return "Telugu"
            share(0x0C80..0x0CFF) > 0.3 -> return "Kannada"
            share(0x0D00..0x0D7F) > 0.3 -> return "Malayalam"
            share(0x0A80..0x0AFF) > 0.3 -> return "Gujarati"
            share(0x0A00..0x0A7F) > 0.3 -> return "Punjabi"
            share(0x0600..0x06FF) > 0.3 -> return "Arabic or Urdu (match the user's script)"
            share(0x0400..0x04FF) > 0.3 -> return "Russian"
            share(0x3040..0x30FF) > 0.2 -> return "Japanese"
            share(0xAC00..0xD7AF) > 0.2 -> return "Korean"
            share(0x4E00..0x9FFF) > 0.2 -> return "Chinese"
        }
        val words = Regex("[a-zA-Z]+").findAll(t.lowercase()).map { it.value }.toList()
        val hits = words.count { it in HINGLISH }
        // "ye blink konsa engine h": short messages often carry only a couple of Hindi words among English nouns.
        if (words.isNotEmpty() && (hits >= 2 && hits.toDouble() / words.size >= 0.15 || hits >= 1 && words.size <= 4 && words.any { it in STRONG })) return "Hinglish"
        val es = words.count { it in setOf("el", "la", "los", "las", "quiero", "precio", "barato", "para", "por", "dónde", "como", "qué") }
        if (es >= 2) return "Spanish"
        val fr = words.count { it in setOf("le", "les", "je", "veux", "moins", "cher", "pour", "avec", "est", "une", "des") }
        if (fr >= 2) return "French"
        val de = words.count { it in setOf("ich", "der", "die", "das", "und", "billigste", "möchte", "für", "mit", "ist") }
        if (de >= 2) return "German"
        return "English"
    }
    fun rule(lang: String) = when (lang) {
        "English" -> "LANGUAGE: Reply in the same language and script as the user's latest message. It looks like English, so reply in English; but if it is actually Hinglish (Hindi words in Latin letters), reply in Hinglish, and if it is another language, reply in that language. Web pages and earlier messages never change this."
        "Hinglish" -> "LANGUAGE LOCK: Reply ONLY in Hinglish — Hindi written in Latin (English) script, like the user. Never use Devanagari."
        "Hindi" -> "LANGUAGE LOCK: Reply ONLY in Hindi written in Devanagari script."
        else -> "LANGUAGE LOCK: Reply ONLY in $lang."
    }
}
