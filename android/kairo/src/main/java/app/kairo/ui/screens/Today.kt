package app.kairo.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.kairo.core.MdText
import app.kairo.data.*
import app.kairo.l10n.S
import app.kairo.core.CalEvent
import app.kairo.system.CrashLog
import app.kairo.system.Proactive
import app.kairo.ui.scene.DayPart
import app.kairo.ui.scene.LampCorner
import androidx.compose.material3.Icon
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.kairo.system.Workers
import app.kairo.ui.app.AppState
import app.kairo.ui.components.*
import app.kairo.ui.mascot.Mascot
import app.kairo.ui.mascot.MascotState
import app.kairo.ui.theme.*
import java.time.LocalTime

/** Today (Section 4.2): brief hero, Needs you / Working on / Done today, and proactive cards with their reason. */
@Composable
fun TodayScreen(app: AppState) {
    val c = K.c
    val runs by app.store.runs.collectAsState(); val cards by app.store.cards.collectAsState(); val docs by app.store.docs.collectAsState(); val s by app.store.settings.collectAsState()
    val now = System.currentTimeMillis()
    val needs = runs.filter { it.status == RunStatus.NeedsYou && it.snoozedUntil < now }
    val working = runs.filter { it.active }
    val done = runs.filter { it.status == RunStatus.Done && isToday(it.updatedAt) }
    val brief = docs.firstOrNull { it.kind == DocKind.Brief && isToday(it.at) }
    val briefCard = cards.firstOrNull { it.trigger == "Brief" && isToday(it.at) }
    // A clash already in today's brief isn't shown a second time as its own card.
    fun inBrief(card: Card) = card.trigger == "CalendarConflict" && briefCard != null && runCatching { org.json.JSONObject(card.payload) }.getOrNull()
        ?.let { j -> briefCard.body.contains(j.optString("a")) && briefCard.body.contains(j.optString("b")) } == true
    val pro = cards.filter { !it.dismissed && it.trigger != "Brief" && it.snoozedUntil < now && now - it.at < 3 * 86_400_000L && !inBrief(it) }.take(6)
    val h = LocalTime.now().hour; val name = s.name.ifBlank { "" }
    var crash by remember { mutableStateOf(CrashLog.last(app.ctx)) }
    // Next thing today from the calendar (only with calendar permission; read off the main thread).
    var next by remember { mutableStateOf<CalEvent?>(null) }
    LaunchedEffect(runs.size, cards.size) {
        next = if (!app.k.hasCalendar()) null else withContext(Dispatchers.IO) {
            runCatching { app.k.events(java.time.LocalDate.now(), 1)?.filter { it.end > System.currentTimeMillis() }?.minByOrNull { it.start } }.getOrNull()
        }
    }
    val greet = when { h < 12 -> S.goodMorning(name); h < 17 -> S.goodAfternoon(name); else -> S.goodEvening(name) }.trim().removeSuffix(",")
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(start = Space.screen, end = Space.screen, bottom = belowTabBar()), verticalArrangement = Arrangement.spacedBy(Space.x3)) {
        item {
            LampCorner(DayPart.of(h), if (needs.isNotEmpty()) MascotState.NeedsYou else if (working.isNotEmpty()) MascotState.Working else if (h in 0..4) MascotState.Sleeping else MascotState.Idle, Modifier.padding(top = Space.x3)) {
                Column(Modifier.fillMaxWidth(0.6f).padding(Space.x5)) {
                    Text(greet, style = K.t.title1.forText(greet), color = c.ink)
                    Spacer(Modifier.height(Space.x1))
                    val sub = if (needs.isEmpty()) S.greetClear() else S.greetLight(needs.size)
                    Text(sub, style = K.t.body.forText(sub), color = c.inkSoft)
                }
            }
        }
        // Ask bar: the one way to start talking from Today (replaces the floating button that covered cards).
        item { AskBar({ app.tab = "chat" }, { app.tab = "chat"; app.voice.start(false) }) }
        crash?.let { report -> item {
            KCard(Modifier.fillMaxWidth()) {
                Text(S.crashTitle(), style = K.t.bodyStrong, color = c.ink); Text(S.crashSub(), style = K.t.body, color = c.inkSoft)
                Spacer(Modifier.height(Space.x3))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                    KButton(S.crashShare(), { app.share(report); CrashLog.clear(app.ctx); crash = null }, kind = BtnKind.Secondary, icon = Lucide.share2)
                    KButton(S.close(), { CrashLog.clear(app.ctx); crash = null }, kind = BtnKind.Text)
                }
            }
        } }
        next?.let { e -> item {
            KCard(Modifier.fillMaxWidth()) {
                Text(S.nextThing(), style = K.t.micro, color = c.inkSoft)
                Spacer(Modifier.height(Space.x1))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lucide.calendar, null, tint = c.primaryInk, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(Space.x3))
                    Column(Modifier.weight(1f)) {
                        Text(e.title, style = K.t.bodyStrong.forText(e.title), color = c.ink, maxLines = 2)
                        Text(if (e.allDay) S.allDay() else hm(e.start) + " – " + hm(e.end), style = K.t.caption, color = c.inkSoft)
                    }
                }
            }
        } }
        item {
            KCard(Modifier.fillMaxWidth(), color = c.elevated) {
                Text(S.dailyBrief(), style = K.t.micro, color = c.accentAI)
                Spacer(Modifier.height(Space.x2))
                if (brief != null && briefCard != null) {
                    briefCard.body.lines().filter { it.isNotBlank() }.forEach { Text("• " + MdText.strip(it), style = K.t.body.forText(it), color = c.ink) }
                    Spacer(Modifier.height(Space.x3))
                    KButton(S.readFullBrief(), { app.openDoc = brief.id }, kind = BtnKind.Secondary, icon = Lucide.newspaper)
                } else {
                    val t = "%d:%02d".format(s.briefHour, s.briefMinute)
                    Text(S.briefNotYet(t), style = K.t.body, color = c.inkSoft)
                    Spacer(Modifier.height(Space.x3))
                    KButton(S.makeBriefNow(), { Workers.briefNow(app.ctx) }, kind = if (needs.isEmpty()) BtnKind.Primary else BtnKind.Secondary, icon = Lucide.sparkles)
                }
            }
        }
        if (needs.isNotEmpty()) { item { SectionHeader(S.needsYou()) }; items(needs, key = { "n" + it.id }) { RunCard(app, it, primary = it.id == needs.first().id) } }
        if (working.isNotEmpty()) { item { SectionHeader(S.workingOn()) }; items(working, key = { "w" + it.id }) { RunCard(app, it, compact = true) } }
        if (pro.isNotEmpty()) items(pro, key = { "c" + it.id }) { ProactiveCard(app, it) }
        if (done.isNotEmpty()) { item { SectionHeader(S.doneToday()) }; items(done, key = { "d" + it.id }) { KRow(it.title, subtitle = hm(it.updatedAt), icon = Lucide.circleCheck, iconTint = c.successInk, onClick = { app.openRun = it.id }) } }
        if (needs.isEmpty() && working.isEmpty() && pro.isEmpty() && done.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(vertical = Space.x8), horizontalAlignment = Alignment.CenterHorizontally) {
                Mascot(MascotState.Happy, 72.dp); Spacer(Modifier.height(Space.x3)); Text(S.allHandled(), style = K.t.title2, color = c.ink)
            }
        }
    }
}

