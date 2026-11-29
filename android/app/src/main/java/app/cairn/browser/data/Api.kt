package app.cairn.browser.data

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(val status: Int, message: String) : IOException(message)

data class Approval(val id: String, val kind: String, val title: String, val merchant: String, val amount: String,
                    val item: String, val url: String, val note: String, val expiresAt: Long) {
    companion object {
        fun from(o: JSONObject): Approval { val d = o.optJSONObject("details") ?: JSONObject()
            return Approval(o.getString("id"), o.optString("kind"), o.optString("title"), d.optString("merchant"), d.optString("amount"),
                d.optString("item"), d.optString("url"), d.optString("note"), o.optLong("expiresAt")) }
    }
}
data class Transfer(val id: String, val filename: String, val mime: String, val size: Long, val folder: String) {
    companion object {
        fun from(o: JSONObject) = Transfer(o.getString("id"), o.optString("filename", "file"), o.optString("mime", "application/octet-stream"),
            o.optLong("size"), o.optString("folder", "Cairn"))
    }
}

object Api {
    private val JSON = "application/json".toMediaType()
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS).retryOnConnectionFailure(true)
        .dns(object : okhttp3.Dns { override fun lookup(hostname: String) = app.cairn.browser.browser.SecureDns.resolver?.let { r -> runCatching { r.lookup(hostname) }.getOrNull() } ?: okhttp3.Dns.SYSTEM.lookup(hostname) })
        .build()
    private val refreshLock = Any()

    fun ep(path: String) = Prefs.server + "/api" + path

    private fun exec(req: Request): Response = http.newCall(req).execute()

    /** Rotating refresh tokens: only one refresh may run at a time. */
    fun refresh(): Boolean = synchronized(refreshLock) {
        val rt = Prefs.refreshToken ?: return false
        val r = exec(Request.Builder().url(ep("/auth/refresh")).post(JSONObject().put("refreshToken", rt).toString().toRequestBody(JSON)).build())
        r.use {
            if (it.code == 401) { Prefs.accessToken = null; Prefs.refreshToken = null; return false }
            if (!it.isSuccessful) throw ApiException(it.code, "Server error ${it.code}")
            val j = JSONObject(it.body!!.string())
            Prefs.accessToken = j.getString("accessToken"); Prefs.refreshToken = j.getString("refreshToken")
            return true
        }
    }

    fun authed(build: Request.Builder.() -> Unit): Response {
        fun make() = Request.Builder().apply(build).header("Authorization", "Bearer ${Prefs.accessToken ?: ""}").build()
        val r = exec(make())
        if (r.code != 401) return r
        r.close()
        if (!refresh()) throw ApiException(401, "You've been signed out. Sign in again to continue.")
        return exec(make())
    }

    private fun Response.json(): String = use { if (!it.isSuccessful) {
        val msg = runCatching { JSONObject(it.body!!.string()).optString("error") }.getOrNull()
        throw ApiException(it.code, msg?.ifEmpty { null } ?: "Server error ${it.code}") }; it.body!!.string() }

    /**
     * Checks a server address from a pairing QR / link or typed by hand. Only https is accepted (plain http only for
     * this phone itself or the Android emulator host, for development). Returns the normalised origin or null.
     */
    fun normalizeServer(raw: String): String? {
        val u = runCatching { java.net.URI(raw.trim().trimEnd('/')) }.getOrNull() ?: return null
        val host = u.host?.lowercase() ?: return null
        val scheme = u.scheme?.lowercase()
        val devHttp = scheme == "http" && (host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2")
        if (scheme != "https" && !devHttp) return null
        if (u.userInfo != null || (u.path ?: "").trim('/').isNotEmpty() || u.query != null || u.fragment != null) return null
        return "$scheme://$host" + if (u.port > 0) ":${u.port}" else ""
    }
    fun hostOfServer(s: String) = runCatching { java.net.URI(s).host }.getOrNull().orEmpty()

    /**
     * Pairs this phone with the account that showed [code] (and, from a QR code, its 256-bit [secret]). The request
     * goes to [server] directly; the saved server address and session are only replaced once pairing succeeded, so a
     * bad link can never leave the phone pointed at a server it didn't pair with.
     */
    suspend fun completePairing(server: String, code: String, secret: String? = null): Unit = withContext(Dispatchers.IO) {
        val base = normalizeServer(server) ?: throw ApiException(400, "That server address isn't valid. Cairn only connects to https:// servers.")
        val body = JSONObject().put("code", code).put("name", "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}".take(80))
        if (!secret.isNullOrBlank()) body.put("secret", secret)
        ApprovalKey.publicKey()?.let { body.put("approvalKey", it) }
        // Android 10 and older can't hold a per-use Keystore approval key: say so once, at pairing.
        if (!ApprovalKey.supported) body.put("legacy", true)
        val r = exec(Request.Builder().url("$base/api/devices/pair/complete").post(body.toString().toRequestBody(JSON)).build())
        val j = JSONObject(r.json())
        if (base != Prefs.server) Prefs.serverAuto = false
        Prefs.server = base
        Prefs.deviceId = j.getString("deviceId"); Prefs.userJson = j.getJSONObject("user").toString()
        Prefs.accessToken = j.getString("accessToken"); Prefs.refreshToken = j.getString("refreshToken")
        Prefs.approvalKeySent = body.has("approvalKey")
    }

    /** Phones paired before 3.4 register their approval key once (the server never lets it be replaced). */
    suspend fun ensureApprovalKey() = withContext(Dispatchers.IO) {
        if (!Prefs.isPaired || Prefs.approvalKeySent) return@withContext
        val k = ApprovalKey.publicKey() ?: return@withContext
        val r = authed { url(ep("/devices/me")).patch(JSONObject().put("approvalKey", k).toString().toRequestBody(JSON)) }
        r.use { if (it.isSuccessful || it.code == 409) Prefs.approvalKeySent = true }
    }

    suspend fun pendingApprovals(): List<Approval> = withContext(Dispatchers.IO) {
        val a = JSONArray(authed { url(ep("/approvals/pending")) }.json()); (0 until a.length()).map { Approval.from(a.getJSONObject(it)) }
    }

    suspend fun decide(id: String, approve: Boolean, verified: Boolean, signature: String? = null) = withContext(Dispatchers.IO) {
        val b = JSONObject().put("approve", approve).put("verified", verified); signature?.let { b.put("signature", it) }
        authed { url(ep("/approvals/$id/decision")).post(b.toString().toRequestBody(JSON)) }.json()
    }

    suspend fun pendingTransfers(): List<Transfer> = withContext(Dispatchers.IO) {
        val a = JSONArray(authed { url(ep("/transfers/pending")) }.json()); (0 until a.length()).map { Transfer.from(a.getJSONObject(it)) }
    }

    fun download(id: String): Response = authed { url(ep("/transfers/$id/download")) }.also { if (!it.isSuccessful) { it.close(); throw ApiException(it.code, "Download failed (${it.code})") } }

    suspend fun ack(id: String, savedTo: String) = withContext(Dispatchers.IO) {
        authed { url(ep("/transfers/$id/ack")).post(JSONObject().put("savedTo", savedTo).toString().toRequestBody(JSON)) }.json()
    }

    suspend fun unpair() = withContext(Dispatchers.IO) {
        runCatching { Prefs.deviceId?.let { d -> authed { url(ep("/devices/$d")).delete() }.close() } }
        runCatching { authed { url(ep("/auth/logout")).post("{}".toRequestBody(JSON)) }.close() }
        Prefs.clearAccount(); Prefs.approvalKeySent = false; ApprovalKey.wipe()
    }

    data class Captcha(val svg: String, val token: String, val devAnswer: String?)

    suspend fun captcha(): Captcha = withContext(Dispatchers.IO) {
        val j = JSONObject(exec(Request.Builder().url(ep("/auth/captcha")).build()).json())
        Captcha(j.getString("svg"), j.getString("token"), j.optString("devAnswer").ifEmpty { null })
    }

    /** Email sign-in / sign-up, then registers this phone as a device so approvals and files can reach it. */
    suspend fun signIn(email: String, password: String, captchaToken: String?, captchaAnswer: String?, name: String? = null, create: Boolean = false): Unit = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email.trim()).put("password", password)
        if (captchaToken != null) body.put("captchaToken", captchaToken).put("captchaAnswer", captchaAnswer ?: "")
        if (create) body.put("name", name ?: "")
        val r = exec(Request.Builder().url(ep(if (create) "/auth/signup" else "/auth/login")).post(body.toString().toRequestBody(JSON)).build())
        val raw = r.use { resp ->
            val txt = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val j = runCatching { JSONObject(txt) }.getOrNull()
                throw ApiException(if (j?.optBoolean("captcha") == true) 428 else resp.code, j?.optString("error")?.ifEmpty { null } ?: "Server error ${resp.code}")
            }
            txt
        }
        val j = JSONObject(raw)
        val at = j.getString("accessToken"); val rt = j.getString("refreshToken")
        adopt(at)
        // Unlock end-to-end encrypted sync with a key derived from the password (never sent anywhere).
        runCatching { app.cairn.browser.vault.Sync.setupKey(email, password) }.onFailure { app.cairn.browser.vault.Sync.status.value = it.message ?: "Sync is locked" }
        if (rt.isEmpty()) Unit
    }

    /** Signed in with a passkey on the Cairn Account page: turn that web session into this phone's device session. */
    suspend fun signInWithSession(accessToken: String): Unit = withContext(Dispatchers.IO) {
        adopt(accessToken)
        // A passkey proves who you are but doesn't carry the sync key; sync unlocks the first time the password is entered.
        if (app.cairn.browser.vault.Sync.status.value.isBlank()) app.cairn.browser.vault.Sync.status.value = "Signed in with a passkey. Enter your password once in Sync to unlock your synced data."
    }

    /** One-time link that opens the Cairn Account page signed in, at passkey setup (or at the passkey list). */
    suspend fun passkeySetupLink(view: String? = null): String = withContext(Dispatchers.IO) {
        val b = JSONObject().put("from", "android"); if (view != null) b.put("view", view)
        JSONObject(authed { url(ep("/passkeys/setup-link")).post(b.toString().toRequestBody(JSON)) }.json()).getString("url")
    }

    /** Cairn Chat: share the page you're on (held on the server for 30 minutes, only for you). Returns its id. */
    suspend fun chatContext(url: String, title: String, text: String, selection: String = ""): String = withContext(Dispatchers.IO) {
        val b = JSONObject().put("url", url).put("title", title.take(300)).put("text", text.take(60_000)).put("selection", selection.take(8000))
        JSONObject(authed { url(ep("/chatbot/context")).post(b.toString().toRequestBody(JSON)) }.json()).getString("id")
    }

    /** One-time link that opens Cairn Chat signed in, optionally with a shared page and a first question. */
    suspend fun chatLink(contextId: String? = null, prompt: String? = null): String = withContext(Dispatchers.IO) {
        val b = JSONObject().put("from", "android")
        if (contextId != null) b.put("contextId", contextId)
        if (!prompt.isNullOrBlank()) b.put("prompt", prompt.take(500))
        JSONObject(authed { url(ep("/chatbot/link")).post(b.toString().toRequestBody(JSON)) }.json()).getString("url")
    }

    /** Turns an account session into a device session (same flow as scanning the desktop QR code). */
    private fun adopt(at: String) {
        val start = JSONObject(exec(Request.Builder().url(ep("/devices/pair/start")).header("Authorization", "Bearer $at")
            .post("{}".toRequestBody(JSON)).build()).json())
        val pairBody = JSONObject().put("code", start.getString("code")).put("name", "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}".take(80))
        runCatching { android.net.Uri.parse(start.optString("payload")).getQueryParameter("s") }.getOrNull()?.let { pairBody.put("secret", it) }
        ApprovalKey.publicKey()?.let { pairBody.put("approvalKey", it) }
        if (!ApprovalKey.supported) pairBody.put("legacy", true)
        val d = JSONObject(exec(Request.Builder().url(ep("/devices/pair/complete")).post(pairBody.toString().toRequestBody(JSON)).build()).json())
        runCatching { exec(Request.Builder().url(ep("/auth/logout")).header("Authorization", "Bearer $at").post("{}".toRequestBody(JSON)).build()).close() }
        Prefs.deviceId = d.getString("deviceId"); Prefs.userJson = d.getJSONObject("user").toString()
        Prefs.accessToken = d.getString("accessToken"); Prefs.refreshToken = d.getString("refreshToken")
        Prefs.approvalKeySent = pairBody.has("approvalKey")
    }

    suspend fun me(): JSONObject = withContext(Dispatchers.IO) { JSONObject(authed { url(ep("/auth/me")) }.json()).also { Prefs.userJson = (it.optJSONObject("user") ?: it).toString() } }

    suspend fun devices(): JSONArray = withContext(Dispatchers.IO) { JSONArray(authed { url(ep("/devices")) }.json()) }

    /** OpenAI-format chat completion through the Cairn Cloud proxy (Groq first, NVIDIA NIM fallback, server-side keys). */
    fun aiChat(body: JSONObject): JSONObject {
        val r = authed { url(ep("/ai/chat")).post(body.toString().toRequestBody(JSON)) }
        return JSONObject(r.json())
    }

    suspend fun forgot(email: String) = withContext(Dispatchers.IO) {
        exec(Request.Builder().url(ep("/auth/forgot")).post(JSONObject().put("email", email.trim()).toString().toRequestBody(JSON)).build()).json()
    }

    /** WebSocket URL with a one-time 60-second ticket, so the access token never appears in a URL. */
    fun wsUrl(): String {
        val ticket = runCatching { JSONObject(authed { url(ep("/auth/ws-ticket")).post("{}".toRequestBody(JSON)) }.json()).optString("ticket") }.getOrNull()
        val base = Prefs.server.replaceFirst("http", "ws") + "/ws"
        // No ticket (offline / session expired): never fall back to the access token in the URL; the socket is refused and retried.
        return "$base?ticket=" + (ticket ?: "")
    }

    // ---------- End-to-end encrypted sync (/api/sync/v2) ----------
    fun syncGet(path: String): JSONObject = JSONObject(authed { url(ep("/sync/v2$path")) }.json())
    fun syncSend(path: String, method: String, body: JSONObject): Pair<Int, JSONObject> {
        val r = authed { url(ep("/sync/v2$path")).method(method, body.toString().toRequestBody(JSON)) }
        return r.use { it.code to (runCatching { JSONObject(it.body?.string().orEmpty()) }.getOrNull() ?: JSONObject()) }
    }

    /** Built-in AI without an account: a per-install anonymous token with a small daily quota on Cairn Cloud. */
    fun anonToken(): String? {
        Prefs.anonAiToken.takeIf { it.isNotEmpty() }?.let { return it }
        return runCatching {
            val r = exec(Request.Builder().url(ep("/ai/device")).post(JSONObject().put("platform", "android").toString().toRequestBody(JSON)).build())
            JSONObject(r.json()).optString("token").takeIf { it.startsWith("anon_") }?.also { Prefs.anonAiToken = it }
        }.getOrNull()
    }
    fun anonChat(body: JSONObject): JSONObject {
        val t = anonToken() ?: throw ApiException(503, "Cairn Cloud unavailable")
        val r = exec(Request.Builder().url(ep("/ai/chat")).header("Authorization", "Bearer $t").post(body.toString().toRequestBody(JSON)).build())
        if (r.code == 401) { Prefs.anonAiToken = "" }
        return JSONObject(r.json())
    }

    // ---------- "Continue with Cairn" one-tap (OAuth 2.0 / OIDC) ----------
    /** Client + scopes for an authorize request, or throws with the server's message. */
    suspend fun oauthRequest(query: String): JSONObject = withContext(Dispatchers.IO) {
        JSONObject(exec(Request.Builder().url(ep("/oauth/request?") + query).build()).json())
    }
    /** Approve (or deny) and get the redirect URL that carries the authorization code back to the site. */
    suspend fun oauthApprove(params: JSONObject, approve: Boolean): String = withContext(Dispatchers.IO) {
        val body = JSONObject(params.toString()).put("approve", approve).put("via", "android")
        JSONObject(authed { url(ep("/oauth/approve")).post(body.toString().toRequestBody(JSON)) }.json()).getString("redirect")
    }
}
