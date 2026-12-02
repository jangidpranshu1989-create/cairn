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

/** A page Cairn opened or clicked through while browsing (shown as a live preview card). */
data class PageView(val url: String, val title: String, val shot: String, val action: String, val target: String)
fun pageView(o: JSONObject) = PageView(o.optString("url"), o.optString("title"), o.optString("shot"), o.optString("action", "open"), o.optString("target"))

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
    val pages = mutableStateListOf<PageView>()
    val suggestions = mutableStateListOf<String>()
    /** Facts Cairn saved to memory during this answer (shown as a small chip). */
    val memories = mutableStateListOf<String>()
    var voice = false
    /** Everything received so far; [content] is what's shown, revealed a few words at a time by the pacer. */
    internal val full = StringBuilder(content)
    /** Characters revealed in the last few frames (Markdown fades them in). */
    var fresh by mutableStateOf(0)
    internal var ended = false
    var attachments: List<Attach> = emptyList()
    var page: PageRef? = null
    /** Stable identity for the list (ids arrive late and the same index can hold different messages after an edit). */
    val key: String = java.util.UUID.randomUUID().toString()
    /** When Cairn started on this answer, and how long it worked before the first words (the "Thought for 6s" line). */
    var startedAt by mutableStateOf(0L)
    var thoughtMs by mutableStateOf(0L)
    /** Thumbs up (1) / down (-1) from the user, kept on the device. */
    var feedback by mutableStateOf(0)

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
            meta.optJSONArray("pages").objs().forEach { if (it.optString("url").isNotBlank()) m.pages += pageView(it) }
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
    /** True while the app is on screen (MainActivity onStart/onStop). */
    var foreground = true
    /** Hooks set by the app: keep the process alive while busy, and tell the user when an answer lands. */
    var onBusy: (Boolean) -> Unit = {}
    var onReplied: (threadId: String, title: String, text: String) -> Unit = { _, _, _ -> }
    private var userStopped = false

    fun country(): String = Locale.getDefault().country.takeIf { it.length == 2 }?.uppercase() ?: "IN"

    fun loadThreads(q: String = "") = scope.launch {
        runCatching { Api.threads(q) }.onSuccess { a ->
            threads.clear(); a.let { arr -> for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { threads += ThreadInfo(it.optString("id"), it.optString("title"), it.optBoolean("pinned"), it.optLong("updatedAt")) } }
        }
    }

    fun loadHome() = scope.launch {
        if (status == null) runCatching { Api.status() }.onSuccess { status = it }
    }

    fun newChat() { detach(); threadId = null; title = "New chat"; messages.clear(); banner = null; Store.lastThread = null }

    fun open(id: String) = scope.launch {
        detach(); loading = true; banner = null
        runCatching { Api.thread(id) }.onSuccess { j ->
            threadId = id; title = j.optJSONObject("thread")?.optString("title") ?: "Chat"
            messages.clear(); j.optJSONArray("messages").objs().forEach { messages += Msg.from(it) }
            Store.lastThread = id
            // The answer may still be being written (the app was closed or in the background): pick it up live.
            if (Api.liveStatus(id) >= 0 && threadId == id && !busy) resume(id)
        }.onFailure { banner = it.message; if ((it as? ApiException)?.code == 404) { Store.lastThread = null; newChat() } }
        loading = false
    }

    fun rename(id: String, t: String) = scope.launch { runCatching { Api.patchThread(id, title = t) }; if (id == threadId) title = t; loadThreads() }
    fun pin(id: String, p: Boolean) = scope.launch { runCatching { Api.patchThread(id, pinned = p) }; loadThreads() }
    fun delete(id: String) = scope.launch { runCatching { Api.deleteThread(id) }; if (id == threadId) newChat(); loadThreads() }

    /** Stops the current answer, on the server too. */
    fun stop() {
        val tid = threadId
        if (busy && tid != null) scope.launch(Dispatchers.IO) { Api.stopTurn(tid) }
        detach()
    }

    /** Stops listening without stopping the answer on the server (switching chats). */
    private fun detach() {
        userStopped = true
        call?.cancel(); call = null; job?.cancel(); job = null; markBusy(false)
        messages.lastOrNull()?.let { it.streaming = false; flush(it) }
    }

    private fun markBusy(b: Boolean) { if (busy != b) { busy = b; runCatching { onBusy(b) } } }

    private fun flush(a: Msg) { if (a.content.length != a.full.length) a.content = a.full.toString(); a.fresh = 0 }

    /** Re-attaches to an answer that's being written for [tid] (opened from a notification or after a restart). */
    fun resume(tid: String) {
        if (busy) return
        val answer = Msg(null, "assistant").also { it.streaming = true; it.startedAt = System.currentTimeMillis() }
        messages += answer
        markBusy(true); userStopped = false
        job = scope.launch { run(tid, answer, null) }
    }

    /**
     * Reveals streamed text smoothly, a few words per frame, like ChatGPT: the pace adapts to the backlog so it never
     * falls far behind, and always breaks at a word boundary.
     */
    private fun pace(a: Msg) = scope.launch {
        var idle = 0
        while (true) {
            val shown = a.content.length; val total = a.full.length
            if (total > shown) {
                idle = 0
                val gap = total - shown
                var end = shown + if (a.ended) maxOf(8, gap / 5) else maxOf(2, gap / 14)
                if (end >= total) end = total
                else { val sp = a.full.indexOfAny(charArrayOf(' ', '\n'), end); if (sp in end..end + 14) end = sp + 1 }
                a.content = a.full.substring(0, end)
                a.fresh = minOf(40, a.fresh + (end - shown))
            } else {
                if (a.fresh > 0) a.fresh = maxOf(0, a.fresh - 3)
                if (a.ended && a.fresh == 0) break
                if (++idle > 600 && a.ended) break
            }
            kotlinx.coroutines.delay(16)
        }
    }

    /** Sends [text] (with attachments); [regenerate] re-answers an assistant message; [editFrom] replaces a user message and everything after. */
    fun send(text: String, attachments: List<Attach> = emptyList(), regenerate: String? = null, editFrom: String? = null, voice: Boolean = false): Msg? {
        if (busy) return null
        messages.lastOrNull()?.suggestions?.clear()
        banner = null
        val ctx = pendingContext; pendingContext = null
        if (editFrom != null) { val i = messages.indexOfFirst { it.id == editFrom }; if (i >= 0) while (messages.size > i) messages.removeAt(messages.size - 1) }
        if (regenerate != null) { val i = messages.indexOfFirst { it.id == regenerate }; if (i >= 0) while (messages.size > i) messages.removeAt(messages.size - 1) }
        if (regenerate == null) messages += Msg(null, "user", text).also { it.attachments = attachments; it.page = ctx?.second }
        val answer = Msg(null, "assistant").also { it.streaming = true; it.voice = voice; it.startedAt = System.currentTimeMillis() }
        messages += answer
        markBusy(true); userStopped = false
        job = scope.launch {
            val tid = try { threadId ?: Api.newThread().getString("id").also { threadId = it; Store.lastThread = it } }
                catch (e: Exception) { answer.error = friendly(e); answer.streaming = false; markBusy(false); return@launch }
            val body = JSONObject().put("text", text)
                .put("client", JSONObject().put("tz", TimeZone.getDefault().id).put("country", country()).put("inCairn", false).put("browser", BrowserBridge.available()))
            if (voice) body.put("voice", true)
            if (regenerate != null) body.put("regenerate", regenerate)
            if (editFrom != null) body.put("editFrom", editFrom)
            if (ctx != null) body.put("contextId", ctx.first)
            if (attachments.isNotEmpty()) body.put("attachments", JSONArray().apply {
                attachments.forEach { a -> put(if (a.kind == "image") JSONObject().put("kind", "image").put("id", a.id) else JSONObject().put("kind", "text").put("name", a.name).put("text", a.text ?: "").put("fileKind", a.fileKind).put("size", a.size).put("duration", a.duration).apply { a.note?.let { put("note", it) } }) }
            })
            // Plain links typed or shared on their own are read by the server ("page.url").
            if (ctx == null && attachments.isEmpty()) Regex("^https?://\\S+$").find(text.trim())?.let { body.put("page", JSONObject().put("url", it.value)) }
            run(tid, answer, body)
        }
        return answer
    }

    private fun friendly(e: Exception): String? = when {
        e is java.io.IOException && e.message == "Canceled" -> null
        e is java.net.UnknownHostException || e is java.net.ConnectException -> "No connection. Check your internet and try again."
        e is java.net.SocketTimeoutException -> "Cairn Cloud is taking too long (it may be waking up). Try again."
        else -> e.message ?: "Something went wrong"
    }

    /**
     * Streams one answer ([body] null = attach to one already running), re-attaching after dropped connections.
     *
     * Reliability rules (answers used to vanish or stop half-way):
     * - Events are handled strictly in order on one consumer, and every queued event is applied before the answer is
     *   finalised, so the last words are never lost.
     * - The answer keeps going on the server (detach), so ANY dropped connection — even before the first event —
     *   re-attaches instead of showing an error.
     * - A re-attach replays the turn from the start into a clean answer, so nothing is skipped or doubled even if the
     *   server merged text chunks in its replay log.
     * - If the live answer is gone, the saved one is loaded; an older answer is never shown in its place.
     */
    private suspend fun run(tid: String, answer: Msg, body: JSONObject?) {
        var seen = 0; var done = false
        val pacer = pace(answer)
        val queue = kotlinx.coroutines.channels.Channel<JSONObject>(kotlinx.coroutines.channels.Channel.UNLIMITED)
        val consumer = scope.launch { for (ev in queue) runCatching { handle(ev, answer) } }
        val onEvent: (JSONObject) -> Unit = { ev -> seen++; if (ev.optString("t") == "done") done = true; queue.trySend(ev) }
        try {
            var tries = 0
            if (body != null) {
                try { withContext(Dispatchers.IO) { Api.stream(tid, body, { call = it }, onEvent) } }
                catch (e: Exception) {
                    // Never connected at all (offline): the message didn't reach Cairn, so say so right away.
                    val unreachable = seen == 0 && (e is java.net.UnknownHostException || e is java.net.ConnectException)
                    if (userStopped || e is ApiException || unreachable) throw e
                }
            }
            // The connection dropped (network change, app in the background, server restart): the answer keeps going on
            // the server, so pick it up again.
            while (!done && !userStopped && tries++ < 10) {
                if (tries > 1) kotlinx.coroutines.delay(minOf(1200L * tries, 8000L))
                // Replay from the first event into a clean slate (the text already on screen stays until it's caught up).
                withContext(Dispatchers.Main) { drain(queue); resetForReplay(answer) }
                seen = 0
                val ok = try { withContext(Dispatchers.IO) { Api.live(tid, 0, { call = it }, onEvent) } }
                    catch (e: Exception) { if (userStopped || e is ApiException) throw e; true }
                if (!ok) break
            }
            if (!done && !userStopped) { queue.close(); consumer.join(); reloadAnswer(tid, answer) }
        } catch (e: Exception) {
            if (!userStopped) answer.error = friendly(e)
        } finally {
            queue.close(); runCatching { consumer.join() }
            answer.ended = true
            if (!userStopped) kotlinx.coroutines.withTimeoutOrNull(6000) { pacer.join() }
            pacer.cancel(); flush(answer)
            answer.streaming = false; call = null
            if (answer.thoughtMs == 0L && answer.startedAt > 0) answer.thoughtMs = System.currentTimeMillis() - answer.startedAt
            if (job === kotlin.coroutines.coroutineContext[Job]) { job = null; markBusy(false) }
            if (answer.content.isBlank() && answer.error == null && answer.arts.isEmpty() && answer.images.isEmpty() && answer.files.isEmpty())
                answer.error = if (userStopped) "Stopped" else "Cairn couldn't finish this answer. Tap Retry."
            if (done && answer.error == null && !userStopped) {
                val preview = answer.content.replace(Regex("```[\\s\\S]*?(```|$)"), " ").replace(Regex("[*#>`_]+"), "").replace(Regex("\\s+"), " ").trim()
                runCatching { onReplied(tid, title, preview.ifBlank { "Your answer is ready" }) }
            }
            loadThreads()
        }
    }

    private fun drain(q: kotlinx.coroutines.channels.Channel<JSONObject>) { while (q.tryReceive().isSuccess) Unit }

    /** Before a replay from event 0: forget what was received (dedupe-by-id lists are kept, they can't double). */
    private fun resetForReplay(a: Msg) {
        a.full.setLength(0); a.ended = false
        a.cards.clear(); a.files.clear(); a.images.clear(); a.suggestions.clear()
    }

    /** The live answer is gone (finished a while ago or the server restarted): show the saved one, but never an older answer. */
    private suspend fun reloadAnswer(tid: String, answer: Msg) {
        val known = messages.mapNotNull { it.id }.toSet()
        runCatching { Api.thread(tid) }.onSuccess { j ->
            val last = j.optJSONArray("messages").objs().lastOrNull()?.takeIf { it.optString("role") == "assistant" }
            if (threadId != tid) return
            if (last == null || last.optString("id") in known) {
                if (answer.content.isBlank()) answer.error = "The connection dropped before Cairn could answer. Tap Retry."
                return
            }
            val m = Msg.from(last).also { it.thoughtMs = answer.thoughtMs }
            val i = messages.indexOf(answer); if (i >= 0) messages[i] = m
        }.onFailure { if (answer.content.isBlank()) answer.error = friendly(it as? Exception ?: Exception(it.message)) }
    }

    private fun handle(ev: JSONObject, a: Msg) {
        when (ev.optString("t")) {
            "start" -> { ev.optString("userMessageId").ifBlank { null }?.let { id -> messages.getOrNull(messages.indexOf(a) - 1)?.takeIf { it.role == "user" }?.id = id } }
            "text" -> { val d = ev.optString("d"); if (d.isNotEmpty()) { if (a.thoughtMs == 0L && a.startedAt > 0 && d.isNotBlank()) a.thoughtMs = System.currentTimeMillis() - a.startedAt; a.full.append(d) } }
            "replace" -> { a.full.setLength(0); a.full.append(ev.optString("text")); a.content = a.full.toString() }
            "memory" -> ev.optJSONObject("memory")?.optString("fact")?.ifBlank { null }?.let { if (it !in a.memories) a.memories += it }
            "tool" -> {
                val id = ev.optString("id"); val s = a.steps.firstOrNull { it.id == id }
                if (s == null) a.steps += Step(id, ev.optString("label").ifBlank { ev.optString("name") }, ev.optString("state", "run"))
                else { s.state = ev.optString("state"); ev.optString("error").ifBlank { null }?.let { s.error = it } }
            }
            "page" -> ev.optJSONObject("page")?.let { p -> if (p.optString("url").isNotBlank()) a.pages += pageView(p) }
            "client" -> BrowserBridge.handle(ev)
            "sources" -> ev.optJSONArray("items").objs().forEach { o -> val s = src(o); if (a.sources.none { it.url == s.url }) a.sources += s }
            "card" -> ev.optJSONObject("card")?.let { a.cards += it }
            "artifact" -> ev.optJSONObject("artifact")?.let { val x = art(it); a.arts.removeAll { o -> o.id == x.id }; a.arts += x; openArt = x }
            "file" -> ev.optJSONObject("file")?.let { a.files += fileRef(it) }
            "files" -> { a.id = ev.optString("messageId").ifBlank { a.id }; a.files.clear(); ev.optJSONArray("files").objs().forEach { a.files += fileRef(it) } }
            "image" -> ev.optJSONObject("image")?.let { a.images += img(it) }
            "suggestions" -> { a.suggestions.clear(); ev.optJSONArray("items")?.let { arr -> for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { a.suggestions += it } } }
            "title" -> title = ev.optString("title").ifBlank { title }
            "error" -> a.error = ev.optString("message").ifBlank { "Something went wrong" }
            "done" -> { ev.optString("messageId").ifBlank { null }?.let { a.id = it }; a.ended = true }
        }
    }

    /** Previous versions of an artifact across this chat (same id). */
    fun versions(id: String): List<Art> = messages.flatMap { it.arts }.filter { it.id == id }.distinctBy { it.version }.sortedBy { it.version }

    /** Uploads the page for the next question. Returns false when it couldn't (the caller then falls back to the link). */
    suspend fun shareContext(url: String, title: String, text: String, selection: String): Boolean {
        // Retry once on a flaky network; never surface a cancellation as an error. If the upload still fails the page
        // is attached as a plain link so the question can go ahead instead of dead-ending on a banner.
        var last: Throwable? = null
        repeat(2) { attempt ->
            try {
                val id = Api.context(url, title, text, selection)
                pendingContext = id to PageRef(url, title.ifBlank { url }); return true
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Throwable) { last = e; if (attempt == 0) kotlinx.coroutines.delay(800) }
        }
        val why = friendly(last as? Exception ?: Exception(last?.message)) ?: "network error"
        banner = "Couldn't attach the page details ($why). The page link was added to your message instead."
        return false
    }
}
