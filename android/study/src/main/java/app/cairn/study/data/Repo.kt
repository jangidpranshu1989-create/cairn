package app.cairn.study.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.cairn.study.StudyApp
import app.cairn.study.widget.Widgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class Streak(val current: Int, val best: Int, val todayDone: Boolean, val week: List<Boolean>)
data class Weak(val subject: String, val chapter: String, val pct: Double)

/** Everything the screens, widgets, reminders and the AI teacher share. */
object Repo {
    val ctx: Context get() = StudyApp.app
    val db: StudyDb get() = StudyApp.db
    val prefs: Prefs get() = StudyApp.prefs
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // ------------------------------------------------------------------ notes
    suspend fun saveNote(n: Note): Long {
        val now = n.copy(updated = System.currentTimeMillis(), title = n.title.ifBlank { firstLine(n.body) })
        val id = if (n.id == 0L) db.notes().insert(now) else { db.notes().update(now); n.id }
        bumpDay { it.copy(notes = it.notes + 1) }
        return id
    }

    fun firstLine(body: String) = body.lineSequence().map { it.trim().trimStart('#', ' ', '-', '*') }.firstOrNull { it.isNotBlank() }?.take(60) ?: "Untitled"

    suspend fun deleteNote(n: Note) {
        db.notes().delete(n)
    }

    /** Opens the note called [title], creating it (in the same subject) when it doesn't exist yet. */
    suspend fun openOrCreate(title: String, subject: String = ""): Long {
        val t = title.trim().substringBefore('|').trim()
        db.notes().byTitle(t)?.let { return it.id }
        return db.notes().insert(Note(title = t, body = "# $t\n\n", subject = subject))
    }

    private val LINK = Regex("\\[\\[([^\\]|\\n]+)(?:\\|[^\\]\\n]*)?]]")
    fun links(body: String): List<String> = LINK.findAll(body).map { it.groupValues[1].trim() }.filter { it.isNotBlank() }.distinct().toList()

