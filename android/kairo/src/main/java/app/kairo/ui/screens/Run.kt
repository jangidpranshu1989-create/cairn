package app.kairo.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.kairo.core.*
import app.kairo.data.*
import app.kairo.l10n.S
import app.kairo.ui.app.AppState
import app.kairo.ui.components.*
import app.kairo.ui.mascot.Mascot
import app.kairo.ui.mascot.MascotState
import app.kairo.ui.theme.*

/** Status chip. Retries never show red; only Stuck (every fallback failed) uses the danger tone. */
@Composable
fun StatusChip(r: Run) {
    val (label, tone, icon) = when (r.status) {
        RunStatus.Planning -> Triple(S.stPlanning(), ChipTone.AI, Lucide.sparkles)
        RunStatus.Working -> Triple(S.stWorking(), ChipTone.AI, Lucide.sparkles)
        RunStatus.NeedsYou -> Triple(if (r.askedDone) S.doneQuestion() else S.stNeedsYou(), ChipTone.Primary, Lucide.hand)
        RunStatus.Done -> Triple(S.stDone(), ChipTone.Success, Lucide.circleCheck)
        RunStatus.Stuck -> Triple(S.stStuck(), ChipTone.Danger, Lucide.circleAlert)
        RunStatus.Paused -> Triple(S.stPaused(), ChipTone.Neutral, Lucide.pause)
        RunStatus.Cancelled -> Triple(S.cancel(), ChipTone.Neutral, Lucide.x)
    }
    KChip(label, tone = tone, icon = icon)
}

fun mascotFor(r: Run) = when (r.status) {
    RunStatus.Planning -> MascotState.Thinking; RunStatus.Working -> MascotState.Working; RunStatus.NeedsYou -> MascotState.NeedsYou
    RunStatus.Done -> MascotState.Happy; RunStatus.Paused, RunStatus.Cancelled -> MascotState.Sleeping; RunStatus.Stuck -> MascotState.NeedsYou
}

/** The run card (Section 4.4): one human sentence, segmented progress, and what the user can do right now. */
@Composable
fun RunCard(app: AppState, r: Run, compact: Boolean = false, primary: Boolean = true) {
    val c = K.c; val pk = if (primary) BtnKind.Primary else BtnKind.Secondary
    KCard(Modifier.fillMaxWidth(), accentEdge = if (r.active) c.accentAI else null, onClick = { app.openRun = r.id }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Mascot(mascotFor(r), 32.dp); Spacer(Modifier.width(Space.x3))
            Column(Modifier.weight(1f)) {
                Text(r.title, style = K.t.bodyStrong.forText(r.title), color = c.ink, maxLines = 1)
                Spacer(Modifier.height(2.dp)); StatusChip(r)
            }
        }
        Spacer(Modifier.height(Space.x2))
        Text(r.sentence, style = K.t.body.forText(r.sentence), color = c.inkSoft, maxLines = if (compact) 2 else 6)
        if (r.active && r.stepsTotal > 0) { Spacer(Modifier.height(Space.x3)); SegmentedProgress(r.stepsDone.coerceAtMost(r.stepsTotal), r.stepsTotal) }
        r.events.lastOrNull()?.takeIf { it.kind == "retry" && r.active }?.let { Spacer(Modifier.height(Space.x2)); IconLabel(Lucide.clock, S.softRetry()) }
        if (app.stalled(r)) {
            Spacer(Modifier.height(Space.x3))
            Text(S.stalled(), style = K.t.body, color = c.ink)
            Spacer(Modifier.height(Space.x2)); KButton(S.resume(), { app.k.agent.resume(r.id) }, kind = BtnKind.Secondary, icon = Lucide.play)
        }
        if (compact) return@KCard
        val p = r.pending; val ask = r.ask
        when {
            p != null -> { Spacer(Modifier.height(Space.x3)); KButton(S.details(), { app.approvalFor = r.id }, Modifier.fillMaxWidth(), kind = pk, icon = Lucide.shieldCheck) }
            ask != null -> { Spacer(Modifier.height(Space.x3)); HandoffCard(app, r, ask, primary) }
            r.askedDone -> {
                Spacer(Modifier.height(Space.x3))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                    KButton(S.markDone(), { app.k.agent.markDone(r.id) }, Modifier.weight(1f), kind = pk, icon = Lucide.check)
                    KButton(S.tryAgain(), { app.k.agent.notDone(r.id, "") }, Modifier.weight(1f), kind = BtnKind.Secondary)
                }
            }
            r.status == RunStatus.Stuck -> { Spacer(Modifier.height(Space.x3))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                    KButton(S.tryAgain(), { app.k.agent.notDone(r.id, "Try again, another way.") }, Modifier.weight(1f), kind = BtnKind.Secondary, icon = Lucide.refreshCw)
                    KButton(S.checkYourself(), { app.takeOver(r) }, Modifier.weight(1f), kind = BtnKind.Text)
                } }
        }
        if (r.active || r.status == RunStatus.Paused) {
            Spacer(Modifier.height(Space.x2))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
                KButton(S.takeOver(), { app.takeOver(r) }, kind = BtnKind.Text, icon = Lucide.mousePointerClick)
                if (r.paused) KButton(S.resume(), { app.k.agent.resume(r.id) }, kind = BtnKind.Text, icon = Lucide.play)
                else KButton(S.pause(), { app.k.agent.pause(r.id) }, kind = BtnKind.Text, icon = Lucide.pause)
                KButton(S.stop(), { app.k.agent.stop(r.id) }, kind = BtnKind.Text, icon = Lucide.square)
            }
        }
    }
}

