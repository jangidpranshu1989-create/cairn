package app.cairn.chat.ui

import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.speech.tts.TextToSpeech
import android.util.LruCache
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import app.cairn.chat.ChatApp
import app.cairn.chat.data.Api
import app.cairn.chat.data.ApiException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

const val BROWSER_PKG = "app.cairn.browser"

fun toast(msg: String) = Toast.makeText(ChatApp.instance, msg, Toast.LENGTH_SHORT).show()

fun copyText(ctx: Context, text: String) {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Cairn Chat", text))
    if (android.os.Build.VERSION.SDK_INT < 33) toast("Copied")
}

fun browserInstalled(ctx: Context): Boolean = runCatching { ctx.packageManager.getPackageInfo(BROWSER_PKG, 0); true }.getOrDefault(false)

/** Same signing key as this app: the only Cairn browser we trust for sign-in. */
fun browserTrusted(ctx: Context): Boolean = browserInstalled(ctx) && ctx.packageManager.checkSignatures(ctx.packageName, BROWSER_PKG) == PackageManager.SIGNATURE_MATCH

/** Links open in the Cairn browser when it's installed (the two apps work as a pair), otherwise in the default browser. */
fun openLink(ctx: Context, url: String) {
    val uri = Uri.parse(url)
    if (uri.scheme !in setOf("http", "https", "mailto")) return
    val i = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (uri.scheme != "mailto" && browserInstalled(ctx)) runCatching { ctx.startActivity(Intent(i).setPackage(BROWSER_PKG)); return }
    runCatching { ctx.startActivity(i) }.onFailure { toast("No app can open this link") }
}

fun shareText(ctx: Context, text: String, title: String = "Cairn Chat") {
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, title), "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Saves a file from Cairn Cloud to Downloads/Cairn (system download manager, shows progress in notifications). */
fun download(ctx: Context, url: String, name: String, mime: String? = null) {
    runCatching {
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120)
        val r = DownloadManager.Request(Uri.parse(url)).setTitle(safe).setDescription("Cairn Chat")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Cairn/$safe")
        if (mime != null) r.setMimeType(mime)
        dm.enqueue(r); toast("Downloading $safe")
    }.onFailure { toast("Couldn't start the download") }
}

// ---------------- Images ----------------
private val cache = object : LruCache<String, ImageBitmap>(48 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

/** Loads [url] (free image services can be rate limited, so a busy reply is retried a few times). */
suspend fun loadImage(url: String, maxSide: Int = 1600): ImageBitmap? {
    cache.get(url)?.let { return it }
    return withContext(Dispatchers.IO) {
        var bytes: ByteArray? = null
        for (attempt in 0 until 4) {
            try { bytes = Api.bytes(url); break } catch (_: ApiException) { delay(10_000L) }
        }
        val b = bytes ?: return@withContext null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o)
        var s = 1; while (maxOf(o.outWidth, o.outHeight) / s > maxSide) s *= 2
        BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()?.also { cache.put(url, it) }
    }
}

@Composable
fun NetImage(url: String, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop, placeholder: @Composable () -> Unit = {}, failed: @Composable () -> Unit = {}, alignment: Alignment = Alignment.Center) {
    var bmp by remember(url) { mutableStateOf(cache.get(url)) }
    var err by remember(url) { mutableStateOf(false) }
    LaunchedEffect(url) { if (bmp == null) { val b = loadImage(url); if (b == null) err = true else bmp = b } }
    Box(modifier, contentAlignment = Alignment.Center) {
        val b = bmp
        when { b != null -> Image(b, null, Modifier.matchParentSize(), contentScale = scale, alignment = alignment); err -> failed(); else -> placeholder() }
    }
}

// ---------------- Read aloud ----------------
object Speaker {
    private var tts: TextToSpeech? = null
    var speakingId by mutableStateOf<String?>(null)

    /** Reads [text] aloud (tap again to stop). [lang] (BCP-47, e.g. "fr-FR") is for flashcards in another language. */
    fun toggle(id: String, text: String, lang: String? = null) {
        if (speakingId == id) { stop(); return }
        val plain = Voice.cleanForSpeech(text.replace(Regex("```[\\s\\S]*?```"), " ")).replace(Regex("\\s+"), " ").trim().take(3900)
        stop()
        if (plain.isBlank()) return
        speakingId = id
        if (NaturalVoice.enabled) {
            val parts = NaturalVoice.chunks(plain)
            parts.forEachIndexed { i, p ->
                NaturalVoice.enqueue(p, lang = lang, onDone = { if (i == parts.lastIndex && speakingId == id) speakingId = null },
                    onFail = { if (speakingId == id) { NaturalVoice.stop(); device(id, parts.drop(i).joinToString(" "), lang) } })
            }
            return
        }
        device(id, plain, lang)
    }

    private fun device(id: String, plain: String, lang: String?) {
        val go = { t: TextToSpeech ->
            val hindi = plain.count { it in '\u0900'..'\u097F' } > plain.length / 5
            val want = when { !lang.isNullOrBlank() -> Locale.forLanguageTag(lang); hindi -> Locale("hi", "IN"); else -> Locale("en", "IN") }
            bestVoice(t, want)
            t.setSpeechRate(1.02f)
            t.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(u: String?) {}
                override fun onDone(u: String?) { if (speakingId == u) speakingId = null }
                @Deprecated("Deprecated in Java") override fun onError(u: String?) { speakingId = null }
            })
            // The engine caps one utterance (~4000 chars); long answers go sentence group by sentence group.
            val parts = NaturalVoice.chunks(plain, 1200)
            parts.forEachIndexed { i, p -> t.speak(p, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, if (i == parts.lastIndex) id else "$id#$i") }
        }
        val t = tts
        if (t != null) go(t) else { var created: TextToSpeech? = null; created = TextToSpeech(ChatApp.instance) { st -> if (st == TextToSpeech.SUCCESS) { tts = created; if (speakingId == id) go(created!!) } else { speakingId = null; toast("Read aloud isn't available on this phone") } } }
    }

    /** The most natural installed voice for a language: right country, highest quality, offline first. */
    fun bestVoice(t: TextToSpeech, want: Locale) {
        val voices = runCatching { t.voices }.getOrNull().orEmpty()
        val best = voices.filter { it.locale.language == want.language && !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            .sortedWith(compareByDescending<android.speech.tts.Voice> { it.locale.country == want.country }.thenByDescending { it.quality }.thenBy { it.isNetworkConnectionRequired }.thenBy { it.latency })
            .firstOrNull()
        if (best != null) runCatching { t.voice = best } else runCatching { t.language = want }
    }

    fun stop() { tts?.stop(); NaturalVoice.stop(); speakingId = null }
}
