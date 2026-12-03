package app.cairn.study.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

class GroqError(msg: String, val code: Int = 0) : Exception(msg)

/** Minimal Groq (OpenAI-compatible) client: chat with tool calling, built-in web search, and Whisper transcription. */
object Groq {
    private const val BASE = "https://api.groq.com/openai/v1"
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
    private val JSON = "application/json".toMediaType()

    val MODELS = listOf(
        "openai/gpt-oss-120b" to "GPT-OSS 120B (smart, tools)",
        "openai/gpt-oss-20b" to "GPT-OSS 20B (fast)",
        "llama-3.3-70b-versatile" to "Llama 3.3 70B",
        "moonshotai/kimi-k2-instruct-0905" to "Kimi K2",
    )
    private const val FALLBACK = "llama-3.3-70b-versatile"
    private const val SMALL = "llama-3.1-8b-instant"

    suspend fun chat(key: String, model: String, messages: JSONArray, tools: JSONArray? = null, temperature: Double = 0.5): JSONObject = withContext(Dispatchers.IO) {
        if (key.isBlank()) throw GroqError("Groq API key missing — add it in Settings → AI Teacher", 401)
        var m = model; var lastErr: GroqError? = null
        for (attempt in 0 until 3) {
            val body = JSONObject().put("model", m).put("messages", messages).put("temperature", temperature).put("max_completion_tokens", 2048)
            if (tools != null && tools.length() > 0) { body.put("tools", tools); body.put("tool_choice", "auto") }
            if (m.startsWith("openai/gpt-oss")) body.put("reasoning_effort", "low")
            val req = Request.Builder().url("$BASE/chat/completions").header("Authorization", "Bearer $key").post(body.toString().toRequestBody(JSON)).build()
            try {
                http.newCall(req).execute().use { r ->
                    val txt = r.body?.string().orEmpty()
                    if (r.isSuccessful) return@withContext JSONObject(txt).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
                    val msg = runCatching { JSONObject(txt).getJSONObject("error").optString("message") }.getOrNull() ?: "HTTP ${r.code}"
                    lastErr = GroqError(msg, r.code)
                    when {
                        r.code == 401 -> throw GroqError("Groq key is invalid — check Settings", 401)
                        r.code == 429 -> { delay(1500); m = if (m == FALLBACK) SMALL else FALLBACK }
                        r.code == 400 && msg.contains("tool", true) && m != FALLBACK -> m = FALLBACK
                        r.code == 413 -> m = FALLBACK
                        r.code >= 500 -> delay(800)
                        else -> throw lastErr!!
                    }
                }
            } catch (e: java.io.IOException) { lastErr = GroqError("No internet: ${e.message}"); delay(600) }
        }
        throw lastErr ?: GroqError("Groq failed")
    }

    /** Groq Compound: a model with its own web search. Used for live info when the Cairn browser isn't on the phone. */
    suspend fun webAnswer(key: String, question: String): String {
        val msgs = JSONArray().put(JSONObject().put("role", "user").put("content", "Search the web and answer accurately with source URLs. Question: $question"))
        return runCatching { chat(key, "groq/compound-mini", msgs, null, 0.2).optString("content") }.getOrElse { "Web search unavailable: ${it.message}" }
    }

    /** Whisper speech-to-text (used for recorded lectures; live dictation uses the on-device recognizer). */
    suspend fun transcribe(key: String, file: File, language: String? = null): String = withContext(Dispatchers.IO) {
        val mb = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("model", "whisper-large-v3-turbo")
            .addFormDataPart("file", file.name, file.asRequestBody("audio/mp4".toMediaType()))
        language?.let { mb.addFormDataPart("language", it) }
        val req = Request.Builder().url("$BASE/audio/transcriptions").header("Authorization", "Bearer $key").post(mb.build()).build()
        http.newCall(req).execute().use { r ->
            val t = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw GroqError(runCatching { JSONObject(t).getJSONObject("error").optString("message") }.getOrDefault("HTTP ${r.code}"), r.code)
            JSONObject(t).optString("text")
        }
    }
}