/** Run details: everything done and planned, from the run's events and the audit log. */
@Composable
fun RunDetail(app: AppState, runId: String) {
    val runs by app.store.runs.collectAsStateSafe()
    val r = runs.firstOrNull { it.id == runId } ?: return
    val c = K.c
    KSheet(onDismiss = { app.openRun = null }) {
        Column(Modifier.verticalScrollSafe(), verticalArrangement = Arrangement.spacedBy(Space.x3)) {
            RunCard(app, r)
            SectionHeader(S.activity())
            r.events.takeLast(60).reversed().forEach { e ->
                val (icon, tint) = when (e.kind) {
                    "retry" -> Lucide.clock to c.inkFaint
                    "fail" -> Lucide.circleAlert to c.dangerInk
                    "done" -> Lucide.circleCheck to c.successInk
                    "approve", "ask" -> Lucide.hand to c.primaryInk
                    "warn", "blocked" -> Lucide.shieldCheck to c.warningInk
                    "page" -> Lucide.globe to c.inkSoft
                    else -> Lucide.sparkles to c.accentAI
                }
                Row(verticalAlignment = Alignment.Top) {
                    Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp).padding(top = 2.dp)); Spacer(Modifier.width(Space.x2))
                    Column { Text(e.text, style = K.t.body.forText(e.text), color = c.ink); Text(hm(e.at), style = K.t.caption, color = c.inkSoft) }
                }
            }
            val planned = remember(r.updatedAt) { app.store.audit.planned(r.id).takeLast(8) }
            if (planned.isNotEmpty()) { SectionHeader(S.planned()); planned.forEach { Text("• " + it.text, style = K.t.body.forText(it.text), color = c.inkSoft) } }
            if (r.sources.isNotEmpty()) { SourceChips(r.sources) { app.k.bridge.open(it.url) } }
            KButton(S.exportLog(), { app.share(app.store.audit.readAll().filter { it.runId == r.id }.joinToString("\n") { "${dayTime(it.at)}  ${it.type}  ${it.text}" }) }, kind = BtnKind.Secondary, icon = Lucide.download)
        }
    }
}

@Composable
fun <T> kotlinx.coroutines.flow.StateFlow<T>.collectAsStateSafe(): State<T> = collectAsState()

// ---------------------------------------------------------------- handoff (Section 6)

