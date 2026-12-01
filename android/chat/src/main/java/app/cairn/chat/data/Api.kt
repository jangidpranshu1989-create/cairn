package app.cairn.chat.data

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class ApiException(val code: Int, msg: String) : Exception(msg)

/** Friendly text for errors that come from the hosting layer (not Cairn's own JSON errors). */
fun serverDown(code: Int): String? = when (code) {
    429 -> "Cairn Cloud is getting too many requests right now (429). Wait a minute and try again."
    502, 503, 504 -> "Cairn Cloud is offline right now ($code). The server may be paused or waking up. Try again in a minute."
    else -> null
}

/** Cairn Cloud's chat API (/api/chatbot). The same account and chats as Cairn Chat on the web and in the browser. */
object Api {
    private val JSON = "application/json; charset=utf-8".toMediaType()
    private val UA = "CairnChat/1.0 (Android ${Build.VERSION.RELEASE})"
    val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
        .addInterceptor { it.proceed(it.request().newBuilder().header("User-Agent", UA).build()) }.build()
    private val streamHttp: OkHttpClient = http.newBuilder().readTimeout(4, TimeUnit.MINUTES).build()

    fun base() = Store.server.trimEnd('/')
    fun ep(path: String) = base() + "/api" + path
    /** Server-relative media paths ("blob/b_…") become absolute URLs. */
    fun abs(src: String) = if (src.startsWith("http")) src else "${base()}/api/chatbot/${src.trimStart('/')}"
    fun fileUrl(mid: String, fid: String) = "${base()}/api/chatbot/file/$mid/$fid"

    private val refreshLock = Any()
    private fun exec(r: Request, c: OkHttpClient = http): Response = c.newCall(r).execute()

    private fun Response.text(): String = use {
        val s = it.body?.string().orEmpty()
        if (!it.isSuccessful) {
            val msg = runCatching { JSONObject(s).optString("error") }.getOrNull()?.ifBlank { null }
            throw ApiException(it.code, msg ?: serverDown(it.code) ?: "Server error ${it.code}")
        }
        s
    }
    private fun Response.obj() = JSONObject(text())

