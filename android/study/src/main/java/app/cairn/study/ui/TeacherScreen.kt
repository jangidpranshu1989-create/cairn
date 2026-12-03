package app.cairn.study.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.cairn.study.ai.Teacher
import app.cairn.study.bridge.CairnBridge
import app.cairn.study.data.Repo
import app.cairn.study.service.Dictation
import app.cairn.study.service.Speaker
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray

/** Survives navigation so Guru keeps working while the student moves around the app. */
object GuruState {
    val busy = MutableStateFlow(false)
    val step = MutableStateFlow("")
    fun ask(text: String, speak: Boolean) {
        if (busy.value || text.isBlank()) return
        busy.value = true; step.value = "Thinking…"
        Repo.launch {
            val out = runCatching { Teacher.send(text) { s -> step.value = s } }.getOrElse { e ->
                val m = "Guru se connect nahi ho paya: ${e.message ?: "network error"}. Settings mein Groq API key check karo."
                Repo.db.teacher().insert(app.cairn.study.data.TeacherMsg(role = "assistant", content = m)); m
            }
            busy.value = false; step.value = ""
            if (speak || Repo.prefs.voiceReplies) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { Speaker.say(out, Repo.prefs.language == "Hindi") }
        }
    }
}

private val STARTERS = listOf(
    "Aaj kya padhun? Mera report dekh ke batao",
    "Mere weak chapters ka 7-day plan banao",
    "Class 10 CBSE Science ka latest syllabus Cairn se check karo",
    "Is note se 10 flashcards banao",
    "25 min focus start karo",
    "Mujhe ek penalty do, main slack kar raha hoon",
)

