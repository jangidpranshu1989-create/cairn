package app.cairn.chat.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.TimeZone

data class Source(val n: Int, val title: String, val url: String, val site: String, val snippet: String)
data class Art(val id: String, val version: Int, val type: String, val title: String, val language: String, val content: String)
data class FileRef(val id: String, val name: String, val format: String, val label: String, val title: String)
data class Img(val id: String, val src: String, val external: Boolean, val prompt: String, val width: Int, val height: Int,
               val credit: String = "", val link: String = "", val license: String = "", val found: Boolean = false)
data class Attach(val kind: String, val name: String, val id: String? = null, val mime: String? = null, val text: String? = null, val local: android.net.Uri? = null,
                  val fileKind: String = if (kind == "image") "image" else "file", val size: Long = -1, val note: String? = null, val duration: Int = 0)
class Step(val id: String, val label: String, state: String) { var state by mutableStateOf(state); var error by mutableStateOf<String?>(null) }
data class PageRef(val url: String, val title: String)
data class ThreadInfo(val id: String, val title: String, val pinned: Boolean, val updatedAt: Long)

private fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
fun src(o: JSONObject) = Source(o.optInt("n"), o.optString("title"), o.optString("url"), o.optString("site"), o.optString("snippet"))
fun art(o: JSONObject) = Art(o.optString("id"), o.optInt("version", 1), o.optString("type"), o.optString("title"), o.optString("language"), o.optString("content"))
fun fileRef(o: JSONObject) = FileRef(o.optString("id"), o.optString("name"), o.optString("format"), o.optString("label"), o.optString("title"))
fun img(o: JSONObject) = Img(o.optString("id"), o.optString("src"), o.optBoolean("external"), o.optString("prompt"), o.optInt("width", 1024).coerceAtLeast(1), o.optInt("height", 1024).coerceAtLeast(1),
    o.optString("credit"), o.optString("link"), o.optString("license"), o.optBoolean("found"))

class Msg(id: String?, val role: String, content: String = "") {
    var id by mutableStateOf(id)
    var content by mutableStateOf(content)
    var streaming by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    val sources = mutableStateListOf<Source>()
    val cards = mutableStateListOf<JSONObject>()
    val arts = mutableStateListOf<Art>()
    val files = mutableStateListOf<FileRef>()
    val images = mutableStateListOf<Img>()
    val steps = mutableStateListOf<Step>()
    val suggestions = mutableStateListOf<String>()
    /** Facts Cairn saved to memory during this answer (shown as a small chip). */
    val memories = mutableStateListOf<String>()
    var voice = false
    var attachments: List<Attach> = emptyList()
    var page: PageRef? = null

    companion object {
        fun from(o: JSONObject): Msg {
            val m = Msg(o.optString("id"), o.optString("role"), o.optString("content"))
            val meta = o.optJSONObject("meta") ?: JSONObject()
            meta.optJSONArray("sources").objs().forEach { m.sources += src(it) }
            meta.optJSONArray("cards").objs().forEach { m.cards += it }
            meta.optJSONArray("artifacts").objs().forEach { m.arts += art(it) }
            meta.optJSONArray("files").objs().forEach { m.files += fileRef(it) }
            meta.optJSONArray("images").objs().forEach { m.images += img(it) }
            meta.optJSONArray("suggestions")?.let { a -> for (i in 0 until a.length()) a.optString(i).takeIf { it.isNotBlank() }?.let { m.suggestions += it } }
            m.voice = meta.optBoolean("voice")
            meta.optJSONArray("steps").objs().forEachIndexed { i, s -> m.steps += Step("s$i", s.optString("label"), "done") }
            m.attachments = meta.optJSONArray("attachments").objs().map { Attach(it.optString("kind"), it.optString("name"), it.optString("id").ifBlank { null }, it.optString("mime").ifBlank { null },
                text = it.optString("text").ifBlank { null }, fileKind = it.optString("fileKind").ifBlank { if (it.optString("kind") == "image") "image" else "file" }, size = it.optLong("size", -1), duration = it.optInt("duration")) }
            meta.optJSONObject("page")?.let { p -> if (p.optString("url").isNotBlank()) m.page = PageRef(p.optString("url"), p.optString("title")) }
            return m
        }
    }
}

