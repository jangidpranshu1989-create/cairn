package app.kairo.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kairo.core.MdText
import app.kairo.data.*
import app.kairo.l10n.S
import app.kairo.system.Exporter
import app.kairo.ui.app.AppState
import app.kairo.ui.components.*
import app.kairo.ui.mascot.Mascot
import app.kairo.ui.mascot.MascotState
import app.kairo.ui.md.Markdown
import app.kairo.ui.theme.*

fun stepIcon(kind: String): ImageVector = when (kind) {
    "search" -> Lucide.search; "found" -> Lucide.link; "read" -> Lucide.globe; "file" -> Lucide.filePen; "download" -> Lucide.download
    "look" -> Lucide.calendar; "plan" -> Lucide.listTodo; "task" -> Lucide.listChecks; else -> Lucide.sparkles
}
/** The mascot follows what Kairo is really doing: thinking while the model runs, working while it searches, reads or writes. */
fun mascotFor(kind: String?): MascotState = when (kind) { "search", "found", "read", "file", "download", "task" -> MascotState.Working; else -> MascotState.Thinking }

/**
 * The live view while Kairo works: the animated mascot, the current real step ("Search: …", "Padh raha hoon …"),
 * and the steps already done. Each line appears the moment the tool call starts; nothing here is simulated.
 */
@Composable
fun LiveActivity(steps: List<Step>) {
    val c = K.c
    val cur = steps.lastOrNull()
    val sources = steps.lastOrNull { it.kind == "found" }?.text
    KCard(Modifier.fillMaxWidth().animateContentSize(), color = c.surface, contentPadding = Space.x4) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Mascot(mascotFor(cur?.kind), 40.dp)
            Spacer(Modifier.width(Space.x3))
            Column(Modifier.weight(1f)) {
                AnimatedContent(cur?.text ?: S.stepThinking(), transitionSpec = { (fadeIn(tween(220)) + slideInVertically { it / 3 }) togetherWith fadeOut(tween(120)) }, label = "step") { t ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t, style = K.t.bodyStrong.forText(t), color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).semantics { liveRegion = LiveRegionMode.Polite })
                        Spacer(Modifier.width(Space.x1)); WorkingDots()
                    }
                }
                if (sources != null) Text(sources, style = K.t.caption, color = c.accentAI)
            }
        }
        val done = steps.dropLast(1).filter { it.kind != "think" && it.kind != "found" }.takeLast(5)
        if (done.isNotEmpty()) {
            Spacer(Modifier.height(Space.x3))
            Column(verticalArrangement = Arrangement.spacedBy(Space.x2)) { done.forEach { StepLine(it, done = true) } }
        }
    }
}

@Composable
private fun StepLine(s: Step, done: Boolean) {
    val c = K.c
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(if (done) c.successInk.copy(alpha = 0.12f) else c.surfaceAlt), contentAlignment = Alignment.Center) {
            Icon(if (done && s.kind != "found") Lucide.check else stepIcon(s.kind), null, tint = if (done) c.successInk else c.inkSoft, modifier = Modifier.size(13.dp))
        }
        Spacer(Modifier.width(Space.x2))
        Text(s.text, style = K.t.body.forText(s.text), color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Three dots that pulse one after another while a step is running. */
@Composable
private fun WorkingDots() {
    val c = K.c
    if (K.prefs.reduceMotion) { Text("…", style = K.t.bodyStrong, color = c.inkSoft); return }
    val t by rememberInfiniteTransition(label = "dots").animateFloat(0f, 3f, infiniteRepeatable(tween(1200, easing = LinearEasing)), label = "d")
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(3) { i -> val on = (t - i).let { if (it < 0) it + 3 else it } < 1f
            Box(Modifier.size(5.dp).scale(if (on) 1.25f else 1f).alpha(if (on) 1f else 0.35f).clip(CircleShape).background(c.primary)) }
    }
}

/** On a finished reply: "7 steps · 9 sources", tap to see exactly what Kairo did. */
@Composable
fun StepsSummary(steps: List<Step>, sources: Int) {
    val shown = steps.filter { it.kind != "think" }; if (shown.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    val c = K.c
    Column(Modifier.animateContentSize()) {
        Row(Modifier.clip(Radii.chip).clickable { open = !open }.padding(vertical = Space.x1, horizontal = Space.x1), verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.listTodo, null, tint = c.inkSoft, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(Space.x2))
            Text(S.stepsSummary(shown.size, sources), style = K.t.caption, color = c.inkSoft)
            Icon(Lucide.chevronDown, null, tint = c.inkSoft, modifier = Modifier.size(16.dp).scale(1f, if (open) -1f else 1f))
        }
        if (open) Column(Modifier.padding(start = Space.x1, top = Space.x2), verticalArrangement = Arrangement.spacedBy(Space.x2)) { shown.forEach { StepLine(it, done = true) } }
    }
}

fun humanSize(b: Long): String = when { b >= 1_048_576 -> "%.1f MB".format(b / 1_048_576.0); b >= 1024 -> "${b / 1024} KB"; else -> "$b B" }

