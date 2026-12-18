package app.kairo.ui.screens

import app.kairo.core.AuditLog
import app.kairo.data.Account
import app.kairo.data.Access
import app.kairo.system.Workers
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.kairo.data.*
import app.kairo.l10n.S
import app.kairo.ui.app.AppState
import app.kairo.ui.components.*
import app.kairo.ui.mascot.Mascot
import app.kairo.ui.mascot.MascotState
import app.kairo.ui.theme.*

/** Tasks (Section 4.5): Needs you / Running / Done. Only the user marks done. Swipe right to snooze, left to cancel. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksScreen(app: AppState) {
    val c = K.c
    val runs by app.store.runs.collectAsState(); val goals by app.store.goals.collectAsState()
    var filter by remember { mutableStateOf(0) }
    val now = System.currentTimeMillis()
    val lists = listOf(
        runs.filter { it.status == RunStatus.NeedsYou || it.status == RunStatus.Stuck },
        runs.filter { it.active || it.status == RunStatus.Paused },
        runs.filter { it.status == RunStatus.Done || it.status == RunStatus.Cancelled },
    )
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(start = Space.screen, end = Space.screen, bottom = belowTabBar()), verticalArrangement = Arrangement.spacedBy(Space.x3)) {
        item { ScreenTitle(S.tabTasks()) }
        item { Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
            listOf(S.tasksNeedsYou(), S.tasksRunning(), S.tasksDone()).forEachIndexed { i, l -> KChip("$l · ${lists[i].size}", selected = filter == i, tone = if (filter == i) ChipTone.Primary else ChipTone.Neutral, onClick = { filter = i }) }
        } }
        val shown = lists[filter].sortedWith(compareBy<Run> { it.snoozedUntil > now }.thenByDescending { it.updatedAt })
        if (shown.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(vertical = Space.x8), horizontalAlignment = Alignment.CenterHorizontally) { Mascot(MascotState.Happy, 64.dp); Spacer(Modifier.height(Space.x3)); Text(S.emptyTasks(), style = K.t.body, color = c.inkSoft) }
        }
        items(shown, key = { it.id }) { r ->
            if (filter == 2) { RunCard(app, r, compact = true); return@items }
            val st = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
                when (v) {
                    SwipeToDismissBoxValue.StartToEnd -> { app.k.agent.snooze(r.id, 16 * 3_600_000L); app.toast(S.snoozed(), S.undo()) { app.k.agent.snooze(r.id, -1) }; false }
                    SwipeToDismissBoxValue.EndToStart -> { app.k.agent.stop(r.id); app.toast(S.cancel() + ": " + r.title); false }
                    else -> false
                }
            })
            SwipeToDismissBox(st, backgroundContent = {
                val toStart = st.dismissDirection == SwipeToDismissBoxValue.EndToStart
                Row(Modifier.fillMaxSize().clip(Radii.card).background(c.surfaceAlt).padding(horizontal = Space.x5), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (toStart) Arrangement.End else Arrangement.Start) { IconLabel(if (toStart) Lucide.x else Lucide.alarmClock, if (toStart) S.cancel() else S.snooze()) }
            }) { Box(Modifier.then(if (r.snoozedUntil > now) Modifier.background(c.bg.copy(alpha = 0.4f)) else Modifier)) { RunCard(app, r, primary = r.id == shown.first().id) } }
        }
        item { Spacer(Modifier.height(Space.x3)); SectionHeader(S.goals()) }
        items(goals, key = { "g" + it.id }) { g ->
            KRow(g.text, subtitle = S.everyNHours(g.everyHours) + (if (g.lastRun > 0) " · " + S.lastUsed(dayTime(g.lastRun)) else ""), icon = Lucide.listChecks,
                trailing = { IconBtn(Lucide.trash2, S.revoke(), { app.store.deleteGoal(g.id) }) })
        }
        item {
            var t by remember { mutableStateOf("") }; var hours by remember { mutableStateOf(24) }
            KCard(Modifier.fillMaxWidth()) {
                Text(S.newGoal(), style = K.t.bodyStrong, color = c.ink); Spacer(Modifier.height(Space.x2))
                KInput(t, { t = it }, S.goalHint(), singleLine = false)
                Spacer(Modifier.height(Space.x2))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) { listOf(6, 24, 24 * 7, 24 * 30).forEach { h -> KChip(S.everyNHours(h), selected = hours == h, onClick = { hours = h }) } }
                Spacer(Modifier.height(Space.x2))
                KButton(S.save(), { app.store.putGoal(Goal(Store.id(), t.trim(), hours, Store.now())); app.store.audit.append(AuditLog.Type.Planned, "-", "goal: ${t.take(120)}"); Workers.goals(app.ctx); t = "" }, enabled = t.isNotBlank(), kind = BtnKind.Secondary)
            }
        }
    }
}