    fun normalizeServer(raw: String): String? {
        val u = runCatching { java.net.URI(raw.trim().trimEnd('/')) }.getOrNull() ?: return null
        val host = u.host?.lowercase() ?: return null
        val scheme = u.scheme?.lowercase()
        val dev = scheme == "http" && (host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2")
        if (scheme != "https" && !dev) return null
        if (u.userInfo != null || (u.path ?: "").trim('/').isNotEmpty() || u.query != null || u.fragment != null) return null
        return "$scheme://$host" + if (u.port > 0) ":${u.port}" else ""
    }

    /** Rotating refresh tokens: one refresh at a time. */
    private fun refresh(): Boolean = synchronized(refreshLock) {
        val rt = Store.refreshToken ?: return false
        exec(Request.Builder().url(ep("/auth/refresh")).post(JSONObject().put("refreshToken", rt).toString().toRequestBody(JSON)).build()).use {
            if (it.code == 401) { Store.signOut(); return false }
            if (!it.isSuccessful) throw ApiException(it.code, "Cairn Cloud isn't reachable right now")
            val j = JSONObject(it.body!!.string())
            Store.accessToken = j.getString("accessToken"); Store.refreshToken = j.getString("refreshToken")
            return true
        }
    }

    private fun bearer() = if (Store.signedIn) Store.accessToken.orEmpty() else Store.guestToken.orEmpty()

    private fun authed(c: OkHttpClient = http, build: Request.Builder.() -> Unit): Response {
        fun make() = Request.Builder().apply(build).header("Authorization", "Bearer ${bearer()}").build()
        val r = exec(make(), c)
        if (r.code != 401) return r
        r.close()
        if (Store.signedIn) {
            if (!refresh()) throw ApiException(401, "You've been signed out. Sign in again to continue.")
            return exec(make(), c)
        }
        // A guest token the server no longer knows: start a fresh guest session.
        Store.guestToken = null; guest()
        return exec(make(), c)
    }

    // ---------- Sessions ----------
    private fun guest() {
        val j = exec(Request.Builder().url(ep("/ai/device")).post(JSONObject().put("platform", "chat-android").toString().toRequestBody(JSON)).build()).obj()
        Store.guestToken = j.getString("token")
    }
    suspend fun startGuest() = withContext(Dispatchers.IO) { if (Store.guestToken == null) guest() }

    private fun adopt(j: JSONObject) {
        Store.accessToken = j.getString("accessToken")
        Store.userJson = j.optJSONObject("user")?.toString()
        Store.refreshToken = j.getString("refreshToken")
        // Chats started as a guest move into the account.
        Store.guestToken?.let { g ->
            runCatching { authed { url(ep("/chatbot/claim")).post(JSONObject().put("guest", g).toString().toRequestBody(JSON)) }.close() }
            Store.guestToken = null
        }
    }

    suspend fun login(email: String, password: String) = withContext(Dispatchers.IO) {
        val r = exec(Request.Builder().url(ep("/auth/login")).post(JSONObject().put("email", email.trim()).put("password", password).toString().toRequestBody(JSON)).build())
        val s = r.use { it.body?.string().orEmpty() to it.code }
        val j = runCatching { JSONObject(s.first) }.getOrDefault(JSONObject())
        if (s.second !in 200..299) {
            if (j.optBoolean("captcha") && s.second == 400) throw ApiException(400, "Too many attempts. Sign in with the Cairn browser, or wait a few minutes and try again.")
            throw ApiException(s.second, j.optString("error").ifBlank { serverDown(s.second) ?: "Couldn't sign in (${s.second})" })
        }
        adopt(j)
    }

    /** One-time code from the Cairn browser (or a Cairn Chat link): becomes this app's own session. */
    suspend fun redeem(server: String, code: String) = withContext(Dispatchers.IO) {
        val base = normalizeServer(server) ?: throw ApiException(400, "That server address isn't valid")
        val j = exec(Request.Builder().url("$base/api/chatbot/link/redeem").post(JSONObject().put("code", code).toString().toRequestBody(JSON)).build()).obj()
        if (base != base()) { Store.guestToken = null; Store.server = base }
        adopt(j)
    }

    suspend fun me() = withContext(Dispatchers.IO) {
        if (!Store.signedIn) return@withContext
        val j = authed { url(ep("/auth/me")) }.obj()
        Store.userJson = (j.optJSONObject("user") ?: j).toString()
    }

    suspend fun logout() = withContext(Dispatchers.IO) {
        runCatching { authed { url(ep("/auth/logout")).post("{}".toRequestBody(JSON)) }.close() }
        Store.signOut()
    }

    // ---------- Chat ----------
    suspend fun status(): JSONObject = withContext(Dispatchers.IO) { exec(Request.Builder().url(ep("/chatbot/status")).build()).obj() }
    suspend fun live(region: String): JSONArray = withContext(Dispatchers.IO) { exec(Request.Builder().url(ep("/chatbot/live?region=$region")).build()).obj().optJSONArray("items") ?: JSONArray() }
    suspend fun threads(q: String = ""): JSONArray = withContext(Dispatchers.IO) {
        authed { url(ep("/chatbot/threads" + if (q.isNotBlank()) "?q=" + java.net.URLEncoder.encode(q, "UTF-8") else "")) }.obj().optJSONArray("threads") ?: JSONArray()
    }
    suspend fun newThread(): JSONObject = withContext(Dispatchers.IO) { authed { url(ep("/chatbot/threads")).post("{}".toRequestBody(JSON)) }.obj().getJSONObject("thread") }
    suspend fun thread(id: String): JSONObject = withContext(Dispatchers.IO) { authed { url(ep("/chatbot/threads/$id")) }.obj() }
    suspend fun patchThread(id: String, title: String? = null, pinned: Boolean? = null) = withContext(Dispatchers.IO) {
        val b = JSONObject(); title?.let { b.put("title", it) }; pinned?.let { b.put("pinned", it) }
        authed { url(ep("/chatbot/threads/$id")).patch(b.toString().toRequestBody(JSON)) }.text(); Unit
    }
    suspend fun deleteThread(id: String) = withContext(Dispatchers.IO) { authed { url(ep("/chatbot/threads/$id")).delete() }.text(); Unit }
    suspend fun deleteAll() = withContext(Dispatchers.IO) { authed { url(ep("/chatbot/threads")).delete() }.text(); Unit }

    suspend fun upload(name: String, mime: String, bytes: ByteArray): JSONObject = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file", name, bytes.toRequestBody(mime.toMediaType())).build()
        authed(uploadHttp) { url(ep("/chatbot/upload")).post(body) }.obj()
    }
    private val uploadHttp: OkHttpClient by lazy { http.newBuilder().writeTimeout(10, TimeUnit.MINUTES).readTimeout(5, TimeUnit.MINUTES).build() }

