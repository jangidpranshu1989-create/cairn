package app.cairn.study.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TrendingDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cairn.study.data.Day
import app.cairn.study.data.ExamResult
import app.cairn.study.data.Note
import app.cairn.study.data.Repo
import app.cairn.study.data.Weak
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SearchBox(q: String, onQ: (String) -> Unit, hint: String, modifier: Modifier = Modifier, focus: Boolean = false) {
    val p = P; val fr = remember { FocusRequester() }
    LaunchedEffect(focus) { if (focus) runCatching { fr.requestFocus() } }
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface2).border(1.dp, p.line, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Search, null, tint = p.muted, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (q.isEmpty()) Text(hint, color = p.faint, style = MaterialTheme.typography.bodyLarge)
            BasicTextField(q, onQ, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = p.text), cursorBrush = SolidColor(p.accent), modifier = Modifier.fillMaxWidth().focusRequester(fr))
        }
        if (q.isNotEmpty()) IconBtn(Icons.Rounded.Close, "Clear", { onQ("") }, tint = p.muted, size = 28.dp)
    }
}

@Composable
fun NotesScreen(nav: Nav, act: MainActivity) {
    val db = Repo.db; val p = P; val scope = rememberCoroutineScope()
    val notes by db.notes().all().collectAsState(initial = emptyList())
    val subjects by db.notes().subjects().collectAsState(initial = emptyList())
    val chapterScores by db.exams().chapterScores().collectAsState(initial = emptyList())
    val weak = remember(chapterScores) { chapterScores.filter { it.pct < Repo.prefs.weakBelow }.map { Weak(it.subject, it.chapter, it.pct) } }
    var subject by remember { mutableStateOf<String?>(null) }
    var weakOnly by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<Note>?>(null) }
    var menu by remember { mutableStateOf<Note?>(null) }
    LaunchedEffect(q) { if (q.isBlank()) hits = null else { delay(120); hits = Repo.search(q).first } }
    val shown = (hits ?: notes).filter { (subject == null || it.subject.equals(subject, true)) && (!weakOnly || Repo.weakFor(it, weak) != null) }

    Column(Modifier.fillMaxSize()) {
        TopBar("Notes", subtitle = "${notes.size} notes • ${subjects.size} subjects")
        Column(Modifier.padding(horizontal = 16.dp)) {
            SearchBox(q, { q = it }, "Search all notes (instant)")
            Spacer(Modifier.height(10.dp))
        }
        LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Pill("All", selected = subject == null && !weakOnly) { subject = null; weakOnly = false } }
            if (weak.isNotEmpty()) item { Pill("Weak topics", selected = weakOnly, color = p.err, icon = Icons.Rounded.TrendingDown) { weakOnly = !weakOnly } }
            items(subjects) { s -> Pill("${s.subject} · ${s.n}", selected = subject == s.subject) { subject = if (subject == s.subject) null else s.subject } }
        }
        Spacer(Modifier.height(8.dp))
        if (shown.isEmpty()) Empty(Icons.Rounded.Description, if (q.isBlank()) "No notes yet" else "Nothing found", if (q.isBlank()) "Tap + in the dock to write your first note." else "Try other words.", action = if (q.isBlank()) "New note" else null, onAction = { scope.launch { nav.go("note", Repo.saveNote(Note())) } })
        LazyColumn(contentPadding = ContentPad, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { it.id }) { n -> NoteRow(n, Repo.weakFor(n, weak), q, onClick = { nav.go("note", n.id) }, onLong = { menu = n }) }
        }
    }
    menu?.let { n ->
        FormDialog(n.title.ifBlank { "Note" }, ok = "Close", onDismiss = { menu = null }, onOk = { menu = null }) {
            GhostButton(if (n.pinned) "Unpin" else "Pin to top", Modifier.fillMaxWidth()) { scope.launch { db.notes().update(n.copy(pinned = !n.pinned)); menu = null } }
            GhostButton(if (n.locked) "Remove fingerprint lock" else "Lock with fingerprint", Modifier.fillMaxWidth()) { scope.launch { if (act.unlock()) db.notes().update(n.copy(locked = !n.locked)); menu = null } }
            GhostButton("Delete", Modifier.fillMaxWidth()) { scope.launch { if (!n.locked || act.unlock()) Repo.deleteNote(n); menu = null } }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteRow(n: Note, weak: Weak?, q: String = "", onClick: () -> Unit, onLong: () -> Unit = {}) {
    val p = P
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface).border(1.dp, if (weak != null) p.err.copy(alpha = 0.45f) else p.line, RoundedCornerShape(20.dp))
        .combinedClickable(onClick = onClick, onLongClick = onLong).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (n.pinned) { Icon(Icons.Rounded.PushPin, null, tint = p.accent, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(5.dp)) }
            if (n.locked) { Icon(Icons.Rounded.Lock, null, tint = p.warn, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(5.dp)) }
            Text(n.title.ifBlank { "Untitled" }, style = MaterialTheme.typography.titleSmall, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(Day.short(Day.of(n.updated)), style = MaterialTheme.typography.labelSmall, color = p.faint)
        }
        val preview = if (n.locked) "Locked note" else snippet(n.body, q)
        if (preview.isNotBlank()) Text(preview, style = MaterialTheme.typography.bodySmall, color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        if (n.subject.isNotBlank() || n.chapter.isNotBlank() || weak != null) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (n.subject.isNotBlank()) Tag(n.subject, p.accent)
            if (n.chapter.isNotBlank()) Tag(n.chapter, p.muted)
            if (weak != null) Tag("Weak ${weak.pct.toInt()}%", p.err)
        }
    }
}

