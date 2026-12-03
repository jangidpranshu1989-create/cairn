package app.cairn.study.data

import android.net.Uri
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 100% offline backup. Three formats:
 *  - Encrypted backup (.cstudy): a zip with data.json + every attachment, sealed with AES-256-GCM (PBKDF2 password key).
 *  - Plain JSON (.json): the whole database as one readable JSON file (no attachments).
 *  - Markdown zip (.zip): notes as .md files in subject folders + exams.csv + flashcards.csv — drop it in a git repo.
 */
object Backup {
    private const val MAGIC = "CSTUDY1"
    private val db get() = Repo.db
    private val ctx get() = Repo.ctx

    suspend fun toJson(): JSONObject = JSONObject().apply {
        put("app", "cairn-study"); put("version", 1); put("exported", System.currentTimeMillis())
        put("notes", JSONArray().apply { db.notes().list().forEach { n -> put(JSONObject().put("id", n.id).put("title", n.title).put("body", n.body).put("subject", n.subject).put("chapter", n.chapter).put("tags", n.tags).put("pinned", n.pinned).put("locked", n.locked).put("color", n.color).put("created", n.created).put("updated", n.updated)) } })
        put("attachments", JSONArray().apply { db.attachments().list().forEach { a -> put(JSONObject().put("id", a.id).put("noteId", a.noteId ?: JSONObject.NULL).put("kind", a.kind).put("path", a.path).put("name", a.name).put("subject", a.subject).put("created", a.created)) } })
        put("cards", JSONArray().apply { db.cards().list().forEach { c -> put(JSONObject().put("id", c.id).put("noteId", c.noteId ?: JSONObject.NULL).put("front", c.front).put("back", c.back).put("subject", c.subject).put("chapter", c.chapter).put("ease", c.ease).put("interval", c.interval).put("reps", c.reps).put("lapses", c.lapses).put("due", c.due).put("created", c.created)) } })
        put("exams", JSONArray().apply { db.exams().list().forEach { e -> put(JSONObject().put("id", e.id).put("name", e.name).put("date", e.date).put("subjects", e.subjects).put("kind", e.kind).put("notes", e.notes)) } })
        put("results", JSONArray().apply { db.exams().resultList().forEach { r -> put(JSONObject().put("id", r.id).put("examId", r.examId).put("subject", r.subject).put("chapter", r.chapter).put("marks", r.marks).put("maxMarks", r.maxMarks).put("remark", r.remark)) } })
        put("days", JSONArray().apply { db.days().list().forEach { d -> put(JSONObject().put("day", d.day).put("minutes", d.minutes).put("cards", d.cards).put("notes", d.notes).put("ticked", d.ticked).put("freeze", d.freeze)) } })
        put("reminders", JSONArray().apply { db.reminders().list().forEach { r -> put(JSONObject().put("id", r.id).put("title", r.title).put("at", r.at).put("repeat", r.repeat).put("kind", r.kind).put("enabled", r.enabled).put("noteId", r.noteId ?: JSONObject.NULL)) } })
        put("penalties", JSONArray().apply { db.penalties().list().forEach { p -> put(JSONObject().put("id", p.id).put("task", p.task).put("reason", p.reason).put("kind", p.kind).put("target", p.target).put("created", p.created).put("due", p.due).put("done", p.done)) } })
        put("focus", JSONArray().apply { db.focus().list().forEach { f -> put(JSONObject().put("id", f.id).put("start", f.start).put("minutes", f.minutes).put("subject", f.subject).put("noteId", f.noteId ?: JSONObject.NULL)) } })
    }

    private fun JSONObject.lng(k: String): Long? = if (isNull(k)) null else optLong(k)
    private inline fun <T> JSONObject.list(k: String, f: (JSONObject) -> T): List<T> = optJSONArray(k)?.let { a -> (0 until a.length()).map { f(a.getJSONObject(it)) } }.orEmpty()

    suspend fun fromJson(o: JSONObject) {
        require(o.optString("app") == "cairn-study") { "Not a Cairn Study backup" }
        db.withTransaction {
            db.notes().clear(); db.attachments().clear(); db.cards().clear(); db.exams().clear(); db.exams().clearResults(); db.days().clear(); db.reminders().clear(); db.penalties().clear(); db.focus().clear()
            db.notes().putAll(o.list("notes") { Note(it.getLong("id"), it.optString("title"), it.optString("body"), it.optString("subject"), it.optString("chapter"), it.optString("tags"), it.optBoolean("pinned"), it.optBoolean("locked"), it.optInt("color"), it.optLong("created"), it.optLong("updated")) })
            db.attachments().putAll(o.list("attachments") { Attachment(it.getLong("id"), it.lng("noteId"), it.optString("kind"), it.optString("path"), it.optString("name"), it.optString("subject"), it.optLong("created")) })
            db.cards().putAll(o.list("cards") { Flashcard(it.getLong("id"), it.lng("noteId"), it.optString("front"), it.optString("back"), it.optString("subject"), it.optString("chapter"), it.optDouble("ease", 2.5), it.optInt("interval"), it.optInt("reps"), it.optInt("lapses"), it.optLong("due"), it.optLong("created")) })
            db.exams().putAll(o.list("exams") { Exam(it.getLong("id"), it.optString("name"), it.optLong("date"), it.optString("subjects"), it.optString("kind", "Test"), it.optString("notes")) })
            db.exams().putResults(o.list("results") { ExamResult(it.getLong("id"), it.getLong("examId"), it.optString("subject"), it.optString("chapter"), it.optDouble("marks"), it.optDouble("maxMarks"), it.optString("remark")) })
            db.days().putAll(o.list("days") { StudyDay(it.getLong("day"), it.optInt("minutes"), it.optInt("cards"), it.optInt("notes"), it.optBoolean("ticked"), it.optBoolean("freeze")) })
            db.reminders().putAll(o.list("reminders") { Reminder(it.getLong("id"), it.optString("title"), it.optLong("at"), it.optString("repeat", "none"), it.optString("kind", "reminder"), it.optBoolean("enabled", true), it.lng("noteId")) })
            db.penalties().putAll(o.list("penalties") { Penalty(it.getLong("id"), it.optString("task"), it.optString("reason"), it.optString("kind"), it.optInt("target"), it.optLong("created"), it.optLong("due"), it.optBoolean("done")) })
            db.focus().putAll(o.list("focus") { FocusLog(it.getLong("id"), it.optLong("start"), it.optInt("minutes"), it.optString("subject"), it.lng("noteId")) })
        }
        app.cairn.study.service.Alarms.rescheduleAll(ctx)
    }

