package app.cairn.study.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cairn.study.data.Day
import app.cairn.study.data.Flashcard
import app.cairn.study.data.Note
import app.cairn.study.data.Repo
import kotlinx.coroutines.launch

@Composable
fun ReviewScreen(nav: Nav, arg: String) {
    val db = Repo.db; val p = P; val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(arg == "new") }
    var queue by remember { mutableStateOf<List<Flashcard>?>(null) }
    var done by remember { mutableIntStateOf(0) }
    var flipped by remember { mutableStateOf(false) }
    val all by db.cards().all().collectAsState(initial = emptyList())
    val nextExam by db.exams().next(Day.today()).collectAsState(initial = null)
    val noteId = arg.removePrefix("note:").toLongOrNull()

    LaunchedEffect(arg) {
        queue = if (noteId != null) db.cards().list().filter { it.noteId == noteId }.shuffled()
        else { val w = Repo.weak(); db.cards().due(Day.today()).sortedBy { c -> if (w.any { it.chapter.equals(c.chapter, true) && c.chapter.isNotBlank() }) 0 else 1 } }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Flashcards", onBack = { nav.back() }, subtitle = nextExam?.let { "Exam-aware: ${it.name} in ${it.date - Day.today()} days" } ?: "Spaced repetition") {
            IconBtn(Icons.Rounded.Add, "Add card", { adding = true })
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Review ${queue?.size?.minus(done)?.coerceAtLeast(0) ?: ""}", selected = tab == 0) { tab = 0 }
            Pill("All cards ${all.size}", selected = tab == 1) { tab = 1 }
        }
        if (tab == 0) {
            val q = queue
            val card = q?.getOrNull(done)
            if (q == null) Spacer(Modifier.height(1.dp))
            else if (card == null) Empty(Icons.Rounded.Celebration, if (done > 0) "Session complete" else "Nothing due", if (done > 0) "$done cards reviewed. Streak updated." else "Select a line in a note and tap Flashcard to make cards.", action = "Back home", onAction = { nav.go("home") })
            else {
                val rot by animateFloatAsState(if (flipped) 180f else 0f, tween(380), label = "flip")
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    Bar(done / q.size.toFloat(), Modifier.fillMaxWidth(), p.violet)
                    Text("${done + 1} / ${q.size}${if (card.subject.isNotBlank()) " • ${card.subject}" else ""}${if (card.chapter.isNotBlank()) " · ${card.chapter}" else ""}", style = MaterialTheme.typography.labelMedium, color = p.muted, modifier = Modifier.padding(vertical = 8.dp))
                    Box(Modifier.weight(1f).fillMaxWidth().graphicsLayer { rotationY = rot; cameraDistance = 14 * density }.clip(RoundedCornerShape(28.dp))
                        .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(p.surface2, p.surface))).border(1.dp, p.edge, RoundedCornerShape(28.dp)).clickable { flipped = !flipped }.padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(Modifier.fillMaxWidth().graphicsLayer { rotationY = if (rot > 90f) 180f else 0f }.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (rot > 90f) "ANSWER" else "QUESTION", style = MaterialTheme.typography.labelSmall, color = if (rot > 90f) p.ok else p.accent)
                            Spacer(Modifier.height(12.dp))
                            val txt = if (rot > 90f) card.back.ifBlank { "(no answer — edit this card)" } else card.front
                            if (txt.contains('$') || txt.contains("\\(")) MdView(txt, Modifier.fillMaxWidth(), wrap = true)
                            else Text(txt, style = MaterialTheme.typography.headlineSmall, color = p.text, textAlign = TextAlign.Center)
                            if (rot <= 90f) { Spacer(Modifier.height(18.dp)); Text("Tap to reveal", style = MaterialTheme.typography.bodySmall, color = p.faint) }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    if (flipped) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(Triple(0, "Again", p.err), Triple(3, "Hard", p.warn), Triple(4, "Good", p.accent), Triple(5, "Easy", p.ok)).forEach { (g, label, c) ->
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(c.copy(alpha = 0.16f)).border(1.dp, c.copy(alpha = 0.4f), RoundedCornerShape(16.dp)).clickable {
                                scope.launch {
                                    Repo.review(card, g); flipped = false
                                    if (g == 0) queue = q + card.copy() // see it again this session
                                    done++
                                }
                            }.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(label, style = MaterialTheme.typography.labelLarge, color = c)
                                Text(when (g) { 0 -> "now"; 3 -> "${maxOf(1, (card.interval * 0.8 * card.ease).toInt())}d"; 4 -> "${if (card.reps == 0) 1 else maxOf(card.interval + 1, (card.interval * card.ease).toInt())}d"; else -> "${if (card.reps == 0) 4 else maxOf(card.interval + 2, (card.interval * card.ease * 1.3).toInt())}d" }, style = MaterialTheme.typography.labelSmall, color = p.muted)
                            }
                        }
                    } else PrimaryButton("Show answer", Modifier.fillMaxWidth(), color = p.violet) { flipped = true }
                    Spacer(Modifier.height(90.dp))
                }
            }
        } else {
            val notes by produceState(initialValue = emptyMap<Long, String>(), all) { value = db.notes().titles().associate { it.id to it.title } }
            LazyColumn(contentPadding = ContentPad, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (all.isEmpty()) item { Empty(Icons.Rounded.Style, "No cards yet", "In any note, select a line and tap the Flashcard button.") }
                items(all, key = { it.id }) { c ->
                    Card(Modifier.fillMaxWidth(), pad = 14.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(c.front, style = MaterialTheme.typography.titleSmall, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(c.back, style = MaterialTheme.typography.bodySmall, color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text("Due ${if (c.due <= Day.today()) "now" else Day.short(c.due)} • ${c.reps} reps${c.noteId?.let { notes[it] }?.let { " • $it" } ?: ""}", style = MaterialTheme.typography.labelSmall, color = p.faint, modifier = Modifier.padding(top = 4.dp))
                            }
                            IconBtn(Icons.Rounded.Delete, "Delete", { scope.launch { db.cards().delete(c) } }, tint = p.muted, size = 34.dp)
                        }
                    }
                }
            }
        }
    }
    if (adding) {
        var f by remember { mutableStateOf("") }; var b by remember { mutableStateOf("") }; var s by remember { mutableStateOf("") }; var ch by remember { mutableStateOf("") }
        FormDialog("New flashcard", onDismiss = { adding = false }, onOk = {
            if (f.isNotBlank()) scope.launch { Repo.addCard(f, b, Note(subject = s, chapter = ch)); adding = false; queue = (queue ?: emptyList()) + db.cards().due(Day.today()).filter { c -> queue?.none { it.id == c.id } != false } }
        }) {
            Field(f, { f = it }, "Front (question)", singleLine = false); Field(b, { b = it }, "Back (answer)", singleLine = false, minLines = 2)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Field(s, { s = it }, "Subject", Modifier.weight(1f)); Field(ch, { ch = it }, "Chapter", Modifier.weight(1f)) }
        }
    }
}
