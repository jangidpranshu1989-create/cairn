package app.kairo.core

import java.io.File
import java.security.MessageDigest

/**
 * Makes every side effect happen at most once (Section 7.3). Before an action runs, its key is marked in-flight;
 * after it, done with the result. A retry of a done key returns the stored result. A key left in-flight by a crash or
 * restart has an unknown outcome, so it is never redone automatically: the user is asked to check (an order may have
 * gone through). Persisted as one JSON-lines file, written before the action starts.
 */
class IdempotencyLedger(private val file: File?) {
    enum class State { InFlight, Done, Failed }
    data class Entry(val key: String, val state: State, val result: String = "")
    sealed interface Begin {
        object Proceed : Begin
        data class AlreadyDone(val result: String) : Begin
        /** Started before but the outcome is unknown. Ask the user, never redo. */
        object Unknown : Begin
    }

    private val map = LinkedHashMap<String, Entry>()

    init {
        file?.takeIf { it.exists() }?.forEachLine { line ->
            val p = line.split('\t', limit = 3); if (p.size >= 2) runCatching { map[p[0]] = Entry(p[0], State.valueOf(p[1]), p.getOrElse(2) { "" }.replace("\\n", "\n")) }
        }
    }

    @Synchronized fun begin(key: String): Begin {
        val e = map[key]
        return when (e?.state) {
            State.Done -> Begin.AlreadyDone(e.result)
            State.InFlight -> Begin.Unknown
            // A clean failure (the site said no, nothing happened) may be retried.
            State.Failed, null -> { put(Entry(key, State.InFlight)); Begin.Proceed }
        }
    }
    @Synchronized fun done(key: String, result: String) = put(Entry(key, State.Done, result))
    /** Only call when the action provably did not happen (request rejected before submit). */
    @Synchronized fun failedCleanly(key: String) = put(Entry(key, State.Failed))
    /** The user checked and confirmed what happened to an unknown action. */
    @Synchronized fun resolveUnknown(key: String, happened: Boolean, note: String = "") = put(if (happened) Entry(key, State.Done, note) else Entry(key, State.Failed))
    fun state(key: String) = map[key]?.state

    private fun put(e: Entry) {
        map[e.key] = e
        file?.let { it.parentFile?.mkdirs(); it.appendText("${e.key}\t${e.state}\t${e.result.replace("\n", "\\n")}\n") }
    }

    companion object {
        /** Stable key: same run, same step, same action content -> same key, whatever the retry count. */
        fun key(runId: String, step: Int, a: ProposedAction): String {
            val canon = listOf(runId, step.toString(), a.kind.name, a.destination.lowercase(), a.recipients.map { it.lowercase() }.sorted().joinToString(","),
                a.items.joinToString(",") { "${it.name.lowercase()}x${it.qty}" }, a.totalRupees?.toString().orEmpty(), a.content.trim(), a.upiVpa.orEmpty()).joinToString("|")
            return MessageDigest.getInstance("SHA-256").digest(canon.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
        }
    }
}