/** The whole conversation state, observed by the UI. One active chat at a time, like the web app. */
object Chat {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val threads = mutableStateListOf<ThreadInfo>()
    val messages = mutableStateListOf<Msg>()
    var threadId by mutableStateOf<String?>(null)
    var title by mutableStateOf("New chat")
    var busy by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var banner by mutableStateOf<String?>(null)
    /** Page shared from the Cairn browser for the next message. */
    var pendingContext by mutableStateOf<Pair<String, PageRef>?>(null)
    /** Last artifact opened in the viewer. */
    var openArt by mutableStateOf<Art?>(null)
    var live = mutableStateListOf<JSONObject>()
    var status by mutableStateOf<JSONObject?>(null)

    private var call: Call? = null
    private var job: Job? = null

    fun country(): String = Locale.getDefault().country.takeIf { it.length == 2 }?.uppercase() ?: "IN"

    fun loadThreads(q: String = "") = scope.launch {
        runCatching { Api.threads(q) }.onSuccess { a ->
            threads.clear(); a.let { arr -> for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { threads += ThreadInfo(it.optString("id"), it.optString("title"), it.optBoolean("pinned"), it.optLong("updatedAt")) } }
        }
    }

    fun loadHome() = scope.launch {
        if (status == null) runCatching { Api.status() }.onSuccess { status = it }
    }

    fun newChat() { stop(); threadId = null; title = "New chat"; messages.clear(); banner = null; Store.lastThread = null }

    fun open(id: String) = scope.launch {
        stop(); loading = true; banner = null
        runCatching { Api.thread(id) }.onSuccess { j ->
            threadId = id; title = j.optJSONObject("thread")?.optString("title") ?: "Chat"
            messages.clear(); j.optJSONArray("messages").objs().forEach { messages += Msg.from(it) }
            Store.lastThread = id
        }.onFailure { banner = it.message; if ((it as? ApiException)?.code == 404) { Store.lastThread = null; newChat() } }
        loading = false
    }

    fun rename(id: String, t: String) = scope.launch { runCatching { Api.patchThread(id, title = t) }; if (id == threadId) title = t; loadThreads() }
    fun pin(id: String, p: Boolean) = scope.launch { runCatching { Api.patchThread(id, pinned = p) }; loadThreads() }
    fun delete(id: String) = scope.launch { runCatching { Api.deleteThread(id) }; if (id == threadId) newChat(); loadThreads() }

    fun stop() { call?.cancel(); call = null; job?.cancel(); job = null; busy = false; messages.lastOrNull()?.streaming = false }