@Composable
fun HandoffCard(app: AppState, r: Run, ask: Ask, primary: Boolean = true) {
    val pk = if (primary) BtnKind.Primary else BtnKind.Secondary
    val c = K.c
    val site = ask.site.ifBlank { r.lastUrl?.let { Source(it, "").domain }.orEmpty() }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceAlt).padding(Space.x4), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
        @Composable fun why(w: String, next: String) {
            if (w.isNotBlank()) Text(w, style = K.t.body.forText(w), color = c.inkSoft)
            if (next.isNotBlank()) Text(next, style = K.t.caption.forText(next), color = c.inkSoft)
        }
        when (ask.reason) {
            HandoffReason.LoginRequired -> {
                Text(S.hLoginTitle(site), style = K.t.bodyStrong.forText(site), color = c.ink)
                why(S.hLoginWhy(), S.hLoginNext())
                var share by remember { mutableStateOf(false) }
                if (!share) {
                    KButton(S.hLoginBrowser(), { app.k.bridge.open("https://$site") }, Modifier.fillMaxWidth(), icon = Lucide.lock, kind = pk)
                    KButton(S.hCaptchaDone(), { app.answer(r.id, Answer.DoneInBrowser) }, Modifier.fillMaxWidth(), kind = BtnKind.Secondary)
                    KButton(S.hLoginShare(), { share = true }, kind = BtnKind.Text, icon = Lucide.keyRound)
                } else {
                    var u by remember { mutableStateOf("") }; var p by remember { mutableStateOf("") }
                    KInput(u, { u = it }, S.hUser(), leading = Lucide.user, keyboard = KeyboardOptions(keyboardType = KeyboardType.Email))
                    KInput(p, { p = it }, S.hPass(), leading = Lucide.keyRound, keyboard = KeyboardOptions(keyboardType = KeyboardType.Password), visual = PasswordVisualTransformation())
                    IconLabel(Lucide.shieldCheck, S.hCredNote(), c.successInk)
                    KButton(S.next(), { app.saveLogin(r.id, site, u, p) }, Modifier.fillMaxWidth(), enabled = u.isNotBlank() && p.isNotBlank(), icon = Lucide.lock, kind = pk)
                }
            }
            HandoffReason.OtpRequired -> {
                Text(S.hOtpTitle(site), style = K.t.bodyStrong.forText(site), color = c.ink); why(S.hOtpWhy(), "")
                OtpBoxes { app.otp(r.id, it) }
            }
            HandoffReason.AddressNeeded -> {
                Text(S.hAddrTitle(), style = K.t.bodyStrong, color = c.ink)
                ask.options.forEach { a -> KRow(a, icon = Lucide.mapPin, onClick = { app.answer(r.id, Answer.Value(a)) }) }
                var label by remember { mutableStateOf("") }; var line by remember { mutableStateOf("") }
                Text(S.hAddrNew(), style = K.t.caption, color = c.inkSoft)
                KInput(label, { label = it }, S.hAddrLabel())
                KInput(line, { line = it }, S.hAddrLine(), singleLine = false)
                KButton(S.save(), { app.answer(r.id, Answer.Value(listOf(label, line).filter { it.isNotBlank() }.joinToString(": "))) }, Modifier.fillMaxWidth(), enabled = line.length > 8, kind = pk)
            }
            HandoffReason.Captcha -> {
                Text(S.hCaptchaTitle(site), style = K.t.bodyStrong.forText(site), color = c.ink); why(S.hCaptchaWhy(), "")
                KButton(S.hLoginBrowser(), { app.k.bridge.open(r.lastUrl ?: "https://$site") }, Modifier.fillMaxWidth(), icon = Lucide.externalLink, kind = pk)
                KButton(S.hCaptchaDone(), { app.answer(r.id, Answer.DoneInBrowser) }, Modifier.fillMaxWidth(), kind = BtnKind.Secondary)
            }
            HandoffReason.AmbiguousChoice -> {
                Text(ask.field.ifBlank { S.hChoiceTitle() }, style = K.t.bodyStrong.forText(ask.field), color = c.ink); why(ask.why.takeIf { it != ask.field }.orEmpty(), ask.next)
                ask.options.forEach { o -> KRow(o, onClick = { app.answer(r.id, Answer.Value(o)) }, trailing = { Icon(Lucide.chevronRight, null, tint = c.inkSoft) }) }
                if (ask.options.isEmpty()) { var v by remember { mutableStateOf("") }; KInput(v, { v = it }, S.composerHint()); KButton(S.send(), { app.answer(r.id, Answer.Value(v)) }, enabled = v.isNotBlank(), kind = pk) }
            }
            HandoffReason.PermissionNeeded -> {
                Text(S.hPermTitle(ask.why.ifBlank { site }), style = K.t.bodyStrong, color = c.ink)
                if (!app.k.bridge.available()) { Text(S.openBrowserFirst(), style = K.t.body, color = c.inkSoft)
                    KButton(S.installBrowser(), { app.k.bridge.install() }, kind = BtnKind.Secondary, icon = Lucide.globe) }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                    KButton(S.okGotIt(), { app.answer(r.id, Answer.Value("granted")) }, Modifier.weight(1f), kind = pk)
                    KButton(S.skip(), { app.answer(r.id, Answer.Value("denied")) }, Modifier.weight(1f), kind = BtnKind.Secondary)
                }
            }
            HandoffReason.PaymentNeeded -> {
                Text(S.hPayTitle(), style = K.t.bodyStrong, color = c.ink); why(ask.why, ask.next)
                KButton(S.okGotIt(), { app.answer(r.id, Answer.Value("use UPI through propose_action")) }, Modifier.fillMaxWidth(), kind = pk)
            }
            HandoffReason.OutcomeUnknown -> {
                Text(S.outcomeUnknown(), style = K.t.body, color = c.ink)
                Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                    KButton(S.outcomeYes(), { app.answer(r.id, Answer.Value("yes")) }, Modifier.weight(1f), kind = BtnKind.Secondary)
                    KButton(S.outcomeNo(), { app.answer(r.id, Answer.Value("no")) }, Modifier.weight(1f), kind = BtnKind.Secondary)
                }
                KButton(S.checkYourself(), { app.k.bridge.open(r.lastUrl ?: "https://$site") }, kind = BtnKind.Text, icon = Lucide.externalLink)
            }
        }
        KButton(S.cancel(), { app.answer(r.id, Answer.Cancel) }, kind = BtnKind.Text)
    }
}

