package app.kairo.ui.screens

import app.kairo.core.AuditLog
import app.kairo.data.Account
import app.kairo.data.Access
import app.kairo.system.Workers
import android.Manifest
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.core.content.FileProvider
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import app.kairo.data.*
import app.kairo.l10n.Lang
import app.kairo.l10n.S
import app.kairo.system.Exporter
import app.kairo.ui.app.AppState
import app.kairo.ui.components.*
import app.kairo.ui.gallery.DesignGallery
import app.kairo.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** You (Section 4.8): settings hub; each row opens a subpage. */
@Composable
fun YouScreen(app: AppState) {
    when (app.page) {
        "memory" -> MemoryPage(app); "connected" -> ConnectedPage(app); "privacy" -> PrivacyPage(app); "notifications" -> NotifPage(app)
        "appearance" -> AppearancePage(app); "language" -> LanguagePage(app); "usage" -> UsagePage(app); "audit" -> AuditPage(app)
        "rules" -> RulesPage(app); "help" -> SubPage(S.help(), { app.page = null }) { Text(S.helpText(), style = K.t.body, color = K.c.ink) }
        "gallery" -> SubPage(S.designGallery(), { app.page = null }) { Box(Modifier.height(2400.dp)) { DesignGallery() } }
        else -> YouHome(app)
    }
}

@Composable
private fun YouHome(app: AppState) {
    val c = K.c; val s by app.store.settings.collectAsState(); val mem by app.store.memory.collectAsState(); val u by app.store.usage.collectAsState()
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScrollSafe().padding(horizontal = Space.screen).padding(bottom = belowTabBar()), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
        ScreenTitle(S.tabYou(), sub = s.name.ifBlank { null })
        val rows = listOf(
            Triple(S.memory(), Lucide.brain, "memory") to "${mem.size}",
            Triple(S.connected(), Lucide.link, "connected") to (if (app.k.bridge.installed()) S.connBrowser() else S.connBrowserOff().substringBefore('.')),
            Triple(S.alwaysRules(), Lucide.shieldCheck, "rules") to "${s.rules.size}",
            Triple(S.privacy(), Lucide.lock, "privacy") to (if (s.trainingOptOut) "✓" else ""),
            Triple(S.notifications(), Lucide.bell, "notifications") to "%d:%02d".format(s.briefHour, s.briefMinute),
            Triple(S.appearance(), Lucide.palette, "appearance") to themeLabel(s.theme),
            Triple(S.language(), Lucide.languages, "language") to s.lang.let { l -> Lang.entries.firstOrNull { it.name == l }?.label ?: l },
            Triple(S.subscription(), Lucide.gauge, "usage") to (if (u.limit > 0) "${u.count}/${u.limit}" else "${u.count}"),
            Triple(S.auditTrail(), Lucide.history, "audit") to "",
            Triple(S.help(), Lucide.info, "help") to "",
            Triple(S.designGallery(), Lucide.sparkles, "gallery") to "",
        )
        rows.forEach { (r, sub) -> KRow(r.first, subtitle = sub.ifBlank { null }, icon = r.second, onClick = { app.page = r.third }, trailing = { androidx.compose.material3.Icon(Lucide.chevronRight, null, tint = c.inkFaint) }) }
        val v = runCatching { app.ctx.packageManager.getPackageInfo(app.ctx.packageName, 0).versionName }.getOrNull().orEmpty()
        Text(S.version(v) + " · " + S.serverLabel(), style = K.t.caption, color = c.inkFaint, modifier = Modifier.padding(top = Space.x4))
    }
}

fun themeLabel(t: String) = when (t) { "Light" -> S.themeLight(); "Dark" -> S.themeDark(); else -> S.themeSystem() }