    /** FTS4 query: every word as a prefix match ("photo synth" → "photo* synth*"). */
    fun ftsQuery(q: String): String = q.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }.joinToString(" ") { "$it*" }

    suspend fun search(q: String): Pair<List<Note>, List<ExamResult>> {
        val f = ftsQuery(q); if (f.isBlank()) return emptyList<Note>() to emptyList()
        return runCatching { db.notes().search(f) }.getOrDefault(emptyList()) to runCatching { db.exams().searchResults(f) }.getOrDefault(emptyList())
    }

    // ------------------------------------------------------------------ attachments
    fun attDir(): File = File(ctx.filesDir, "att").apply { mkdirs() }

    suspend fun importUri(uri: Uri, kind: String, noteId: Long?, subject: String = ""): Attachment? = runCatching {
        val name = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            ?: "$kind-${System.currentTimeMillis()}"
        val ext = name.substringAfterLast('.', when (kind) { "pdf" -> "pdf"; "audio" -> "m4a"; else -> "jpg" })
        val f = File(attDir(), "${System.currentTimeMillis()}-${(1000..9999).random()}.$ext")
        ctx.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
        val a = Attachment(noteId = noteId, kind = kind, path = f.name, name = name, subject = subject)
        a.copy(id = db.attachments().insert(a))
    }.getOrNull()

    suspend fun addFile(f: File, kind: String, noteId: Long?, name: String, subject: String = ""): Attachment {
        val a = Attachment(noteId = noteId, kind = kind, path = f.name, name = name, subject = subject)
        return a.copy(id = db.attachments().insert(a))
    }

    fun file(a: Attachment) = File(attDir(), a.path)

    suspend fun deleteAttachment(a: Attachment) { runCatching { file(a).delete() }; if (a.kind == "canvas") runCatching { File(attDir(), a.path.removeSuffix(".png") + ".json").delete() }; db.attachments().delete(a) }

    // ------------------------------------------------------------------ streak
    suspend fun bumpDay(change: (StudyDay) -> StudyDay) {
        val d = Day.today(); val cur = db.days().get(d) ?: StudyDay(d)
        db.days().put(change(cur)); Widgets.refresh(ctx)
    }

    suspend fun tickToday() = bumpDay { it.copy(ticked = true) }

    fun dayDone(d: StudyDay?, goal: Int): Boolean = d != null && (d.ticked || d.freeze || d.minutes >= goal || d.cards >= 15 || (d.notes >= 3 && d.minutes >= goal / 2))

    fun streak(days: List<StudyDay>, goal: Int = prefs.dailyGoalMin): Streak {
        val map = days.associateBy { it.day }; val today = Day.today()
        val todayDone = dayDone(map[today], goal)
        var cur = 0; var d = if (todayDone) today else today - 1
        while (dayDone(map[d], goal)) { cur++; d-- }
        var best = 0; var run = 0; var prev = Long.MIN_VALUE
        for (x in days.filter { dayDone(it, goal) }.map { it.day }.sorted()) { run = if (x == prev + 1) run + 1 else 1; best = max(best, run); prev = x }
        val week = (6 downTo 0).map { dayDone(map[today - it], goal) }
        return Streak(cur, max(best, cur), todayDone, week)
    }

    suspend fun streakNow(): Streak = streak(db.days().list())

    // ------------------------------------------------------------------ weak topics
    suspend fun weak(): List<Weak> = db.exams().chapterScoreList().filter { it.pct < prefs.weakBelow }.map { Weak(it.subject, it.chapter, it.pct) }

    fun weakFor(n: Note, weak: List<Weak>): Weak? = weak.firstOrNull { w ->
        val ch = w.chapter.lowercase().trim(); ch.isNotBlank() && (n.chapter.lowercase().trim() == ch || n.title.lowercase().contains(ch) || n.tags.lowercase().split(',').any { it.trim() == ch }) &&
            (n.subject.isBlank() || w.subject.isBlank() || n.subject.equals(w.subject, true))
    }

    /** Today's revision queue: notes from weak chapters first (weakest first), then notes not touched for a while. */
    suspend fun revisionPlan(limit: Int = 8): List<Pair<Note, Weak?>> {
        val w = weak(); val notes = db.notes().list().filter { !it.locked }
        val weakNotes = notes.mapNotNull { n -> weakFor(n, w)?.let { n to it } }.sortedBy { it.second.pct }
        val stale = notes.filter { n -> weakNotes.none { it.first.id == n.id } }.sortedBy { it.updated }.take(max(0, limit - weakNotes.size)).map { it to null }
        return (weakNotes + stale).take(limit)
    }

    // ------------------------------------------------------------------ flashcards (SM-2, exam-aware)
    /**
     * One-tap card from a selected line. "Term :: definition", "Q? A", "Term - meaning", "Term: meaning" split into
     * front/back automatically; otherwise the selection is the front and the rest of its line (or the next line) the back.
     */
    fun splitCard(selection: String, context: String = ""): Pair<String, String> {
        val s = selection.trim().trimStart('-', '*', '+', ' ').removePrefix("[ ] ").removePrefix("[x] ")
        listOf("::", " — ", " – ", " - ", " = ", ": ", "? ").forEach { sep ->
            val i = s.indexOf(sep)
            if (i in 2 until s.length - sep.length - 1) return (s.substring(0, i).trim() + if (sep == "? ") "?" else "") to s.substring(i + sep.length).trim()
        }
        val rest = context.replace(selection, "").trim().trimStart(':', '-', '—', ' ')
        return s to rest
    }

    suspend fun addCard(front: String, back: String, note: Note?): Long {
        val c = Flashcard(noteId = note?.id?.takeIf { it > 0 }, front = front.trim(), back = back.trim(), subject = note?.subject.orEmpty(), chapter = note?.chapter.orEmpty())
        return db.cards().insert(c)
    }

    /** Grades: 0 again, 3 hard, 4 good, 5 easy. Intervals shrink for weak chapters and never jump past the next exam. */
    suspend fun review(c: Flashcard, grade: Int) {
        val today = Day.today()
        var ease = c.ease; var interval: Int; var reps = c.reps; var lapses = c.lapses
        if (grade < 3) { reps = 0; lapses++; interval = 0 } else {
            reps++
            interval = when (reps) { 1 -> 1; 2 -> if (grade == 5) 4 else 3; else -> (c.interval * ease * (if (grade == 3) 0.8 else if (grade == 5) 1.3 else 1.0)).roundToInt().coerceAtLeast(c.interval + 1) }
        }
        ease = (ease + (0.1 - (5 - grade) * (0.08 + (5 - grade) * 0.02))).coerceIn(1.3, 3.0)
        val w = weak()
        if (w.any { it.chapter.equals(c.chapter, true) && c.chapter.isNotBlank() }) interval = (interval * 0.6).roundToInt().coerceAtLeast(if (grade < 3) 0 else 1)
        val exam = db.exams().upcoming(today).firstOrNull { e -> c.subject.isBlank() || e.subjects.isBlank() || e.subjects.split(',').any { it.trim().equals(c.subject, true) } }
        var due = today + interval
        if (exam != null && exam.date > today && due >= exam.date) due = max(today + 1, exam.date - max(1, min(3, ((exam.date - today) / 3).toInt())))
        db.cards().update(c.copy(ease = ease, interval = interval, reps = reps, lapses = lapses, due = due))
        bumpDay { it.copy(cards = it.cards + 1) }
    }

    // ------------------------------------------------------------------ focus
    suspend fun logFocus(minutes: Int, subject: String, noteId: Long?) {
        if (minutes <= 0) return
        db.focus().insert(FocusLog(start = System.currentTimeMillis() - minutes * 60_000L, minutes = minutes, subject = subject, noteId = noteId))
        bumpDay { it.copy(minutes = it.minutes + minutes) }
    }

    // ------------------------------------------------------------------ penalties
    /** How far a penalty has got (0..target), counted from activity since it was given. */
    suspend fun progress(p: Penalty): Int {
        val since = Day.of(p.created)
        val days = db.days().list().filter { it.day >= since }
        return when (p.kind) {
            "cards" -> days.sumOf { it.cards }
            "focus" -> db.focus().minutesSince(p.created)
            "note" -> db.notes().list().count { it.updated >= p.created }
            else -> 0
        }
    }

    suspend fun checkPenalties() {
        for (p in db.penalties().openList()) if (p.kind != "custom" && p.target > 0 && progress(p) >= p.target) db.penalties().update(p.copy(done = true))
    }

    /** Strict mode: a missed day or ignored due cards earn an extra task (once per day). */
    suspend fun autoPenalty(): Penalty? {
        if (!prefs.strict) return null
        val today = Day.today(); if (prefs.lastPenaltyCheck == today) return null
        prefs.lastPenaltyCheck = today
        val y = db.days().get(today - 1); val goal = prefs.dailyGoalMin
        val hadStreak = streak(db.days().list().filter { it.day < today - 1 }).current > 0 || db.days().get(today - 2)?.let { dayDone(it, goal) } == true
        val due = db.cards().dueNow(today)
        val p = when {
            !dayDone(y, goal) && hadStreak -> Penalty(task = "Kal ki padhai miss hui: aaj ${goal + 15} min extra focus (Pomodoro) karo", reason = "Missed yesterday's study goal", kind = "focus", target = goal + 15)
            due >= 30 -> Penalty(task = "$due flashcards pending: aaj kam se kam 30 review karo", reason = "Too many cards left unreviewed", kind = "cards", target = 30)
            else -> null
        } ?: return null
        return p.copy(id = db.penalties().insert(p))
    }

    // ------------------------------------------------------------------ report (for the AI teacher)
    suspend fun report(): JSONObject {
        val today = Day.today(); val s = streakNow(); val td = db.days().get(today)
        val exams = db.exams().list(); val results = db.exams().resultList(); val notes = db.notes().list()
        val pct = { r: List<ExamResult> -> if (r.sumOf { it.maxMarks } > 0) (100 * r.sumOf { it.marks } / r.sumOf { it.maxMarks }).roundToInt() else null }
        return JSONObject().apply {
            put("today", Day.iso(today))
            put("student", JSONObject().put("name", prefs.name).put("class", prefs.grade).put("board", prefs.board).put("goal", prefs.goal))
            put("streak", JSONObject().put("current", s.current).put("best", s.best).put("todayDone", s.todayDone).put("todayMinutes", td?.minutes ?: 0).put("todayCards", td?.cards ?: 0).put("dailyGoalMin", prefs.dailyGoalMin))
            put("flashcardsDue", db.cards().dueNow(today)); put("flashcardsTotal", db.cards().list().size)
            put("upcomingExams", JSONArray().apply { exams.filter { it.date >= today }.sortedBy { it.date }.take(6).forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("date", Day.iso(it.date)).put("daysLeft", it.date - today).put("subjects", it.subjects)) } })
            put("pastExams", JSONArray().apply { exams.filter { it.date < today }.sortedByDescending { it.date }.take(6).forEach { e -> val r = results.filter { it.examId == e.id }; put(JSONObject().put("id", e.id).put("name", e.name).put("date", Day.iso(e.date)).put("percent", pct(r) ?: JSONObject.NULL).put("subjects", JSONArray().apply { r.groupBy { it.subject.lowercase() }.values.forEach { g -> put(JSONObject().put("subject", g[0].subject).put("percent", pct(g))) } })) } })
            put("weakChapters", JSONArray().apply { weak().take(10).forEach { put(JSONObject().put("subject", it.subject).put("chapter", it.chapter).put("percent", it.pct.roundToInt())) } })
            put("notes", JSONObject().put("total", notes.size).put("bySubject", JSONObject().apply { notes.groupBy { it.subject.ifBlank { "General" } }.forEach { (k, v) -> put(k, v.size) } }).put("recent", JSONArray().apply { notes.sortedByDescending { it.updated }.take(8).forEach { put(JSONObject().put("id", it.id).put("title", if (it.locked) "(locked)" else it.title).put("subject", it.subject).put("chapter", it.chapter)) } }))
            put("openPenalties", JSONArray().apply { db.penalties().openList().forEach { put(JSONObject().put("id", it.id).put("task", it.task).put("progress", progress(it)).put("target", it.target).put("dueInHours", (it.due - System.currentTimeMillis()) / 3600_000)) } })
            put("last7days", JSONArray().apply { db.days().list().filter { it.day > today - 7 }.forEach { put(JSONObject().put("date", Day.iso(it.day)).put("minutes", it.minutes).put("cards", it.cards).put("notes", it.notes)) } })
            put("currentScreen", AppState.screen.value)
        }
    }

    fun launch(block: suspend () -> Unit) = scope.launch { block() }
}

/** What the student is looking at right now (the teacher sees it too). */
object AppState {
    val screen = kotlinx.coroutines.flow.MutableStateFlow("home")
    @Volatile var unlockedUntil: Long = 0
    fun unlocked() = System.currentTimeMillis() < unlockedUntil
}