/** A real file in chat: type, name, size, a short preview, Open and Share. Only shown for files that exist. */
@Composable
fun FileCard(app: AppState, f: FileRef) {
    val c = K.c
    val exists = remember(f.path) { java.io.File(f.path).let { it.isFile && it.length() > 0 } }
    val ext = f.name.substringAfterLast('.', "").uppercase()
    KCard(Modifier.fillMaxWidth(), color = c.surface, contentPadding = Space.x4) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(c.primary.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(if (f.mime.startsWith("image/")) Lucide.image else Lucide.fileText, null, tint = c.primary, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.width(Space.x3))
            Column(Modifier.weight(1f)) {
                Text(f.name, style = K.t.bodyStrong.forText(f.name), color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("$ext · ${humanSize(f.size)}", style = K.t.caption, color = c.inkSoft)
            }
        }
        if (f.preview.isNotBlank()) { Spacer(Modifier.height(Space.x3))
            Text(f.preview, style = K.t.body.forText(f.preview), color = c.inkSoft, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.surfaceAlt).padding(Space.x3)) }
        Spacer(Modifier.height(Space.x3))
        if (exists) Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
            KButton(S.fileOpen(), { app.openFile(f) }, icon = Lucide.externalLink)
            KButton(S.share(), { app.shareFile(f) }, kind = BtnKind.Secondary, icon = Lucide.share2)
        } else Text(S.fileNotMade(), style = K.t.caption, color = c.dangerInk)
    }
}

/** A document saved in Make by this reply, as a small card that opens it. */
@Composable
fun DocCard(app: AppState, docId: String) {
    val docs by app.store.docs.collectAsState()
    val d = docs.firstOrNull { it.id == docId } ?: return
    val c = K.c
    KCard(Modifier.fillMaxWidth(), color = c.surface, onClick = { app.openDoc = d.id }, contentPadding = Space.x4) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(kindIcon(d.kind), null, tint = c.primary, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(Space.x3))
            Column(Modifier.weight(1f)) {
                Text(d.title, style = K.t.bodyStrong.forText(d.title), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(S.docInMake() + " · " + MdText.preview(d.md, 80), style = K.t.caption, color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Lucide.chevronRight, null, tint = c.inkSoft, modifier = Modifier.size(18.dp))
        }
    }
}

/** Export choices in one menu (PDF, DOCX, Markdown, Share), so the content stays first. */
@Composable
fun ExportMenu(app: AppState, d: Doc, extra: List<Pair<String, () -> Unit>> = emptyList()) {
    var open by remember { mutableStateOf(false) }
    val c = K.c
    Box {
        IconBtn(Lucide.ellipsis, S.more(), { open = true }, size = 40.dp, iconSize = 20.dp)
        DropdownMenu(open, { open = false }, modifier = Modifier.background(c.surface)) {
            extra.forEach { (label, act) -> DropdownMenuItem(text = { Text(label, style = K.t.body, color = c.ink) }, onClick = { open = false; act() }) }
            DropdownMenuItem(text = { Text(S.share(), style = K.t.body, color = c.ink) }, leadingIcon = { Icon(Lucide.share2, null, tint = c.inkSoft) }, onClick = { open = false; app.share(d.title + "\n\n" + MdText.strip(d.md)) })
            listOf("PDF" to "pdf", "DOCX" to "docx", "Markdown" to "md").forEach { (label, fmt) ->
                DropdownMenuItem(text = { Text(S.export() + " " + label, style = K.t.body, color = c.ink) }, leadingIcon = { Icon(Lucide.download, null, tint = c.inkSoft) },
                    onClick = { open = false; app.exportDoc(d, fmt) })
            }
        }
    }
}

/** Today's brief inside chat: content first, the clash once with "Kaunsi rakhun?", exports in the ⋯ menu. */
@Composable
fun BriefInline(app: AppState, docId: String) {
    val docs by app.store.docs.collectAsState()
    val d = docs.firstOrNull { it.id == docId } ?: return
    val c = K.c
    KCard(Modifier.fillMaxWidth(), color = c.surface, contentPadding = Space.x4) {
        Box(Modifier.fillMaxWidth()) {
            Markdown(d.md, Modifier.padding(end = 36.dp), sources = d.sources, style = K.t.body,
                onToggle = { nth, checked -> app.store.putDoc(d.copy(md = toggleCheck(d.md, nth, checked), updated = Store.now())) },
                onClash = { k, keepA -> app.keepClash(d.id, k, keepA) })
            Box(Modifier.align(Alignment.TopEnd)) { ExportMenu(app, d, listOf(S.readFullBrief() to { app.openDoc = d.id })) }
        }
    }
}

/** One-tap replies under a message: daily brief times, or "Abhi nahi". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Offers(app: AppState, chat: Chat, m: Msg) {
    if (m.offers.isEmpty()) return
    val c = K.c; val s by app.store.settings.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(Space.x2)) {
        if (m.kind == "brief") Text(S.briefOfferDaily("%02d:%02d".format(s.briefHour, s.briefMinute)), style = K.t.body, color = c.ink)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.x2), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
            m.offers.forEach { o ->
                val label = if (o.startsWith("time:")) o.removePrefix("time:") else S.briefNoThanks()
                KChip(label, icon = if (o.startsWith("time:")) Lucide.clock else null, tone = if (o.startsWith("time:")) ChipTone.Neutral else ChipTone.Neutral, onClick = { app.offer(chat.id, m.id, o) })
            }
        }
    }
}
