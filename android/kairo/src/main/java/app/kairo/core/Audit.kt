package app.kairo.core

import java.io.File
import java.security.MessageDigest

/**
 * Append-only audit trail of what Kairo did and what it plans to do (Section 7.6). Each line carries the hash of the
 * previous one, so an edited or deleted line breaks [verify]. Text is secret-scanned before it is written. Exported
 * as-is (JSON lines) from Privacy.
 */
class AuditLog(private val file: File, private val clock: () -> Long = System::currentTimeMillis) {
    enum class Type { Planned, Done, Approved, Rejected, Blocked, Failed, Retry, Handoff, Resumed, Verifier, Injection, Notify, Setting }
    data class Line(val seq: Long, val at: Long, val type: Type, val runId: String, val text: String, val prev: String, val hash: String)

    private var lastHash = "0".repeat(64)
    private var seq = 0L

    init { readAll().lastOrNull()?.let { lastHash = it.hash; seq = it.seq } }

    @Synchronized fun append(type: Type, runId: String, text: String): Line {
        val clean = SecretScan.redact(text).replace('\n', ' ').replace('\t', ' ')
        val n = seq + 1; val at = clock()
        val h = hash(n, at, type, runId, clean, lastHash)
        file.parentFile?.mkdirs()
        file.appendText(listOf(n, at, type.name, runId, esc(clean), lastHash, h).joinToString("\t") + "\n")
        val line = Line(n, at, type, runId, clean, lastHash, h)
        seq = n; lastHash = h; return line
    }

    fun readAll(): List<Line> = if (!file.exists()) emptyList() else file.readLines().filter { it.isNotBlank() }.mapNotNull { l ->
        val p = l.split('\t'); if (p.size != 7) null else runCatching { Line(p[0].toLong(), p[1].toLong(), Type.valueOf(p[2]), p[3], unesc(p[4]), p[5], p[6]) }.getOrNull()
    }

    /** The chain is intact: no line was edited, removed or reordered. Returns the first bad seq, or null. */
    fun verify(): Long? {
        var prev = "0".repeat(64); var expect = 1L
        val raw = if (file.exists()) file.readLines().filter { it.isNotBlank() } else emptyList()
        for ((i, l) in raw.withIndex()) {
            val p = l.split('\t'); if (p.size != 7) return (i + 1).toLong()
            val line = runCatching { Line(p[0].toLong(), p[1].toLong(), Type.valueOf(p[2]), p[3], unesc(p[4]), p[5], p[6]) }.getOrNull() ?: return (i + 1).toLong()
            if (line.seq != expect || line.prev != prev || hash(line.seq, line.at, line.type, line.runId, line.text, line.prev) != line.hash) return line.seq
            prev = line.hash; expect++
        }
        return null
    }

    fun planned(runId: String) = readAll().filter { it.runId == runId && it.type == Type.Planned }
    fun export(): String = if (file.exists()) file.readText() else ""

    private fun esc(s: String) = s.replace("\\", "\\\\")
    private fun unesc(s: String) = s.replace("\\\\", "\\")
    private fun hash(seq: Long, at: Long, type: Type, run: String, text: String, prev: String) =
        MessageDigest.getInstance("SHA-256").digest("$seq|$at|${type.name}|$run|$text|$prev".toByteArray()).joinToString("") { "%02x".format(it) }
}
