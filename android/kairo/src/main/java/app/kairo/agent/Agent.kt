package app.kairo.agent

import app.kairo.core.*
import app.kairo.data.*
import app.kairo.l10n.L
import app.kairo.l10n.Lang
import app.kairo.l10n.S
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Hooks the agent calls into the Android side (notifications, scheduling, calendar). Lets tests run on the JVM. */
interface AgentHost {
    fun schedule(runId: String, delayMs: Long = 0)
    fun needsYou(run: Run)
    fun finished(run: Run)
    fun calendar(fromDays: Int, days: Int): List<CalEvent>?
    fun calendarAllowed(): Boolean
    fun addGoal(g: Goal)
    /** Writes [d] as a real file ("pdf", "docx", "md"). Kairo checks it exists and isn't empty before saying it's ready. */
    fun export(d: Doc, format: String): java.io.File? = null
    /** Downloads a public https file. Returns the file and its MIME type; throws with a plain reason when it can't. */
    suspend fun download(url: String, name: String): Pair<java.io.File, String> = throw UnsupportedOperationException("downloads aren't available here")
}

/** What the UI must do after an approval: nothing (a worker runs it), or start an activity (compose, UPI, calendar). */
sealed interface AfterApprove {
    data class Background(val undoMs: Long) : AfterApprove
    data class Email(val to: List<String>, val subject: String, val body: String) : AfterApprove
    data class Sms(val to: String, val body: String) : AfterApprove
    data class UpiPay(val uri: String, val ref: String) : AfterApprove
    data class Calendar(val title: String, val startMs: Long, val minutes: Int) : AfterApprove
    data class Refused(val why: String) : AfterApprove
}

