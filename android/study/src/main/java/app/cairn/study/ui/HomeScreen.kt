package app.cairn.study.ui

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Timer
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cairn.study.ai.Teacher
import app.cairn.study.bridge.CairnBridge
import app.cairn.study.data.Day
import app.cairn.study.data.Note
import app.cairn.study.data.Repo
import app.cairn.study.data.StudyDay
import app.cairn.study.data.Weak
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(nav: Nav) {
    val db = Repo.db; val p = P; val scope = rememberCoroutineScope(); val ctx = LocalContext.current
    val today = Day.today()
    val days by db.days().all().collectAsState(initial = emptyList<StudyDay>())
    val due by db.cards().dueCount(today).collectAsState(initial = 0)
    val nextExam by db.exams().next(today).collectAsState(initial = null)
    val penalties by db.penalties().open().collectAsState(initial = emptyList())
    val chapterScores by db.exams().chapterScores().collectAsState(initial = emptyList())
    val notes by db.notes().all().collectAsState(initial = emptyList())
    val streak = remember(days) { Repo.streak(days) }
    val todayRow = days.firstOrNull { it.day == today }
    var nudge by remember { mutableStateOf(Repo.prefs.nudge) }
    var loadingNudge by remember { mutableStateOf(false) }
    val plan by produceState(initialValue = emptyList<Pair<Note, Weak?>>(), notes, chapterScores) { value = Repo.revisionPlan(6) }
    val progress by produceState(initialValue = emptyMap<Long, Int>(), penalties, days) { value = penalties.associate { it.id to Repo.progress(it) } }

    LaunchedEffect(Unit) {
        Repo.checkPenalties(); Repo.autoPenalty()
        loadingNudge = true; nudge = runCatching { Teacher.nudge() }.getOrDefault(nudge); loadingNudge = false
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = ContentPad) {
        item {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    val h = java.time.LocalTime.now().hour
                    Text((if (h < 12) "Good morning" else if (h < 17) "Good afternoon" else "Good evening") + Repo.prefs.name.takeIf { it.isNotBlank() }?.let { ", $it" }.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = p.muted)
                    Text("Let's study", style = MaterialTheme.typography.displaySmall, color = p.text)
                }
                IconBtn(Icons.Rounded.Search, "Search", { nav.go("search") }, bg = p.surface2)
                Spacer(Modifier.width(8.dp))
                IconBtn(Icons.Rounded.Settings, "Settings", { nav.go("settings") }, bg = p.surface2)
            }
        }
        // Streak
        item {
            GlowCard(Modifier.fillMaxWidth(), a = p.flame.copy(alpha = 0.22f), b = p.surface) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(58.dp).clip(CircleShape).background(p.flameSoft), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.LocalFireDepartment, null, tint = p.flame, modifier = Modifier.size(34.dp)) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${streak.current} day streak", style = MaterialTheme.typography.headlineSmall, color = p.text)
                        Text(if (streak.todayDone) "Today is done. Best: ${streak.best} days" else "${todayRow?.minutes ?: 0}/${Repo.prefs.dailyGoalMin} min today • Best ${streak.best}", style = MaterialTheme.typography.bodySmall, color = p.muted)
                    }
                    if (!streak.todayDone) Pill("Tick", selected = true, color = p.flame, icon = Icons.Rounded.Check) { scope.launch { Repo.tickToday() } }
                    else Icon(Icons.Rounded.Check, null, tint = p.ok)
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val names = (6 downTo 0).map { java.time.LocalDate.now().minusDays(it.toLong()).dayOfWeek.name.take(1) }
                    streak.week.forEachIndexed { i, d ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(30.dp).clip(CircleShape).background(if (d) p.flame else p.surface3), contentAlignment = Alignment.Center) { if (d) Icon(Icons.Rounded.LocalFireDepartment, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
                            Text(names[i], style = MaterialTheme.typography.labelSmall, color = if (i == 6) p.text else p.faint, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }
        // Guru
        item {
            Spacer(Modifier.height(12.dp))
            Card(Modifier.fillMaxWidth(), onClick = { nav.go("teacher") }, color = p.accentSoft, border = p.accent.copy(alpha = 0.3f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF2F6BFF), Color(0xFF8B5CF6)))), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Guru says", style = MaterialTheme.typography.labelMedium, color = p.accent)
                        Text(if (loadingNudge && nudge.isBlank()) "Aapka report dekh raha hoon…" else nudge.ifBlank { "Settings mein Groq key daalo, phir main aapka personal teacher banunga." }, style = MaterialTheme.typography.bodyMedium, color = p.text)
                    }
                    IconBtn(Icons.Rounded.Refresh, "Refresh", { scope.launch { loadingNudge = true; nudge = runCatching { Teacher.nudge(true) }.getOrDefault(nudge); loadingNudge = false } }, tint = p.muted, size = 34.dp)
                }
            }
        }
        // Penalties
        if (penalties.isNotEmpty()) item {
            Section("Penalties from Guru")
            penalties.forEach { pe ->
                val prog = progress[pe.id] ?: 0
                Card(Modifier.fillMaxWidth().padding(bottom = 8.dp), color = p.errSoft, border = p.err.copy(alpha = 0.35f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Gavel, null, tint = p.err, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(pe.task, style = MaterialTheme.typography.titleSmall, color = p.text)
                            val hrs = ((pe.due - System.currentTimeMillis()) / 3600_000).coerceAtLeast(0)
                            Text("${pe.reason} • ${hrs}h left", style = MaterialTheme.typography.bodySmall, color = p.muted)
                        }
                        if (pe.kind == "custom") Pill("Done") { scope.launch { db.penalties().update(pe.copy(done = true)) } }
                    }
                    if (pe.target > 0 && pe.kind != "custom") { Spacer(Modifier.height(8.dp)); Bar(prog / pe.target.toFloat(), Modifier.fillMaxWidth(), p.err); Text("$prog / ${pe.target}", style = MaterialTheme.typography.labelSmall, color = p.muted, modifier = Modifier.padding(top = 4.dp)) }
                }
            }
        }
        // Stats
        item {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Card(Modifier.weight(1f), onClick = { nav.go("review") }, pad = 14.dp) {
                    Icon(Icons.Rounded.Style, null, tint = p.violet, modifier = Modifier.size(20.dp))
                    Text("$due", style = MaterialTheme.typography.headlineSmall, color = p.text, modifier = Modifier.padding(top = 6.dp))
                    Text("cards due", style = MaterialTheme.typography.bodySmall, color = p.muted)
                }
                Card(Modifier.weight(1f), onClick = { nav.go("focus") }, pad = 14.dp) {
                    Ring((todayRow?.minutes ?: 0) / Repo.prefs.dailyGoalMin.toFloat(), Modifier.size(34.dp), color = p.ok, stroke = 4.dp)
                    Text("${todayRow?.minutes ?: 0}m", style = MaterialTheme.typography.headlineSmall, color = p.text, modifier = Modifier.padding(top = 6.dp))
                    Text("focus today", style = MaterialTheme.typography.bodySmall, color = p.muted)
                }
                Card(Modifier.weight(1f), onClick = { nav.go("exams") }, pad = 14.dp) {
                    Icon(Icons.Rounded.Alarm, null, tint = p.accent, modifier = Modifier.size(20.dp))
                    Text(nextExam?.let { val d = it.date - today; if (d == 0L) "Today" else "${d}d" } ?: "—", style = MaterialTheme.typography.headlineSmall, color = p.text, modifier = Modifier.padding(top = 6.dp))
                    Text(nextExam?.name ?: "no exam", style = MaterialTheme.typography.bodySmall, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        // Weak topics / revision plan
        item { Section("Revision priority", action = "Graph", onAction = { nav.go("graph") }) }
        if (plan.isEmpty()) item { Card(Modifier.fillMaxWidth()) { Text("Exam marks daalo (chapter ke saath) — kam marks wale chapters ke notes yahan sabse upar aayenge.", style = MaterialTheme.typography.bodyMedium, color = p.muted) } }
        items(plan, key = { it.first.id }) { (n, w) ->
            Card(Modifier.fillMaxWidth().padding(bottom = 8.dp), onClick = { nav.go("note", n.id) }, pad = 14.dp, border = if (w != null) p.err.copy(alpha = 0.4f) else p.line) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(if (w != null) p.errSoft else p.surface2), contentAlignment = Alignment.Center) {
                        Icon(if (w != null) Icons.Rounded.TrendingDown else Icons.Rounded.Refresh, null, tint = if (w != null) p.err else p.muted, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(n.title, style = MaterialTheme.typography.titleSmall, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (w != null) "Weak: ${w.chapter} • ${w.pct.toInt()}% in exams" else "Not revised for ${((System.currentTimeMillis() - n.updated) / 86_400_000)} days", style = MaterialTheme.typography.bodySmall, color = if (w != null) p.err else p.muted)
                    }
                    if (n.subject.isNotBlank()) Pill(n.subject)
                }
            }
        }
        // Tools
        item {
            Section("Tools")
            val tools = listOf(
                Triple("Flashcards", Icons.Rounded.Style, "review"), Triple("Focus", Icons.Rounded.Timer, "focus"), Triple("Graph", Icons.Rounded.AccountTree, "graph"), Triple("Canvas", Icons.Rounded.Brush, "canvas"),
                Triple("Library", Icons.Rounded.Folder, "library"), Triple("Alarms", Icons.Rounded.Alarm, "reminders"), Triple("Search", Icons.Rounded.Search, "search"), Triple("Guru", Icons.Rounded.AutoAwesome, "teacher"),
            )
            tools.chunked(4).forEach { row ->
                Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, ic, route) -> Tile(label, ic, Modifier.weight(1f)) { nav.go(route) } }
                }
            }
        }
        item {
            val ok = remember { CairnBridge.available(ctx) }
            Card(Modifier.fillMaxWidth(), onClick = { CairnBridge.open(ctx, "https://www.google.com/search?q=" + android.net.Uri.encode("${Repo.prefs.board} ${Repo.prefs.grade} latest news")) }, pad = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Public, null, tint = if (ok) p.ok else p.muted)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Cairn browser", style = MaterialTheme.typography.titleSmall, color = p.text)
                        Text(CairnBridge.status(ctx), style = MaterialTheme.typography.bodySmall, color = p.muted)
                    }
                }
            }
        }
    }
}

@Composable
fun Tile(label: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = P
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = p.accent, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium), color = p.text, maxLines = 1)
    }
}
