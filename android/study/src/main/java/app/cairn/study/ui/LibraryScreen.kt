package app.cairn.study.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cairn.study.data.Reminder
import app.cairn.study.data.Repo
import app.cairn.study.service.Alarms
import app.cairn.study.service.Player
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun LibraryScreen(nav: Nav, arg: String) {
    val p = P; val scope = rememberCoroutineScope()
    val all by Repo.db.attachments().all().collectAsState(initial = emptyList())
    val kinds = listOf("image" to "Photos", "pdf" to "PDFs", "audio" to "Audio", "canvas" to "Canvas")
    var tab by remember { mutableIntStateOf(when (arg) { "pdf" -> 1; "audio" -> 2; "canvas" -> 3; else -> 0 }) }
    val playing by Player.playing.collectAsState()
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> -> scope.launch { uris.forEach { Repo.importUri(it, "pdf", null) }; if (uris.isNotEmpty()) toast("${uris.size} PDF saved") } }
    val pickImg = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris -> scope.launch { uris.forEach { Repo.importUri(it, "image", null) }; if (uris.isNotEmpty()) toast("${uris.size} photo saved") } }
    LaunchedEffect(arg) { if (arg == "pdf") pickPdf.launch(arrayOf("application/pdf")); if (arg == "image") pickImg.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val kind = kinds[tab].first
    val items = all.filter { it.kind == kind }

    Column(Modifier.fillMaxSize()) {
        TopBar("Library", onBack = { nav.back() }, subtitle = "${all.size} files saved offline") {
            IconBtn(Icons.Rounded.Add, "Import", { when (kind) { "pdf" -> pickPdf.launch(arrayOf("application/pdf")); "canvas" -> nav.go("canvas"); else -> pickImg.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }, bg = p.surface2)
        }
        LazyRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(kinds.size) { i -> Pill("${kinds[i].second} ${all.count { it.kind == kinds[i].first }}", selected = tab == i) { tab = i } }
        }
        if (items.isEmpty()) Empty(Icons.Rounded.FolderOpen, "No ${kinds[tab].second.lowercase()} yet", when (kind) { "pdf" -> "Import chapter PDFs, sample papers, notes from teachers."; "audio" -> "Record lectures from inside any note."; "canvas" -> "Draw diagrams and mind maps."; else -> "Save photos of the board, textbook pages, or handwritten notes." })
        else if (kind == "image" || kind == "canvas") LazyVerticalGrid(GridCells.Adaptive(110.dp), contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 120.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items, key = { it.id }) { a ->
                Box(Modifier.aspectRatio(0.8f).clip(RoundedCornerShape(16.dp)).background(p.surface).clickable { nav.go(if (kind == "canvas") "canvas" else "image", a.id) }) {
                    AsyncImage(Repo.file(a), a.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Text(a.name, style = MaterialTheme.typography.labelSmall, color = androidx.compose.ui.graphics.Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().background(androidx.compose.ui.graphics.Color(0x99000000)).padding(6.dp))
                }
            }
        } else LazyColumn(contentPadding = ContentPad, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items, key = { it.id }) { a ->
                Card(Modifier.fillMaxWidth(), pad = 14.dp, onClick = { if (kind == "pdf") nav.go("pdf", a.id) else Player.toggle(Repo.file(a)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (kind == "pdf") Icons.Rounded.PictureAsPdf else Icons.Rounded.GraphicEq, null, tint = if (playing == Repo.file(a).path) p.ok else p.accent)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.name, style = MaterialTheme.typography.titleSmall, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${java.time.Instant.ofEpochMilli(a.created).atZone(ZoneId.systemDefault()).toLocalDate()} • ${Repo.file(a).length() / 1024} KB${if (a.noteId != null) " • in a note" else ""}", style = MaterialTheme.typography.bodySmall, color = p.muted)
                        }
                        IconBtn(Icons.Rounded.Delete, "Delete", { scope.launch { Repo.deleteAttachment(a) } }, tint = p.faint, size = 34.dp)
                    }
                }
            }
        }
    }
}

private val TF = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a")