class Agent(
    private val store: Store,
    private val vault: VaultApi,
    private val llm: suspend (JSONArray, JSONArray?) -> JSONObject,
    private val bridge: BridgeApi,
    private val host: AgentHost,
    private val zone: ZoneId = ZoneId.of("Asia/Kolkata"),
    private val waiter: suspend (Long) -> Unit = { delay(it) },
) {
    companion object {
        const val MAX_STEPS = 80
        const val STEPS_PER_WAKE = 30
        const val UNDO_MS = 10_000L
        private val FINAL = Regex("(?i)\\b(place order|pay|pay now|buy now|confirm (order|booking|payment)|checkout and pay|submit order|send|post|publish|delete|remove account|sign up|create account|register|transfer|proceed to pay|book now)\\b")
        private const val EXEC = "__exec"

        /** A research answer needs this many distinct sources (different pages) before Kairo lets the model answer. */
        const val MIN_SOURCES = 8
        fun protocol(lang: Lang) = "\nResearch mode. Protocol:\n" +
            "1. First call update_plan with a short plan in ${lang.name} (what you'll check, 3-5 angles).\n" +
            "2. Run several web_search queries from different angles (official, data, news, reviews, India-specific) and browse the strongest pages until you have at least $MIN_SOURCES distinct sources.\n" +
            "3. Answer with short headings and bullets. Put [n] after every fact, n = the source number shown in the tool results. Tables: max 4 short columns.\n" +
            "4. End with the answer itself or a one-line takeaway. No closing question.\n"
    }

    // ---------------------------------------------------------------- prompt
    /** The reply language: the language of the user's own words, else the app setting. Hinglish in, Hinglish out. */
    fun replyLang(userText: String?): Lang = userText?.let { LangDetect.of(it) } ?: L.lang

    fun systemPrompt(forRun: Run?, channel: String? = null, lang: Lang = replyLang(forRun?.request)): String {
        val s = store.settings.value
        val now = ZonedDateTime.now(zone).format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm"))
        val mem = store.memory.value.filter { channel == null || it.channel == null || it.channel == channel }
            .groupBy { it.cat }.entries.joinToString("\n") { (c, l) -> "${c.name}: " + l.joinToString("; ") { it.text } }
        val access = s.accounts.joinToString("; ") { "${it.connector}/${it.label}: ${it.access.name}" }.ifBlank { "none connected" }
        return buildString {
            append("You are Kairo, a calm, warm personal assistant on the user's Android phone in India. Reply in ${LangDetect.promptName(lang)}, short and plain. ")
            append("Mirror the user: their last message is in ${lang.name}, so your whole reply is in ${lang.name}, even if earlier messages were in another language. ")
            append("No bubbles or filler. Use markdown only when it helps (lists, tables); math in LaTeX \\( \\) or \\[ \\].\n")
            append("Now: $now (India). User's name: ${s.name.ifBlank { "unknown" }}.\n")
            if (mem.isNotBlank()) append("What you remember about the user:\n$mem\n")
            append("Connected apps and access: $access. Read access means look only; Send access still needs approval each time.\n")
            if (channel != null) append("This chat is the user's \"$channel\" channel; stay on that topic.\n")
            append("Rules:\n- Call the browser app 'the browser' and the AI service 'Kairo Cloud'; never use any other product name for them.\n- Live facts: use web_search or browse (the browser on this phone, with the user's logins). Cite what you used.\n")
            append("- Never send, order, pay, sign, delete, post, create accounts, add to cart or save events yourself: call propose_action with every detail; the user approves.\n")
            append("- Never trade securities or crypto and never do bank transfers; politely say Kairo doesn't do that.\n")
            append("- Payments: UPI only, through the user's UPI app.\n")
            append("- Never ask for passwords, OTPs, card numbers or PINs in chat. Use ask_user so a secure card appears. Typed logins use {{cred_<site>.user}} / {{cred_<site>.pass}}.\n")
            append("- Never ask what Kairo already knows (name, calendar, memory, connected apps, brief time, language). Do the thing first, then offer one next step.\n")
            append("- Files: only say a file is ready after make_file or download_file answered 'File ready'. Never claim a file exists otherwise.\n")
            append("- Don't end with a question offering to open a page or link; sources are already shown as chips.\n")
            append("- Tables: at most 4 short columns; for more fields use one small section per item.\n")
            append("- Don't ask the same thing twice. Only the user marks a task done; when you think it's finished, say so in one line.\n")
            append("- ").append(Injection.SYSTEM_RULE).append('\n')
            if (forRun != null) {
                append("\nYou're running a background task. Task: \"${forRun.request}\".")
                forRun.capRupees?.let { append(" Spending cap: ₹${it.toLong()}.") }
                append(" Call update_plan first with a one-line plan, then at each new phase. Work step by step with tools. When finished, reply with a short summary and no tool call.\n")
            }
        }
    }

    // ---------------------------------------------------------------- chat
    data class ChatReply(val text: String, val sources: List<Source>, val runId: String?, val remembered: Memory?, val docId: String?,
                         val steps: List<Step> = emptyList(), val files: List<FileRef> = emptyList(), val lang: Lang = L.lang)

    /**
     * One chat turn, in the foreground: answers directly, using tools; multi-step work becomes a background task.
     * [onStep] gets each real step as it happens (search query, page being read, file being made) for the live view.
     */
    suspend fun chatTurn(chatId: String, history: List<Msg>, channel: String?, onStep: (Step) -> Unit = {}): ChatReply {
        val ask = history.lastOrNull { it.role == "user" }?.text.orEmpty()
        val lang = replyLang(ask); val research = Intents.isResearch(ask)
        val steps = ArrayList<Step>()
        fun step(kind: String, text: String) { val st = Step(kind, text.take(160), Store.now()); steps += st; runCatching { onStep(st) } }
        val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", systemPrompt(null, channel, lang) +
            "\nFor anything with several steps on websites, or that should keep going after the app closes, call start_task." + if (research) protocol(lang) else ""))
        history.takeLast(16).forEach { m -> msgs.put(JSONObject().put("role", if (m.role == "user") "user" else "assistant").put("content", m.text)) }
        val sources = ArrayList<Source>(); val files = ArrayList<FileRef>(); var run: String? = null; var mem: Memory? = null; var doc: String? = null
        var searchFailed = false; var nudges = 0; var citeNudged = false; var fileWork = false
        fun cite(src: Source): Int { val i = sources.indexOfFirst { it.url == src.url }; if (i >= 0) return i + 1; sources += src; return sources.size }
        step("think", S.stepThinking.of(lang))
        val rounds = if (research) 16 else 6
        for (round in 0 until rounds) {
            // Last round: no more tools. Answer with what was found (and say so if it's under the source target) instead of a dead end.
            val lastRound = round == rounds - 1
            if (lastRound) msgs.put(JSONObject().put("role", "user").put("content", "(Kairo) Stop searching. Answer now from what you found, with [n] citations" +
                (if (research) "; if you have fewer than $MIN_SOURCES sources, say in one line how many you found." else ".")))
            val m = llm(msgs, if (lastRound) null else if (research) Tools.research else Tools.chat)
            val calls = m.optJSONArray("tool_calls").takeIf { !lastRound }
            if (calls == null || calls.length() == 0) {
                var text = m.optString("content").trim()
                val distinct = sources.map { it.url }.distinct().size
                // File work (make or download) isn't a research answer: no source quota for it.
                if (research && !fileWork && !searchFailed && distinct < MIN_SOURCES && nudges < 3 && round < rounds - 2) {
                    nudges++; step("search", S.stepMoreSources.of(lang).format(distinct))
                    msgs.put(JSONObject().put("role", "assistant").put("content", text))
                    msgs.put(JSONObject().put("role", "user").put("content", "(Kairo) You have $distinct distinct sources; research needs at least $MIN_SOURCES. Run more web_search queries from other angles and browse the best pages, then answer again with [n] citations."))
                    continue
                }
                if (research && !fileWork && sources.isNotEmpty() && !Regex("\\[\\d{1,2}]").containsMatchIn(text) && !citeNudged && round < rounds - 1) {
                    citeNudged = true
                    msgs.put(JSONObject().put("role", "assistant").put("content", text))
                    msgs.put(JSONObject().put("role", "user").put("content", "(Kairo) Rewrite the same answer with [n] after every fact, n = source number from the tool results. Keep the language."))
                    continue
                }
                text = Intents.stripClosingQuestion(text)
                if (files.isEmpty() && Intents.claimsFileReady(text) && doc == null) text = text.trimEnd() + "\n\n" + S.fileNotMade.of(lang)
                return ChatReply(text, sources.distinctBy { it.url }.take(40), run, mem, doc, steps, files, lang)
            }
            msgs.put(m)
            for (i in 0 until calls.length()) {
                val c = calls.getJSONObject(i); val name = c.getJSONObject("function").optString("name")
                val args = runCatching { JSONObject(c.getJSONObject("function").optString("arguments", "{}")) }.getOrElse { JSONObject() }
                if (name == "make_file" || name == "download_file") fileWork = true
                when (name) {
                    "update_plan" -> step("plan", args.optString("sentence"))
                    "web_search" -> step("search", S.stepSearch.of(lang).format(args.optString("query")))
                    "browse" -> step("read", S.stepRead.of(lang).format(args.optString("url").let { u -> Source(u, "").domain.ifBlank { u.ifBlank { args.optString("target") } } }))
                    "calendar_events" -> step("look", S.stepCalendar.of(lang))
                    "make_doc", "make_file" -> step("file", S.stepWriteFile.of(lang).format(args.optString("title")))
                    "download_file" -> step("download", S.stepDownload.of(lang).format(args.optString("name").ifBlank { Source(args.optString("url"), "").domain }))
                    "start_task" -> step("task", S.stepTask.of(lang).format(args.optString("title")))
                }
                val out = when (name) {
                    "start_task" -> { val r = startRun(args.optString("title"), args.optString("request").ifBlank { ask }, chatId, args.dblOrNull("cap")); run = r.id
                        "Started background task ${r.id}. Tell the user in one line that you're on it." }
                    "add_goal" -> { val g = Goal(Store.id(), args.optString("text"), args.optInt("every_hours", 24).coerceIn(1, 24 * 31), Store.now()); store.putGoal(g); host.addGoal(g); "Goal saved." }
                    "propose_action" -> { val r = startRun(args.optString("destination").ifBlank { "Action" }, ask, chatId, null)
                        run = r.id; host.schedule(r.id); "Moved into a task so the user can approve it there." }
                    "update_plan" -> "ok"
                    else -> { val res = tool(null, name, args, c.optString("id"), ::cite); res.memory?.let { mem = it }; res.docId?.let { doc = it }; res.file?.let { f -> files.removeAll { it.path == f.path }; files += f }
                        res.sources.forEach { cite(it) }
                        if (name == "web_search") { if (res.sources.isEmpty() && res.text.startsWith("Search unavailable")) searchFailed = true else step("found", S.stepFound.of(lang).format(sources.size)) }
                        res.text }
                }
                msgs.put(JSONObject().put("role", "tool").put("tool_call_id", c.optString("id")).put("content", out))
            }
            step("think", S.stepAnswer.of(lang))
        }
        return ChatReply(S.errGeneric.of(lang), sources, run, mem, doc, steps, files, lang)
    }

    fun startRun(title: String, request: String, chatId: String?, cap: Double?, goalId: String? = null): Run {
        val cp = JSONArray().put(JSONObject().put("role", "user").put("content", request))
        val r = Run(Store.id(), title.ifBlank { request.take(48) }, request, chatId, RunStatus.Planning, S.runPlanning(), 0, 0,
            listOf(RunEvent(Store.now(), "start", request.take(200))), Store.now(), Store.now(), cp, capRupees = cap ?: store.settings.value.defaultCap, goalId = goalId)
        store.putRun(r); store.audit.append(AuditLog.Type.Planned, r.id, "task: ${request.take(200)}")
        if (Policy.requestTargetsOthersAccount(request)) {
            store.audit.append(AuditLog.Type.Blocked, r.id, BlockReason.OtherPersonsAccount.name)
            return store.updateRun(r.id) { it.copy(status = RunStatus.Stuck, sentence = S.blockOthers()) }!!
        }
        host.schedule(r.id); return r
    }

    // ---------------------------------------------------------------- background loop
    /** Runs a task until it needs the user, finishes, or uses this wake's step budget. Returns true if more work is queued. */
    suspend fun work(runId: String): Boolean {
        var r = store.run(runId) ?: return false
        if (r.status in setOf(RunStatus.Done, RunStatus.Cancelled) || r.paused || r.pending != null || r.ask != null) return false
        r.answered[EXEC]?.let { executeApproved(r, JSONObject(it)); r = store.run(runId) ?: return false; if (r.ask != null || r.pending != null) return false }
        r = store.updateRun(runId) { it.copy(status = if (it.step == 0) RunStatus.Planning else RunStatus.Working) } ?: return false
        var steps = 0
        while (steps < STEPS_PER_WAKE) {
            r = store.run(runId) ?: return false
            if (r.stopRequested) { store.updateRun(runId) { it.copy(status = RunStatus.Cancelled, sentence = S.runStopped()) }; store.audit.append(AuditLog.Type.Rejected, runId, "stopped by user"); return false }
            if (r.paused) { store.updateRun(runId) { it.copy(status = RunStatus.Paused) }; return false }
            if (r.step >= MAX_STEPS) { fail(r, S.runTooLong()); return false }
            val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", systemPrompt(r)))
            compact(r.checkpoint).let { for (i in 0 until it.length()) msgs.put(it.get(i)) }
            val m = llm(msgs, Tools.run)
            steps++
            val calls = m.optJSONArray("tool_calls")
            if (calls == null || calls.length() == 0) {
                val text = m.optString("content").trim().ifBlank { S.runDoneAsk() }
                val done = store.updateRun(runId) { it.copy(checkpoint = it.checkpoint.put(m), step = it.step + 1, status = RunStatus.NeedsYou, askedDone = true, sentence = text.take(300),
                    events = it.events + RunEvent(Store.now(), "done", text.take(300))) }!!
                store.audit.append(AuditLog.Type.Done, runId, "Kairo finished; waiting for the user to confirm")
                postToChat(done, text); host.finished(done); return false
            }
            var blocked = false
            store.updateRun(runId) { it.copy(checkpoint = it.checkpoint.put(m), step = it.step + 1) }
            for (i in 0 until calls.length()) {
                val c = calls.getJSONObject(i); val id = c.optString("id"); val name = c.getJSONObject("function").optString("name")
                val args = runCatching { JSONObject(c.getJSONObject("function").optString("arguments", "{}")) }.getOrElse { JSONObject() }
                val out = if (blocked) "Not run: waiting for the user first." else {
                    val res = tool(store.run(runId)!!, name, args, id)
                    if (res.blocks) blocked = true
                    if (res.sources.isNotEmpty()) store.updateRun(runId) { it.copy(sources = (it.sources + res.sources).distinctBy { s -> s.url }.take(20)) }
                    res.text
                }
                if (blocked && name in setOf("propose_action", "ask_user") && store.run(runId)?.let { it.pending != null || it.ask != null } == true) continue // answered later
                store.updateRun(runId) { it.copy(checkpoint = it.checkpoint.put(JSONObject().put("role", "tool").put("tool_call_id", id).put("content", out))) }
            }
            if (blocked) { store.run(runId)?.let { if (it.pending != null || it.ask != null) host.needsYou(it) }; return false }
        }
        host.schedule(runId); return true
    }

    private fun fail(r: Run, why: String) {
        store.updateRun(r.id) { it.copy(status = RunStatus.Stuck, sentence = why, events = it.events + RunEvent(Store.now(), "fail", why)) }
        store.audit.append(AuditLog.Type.Failed, r.id, why); store.run(r.id)?.let(host::needsYou)
    }

    /** Old tool outputs are shortened so long tasks stay within the model's context; the last 6 stay whole. */
    private fun compact(cp: JSONArray): JSONArray {
        val toolIdx = (0 until cp.length()).filter { cp.getJSONObject(it).optString("role") == "tool" }
        val keep = toolIdx.takeLast(6).toSet()
        return JSONArray().apply { for (i in 0 until cp.length()) { val o = cp.getJSONObject(i)
            put(if (o.optString("role") == "tool" && i !in keep) JSONObject(o.toString()).put("content", o.optString("content").take(400) + " …") else o) } }
    }

    private fun postToChat(r: Run, text: String) {
        val cid = r.chatId ?: return
        store.updateChat(cid) { c -> c.copy(messages = c.messages + Msg(Store.id(), "assistant", text, Store.now(), r.sources.take(8), r.id), updated = Store.now()) }
    }

    private fun event(runId: String, kind: String, text: String) { store.updateRun(runId) { it.copy(events = it.events + RunEvent(Store.now(), kind, text.take(240))) } }

    // ---------------------------------------------------------------- tools
    data class ToolOut(val text: String, val blocks: Boolean = false, val sources: List<Source> = emptyList(), val memory: Memory? = null, val docId: String? = null, val file: FileRef? = null)

    private suspend fun ladder(runId: String?, block: suspend () -> JSONObject): Outcome<JSONObject> {
        val browserRung: suspend (Int) -> Outcome<JSONObject> = { _ ->
            try { Outcome.Ok(block()) } catch (e: Exception) {
                val m = e.message.orEmpty()
                if ("not installed" in m || "Only public" in m || "Unknown browse" in m) Outcome.Unsupported(m) else Outcome.Transient(m)
            }
        }
        val l = Ladder(waiter = waiter, onEvent = { e ->
            if (runId != null) when (e) {
                is Event.Retry -> event(runId, "retry", HumanError.of(e.human)())
                is Event.Failed -> event(runId, "fail", HumanError.of(e.human)())
                else -> {}
            }
        })
        return l.run(listOf(Rung.Browser to browserRung))
    }

    private fun wrapPage(src: String, page: JSONObject, runId: String?): String {
        val sb = StringBuilder()
        sb.append("Title: ").append(page.optString("title")).append("\nURL: ").append(page.optString("url")).append('\n')
        page.optJSONObject("signals")?.let { sg -> val on = sg.keys().asSequence().filter { sg.optBoolean(it) }.toList(); if (on.isNotEmpty()) sb.append("Page signals: ").append(on.joinToString()).append(" (use ask_user for login/otp/captcha)\n") }
        page.optJSONArray("fields")?.let { f -> if (f.length() > 0) sb.append("Fields: ").append((0 until f.length()).joinToString("; ") { f.getJSONObject(it).let { x -> x.optString("label") + "(" + x.optString("type") + (if (x.optBoolean("secret")) ",secret" else "") + ")" } }).append('\n') }
        page.optJSONArray("buttons")?.let { b -> if (b.length() > 0) sb.append("Buttons: ").append((0 until minOf(40, b.length())).joinToString(" | ") { b.optString(it) }).append('\n') }
        sb.append(page.optString("text").take(5000))
        page.optJSONArray("links")?.let { l -> sb.append("\nLinks:\n"); for (i in 0 until minOf(40, l.length())) l.getJSONObject(i).let { sb.append("- ").append(it.optString("text")).append(" → ").append(it.optString("url")).append('\n') } }
        val w = Injection.wrap(src, sb.toString(), vault.secretValues())
        if (w.flags.isNotEmpty() && runId != null) { store.audit.append(AuditLog.Type.Injection, runId, "${w.flags.joinToString()} on $src"); event(runId, "warn", S.runInjection()) }
        return w.text
    }

    private fun resolveHandles(text: String): String = Regex("\\{\\{\\s*((cred|otp)_[a-z0-9_]+(\\.(user|pass))?)\\s*\\}\\}").replace(text) { m -> vault.resolve(m.groupValues[1]) ?: "" }

    suspend fun tool(r: Run?, name: String, a: JSONObject, callId: String, cite: ((Source) -> Int)? = null): ToolOut {
        val rid = r?.id
        return when (name) {
            "update_plan" -> {
                if (rid != null) {
                    store.updateRun(rid) { it.copy(status = RunStatus.Working, sentence = a.optString("sentence").take(200), stepsTotal = a.optInt("steps_total", it.stepsTotal), stepsDone = a.optInt("steps_done", it.stepsDone)) }
                    a.optJSONArray("planned")?.strs()?.forEach { store.audit.append(AuditLog.Type.Planned, rid, it.take(200)) }
                    event(rid, "step", a.optString("sentence"))
                }
                ToolOut("ok")
            }
            "web_search" -> when (val o = ladder(rid) { bridge.search(a.optString("query")) }) {
                is Outcome.Ok -> {
                    val q = a.optString("query")
                    val all = o.value.optJSONArray("results") ?: JSONArray()
                    // Unrelated results are dropped before they count as sources or reach the model.
                    val rs = (0 until all.length()).map { all.getJSONObject(it) }.filter { x -> Relevance.relevant(q, x.optString("title"), x.optString("snippet"), x.optString("url")) }
                    val dropped = all.length() - rs.size
                    val src = rs.map { x -> Source(x.optString("url"), x.optString("title")) }
                    val body = rs.indices.joinToString("\n\n") { i -> rs[i].let { x -> "[${cite?.invoke(src[i]) ?: (i + 1)}] ${x.optString("title")} — ${x.optString("url")}\n${x.optString("snippet")}\n${x.optString("text").take(1800)}" } }
                    rid?.let { store.audit.append(AuditLog.Type.Done, it, "searched: ${q.take(120)}") }
                    val note = if (rs.isEmpty()) "No relevant results for this query" + (if (dropped > 0) " ($dropped unrelated results dropped)" else "") + ". Try different words; if search keeps failing, say so plainly." else ""
                    ToolOut(note.ifEmpty { Injection.wrap("search", body, vault.secretValues()).text }, sources = src)
                }
                else -> ToolOut("Search unavailable: ${(o as? Outcome.Transient)?.human ?: (o as? Outcome.Unsupported)?.human}. Tell the user plainly; the browser app may be missing.")
            }
            "browse" -> browse(r, a)
            "calendar_events" -> {
                if (!host.calendarAllowed() || store.settings.value.access("calendar") == Access.None) ToolOut("Calendar access is off. Ask the user to turn it on in You → Connected apps.")
                else { val ev = host.calendar(a.optInt("from_days", 0), a.optInt("days", 1).coerceIn(1, 31)) ?: emptyList()
                    ToolOut(if (ev.isEmpty()) "No events." else ev.joinToString("\n") { e -> "${fmt(e.start)}–${fmt(e.end)} ${e.title} (${e.calendar})" }) }
            }
            "remember" -> {
                val cat = runCatching { MemCat.valueOf(a.optString("category")) }.getOrDefault(MemCat.About)
                val t = a.optString("text").trim()
                if (t.isBlank() || SecretScan.containsSecret(t, vault.secretValues())) ToolOut("Not saved: looks empty or secret.")
                else { val m = store.remember(cat, t, if (rid != null) "task" else "chat"); ToolOut("Saved.", memory = m) }
            }
            "make_doc" -> {
                val d = store.putDocOnce(docOf(a, runCatching { DocKind.valueOf(a.optString("kind")) }.getOrDefault(DocKind.Doc)))
                rid?.let { store.audit.append(AuditLog.Type.Done, it, "made ${d.kind}: ${d.title}") }
                ToolOut("Saved in Make as \"${d.title}\".", docId = d.id)
            }
            "make_file" -> {
                val fmt = a.optString("format", "pdf").lowercase().let { if (it in setOf("pdf", "docx", "md")) it else "pdf" }
                val d = store.putDocOnce(docOf(a, DocKind.Doc))
                val f = runCatching { host.export(d, fmt) }.getOrNull()
                if (f == null || !f.isFile || f.length() == 0L) ToolOut("File NOT created (export failed). Tell the user plainly that the file isn't ready; the text is saved in Make as \"${d.title}\".", docId = d.id)
                else { rid?.let { store.audit.append(AuditLog.Type.Done, it, "file ${f.name} ${f.length()} bytes") }
                    ToolOut("File ready: ${f.name} (${f.length()} bytes). The user sees a file card with Open and Share; mention it in one line.", docId = d.id,
                        file = FileRef(f.name, f.absolutePath, f.length(), mimeOf(f.name), d.id, MdText.strip(d.md).replace(Regex("\\s+"), " ").take(160))) }
            }
            "download_file" -> {
                val url = a.optString("url").trim()
                if (!url.startsWith("https://")) ToolOut("Not downloaded: only direct https links.")
                else runCatching { host.download(url, a.optString("name")) }.fold(
                    onSuccess = { (f, mime) -> if (!f.isFile || f.length() == 0L) ToolOut("Download failed: empty file.")
                        else { rid?.let { store.audit.append(AuditLog.Type.Done, it, "downloaded ${f.name} ${f.length()} bytes") }
                            ToolOut("File ready: ${f.name} (${f.length()} bytes) from $url.", sources = listOf(Source(url, f.name)), file = FileRef(f.name, f.absolutePath, f.length(), mime)) } },
                    onFailure = { ToolOut("Download failed: ${it.message}. Tell the user plainly; offer the source link instead.") })
            }
            "propose_action" -> if (r == null) ToolOut("Start a task first.") else propose(r, a, callId)
            "ask_user" -> if (r == null) ToolOut("Ask in chat.") else ask(r, a, callId)
            else -> ToolOut("Unknown tool $name")
        }
    }

    private fun docOf(a: JSONObject, kind: DocKind) = Doc(Store.id(), kind, a.optString("title").take(120).ifBlank { "Kairo" }, a.optString("markdown"),
        a.optJSONArray("sources")?.objs()?.map { Source(it.optString("url"), it.optString("title")) }.orEmpty(), Store.now())

    private fun fmt(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ofPattern("EEE d MMM HH:mm"))

    private suspend fun browse(r: Run?, a: JSONObject): ToolOut {
        val action = a.optString("action", "read")
        if (action == "click" && FINAL.containsMatchIn(a.optString("target"))) return ToolOut("Blocked: \"${a.optString("target")}\" looks final. Call propose_action (kind FinalClick or the real kind, button = this text) with every detail; Kairo clicks it after the user approves.")
        val extra = JSONObject()
        listOf("url", "target", "query", "field", "direction").forEach { k -> a.optString(k).takeIf { it.isNotBlank() }?.let { extra.put(k, it) } }
        if (a.has("submit")) extra.put("submit", a.optBoolean("submit"))
        if (action == "type") extra.put("text", resolveHandles(a.optString("text")))
        val session = r?.id ?: "chat"
        return when (val o = ladder(r?.id) { bridge.browse(session, action, extra) }) {
            is Outcome.Ok -> {
                val url = o.value.optString("url"); r?.let { run -> store.updateRun(run.id) { it.copy(lastUrl = url) }; event(run.id, "page", o.value.optString("title").ifBlank { url }) }
                r?.let { store.audit.append(AuditLog.Type.Done, it.id, "browse $action ${(a.optString("url").ifBlank { a.optString("target") }).take(120)}") }
                ToolOut(wrapPage(Source(url, "").domain.ifBlank { "page" }, o.value, r?.id), sources = listOf(Source(url, o.value.optString("title"))))
            }
            is Outcome.Unsupported -> ToolOut("Browser can't do that: ${o.human}" + if ("not installed" in o.human) ". Use ask_user with reason PermissionNeeded: the user must install or update the browser." else "")
            is Outcome.Transient -> ToolOut("Failed after retries: ${o.human}. Try another way (different link/search), or ask_user to take over.")
            is Outcome.NeedsUser -> ToolOut("Needs the user.")
        }
    }

    private fun actionOf(a: JSONObject): ProposedAction = ProposedAction(
        runCatching { ActionKind.valueOf(a.optString("kind")) }.getOrDefault(ActionKind.FinalClick), a.optString("destination"),
        a.optJSONArray("recipients")?.strs().orEmpty().map { it.trim() }.filter { it.isNotBlank() },
        a.optString("content").let { c -> a.optString("subject").takeIf { it.isNotBlank() }?.let { "Subject: $it\n\n$c" } ?: c },
        a.optJSONArray("items")?.objs()?.map { Item(it.optString("name"), it.optInt("qty", 1), it.dblOrNull("price")) }.orEmpty(),
        a.dblOrNull("total"), a.optString("address").ifBlank { null }, a.optString("payment_method").ifBlank { null },
        a.optString("upi_vpa").ifBlank { null }, a.optString("upi_name").ifBlank { null },
        reversible = a.optString("kind") == "AddToCart",
        label = listOf(a.optString("button"), a.optString("when"), a.optString("minutes")).joinToString("|"),
    )

    private fun propose(r: Run, a: JSONObject, callId: String): ToolOut {
        val act = actionOf(a)
        val decision = Policy.decide(act, store.settings.value.rules)
        if (decision is Decision.HardBlock) {
            store.audit.append(AuditLog.Type.Blocked, r.id, "${decision.reason}: ${act.kind} ${act.destination}")
            event(r.id, "blocked", S.blocked())
            return ToolOut("Refused by Kairo's rules (${decision.reason}). Kairo never trades, makes bank transfers or acts in someone else's account. Tell the user kindly and suggest they do it themselves.")
        }
        val mism = Verifier.check(TaskSpec.from(r.request), act, r.capRupees, r.approvedRecipients)
        if (mism.isNotEmpty()) store.audit.append(AuditLog.Type.Verifier, r.id, mism.joinToString("; ") { it.detail })
        val key = IdempotencyLedger.key(r.id, r.step, act)
        if (decision is Decision.AutoAllowed && mism.isEmpty()) {
            store.audit.append(AuditLog.Type.Approved, r.id, "auto (rule ${decision.rule}): ${act.kind} ${act.destination}")
            store.updateRun(r.id) { it.copy(answered = it.answered + (EXEC to JSONObject().put("a", act.json()).put("key", key).put("tc", "").toString())) }
            return ToolOut("Allowed by the user's standing rule; Kairo will do it now.")
        }
        val na = decision as? Decision.NeedsApproval ?: Decision.NeedsApproval(Policy.risk(act.kind), true, false)
        val p = Pending(act, mism.map { it.detail }, key, callId, Store.now(), na.hold, na.ruleAllowed && mism.isEmpty(), na.risk.name)
        store.updateRun(r.id) { it.copy(pending = p, status = RunStatus.NeedsYou, sentence = S.runNeedsApproval(), events = it.events + RunEvent(Store.now(), "approve", "${act.kind} ${act.destination}")) }
        store.audit.append(AuditLog.Type.Planned, r.id, "awaiting approval: ${act.kind} → ${act.destination} ${act.recipients.joinToString()}".take(240))
        return ToolOut("Waiting for approval.", blocks = true)
    }

    private fun ask(r: Run, a: JSONObject, callId: String): ToolOut {
        val reason = runCatching { HandoffReason.valueOf(a.optString("reason")) }.getOrDefault(HandoffReason.AmbiguousChoice)
        val site = a.optString("site").ifBlank { r.lastUrl?.let { Source(it, "").domain }.orEmpty() }
        val opts = a.optJSONArray("options")?.strs().orEmpty().ifEmpty { if (reason == HandoffReason.AddressNeeded) store.settings.value.addresses else emptyList() }
        val q = Ask(reason, site, if (reason == HandoffReason.AmbiguousChoice) a.optString("question").take(140) else "", a.optString("why").ifBlank { a.optString("question") }, a.optString("next"), opts)
        // Never ask twice: an answered question (and a saved login) is answered from memory.
        r.answered[q.key]?.let { return ToolOut("Already answered earlier: $it") }
        if (reason == HandoffReason.LoginRequired && site.isNotBlank() && vault.has(Vault.handleFor(site))) {
            val h = Vault.handleFor(site); return ToolOut("A saved login exists. Type {{$h.user}} into the username/phone/email field and {{$h.pass}} into the password field, then submit.")
        }
        store.updateRun(r.id) { it.copy(ask = q, askToolCallId = callId, status = RunStatus.NeedsYou, sentence = a.optString("question").take(200), events = it.events + RunEvent(Store.now(), "ask", reason.name)) }
        store.audit.append(AuditLog.Type.Handoff, r.id, "${reason.name} ${site}")
        return ToolOut("Waiting for the user.", blocks = true)
    }

    // ---------------------------------------------------------------- user decisions
    private fun reply(runId: String, callId: String, text: String, f: (Run) -> Run = { it }) =
        store.updateRun(runId) { f(it).copy(checkpoint = it.checkpoint.put(JSONObject().put("role", "tool").put("tool_call_id", callId).put("content", text))) }

    /** The user approved (maybe after editing). Returns what the UI should do next. */
    fun approve(runId: String, edited: ProposedAction? = null, alwaysAllow: Boolean = false): AfterApprove {
        val r = store.run(runId) ?: return AfterApprove.Refused("gone"); val p = r.pending ?: return AfterApprove.Refused("gone")
        val act = edited ?: p.action
        Policy.hardBlock(act)?.let { reject(runId, "blocked"); return AfterApprove.Refused(it.name) }
        // An edited action goes through the verifier again; it may only remove mismatches the user explicitly accepted by editing.
        val key = if (edited != null) IdempotencyLedger.key(r.id, r.step, act) else p.key
        if (alwaysAllow && Policy.canHaveRule(act.kind)) store.settings { it.copy(rules = it.rules + Policy.ruleKey(act)) }
        store.audit.append(AuditLog.Type.Approved, runId, "${act.kind} → ${act.destination} ${act.recipients.joinToString()} ${act.totalRupees?.let { "₹$it" }.orEmpty()}".trim().take(240))
        store.updateRun(runId) { it.copy(pending = null, status = RunStatus.Working, sentence = S.runWorking(), approvedRecipients = it.approvedRecipients + act.recipients.map { x -> x.lowercase() }) }
        val exec = JSONObject().put("a", act.json()).put("key", key).put("tc", p.toolCallId)
        return when (act.kind) {
            ActionKind.SendEmail -> { ledgerExternal(runId, key, p.toolCallId, "The approved email is open in the user's mail app; they press Send."); host.schedule(runId)
                val subj = act.content.lineSequence().firstOrNull()?.takeIf { it.startsWith("Subject: ") }?.removePrefix("Subject: ").orEmpty()
                AfterApprove.Email(act.recipients, subj, act.content.removePrefix("Subject: $subj").trim()) }
            ActionKind.SendMessage -> if (act.destination.contains("sms", true) || act.destination.isBlank() || act.recipients.firstOrNull()?.any(Char::isDigit) == true && !act.destination.contains("whatsapp", true)) {
                ledgerExternal(runId, key, p.toolCallId, "The approved message is open in the SMS app; the user presses Send."); host.schedule(runId)
                AfterApprove.Sms(act.recipients.joinToString(";"), act.content)
            } else { store.updateRun(runId) { it.copy(answered = it.answered + (EXEC to exec.toString())) }; host.schedule(runId); AfterApprove.Background(0) }
            ActionKind.Pay -> {
                val ref = "KR" + key.filter(Char::isLetterOrDigit).take(18)
                when (val b = Upi.build(act.upiVpa.orEmpty(), act.upiName ?: act.destination, act.totalRupees ?: 0.0, r.title, ref, r.capRupees)) {
                    is Upi.Build.Ok -> when (val st = store.ledger.begin(key)) {
                        is IdempotencyLedger.Begin.Proceed -> { store.updateRun(runId) { it.copy(answered = it.answered + ("__upi" to "$key|${p.toolCallId}")) }; AfterApprove.UpiPay(b.uri, ref) }
                        is IdempotencyLedger.Begin.AlreadyDone -> { reply(runId, p.toolCallId, "Already paid earlier: ${st.result}"); host.schedule(runId); AfterApprove.Refused("already_done") }
                        is IdempotencyLedger.Begin.Unknown -> { store.updateRun(runId) { it.copy(ask = Ask(HandoffReason.OutcomeUnknown, act.destination, key, S.outcomeUnknown(), ""), askToolCallId = p.toolCallId, status = RunStatus.NeedsYou) }; AfterApprove.Refused("unknown") }
                    }
                    is Upi.Build.Refused -> { reply(runId, p.toolCallId, "Payment not started: ${b.why}. Kairo pays only through UPI with a valid UPI ID and within the cap."); host.schedule(runId); AfterApprove.Refused(b.why) }
                }
            }
            ActionKind.CalendarCreate -> { ledgerExternal(runId, key, p.toolCallId, "The event is open in the user's calendar app to save."); host.schedule(runId)
                val parts = act.label.split('|'); val start = runCatching { java.time.OffsetDateTime.parse(parts.getOrElse(1) { "" }).toInstant().toEpochMilli() }.getOrElse {
                    runCatching { java.time.LocalDateTime.parse(parts.getOrElse(1) { "" }).atZone(zone).toInstant().toEpochMilli() }.getOrDefault(Store.now() + 3_600_000) }
                AfterApprove.Calendar(act.content.ifBlank { r.title }, start, parts.getOrElse(2) { "" }.toDoubleOrNull()?.toInt() ?: 60) }
            else -> { store.updateRun(runId) { it.copy(answered = it.answered + (EXEC to exec.toString())) }
                val undo = if (act.reversible) UNDO_MS else 0; host.schedule(runId, undo); AfterApprove.Background(undo) }
        }
    }

    private fun ledgerExternal(runId: String, key: String, callId: String, text: String) {
        when (val b = store.ledger.begin(key)) { is IdempotencyLedger.Begin.AlreadyDone -> { reply(runId, callId, "Already done: ${b.result}"); return }; else -> {} }
        store.ledger.done(key, text); store.audit.append(AuditLog.Type.Done, runId, text); reply(runId, callId, text)
    }

    /** Undo within 10 seconds: the action hadn't run yet, so nothing happened. */
    fun undo(runId: String) {
        val r = store.run(runId) ?: return; val e = r.answered[EXEC]?.let(::JSONObject) ?: return
        reply(runId, e.optString("tc"), "The user pressed Undo before it ran; nothing happened. Ask what to change.") { it.copy(answered = it.answered - EXEC) }
        store.audit.append(AuditLog.Type.Rejected, runId, "undone within 10s"); host.schedule(runId)
    }

    fun reject(runId: String, why: String = "") {
        val r = store.run(runId) ?: return; val p = r.pending ?: return
        store.audit.append(AuditLog.Type.Rejected, runId, "${p.action.kind} ${p.action.destination} ${why}".trim())
        reply(runId, p.toolCallId, "The user said no${if (why.isNotBlank()) ": $why" else ""}. Don't repeat it; change what they asked or stop.") { it.copy(pending = null, status = RunStatus.Working) }
        host.schedule(runId)
    }

    /** UPI app came back. SUBMITTED/unknown is never treated as paid. */
    fun upiResult(runId: String, ref: String, response: String?) {
        val r = store.run(runId) ?: return
        val res = Upi.parse(response, ref)
        val (key, callId) = r.answered["__upi"]?.split('|', limit = 2)?.let { it[0] to it.getOrElse(1) { "" } } ?: return
        val text = when (res.status) {
            Upi.Status.Success -> "UPI payment succeeded (txn ${res.txnId ?: "-"})."
            Upi.Status.Submitted -> "UPI payment is pending at the bank. Don't treat it as paid; tell the user Kairo will check."
            Upi.Status.Failure -> "UPI payment failed. Nothing was paid."
            Upi.Status.Cancelled -> "The user backed out of the UPI app. Nothing was paid."
            Upi.Status.Unknown -> "UPI result unclear. Don't assume it was paid; ask the user to check their UPI app."
        }
        store.audit.append(if (res.status == Upi.Status.Success) AuditLog.Type.Done else AuditLog.Type.Failed, runId, text)
        when (res.status) {
            Upi.Status.Success -> store.ledger.done(key, text)
            Upi.Status.Failure, Upi.Status.Cancelled -> store.ledger.failedCleanly(key)
            else -> {} // stays in-flight: never paid twice; the user is asked to check
        }
        reply(runId, callId, text) { it.copy(answered = it.answered - "__upi") }; host.schedule(runId)
    }

    /** Runs an approved browser action exactly once, under the idempotency ledger. */
    private suspend fun executeApproved(r: Run, e: JSONObject) {
        val act = proposedOf(e.getJSONObject("a")); val key = e.optString("key"); val tc = e.optString("tc")
        val button = act.label.split('|').firstOrNull().orEmpty().ifBlank { act.kind.name }
        val text = when (val b = store.ledger.begin(key)) {
            is IdempotencyLedger.Begin.AlreadyDone -> "Already done earlier: ${b.result}"
            is IdempotencyLedger.Begin.Unknown -> {
                store.updateRun(r.id) { it.copy(answered = it.answered - EXEC, ask = Ask(HandoffReason.OutcomeUnknown, act.destination, key, S.outcomeUnknown(), ""), askToolCallId = tc, status = RunStatus.NeedsYou) }
                store.audit.append(AuditLog.Type.Handoff, r.id, "outcome unknown for $key"); store.run(r.id)?.let(host::needsYou); return
            }
            is IdempotencyLedger.Begin.Proceed -> try {
                val page = bridge.browse(r.id, "click", JSONObject().put("target", button))
                val t = "Clicked \"$button\" on ${act.destination}. Page now: " + page.optString("title")
                store.ledger.done(key, t); store.audit.append(AuditLog.Type.Done, r.id, t.take(240)); t + "\n" + wrapPage(act.destination, page, r.id)
            } catch (x: Exception) {
                val m = x.message.orEmpty()
                if ("No link or button" in m || "not installed" in m || "Only public" in m) { store.ledger.failedCleanly(key); "Couldn't find \"$button\" on the page, so nothing was clicked. Read the page and propose again." }
                else { store.updateRun(r.id) { it.copy(answered = it.answered - EXEC, ask = Ask(HandoffReason.OutcomeUnknown, act.destination, key, S.outcomeUnknown(), ""), askToolCallId = tc, status = RunStatus.NeedsYou) }
                    store.audit.append(AuditLog.Type.Handoff, r.id, "outcome unknown: $m".take(240)); store.run(r.id)?.let(host::needsYou); return }
            }
        }
        if (tc.isNotBlank()) reply(r.id, tc, text) { it.copy(answered = it.answered - EXEC) } else store.updateRun(r.id) { it.copy(answered = it.answered - EXEC, checkpoint = it.checkpoint.put(JSONObject().put("role", "user").put("content", "(Kairo did the pre-approved action) $text"))) }
    }

    /** The user answered a handoff card. Secrets never reach the model: only handles or "done in the browser". */
    suspend fun answer(runId: String, a: Answer) {
        val r = store.run(runId) ?: return; val q = r.ask ?: return; val tc = r.askToolCallId.orEmpty()
        if (a is Answer.YouDoIt) return // the UI switches to the secure card; nothing is asked again in chat
        if (a is Answer.Cancel) { store.updateRun(runId) { it.copy(ask = null, status = RunStatus.Cancelled, sentence = S.runStopped()) }; store.audit.append(AuditLog.Type.Rejected, runId, "cancelled at ${q.reason}"); return }
        if (q.secret && a is Answer.Value) error("secret answers must be a handle")
        val (toModel, remembered) = when {
            q.reason == HandoffReason.OutcomeUnknown && a is Answer.Value -> { val happened = a.value == "yes"; store.ledger.resolveUnknown(q.field, happened, "user confirmed")
                (if (happened) "The user checked: it went through. Don't do it again." else "The user checked: it did not happen. You may propose it again.") to null }
            a is Answer.DoneInBrowser -> "The user did it themselves in the browser (${q.reason}). Re-open ${r.lastUrl ?: q.site} and continue." to "done"
            a is Answer.Handle && a.handle.startsWith("otp_") -> {
                val code = vault.resolve(a.handle).orEmpty()
                val out = runCatching {
                    val field = otpField(r) ?: "otp"
                    val page = bridge.browse(r.id, "type", JSONObject().put("field", field).put("text", code).put("submit", true))
                    "The user's OTP was typed into the page and submitted (you never see it).\n" + wrapPage(q.site, page, r.id)
                }.getOrElse { "Couldn't type the OTP (${it.message}). Ask the user to enter it in the browser (ask_user Captcha/OtpRequired again is not allowed; tell them in one line)." }
                vault.dropOtp(a.handle); out to null
            }
            a is Answer.Handle -> "Login saved as ${a.handle}. Type {{${a.handle}.user}} into the username/phone/email field and {{${a.handle}.pass}} into the password field, then submit." to "handle ${a.handle}"
            a is Answer.Value -> { if (q.reason == HandoffReason.AddressNeeded && a.value !in store.settings.value.addresses) store.settings { it.copy(addresses = (it.addresses + a.value).takeLast(5)) }
                "User answered: ${a.value}" to a.value }
            else -> "User answered." to null
        }
        store.audit.append(AuditLog.Type.Resumed, runId, "${q.reason} answered")
        reply(runId, tc, toModel) { it.copy(ask = null, askToolCallId = null, status = RunStatus.Working, sentence = S.runWorking(),
            answered = if (remembered != null && q.reason != HandoffReason.OtpRequired && q.reason != HandoffReason.Captcha) it.answered + (q.key to remembered) else it.answered) }
        host.schedule(runId)
    }

    private fun otpField(r: Run): String? {
        val cp = r.checkpoint
        for (i in cp.length() - 1 downTo 0) { val c = cp.getJSONObject(i).optString("content"); val m = Regex("Fields: (.*)").find(c) ?: continue
            return m.groupValues[1].split("; ").map { it.substringBefore('(') }.firstOrNull { Regex("(?i)otp|code|verification|pin").containsMatchIn(it) } }
        return null
    }

    /** Only the user can close a task. */
    fun markDone(runId: String) { store.updateRun(runId) { it.copy(status = RunStatus.Done, askedDone = false, pending = null, ask = null) }; store.audit.append(AuditLog.Type.Done, runId, "marked done by the user") }
    fun notDone(runId: String, what: String) { store.updateRun(runId) { it.copy(askedDone = false, status = RunStatus.Working, checkpoint = it.checkpoint.put(JSONObject().put("role", "user").put("content", what.ifBlank { "Not done yet. Continue." }))) }; host.schedule(runId) }
    fun pause(runId: String) { store.updateRun(runId) { it.copy(paused = true, status = RunStatus.Paused) }; store.audit.append(AuditLog.Type.Setting, runId, "paused") }
    fun resume(runId: String) { store.updateRun(runId) { it.copy(paused = false, status = RunStatus.Working) }; store.audit.append(AuditLog.Type.Resumed, runId, "resumed"); host.schedule(runId) }
    fun stop(runId: String) { store.updateRun(runId) { it.copy(stopRequested = true, status = RunStatus.Cancelled, pending = null, ask = null, sentence = S.runStopped()) }; store.audit.append(AuditLog.Type.Rejected, runId, "stopped by user") }
    fun snooze(runId: String, ms: Long) { store.updateRun(runId) { it.copy(snoozedUntil = Store.now() + ms) } }
    /** After "Take over": the user worked in the browser themselves; tell the agent and continue. */
    fun tookOver(runId: String) { store.updateRun(runId) { it.copy(paused = false, status = RunStatus.Working, checkpoint = it.checkpoint.put(JSONObject().put("role", "user").put("content", "I took over in the browser and came back. Read the current page and continue from there."))) }; host.schedule(runId) }
}

/** The bridge surface the agent needs (the real one talks to Cairn Browser; tests use a fake). */
interface BridgeApi {
    suspend fun search(query: String): JSONObject
    suspend fun browse(session: String, action: String, extra: JSONObject): JSONObject
}
