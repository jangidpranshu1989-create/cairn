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
                    val draft: String? = null, val image: Uri? = null)

object Ui {
    var draft by mutableStateOf("")
    val attachments = mutableStateListOf<Attach>()
    var uploading by mutableIntStateOf(0)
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
    private val pickImage = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) attach(u) }
    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) attach(u) }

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

    private fun handle(i: Intent?) {
        i ?: return
        when (i.action) {
            "app.cairn.chat.action.ASK" -> Ui.incoming = Incoming(
                url = i.getStringExtra("url")?.takeIf { it.startsWith("http") }, title = i.getStringExtra("title").orEmpty(),
                text = i.getStringExtra("text").orEmpty().take(60_000), selection = i.getStringExtra("selection").orEmpty().take(8000),
                prompt = i.getStringExtra("prompt")?.take(2000)?.ifBlank { null })
            Intent.ACTION_SEND -> {
                val img = if (i.type?.startsWith("image/") == true) (if (android.os.Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)) else null
                val t = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty().take(20_000)
                val subj = i.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
                Ui.incoming = Incoming(draft = listOf(subj, t).filter { it.isNotBlank() }.distinct().joinToString("\n").ifBlank { null }, image = img)
            }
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
    fun pickPhoto() = pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    fun pickDocument() = runCatching { pickFile.launch(arrayOf("application/pdf", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "text/*", "application/json", "application/xml", "image/*", "application/octet-stream")) }

    /** Reads a picked or shared file and uploads it; images become vision attachments, documents become text. */
    fun attach(u: Uri) {
        if (Store.mode == Mode.NONE) { toast("Sign in or continue as a guest first"); return }
        Ui.uploading++
        lifecycleScope.launch {
            try {
                val (name, size) = withContext(Dispatchers.IO) {
                    contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst()) (c.getString(0) ?: "file") to (if (c.isNull(1)) -1L else c.getLong(1)) else null
                    } ?: ("file" to -1L)
                }
                if (size > 8 * 1024 * 1024) { toast("Files can be up to 8 MB"); return@launch }
                val mime = contentResolver.getType(u) ?: "application/octet-stream"
                val bytes = withContext(Dispatchers.IO) { contentResolver.openInputStream(u)?.use { s -> s.readBytes() } } ?: error("Couldn't open the file")
                if (bytes.size > 8 * 1024 * 1024) { toast("Files can be up to 8 MB"); return@launch }
                val j = Api.upload(name, mime, bytes)
                Ui.attachments += if (j.optString("kind") == "image") Attach("image", j.optString("name", name), id = j.optString("id"), mime = j.optString("mime"), local = u)
                    else Attach("text", j.optString("name", name), text = j.optString("text"))
            } catch (e: Exception) { toast(e.message ?: "Couldn't attach the file") }
            finally { Ui.uploading-- }
        }
    }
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
        Ui.incoming = null
        Chat.newChat(); Ui.editing = null
        if (inc.url != null) Chat.shareContext(inc.url, inc.title, inc.text, inc.selection)
        inc.image?.let { Ui.act.attach(it) }
        when {
            inc.prompt != null -> Chat.send(inc.prompt)
            inc.draft != null -> Ui.draft = inc.draft
        }
    }
    LaunchedEffect(mode) { if (mode == Mode.ACCOUNT) Ui.welcome = false }
    if (mode == Mode.NONE || (Ui.welcome && mode == Mode.GUEST)) Welcome() else ChatScreen()
    if (Ui.welcome && mode == Mode.GUEST) androidx.activity.compose.BackHandler { Ui.welcome = false }
}