@Composable
fun TeacherScreen(nav: Nav) {
    val p = P; val ctx = LocalContext.current
    val msgs by Repo.db.teacher().all().collectAsState(initial = emptyList())
    val penalties by Repo.db.penalties().open().collectAsState(initial = emptyList())
    val busy by GuruState.busy.collectAsState()
    val step by GuruState.step.collectAsState()
    val speaking by Speaker.speaking.collectAsState()
    var input by remember { mutableStateOf(TeacherDraft.text.also { TeacherDraft.text = "" }) }
    var partial by remember { mutableStateOf("") }
    var clear by remember { mutableStateOf(false) }
    val keyMissing = Repo.prefs.groqKey.isBlank()
    val bridge = remember { CairnBridge.available(ctx) }
    val list = rememberLazyListState()
    val dict = remember { Dictation(ctx, onPartial = { partial = it }, onFinal = { t -> partial = ""; if (t.isNotBlank()) GuruState.ask(t, true) }) }
    val listening by dict.listening.collectAsState()
    val level by dict.level.collectAsState()
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) dict.start(if (Repo.prefs.language == "Hindi") "hi-IN" else "en-IN") }
    DisposableEffect(Unit) { Speaker.init(ctx); onDispose { dict.stop() } }
    LaunchedEffect(msgs.size, busy) { if (msgs.isNotEmpty()) list.animateScrollToItem(msgs.size + 1) }
    fun send() { val t = input.trim(); if (t.isNotEmpty()) { GuruState.ask(t, false); input = "" } }

    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar("Guru", subtitle = if (bridge) "AI teacher • live web via Cairn" else "AI teacher • ${Repo.prefs.model.substringAfter('/')}") {
            IconBtn(if (speaking) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp, "Voice", { if (speaking) Speaker.stop() else { Repo.prefs.voiceReplies = !Repo.prefs.voiceReplies; toast(if (Repo.prefs.voiceReplies) "Guru will speak replies" else "Voice replies off") } }, tint = if (Repo.prefs.voiceReplies) p.accent else p.muted)
            IconBtn(Icons.Rounded.DeleteSweep, "Clear chat", { clear = true }, tint = p.muted)
        }
        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (keyMissing) item {
                Card(Modifier.fillMaxWidth(), border = p.warn.copy(alpha = 0.4f), onClick = { nav.go("settings") }) {
                    Text("Groq API key needed", style = MaterialTheme.typography.titleSmall, color = p.warn)
                    Text("Guru runs on Groq (free key at console.groq.com). Tap to add it in Settings. It's stored encrypted on this device.", style = MaterialTheme.typography.bodySmall, color = p.muted)
                }
            }
            if (penalties.isNotEmpty()) item {
                Card(Modifier.fillMaxWidth(), border = p.err.copy(alpha = 0.35f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Gavel, null, tint = p.err); Spacer(Modifier.width(8.dp)); Text("Pending penalties", style = MaterialTheme.typography.titleSmall, color = p.text) }
                    penalties.forEach { pe -> Text("• ${pe.task}", style = MaterialTheme.typography.bodyMedium, color = p.text, modifier = Modifier.padding(top = 6.dp)); Text(pe.reason, style = MaterialTheme.typography.bodySmall, color = p.muted) }
                }
            }
            if (msgs.isEmpty()) item {
                GlowCard(Modifier.fillMaxWidth(), a = p.violet.copy(alpha = 0.3f), b = p.accent.copy(alpha = 0.12f)) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = p.violet, modifier = Modifier.size(30.dp))
                    Text("Namaste${Repo.prefs.name.takeIf { it.isNotBlank() }?.let { ", $it" } ?: ""}. Main Guru hoon.", style = MaterialTheme.typography.titleLarge, color = p.text, modifier = Modifier.padding(top = 8.dp))
                    Text("Main tumhare notes, flashcards, exam marks, streak aur focus time sab dekh sakta hoon. Bolo ya likho — notes bana dunga, plan bana dunga, reminders laga dunga, aur slack kiya to penalty bhi dunga. Live facts ke liye Cairn browser se search karta hoon.", style = MaterialTheme.typography.bodyMedium, color = p.muted, modifier = Modifier.padding(top = 6.dp))
                }
            }
            items(msgs, key = { it.id }) { m ->
                when (m.role) {
                    "user" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Text(m.content, style = MaterialTheme.typography.bodyLarge, color = p.text, modifier = Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)).background(p.accent.copy(alpha = 0.22f)).padding(horizontal = 14.dp, vertical = 10.dp))
                    }
                    "tool" -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 6.dp)) {
                        Icon(if (m.meta.contains("search") || m.meta.contains("browse")) Icons.Rounded.Language else Icons.Rounded.Build, null, tint = p.faint, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp)); Text(m.content, style = MaterialTheme.typography.labelSmall, color = p.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    else -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp)).padding(12.dp)) {
                        MdView(m.content, Modifier.fillMaxWidth(), wrap = true, onUrl = { CairnBridge.open(ctx, it) }, onWiki = { t -> Repo.launch { val id = Repo.openOrCreate(t); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { nav.go("note", id) } } })
                        val src = remember(m.meta) { runCatching { JSONArray(m.meta) }.getOrNull() }
                        if (src != null && src.length() > 0) LazyRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(List(src.length()) { src.getJSONObject(it) }.distinctBy { it.optString("url") }.take(8)) { s ->
                                Pill(s.optString("title").ifBlank { s.optString("url") }.take(28), icon = Icons.Rounded.Language) { CairnBridge.open(ctx, s.optString("url")) }
                            }
                        }
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconBtn(Icons.Rounded.VolumeUp, "Speak", { Speaker.say(m.content, Repo.prefs.language == "Hindi") }, tint = p.faint, size = 30.dp)
                            IconBtn(Icons.Rounded.Forum, "Continue in Cairn Chat", { if (!CairnBridge.askChat(ctx, m.content)) toast("Cairn Chat not installed") }, tint = p.faint, size = 30.dp)
                        }
                    }
                }
            }
            if (busy) item { Thinking(step) }
        }
        if (msgs.size < 4 && !busy) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(STARTERS) { s -> Pill(s, icon = Icons.Rounded.Bolt) { GuruState.ask(s, false) } }
        }
        // Composer
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 100.dp).clip(RoundedCornerShape(26.dp)).background(p.surface).border(1.dp, p.edge, RoundedCornerShape(26.dp)).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                BasicTextField(if (listening) partial else input, { if (!listening) input = it }, Modifier.fillMaxWidth(), textStyle = TextStyle(color = p.text, fontSize = 16.sp), cursorBrush = SolidColor(p.accent), maxLines = 5)
                if (input.isEmpty() && !listening) Text("Guru se poochho, ya mic dabake bolo…", color = p.faint, fontSize = 16.sp)
                if (listening && partial.isEmpty()) Text("Sun raha hoon…", color = p.accent, fontSize = 16.sp)
            }
            val pulse = rememberInfiniteTransition(label = "mic").animateFloat(1f, 1.18f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "s")
            Box(Modifier.size(42.dp).scale(if (listening) pulse.value + level * 0.2f else 1f).clip(CircleShape).background(if (listening) p.err else p.surface2).clickable {
                if (listening) dict.stop() else if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) dict.start(if (Repo.prefs.language == "Hindi") "hi-IN" else "en-IN") else mic.launch(Manifest.permission.RECORD_AUDIO)
            }, contentAlignment = Alignment.Center) { Icon(if (listening) Icons.Rounded.Stop else Icons.Rounded.Mic, "Voice", tint = p.text) }
            Spacer(Modifier.width(6.dp))
            Box(Modifier.size(42.dp).clip(CircleShape).background(if (input.isNotBlank() && !busy) Brush.linearGradient(listOf(p.accent, p.violet)) else SolidColor(p.surface2)).clickable(enabled = !busy) { send() }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.Send, "Send", tint = p.text)
            }
        }
    }
    if (clear) Confirm("Clear chat?", "Guru's memory of this conversation will be erased. Your notes and marks stay.", yes = "Clear", onDismiss = { clear = false }) { Repo.launch { Repo.db.teacher().clear() }; clear = false }
}

@Composable
private fun Thinking(step: String) {
    val p = P
    val t = rememberInfiniteTransition(label = "dots")
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, top = 4.dp)) {
        repeat(3) { i ->
            val a by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(500, delayMillis = i * 150), RepeatMode.Reverse), label = "d$i")
            Box(Modifier.padding(end = 4.dp).size(8.dp).clip(CircleShape).background(p.violet.copy(alpha = a)))
        }
        Spacer(Modifier.width(8.dp)); Text(step, style = MaterialTheme.typography.labelMedium, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Spacer(Modifier.height(4.dp))
}
