package app.cairn.chat.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import app.cairn.chat.data.Api
import app.cairn.chat.data.Attach
import app.cairn.chat.data.Chat
import app.cairn.chat.data.Mode
import app.cairn.chat.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** Something handed to Cairn Chat from outside: the Cairn browser's page, a share, or selected text. */
data class Incoming(val url: String? = null, val title: String = "", val text: String = "", val selection: String = "", val prompt: String? = null,
                    val draft: String? = null, val files: List<Uri> = emptyList())

/** A file on its way up, with live progress for the chip. */
class Upload(val name: String, val kind: String) { var progress by mutableFloatStateOf(0f) }

object Ui {
    var draft by mutableStateOf("")
    val attachments = mutableStateListOf<Attach>()
    val uploads = mutableStateListOf<Upload>()
    val uploading get() = uploads.size
    /** Bumped to move the keyboard focus into the composer (widget "Ask Cairn"). */
    var focusComposer by mutableIntStateOf(0)
    var attachSheet by mutableStateOf(false)
    var editing by mutableStateOf<String?>(null)
    var settings by mutableStateOf(false)
    var incoming by mutableStateOf<Incoming?>(null)
    var signingIn by mutableStateOf(false)
    var signInError by mutableStateOf<String?>(null)
    /** A guest asked to sign in: show the welcome screen over the chat. */
    var welcome by mutableStateOf(false)
    lateinit var act: MainActivity
}

class MainActivity : ComponentActivity() {

