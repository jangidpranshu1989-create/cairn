package app.cairn.study.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VerticalSplit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cairn.study.data.Repo
import app.cairn.study.service.Pomodoro

/** Focus tab: Pomodoro and a plain countdown Timer, each on its own segment. */
@Composable
fun TimerScreen(nav: Nav) {
    val ctx = LocalContext.current; val p = P
    val st by Pomodoro.state.collectAsState()
    val now by Pomodoro.now.collectAsState()
    var mode by remember { mutableIntStateOf(0) } // 0 Pomodoro, 1 Timer
    var custom by remember { mutableIntStateOf(15) }
    val rem = if (st.running) (st.endsAt - now).coerceAtLeast(0) else st.paused
    val active = st.running || st.paused > 0
    val idleMin = if (mode == 0) Repo.prefs.pomodoro else custom

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Focus", style = MaterialTheme.typography.headlineMedium, color = p.text, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))
        // Segmented switch
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(p.surface).padding(5.dp)) {
            listOf("Pomodoro", "Timer").forEachIndexed { i, l ->
                val sel = mode == i
                Box(Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (sel) p.ink else p.surface).clickable(enabled = !active) { mode = i }.padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                    Text(l, style = MaterialTheme.typography.labelLarge, color = if (sel) p.onInk else p.muted)
                }
            }
        }
        Spacer(Modifier.height(34.dp))
        Ring(if (active) 1f - rem / (st.total * 60_000f) else 0f, Modifier.size(260.dp), color = if (st.onBreak) p.ok else p.lilac, track = p.surface, stroke = 16.dp) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (active) "%d:%02d".format(rem / 60000, (rem / 1000) % 60) else "%d:00".format(idleMin), style = MaterialTheme.typography.displayLarge.copy(fontSize = 60.sp), color = p.text)
                Text(when { !active -> if (mode == 0) "Ready to focus" else "Set your time"; st.onBreak -> "Break"; st.running -> "Focusing"; else -> "Paused" }, style = MaterialTheme.typography.bodyMedium, color = p.muted)
            }
        }
        Spacer(Modifier.height(28.dp))
        if (!active) {
            if (mode == 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Info("Focus", "${Repo.prefs.pomodoro} min", p.lilac); Info("Break", "${Repo.prefs.shortBreak} min", p.lemon); Info("Today", "${st.sessions}", p.pink)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBtn(Icons.Rounded.Remove, "Less", { custom = (custom - 5).coerceAtLeast(5) }, bg = p.surface, size = 52.dp)
                    Text("$custom min", style = MaterialTheme.typography.titleLarge, color = p.text, modifier = Modifier.padding(horizontal = 22.dp))
                    IconBtn(Icons.Rounded.Add, "More", { custom = (custom + 5).coerceAtMost(180) }, bg = p.surface, size = 52.dp)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(5, 10, 30, 45, 60).forEach { m -> Pill("$m", selected = custom == m) { custom = m } } }
            }
        }
        Spacer(Modifier.height(28.dp))
        // Controls
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            when {
                st.running -> { Round(Icons.Rounded.Stop, p.surface, p.text) { Pomodoro.stop(ctx) }; Round(Icons.Rounded.Pause, p.ink, p.onInk, 84) { Pomodoro.pause(ctx) } }
                st.paused > 0 -> { Round(Icons.Rounded.Stop, p.surface, p.text) { Pomodoro.stop(ctx) }; Round(Icons.Rounded.PlayArrow, p.ink, p.onInk, 84) { Pomodoro.resume(ctx) } }
                else -> Round(Icons.Rounded.PlayArrow, p.ink, p.onInk, 84) { Pomodoro.start(ctx, idleMin) }
            }
        }
        if (mode == 0 && !active) {
            Spacer(Modifier.height(14.dp))
            Text("Take a ${Repo.prefs.shortBreak} min break", style = MaterialTheme.typography.labelLarge, color = p.muted, modifier = Modifier.clip(RoundedCornerShape(50)).clickable { Pomodoro.start(ctx, Repo.prefs.shortBreak, onBreak = true) }.padding(horizontal = 14.dp, vertical = 8.dp))
        }
        Spacer(Modifier.height(24.dp))
        Card(Modifier.fillMaxWidth(), onClick = { nav.go("focus") }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(p.lilac), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.VerticalSplit, null, tint = p.onPastel) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Split-screen study", style = MaterialTheme.typography.titleSmall, color = p.text)
                    Text("PDF on top, notes below", style = MaterialTheme.typography.bodySmall, color = p.muted)
                }
                ArrowCircle(size = 36.dp)
            }
        }
    }
}

@Composable
private fun Info(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Column(Modifier.width(96.dp).clip(RoundedCornerShape(22.dp)).background(color).padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, color = P.onPastel)
        Text(label, style = MaterialTheme.typography.labelSmall, color = P.onPastel.copy(alpha = 0.65f))
    }
}

@Composable
private fun Round(icon: androidx.compose.ui.graphics.vector.ImageVector, bg: androidx.compose.ui.graphics.Color, tint: androidx.compose.ui.graphics.Color, size: Int = 60, onClick: () -> Unit) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(bg).clickable(onClick = onClick), contentAlignment = Alignment.Center) { Icon(icon, null, tint = tint, modifier = Modifier.size((size * 0.45f).dp)) }
}
