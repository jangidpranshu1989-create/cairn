package app.cairn.study.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Functions
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighlightAlt
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.TrendingDown
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.cairn.study.ai.Groq
import app.cairn.study.bridge.CairnBridge
import app.cairn.study.data.AppState
import app.cairn.study.data.Attachment
import app.cairn.study.data.Note
import app.cairn.study.data.NoteTitle
import app.cairn.study.data.Repo
import app.cairn.study.service.Dictation
import app.cairn.study.service.LectureRecorder
import app.cairn.study.service.Player
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun NoteEditor(id: Long, nav: Nav, act: MainActivity, arg: String) {
    val db = Repo.db; val p = P; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf<Note?>(null) }
    var locked by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf(TextFieldValue("")) }
    var preview by remember { mutableStateOf(false) }
    var dirty by remember { mutableStateOf(false) }
    var meta by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var partial by remember { mutableStateOf("") }
    var recording by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val titles by produceState(initialValue = emptyList<NoteTitle>(), id) { value = db.notes().titles() }
    val atts by db.attachments().forNote(id).collectAsState(initial = emptyList())
    val cards by db.cards().forNote(id).collectAsState(initial = emptyList())
    val chapterScores by db.exams().chapterScores().collectAsState(initial = emptyList())
    val playing by Player.playing.collectAsState()

    LaunchedEffect(id) {
        val n = db.notes().get(id) ?: run { nav.back(); return@LaunchedEffect }
        if (n.locked && !AppState.unlocked()) { locked = true; if (!act.unlock("Unlock “${n.title}”")) { note = n; return@LaunchedEffect } }
        locked = false; note = n; title = n.title; body = TextFieldValue(n.body, TextRange(n.body.length))
        preview = n.body.length > 400 && arg.isBlank()
        AppState.screen.value = "note:${n.id} (${n.title})"
    }
    // Autosave
    LaunchedEffect(title, body.text, dirty) {
        if (!dirty) return@LaunchedEffect
        delay(600); note?.let { n -> val u = n.copy(title = title, body = body.text); Repo.saveNote(u); note = u; dirty = false }
    }
    DisposableEffect(Unit) { onDispose { note?.let { n -> if (dirty || n.title != title) Repo.launch { Repo.saveNote(n.copy(title = title, body = body.text)) } } } }

    fun insert(text: String, cursorBack: Int = 0) {
        val s = body.selection.min; val e = body.selection.max
        val t = body.text.substring(0, s) + text + body.text.substring(e)
        body = TextFieldValue(t, TextRange(s + text.length - cursorBack)); dirty = true
    }
    fun wrap(l: String, r: String = l) {
        val s = body.selection.min; val e = body.selection.max; val sel = body.text.substring(s, e)
        body = TextFieldValue(body.text.substring(0, s) + l + sel + r + body.text.substring(e), if (sel.isEmpty()) TextRange(s + l.length) else TextRange(s, e + l.length + r.length)); dirty = true
    }
    fun linePrefix(prefix: String) {
        val s = body.selection.min; val ls = body.text.lastIndexOf('\n', s - 1) + 1
        body = TextFieldValue(body.text.substring(0, ls) + prefix + body.text.substring(ls), TextRange(s + prefix.length)); dirty = true
    }

    val dict = remember {
        Dictation(ctx, onPartial = { partial = it }, onFinal = { t -> partial = ""; if (t.isNotBlank()) insert((if (body.text.isNotEmpty() && !body.text.endsWith(" ") && !body.text.endsWith("\n")) " " else "") + t) })
    }
    val listening by dict.listening.collectAsState()
    val rec = remember { LectureRecorder(ctx) }
    DisposableEffect(Unit) { onDispose { dict.stop(); if (recording) rec.stop() } }

    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) dict.start(if (Repo.prefs.language == "Hindi") "hi-IN" else "en-IN") }
    val recPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) { rec.start(Repo.attDir()); recording = true } }
    fun startDictation() { if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) dict.start(if (Repo.prefs.language == "Hindi") "hi-IN" else "en-IN") else micPerm.launch(Manifest.permission.RECORD_AUDIO) }
    fun toggleRecord() {
        if (recording) { val f = rec.stop(); recording = false; f?.let { scope.launch { Repo.addFile(it, "audio", id, "Lecture ${java.time.LocalTime.now().withNano(0)}", note?.subject.orEmpty()); toast("Recording saved") } } }
        else if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { rec.start(Repo.attDir()); recording = true } else recPerm.launch(Manifest.permission.RECORD_AUDIO)
    }

    var camFile by remember { mutableStateOf<File?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> camFile?.let { f -> if (ok) scope.launch { Repo.addFile(f, "image", id, "Photo ${java.time.LocalDate.now()}", note?.subject.orEmpty()) } else f.delete() } }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) { val f = File(Repo.attDir(), "cam-${System.currentTimeMillis()}.jpg"); camFile = f; camera.launch(FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)) } }
    fun takePhoto() { camPerm.launch(Manifest.permission.CAMERA) }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris -> scope.launch { uris.forEach { Repo.importUri(it, "image", id, note?.subject.orEmpty()) } } }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> uri?.let { scope.launch { Repo.importUri(it, "pdf", id, note?.subject.orEmpty()) } } }

    LaunchedEffect(note?.id, arg) { if (note != null) when (arg) { "voice" -> startDictation(); "camera" -> takePhoto() } }

    val n = note
    if (n == null || locked) {
        Column(Modifier.fillMaxSize()) {
            TopBar("Locked note", onBack = { nav.back() })
            Empty(Icons.Rounded.Lock, "This note is locked", "Use your fingerprint to open it.", action = "Unlock", onAction = { scope.launch { if (act.unlock()) db.notes().get(id)?.let { m -> locked = false; note = m; title = m.title; body = TextFieldValue(m.body) } } })
        }
        return
    }
    val weak = remember(chapterScores, n.subject, n.chapter, title) { Repo.weakFor(n.copy(title = title), chapterScores.filter { it.pct < Repo.prefs.weakBelow }.map { app.cairn.study.data.Weak(it.subject, it.chapter, it.pct) }) }
    val backlinks by produceState(initialValue = emptyList<Note>(), title, preview) { value = if (title.isBlank()) emptyList() else db.notes().backlinks(title).filter { it.id != id } }

    // [[ autocomplete
    val before = body.text.substring(0, body.selection.min.coerceIn(0, body.text.length))
    val linkQuery = Regex("\\[\\[([^\\]\\n]*)$").find(before)?.groupValues?.get(1)
    val suggestions = if (linkQuery != null) titles.filter { it.id != id && it.title.contains(linkQuery, true) }.take(8) else emptyList()

    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(if (preview) "Preview" else "Edit", onBack = { nav.back() }, subtitle = listOf(n.subject, n.chapter).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Tap ⋮ to set subject & chapter" }) {
            IconBtn(if (preview) Icons.Rounded.Edit else Icons.Rounded.Visibility, "Toggle preview", { preview = !preview })
            Box {
                IconBtn(Icons.Rounded.MoreVert, "More", { menu = true })
                DropdownMenu(menu, { menu = false }, containerColor = p.surface2) {
                    DropdownMenuItem(text = { Text("Subject & chapter") }, leadingIcon = { Icon(Icons.Rounded.Title, null) }, onClick = { menu = false; meta = true })
                    DropdownMenuItem(text = { Text(if (n.pinned) "Unpin" else "Pin") }, leadingIcon = { Icon(Icons.Rounded.PushPin, null) }, onClick = { menu = false; scope.launch { val u = n.copy(pinned = !n.pinned, title = title, body = body.text); db.notes().update(u); note = u } })
                    DropdownMenuItem(text = { Text(if (n.locked) "Remove lock" else "Lock with fingerprint") }, leadingIcon = { Icon(if (n.locked) Icons.Rounded.LockOpen else Icons.Rounded.Lock, null) }, onClick = { menu = false; scope.launch { if (act.unlock()) { val u = n.copy(locked = !n.locked, title = title, body = body.text); db.notes().update(u); note = u } } })
                    DropdownMenuItem(text = { Text("Focus mode with this note") }, leadingIcon = { Icon(Icons.Rounded.Timer, null) }, onClick = { menu = false; nav.go("focus", id) })
                    DropdownMenuItem(text = { Text("Ask Guru about this") }, leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null) }, onClick = { menu = false; TeacherDraft.text = "Mere note \"$title\" (id $id) ko padho aur samjhao, phir 5 flashcards bana do."; nav.go("teacher") })
                    DropdownMenuItem(text = { Text("Share as Markdown") }, leadingIcon = { Icon(Icons.Rounded.Share, null) }, onClick = { menu = false; ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, body.text), "Share")) })
                    DropdownMenuItem(text = { Text("Delete", color = p.err) }, leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = p.err) }, onClick = { menu = false; confirmDelete = true })
                }
            }
        }
        if (weak != null) Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.errSoft).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.TrendingDown, null, tint = p.err, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text("Weak chapter — ${weak.pct.toInt()}% in exams. Revise this note and make flashcards.", style = MaterialTheme.typography.bodySmall, color = p.text)
        }
        BasicTextField(title, { title = it; dirty = true }, textStyle = MaterialTheme.typography.headlineSmall.copy(color = p.text), cursorBrush = SolidColor(p.accent), singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), decorationBox = { inner -> Box { if (title.isEmpty()) Text("Title", style = MaterialTheme.typography.headlineSmall, color = p.faint); inner() } })

        if (atts.isNotEmpty()) LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp)) {
            items(atts, key = { it.id }) { a -> AttachmentChip(a, playing == Repo.file(a).absolutePath, nav, onTranscribe = {
                scope.launch {
                    val key = Repo.prefs.groqKey; if (key.isBlank()) { toast("Add a Groq key in Settings to transcribe"); return@launch }
                    toast("Transcribing…"); runCatching { Groq.transcribe(key, Repo.file(a)) }.onSuccess { t -> body = TextFieldValue(body.text.trimEnd() + "\n\n## Lecture transcript\n" + t, TextRange(body.text.length)); dirty = true; toast("Transcript added") }.onFailure { toast(it.message ?: "Failed") }
                }
            }) }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (preview) {
                Column(Modifier.fillMaxSize()) {
                    MdView(body.text.replaceFirst(Regex("^#\\s+${Regex.escape(title)}\\s*\\n"), ""), Modifier.weight(1f).fillMaxWidth(), titles = titles.map { it.title },
                        onToggle = { i ->
                            var k = 0; var fenced = false
                            val lines = body.text.lines().map { l ->
                                if (l.trimStart().startsWith("```")) fenced = !fenced
                                val m = if (!fenced) Regex("^(\\s*[-*+]\\s+\\[)([ xX])(]\\s)").find(l) else null
                                if (m != null) { val out = if (k == i) l.replaceRange(m.groups[2]!!.range, if (m.groupValues[2] == " ") "x" else " ") else l; k++; out } else l
                            }
                            body = TextFieldValue(lines.joinToString("\n")); dirty = true
                        },
                        onWiki = { t -> scope.launch { nav.go("note", Repo.openOrCreate(t, n.subject)) } },
                        onUrl = { u -> CairnBridge.open(ctx, u) })
                    if (backlinks.isNotEmpty() || cards.isNotEmpty()) Column(Modifier.fillMaxWidth().background(p.surface).padding(horizontal = 16.dp, vertical = 10.dp).navigationBarsPadding()) {
                        if (backlinks.isNotEmpty()) {
                            Text("Linked from ${backlinks.size} note(s)", style = MaterialTheme.typography.labelMedium, color = p.muted)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) { items(backlinks, key = { it.id }) { b -> Pill(b.title, icon = Icons.Rounded.Link) { nav.go("note", b.id) } } }
                        }
                        if (cards.isNotEmpty()) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Style, null, tint = p.violet, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                            Text("${cards.size} flashcards from this note", style = MaterialTheme.typography.labelMedium, color = p.text, modifier = Modifier.weight(1f))
                            Pill("Review") { nav.go("review", arg = "note:$id") }
                        }
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
                    BasicTextField(body, { v -> body = smartEnter(body, v); dirty = true },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = p.text, fontFamily = if (body.text.contains("```")) FontFamily.Default else FontFamily.Default),
                        cursorBrush = SolidColor(p.accent), modifier = Modifier.fillMaxWidth().padding(bottom = 140.dp),
                        decorationBox = { inner -> Box { if (body.text.isEmpty()) Text("Start writing… Markdown, - [ ] tasks, \$x^2\$ math, [[Link]] other notes", style = MaterialTheme.typography.bodyLarge, color = p.faint); inner() } })
                }
                if (listening || partial.isNotBlank()) Row(Modifier.align(Alignment.BottomCenter).padding(12.dp).clip(RoundedCornerShape(16.dp)).background(p.accent).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Mic, null, tint = Color.White); Spacer(Modifier.width(8.dp))
                    Text(partial.ifBlank { "Listening… (offline)" }, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(8.dp)); IconBtn(Icons.Rounded.Stop, "Stop", { dict.stop() }, tint = Color.White, size = 32.dp)
                }
            }
        }

        if (suggestions.isNotEmpty() && !preview) LazyRow(Modifier.fillMaxWidth().background(p.surface2).padding(vertical = 6.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(suggestions, key = { it.id }) { s -> Pill(s.title, icon = Icons.Rounded.Link) {
                val start = body.selection.min - linkQuery!!.length
                val after = body.text.substring(body.selection.min).let { if (it.startsWith("]]")) it.substring(2) else it }
                val t = body.text.substring(0, start) + s.title + "]]" + after
                body = TextFieldValue(t, TextRange(start + s.title.length + 2)); dirty = true
            } }
        }
        if (!preview) Toolbar(recording,
            onAction = { a ->
                when (a) {
                    "h" -> linePrefix("## "); "b" -> wrap("**"); "i" -> wrap("*"); "list" -> linePrefix("- "); "task" -> linePrefix("- [ ] ")
                    "code" -> insert("\n```kotlin\n\n```\n", 5); "math" -> wrap("$"); "block" -> insert("\n$$\n\\frac{a}{b}\n$$\n", 4)
                    "link" -> insert("[[]]", 2); "mark" -> wrap("=="); "quote" -> linePrefix("> "); "table" -> insert("\n| Term | Meaning |\n|---|---|\n|  |  |\n", 6)
                    "card" -> {
                        val sel = body.text.substring(body.selection.min, body.selection.max)
                        val ls = body.text.lastIndexOf('\n', body.selection.min - 1) + 1; val le = body.text.indexOf('\n', body.selection.max).let { if (it < 0) body.text.length else it }
                        val line = body.text.substring(ls, le)
                        val (f, b) = Repo.splitCard(sel.ifBlank { line }, line)
                        if (f.isBlank()) toast("Select a line first") else scope.launch {
                            val nextLine = if (b.isBlank()) body.text.substring(le).trimStart('\n').lineSequence().firstOrNull().orEmpty() else b
                            Repo.addCard(f, nextLine, n.copy(title = title)); toast("Flashcard added: ${f.take(40)}")
                        }
                    }
                    "mic" -> if (listening) dict.stop() else startDictation()
                    "rec" -> toggleRecord()
                    "cam" -> takePhoto()
                    "img" -> pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    "pdf" -> pickPdf.launch(arrayOf("application/pdf"))
                    "canvas" -> nav.go("canvas", 0, "note:$id")
                }
            })
    }

    if (meta) MetaDialog(n, onDismiss = { meta = false }) { s, c, tags -> scope.launch { val u = n.copy(subject = s, chapter = c, tags = tags, title = title, body = body.text); Repo.saveNote(u); note = u; meta = false } }
    if (confirmDelete) Confirm("Delete note?", "“${title.ifBlank { "Untitled" }}” and its attachments will be removed.", onDismiss = { confirmDelete = false }) {
        scope.launch { atts.forEach { Repo.deleteAttachment(it) }; Repo.deleteNote(n); note = null; dirty = false; nav.back() }
    }
}