    /** Sends [text] (with attachments); [regenerate] re-answers an assistant message; [editFrom] replaces a user message and everything after. */
    fun send(text: String, attachments: List<Attach> = emptyList(), regenerate: String? = null, editFrom: String? = null, voice: Boolean = false): Msg? {
        if (busy) return null
        messages.lastOrNull()?.suggestions?.clear()
        busy = true; banner = null
        val ctx = pendingContext; pendingContext = null
        if (editFrom != null) { val i = messages.indexOfFirst { it.id == editFrom }; if (i >= 0) while (messages.size > i) messages.removeAt(messages.size - 1) }
        if (regenerate != null) { val i = messages.indexOfFirst { it.id == regenerate }; if (i >= 0) while (messages.size > i) messages.removeAt(messages.size - 1) }
        if (regenerate == null) messages += Msg(null, "user", text).also { it.attachments = attachments; it.page = ctx?.second }
        val answer = Msg(null, "assistant").also { it.streaming = true; it.voice = voice }
        messages += answer
        job = scope.launch {
            try {
                val tid = threadId ?: Api.newThread().getString("id").also { threadId = it; Store.lastThread = it }
                val body = JSONObject().put("text", text)
                    .put("client", JSONObject().put("tz", TimeZone.getDefault().id).put("country", country()).put("inCairn", false))
                if (voice) body.put("voice", true)
                if (regenerate != null) body.put("regenerate", regenerate)
                if (editFrom != null) body.put("editFrom", editFrom)
                if (ctx != null) body.put("contextId", ctx.first)
                if (attachments.isNotEmpty()) body.put("attachments", JSONArray().apply {
                    attachments.forEach { a -> put(if (a.kind == "image") JSONObject().put("kind", "image").put("id", a.id) else JSONObject().put("kind", "text").put("name", a.name).put("text", a.text ?: "").put("fileKind", a.fileKind).put("size", a.size).put("duration", a.duration).apply { a.note?.let { put("note", it) } }) }
                })
                // Plain links typed or shared on their own are read by the server ("page.url").
                if (ctx == null && attachments.isEmpty()) Regex("^https?://\\S+$").find(text.trim())?.let { body.put("page", JSONObject().put("url", it.value)) }
                withContext(Dispatchers.IO) {
                    Api.stream(tid, body, { call = it }) { ev -> scope.launch { handle(ev, answer) } }
                }
            } catch (e: Exception) {
                if (busy) answer.error = when {
                    e is java.io.IOException && e.message == "Canceled" -> null
                    e is java.net.UnknownHostException || e is java.net.ConnectException -> "No connection. Check your internet and try again."
                    e is java.net.SocketTimeoutException -> "Cairn Cloud is taking too long (it may be waking up). Try again."
                    else -> e.message ?: "Something went wrong"
                }
            } finally {
                answer.streaming = false; busy = false; call = null
                if (answer.content.isBlank() && answer.error == null && answer.arts.isEmpty() && answer.images.isEmpty() && answer.files.isEmpty()) answer.error = "Stopped"
                loadThreads()
            }
        }
        return answer
    }

    private fun handle(ev: JSONObject, a: Msg) {
        when (ev.optString("t")) {
            "start" -> { ev.optString("userMessageId").ifBlank { null }?.let { id -> messages.getOrNull(messages.indexOf(a) - 1)?.takeIf { it.role == "user" }?.id = id } }
            "text" -> a.content += ev.optString("d")
            "replace" -> a.content = ev.optString("text")
            "memory" -> ev.optJSONObject("memory")?.optString("fact")?.ifBlank { null }?.let { if (it !in a.memories) a.memories += it }
            "tool" -> {
                val id = ev.optString("id"); val s = a.steps.firstOrNull { it.id == id }
                if (s == null) a.steps += Step(id, ev.optString("label").ifBlank { ev.optString("name") }, ev.optString("state", "run"))
                else { s.state = ev.optString("state"); ev.optString("error").ifBlank { null }?.let { s.error = it } }
            }
            "sources" -> ev.optJSONArray("items").objs().forEach { o -> val s = src(o); if (a.sources.none { it.url == s.url }) a.sources += s }
            "card" -> ev.optJSONObject("card")?.let { a.cards += it }
            "artifact" -> ev.optJSONObject("artifact")?.let { val x = art(it); a.arts.removeAll { o -> o.id == x.id }; a.arts += x; openArt = x }
            "file" -> ev.optJSONObject("file")?.let { a.files += fileRef(it) }
            "files" -> { a.id = ev.optString("messageId").ifBlank { a.id }; a.files.clear(); ev.optJSONArray("files").objs().forEach { a.files += fileRef(it) } }
            "image" -> ev.optJSONObject("image")?.let { a.images += img(it) }
            "suggestions" -> { a.suggestions.clear(); ev.optJSONArray("items")?.let { arr -> for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { a.suggestions += it } } }
            "title" -> title = ev.optString("title").ifBlank { title }
            "error" -> a.error = ev.optString("message").ifBlank { "Something went wrong" }
            "done" -> { ev.optString("messageId").ifBlank { null }?.let { a.id = it }; a.streaming = false }
        }
    }

    /** Previous versions of an artifact across this chat (same id). */
    fun versions(id: String): List<Art> = messages.flatMap { it.arts }.filter { it.id == id }.distinctBy { it.version }.sortedBy { it.version }

    suspend fun shareContext(url: String, title: String, text: String, selection: String) {
        runCatching { Api.context(url, title, text, selection) }.onSuccess { pendingContext = it to PageRef(url, title.ifBlank { url }) }
            .onFailure { banner = "Couldn't share the page: ${it.message}" }
    }
}
