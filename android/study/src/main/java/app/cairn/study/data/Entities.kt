package app.cairn.study.data

import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

/** A study note. Body is Markdown with [[Wiki Links]], checklists, code fences and LaTeX ($…$, $$…$$). */
@Entity(tableName = "notes", indices = [Index("subject"), Index("chapter"), Index("updated")])
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String = "",
    val body: String = "",
    val subject: String = "",
    val chapter: String = "",
    val tags: String = "",
    val pinned: Boolean = false,
    val locked: Boolean = false,
    val color: Int = 0,
    val created: Long = System.currentTimeMillis(),
    val updated: Long = System.currentTimeMillis(),
)

/** Full-text index over notes (Room keeps it in sync with the content table). */
@Fts4(contentEntity = Note::class)
@Entity(tableName = "notes_fts")
data class NoteFts(val title: String, val body: String, val subject: String, val chapter: String, val tags: String)

/** Photos, PDFs, audio recordings and canvas drawings. Files live in filesDir/att. */
@Entity(tableName = "attachments", indices = [Index("noteId")])
data class Attachment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: Long? = null,
    val kind: String, // image | pdf | audio | canvas
    val path: String,
    val name: String,
    val subject: String = "",
    val created: Long = System.currentTimeMillis(),
)

/** Spaced-repetition card (SM-2). [due] is an epoch day. */
@Entity(tableName = "cards", indices = [Index("due"), Index("noteId")])
data class Flashcard(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: Long? = null,
    val front: String,
    val back: String,
    val subject: String = "",
    val chapter: String = "",
    val ease: Double = 2.5,
    val interval: Int = 0,
    val reps: Int = 0,
    val lapses: Int = 0,
    val due: Long = Day.today(),
    val created: Long = System.currentTimeMillis(),
)

/** An exam (unit test, pre-board, board, JEE mock…). [date] is an epoch day; [subjects] is comma-separated. */
@Entity(tableName = "exams")
data class Exam(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val date: Long,
    val subjects: String = "",
    val kind: String = "Test",
    val notes: String = "",
)

/** One line of a report card: marks for a subject (and optionally a chapter) in an exam. */
@Entity(tableName = "results", indices = [Index("examId"), Index("subject"), Index("chapter")])
data class ExamResult(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val examId: Long,
    val subject: String,
    val chapter: String = "",
    val marks: Double,
    val maxMarks: Double,
    val remark: String = "",
)

@Fts4(contentEntity = ExamResult::class)
@Entity(tableName = "results_fts")
data class ExamResultFts(val subject: String, val chapter: String, val remark: String)

/** One calendar day of study activity, used for the streak. */
@Entity(tableName = "days")
data class StudyDay(
    @PrimaryKey val day: Long,
    val minutes: Int = 0,
    val cards: Int = 0,
    val notes: Int = 0,
    val ticked: Boolean = false,
    val freeze: Boolean = false,
)

/** Alarms and reminders. [repeat]: none | daily | weekly. [kind]: reminder | alarm | revision. */
@Entity(tableName = "reminders")
data class Reminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val at: Long,
    val repeat: String = "none",
    val kind: String = "reminder",
    val enabled: Boolean = true,
    val noteId: Long? = null,
)

/** A task the AI teacher assigns when the student slacks. [kind]: cards | focus | note | custom. */
@Entity(tableName = "penalties")
data class Penalty(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val task: String,
    val reason: String,
    val kind: String = "custom",
    val target: Int = 0,
    val created: Long = System.currentTimeMillis(),
    val due: Long = System.currentTimeMillis() + 24 * 3600_000L,
    val done: Boolean = false,
)

@Entity(tableName = "teacher")
data class TeacherMsg(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String, // user | assistant | tool
    val content: String,
    val meta: String = "",
    val at: Long = System.currentTimeMillis(),
)

@Entity(tableName = "focus")
data class FocusLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val start: Long,
    val minutes: Int,
    val subject: String = "",
    val noteId: Long? = null,
)

object Day {
    fun today(): Long = java.time.LocalDate.now().toEpochDay()
    fun of(millis: Long): Long = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay()
    fun label(day: Long): String = java.time.LocalDate.ofEpochDay(day).format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"))
    fun short(day: Long): String = java.time.LocalDate.ofEpochDay(day).format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))
    fun iso(day: Long): String = java.time.LocalDate.ofEpochDay(day).toString()
    fun parse(s: String): Long? = runCatching { java.time.LocalDate.parse(s.trim().take(10)).toEpochDay() }.getOrNull()
}