/** Enter after a list item continues the list ("- ", "- [ ] ", "1. "); Enter on an empty item ends it. */
fun smartEnter(old: TextFieldValue, new: TextFieldValue): TextFieldValue {
    if (new.text.length != old.text.length + 1 || new.selection.collapsed.not()) return new
    val pos = new.selection.start
    if (pos <= 0 || new.text[pos - 1] != '\n') return new
    val ls = new.text.lastIndexOf('\n', pos - 2) + 1
    val prev = new.text.substring(ls, pos - 1)
    val m = Regex("^(\\s*)([-*+]\\s\\[[ xX]]\\s|[-*+]\\s|(\\d+)[.)]\\s)(.*)$").find(prev) ?: return new
    val indent = m.groupValues[1]; val marker = m.groupValues[2]; val content = m.groupValues[4]
    if (content.isBlank()) { val t = new.text.substring(0, ls) + "\n" + new.text.substring(pos); return TextFieldValue(t, TextRange(ls + 1)) }
    val next = when { marker.contains("[") -> marker.replace(Regex("\\[[xX]]"), "[ ]"); m.groupValues[3].isNotEmpty() -> "${m.groupValues[3].toInt() + 1}${marker.trim().last()} "; else -> marker }
    val ins = indent + next
    return TextFieldValue(new.text.substring(0, pos) + ins + new.text.substring(pos), TextRange(pos + ins.length))
}