@Composable
private fun MemoryPage(app: AppState) {
    val c = K.c; val mem by app.store.memory.collectAsState()
    var q by remember { mutableStateOf("") }; var edit by remember { mutableStateOf<String?>(null) }; var et by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }; var add by remember { mutableStateOf("") }; var addCat by remember { mutableStateOf(MemCat.About) }
    SubPage(S.memory(), { app.page = null }) {
        KInput(q, { q = it }, S.memSearch(), leading = Lucide.search)
        if (mem.isEmpty()) Text(S.emptyMemory(), style = K.t.body, color = c.inkSoft)
        MemCat.entries.forEach { cat ->
            val list = mem.filter { it.cat == cat && (q.isBlank() || it.text.contains(q, true)) }
            if (list.isNotEmpty()) {
                SectionHeader(catLabel(cat))
                list.forEach { m ->
                    KCard(Modifier.fillMaxWidth()) {
                        if (edit == m.id) {
                            KInput(et, { et = it }, S.edit(), singleLine = false)
                            Row { KButton(S.save(), { app.store.editMemory(m.id, et); edit = null }, kind = BtnKind.Secondary); KButton(S.cancel(), { edit = null }, kind = BtnKind.Text) }
                        } else {
                            Text(m.text, style = K.t.body.forText(m.text), color = c.ink)
                            Text(S.fromChat(dayTime(m.at)) + (m.channel?.let { " · #$it" } ?: ""), style = K.t.caption, color = c.inkFaint)
                            Row {
                                KButton(S.edit(), { edit = m.id; et = m.text }, kind = BtnKind.Text, icon = Lucide.pencil)
                                KButton(S.forgetThis(), { app.store.forget(m.id); app.toast(S.forgotten()) }, kind = BtnKind.Text, icon = Lucide.trash2)
                            }
                        }
                    }
                }
            }
        }
        SectionHeader(S.addMemory())
        Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) { MemCat.entries.forEach { KChip(catLabel(it), selected = addCat == it, onClick = { addCat = it }) } }
        KInput(add, { add = it }, S.addMemory(), singleLine = false)
        KButton(S.save(), { app.store.remember(addCat, add, "manual"); add = "" }, enabled = add.isNotBlank(), kind = BtnKind.Secondary)
        Spacer(Modifier.height(Space.x4))
        if (mem.isNotEmpty()) KButton(S.forgetAll(), { confirm = true }, kind = BtnKind.Danger, icon = Lucide.trash2)
    }
    if (confirm) KSheet({ confirm = false }) {
        Text(S.forgetAll(), style = K.t.title2, color = c.ink); Text(S.forgetAllConfirm(), style = K.t.body, color = c.inkSoft); Spacer(Modifier.height(Space.x4))
        KButton(S.forgetAll(), { app.store.forgetAll(); confirm = false; app.toast(S.forgotten()) }, Modifier.fillMaxWidth(), kind = BtnKind.Danger, holdToConfirmMs = 1000, holdHint = S.holdToApprove())
        KButton(S.cancel(), { confirm = false }, Modifier.fillMaxWidth(), kind = BtnKind.Text)
    }
}

fun catLabel(c: MemCat) = when (c) { MemCat.About -> S.memAbout(); MemCat.Prefs -> S.memPrefs(); MemCat.People -> S.memPeople(); MemCat.Routines -> S.memRoutines() }

/** Per-account access control: every email app, calendar and site gets its own None / Read / Send. */
@Composable
private fun AccessPicker(app: AppState, connector: String, id: String, label: String, allowSend: Boolean = true) {
    val s by app.store.settings.collectAsState()
    val cur = s.accounts.firstOrNull { it.connector == connector && it.id == id }
    Column {
        Text(label, style = K.t.bodyStrong.forText(label), color = K.c.ink)
        cur?.lastUsed?.takeIf { it > 0 }?.let { Text(S.lastUsed(dayTime(it)), style = K.t.caption, color = K.c.inkFaint) }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
            (if (allowSend) Access.entries else listOf(Access.None, Access.Read)).forEach { a ->
                KChip(when (a) { Access.None -> S.accessNone(); Access.Read -> S.accessRead(); Access.Send -> S.accessSend() }, selected = (cur?.access ?: Access.None) == a,
                    tone = if ((cur?.access ?: Access.None) == a) ChipTone.Primary else ChipTone.Neutral, onClick = {
                    app.store.settings { st -> st.copy(accounts = st.accounts.filterNot { it.connector == connector && it.id == id } + Account(connector, id, label, a, cur?.lastUsed ?: 0)) }
                    app.store.audit.append(AuditLog.Type.Setting, "-", "access $connector/$label → ${a.name}")
                    if (a == Access.None && cur != null && cur.access != Access.None) app.toast(S.disconnected(label) + ". " + S.memoryStays())
                })
            }
        }
    }
}

