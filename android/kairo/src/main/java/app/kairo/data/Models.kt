package app.kairo.data

import app.kairo.core.ActionKind
import app.kairo.core.Ask
import app.kairo.core.HandoffReason
import app.kairo.core.Item
import app.kairo.core.ProposedAction
import org.json.JSONArray
import org.json.JSONObject

/** Small org.json helpers (Android's built-in JSON; no new SDK). */
internal fun JSONArray.objs(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
internal fun JSONArray.strs(): List<String> = (0 until length()).map { optString(it) }
internal fun <T> List<T>.toJsonArray(f: (T) -> Any): JSONArray = JSONArray().also { a -> forEach { a.put(f(it)) } }
internal fun JSONObject.str(k: String, d: String = "") = if (isNull(k)) d else optString(k, d)
internal fun JSONObject.strOrNull(k: String) = if (!has(k) || isNull(k)) null else optString(k)
internal fun JSONObject.dblOrNull(k: String) = if (!has(k) || isNull(k)) null else optDouble(k).takeIf { !it.isNaN() }

enum class Access { None, Read, Send }

/** A connector account with its own access level (fine-grained: per email app, per site, per calendar). */
data class Account(val connector: String, val id: String, val label: String, val access: Access, val lastUsed: Long = 0) {
    fun json() = JSONObject().put("c", connector).put("id", id).put("l", label).put("a", access.name).put("u", lastUsed)
    companion object { fun of(j: JSONObject) = Account(j.str("c"), j.str("id"), j.str("l"), runCatching { Access.valueOf(j.str("a")) }.getOrDefault(Access.None), j.optLong("u")) }
}

enum class MemCat { About, Prefs, People, Routines }
data class Memory(val id: String, val cat: MemCat, val text: String, val source: String, val at: Long, val channel: String? = null) {
    fun json() = JSONObject().put("id", id).put("cat", cat.name).put("t", text).put("src", source).put("at", at).put("ch", channel ?: JSONObject.NULL)
    companion object { fun of(j: JSONObject) = Memory(j.str("id"), runCatching { MemCat.valueOf(j.str("cat")) }.getOrDefault(MemCat.About), j.str("t"), j.str("src"), j.optLong("at"), j.strOrNull("ch")) }
}

data class Source(val url: String, val title: String) {
    val domain get() = runCatching { java.net.URI(url).host.orEmpty().removePrefix("www.") }.getOrDefault("")
    fun json() = JSONObject().put("u", url).put("t", title)
    companion object { fun of(j: JSONObject) = Source(j.str("u"), j.str("t")) }
}

/** One live step while Kairo works ("Search: …", "Padh raha hoon …"), shown in real time and kept on the reply. */
data class Step(val kind: String, val text: String, val at: Long) {
    fun json() = JSONObject().put("k", kind).put("t", text).put("at", at)
    companion object { fun of(j: JSONObject) = Step(j.str("k"), j.str("t"), j.optLong("at")) }
}

/** The MIME type for a file name Kairo makes or downloads. */
fun mimeOf(name: String) = when (name.substringAfterLast('.', "").lowercase()) {
    "pdf" -> "application/pdf"; "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"; "md" -> "text/markdown"
    "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"; "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    "csv" -> "text/csv"; "txt" -> "text/plain"; "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "webp" -> "image/webp"; else -> "application/octet-stream"
}

/** A real file on the phone, made or downloaded by Kairo. Shown as a card in chat only after it exists with size > 0. */
data class FileRef(val name: String, val path: String, val size: Long, val mime: String, val docId: String? = null, val preview: String = "") {
    fun json() = JSONObject().put("n", name).put("p", path).put("sz", size).put("m", mime).put("doc", docId ?: JSONObject.NULL).put("pv", preview)
    companion object { fun of(j: JSONObject) = FileRef(j.str("n"), j.str("p"), j.optLong("sz"), j.str("m"), j.strOrNull("doc"), j.str("pv")) }
}

/** [kind] "brief" shows today's brief inline; [offers] are one-tap replies such as daily brief times ("07:30"). */
data class Msg(val id: String, val role: String, val text: String, val at: Long, val sources: List<Source> = emptyList(), val runId: String? = null, val queued: Boolean = false, val liked: Boolean = false, val remembered: String? = null,
               val steps: List<Step> = emptyList(), val files: List<FileRef> = emptyList(), val docId: String? = null, val kind: String? = null, val offers: List<String> = emptyList()) {
    fun json() = JSONObject().put("id", id).put("r", role).put("t", text).put("at", at).put("s", sources.toJsonArray { it.json() }).put("run", runId ?: JSONObject.NULL)
        .put("q", queued).put("lk", liked).put("mem", remembered ?: JSONObject.NULL)
        .put("st", steps.toJsonArray { it.json() }).put("f", files.toJsonArray { it.json() }).put("doc", docId ?: JSONObject.NULL).put("k", kind ?: JSONObject.NULL).put("of", offers.toJsonArray { it })
    companion object { fun of(j: JSONObject) = Msg(j.str("id"), j.str("r"), j.str("t"), j.optLong("at"), j.optJSONArray("s")?.objs()?.map(Source::of).orEmpty(), j.strOrNull("run"), j.optBoolean("q"), j.optBoolean("lk"), j.strOrNull("mem"),
        j.optJSONArray("st")?.objs()?.map(Step::of).orEmpty(), j.optJSONArray("f")?.objs()?.map(FileRef::of).orEmpty(), j.strOrNull("doc"), j.strOrNull("k"), j.optJSONArray("of")?.strs().orEmpty()) }
}

data class Chat(val id: String, val title: String, val channel: String?, val messages: List<Msg>, val updated: Long) {
    fun json() = JSONObject().put("id", id).put("t", title).put("ch", channel ?: JSONObject.NULL).put("m", messages.toJsonArray { it.json() }).put("u", updated)
    companion object { fun of(j: JSONObject) = Chat(j.str("id"), j.str("t"), j.strOrNull("ch"), j.optJSONArray("m")?.objs()?.map(Msg::of).orEmpty(), j.optLong("u")) }
}

enum class RunStatus { Planning, Working, NeedsYou, Done, Stuck, Paused, Cancelled }

/** One line in the run card's Details: grey for retries, red only when every fallback failed. */
data class RunEvent(val at: Long, val kind: String, val text: String) {
    fun json() = JSONObject().put("at", at).put("k", kind).put("t", text)
    companion object { fun of(j: JSONObject) = RunEvent(j.optLong("at"), j.str("k"), j.str("t")) }
}

fun ProposedAction.json(): JSONObject = JSONObject().put("kind", kind.name).put("dest", destination).put("to", recipients.toJsonArray { it }).put("content", content)
    .put("items", items.toJsonArray { JSONObject().put("n", it.name).put("q", it.qty).put("p", it.priceRupees ?: JSONObject.NULL) })
    .put("total", totalRupees ?: JSONObject.NULL).put("addr", address ?: JSONObject.NULL).put("pm", paymentMethod ?: JSONObject.NULL)
    .put("vpa", upiVpa ?: JSONObject.NULL).put("pn", upiName ?: JSONObject.NULL).put("rev", reversible).put("label", label).put("owner", accountOwner)
fun proposedOf(j: JSONObject) = ProposedAction(
    runCatching { ActionKind.valueOf(j.str("kind")) }.getOrDefault(ActionKind.FinalClick), j.str("dest"), j.optJSONArray("to")?.strs().orEmpty(), j.str("content"),
    j.optJSONArray("items")?.objs()?.map { Item(it.str("n"), it.optInt("q", 1), it.dblOrNull("p")) }.orEmpty(), j.dblOrNull("total"), j.strOrNull("addr"), j.strOrNull("pm"),
    j.strOrNull("vpa"), j.strOrNull("pn"), j.optBoolean("rev"), j.str("label"), j.str("owner", "self"),
)
fun Ask.json(): JSONObject = JSONObject().put("r", reason.name).put("site", site).put("f", field).put("why", why).put("next", next).put("opts", options.toJsonArray { it })
fun askOf(j: JSONObject) = Ask(runCatching { HandoffReason.valueOf(j.str("r")) }.getOrDefault(HandoffReason.AmbiguousChoice), j.str("site"), j.str("f"), j.str("why"), j.str("next"), j.optJSONArray("opts")?.strs().orEmpty())

/** A pending approval: the action, the verifier's findings, and the idempotency key it will run under. */
data class Pending(val action: ProposedAction, val mismatches: List<String>, val key: String, val toolCallId: String, val at: Long, val hold: Boolean, val ruleAllowed: Boolean, val risk: String) {
    fun json() = JSONObject().put("a", action.json()).put("mm", mismatches.toJsonArray { it }).put("key", key).put("tc", toolCallId).put("at", at).put("hold", hold).put("rule", ruleAllowed).put("risk", risk)
    companion object { fun of(j: JSONObject) = Pending(proposedOf(j.getJSONObject("a")), j.optJSONArray("mm")?.strs().orEmpty(), j.str("key"), j.str("tc"), j.optLong("at"), j.optBoolean("hold"), j.optBoolean("rule"), j.str("risk")) }
}

data class Run(
    val id: String, val title: String, val request: String, val chatId: String?, val status: RunStatus, val sentence: String,
    val stepsDone: Int, val stepsTotal: Int, val events: List<RunEvent>, val createdAt: Long, val updatedAt: Long,
    /** The agent's conversation so far: the checkpoint the worker resumes from after the app closes or the phone restarts. */
    val checkpoint: JSONArray = JSONArray(), val step: Int = 0,
    val pending: Pending? = null, val ask: Ask? = null, val askToolCallId: String? = null,
    /** Kairo thinks it's finished and asked "Done hai kya?"; only the user can mark it done. */
    val askedDone: Boolean = false, val capRupees: Double? = null, val approvedRecipients: Set<String> = emptySet(),
    val answered: Map<String, String> = emptyMap(), val lastUrl: String? = null, val snoozedUntil: Long = 0, val goalId: String? = null,
    val paused: Boolean = false, val stopRequested: Boolean = false, val sources: List<Source> = emptyList(),
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("t", title).put("rq", request).put("chat", chatId ?: JSONObject.NULL).put("st", status.name).put("s", sentence)
        .put("sd", stepsDone).put("stt", stepsTotal).put("ev", events.takeLast(120).toJsonArray { it.json() }).put("c", createdAt).put("u", updatedAt).put("cp", checkpoint).put("step", step)
        .put("pend", pending?.json() ?: JSONObject.NULL).put("ask", ask?.json() ?: JSONObject.NULL).put("atc", askToolCallId ?: JSONObject.NULL).put("ad", askedDone)
        .put("cap", capRupees ?: JSONObject.NULL).put("ar", approvedRecipients.toList().toJsonArray { it }).put("ans", JSONObject(answered as Map<*, *>)).put("url", lastUrl ?: JSONObject.NULL)
        .put("snz", snoozedUntil).put("goal", goalId ?: JSONObject.NULL).put("pz", paused).put("stop", stopRequested).put("src", sources.toJsonArray { it.json() })
    companion object {
        fun of(j: JSONObject) = Run(
            j.str("id"), j.str("t"), j.str("rq"), j.strOrNull("chat"), runCatching { RunStatus.valueOf(j.str("st")) }.getOrDefault(RunStatus.Stuck), j.str("s"), j.optInt("sd"), j.optInt("stt"),
            j.optJSONArray("ev")?.objs()?.map(RunEvent::of).orEmpty(), j.optLong("c"), j.optLong("u"), j.optJSONArray("cp") ?: JSONArray(), j.optInt("step"),
            j.optJSONObject("pend")?.let(Pending::of), j.optJSONObject("ask")?.let(::askOf), j.strOrNull("atc"), j.optBoolean("ad"), j.dblOrNull("cap"),
            j.optJSONArray("ar")?.strs()?.toSet().orEmpty(), j.optJSONObject("ans")?.let { o -> o.keys().asSequence().associateWith { o.optString(it) } }.orEmpty(), j.strOrNull("url"),
            j.optLong("snz"), j.strOrNull("goal"), j.optBoolean("pz"), j.optBoolean("stop"), j.optJSONArray("src")?.objs()?.map(Source::of).orEmpty(),
        )
    }
    val active get() = status in setOf(RunStatus.Planning, RunStatus.Working)
}

/** A long-term goal: Kairo starts a run for it on its schedule, in the background. */
data class Goal(val id: String, val text: String, val everyHours: Int, val createdAt: Long, val lastRun: Long = 0, val active: Boolean = true) {
    fun json() = JSONObject().put("id", id).put("t", text).put("h", everyHours).put("c", createdAt).put("l", lastRun).put("a", active)
    companion object { fun of(j: JSONObject) = Goal(j.str("id"), j.str("t"), j.optInt("h", 24), j.optLong("c"), j.optLong("l"), j.optBoolean("a", true)) }
}

enum class DocKind { Doc, Table, Checklist, Draft, Brief }
data class Doc(val id: String, val kind: DocKind, val title: String, val md: String, val sources: List<Source>, val at: Long, val updated: Long = at) {
    fun json() = JSONObject().put("id", id).put("k", kind.name).put("t", title).put("md", md).put("s", sources.toJsonArray { it.json() }).put("at", at).put("u", updated)
    companion object { fun of(j: JSONObject) = Doc(j.str("id"), runCatching { DocKind.valueOf(j.str("k")) }.getOrDefault(DocKind.Doc), j.str("t"), j.str("md"), j.optJSONArray("s")?.objs()?.map(Source::of).orEmpty(), j.optLong("at"), j.optLong("u")) }
}

/** A proactive card on Today (and maybe a push). [reason] is the "Kyun dikha raha hoon" line. */
data class Card(val id: String, val trigger: String, val title: String, val body: String, val reason: String, val at: Long, val actions: List<String>, val payload: String = "",
                val snoozedUntil: Long = 0, val dismissed: Boolean = false, val feedback: Int = 0, val pushed: Boolean = false) {
    fun json() = JSONObject().put("id", id).put("tr", trigger).put("t", title).put("b", body).put("why", reason).put("at", at).put("act", actions.toJsonArray { it }).put("p", payload)
        .put("snz", snoozedUntil).put("dis", dismissed).put("fb", feedback).put("push", pushed)
    companion object { fun of(j: JSONObject) = Card(j.str("id"), j.str("tr"), j.str("t"), j.str("b"), j.str("why"), j.optLong("at"), j.optJSONArray("act")?.strs().orEmpty(), j.str("p"),
        j.optLong("snz"), j.optBoolean("dis"), j.optInt("fb"), j.optBoolean("push")) }
}

data class Settings(
    val name: String = "", val onboarded: Boolean = false, val theme: String = "System", val lang: String = "Hinglish", val haptics: Boolean = true, val reduceMotion: Boolean = false,
    val briefHour: Int = 7, val briefMinute: Int = 30, val quietStart: Int = 23 * 60, val quietEnd: Int = 7 * 60, val maxPushes: Int = 3, val priceWatchHours: Int = 6,
    val trainingOptOut: Boolean = true, val rules: Set<String> = emptySet(), val weights: Map<String, Double> = emptyMap(), val accounts: List<Account> = emptyList(),
    val defaultCap: Double = 2000.0, val addresses: List<String> = emptyList(), val proactive: Boolean = true,
) {
    fun json(): JSONObject = JSONObject().put("name", name).put("ob", onboarded).put("theme", theme).put("lang", lang).put("hap", haptics).put("rm", reduceMotion)
        .put("bh", briefHour).put("bm", briefMinute).put("qs", quietStart).put("qe", quietEnd).put("mp", maxPushes).put("pw", priceWatchHours).put("opt", trainingOptOut)
        .put("rules", rules.toList().toJsonArray { it }).put("w", JSONObject(weights as Map<*, *>)).put("acc", accounts.toJsonArray { it.json() }).put("cap", defaultCap)
        .put("addr", addresses.toJsonArray { it }).put("pro", proactive)
    companion object {
        fun of(j: JSONObject) = Settings(j.str("name"), j.optBoolean("ob"), j.str("theme", "System"), j.str("lang", "Hinglish"), j.optBoolean("hap", true), j.optBoolean("rm"),
            j.optInt("bh", 7), j.optInt("bm", 30), j.optInt("qs", 23 * 60), j.optInt("qe", 7 * 60), j.optInt("mp", 3), j.optInt("pw", 6), j.optBoolean("opt", true),
            j.optJSONArray("rules")?.strs()?.toSet().orEmpty(), j.optJSONObject("w")?.let { o -> o.keys().asSequence().associateWith { o.optDouble(it, 1.0) } }.orEmpty(),
            j.optJSONArray("acc")?.objs()?.map(Account::of).orEmpty(), j.optDouble("cap", 2000.0), j.optJSONArray("addr")?.strs().orEmpty(), j.optBoolean("pro", true))
    }
    fun access(connector: String, id: String = "*"): Access = accounts.firstOrNull { it.connector == connector && it.id == id }?.access
        ?: accounts.firstOrNull { it.connector == connector && it.id == "*" }?.access ?: Access.None
}

data class Usage(val day: String = "", val count: Int = 0, val limit: Int = 0) {
    fun json() = JSONObject().put("d", day).put("n", count).put("l", limit)
    companion object { fun of(j: JSONObject) = Usage(j.str("d"), j.optInt("n"), j.optInt("l")) }
    /** Warn before the limit (Section nice-to-have): at 80%. */
    val warn get() = limit > 0 && count >= (limit * 0.8).toInt() && count < limit
    val out get() = limit > 0 && count >= limit
}
