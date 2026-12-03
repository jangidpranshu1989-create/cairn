package app.cairn.study.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cairn.study.ai.Teacher
import app.cairn.study.data.Day
import app.cairn.study.data.Note
import app.cairn.study.data.Repo
import app.cairn.study.data.StudyDay
import app.cairn.study.data.Weak
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(nav: Nav) {
    val db = Repo.db; val p = P; val scope = rememberCoroutineScope()
    val today = Day.today()
    val days by db.days().all().collectAsState(initial = emptyList<StudyDay>())
    val due by db.cards().dueCount(today).collectAsState(initial = 0)
    val nextExam by db.exams().next(today).collectAsState(initial = null)
    val penalties by db.penalties().open().collectAsState(initial = emptyList())
    val chapterScores by db.exams().chapterScores().collectAsState(initial = emptyList())
    val examScores by db.exams().examScores().collectAsState(initial = emptyList())
    val notes by db.notes().all().collectAsState(initial = emptyList())
    val streak = remember(days) { Repo.streak(days) }
    val todayRow = days.firstOrNull { it.day == today }
    var nudge by remember { mutableStateOf(Repo.prefs.nudge) }
    var loadingNudge by remember { mutableStateOf(false) }
    val plan by produceState(initialValue = emptyList<Pair<Note, Weak?>>(), notes, chapterScores) { value = Repo.revisionPlan(5) }
    val progress by produceState(initialValue = emptyMap<Long, Int>(), penalties, days) { value = penalties.associate { it.id to Repo.progress(it) } }
    val weakCount = chapterScores.count { it.pct < Repo.prefs.weakBelow }
    val byDay = days.associateBy { it.day }
    val week = (6 downTo 0).map { today - it }.map { it to (byDay[it]?.minutes ?: 0) }
    val weekMin = week.sumOf { it.second }
    val avg = examScores.takeIf { it.isNotEmpty() }?.map { it.pct }?.average()

    LaunchedEffect(Unit) {
        Repo.checkPenalties(); Repo.autoPenalty()
        loadingNudge = true; nudge = runCatching { Teacher.nudge() }.getOrDefault(nudge); loadingNudge = false
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = ContentPad) {
        // Header
        item {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 14.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                val name = Repo.prefs.name.ifBlank { "Student" }
                Box(Modifier.size(52.dp).clip(CircleShape).background(Brush.linearGradient(listOf(p.lemon, p.lilac))).clickable { nav.go("settings") }, contentAlignment = Alignment.Center) {
                    Text(name.take(1).uppercase(), style = MaterialTheme.typography.titleLarge, color = p.onPastel)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Hey, $name", style = MaterialTheme.typography.titleLarge, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOf(Repo.prefs.grade, Repo.prefs.board).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "Student" }, style = MaterialTheme.typography.bodySmall, color = p.muted)
                }
                IconBtn(Icons.Rounded.Search, "Search", { nav.go("search") }, bg = p.surface, size = 46.dp)
                Spacer(Modifier.width(8.dp))
                IconBtn(Icons.Rounded.NotificationsNone, "Alarms and reminders", { nav.go("reminders") }, bg = p.surface, size = 46.dp)
            }
        }
        // Hero: streak + Guru
        item {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Brush.linearGradient(listOf(p.lilac, p.pink)))) {
                Box(Modifier.align(Alignment.TopEnd).offset(x = 30.dp, y = (-30).dp).size(150.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)))
                Box(Modifier.align(Alignment.BottomEnd).offset(x = 10.dp, y = 40.dp).size(110.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)))
                Column(Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${streak.current} day", style = MaterialTheme.typography.displaySmall, color = p.onPastel)
                            Text("streak", style = MaterialTheme.typography.headlineSmall, color = p.onPastel,
                                modifier = Modifier.padding(top = 2.dp).clip(RoundedCornerShape(6.dp)).background(p.lemon).padding(horizontal = 8.dp, vertical = 1.dp))
                        }
                        Box(Modifier.size(74.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.LocalFireDepartment, null, tint = if (streak.todayDone) p.flame else Color.White, modifier = Modifier.size(42.dp))
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(if (loadingNudge && nudge.isBlank()) "Guru tumhara report dekh raha hai…" else nudge.ifBlank { "Settings mein Groq key daalo, phir Guru tumhara personal teacher banega." },
                        style = MaterialTheme.typography.bodyMedium, color = p.onPastel.copy(alpha = 0.85f), maxLines = 3, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { scope.launch { loadingNudge = true; nudge = runCatching { Teacher.nudge(true) }.getOrDefault(nudge); loadingNudge = false } })
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton("Start focus") { nav.go("focus") }
                        if (!streak.todayDone) Row(Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.6f)).clickable { scope.launch { Repo.tickToday() } }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Check, null, tint = p.onPastel, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text("Tick today", style = MaterialTheme.typography.labelLarge, color = p.onPastel)
                        } else Text("Today done", style = MaterialTheme.typography.labelLarge, color = p.onPastel)
                        Spacer(Modifier.weight(1f))
                        IconBtn(Icons.Rounded.AutoAwesome, "Ask Guru", { nav.go("teacher") }, tint = p.onPastel, bg = Color.White.copy(alpha = 0.6f), size = 46.dp)
                    }
                }
            }
        }
        // Penalties
        if (penalties.isNotEmpty()) item {
            Section("Guru's penalties")
            penalties.forEach { pe ->
                val prog = progress[pe.id] ?: 0
                Card(Modifier.fillMaxWidth().padding(bottom = 8.dp), color = p.errSoft) {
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
        // Activity
        item {
            Section("Your activity", action = "Library", onAction = { nav.go("library") })
            ActivityCard("Flashcards due", "$due", "cards", p.lilac, Icons.Rounded.Style) { nav.go("review") }
            Spacer(Modifier.height(10.dp))
            ActivityCard("Study today", "${todayRow?.minutes ?: 0}", "of ${Repo.prefs.dailyGoalMin} min", p.lemon, Icons.Rounded.Timer) { nav.go("focus") }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("Notes", "${notes.size}", "total", p.lilac, Icons.Rounded.Description, Modifier.weight(1f)) { nav.go("notes") }
                StatTile(nextExam?.name ?: "Next exam", nextExam?.let { "${it.date - today}" } ?: "–", if (nextExam != null) "days" else "add", p.pink, Icons.Rounded.School, Modifier.weight(1f)) { nav.go(if (nextExam != null) "exams" else "exams", arg = if (nextExam == null) "new" else "") }
                StatTile("Weak", "$weakCount", "chapters", p.lemon, Icons.Rounded.TrendingDown, Modifier.weight(1f)) { nav.go("exams") }
            }
        }
        // Weekly chart
        item {
            Spacer(Modifier.height(12.dp))
            Card(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(p.surface2), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Timer, null, tint = p.text, modifier = Modifier.size(20.dp)) }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Study time", style = MaterialTheme.typography.titleMedium, color = p.text)
                        Text("${weekMin / 60}hr ${weekMin % 60}min this week", style = MaterialTheme.typography.bodySmall, color = p.muted)
                    }
                }
                Spacer(Modifier.height(14.dp))
                WeekBars(week.map { it.second }, week.map { java.time.LocalDate.ofEpochDay(it.first).dayOfWeek.name.take(3).lowercase().replaceFirstChar { c -> c.uppercase() } })
            }
        }
        // Average progress
        if (avg != null) item {
            Spacer(Modifier.height(12.dp))
            Card(Modifier.fillMaxWidth(), onClick = { nav.go("exams") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(p.surface2), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.School, null, tint = p.text, modifier = Modifier.size(20.dp)) }
                    Spacer(Modifier.width(10.dp))
                    Text("Average score", style = MaterialTheme.typography.titleMedium, color = p.text, modifier = Modifier.weight(1f))
                    ArrowCircle(size = 38.dp)
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("${examScores.size} exams", style = MaterialTheme.typography.bodySmall, color = p.muted, modifier = Modifier.weight(1f))
                    Text("${avg.toInt()}%", style = MaterialTheme.typography.headlineMedium, color = p.text)
                }
                Spacer(Modifier.height(8.dp))
                GradientProgress((avg / 100).toFloat())
            }
        }
        // Revision priority
        if (plan.isNotEmpty()) {
            item { Section("Revise next", action = "Graph", onAction = { nav.go("graph") }) }
            items(plan, key = { it.first.id }) { (n, w) ->
                Card(Modifier.fillMaxWidth().padding(bottom = 8.dp), onClick = { nav.go("note", n.id) }, pad = 14.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(42.dp).clip(CircleShape).background(if (w != null) p.errSoft else p.surface2), contentAlignment = Alignment.Center) {
                            Icon(if (w != null) Icons.Rounded.TrendingDown else Icons.Rounded.Refresh, null, tint = if (w != null) p.err else p.muted, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(n.title, style = MaterialTheme.typography.titleSmall, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (w != null) "Weak: ${w.chapter} • ${w.pct.toInt()}%" else "Last touched ${((System.currentTimeMillis() - n.updated) / 86_400_000)} days ago", style = MaterialTheme.typography.bodySmall, color = if (w != null) p.err else p.muted, maxLines = 1)
                        }
                        ArrowCircle(size = 34.dp)
                    }
                }
            }
        }
        // Tools
        item {
            Section("Tools")
            val tools = listOf(
                Triple("Canvas", Icons.Rounded.Brush, "canvas"), Triple("Graph", Icons.Rounded.AccountTree, "graph"),
                Triple("Library", Icons.Rounded.Folder, "library"), Triple("Alarms", Icons.Rounded.Alarm, "reminders"),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { tools.forEach { (label, ic, route) -> Tile(label, ic, Modifier.weight(1f)) { nav.go(route) } } }
        }
    }
}

