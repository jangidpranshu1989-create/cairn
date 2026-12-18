package app.kairo.ui.app

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.CalendarContract
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.*
import app.kairo.agent.AfterApprove
import app.kairo.agent.CloudException
import app.kairo.core.Answer
import app.kairo.core.HumanError
import app.kairo.core.MdText
import app.kairo.core.ProposedAction
import app.kairo.data.*
import app.kairo.l10n.L
import app.kairo.l10n.Lang
import app.kairo.l10n.S
import app.kairo.system.Kairo
import app.kairo.system.Workers
import app.kairo.ui.components.ToastSpec
import kotlinx.coroutines.*
import java.util.Locale

/** Activities the UI needs started (compose, UPI with a result, calendar, share). Implemented by MainActivity. */
interface Launcher {
    fun start(i: Intent): Boolean
    fun upi(uri: String, onResult: (String?) -> Unit): Boolean
    fun requestMic(onGranted: () -> Unit)
    fun requestPermission(perm: String, onResult: (Boolean) -> Unit)
}

/** UI state + actions, one per activity. Screens read StateFlows from the store and call these. */
class AppState(val k: Kairo, private val scope: CoroutineScope, private val launcher: Launcher) {
    val store get() = k.store
    var tab by mutableStateOf("today")
    var chatId by mutableStateOf<String?>(null)
    var openRun by mutableStateOf<String?>(null)
    var openDoc by mutableStateOf<String?>(null)
    var approvalFor by mutableStateOf<String?>(null)
    var page by mutableStateOf<String?>(null) // You subpages
    var toast by mutableStateOf<ToastSpec?>(null)
    var thinking by mutableStateOf(false)
    /** The live steps of the reply being made right now (real tool calls as they happen), for the chat's activity view. */
    val live = mutableStateListOf<Step>()
    var online by mutableStateOf(true)

    fun toast(t: String, action: String? = null, seconds: Int = 4, onAction: (() -> Unit)? = null) { toast = ToastSpec(t, action, seconds, onAction) }