@Composable
private fun ConnectedPage(app: AppState) {
    val c = K.c; val ctx = app.ctx; val scope = rememberCoroutineScope()
    var sessions by remember { mutableStateOf<Map<String, Int>?>(null) }; var tick by remember { mutableStateOf(0) }
    val vaultSites = remember(tick) { runCatching { app.k.vault.sites() }.getOrDefault(emptyList()) }
    val shopDomains = listOf("blinkit.com", "zeptonow.com", "swiggy.com", "amazon.in", "flipkart.com", "bigbasket.com")
    LaunchedEffect(tick) { sessions = runCatching { withContext(Dispatchers.IO) { app.k.bridge.sessions(shopDomains + vaultSites.map { it.first }) } }.getOrNull() }
    val notifOn = runCatching { NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName) }.getOrDefault(false)
    val calOn = app.k.hasCalendar()
    SubPage(S.connected(), { app.page = null }) {
        KCard(Modifier.fillMaxWidth(), accentEdge = if (app.k.bridge.installed()) c.accentAI else null) {
            IconLabel(Lucide.globe, S.connBrowser(), c.accentAI)
            Text(if (app.k.bridge.installed()) S.connBrowserOn() else S.connBrowserOff(), style = K.t.body, color = c.ink)
            if (!app.k.bridge.installed()) { Spacer(Modifier.height(Space.x3)); KButton(S.installBrowser(), { app.k.bridge.install() }, kind = BtnKind.Secondary, icon = Lucide.globe) }
        }
        Text(S.perAccount(), style = K.t.caption, color = c.inkSoft)
        SectionHeader(S.connEmail()); Text(S.connEmailSub(), style = K.t.caption, color = c.inkSoft)
        if (!notifOn) KButton(S.grantNotif(), { app.launch(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }, kind = BtnKind.Secondary, icon = Lucide.bell)
        val mailApps = remember { listOf("com.google.android.gm" to "Gmail", "com.microsoft.office.outlook" to "Outlook", "com.yahoo.mobile.client.android.mail" to "Yahoo Mail", "ch.protonmail.android" to "Proton Mail", "com.zoho.mail" to "Zoho Mail")
            .filter { (p, _) -> runCatching { ctx.packageManager.getPackageInfo(p, 0); true }.getOrDefault(false) } }
        mailApps.forEach { (p, l) -> AccessPicker(app, "email", p, l) }
        if (mailApps.isEmpty()) Text(S.nothingNow(), style = K.t.caption, color = c.inkFaint)
        SectionHeader(S.connCalendar()); Text(S.connCalendarSub(), style = K.t.caption, color = c.inkSoft)
        if (!calOn) KButton(S.grantCalendar(), { app.requestPermission(Manifest.permission.READ_CALENDAR) { tick++ } }, kind = BtnKind.Secondary, icon = Lucide.calendar)
        else { AccessPicker(app, "calendar", "*", S.connCalendar()); remember(tick) { app.k.calendars() }.forEach { (id, l) -> AccessPicker(app, "calendar", id, l, allowSend = true) } }
        SectionHeader(S.connPayments()); Text(S.connPaymentsSub(), style = K.t.caption, color = c.inkSoft)
        AccessPicker(app, "payments", "*", "UPI")
        SectionHeader(S.connShopping()); Text(S.connShoppingSub(), style = K.t.caption, color = c.inkSoft)
        shopDomains.forEach { d -> AccessPicker(app, "shopping", d, d) }
        SectionHeader(S.sitesVault())
        val all = (shopDomains + vaultSites.map { it.first }).distinct()
        all.forEach { d ->
            val cookies = sessions?.get(d); val saved = vaultSites.firstOrNull { it.first == d }
            if (cookies == null && saved == null) return@forEach
            KRow(d, subtitle = listOfNotNull(when { cookies == null -> S.sessionUnknown(); cookies > 0 -> S.sessionActive(); else -> S.sessionExpired() }, saved?.let { S.savedCreds() }).joinToString(" · "),
                icon = Lucide.keyRound, trailing = { KButton(S.disconnect(), {
                    scope.launch { runCatching { withContext(Dispatchers.IO) { app.k.bridge.clearSite(d) } }; app.k.vault.remove(d)
                        app.store.audit.append(AuditLog.Type.Setting, "-", "disconnected $d"); app.toast(S.disconnected(d)); tick++ }
                }, kind = BtnKind.Text, icon = Lucide.unplug) })
        }
    }
}

