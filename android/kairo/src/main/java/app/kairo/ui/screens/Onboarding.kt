package app.kairo.ui.screens

import app.kairo.core.AuditLog
import app.kairo.data.Account
import app.kairo.data.Access
import app.kairo.system.Workers
import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.kairo.l10n.Lang
import app.kairo.l10n.S
import app.kairo.ui.app.AppState
import app.kairo.ui.components.*
import app.kairo.ui.mascot.Mascot
import app.kairo.ui.mascot.MascotState
import app.kairo.ui.theme.*

/** Onboarding (Section 4.1): three screens. Everything is optional; one primary button per screen. */
@Composable
fun Onboarding(app: AppState) {
    val c = K.c; val s by app.store.settings.collectAsState()
    var step by remember { mutableStateOf(0) }; var name by remember { mutableStateOf(s.name) }; var tick by remember { mutableStateOf(0) }
    fun finish() { app.store.settings { it.copy(name = name.trim(), onboarded = true) }; Workers.brief(app.ctx, replace = true) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(Space.screen)) {
        SegmentedProgress(step + 1, 3)
        Column(Modifier.weight(1f).verticalScrollSafe().padding(top = Space.x8), verticalArrangement = Arrangement.spacedBy(Space.x4)) {
            when (step) {
                0 -> {
                    Mascot(MascotState.Happy, 96.dp)
                    Text(S.ob1Title(), style = K.t.display, color = c.ink); Text(S.ob1Line(), style = K.t.body, color = c.inkSoft)
                    KInput(name, { name = it.take(40) }, S.obName(), label = S.obName())
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) { Lang.entries.forEach { l -> KChip(l.label, selected = s.lang == l.name, onClick = { app.setLang(l) }) } }
                }
                1 -> {
                    Mascot(MascotState.Thinking, 72.dp)
                    Text(S.ob2Title(), style = K.t.title1, color = c.ink); Text(S.ob2Line(), style = K.t.body, color = c.inkSoft)
                    val calOn = remember(tick) { app.k.hasCalendar() }
                    KRow(S.connCalendar(), subtitle = S.connCalendarSub(), icon = if (calOn) Lucide.circleCheck else Lucide.calendar, iconTint = if (calOn) c.successInk else c.inkSoft,
                        onClick = { app.requestPermission(Manifest.permission.READ_CALENDAR) { ok -> if (ok) app.store.settings { st -> st.copy(accounts = st.accounts.filterNot { it.connector == "calendar" && it.id == "*" } + Account("calendar", "*", S.connCalendar(), Access.Read)) }; tick++ } })
                    KRow(S.connEmail(), subtitle = S.connEmailSub(), icon = Lucide.mail, onClick = { app.launch(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) })
                    val br = app.k.bridge.installed()
                    KRow(S.connBrowser(), subtitle = if (br) S.connBrowserOn() else S.connBrowserOff(), icon = if (br) Lucide.circleCheck else Lucide.globe, iconTint = if (br) c.successInk else c.inkSoft)
                    KRow(S.connPayments(), subtitle = S.connPaymentsSub(), icon = Lucide.indianRupee)
                }
                else -> {
                    Mascot(MascotState.Idle, 72.dp)
                    Text(S.ob3Title(), style = K.t.title1, color = c.ink); Text(S.ob3Line(s.maxPushes), style = K.t.body, color = c.inkSoft)
                    KRow(S.briefTime(), subtitle = "%d:%02d".format(s.briefHour, s.briefMinute), icon = Lucide.newspaper)
                    KRow(S.quietHours(), subtitle = "23:00 – 07:00", icon = Lucide.moon)
                    if (Build.VERSION.SDK_INT >= 33) KButton(S.notifications(), { app.requestPermission(Manifest.permission.POST_NOTIFICATIONS) { } }, kind = BtnKind.Secondary, icon = Lucide.bell)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (step > 0) KButton(S.back(), { step-- }, kind = BtnKind.Text) else KButton(S.skip(), { finish() }, kind = BtnKind.Text)
            Spacer(Modifier.weight(1f))
            KButton(if (step < 2) S.next() else S.start(), { if (step < 2) step++ else finish() })
        }
    }
}