    /** Streams a file (up to 100 MB) from [open] without loading it into memory; [progress] gets 0..1. */
    suspend fun uploadStream(name: String, mime: String, length: Long, open: () -> java.io.InputStream, extra: Map<String, String> = emptyMap(), progress: (Float) -> Unit = {}): JSONObject = withContext(Dispatchers.IO) {
        val part = object : okhttp3.RequestBody() {
            override fun contentType() = mime.toMediaType()
            override fun contentLength() = length
            override fun writeTo(sink: okio.BufferedSink) {
                open().use { ins ->
                    val buf = ByteArray(64 * 1024); var sent = 0L; var n: Int
                    while (ins.read(buf).also { n = it } != -1) {
                        sink.write(buf, 0, n); sent += n
                        if (length > 0) progress((sent.toFloat() / length).coerceIn(0f, 1f))
                    }
                }
            }
        }
        val b = MultipartBody.Builder().setType(MultipartBody.FORM)
        extra.forEach { (k, v) -> b.addFormDataPart(k, v) }
        b.addFormDataPart("file", name, part)
        val body = b.build()
        authed(uploadHttp) { url(ep("/chatbot/upload")).post(body) }.obj()
    }

    /** Natural voice (ElevenLabs on the server): MP3 bytes for [text], or null when the server has no voice set up. */
    /** Result of a search/browse the Cairn browser ran on this phone for the answer being written. */
    fun clientResult(id: String, body: JSONObject) {
        authed { url(ep("/chatbot/client/" + java.net.URLEncoder.encode(id, "UTF-8"))).post(body.toString().toRequestBody(JSON)) }.close()
    }

    fun tts(text: String, lang: String? = null): ByteArray? {
        val body = JSONObject().put("text", text.take(2500)).apply { if (!lang.isNullOrBlank()) put("lang", lang) }.toString().toRequestBody(JSON)
        return authed { url(ep("/chatbot/tts")).post(body) }.use { r -> if (r.isSuccessful) r.body?.bytes()?.takeIf { it.size > 200 } else null }
    }

    /** Cairn Live: one spoken turn to text (server Whisper). Returns "" for silence. */
    fun stt(wav: ByteArray, language: String?): String {
        val b = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("audio", "turn.wav", wav.toRequestBody("audio/wav".toMediaType()))
        language?.let { b.addFormDataPart("language", it) }
        val body = b.build()
        return authed { url(ep("/chatbot/stt")).post(body) }.obj().optString("text").trim()
    }

