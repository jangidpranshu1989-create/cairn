package app.kairo.agent

import android.content.Context
import app.kairo.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class CloudException(val status: Int, msg: String, val quota: Boolean = false) : Exception(msg)

/**
 * Kairo's AI goes through Kairo Cloud (no keys in the app): an anonymous per-install token from /api/ai/device, then
 * OpenAI-format chat completions with tool calling on /api/ai/chat. The server picks the provider (Groq and others).
 * With the training opt-out on, every request carries `noTraining: true` and the header `X-No-Training: 1`.
 */
class Cloud(private val ctx: Context, private val onUsage: (limit: Int?) -> Unit = {}, private val noTraining: () -> Boolean = { true }) {
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).callTimeout(150, TimeUnit.SECONDS).build()
    private val JSON_T = "application/json".toMediaType()
    private val prefs get() = ctx.getSharedPreferences("kairo_cloud", Context.MODE_PRIVATE)
    val base: String get() = prefs.getString("server", null)?.takeIf { it.startsWith("http") } ?: BuildConfig.DEFAULT_SERVER.trimEnd('/')

    @Synchronized private fun token(): String {
        prefs.getString("token", null)?.let { return it }
        val req = Request.Builder().url("$base/api/ai/device").post(JSONObject().put("platform", "kairo-android").toString().toRequestBody(JSON_T)).build()
        http.newCall(req).execute().use { r ->
            val t = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw CloudException(r.code, "device token ${r.code}")
            val j = JSONObject(t)
            val tok = j.optString("token").takeIf { it.startsWith("anon_") } ?: throw CloudException(500, "no token")
            prefs.edit().putString("token", tok).putInt("limit", j.optInt("dailyLimit", 0)).apply()
            onUsage(j.optInt("dailyLimit", 0).takeIf { it > 0 })
            return tok
        }
    }
    val dailyLimit get() = prefs.getInt("limit", 0)

    /** One completion. Returns the assistant message (content and/or tool_calls). */
    suspend fun chat(messages: JSONArray, tools: JSONArray? = null, tier: String = "smart", json: Boolean = false, maxTokens: Int = 1800): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("messages", messages).put("tier", tier).put("maxTokens", maxTokens).put("temperature", 0.2).put("stream", false)
        if (tools != null) body.put("tools", tools); if (json) body.put("json", true)
        if (noTraining()) body.put("noTraining", true)
        var attempt = 0
        while (true) {
            val req = Request.Builder().url("$base/api/ai/chat").header("Authorization", "Bearer ${token()}").apply { if (noTraining()) header("X-No-Training", "1") }
                .post(body.toString().toRequestBody(JSON_T)).build()
            val res = http.newCall(req).execute()
            val text = res.use { it.body?.string().orEmpty() }
            if (res.code == 401 && attempt == 0) { prefs.edit().remove("token").apply(); attempt++; continue }
            if (!res.isSuccessful) {
                val j = runCatching { JSONObject(text) }.getOrNull()
                throw CloudException(res.code, j?.optString("error")?.ifBlank { null } ?: "AI ${res.code}", quota = j?.optString("code") == "quota" || (res.code == 429 && text.contains("limit", true)))
            }
            onUsage(null)
            val m = JSONObject(text).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            m.optJSONArray("tool_calls")?.let { if (it.length() == 0) m.remove("tool_calls") }
            // Some models wrap reasoning in <think>; never show it.
            if (m.has("content") && !m.isNull("content")) m.put("content", m.optString("content").replace(Regex("(?s)<think>.*?</think>"), "").trim())
            return@withContext m
        }
        @Suppress("UNREACHABLE_CODE") JSONObject()
    }

    /**
     * Kairo's own mic: the recording (m4a, 16 kHz mono) goes to /api/ai/stt (Whisper large-v3-turbo on the server).
     * [lang] is an ISO-639-1 hint ("hi", "en") or null to let Whisper detect Hinglish itself.
     */
    suspend fun stt(file: java.io.File, lang: String?): String = withContext(Dispatchers.IO) {
        var attempt = 0
        while (true) {
            val body = okhttp3.MultipartBody.Builder().setType(okhttp3.MultipartBody.FORM)
                .addFormDataPart("audio", "voice.m4a", file.asRequestBody("audio/mp4".toMediaType()))
                .apply { if (lang != null) addFormDataPart("language", lang) }.build()
            val req = Request.Builder().url("$base/api/ai/stt").header("Authorization", "Bearer ${token()}").apply { if (noTraining()) header("X-No-Training", "1") }.post(body).build()
            val res = http.newCall(req).execute()
            val text = res.use { it.body?.string().orEmpty() }
            if (res.code == 401 && attempt == 0) { prefs.edit().remove("token").apply(); attempt++; continue }
            if (!res.isSuccessful) {
                val j = runCatching { JSONObject(text) }.getOrNull()
                throw CloudException(res.code, j?.optString("error")?.ifBlank { null } ?: "stt ${res.code}", quota = j?.optString("code") == "quota")
            }
            onUsage(null)
            return@withContext JSONObject(text).optString("text").trim()
        }
        @Suppress("UNREACHABLE_CODE") ""
    }
}