@Composable
private fun RulesPage(app: AppState) {
    val s by app.store.settings.collectAsState()
    SubPage(S.alwaysRules(), { app.page = null }) {
        if (s.rules.isEmpty()) Text(S.noRules(), style = K.t.body, color = K.c.inkSoft)
        s.rules.forEach { r -> KRow(r, icon = Lucide.shieldCheck, trailing = { KButton(S.revoke(), { app.store.settings { it.copy(rules = it.rules - r) }; app.store.audit.append(AuditLog.Type.Setting, "-", "rule revoked: $r") }, kind = BtnKind.Text) }) }
    }
}

@Composable
private fun PrivacyPage(app: AppState) {
    val c = K.c; val s by app.store.settings.collectAsState(); var confirm by remember { mutableStateOf(false) }
    SubPage(S.privacy(), { app.page = null }) {
        SwitchRow(s.trainingOptOut, { v -> app.store.settings { it.copy(trainingOptOut = v) } }, S.trainOptOut(), S.trainOptOutSub())
        KRow(S.noAds(), subtitle = S.noAdsSub(), icon = Lucide.ban)
        KButton(S.exportData(), {
            val f = File(Exporter.dir(app.ctx), "kairo-export.json").apply { writeText(app.store.export()) }
            val uri = FileProvider.getUriForFile(app.ctx, app.ctx.packageName + ".files", f)
            app.launch(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
        }, kind = BtnKind.Secondary, icon = Lucide.download)
        KButton(S.connected(), { app.page = "connected" }, kind = BtnKind.Text, icon = Lucide.unplug)
        Spacer(Modifier.height(Space.x4))
        KButton(S.deleteAll(), { confirm = true }, kind = BtnKind.Danger, icon = Lucide.trash2)
    }
    if (confirm) KSheet({ confirm = false }) {
        Text(S.deleteAll(), style = K.t.title2, color = c.ink); Text(S.deleteAllConfirm(), style = K.t.body, color = c.inkSoft); Spacer(Modifier.height(Space.x4))
        KButton(S.deleteAll(), { app.wipeAll(); confirm = false }, Modifier.fillMaxWidth(), kind = BtnKind.Danger, holdToConfirmMs = 1000, holdHint = S.holdToApprove())
        KButton(S.cancel(), { confirm = false }, Modifier.fillMaxWidth(), kind = BtnKind.Text)
    }
}

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = K.t.body, color = K.c.ink, modifier = Modifier.weight(1f))
        IconBtn(Lucide.chevronLeft, "$label −", onMinus); Text(value, style = K.t.bodyStrong, color = K.c.ink); IconBtn(Lucide.chevronRight, "$label +", onPlus)
    }
}
private fun clock(min: Int) = "%02d:%02d".format(((min % 1440) + 1440) % 1440 / 60, ((min % 1440) + 1440) % 1440 % 60)