    private val browserSignIn = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val code = r.data?.getStringExtra("code"); val server = r.data?.getStringExtra("server")
        if (r.resultCode != Activity.RESULT_OK || code.isNullOrBlank() || server.isNullOrBlank()) {
            Ui.signingIn = false
            Ui.signInError = r.data?.getStringExtra("error") ?: if (r.resultCode == Activity.RESULT_CANCELED) null else "The Cairn browser couldn't sign you in"
            return@registerForActivityResult
        }
        lifecycleScope.launch {
            runCatching { Api.redeem(server, code) }.onSuccess { Chat.newChat(); Chat.loadThreads() }.onFailure { Ui.signInError = it.message }
            Ui.signingIn = false
        }
    }
    private val voice = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val said = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!said.isNullOrBlank()) Ui.draft = (Ui.draft.trimEnd() + " " + said).trim()
    }
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) Voice.start(this) else toast("Cairn Live needs the microphone. Allow it in Settings > Apps > Cairn Chat.")
    }
    private val pickImages = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(6)) { us -> us.forEach { attach(it) } }
    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { us -> us.take(6).forEach { attach(it) } }
    private var cameraUri: Uri? = null
    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok -> val u = cameraUri; if (ok && u != null) attach(u) }
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) openCamera() else toast("Allow the camera to take a photo") }
    private val recordPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) Recorder.start(this) else toast("Allow the microphone to send a voice message") }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Ui.act = this
        handle(intent)
        setContent {
            ChatTheme {
                val dark = C.dark
                SideEffect { WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
                App()
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    override fun onStop() { super.onStop(); Chat.foreground = false; if (Recorder.active) Recorder.cancel() }

    override fun onStart() {
        super.onStart(); Chat.foreground = true; Replies.clear(this)
        // Coming back: if the answer was cut off while we were away, pick it up again (or show the saved one).
        val tid = Chat.threadId
        if (tid != null && !Chat.busy && !Chat.loading) lifecycleScope.launch { if (Api.liveStatus(tid) >= 0 && !Chat.busy && Chat.threadId == tid && Chat.messages.lastOrNull()?.role == "user") Chat.resume(tid) }
    }

    private val notifyPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (!ok) Store.notifyReplies = false }
    /** Asks once (Android 13+) so Cairn can say when an answer is ready. */
    fun askNotifications(force: Boolean = true) {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
        if (!force && Store.askedNotify) return
        Store.askedNotify = true
        runCatching { notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
    }

    private fun handle(i: Intent?) {
        i ?: return
        when (i.action) {
            "app.cairn.chat.action.ASK" -> Ui.incoming = Incoming(
                url = i.getStringExtra("url")?.takeIf { it.startsWith("http") }, title = i.getStringExtra("title").orEmpty(),
                text = i.getStringExtra("text").orEmpty().take(60_000), selection = i.getStringExtra("selection").orEmpty().take(8000),
                prompt = i.getStringExtra("prompt")?.take(2000)?.ifBlank { null })
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> {
                val files: List<Uri> = if (i.action == Intent.ACTION_SEND_MULTIPLE) {
                    (if (android.os.Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)).orEmpty()
                } else listOfNotNull(if (android.os.Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM))
                val t = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty().take(20_000)
                val subj = i.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
                Ui.incoming = Incoming(draft = listOf(subj, t).filter { it.isNotBlank() }.distinct().joinToString("\n").ifBlank { null }, files = files.take(10))
            }
            // Home-screen widget shortcuts
            ACTION_LIVE -> window.decorView.post { startLive() }
            ACTION_CAMERA -> window.decorView.post { takePhoto() }
            ACTION_PHOTO -> window.decorView.post { pickPhoto() }
            ACTION_FILE -> window.decorView.post { pickDocument() }
            ACTION_OPEN_THREAD -> {
                val tid = i.getStringExtra("thread")
                if (tid != null && tid != Chat.threadId) Chat.open(tid)
                if (i.getBooleanExtra("focus", false)) Ui.focusComposer++
            }
            ACTION_TYPE -> { if (Chat.messages.isNotEmpty()) Chat.newChat(); Ui.focusComposer++ }
            ACTION_VOICE_NOTE -> window.decorView.post { recordVoice() }
            Intent.ACTION_PROCESS_TEXT -> i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.take(8000)?.let { Ui.incoming = Incoming(draft = "\"$it\"\n\n") }
        }
        setIntent(Intent())
    }

    fun signInWithBrowser() {
        if (!browserTrusted(this)) { Ui.signInError = "Install the Cairn browser and sign in there first"; return }
        Ui.signInError = null; Ui.signingIn = true
        runCatching { browserSignIn.launch(Intent("app.cairn.browser.action.CHAT_SIGN_IN").setPackage(BROWSER_PKG)) }
            .onFailure { Ui.signingIn = false; Ui.signInError = "Update the Cairn browser to 3.9 or newer to sign in with it" }
    }

    fun showSignIn() { Ui.signInError = null; Ui.welcome = true }

    fun startVoice() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag()).putExtra(RecognizerIntent.EXTRA_PROMPT, "Ask Cairn")
        runCatching { voice.launch(i) }.onFailure { toast("Voice typing isn't available on this phone") }
    }
    /** Opens Cairn Live (hands-free voice conversation), asking for the microphone the first time. */
    fun startLive() {
        if (Store.mode == Mode.NONE) { toast("Sign in or continue as a guest first"); return }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) Voice.start(this)
        else micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
    }
    fun pickPhoto() = runCatching { pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.onFailure { toast("No photo picker on this phone") }
    fun pickDocument() = runCatching { pickFiles.launch(arrayOf("*/*")) }.onFailure { toast("No file picker on this phone") }
    fun takePhoto() {
        if (checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) openCamera()
        else cameraPermission.launch(android.Manifest.permission.CAMERA)
    }
    private fun openCamera() {
        val dir = java.io.File(cacheDir, "camera").apply { mkdirs(); listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000 }?.forEach { it.delete() } }
        val f = java.io.File(dir, "Photo-${System.currentTimeMillis()}.jpg")
        val u = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", f)
        cameraUri = u
        runCatching { camera.launch(u) }.onFailure { toast("No camera app found") }
    }
    /** Voice message: record in the composer, then send it (or turn it into text). */
    fun recordVoice() {
        if (Store.mode == Mode.NONE) { toast("Sign in or continue as a guest first"); return }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) Recorder.start(this)
        else recordPermission.launch(android.Manifest.permission.RECORD_AUDIO)
    }

    /**
     * Attaches any file up to 100 MB. Photos are resized on the phone (1600 px, JPEG) so they upload in a second;
     * everything else streams to Cairn Cloud with live progress, where it is read, transcribed or described.
     */
    fun attach(u: Uri) {
        if (Store.mode == Mode.NONE) { toast("Sign in or continue as a guest first"); return }
        if (Ui.attachments.size + Ui.uploads.size >= 10) { toast("Up to 10 attachments per message"); return }
        lifecycleScope.launch {
            val (name0, size) = withContext(Dispatchers.IO) {
                runCatching { contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) (c.getString(0) ?: "file") to (if (c.isNull(1)) -1L else c.getLong(1)) else null
                } }.getOrNull() ?: ((u.lastPathSegment?.substringAfterLast('/') ?: "file") to -1L)
            }
            var name = name0
            val mime = contentResolver.getType(u) ?: guessMime(name)
            if (size > MAX_FILE) { toast("$name is over 100 MB"); return@launch }
            val up = Upload(name, if (mime.startsWith("image/")) "image" else fileKindOf(name, mime)); Ui.uploads += up
            try {
                val j = if (mime.startsWith("image/") && !mime.contains("gif") && !mime.contains("svg")) {
                    val jpeg = withContext(Dispatchers.Default) { shrinkImage(u) }
                    if (jpeg != null) { name = name.substringBeforeLast('.') + ".jpg"; up.progress = .3f; Api.upload(name, "image/jpeg", jpeg).also { up.progress = 1f } }
                    else Api.uploadStream(name, mime, size, { contentResolver.openInputStream(u) ?: error("Couldn't open the file") }) { up.progress = it }
                } else Api.uploadStream(name, mime, size, { contentResolver.openInputStream(u) ?: error("Couldn't open the file") }) { up.progress = it }
                Ui.attachments += attachFrom(j, name, size, u)
            } catch (e: Exception) { toast(e.message ?: "Couldn't attach the file") }
            finally { Ui.uploads.remove(up) }
        }
    }

    private fun shrinkImage(u: Uri): ByteArray? = runCatching {
        val bmp = if (android.os.Build.VERSION.SDK_INT >= 28) android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(contentResolver, u)) { d, info, _ ->
            val big = maxOf(info.size.width, info.size.height)
            if (big > 1600) { val k = 1600f / big; d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1)) }
            d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        } else {
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(u)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
            var sample = 1; while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= 1600) sample *= 2
            contentResolver.openInputStream(u)?.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) }
        } ?: return null
        java.io.ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, it) }.toByteArray()
    }.getOrNull()

    /** Sends a finished voice message, or (asText) drops its transcript into the composer. */
    fun sendVoiceNote(f: java.io.File, seconds: Int, asText: Boolean) {
        val up = Upload("Voice message", "voice"); Ui.uploads += up
        lifecycleScope.launch {
            try {
                val j = Api.uploadStream("Voice message.m4a", "audio/mp4", f.length(), { f.inputStream() }, mapOf("voice" to "1", "duration" to "$seconds")) { up.progress = it }
                val said = j.optString("text").trim()
                if (said.isBlank()) { toast("Couldn't hear anything in that recording"); return@launch }
                if (asText) { Ui.draft = (Ui.draft.trimEnd() + " " + said).trim(); Ui.focusComposer++ }
                else {
                    val a = Attach("text", "Voice message", text = said, fileKind = "voice", size = f.length(), duration = seconds)
                    val extra = Ui.attachments.toList(); Ui.attachments.clear()
                    Chat.send(said, extra + a)
                }
            } catch (e: Exception) { toast(e.message ?: "Couldn't send the voice message") }
            finally { Ui.uploads.remove(up); f.delete() }
        }
    }

    companion object {
        const val MAX_FILE = 100L * 1024 * 1024
        const val ACTION_LIVE = "app.cairn.chat.action.LIVE"
        const val ACTION_CAMERA = "app.cairn.chat.action.CAMERA"
        const val ACTION_PHOTO = "app.cairn.chat.action.PHOTO"
        const val ACTION_FILE = "app.cairn.chat.action.FILE"
        const val ACTION_TYPE = "app.cairn.chat.action.TYPE"
        const val ACTION_OPEN_THREAD = "app.cairn.chat.action.OPEN_THREAD"
        const val ACTION_VOICE_NOTE = "app.cairn.chat.action.VOICE_NOTE"
    }
}