@Composable
private fun Toolbar(recording: Boolean, onAction: (String) -> Unit) {
    val p = P
    val items = listOf<Triple<String, ImageVector, String>>(
        Triple("card", Icons.Rounded.Style, "Flashcard"), Triple("mic", Icons.Rounded.Mic, "Dictate"), Triple("h", Icons.Rounded.Title, "Heading"), Triple("b", Icons.Rounded.FormatBold, "Bold"), Triple("i", Icons.Rounded.FormatItalic, "Italic"),
        Triple("task", Icons.Rounded.CheckBox, "Checklist"), Triple("list", Icons.AutoMirrored.Rounded.FormatListBulleted, "List"), Triple("math", Icons.Rounded.Functions, "Math"), Triple("block", Icons.Rounded.Functions, "Equation"),
        Triple("link", Icons.Rounded.Link, "Link note"), Triple("code", Icons.Rounded.Code, "Code"), Triple("mark", Icons.Rounded.HighlightAlt, "Highlight"), Triple("quote", Icons.Rounded.FormatQuote, "Quote"), Triple("table", Icons.Rounded.TableChart, "Table"),
        Triple("cam", Icons.Rounded.PhotoCamera, "Camera"), Triple("img", Icons.Rounded.Image, "Photo"), Triple("pdf", Icons.Rounded.PictureAsPdf, "PDF"), Triple("rec", if (recording) Icons.Rounded.Stop else Icons.Rounded.GraphicEq, "Record"), Triple("canvas", Icons.Rounded.Brush, "Draw"),
    )
    Row(Modifier.fillMaxWidth().background(p.surface).navigationBarsPadding().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        items.forEach { (k, ic, label) ->
            val active = (k == "rec" && recording)
            Column(Modifier.clip(RoundedCornerShape(12.dp)).background(if (active) p.errSoft else if (k == "card") p.accentSoft else Color.Transparent).clickable { onAction(k) }.padding(horizontal = 9.dp, vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(ic, label, tint = if (active) p.err else if (k == "card") p.accent else p.text, modifier = Modifier.size(20.dp))
                Text(if (k == "math") "\$x\$" else if (k == "block") "\$\$" else label, fontSize = 9.sp, color = p.muted, maxLines = 1)
            }
        }
    }
}

@Composable
fun AttachmentChip(a: Attachment, playing: Boolean, nav: Nav, onTranscribe: () -> Unit = {}) {
    val p = P; val scope = rememberCoroutineScope(); var ask by remember { mutableStateOf(false) }
    val f = Repo.file(a)
    Box(Modifier.size(width = if (a.kind == "audio") 150.dp else 76.dp, height = 76.dp).clip(RoundedCornerShape(14.dp)).background(p.surface2).border(1.dp, p.line, RoundedCornerShape(14.dp))
        .clickable {
            when (a.kind) { "image" -> nav.go("image", a.id); "pdf" -> nav.go("pdf", a.id); "canvas" -> nav.go("canvas", a.id); "audio" -> Player.toggle(f) }
        }) {
        when (a.kind) {
            "image", "canvas" -> AsyncImage(model = f, contentDescription = a.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            "pdf" -> Column(Modifier.fillMaxSize().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Rounded.PictureAsPdf, null, tint = p.err); Text(a.name, fontSize = 9.sp, color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            else -> Row(Modifier.fillMaxSize().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(p.accent), contentAlignment = Alignment.Center) { Icon(if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null, tint = Color.White) }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.name, fontSize = 11.sp, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("Transcribe", fontSize = 10.sp, color = p.accent, modifier = Modifier.clickable(onClick = onTranscribe))
                }
            }
        }
        Box(Modifier.align(Alignment.TopEnd).padding(3.dp).size(20.dp).clip(CircleShape).background(Color(0x99000000)).clickable { ask = true }, contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Delete, "Remove", tint = Color.White, modifier = Modifier.size(12.dp))
        }
    }
    if (ask) Confirm("Remove attachment?", a.name, onDismiss = { ask = false }) { scope.launch { Repo.deleteAttachment(a) } }
}

@Composable
fun MetaDialog(n: Note, onDismiss: () -> Unit, onSave: (String, String, String) -> Unit) {
    var s by remember { mutableStateOf(n.subject) }; var c by remember { mutableStateOf(n.chapter) }; var t by remember { mutableStateOf(n.tags) }
    val subjects by Repo.db.notes().subjects().collectAsState(initial = emptyList())
    val defaults = listOf("Maths", "Science", "Physics", "Chemistry", "Biology", "English", "Hindi", "Social Science", "Computer")
    FormDialog("Subject & chapter", onDismiss = onDismiss, onOk = { onSave(s.trim(), c.trim(), t.trim()) }) {
        Field(s, { s = it }, "Subject")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items((subjects.map { it.subject } + defaults).distinct()) { x -> Pill(x, selected = s == x) { s = x } } }
        Field(c, { c = it }, "Chapter (link to exam marks)")
        Field(t, { t = it }, "Tags (comma separated)")
        Text("Same chapter name as in your exam marks → weak-topic highlighting works.", style = MaterialTheme.typography.bodySmall, color = P.muted)
    }
}

/** Text to prefill in the teacher's composer (set by other screens). */
object TeacherDraft { var text: String = "" }