@Composable
private fun NotifPage(app: AppState) {
    val s by app.store.settings.collectAsState()
    fun set(f: (Settings) -> Settings) = app.store.settings(f)
    SubPage(S.notifications(), { app.page = null }) {
        SwitchRow(s.proactive, { v -> set { it.copy(proactive = v) } }, S.nChannelProactive())
        Stepper(S.maxPushes(), "${s.maxPushes}", { set { it.copy(maxPushes = (it.maxPushes - 1).coerceAtLeast(0)) } }, { set { it.copy(maxPushes = (it.maxPushes + 1).coerceAtMost(3)) } })
        Stepper(S.briefTime(), "%d:%02d".format(s.briefHour, s.briefMinute),
            { val m = (s.briefHour * 60 + s.briefMinute - 15 + 1440) % 1440; set { it.copy(briefHour = m / 60, briefMinute = m % 60) }; Workers.brief(app.ctx, replace = true) },
            { val m = (s.briefHour * 60 + s.briefMinute + 15) % 1440; set { it.copy(briefHour = m / 60, briefMinute = m % 60) }; Workers.brief(app.ctx, replace = true) })
        Text(S.quietHours(), style = K.t.bodyStrong, color = K.c.ink)
        Stepper(S.quietFrom(), clock(s.quietStart), { set { it.copy(quietStart = (it.quietStart - 30 + 1440) % 1440) } }, { set { it.copy(quietStart = (it.quietStart + 30) % 1440) } })
        Stepper(S.quietTo(), clock(s.quietEnd), { set { it.copy(quietEnd = (it.quietEnd - 30 + 1440) % 1440) } }, { set { it.copy(quietEnd = (it.quietEnd + 30) % 1440) } })
        Stepper(S.checkIn(), S.everyNHours(s.priceWatchHours), { set { it.copy(priceWatchHours = (it.priceWatchHours - 1).coerceAtLeast(1)) } }, { set { it.copy(priceWatchHours = (it.priceWatchHours + 1).coerceAtMost(24)) } })
        KButton(S.notifications(), { app.launch(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, app.ctx.packageName)) }, kind = BtnKind.Text, icon = Lucide.settings)
    }
}

@Composable
private fun AppearancePage(app: AppState) {
    val s by app.store.settings.collectAsState()
    SubPage(S.appearance(), { app.page = null }) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) { listOf("System", "Light", "Dark").forEach { t -> KChip(themeLabel(t), selected = s.theme == t, tone = if (s.theme == t) ChipTone.Primary else ChipTone.Neutral, onClick = { app.store.settings { it.copy(theme = t) } }) } }
        SwitchRow(s.haptics, { v -> app.store.settings { it.copy(haptics = v) } }, S.haptics())
        SwitchRow(s.reduceMotion, { v -> app.store.settings { it.copy(reduceMotion = v) } }, S.reduceMotion())
        KInput(s.name, { v -> app.store.settings { it.copy(name = v.take(40)) } }, S.profileName(), label = S.profileName())
    }
}

@Composable
private fun LanguagePage(app: AppState) {
    val s by app.store.settings.collectAsState()
    SubPage(S.language(), { app.page = null }) { Lang.entries.forEach { l -> KRow(l.label, icon = if (s.lang == l.name) Lucide.check else Lucide.languages, iconTint = if (s.lang == l.name) K.c.primaryInk else K.c.inkSoft, onClick = { app.setLang(l) }) } }
}

@Composable
private fun UsagePage(app: AppState) {
    val c = K.c; val u by app.store.usage.collectAsState()
    SubPage(S.subscription(), { app.page = null }) {
        Text(S.usageToday(u.count, if (u.limit > 0) u.limit else 0), style = K.t.title2, color = c.ink)
        if (u.limit > 0) SegmentedProgress((u.count * 10 / u.limit).coerceAtMost(10), 10, color = if (u.warn || u.out) c.warning else c.accentAI)
        if (u.warn) Text(S.usageWarn(u.count, u.limit), style = K.t.body, color = c.warningInk)
        if (u.out) Text(S.usageOut(), style = K.t.body, color = c.ink)
        Text(S.serverLabel(), style = K.t.caption, color = c.inkSoft)
    }
}

@Composable
private fun AuditPage(app: AppState) {
    val c = K.c
    val lines = remember { app.store.audit.readAll() }; val bad = remember { app.store.audit.verify() }
    SubPage(S.auditTrail(), { app.page = null }) {
        IconLabel(if (bad == null) Lucide.shieldCheck else Lucide.triangleAlert, if (bad == null) "${lines.size} ✓" else "#$bad ✗", if (bad == null) c.successInk else c.warningInk)
        lines.takeLast(300).reversed().forEach { l ->
            Column {
                Text(dayTime(l.at) + " · " + l.type.name + (if (l.runId != "-") " · " + l.runId.take(6) else ""), style = K.t.caption, color = if (l.type == AuditLog.Type.Planned) c.accentAI else c.inkSoft)
                Text(l.text, style = K.t.body.forText(l.text), color = c.ink)
            }
        }
    }
}