    init {
        val cm = runCatching { k.ctx.getSystemService(ConnectivityManager::class.java) }.getOrNull()
        online = cm == null || runCatching { cm.activeNetwork?.let { cm.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } == true }.getOrDefault(true)
        if (cm != null) runCatching { cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) { scope.launch(Dispatchers.Main) { online = true; flushQueue() } }
            override fun onLost(n: Network) { scope.launch(Dispatchers.Main) { online = false } }
        }) }
    }

    // ------------------------------------------------------------- chat
    fun newChat(channel: String? = null): String {
        val c = Chat(Store.id(), S.newChat(), channel, emptyList(), Store.now()); store.upsertChat(c); chatId = c.id; return c.id
    }

    fun send(text: String, speakReply: Boolean = false) {
        val t = text.trim(); if (t.isEmpty()) return
        val id = chatId?.takeIf { store.chat(it) != null } ?: newChat()
        val queued = !online
        store.updateChat(id) { c -> c.copy(title = if (c.messages.isEmpty()) t.take(40) else c.title, messages = c.messages + Msg(Store.id(), "user", t, Store.now(), queued = queued), updated = Store.now()) }
        if (queued) return // sent when the network is back
        reply(id, speakReply)
    }

    private fun flushQueue() {
        store.chats.value.filter { c -> c.messages.lastOrNull()?.let { it.role == "user" && it.queued } == true }.forEach { c ->
            store.updateChat(c.id) { it.copy(messages = it.messages.map { m -> if (m.queued) m.copy(queued = false) else m }) }; reply(c.id, false)
        }
    }

    private fun reply(id: String, speak: Boolean) {
        val ask = store.chat(id)?.messages?.lastOrNull { it.role == "user" }?.text.orEmpty()
        // "Daily brief bhejna": Kairo already has everything for it, so it shows today's brief instead of asking anything.
        if (app.kairo.core.Intents.isBrief(ask)) { briefInChat(id, ask); return }
        thinking = true; live.clear()
        scope.launch {
            val c = store.chat(id) ?: return@launch
            val r = runCatching { withContext(Dispatchers.IO) { k.agent.chatTurn(id, c.messages, c.channel) { st -> scope.launch(Dispatchers.Main) { live += st } } } }
            thinking = false
            r.onSuccess { rep ->
                store.updateChat(id) { ch -> ch.copy(messages = ch.messages + Msg(Store.id(), "assistant", rep.text.ifBlank { S.errGeneric() }, Store.now(), rep.sources, rep.runId, remembered = rep.remembered?.id,
                    steps = rep.steps, files = rep.files, docId = rep.docId), updated = Store.now()) }
                live.clear()
                rep.remembered?.let { m -> toast(S.rememberedChip() + ": " + m.text.take(40), S.undo(), 6) { store.forget(m.id) } }
                if (speak) voice.speak(MdText.strip(rep.text))
            }.onFailure { e ->
                val msg = if (e is CloudException && e.quota) S.usageOut() else HumanError.of(e.message ?: e.toString())()
                store.updateChat(id) { ch -> ch.copy(messages = ch.messages + Msg(Store.id(), "error", msg, Store.now()), updated = Store.now()) }
            }
        }
    }

    /** Today's brief, made now from what Kairo knows, shown inline; then one-tap daily times. */
    private fun briefInChat(id: String, ask: String) {
        val lang = k.agent.replyLang(ask)
        thinking = true; live.clear(); live += Step("look", S.dailyBrief.of(lang), Store.now())
        scope.launch {
            val d = runCatching { withContext(Dispatchers.IO) { app.kairo.system.Proactive(k).brief(notify = false) } }
            thinking = false; live.clear()
            d.onSuccess { doc ->
                val s = store.settings.value; val cur = "%02d:%02d".format(s.briefHour, s.briefMinute)
                val times = (listOf(cur) + listOf("07:00", "07:30", "08:00", "09:00")).distinct().sorted().take(4)
                store.updateChat(id) { ch -> ch.copy(messages = ch.messages + Msg(Store.id(), "assistant", S.briefHere.of(lang), Store.now(), docId = doc.id, kind = "brief",
                    offers = times.map { "time:$it" } + "no"), updated = Store.now()) }
            }.onFailure { e -> store.updateChat(id) { ch -> ch.copy(messages = ch.messages + Msg(Store.id(), "error", HumanError.of(e.message ?: e.toString())(), Store.now()), updated = Store.now()) } }
        }
    }

    /** A one-tap reply under a message (daily brief time or "not now"). Real: the time is saved and tomorrow's brief rescheduled. */
    fun offer(chat: String, msgId: String, offer: String) {
        val m = store.chat(chat)?.messages?.firstOrNull { it.id == msgId } ?: return
        val lang = k.agent.replyLang(store.chat(chat)?.messages?.lastOrNull { it.role == "user" }?.text)
        val (userSays, answer) = if (offer.startsWith("time:")) {
            val (h, mi) = offer.removePrefix("time:").split(":").map { it.toInt() }
            store.settings { it.copy(briefHour = h, briefMinute = mi) }; Workers.brief(k.ctx, replace = true)
            offer.removePrefix("time:") to S.briefSetDaily.of(lang).format(offer.removePrefix("time:"))
        } else S.briefNoThanks.of(lang) to S.briefOkNoDaily.of(lang)
        store.updateChat(chat) { c -> c.copy(messages = c.messages.map { if (it.id == m.id) it.copy(offers = emptyList()) else it } +
            Msg(Store.id(), "user", userSays, Store.now()) + Msg(Store.id(), "assistant", answer, Store.now()), updated = Store.now()) }
    }

    /** "Kaunsi rakhun?": keeps one event, opens the other in the calendar app to move or remove it, and marks the clash handled. */
    fun keepClash(docId: String, k2: app.kairo.core.BriefComposer.Clash, keepA: Boolean) {
        val (keep, other, otherId) = if (keepA) Triple(k2.a, k2.b, k2.idB) else Triple(k2.b, k2.a, k2.idA)
        otherId.substringBefore('@').toLongOrNull()?.let { ev ->
            val i = Intent(Intent.ACTION_VIEW, android.content.ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, ev))
            otherId.substringAfter('@', "").toLongOrNull()?.let { i.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, it) }
            if (!launcher.start(i)) toast(S.fileNoApp())
        }
        store.docs.value.firstOrNull { it.id == docId }?.let { d ->
            val md = d.md.lines().joinToString("\n") { l -> if (l.trimStart().startsWith("> [!clash]") && app.kairo.core.BriefComposer.parseClash(l.trimStart().removePrefix("> [!clash]").trim()) == k2) "> [!tip] " + S.clashKept(keep, other) else l }
            store.putDoc(d.copy(md = md, updated = Store.now()))
        }
    }

    /** Opens a file Kairo made or downloaded with an app on the phone (PDF viewer, Docs, …). */
    fun openFile(f: FileRef) {
        val file = java.io.File(f.path); if (!file.isFile) { toast(S.fileNotMade()); return }
        val uri = androidx.core.content.FileProvider.getUriForFile(k.ctx, k.ctx.packageName + ".files", file)
        if (!launcher.start(Intent(Intent.ACTION_VIEW).setDataAndType(uri, f.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))) toast(S.fileNoApp())
    }
    /** Exports a Make document as a real file and opens the share sheet for it. */
    fun exportDoc(d: Doc, fmt: String) {
        val f = runCatching { when (fmt) { "docx" -> app.kairo.system.Exporter.docx(k.ctx, d); "md" -> app.kairo.system.Exporter.md(k.ctx, d); else -> app.kairo.system.Exporter.pdf(k.ctx, d) } }.getOrNull()
        if (f == null || !f.isFile || f.length() == 0L) { toast(S.fileNotMade()); return }
        shareFile(FileRef(f.name, f.absolutePath, f.length(), mimeOf(f.name), d.id)); toast(S.exported(f.name))
    }
    fun shareFile(f: FileRef) {
        val file = java.io.File(f.path); if (!file.isFile) { toast(S.fileNotMade()); return }
        val uri = androidx.core.content.FileProvider.getUriForFile(k.ctx, k.ctx.packageName + ".files", file)
        launcher.start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(f.mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    }

    fun regenerate(id: String) {
        store.updateChat(id) { c -> c.copy(messages = c.messages.dropLastWhile { it.role != "user" }) }; reply(id, false)
    }

    // ------------------------------------------------------------- approvals and handoffs
    fun approve(runId: String, edited: ProposedAction?, always: Boolean) {
        approvalFor = null
        when (val a = k.agent.approve(runId, edited, always)) {
            is AfterApprove.Background -> if (a.undoMs > 0) toast(S.doneUndo(), S.undo(), (a.undoMs / 1000).toInt()) {
                Workers.cancelRun(k.ctx, runId); k.agent.undo(runId); toast(S.undone())
            }
            is AfterApprove.Email -> launcher.start(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).putExtra(Intent.EXTRA_EMAIL, a.to.toTypedArray()).putExtra(Intent.EXTRA_SUBJECT, a.subject).putExtra(Intent.EXTRA_TEXT, a.body))
            is AfterApprove.Sms -> launcher.start(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + a.to)).putExtra("sms_body", a.body))
            is AfterApprove.Calendar -> launcher.start(Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.Events.TITLE, a.title)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, a.startMs).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, a.startMs + a.minutes * 60_000L))
            is AfterApprove.UpiPay -> if (!launcher.upi(a.uri) { resp -> k.agent.upiResult(runId, a.ref, resp); val st = app.kairo.core.Upi.parse(resp, a.ref).status
                    toast(when (st) { app.kairo.core.Upi.Status.Success -> S.upiSuccess(a.ref); app.kairo.core.Upi.Status.Failure, app.kairo.core.Upi.Status.Cancelled -> S.upiFailed(); else -> S.upiUnknown() }) }) {
                k.agent.upiResult(runId, a.ref, null); toast(S.noUpiApp()) }
            is AfterApprove.Refused -> toast(S.blocked())
        }
    }
    fun reject(runId: String) { approvalFor = null; k.agent.reject(runId) }
    fun answer(runId: String, a: Answer) { scope.launch(Dispatchers.IO) { k.agent.answer(runId, a) } }
    fun saveLogin(runId: String, site: String, user: String, pass: String) {
        val h = k.vault.putLogin(site, user, pass); answer(runId, Answer.Handle(h))
    }
    fun otp(runId: String, code: String) { val h = k.vault.putOtp(code); answer(runId, Answer.Handle(h)) }
    fun takeOver(r: Run) { k.agent.pause(r.id); k.bridge.open(r.lastUrl ?: "https://www.google.com"); toast(S.takeOver() + " · " + S.resume(), S.resume(), 10) { k.agent.tookOver(r.id) } }
    fun stalled(r: Run) = r.active && Store.now() - r.updatedAt > 3 * 60_000 && !Workers.isQueued(k.ctx, r.id)

    // ------------------------------------------------------------- voice
    val voice = Voice()

    /**
     * Live voice with Kairo's own mic (no Google dialog): you speak, a waveform shows you are heard, Kairo stops by itself
     * when you pause, the audio is transcribed on Kairo Cloud, and the text is sent. In live mode Kairo answers out loud
     * and listens again. Tapping while Kairo talks stops it.
     */
    inner class Voice {
        var listening by mutableStateOf(false); var partial by mutableStateOf(""); var speaking by mutableStateOf(false); var live by mutableStateOf(false)
        var transcribing by mutableStateOf(false)
        private val mic = app.kairo.system.Mic(k.ctx)
        val level get() = mic.level
        private var tts: TextToSpeech? = null
        private fun locale() = when (L.lang) { Lang.English -> Locale("en", "IN"); else -> Locale("hi", "IN") }
        /** Whisper language hint: Hindi and English are fixed; Hinglish is left to auto-detect. */
        private fun sttLang() = when (L.lang) { Lang.English -> "en"; Lang.Hindi -> "hi"; Lang.Hinglish -> null }

        fun start(liveMode: Boolean) = launcher.requestMic {
            live = liveMode; stopSpeaking(); partial = ""
            if (!mic.start(scope, onAutoStop = { finish() })) { live = false; toast(S.micBusy()); return@requestMic }
            listening = true
        }

        /** Stops recording and sends what was said. */
        fun finish() {
            if (!listening) return
            listening = false
            val f = mic.stop() ?: run { if (live) live = false; return }
            transcribing = true
            scope.launch {
                val r = runCatching { k.cloud.stt(f, sttLang()) }
                transcribing = false; runCatching { f.delete() }
                r.onSuccess { text -> if (text.isNotBlank()) send(text, speakReply = live) else { live = false; toast(S.micNoSpeech()) } }
                 .onFailure { e -> live = false; toast(if (e is CloudException && e.quota) S.usageOut() else S.micFailed()) }
            }
        }
        fun stop() { live = false; listening = false; mic.stopQuietly(); stopSpeaking() }

        fun speak(text: String) {
            val t = tts ?: TextToSpeech(k.ctx) { }.also { tts = it }
            t.language = locale()
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) { speaking = true }
                override fun onDone(id: String?) { speaking = false; if (live) scope.launch(Dispatchers.Main) { start(true) } }
                @Deprecated("") override fun onError(id: String?) { speaking = false }
            })
            t.speak(text.take(3800), TextToSpeech.QUEUE_FLUSH, null, "k" + System.nanoTime())
        }
        fun stopSpeaking() { if (speaking) { runCatching { tts?.stop() }; speaking = false } }
        fun release() { runCatching { mic.stopQuietly(); tts?.shutdown() } }
    }

    // ------------------------------------------------------------- settings helpers
    fun setLang(l: Lang) { L.lang = l; store.settings { it.copy(lang = l.name) } }
    fun share(text: String) = launcher.start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    fun launch(i: Intent) = launcher.start(i)
    fun requestPermission(perm: String, then: (Boolean) -> Unit) = launcher.requestPermission(perm, then)
    /** Privacy → Delete everything: data, Keystore logins and pending background work. */
    fun wipeAll() {
        androidx.work.WorkManager.getInstance(k.ctx).cancelAllWork()
        store.wipe(); k.vault.wipe(); chatId = null; openRun = null; openDoc = null; page = null; tab = "today"
        Workers.ensure(k.ctx); toast(S.deleted())
    }
    val ctx: Context get() = k.ctx
}