/** Six boxes; the code goes to the vault and straight into the page, never into chat. */
@Composable
fun OtpBoxes(onDone: (String) -> Unit) {
    val c = K.c; var v by remember { mutableStateOf("") }; val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    BasicTextField(v, { n -> val d = n.filter(Char::isDigit).take(6); v = d; if (d.length == 6) onDone(d) }, Modifier.focusRequester(fr).semantics { contentDescription = "OTP" },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), decorationBox = {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                repeat(6) { i -> val ch = v.getOrNull(i)
                    Box(Modifier.size(width = 44.dp, height = 52.dp).clip(RoundedCornerShape(12.dp)).background(c.surface)
                        .border(if (i == v.length) 2.dp else 1.dp, if (i == v.length) c.primary else c.line, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                        Text(ch?.toString() ?: "", style = K.t.title2, color = c.ink) } }
            } })
}

// ---------------------------------------------------------------- approval sheet (Section 5)

@Composable
fun ApprovalSheet(app: AppState, runId: String) {
    val runs by app.store.runs.collectAsStateSafe()
    val r = runs.firstOrNull { it.id == runId }; val p = r?.pending
    if (r == null || p == null) { app.approvalFor = null; return }
    val c = K.c; val a = p.action
    var content by remember(p.key) { mutableStateOf(a.content) }
    var editing by remember(p.key) { mutableStateOf(false) }
    var always by remember(p.key) { mutableStateOf(false) }
    val over = a.totalRupees != null && r.capRupees != null && a.totalRupees > r.capRupees + 0.001
    KSheet(onDismiss = { app.approvalFor = null }) {
        Column(Modifier.verticalScrollSafe(), verticalArrangement = Arrangement.spacedBy(Space.x3)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mascot(MascotState.NeedsYou, 36.dp); Spacer(Modifier.width(Space.x3))
                Text(S.approvalTitle(), style = K.t.title2, color = c.ink, modifier = Modifier.weight(1f))
                KChip(when (p.risk) { "Low" -> S.riskLow(); "Medium" -> S.riskMedium(); else -> S.riskHigh() }, tone = when (p.risk) { "Low" -> ChipTone.Success; "Medium" -> ChipTone.Warning; else -> ChipTone.Primary })
            }
            @Composable fun field(label: String, value: String?, icon: androidx.compose.ui.graphics.vector.ImageVector) { if (!value.isNullOrBlank()) KRow(value, subtitle = label, icon = icon) }
            field(S.fWhere(), a.destination, Lucide.globe)
            field(S.fTo(), a.recipients.joinToString(", "), Lucide.user)
            if (a.items.isNotEmpty()) {
                Text(S.fItems(), style = K.t.caption, color = c.inkSoft)
                a.items.forEach { i -> Row { Text("${i.qty} × ${i.name}", style = K.t.body.forText(i.name), color = c.ink, modifier = Modifier.weight(1f)); i.priceRupees?.let { Text("₹" + fmt(it * i.qty), style = K.t.body, color = c.ink) } } }
            }
            field(S.fTotal(), a.totalRupees?.let { "₹" + fmt(it) }, Lucide.indianRupee)
            field(S.fAddress(), a.address, Lucide.mapPin)
            field(S.fPayment(), a.paymentMethod ?: if (a.kind == ActionKind.Pay) "UPI · " + a.upiVpa.orEmpty() else null, Lucide.indianRupee)
            if (a.content.isNotBlank()) {
                Text(S.fContent(), style = K.t.caption, color = c.inkSoft)
                if (editing) KInput(content, { content = it }, S.fContent(), singleLine = false)
                else Text(content, style = K.t.body.forText(content), color = c.ink, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.surfaceAlt).padding(Space.x3))
                if (a.kind in setOf(ActionKind.SendEmail, ActionKind.SendMessage, ActionKind.PostPublic)) KButton(if (editing) S.save() else S.edit(), { editing = !editing }, kind = BtnKind.Text, icon = Lucide.pencil)
            }
            r.capRupees?.let { cap -> if (a.totalRupees != null) IconLabel(Lucide.gauge, S.fCap() + ": ₹" + fmt(cap)) }
            p.mismatches.forEach { m -> IconLabel(Lucide.triangleAlert, S.blockedVerifier(m), c.warningInk) }
            if (over) IconLabel(Lucide.triangleAlert, S.blockedCap(fmt(a.totalRupees!!), fmt(r.capRupees!!)), c.warningInk)
            if (a.kind == ActionKind.Pay) IconLabel(Lucide.info, S.upiNote())
            Text(if (a.reversible) S.canUndo() else S.cannotUndo(), style = K.t.caption, color = c.inkSoft)
            if (p.ruleAllowed) KSwitch(always, { always = it }, S.alwaysAllow())
            val edited = if (content != a.content) a.copy(content = content) else null
            val label = if (a.kind == ActionKind.Pay) S.payInUpi() else S.approve()
            KButton(label, { app.approve(r.id, edited, always && p.ruleAllowed) }, Modifier.fillMaxWidth(), enabled = !over && p.mismatches.isEmpty() || (!over && edited != null),
                holdToConfirmMs = if (p.hold) 1000 else 0, holdHint = if (p.hold) S.holdToApprove() else "")
            KButton(S.cancel(), { app.reject(r.id) }, Modifier.fillMaxWidth(), kind = BtnKind.Secondary)
        }
    }
}

fun fmt(d: Double) = if (d % 1.0 == 0.0) "%,d".format(d.toLong()) else "%,.2f".format(d)