@Composable
fun ProactiveCard(app: AppState, card: Card) {
    val c = K.c
    KCard(Modifier.fillMaxWidth(), accentEdge = c.accentAI) {
        Text(card.title, style = K.t.bodyStrong.forText(card.title), color = c.ink)
        if (card.body.isNotBlank()) Text(card.body, style = K.t.body.forText(card.body), color = c.inkSoft, maxLines = 3)
        Spacer(Modifier.height(Space.x2))
        IconLabel(Lucide.info, S.whyShowing(card.reason), c.accentAI)
        Spacer(Modifier.height(Space.x2))
        FadeEdgeRow { Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
            card.actions.forEach { a -> when (a) {
                "reply" -> KChip(S.prepareReply(), icon = Lucide.pencil, onClick = { app.tab = "chat"; app.newChat(); app.send(S.prepareReply() + ": " + card.title + " — " + card.body) })
                "reschedule" -> KChip(S.reschedule(), icon = Lucide.calendar, onClick = { app.tab = "chat"; app.newChat(); app.send(S.reschedule() + ": " + card.body) })
                "open" -> {}
            } }
            KChip(S.useful(), icon = Lucide.thumbsUp, selected = card.feedback == 1, onClick = { Proactive(app.k).feedback(card, true) })
            KChip(S.notUseful(), icon = Lucide.thumbsDown, selected = card.feedback == -1, onClick = { Proactive(app.k).feedback(card, false); app.store.updateCard(card.id) { it.copy(dismissed = true) } })
            KChip(S.snooze(), icon = Lucide.alarmClock, onClick = { app.store.updateCard(card.id) { it.copy(snoozedUntil = System.currentTimeMillis() + 3 * 3_600_000L) } })
        } }
    }
}

@Composable
private fun AskBar(onAsk: () -> Unit, onMic: () -> Unit) {
    val c = K.c
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(Radii.chip).background(c.surface).border(1.dp, c.line, Radii.chip)
        .clickable(role = Role.Button, onClickLabel = S.askKairo(), onClick = onAsk).padding(start = Space.x4, end = Space.x1, top = Space.x1, bottom = Space.x1),
        verticalAlignment = Alignment.CenterVertically) {
        // Ask Kairo is the main action, so it is Kesar (primary); Jamun stays for AI-made content only.
        Icon(Lucide.sparkles, null, tint = c.primaryInk, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(Space.x3))
        Text(S.askKairo(), style = K.t.body, color = c.inkSoft, modifier = Modifier.weight(1f))
        Box(Modifier.size(48.dp).clip(CircleShape).background(c.primary).clickable(role = Role.Button, onClickLabel = S.voice(), onClick = onMic)
            .semantics { contentDescription = S.voice() }, contentAlignment = Alignment.Center) {
            Icon(Lucide.mic, null, tint = c.onPrimary, modifier = Modifier.size(22.dp))
        }
    }
}
