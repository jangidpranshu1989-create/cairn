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
import app.kairo.system.Proactive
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
    val pro = cards.filter { !it.dismissed && it.trigger != "Brief" && it.snoozedUntil < now && now - it.at < 3 * 86_400_000L }.take(6)
    val h = LocalTime.now().hour; val name = s.name.ifBlank { "" }
    val greet = when { h < 12 -> S.goodMorning(name); h < 17 -> S.goodAfternoon(name); else -> S.goodEvening(name) }.trim().removeSuffix(",")
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(start = Space.screen, end = Space.screen, bottom = 140.dp), verticalArrangement = Arrangement.spacedBy(Space.x3)) {
        item {
            Row(Modifier.padding(top = Space.x4), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(greet, style = K.t.display.forText(greet), color = c.ink)
                    val sub = if (needs.isEmpty()) S.greetClear() else S.greetLight(needs.size)
                    Text(sub, style = K.t.body.forText(sub), color = c.inkSoft)
                }
                Mascot(if (needs.isNotEmpty()) MascotState.NeedsYou else if (working.isNotEmpty()) MascotState.Working else MascotState.Idle, 56.dp)
            }
        }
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