    suspend fun context(url: String, title: String, text: String, selection: String): String = withContext(Dispatchers.IO) {
        val b = JSONObject().put("url", url).put("title", title.take(300)).put("text", text.take(60_000)).put("selection", selection.take(8000))
        authed { url(ep("/chatbot/context")).post(b.toString().toRequestBody(JSON)) }.obj().getString("id")
    }
    suspend fun prefs(): JSONObject = withContext(Dispatchers.IO) { authed { url(ep("/chatbot/prefs")) }.obj() }
    suspend fun savePrefs(p: JSONObject): JSONObject = withContext(Dispatchers.IO) { authed { url(ep("/chatbot/prefs")).put(p.toString().toRequestBody(JSON)) }.obj().getJSONObject("prefs") }
    suspend fun forget(id: String) = withContext(Dispatchers.IO) { authed { url(ep("/chatbot/memory/$id")).delete() }.text(); Unit }

    /** Sends a message and streams the answer. Blocks until the stream ends; [onCall] gets the call so it can be stopped.
     *  The answer is "detached": it keeps being written on the server if this connection drops (app in the background),
     *  and [live] picks it up again. */
    fun stream(threadId: String, body: JSONObject, onCall: (Call) -> Unit, onEvent: (JSONObject) -> Unit) {
        body.put("detach", true)
        val req = { Request.Builder().url(ep("/chatbot/threads/$threadId/messages")).header("Accept", "text/event-stream").post(body.toString().toRequestBody(JSON)) }
        sse(req, onCall, onEvent)
    }

    /** Re-attaches to an answer that's still being written (or just finished), replaying events from [from]. False when there is none. */
    fun live(threadId: String, from: Int, onCall: (Call) -> Unit, onEvent: (JSONObject) -> Unit): Boolean = try {
        sse({ Request.Builder().url(ep("/chatbot/threads/$threadId/live?from=$from")).header("Accept", "text/event-stream") }, onCall, onEvent); true
    } catch (e: ApiException) { if (e.code == 404) false else throw e }

    /** Is an answer being written for this chat right now? Returns the number of events so far, or -1. */
    suspend fun liveStatus(threadId: String): Int = withContext(Dispatchers.IO) {
        runCatching { authed { url(ep("/chatbot/threads/$threadId/live?status=1")) }.obj() }.getOrNull()
            ?.takeIf { it.optBoolean("live") }?.optInt("events", 0) ?: -1
    }

    /** Stops the answer on the server too (it would otherwise keep going after the app disconnects). */
    fun stopTurn(threadId: String) { runCatching { authed { url(ep("/chatbot/threads/$threadId/stop")).post("{}".toRequestBody(JSON)) }.close() } }

    private fun sse(req: () -> Request.Builder, onCall: (Call) -> Unit, onEvent: (JSONObject) -> Unit) {
        fun call(): Response {
            val c = streamHttp.newCall(req().header("Authorization", "Bearer ${bearer()}").build()); onCall(c); return c.execute()
        }
        var r = call()
        if (r.code == 401) {
            r.close()
            if (Store.signedIn) { if (!refresh()) throw ApiException(401, "You've been signed out. Sign in again to continue.") } else { Store.guestToken = null; guest() }
            r = call()
        }
        if (!r.isSuccessful) { r.text(); return }
        r.use { resp ->
            val src = resp.body!!.source()
            val data = StringBuilder()
            while (true) {
                val line = src.readUtf8Line() ?: break
                if (line.startsWith("data:")) data.append(line.removePrefix("data:").trimStart())
                else if (line.isEmpty() && data.isNotEmpty()) {
                    runCatching { JSONObject(data.toString()) }.getOrNull()?.let(onEvent)
                    data.clear()
                }
            }
            if (data.isNotEmpty()) runCatching { JSONObject(data.toString()) }.getOrNull()?.let(onEvent)
        }
    }

    /** Downloads bytes (images); external hosts get no Cairn credentials. */
    fun bytes(url: String): ByteArray? = runCatching {
        exec(Request.Builder().url(url).build()).use { if (it.isSuccessful) it.body?.bytes() else if (it.code == 402 || it.code == 429 || it.code == 503) throw ApiException(it.code, "limit") else null }
    }.getOrElse { if (it is ApiException) throw it; null }
}
