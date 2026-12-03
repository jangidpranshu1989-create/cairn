package app.cairn.study.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cairn.study.data.Attachment
import app.cairn.study.data.Note
import app.cairn.study.data.Repo
import app.cairn.study.service.Pomodoro
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Split-screen focus: reference (PDF/image) on top, quick notes below, Pomodoro bar on top. */
@Composable
fun FocusScreen(nav: Nav, noteId: Long, arg: String) {
    val ctx = LocalContext.current; val p = P; val scope = rememberCoroutineScope(); val db = Repo.db
    val atts by db.attachments().all().collectAsState(initial = emptyList())
    val refs = atts.filter { it.kind == "pdf" || it.kind == "image" || it.kind == "canvas" }
    var refId by remember { mutableLongStateOf(arg.removePrefix("att:").toLongOrNull() ?: 0L) }
    val ref: Attachment? = refs.firstOrNull { it.id == refId }
    var split by remember { mutableFloatStateOf(0.55f) }
    var nid by remember { mutableLongStateOf(noteId) }
    var note by remember { mutableStateOf<Note?>(null) }
    var text by remember { mutableStateOf("") }
    var dirty by remember { mutableStateOf(false) }
    val st by Pomodoro.state.collectAsState()
    val now by Pomodoro.now.collectAsState()

    LaunchedEffect(noteId) {
        if (nid > 0) db.notes().get(nid)?.let { note = it; text = it.body }
    }
    LaunchedEffect(text) {
        if (!dirty) return@LaunchedEffect
        delay(700)
        val base = note ?: Note(title = "Focus notes ${java.time.LocalDate.now()}", subject = st.subject, chapter = "")
        val id = Repo.saveNote(base.copy(body = text, title = base.title.ifBlank { "Focus notes" }))
        if (nid == 0L) { nid = id; note = db.notes().get(id) } else note = note?.copy(body = text)
        dirty = false
    }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> uri?.let { scope.launch { Repo.importUri(it, "pdf", nid.takeIf { it > 0 })?.let { a -> refId = a.id } } } }
    val pickImg = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? -> uri?.let { scope.launch { Repo.importUri(it, "image", nid.takeIf { it > 0 })?.let { a -> refId = a.id } } } }

    Column(Modifier.fillMaxSize().imePadding()) {
        // Pomodoro bar
        val rem = if (st.running) (st.endsAt - now).coerceAtLeast(0) else st.paused
        val active = st.running || st.paused > 0
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 10.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Icons.Rounded.Close, "Exit focus", { nav.back() })
            Ring(if (active) 1f - rem / (st.total * 60_000f) else 0f, Modifier.size(46.dp), color = if (st.onBreak) p.ok else p.flame, stroke = 4.dp) {
                Text(if (active) "%d:%02d".format(rem / 60000, (rem / 1000) % 60) else "${Repo.prefs.pomodoro}", style = MaterialTheme.typography.labelMedium, color = p.text)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(if (!active) "Focus mode" else if (st.onBreak) "Break" else "Deep work", style = MaterialTheme.typography.titleSmall, color = p.text)
                Text("Sessions today: ${st.sessions}${if (st.subject.isNotBlank()) " • ${st.subject}" else ""}", style = MaterialTheme.typography.labelSmall, color = p.muted)
            }
            when {
                st.running -> { IconBtn(Icons.Rounded.Pause, "Pause", { Pomodoro.pause(ctx) }, bg = p.surface2); IconBtn(Icons.Rounded.Stop, "Stop", { Pomodoro.stop(ctx) }) }
                st.paused > 0 -> { IconBtn(Icons.Rounded.PlayArrow, "Resume", { Pomodoro.resume(ctx) }, bg = p.surface2); IconBtn(Icons.Rounded.Stop, "Stop", { Pomodoro.stop(ctx) }) }
                else -> {
                    IconBtn(Icons.Rounded.Coffee, "Break", { Pomodoro.start(ctx, Repo.prefs.shortBreak, onBreak = true) })
                    IconBtn(Icons.Rounded.PlayArrow, "Start", { Pomodoro.start(ctx, Repo.prefs.pomodoro, note?.subject ?: ref?.subject.orEmpty()) }, tint = p.bg, bg = p.flame)
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val total = constraints.maxHeight.toFloat()
            Column(Modifier.fillMaxSize()) {
                // Reference pane
                Box(Modifier.fillMaxWidth().weight(split).padding(horizontal = 10.dp).clip(RoundedCornerShape(20.dp)).background(p.surface)) {
                    if (ref != null) AttachmentView(ref, Modifier.fillMaxSize())
                    else Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Pick a reference", style = MaterialTheme.typography.titleMedium, color = p.text)
                        Text("PDF chapter, textbook photo or a canvas — it stays on top while you write below.", style = MaterialTheme.typography.bodySmall, color = p.muted, modifier = Modifier.padding(vertical = 8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GhostButton("PDF", icon = Icons.Rounded.PictureAsPdf) { pickPdf.launch(arrayOf("application/pdf")) }
                            GhostButton("Image", icon = Icons.Rounded.Image) { pickImg.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        }
                    }
                }
                if (refs.isNotEmpty()) LazyRow(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { Pill("+ PDF") { pickPdf.launch(arrayOf("application/pdf")) } }
                    item { Pill("+ Image") { pickImg.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }
                    items(refs.take(30), key = { it.id }) { a -> Pill(a.name.take(22), selected = a.id == refId, icon = if (a.kind == "pdf") Icons.Rounded.PictureAsPdf else Icons.Rounded.Image) { refId = a.id } }
                }
                // Drag handle
                Box(Modifier.fillMaxWidth().height(18.dp).pointerInput(total) {
                    detectVerticalDragGestures { _, d -> split = (split + d / total).coerceIn(0.2f, 0.8f) }
                }, contentAlignment = Alignment.Center) { Box(Modifier.width(44.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(p.edge)) }
                // Notes pane
                Column(Modifier.fillMaxWidth().weight(1f - split).padding(start = 10.dp, end = 10.dp, bottom = 10.dp).clip(RoundedCornerShape(20.dp)).background(p.surface).padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(note?.title ?: "Quick notes", style = MaterialTheme.typography.labelLarge, color = p.muted, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (dirty) Text("saving…", style = MaterialTheme.typography.labelSmall, color = p.faint)
                        if (nid > 0) IconBtn(Icons.Rounded.OpenInNew, "Open note", { nav.go("note", nid) }, size = 32.dp, tint = p.muted)
                    }
                    BasicTextField(text, { text = it; dirty = true }, Modifier.fillMaxSize().padding(top = 6.dp),
                        textStyle = TextStyle(color = p.text, fontSize = 15.sp, lineHeight = 22.sp), cursorBrush = SolidColor(p.accent),
                        decorationBox = { inner -> if (text.isEmpty()) Text("Type key points… Markdown, $\\LaTeX$, [[links]] all work.", color = p.faint, fontSize = 15.sp); inner() })
                }
            }
        }
    }
}