fun attachFrom(j: org.json.JSONObject, name: String, size: Long, local: Uri?): Attach =
    if (j.optString("kind") == "image") Attach("image", j.optString("name", name), id = j.optString("id"), mime = j.optString("mime"), local = local, size = j.optLong("size", size))
    else Attach("text", j.optString("name", name), text = j.optString("text"), fileKind = j.optString("fileKind", "file"), size = j.optLong("size", size),
        note = j.optString("note").ifBlank { null }, duration = j.optInt("duration"))

fun guessMime(name: String): String = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

fun fileKindOf(name: String, mime: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return when {
        mime.startsWith("image/") -> "image"
        mime.startsWith("audio/") -> "audio"
        mime.startsWith("video/") -> "video"
        ext == "pdf" -> "pdf"
        ext in setOf("xlsx", "xls", "csv", "tsv", "ods") -> "sheet"
        ext in setOf("pptx", "ppt", "key", "odp") -> "slides"
        ext in setOf("docx", "doc", "odt", "rtf") -> "doc"
        ext in setOf("zip", "rar", "7z", "tar", "gz", "apk", "jar") -> "archive"
        mime.startsWith("text/") || ext in setOf("json", "xml", "js", "ts", "py", "kt", "java", "c", "cpp", "go", "rs", "md", "html", "css", "sql", "sh", "yaml", "yml") -> "code"
        else -> "file"
    }
}

