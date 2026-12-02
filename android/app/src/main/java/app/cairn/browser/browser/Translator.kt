package app.cairn.browser.browser

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

/**
 * Page translation engine. Uses Google's free web translation endpoint first (fast, 100+ languages, no key, no AI
 * quota); the caller falls back to Cairn's AI for a batch only if that fails. Text is sent in batches of short strings,
 * the same way Chrome's built-in translate works.
 */
object Translator {
    /** Display name → Google language code. Indian languages first. */
    val LANGS: List<Pair<String, String>> = listOf(
        "Hindi" to "hi", "English" to "en", "Bengali" to "bn", "Marathi" to "mr", "Telugu" to "te", "Tamil" to "ta",
        "Gujarati" to "gu", "Kannada" to "kn", "Malayalam" to "ml", "Punjabi" to "pa", "Odia" to "or", "Urdu" to "ur",
        "Assamese" to "as", "Sanskrit" to "sa", "Nepali" to "ne", "Konkani" to "gom", "Maithili" to "mai", "Sindhi" to "sd",
        "Bhojpuri" to "bho", "Dogri" to "doi", "Manipuri" to "mni-Mtei",
        "Spanish" to "es", "French" to "fr", "German" to "de", "Italian" to "it", "Portuguese" to "pt", "Russian" to "ru",
        "Arabic" to "ar", "Persian" to "fa", "Turkish" to "tr", "Chinese (Simplified)" to "zh-CN", "Chinese (Traditional)" to "zh-TW",
        "Japanese" to "ja", "Korean" to "ko", "Indonesian" to "id", "Malay" to "ms", "Thai" to "th", "Vietnamese" to "vi",
        "Filipino" to "tl", "Dutch" to "nl", "Polish" to "pl", "Ukrainian" to "uk", "Greek" to "el", "Hebrew" to "iw",
        "Swahili" to "sw", "Sinhala" to "si",
    )

    /** "Hindi" / "hindi" / "hi" / "हिन्दी" → "hi". Null when the language isn't known (the AI then translates). */
    fun code(language: String): String? {
        val l = language.trim().lowercase()
        LANGS.firstOrNull { it.first.lowercase() == l || it.second.lowercase() == l }?.let { return it.second }
        return when (l) {
            "हिंदी", "हिन्दी" -> "hi"; "bangla", "বাংলা" -> "bn"; "தமிழ்" -> "ta"; "తెలుగు" -> "te"; "मराठी" -> "mr"; "ગુજરાતી" -> "gu"
            "ಕನ್ನಡ" -> "kn"; "മലയാളം" -> "ml"; "ਪੰਜਾਬੀ" -> "pa"; "oriya" -> "or"; "chinese", "mandarin" -> "zh-CN"; "farsi" -> "fa"
            else -> LANGS.firstOrNull { l.startsWith(it.first.lowercase().substringBefore(' ')) }?.second
        }
    }

    fun nameOf(code: String) = LANGS.firstOrNull { it.second.equals(code, true) }?.first ?: code

    private val http = OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).callTimeout(18, TimeUnit.SECONDS).build()

    /** Result of one batch: the translated strings (same order) and the detected source language. */
    data class Batch(val texts: List<String>, val source: String)

    /** Translates [texts] into [target] (a Google code). Throws on network / format errors so the caller can fall back. */
    suspend fun translate(texts: List<String>, target: String): Batch = withContext(Dispatchers.IO) {
        if (texts.isEmpty()) return@withContext Batch(emptyList(), "")
        val form = FormBody.Builder().apply { texts.forEach { add("q", it) } }.build()
        val url = "https://translate.googleapis.com/translate_a/t?client=gtx&sl=auto&tl=" + Uri.encode(target) + "&dj=1"
        val body = http.newCall(Request.Builder().url(url).post(form).header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36").build())
            .execute().use { r -> if (!r.isSuccessful) throw Exception("Translate HTTP ${r.code}"); r.body?.string().orEmpty() }
        val arr = JSONArray(body)
        // One string in → the API may answer with a bare string pair instead of a list of pairs.
        val items = if (texts.size == 1 && arr.length() == 2 && arr.opt(0) is String) JSONArray().put(arr) else arr
        if (items.length() != texts.size) throw Exception("Translate returned ${items.length()} of ${texts.size}")
        var src = ""
        val out = (0 until items.length()).map { i ->
            when (val x = items.opt(i)) {
                is JSONArray -> { if (src.isEmpty()) src = x.optString(1); x.optString(0) }
                is String -> x
                else -> ""
            }
        }
        Batch(out, src)
    }
}
