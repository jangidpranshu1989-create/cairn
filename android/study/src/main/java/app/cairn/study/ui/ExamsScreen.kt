package app.cairn.study.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.TrendingDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cairn.study.data.AppState
import app.cairn.study.data.Day
import app.cairn.study.data.Exam
import app.cairn.study.data.ExamResult
import app.cairn.study.data.Repo
import app.cairn.study.widget.Widgets
import kotlinx.coroutines.launch

@Composable
fun ExamLockGate(act: MainActivity, nav: Nav, content: @Composable () -> Unit) {
    var ok by remember { mutableStateOf(!Repo.prefs.lockExams || AppState.unlocked()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { if (!ok) ok = act.unlock("Unlock your marks") }
    if (ok) content() else Column(Modifier.fillMaxSize()) {
        TopBar("Exams", onBack = { nav.back() })
        Empty(Icons.Rounded.Lock, "Marks are locked", "Use your fingerprint to see exam scores.", action = "Unlock", onAction = { scope.launch { ok = act.unlock("Unlock your marks") } })
    }
}

@Composable
fun ExamsScreen(nav: Nav, act: MainActivity, arg: String) = ExamLockGate(act, nav) {
    val db = Repo.db; val p = P; val scope = rememberCoroutineScope(); val today = Day.today()
    val exams by db.exams().all().collectAsState(initial = emptyList())
    val scores by db.exams().examScores().collectAsState(initial = emptyList())
    val subjects by db.exams().subjectScores().collectAsState(initial = emptyList())
    val chapters by db.exams().chapterScores().collectAsState(initial = emptyList())
    var adding by remember { mutableStateOf(arg == "new") }
    val byId = scores.associate { it.examId to it.pct }
    val upcoming = exams.filter { it.date >= today }.sortedBy { it.date }
    val past = exams.filter { it.date < today || byId.containsKey(it.id) }.filter { it !in upcoming || byId.containsKey(it.id) }.sortedByDescending { it.date }
    val weak = chapters.filter { it.pct < Repo.prefs.weakBelow }

    Column(Modifier.fillMaxSize()) {
        TopBar("Exams", subtitle = "Report cards, marks & weak topics") { IconBtn(Icons.Rounded.Add, "Add exam", { adding = true }, bg = P.surface2) }
        LazyColumn(contentPadding = ContentPad) {
            if (exams.isEmpty()) item { Empty(Icons.Rounded.School, "No exams yet", "Add your next exam date and past report cards. Low chapters become revision priorities.", action = "Add exam", onAction = { adding = true }) }
            if (upcoming.isNotEmpty()) {
                item { Section("Upcoming") }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(upcoming, key = { it.id }) { e ->
                            val d = e.date - today
                            GlowCard(Modifier.width(200.dp), a = p.accent.copy(alpha = 0.25f), b = p.surface, onClick = { nav.go("exam", e.id) }) {
                                Text(if (d == 0L) "TODAY" else "$d days", style = MaterialTheme.typography.headlineSmall, color = if (d <= 7) p.flame else p.accent)
                                Text(e.name, style = MaterialTheme.typography.titleSmall, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(Day.label(e.date) + if (e.subjects.isNotBlank()) " • ${e.subjects}" else "", style = MaterialTheme.typography.bodySmall, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            val trend = past.filter { byId.containsKey(it.id) }.sortedBy { it.date }
            if (trend.size >= 2) item {
                Section("Score trend")
                Card(Modifier.fillMaxWidth()) {
                    val pts = trend.map { byId[it.id]!!.toFloat() }
                    val accent = p.accent; val grid = p.line
                    Canvas(Modifier.fillMaxWidth().height(140.dp)) {
                        for (g in 0..4) { val y = size.height * g / 4f; drawLine(grid, Offset(0f, y), Offset(size.width, y), 1f) }
                        val path = Path()
                        pts.forEachIndexed { i, v -> val x = size.width * i / (pts.size - 1); val y = size.height * (1 - v / 100f); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
                        drawPath(path, accent, style = Stroke(5f, cap = StrokeCap.Round))
                        pts.forEachIndexed { i, v -> drawCircle(accent, 8f, Offset(size.width * i / (pts.size - 1), size.height * (1 - v / 100f))) }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(trend.first().name, style = MaterialTheme.typography.labelSmall, color = p.muted); Text(trend.last().name + " • ${pts.last().toInt()}%", style = MaterialTheme.typography.labelSmall, color = p.text)
                    }
                }
            }
            if (subjects.isNotEmpty()) item {
                Section("Subjects")
                Card(Modifier.fillMaxWidth()) {
                    subjects.forEach { s ->
                        Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(s.subject, style = MaterialTheme.typography.bodyMedium, color = p.text, modifier = Modifier.width(110.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Bar((s.pct / 100).toFloat(), Modifier.weight(1f), pctColor(s.pct, p))
                            Text("${s.pct.toInt()}%", style = MaterialTheme.typography.labelMedium, color = pctColor(s.pct, p), modifier = Modifier.width(48.dp).padding(start = 8.dp))
                        }
                    }
                }
            }
            if (weak.isNotEmpty()) {
                item { Section("Weak chapters (below ${Repo.prefs.weakBelow}%)", action = "Plan with Guru", onAction = { TeacherDraft.text = "Mere weak chapters dekho aur next exam tak ka day-wise revision plan banao, reminders bhi set karo."; nav.go("teacher") }) }
                items(weak, key = { "w" + it.subject + it.chapter }) { w ->
                    Card(Modifier.fillMaxWidth().padding(bottom = 8.dp), onClick = { nav.go("search", arg = w.chapter) }, pad = 14.dp, border = p.err.copy(alpha = 0.35f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.TrendingDown, null, tint = p.err); Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(w.chapter, style = MaterialTheme.typography.titleSmall, color = p.text)
                                Text("${w.subject} • ${w.n} test(s) • tap for linked notes", style = MaterialTheme.typography.bodySmall, color = p.muted)
                            }
                            Text("${w.pct.toInt()}%", style = MaterialTheme.typography.titleMedium, color = p.err)
                        }
                    }
                }
            }
            if (past.isNotEmpty()) {
                item { Section("Report cards") }
                items(past, key = { "p" + it.id }) { e ->
                    val pct = byId[e.id]
                    Card(Modifier.fillMaxWidth().padding(bottom = 8.dp), onClick = { nav.go("exam", e.id) }, pad = 14.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Ring(((pct ?: 0.0) / 100).toFloat(), Modifier.size(48.dp), color = pctColor(pct ?: 0.0, p), stroke = 5.dp) { Text(pct?.let { "${it.toInt()}" } ?: "—", style = MaterialTheme.typography.labelLarge, color = p.text) }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(e.name, style = MaterialTheme.typography.titleSmall, color = p.text)
                                Text("${e.kind} • ${Day.label(e.date)}", style = MaterialTheme.typography.bodySmall, color = p.muted)
                            }
                            if (pct != null) Text(grade(pct), style = MaterialTheme.typography.titleMedium, color = pctColor(pct, p))
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.height(10.dp))
                GhostButton("Ask Guru to analyse my marks", Modifier.fillMaxWidth(), icon = Icons.Rounded.AutoAwesome) { TeacherDraft.text = "Meri saari exam performance analyse karo: kahan marks gir rahe hain, kyun, aur kya karun?"; nav.go("teacher") }
            }
        }
    }
    if (adding) ExamDialog(null, onDismiss = { adding = false }) { e -> scope.launch { val id = db.exams().insert(e); Widgets.refresh(Repo.ctx); adding = false; nav.go("exam", id) } }
}

fun grade(pct: Double) = when { pct >= 91 -> "A1"; pct >= 81 -> "A2"; pct >= 71 -> "B1"; pct >= 61 -> "B2"; pct >= 51 -> "C1"; pct >= 41 -> "C2"; pct >= 33 -> "D"; else -> "E" }

@Composable
fun ExamDialog(e: Exam?, onDismiss: () -> Unit, onSave: (Exam) -> Unit) {
    var name by remember { mutableStateOf(e?.name ?: "") }
    var date by remember { mutableStateOf(e?.let { Day.iso(it.date) } ?: Day.iso(Day.today() + 14)) }
    var subjects by remember { mutableStateOf(e?.subjects ?: "") }
    var kind by remember { mutableStateOf(e?.kind ?: "Unit Test") }
    FormDialog(if (e == null) "Add exam" else "Edit exam", onDismiss = onDismiss, onOk = {
        val d = Day.parse(date); if (name.isBlank() || d == null) toast("Name and date (YYYY-MM-DD) needed") else onSave((e ?: Exam(name = name, date = d)).copy(name = name.trim(), date = d, subjects = subjects.trim(), kind = kind))
    }) {
        Field(name, { name = it }, "Exam name (e.g. Pre-Board 1)")
        Field(date, { date = it }, "Date (YYYY-MM-DD)")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(listOf("Unit Test", "Half-Yearly", "Pre-Board", "Board", "Mock", "Olympiad")) { k -> Pill(k, selected = kind == k) { kind = k } } }
        Field(subjects, { subjects = it }, "Subjects (comma separated)")
    }
}

@Composable
fun ExamDetail(id: Long, nav: Nav, act: MainActivity) = ExamLockGate(act, nav) {
    val db = Repo.db; val p = P; val scope = rememberCoroutineScope()
    val exams by db.exams().all().collectAsState(initial = emptyList())
    val e = exams.firstOrNull { it.id == id }
    val results by db.exams().results(id).collectAsState(initial = emptyList())
    var add by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    var del by remember { mutableStateOf(false) }
    if (e == null) { Column { TopBar("Exam", onBack = { nav.back() }) }; return@ExamLockGate }
    val total = results.sumOf { it.marks }; val max = results.sumOf { it.maxMarks }; val pct = if (max > 0) 100 * total / max else null
    val today = Day.today()

    Column(Modifier.fillMaxSize()) {
        TopBar(e.name, onBack = { nav.back() }, subtitle = "${e.kind} • ${Day.label(e.date)}") {
            IconBtn(Icons.Rounded.Event, "Edit", { edit = true }); IconBtn(Icons.Rounded.Delete, "Delete", { del = true })
        }
        LazyColumn(contentPadding = ContentPad) {
            item {
                GlowCard(Modifier.fillMaxWidth(), a = pctColor(pct ?: 50.0, p).copy(alpha = 0.22f), b = p.surface) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Ring(((pct ?: 0.0) / 100).toFloat(), Modifier.size(84.dp), color = pctColor(pct ?: 0.0, p), stroke = 8.dp) { Text(pct?.let { "${"%.1f".format(it)}%" } ?: "—", style = MaterialTheme.typography.titleMedium, color = p.text) }
                        Spacer(Modifier.width(16.dp))
                        Column {
                            if (e.date >= today && results.isEmpty()) Text("${e.date - today} days to go", style = MaterialTheme.typography.headlineSmall, color = p.text)
                            else Text("${fmt(total)} / ${fmt(max)}", style = MaterialTheme.typography.headlineSmall, color = p.text)
                            Text(pct?.let { "Grade ${grade(it)}" } ?: "Add marks after the exam", style = MaterialTheme.typography.bodyMedium, color = p.muted)
                            if (e.subjects.isNotBlank()) Text(e.subjects, style = MaterialTheme.typography.bodySmall, color = p.faint)
                        }
                    }
                }
            }
            item { Section("Marks", action = "Add", onAction = { add = true }) }
            if (results.isEmpty()) item { Card(Modifier.fillMaxWidth()) { Text("Subject-wise (and chapter-wise) marks daalo. Chapter likhoge to weak-topic analytics us chapter ke notes ko highlight karega.", style = MaterialTheme.typography.bodyMedium, color = p.muted) } }
            items(results, key = { it.id }) { r ->
                val rp = if (r.maxMarks > 0) 100 * r.marks / r.maxMarks else 0.0
                Card(Modifier.fillMaxWidth().padding(bottom = 8.dp), pad = 14.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.subject, style = MaterialTheme.typography.titleSmall, color = p.text)
                            if (r.chapter.isNotBlank()) Text(r.chapter, style = MaterialTheme.typography.bodySmall, color = p.muted)
                            Bar((rp / 100).toFloat(), Modifier.fillMaxWidth().padding(top = 8.dp), pctColor(rp, p))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${fmt(r.marks)}/${fmt(r.maxMarks)}", style = MaterialTheme.typography.titleMedium, color = pctColor(rp, p))
                            Text("${rp.toInt()}%", style = MaterialTheme.typography.labelSmall, color = p.muted)
                        }
                        IconBtn(Icons.Rounded.Delete, "Delete", { scope.launch { db.exams().deleteResult(r) } }, tint = p.faint, size = 32.dp)
                    }
                }
            }
        }
    }
    if (add) ResultDialog(e, onDismiss = { add = false }) { r -> scope.launch { db.exams().insertResult(r) } }
    if (edit) ExamDialog(e, onDismiss = { edit = false }) { u -> scope.launch { db.exams().update(u); edit = false; Widgets.refresh(Repo.ctx) } }
    if (del) Confirm("Delete exam?", "${e.name} and its marks will be removed.", onDismiss = { del = false }) { scope.launch { db.exams().deleteResultsOf(e.id); db.exams().delete(e); nav.back() } }
}

@Composable
fun ResultDialog(e: Exam, onDismiss: () -> Unit, onSave: (ExamResult) -> Unit) {
    var subject by remember { mutableStateOf(e.subjects.split(',').firstOrNull()?.trim().orEmpty()) }
    var chapter by remember { mutableStateOf("") }
    var marks by remember { mutableStateOf("") }
    var max by remember { mutableStateOf("80") }
    var count by remember { mutableStateOf(0) }
    FormDialog("Add marks${if (count > 0) " ($count added)" else ""}", ok = "Add", onDismiss = onDismiss, onOk = {
        val m = marks.toDoubleOrNull(); val mx = max.toDoubleOrNull()
        if (subject.isBlank() || m == null || mx == null || mx <= 0 || m > mx) toast("Check subject and marks")
        else { onSave(ExamResult(examId = e.id, subject = subject.trim(), chapter = chapter.trim(), marks = m, maxMarks = mx)); count++; chapter = ""; marks = "" }
    }) {
        val subs = e.subjects.split(',').map { it.trim() }.filter { it.isNotBlank() }
        if (subs.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(subs) { s -> Pill(s, selected = subject == s) { subject = s } } }
        Field(subject, { subject = it }, "Subject")
        Field(chapter, { chapter = it }, "Chapter (optional, for weak-topic analytics)")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Field(marks, { marks = it }, "Marks", Modifier.weight(1f), number = true); Field(max, { max = it }, "Out of", Modifier.weight(1f), number = true) }
        Text("Tap Add for each line; close when done.", style = MaterialTheme.typography.bodySmall, color = P.muted)
    }
}