fun humanSize(n: Long): String = when {
    n < 0 -> ""
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> "${n / 1024} KB"
    else -> String.format(Locale.US, "%.1f MB", n / 1048576.0)
}

@Composable
fun App() {
    val mode = Store.mode
    LaunchedEffect(mode) {
        if (mode != Mode.NONE) {
            Chat.loadThreads(); Chat.loadHome()
            if (mode == Mode.ACCOUNT) runCatching { Api.me() }
            if (Chat.messages.isEmpty() && Ui.incoming == null) Store.lastThread?.let { Chat.open(it) }
        }
    }
    val inc = Ui.incoming
    LaunchedEffect(inc, mode) {
        if (inc == null || mode == Mode.NONE) return@LaunchedEffect
        // Clearing Ui.incoming changes this effect's key, which cancels the effect ("The coroutine scope left the
        // composition"). Hand the work to Chat's own long-lived scope so the page upload and first send always finish.
        Ui.incoming = null
        Chat.newChat(); Ui.editing = null
        Chat.scope.launch {
            val shared = inc.url == null || Chat.shareContext(inc.url, inc.title, inc.text, inc.selection)
            val link = if (shared) "" else "${inc.title.ifBlank { inc.url!! }}\n${inc.url}\n\n"
            inc.files.forEach { Ui.act.attach(it) }
            when {
                inc.prompt != null -> Chat.send(link + inc.prompt)
                inc.draft != null -> Ui.draft = link + inc.draft
                link.isNotEmpty() -> Ui.draft = link
            }
        }
    }
    LaunchedEffect(mode) { if (mode == Mode.ACCOUNT) Ui.welcome = false }
    if (mode == Mode.NONE || (Ui.welcome && mode == Mode.GUEST)) Welcome() else ChatScreen()
    if (Ui.welcome && mode == Mode.GUEST) androidx.activity.compose.BackHandler { Ui.welcome = false }
}