@Composable
fun RemindersScreen(nav: Nav) {
    val p = P; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val list by Repo.db.reminders().all().collectAsState(initial = emptyList())
    var edit by remember { mutableStateOf<Reminder?>(null) }
    val canExact = remember { android.os.Build.VERSION.SDK_INT < 31 || ctx.getSystemService(android.app.AlarmManager::class.java).canScheduleExactAlarms() }

    Column(Modifier.fillMaxSize()) {
        TopBar("Alarms & reminders", onBack = { nav.back() }, subtitle = "Study alarms, revision pings, to-dos") {
            IconBtn(Icons.Rounded.Add, "New", { edit = Reminder(title = "", at = System.currentTimeMillis() + 3600_000L) }, bg = p.surface2)
        }
        LazyColumn(contentPadding = ContentPad, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!canExact) item {
                Card(Modifier.fillMaxWidth(), border = p.warn.copy(alpha = 0.4f), onClick = { runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.packageName))) } }) {
                    Text("Allow exact alarms so reminders ring on time. Tap to enable.", style = MaterialTheme.typography.bodyMedium, color = p.warn)
                }
            }
            if (list.isEmpty()) item { Empty(Icons.Rounded.Alarm, "Nothing scheduled", "Add a wake-up study alarm or a revision reminder. Guru can also set these for you.", action = "Add reminder", onAction = { edit = Reminder(title = "", at = System.currentTimeMillis() + 3600_000L) }) }
            items(list, key = { it.id }) { r ->
                val next = Alarms.next(r)
                Card(Modifier.fillMaxWidth(), pad = 14.dp, onClick = { edit = r }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(when (r.kind) { "alarm" -> Icons.Rounded.Alarm; "revision" -> Icons.Rounded.Replay; else -> Icons.Rounded.NotificationsActive }, null, tint = if (r.enabled) when (r.kind) { "alarm" -> p.flame; "revision" -> p.violet; else -> p.accent } else p.faint)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.title, style = MaterialTheme.typography.titleSmall, color = if (r.enabled) p.text else p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(LocalDateTime.ofInstant(Instant.ofEpochMilli(next), ZoneId.systemDefault()).format(TF) + if (r.repeat != "none") " • ${r.repeat}" else "", style = MaterialTheme.typography.bodySmall, color = p.muted)
                        }
                        Switch(r.enabled, { on -> scope.launch { val u = r.copy(enabled = on, at = if (on) Alarms.next(r) else r.at); Repo.db.reminders().update(u); Alarms.schedule(ctx, u) } }, colors = SwitchDefaults.colors(checkedTrackColor = p.accent))
                    }
                }
            }
        }
    }
    edit?.let { r0 ->
        var title by remember(r0) { mutableStateOf(r0.title) }
        var at by remember(r0) { mutableLongStateOf(r0.at) }
        var kind by remember(r0) { mutableStateOf(r0.kind) }
        var repeat by remember(r0) { mutableStateOf(r0.repeat) }
        val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(at), ZoneId.systemDefault())
        FormDialog(if (r0.id == 0L) "New reminder" else "Edit reminder", onDismiss = { edit = null }, onOk = {
            if (title.isBlank()) { toast("Add a title"); return@FormDialog }
            scope.launch {
                val r = r0.copy(title = title.trim(), at = at, kind = kind, repeat = repeat, enabled = true)
                val saved = if (r.id == 0L) r.copy(id = Repo.db.reminders().insert(r)) else r.also { Repo.db.reminders().update(it) }
                Alarms.schedule(ctx, saved); edit = null
            }
        }) {
            Field(title, { title = it }, "Title (e.g. Physics revision)")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("reminder", "alarm", "revision").forEach { k -> Pill(k.replaceFirstChar { it.uppercase() }, selected = kind == k) { kind = k } } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton(dt.toLocalDate().toString(), Modifier.weight(1f)) {
                    DatePickerDialog(ctx, { _, y, m, d -> at = dt.withYear(y).withMonth(m + 1).withDayOfMonth(d).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }, dt.year, dt.monthValue - 1, dt.dayOfMonth).show()
                }
                GhostButton(dt.toLocalTime().withSecond(0).withNano(0).toString(), Modifier.weight(1f)) {
                    TimePickerDialog(ctx, { _, h, mi -> at = dt.withHour(h).withMinute(mi).withSecond(0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }, dt.hour, dt.minute, false).show()
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("none", "daily", "weekly").forEach { k -> Pill(k.replaceFirstChar { it.uppercase() }, selected = repeat == k) { repeat = k } } }
            if (r0.id != 0L) GhostButton("Delete", Modifier.fillMaxWidth(), icon = Icons.Rounded.Delete) { scope.launch { Alarms.cancel(ctx, r0); Repo.db.reminders().delete(r0); edit = null } }
        }
    }
}
