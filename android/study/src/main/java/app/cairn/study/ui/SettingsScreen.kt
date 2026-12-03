package app.cairn.study.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.clickable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.cairn.study.ai.Groq
import app.cairn.study.bridge.CairnBridge
import app.cairn.study.data.Backup
import app.cairn.study.data.Repo
import app.cairn.study.widget.Widgets
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(nav: Nav, act: MainActivity) {
    val p = P; val pr = Repo.prefs; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(pr.name) }
    var grade by remember { mutableStateOf(pr.grade) }
    var board by remember { mutableStateOf(pr.board) }
    var goal by remember { mutableStateOf(pr.goal) }
    var key by remember { mutableStateOf("") }
    var hasKey by remember { mutableStateOf(pr.groqKey.isNotBlank()) }
    var pw by remember { mutableStateOf<String?>(null) } // pending password dialog: "export" | "import"
    var pending by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    val rev by pr.rev.collectAsState()
    @Suppress("UNUSED_EXPRESSION") rev

    fun run(label: String, block: suspend () -> Unit) { busy = true; scope.launch { runCatching { block() }.onSuccess { toast("$label done") }.onFailure { toast("$label failed: ${it.message}") }; busy = false; Widgets.refresh(ctx) } }
    val expEnc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { u -> if (u != null) { pending = u; pw = "export" } }
    val expJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u -> if (u != null) run("JSON export") { Backup.exportJson(u) } }
    val expMd = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { u -> if (u != null) run("Markdown export") { Backup.exportMarkdown(u) } }
    val imp = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) { pending = u; pw = "import" } }

    Column(Modifier.fillMaxSize()) {
        TopBar("Settings", onBack = { pr.name = name.trim(); pr.grade = grade.trim(); pr.board = board.trim(); pr.goal = goal.trim(); nav.back() })
        LazyColumn(contentPadding = ContentPad, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Section("Profile (Guru uses this)") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Field(name, { name = it; pr.name = it.trim() }, "Your name")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Field(grade, { grade = it; pr.grade = it.trim() }, "Class", Modifier.weight(1f)); Field(board, { board = it; pr.board = it.trim() }, "Board / exam", Modifier.weight(1f)) }
                    Field(goal, { goal = it; pr.goal = it.trim() }, "Goal (e.g. 95% in boards, JEE 2027)")
                    Text("Guru language", style = MaterialTheme.typography.labelMedium, color = p.muted, modifier = Modifier.padding(top = 8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) { listOf("Hinglish", "English", "Hindi").forEach { l -> Pill(l, selected = pr.language == l) { pr.language = l } } }
                }
            }
            item { Section("AI teacher (Groq)") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text(if (hasKey) "API key saved (encrypted with Android Keystore)" else "No key yet — get a free one at console.groq.com/keys", style = MaterialTheme.typography.bodySmall, color = if (hasKey) p.ok else p.warn)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Field(key, { key = it }, if (hasKey) "Replace key" else "gsk_…", Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        IconBtn(Icons.Rounded.Key, "Save key", { pr.groqKey = key; hasKey = key.isNotBlank() || hasKey; key = ""; toast("Key saved") }, bg = p.surface2)
                    }
                    if (hasKey) Text("Remove key", style = MaterialTheme.typography.labelMedium, color = p.err, modifier = Modifier.padding(top = 6.dp).clickable { pr.groqKey = ""; hasKey = false })
                    Text("Model", style = MaterialTheme.typography.labelMedium, color = p.muted, modifier = Modifier.padding(top = 10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) { items(Groq.MODELS) { (id, label) -> Pill(label, selected = pr.model == id) { pr.model = id } } }
                    Toggle("Strict mode", "Guru assigns penalties when you miss goals or streaks", pr.strict) { pr.strict = it }
                    Toggle("Speak replies", "Guru reads answers aloud (on-device TTS)", pr.voiceReplies) { pr.voiceReplies = it }
                }
            }
            item { Section("Cairn integration") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text(CairnBridge.status(ctx), style = MaterialTheme.typography.bodyMedium, color = if (CairnBridge.available(ctx)) p.ok else p.muted)
                    Text("With the Cairn browser installed (same release), Guru searches and reads live pages through it — accurate, current info for your class and board. Links open in Cairn.", style = MaterialTheme.typography.bodySmall, color = p.faint, modifier = Modifier.padding(top = 4.dp))
                }
            }
            item { Section("Study rules") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    SliderRow("Daily goal", "${pr.dailyGoalMin} min", pr.dailyGoalMin.toFloat(), 10f..240f) { pr.dailyGoalMin = it }
                    SliderRow("Weak below", "${pr.weakBelow}%", pr.weakBelow.toFloat(), 30f..90f) { pr.weakBelow = it }
                    SliderRow("Pomodoro", "${pr.pomodoro} min", pr.pomodoro.toFloat(), 10f..90f) { pr.pomodoro = it }
                    SliderRow("Break", "${pr.shortBreak} min", pr.shortBreak.toFloat(), 2f..30f) { pr.shortBreak = it }
                    SliderRow("Revision reminder", "${pr.reviewHour}:00", pr.reviewHour.toFloat(), 6f..23f) { pr.reviewHour = it }
                }
            }
            item { Section("Appearance & privacy") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("System", "Dark", "Light").forEachIndexed { i, l -> Pill(l, selected = pr.dark == i) { pr.dark = i } } }
                    Toggle("Lock exam scores", "Fingerprint needed to open marks", pr.lockExams) { on -> scope.launch { if (act.unlock("Confirm with fingerprint")) pr.lockExams = on } }
                    Text("Lock individual notes from the note's menu.", style = MaterialTheme.typography.bodySmall, color = p.faint, modifier = Modifier.padding(top = 4.dp))
                }
            }
            item { Section("Backup") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text("Everything stays on this device. Export regularly.", style = MaterialTheme.typography.bodySmall, color = p.muted)
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton("Encrypted", Modifier.weight(1f), icon = Icons.Rounded.Lock, enabled = !busy) { expEnc.launch("cairn-study-${java.time.LocalDate.now()}.cstudy") }
                        GhostButton("Restore", Modifier.weight(1f), icon = Icons.Rounded.Upload) { imp.launch(arrayOf("*/*")) }
                    }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("JSON", Modifier.weight(1f), icon = Icons.Rounded.Download) { expJson.launch("cairn-study-${java.time.LocalDate.now()}.json") }
                        GhostButton("Markdown zip", Modifier.weight(1f), icon = Icons.Rounded.Download) { expMd.launch("cairn-study-notes-${java.time.LocalDate.now()}.zip") }
                    }
                    Text("Encrypted backups (.cstudy) use AES-256 with your password and include files. Restore accepts .cstudy or plain .json.", style = MaterialTheme.typography.bodySmall, color = p.faint, modifier = Modifier.padding(top = 8.dp))
                }
            }
            item {
                if (android.os.Build.VERSION.SDK_INT >= 31) GhostButton("Exact alarm permission", Modifier.fillMaxWidth()) {
                    runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.packageName))) }
                }
            }
            item { Text("Cairn Study • part of the Cairn suite", style = MaterialTheme.typography.labelSmall, color = p.faint, modifier = Modifier.padding(top = 8.dp)) }
        }
    }
    pw?.let { mode ->
        var pass by remember { mutableStateOf("") }
        FormDialog(if (mode == "export") "Backup password" else "Restore backup", ok = if (mode == "export") "Export" else "Restore", onDismiss = { pw = null }, onOk = {
            val u = pending ?: return@FormDialog
            if (mode == "export" && pass.length < 4) { toast("Use at least 4 characters"); return@FormDialog }
            pw = null
            if (mode == "export") run("Encrypted backup") { Backup.exportEncrypted(u, pass) } else run("Restore") { Backup.import(u, pass); app.cairn.study.service.Alarms.rescheduleAll(ctx) }
        }) {
            Field(pass, { pass = it }, if (mode == "export") "Password (don't forget it)" else "Password (leave empty for .json)")
            if (mode == "import") Text("Restoring replaces all current data.", style = MaterialTheme.typography.bodySmall, color = P.warn)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.Toggle(title: String, sub: String, value: Boolean, onChange: (Boolean) -> Unit) {
    var v by remember(value) { mutableStateOf(value) }
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleSmall, color = P.text); Text(sub, style = MaterialTheme.typography.bodySmall, color = P.muted) }
        Switch(v, { v = it; onChange(it) }, colors = SwitchDefaults.colors(checkedTrackColor = P.accent))
    }
}

@Composable
private fun SliderRow(title: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, onChange: (Int) -> Unit) {
    var x by remember { mutableFloatStateOf(v) }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = P.text, modifier = Modifier.width(120.dp))
        Slider(x, { x = it }, onValueChangeFinished = { onChange(x.toInt()) }, valueRange = range, modifier = Modifier.weight(1f), colors = SliderDefaults.colors(thumbColor = P.accent, activeTrackColor = P.accent))
        Text(if (x.toInt() == v.toInt()) value else x.toInt().toString(), style = MaterialTheme.typography.labelMedium, color = P.muted, modifier = Modifier.width(56.dp).padding(start = 8.dp))
    }
}

