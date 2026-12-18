package app.kairo.data

import app.kairo.core.AuditLog
import app.kairo.core.IdempotencyLedger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Kairo's on-device data, one JSON file per collection, written atomically (temp file + rename) so a crash never
 * leaves half a file. Everything stays on the phone; only AI requests leave it. Observed through StateFlows, so the
 * UI and the widget update the moment anything changes.
 */
class Store(val dir: File) {
    init { dir.mkdirs() }

    private fun file(n: String) = File(dir, "$n.json")
    private fun readArr(n: String): JSONArray = runCatching { JSONArray(file(n).readText()) }.getOrElse { JSONArray() }
    private fun readObj(n: String): JSONObject = runCatching { JSONObject(file(n).readText()) }.getOrElse { JSONObject() }
    @Synchronized private fun write(n: String, text: String) {
        val tmp = File(dir, "$n.json.tmp"); tmp.writeText(text)
        if (!tmp.renameTo(file(n))) { file(n).delete(); tmp.renameTo(file(n)) }
    }

    private val _settings = MutableStateFlow(Settings.of(readObj("settings")))
    private val _memory = MutableStateFlow(readArr("memory").objs().map(Memory::of))
    private val _chats = MutableStateFlow(readArr("chats").objs().map(Chat::of))
    private val _runs = MutableStateFlow(readArr("runs").objs().map(Run::of))
    private val _goals = MutableStateFlow(readArr("goals").objs().map(Goal::of))
    private val _docs = MutableStateFlow(readArr("docs").objs().map(Doc::of))
    private val _cards = MutableStateFlow(readArr("cards").objs().map(Card::of))
    private val _usage = MutableStateFlow(Usage.of(readObj("usage")))
    private val _channels = MutableStateFlow(readArr("channels").strs())

    val settings: StateFlow<Settings> = _settings.asStateFlow()
    val memory: StateFlow<List<Memory>> = _memory.asStateFlow()
    val chats: StateFlow<List<Chat>> = _chats.asStateFlow()
    val runs: StateFlow<List<Run>> = _runs.asStateFlow()
    val goals: StateFlow<List<Goal>> = _goals.asStateFlow()
    val docs: StateFlow<List<Doc>> = _docs.asStateFlow()
    val cards: StateFlow<List<Card>> = _cards.asStateFlow()
    val usage: StateFlow<Usage> = _usage.asStateFlow()
    val channels: StateFlow<List<String>> = _channels.asStateFlow()

    val audit = AuditLog(File(dir, "audit.tsv"))
    val ledger = IdempotencyLedger(File(dir, "idempotency.tsv"))

    /** Listeners (the widget, the Tasks badge) called after every change. */
    val onChange = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    private fun changed() = onChange.forEach { runCatching { it() } }

    @Synchronized fun settings(f: (Settings) -> Settings) { _settings.value = f(_settings.value); write("settings", _settings.value.json().toString()); changed() }

    @Synchronized fun remember(cat: MemCat, text: String, source: String, channel: String? = null): Memory {
        val m = Memory(id(), cat, text.trim().take(500), source, now(), channel)
        _memory.value = _memory.value + m; saveMemory(); audit.append(AuditLog.Type.Done, "-", "memory saved (${cat.name})"); return m
    }
    @Synchronized fun editMemory(id: String, text: String) { _memory.value = _memory.value.map { if (it.id == id) it.copy(text = text.trim()) else it }; saveMemory() }
    @Synchronized fun forget(id: String) { _memory.value = _memory.value.filterNot { it.id == id }; saveMemory(); audit.append(AuditLog.Type.Setting, "-", "memory forgotten") }
    @Synchronized fun forgetAll() { _memory.value = emptyList(); saveMemory(); audit.append(AuditLog.Type.Setting, "-", "all memory forgotten") }
    private fun saveMemory() { write("memory", _memory.value.toJsonArray { it.json() }.toString()); changed() }

    @Synchronized fun upsertChat(c: Chat) { _chats.value = listOf(c) + _chats.value.filterNot { it.id == c.id }; write("chats", _chats.value.take(200).toJsonArray { it.json() }.toString()); changed() }
    fun chat(id: String) = _chats.value.firstOrNull { it.id == id }
    @Synchronized fun updateChat(id: String, f: (Chat) -> Chat) { chat(id)?.let { upsertChat(f(it)) } }
    @Synchronized fun deleteChat(id: String) { _chats.value = _chats.value.filterNot { it.id == id }; write("chats", _chats.value.toJsonArray { it.json() }.toString()); changed() }