@Composable
private fun ActivityCard(title: String, value: String, unit: String, color: Color, icon: ImageVector, onClick: () -> Unit) {
    val p = P
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(color).clickable(onClick = onClick).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(104.dp).clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = p.onPastel, modifier = Modifier.size(50.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = p.onPastel)
            Text(value, style = MaterialTheme.typography.displayMedium, color = p.onPastel, maxLines = 1)
            Text(unit, style = MaterialTheme.typography.bodySmall, color = p.onPastel.copy(alpha = 0.6f))
        }
        ArrowCircle(Modifier.align(Alignment.Bottom), size = 46.dp)
    }
}

/** Weekly study bars: hatched pills, today filled lilac with a time bubble. */
@Composable
fun WeekBars(minutes: List<Int>, labels: List<String>) {
    val p = P
    val max = (minutes.maxOrNull() ?: 0).coerceAtLeast(30)
    Row(Modifier.fillMaxWidth().height(170.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        minutes.forEachIndexed { i, m ->
            val today = i == minutes.lastIndex
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                if (today && m > 0) Text(if (m >= 60) "%.1fh".format(m / 60f) else "${m}m", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp), color = p.onInk,
                    modifier = Modifier.padding(bottom = 4.dp).clip(RoundedCornerShape(8.dp)).background(p.ink).padding(horizontal = 6.dp, vertical = 2.dp), maxLines = 1)
                val frac = (m / max.toFloat()).coerceIn(0.12f, 1f)
                val fill = if (today) p.lilac else p.surface2; val hatch = if (today) Color.White.copy(alpha = 0.35f) else p.surface3
                Canvas(Modifier.fillMaxWidth().height(124.dp * frac).clip(RoundedCornerShape(50)).background(fill)) {
                    clipRect {
                        var x = -size.height
                        while (x < size.width) { drawLine(hatch, Offset(x, size.height), Offset(x + size.height, 0f), 3f); x += 9f }
                    }
                }
                Text(labels[i], style = MaterialTheme.typography.labelSmall, color = if (today) p.text else p.muted, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
fun GradientProgress(progress: Float) {
    val p = P
    Box(Modifier.fillMaxWidth().height(26.dp), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(50)).background(p.surface2))
        Box(Modifier.fillMaxWidth(progress.coerceIn(0.04f, 1f)).height(16.dp).clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(p.lilac, p.lemon, p.pink))))
        Box(Modifier.fillMaxWidth(progress.coerceIn(0.04f, 1f)), contentAlignment = Alignment.CenterEnd) {
            Box(Modifier.size(26.dp).clip(CircleShape).background(p.ink).padding(5.dp).clip(CircleShape).background(Color.White))
        }
    }
}

@Composable
fun Tile(label: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = P
    Column(modifier.clip(RoundedCornerShape(24.dp)).background(p.surface).clickable(onClick = onClick).padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(p.surface2), contentAlignment = Alignment.Center) { Icon(icon, null, tint = p.text, modifier = Modifier.size(22.dp)) }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = p.text, maxLines = 1)
    }
}