    // ------------------------------------------------------------------ encrypted
    private fun key(pass: CharArray, salt: ByteArray) = SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pass, salt, 120_000, 256)).encoded, "AES")

    suspend fun exportEncrypted(uri: Uri, password: String) {
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use { z ->
            z.putNextEntry(ZipEntry("data.json")); z.write(toJson().toString().toByteArray()); z.closeEntry()
            Repo.attDir().listFiles()?.forEach { f -> z.putNextEntry(ZipEntry("att/${f.name}")); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
        }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }; val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key(password.toCharArray(), salt), GCMParameterSpec(128, iv))
        val sealed = c.doFinal(zip.toByteArray())
        ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(MAGIC.toByteArray()); it.write(salt); it.write(iv); it.write(sealed) }
    }

    /** Imports either an encrypted .cstudy backup (needs [password]) or a plain .json export. */
    suspend fun import(uri: Uri, password: String) {
        val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        if (bytes.size > 7 && String(bytes, 0, 7) == MAGIC) {
            val salt = bytes.copyOfRange(7, 23); val iv = bytes.copyOfRange(23, 35)
            val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key(password.toCharArray(), salt), GCMParameterSpec(128, iv))
            val zip = runCatching { c.doFinal(bytes, 35, bytes.size - 35) }.getOrElse { throw IllegalArgumentException("Wrong password") }
            var data: JSONObject? = null
            ZipInputStream(ByteArrayInputStream(zip)).use { z ->
                var e = z.nextEntry
                while (e != null) {
                    when {
                        e.name == "data.json" -> data = JSONObject(z.readBytes().toString(Charsets.UTF_8))
                        e.name.startsWith("att/") && !e.name.contains("..") -> File(Repo.attDir(), e.name.removePrefix("att/")).outputStream().use { z.copyTo(it) }
                    }
                    e = z.nextEntry
                }
            }
            fromJson(data ?: throw IllegalArgumentException("Backup is empty"))
        } else fromJson(JSONObject(bytes.toString(Charsets.UTF_8)))
    }

    suspend fun exportJson(uri: Uri) { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(toJson().toString(2).toByteArray()) } }

    // ------------------------------------------------------------------ markdown
    private fun safe(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\n]"), "_").trim().ifBlank { "Untitled" }.take(80)
    private fun csv(s: String) = "\"" + s.replace("\"", "\"\"") + "\""

    suspend fun exportMarkdown(uri: Uri) {
        val exams = db.exams().list().associateBy { it.id }
        ctx.contentResolver.openOutputStream(uri, "wt")!!.use { out ->
            ZipOutputStream(out).use { z ->
                val used = HashSet<String>()
                db.notes().list().filter { !it.locked }.forEach { n ->
                    var p = "notes/${safe(n.subject.ifBlank { "General" })}/${safe(n.title)}.md"; var k = 2
                    while (!used.add(p)) p = "notes/${safe(n.subject.ifBlank { "General" })}/${safe(n.title)} ($k).md".also { k++ }
                    val front = "---\ntitle: ${n.title}\nsubject: ${n.subject}\nchapter: ${n.chapter}\ntags: [${n.tags}]\nupdated: ${java.time.Instant.ofEpochMilli(n.updated)}\n---\n\n"
                    z.putNextEntry(ZipEntry(p)); z.write((front + n.body).toByteArray()); z.closeEntry()
                }
                z.putNextEntry(ZipEntry("exams.csv"))
                z.write(("exam,date,subject,chapter,marks,max,percent,remark\n" + db.exams().resultList().joinToString("\n") { r -> val e = exams[r.examId]; listOf(csv(e?.name ?: ""), e?.let { Day.iso(it.date) } ?: "", csv(r.subject), csv(r.chapter), r.marks, r.maxMarks, if (r.maxMarks > 0) "%.1f".format(100 * r.marks / r.maxMarks) else "", csv(r.remark)).joinToString(",") }).toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("flashcards.csv"))
                z.write(("front,back,subject,chapter,due\n" + db.cards().list().joinToString("\n") { listOf(csv(it.front), csv(it.back), csv(it.subject), csv(it.chapter), Day.iso(it.due)).joinToString(",") }).toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("README.md")); z.write("# Cairn Study export\n\nNotes are plain Markdown with [[wiki links]]. Commit this folder to git to version your notes.\n".toByteArray()); z.closeEntry()
            }
        }
    }
}