@Composable
fun Tag(t: String, c: androidx.compose.ui.graphics.Color) {
    Text(t, style = MaterialTheme.typography.labelSmall, color = c, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(c.copy(alpha = 0.12f)).padding(horizontal = 7.dp, vertical = 3.dp))
}

fun snippet(body: String, q: String): String {
    val clean = body.lines().filter { !it.trim().startsWith("# ") }.joinToString(" ").replace(Regex("[#*`>\\[\\]$]"), "").replace(Regex("\\s+"), " ").trim()
    val w = q.trim().split(" ").firstOrNull { it.isNotBlank() } ?: return clean.take(160)
    val i = clean.indexOf(w, ignoreCase = true); if (i < 0) return clean.take(160)
    return (if (i > 40) "…" else "") + clean.substring((i - 40).coerceAtLeast(0)).take(160)
}

/** Global instant search: notes + exam logs (FTS4). */
@Composable
fun SearchScreen(nav: Nav, initial: String) {
    val p = P
    var q by remember { mutableStateOf(initial) }
    var ms by remember { mutableStateOf(0L) }
    val res by produceState(initialValue = emptyList<Note>() to emptyList<ExamResult>(), q) {
        val t = System.nanoTime(); value = Repo.search(q); ms = (System.nanoTime() - t) / 1_000_000
    }
    val exams by Repo.db.exams().all().collectAsState(initial = emptyList())
    Column(Modifier.fillMaxSize()) {
        TopBar("Search", onBack = { nav.back() }, subtitle = if (q.isNotBlank()) "${res.first.size + res.second.size} results in $ms ms" else "Notes and exam logs")
        Column(Modifier.padding(horizontal = 16.dp)) { SearchBox(q, { q = it }, "Type anything…", focus = true) }
        LazyColumn(contentPadding = ContentPad, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (res.first.isNotEmpty()) item { Section("Notes") }
            items(res.first, key = { "n" + it.id }) { n -> NoteRow(n, null, q, onClick = { nav.go("note", n.id) }) }
            if (res.second.isNotEmpty()) item { Section("Exam logs") }
            items(res.second, key = { "r" + it.id }) { r ->
                val e = exams.firstOrNull { it.id == r.examId }
                Card(Modifier.fillMaxWidth(), onClick = { nav.go("exam", r.examId) }, pad = 14.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${r.subject}${if (r.chapter.isNotBlank()) " · ${r.chapter}" else ""}", style = MaterialTheme.typography.titleSmall, color = p.text)
                            Text(e?.name ?: "Exam", style = MaterialTheme.typography.bodySmall, color = p.muted)
                        }
                        val pct = if (r.maxMarks > 0) 100 * r.marks / r.maxMarks else 0.0
                        Text("${fmt(r.marks)}/${fmt(r.maxMarks)}", style = MaterialTheme.typography.titleSmall, color = pctColor(pct, p))
                    }
                }
            }
        }
    }
}

fun fmt(d: Double) = if (d % 1.0 == 0.0) d.toLong().toString() else "%.1f".format(d)