    fun run(id: String) = _runs.value.firstOrNull { it.id == id }
    @Synchronized fun putRun(r: Run) { _runs.value = listOf(r) + _runs.value.filterNot { it.id == r.id }; write("runs", _runs.value.take(300).toJsonArray { it.json() }.toString()); changed() }
    @Synchronized fun updateRun(id: String, f: (Run) -> Run): Run? { val r = run(id) ?: return null; val n = f(r).copy(updatedAt = now()); putRun(n); return n }

    @Synchronized fun putGoal(g: Goal) { _goals.value = listOf(g) + _goals.value.filterNot { it.id == g.id }; write("goals", _goals.value.toJsonArray { it.json() }.toString()); changed() }
    @Synchronized fun deleteGoal(id: String) { _goals.value = _goals.value.filterNot { it.id == id }; write("goals", _goals.value.toJsonArray { it.json() }.toString()); changed() }

    @Synchronized fun putDoc(d: Doc) { _docs.value = listOf(d) + _docs.value.filterNot { it.id == d.id }; write("docs", _docs.value.toJsonArray { it.json() }.toString()); changed() }
    /**
     * Saves [d] unless the same document (same kind and title, made in the last 12 hours) is already in Make:
     * then that one is updated in place, so asking twice or the model calling make_doc twice never leaves duplicates.
     */
    @Synchronized fun putDocOnce(d: Doc): Doc {
        fun key(t: String) = t.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        val same = _docs.value.firstOrNull { it.kind == d.kind && key(it.title) == key(d.title) && d.at - it.at in 0..12 * 3_600_000L }
        val out = same?.let { d.copy(id = it.id, at = it.at, updated = d.at) } ?: d
        putDoc(out); return out
    }
    @Synchronized fun deleteDoc(id: String) { _docs.value = _docs.value.filterNot { it.id == id }; write("docs", _docs.value.toJsonArray { it.json() }.toString()); changed() }

    @Synchronized fun putCard(c: Card) { _cards.value = listOf(c) + _cards.value.filterNot { it.id == c.id }; write("cards", _cards.value.take(200).toJsonArray { it.json() }.toString()); changed() }
    @Synchronized fun updateCard(id: String, f: (Card) -> Card) { _cards.value.firstOrNull { it.id == id }?.let { putCard(f(it)) } }

    @Synchronized fun putChannel(name: String) { if (name.isNotBlank() && name !in _channels.value) { _channels.value = _channels.value + name.trim(); write("channels", _channels.value.toJsonArray { it }.toString()); changed() } }

    /** Counts a successful AI request for today's usage meter. */
    @Synchronized fun countAi(limit: Int? = null) {
        val d = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString()
        val u = _usage.value.let { if (it.day != d) Usage(d, 0, it.limit) else it }
        _usage.value = u.copy(count = u.count + 1, limit = limit ?: u.limit); write("usage", _usage.value.json().toString()); changed()
    }
    @Synchronized fun setLimit(limit: Int) { _usage.value = _usage.value.copy(limit = limit); write("usage", _usage.value.json().toString()) }

    /** Privacy → Export: everything Kairo keeps, as one JSON document (credentials excluded; they stay in the Keystore). */
    fun export(): String = JSONObject().put("settings", _settings.value.json()).put("memory", _memory.value.toJsonArray { it.json() })
        .put("chats", _chats.value.toJsonArray { it.json() }).put("tasks", _runs.value.toJsonArray { it.json().apply { remove("cp") } })
        .put("goals", _goals.value.toJsonArray { it.json() }).put("docs", _docs.value.toJsonArray { it.json() }).put("cards", _cards.value.toJsonArray { it.json() })
        .put("audit", audit.export()).toString(2)

    /** Privacy → Delete everything. The audit file is removed too (it would only describe deleted data). */
    @Synchronized fun wipe() {
        dir.listFiles()?.forEach { it.deleteRecursively() }
        _settings.value = Settings(); _memory.value = emptyList(); _chats.value = emptyList(); _runs.value = emptyList(); _goals.value = emptyList()
        _docs.value = emptyList(); _cards.value = emptyList(); _usage.value = Usage(); _channels.value = emptyList(); changed()
    }

    companion object {
        fun id(): String = UUID.randomUUID().toString().replace("-", "").take(16)
        fun now() = System.currentTimeMillis()
    }
}
