package app.cairn.chat.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.cairn.chat.data.Api
import app.cairn.chat.data.Art
import app.cairn.chat.data.Chat
import app.cairn.chat.data.Img
import app.cairn.chat.data.Msg
import org.json.JSONObject
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun UserBubble(m: Msg) {
    val ctx = LocalContext.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        m.page?.let { p ->
            Row(Modifier.padding(bottom = 6.dp).widthIn(max = 280.dp).clip(RoundedCornerShape(12.dp)).background(C.agentSoft).clickable { openLink(ctx, p.url) }.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Globe, null, Modifier.size(14.dp), tint = C.agent); Spacer(Modifier.width(6.dp))
                Text(p.title, color = C.text, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (m.attachments.isNotEmpty()) FlowRow(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            m.attachments.forEach { a ->
                if (a.kind == "image" && a.id != null) NetImage(Api.abs("blob/${a.id}"), Modifier.size(112.dp).clip(RoundedCornerShape(18.dp)).background(C.surface2))
                else if (a.fileKind == "voice") VoiceChip(a.duration)
                else Row(Modifier.clip(RoundedCornerShape(14.dp)).background(C.surface2).border(1.dp, C.line, RoundedCornerShape(14.dp)).padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val (ic, tint) = kindIcon(a.fileKind)
                    Box(Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(tint.copy(alpha = .16f)), contentAlignment = Alignment.Center) { Icon(ic, null, Modifier.size(15.dp), tint = tint) }
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(a.name, color = C.text, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
                        Text(listOf(kindLabel(a.fileKind, a.name), humanSize(a.size)).filter { it.isNotBlank() }.joinToString(" · "), color = C.faint, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
        }
        if (m.content.isNotBlank()) Box {
            Text(m.content, color = C.text, style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(start = 56.dp).widthIn(max = 330.dp).clip(RoundedCornerShape(24.dp, 24.dp, 8.dp, 24.dp)).background(C.bubble)
                    .border(1.dp, C.line, RoundedCornerShape(24.dp, 24.dp, 8.dp, 24.dp))
                    .combinedClickable(onClick = {}, onLongClick = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); menu = true }).padding(horizontal = 16.dp, vertical = 11.dp))
            DropdownMenu(menu, { menu = false }, containerColor = C.surface2) {
                DropdownMenuItem(text = { Text("Copy", color = C.text) }, leadingIcon = { Icon(Ic.Copy, null, tint = C.muted) }, onClick = { menu = false; copyText(ctx, m.content) })
                if (m.id != null && !Chat.busy) DropdownMenuItem(text = { Text("Edit", color = C.text) }, leadingIcon = { Icon(Ic.Edit, null, tint = C.muted) }, onClick = { menu = false; Ui.editing = m.id; Ui.draft = m.content })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantMessage(m: Msg, isLast: Boolean) {
    val ctx = LocalContext.current
    val link: (String) -> Unit = { openLink(ctx, it) }
    var viewing by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
            // While Cairn works, the top stone of its mark lifts and settles, like it's breathing.
            val lift = if (m.streaming) rememberInfiniteTransition(label = "lift").animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "l").value else 0f
            Logo(20.dp, lift = lift)
            Spacer(Modifier.width(8.dp))
            Text("Cairn", color = C.text, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.1).sp))
            if (m.voice) { Spacer(Modifier.width(6.dp)); Icon(Ic.AudioLines, "Voice", Modifier.size(13.dp), tint = C.faint) }
        }
        ThinkingPanel(m)
        if (m.pages.isNotEmpty()) BrowsePreview(m, link)
        if (m.sources.isNotEmpty() && !(m.streaming && m.content.isBlank())) LazyRow(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(m.sources.toList()) { s ->
                Column(Modifier.width(176.dp).clip(RoundedCornerShape(16.dp)).background(C.surface).border(1.dp, C.line, RoundedCornerShape(16.dp)).clickable { link(s.url) }.padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Favicon(s.url, 16.dp)
                        Spacer(Modifier.width(6.dp)); Text(s.site.ifBlank { siteName(s.url) }, color = C.muted, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(6.dp)); Text("${s.n}", color = C.faint, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(s.title, color = C.text, fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        m.cards.forEach { LiveCard(it) }
        if (m.content.isNotBlank()) Markdown(m.content, m.sources, link, streaming = m.streaming, fresh = m.fresh)
        if (m.streaming && m.content.isNotBlank()) TypingDots()
        if (m.images.isNotEmpty()) ImageGrid(m.images) { viewing = it }
        m.arts.forEach { a -> ArtCard(a) }
        if (m.memories.isNotEmpty()) MemoryNote(m.memories.toList())
        m.files.forEach { f ->
            val ready = m.id != null
            Row(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.surface).border(1.dp, C.line, RoundedCornerShape(14.dp))
                .clickable(enabled = ready) { download(ctx, Api.fileUrl(m.id!!, f.id), f.name) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(C.agentSoft), contentAlignment = Alignment.Center) {
                    Icon(if (f.format == "pdf") Ic.PictureAsPdf else Ic.FileText, null, Modifier.size(20.dp), tint = C.agent)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(f.name, color = C.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(f.label.ifBlank { f.format.uppercase(Locale.ROOT) }, color = C.faint, fontSize = 12.sp)
                }
                if (ready) Icon(Ic.Download, "Download", Modifier.size(20.dp), tint = C.muted) else CircularProgressIndicator(Modifier.size(18.dp), color = C.agent, strokeWidth = 2.dp)
            }
        }
        m.error?.let { e ->
            Row(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.err.copy(alpha = .1f)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.WarningAmber, null, Modifier.size(16.dp), tint = C.err); Spacer(Modifier.width(8.dp))
                Text(e, color = C.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                if (isLast && !Chat.busy) Text("Retry", color = C.agent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.clickable { retry(m) }.padding(6.dp))
            }
        }
        if (!m.streaming && (m.content.isNotBlank() || m.images.isNotEmpty())) Row(Modifier.padding(top = 4.dp).offset(x = (-8).dp), verticalAlignment = Alignment.CenterVertically) {
            var copied by remember { mutableStateOf(false) }
            LaunchedEffect(copied) { if (copied) { kotlinx.coroutines.delay(1500); copied = false } }
            val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
            Act(if (copied) Ic.Check else Ic.Copy, "Copy") { copyText(ctx, m.content); copied = true; haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) }
            val key = m.id ?: m.hashCode().toString()
            Act(if (Speaker.speakingId == key) Ic.Stop else Ic.Volume, "Read aloud") { Speaker.toggle(key, m.content) }
            Act(Ic.ThumbsUp, "Good response", if (m.feedback == 1) C.agent else C.faint) { m.feedback = if (m.feedback == 1) 0 else 1; haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) }
            Act(Ic.ThumbsDown, "Bad response", if (m.feedback == -1) C.agent else C.faint) { m.feedback = if (m.feedback == -1) 0 else -1; haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) }
            if (isLast && !Chat.busy) Act(Ic.Refresh, "Regenerate") { retry(m) }
            Act(Ic.Share, "Share") { shareText(ctx, m.content + m.sources.joinToString("") { "\n[${it.n}] ${it.url}" }) }
        }
        if (isLast && !m.streaming && !Chat.busy && m.suggestions.isNotEmpty()) Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            m.suggestions.forEachIndexed { i, sg ->
                val stillShot = androidx.compose.ui.platform.LocalInspectionMode.current
                val shown = remember(sg) { androidx.compose.animation.core.Animatable(if (stillShot) 1f else 0f) }
                LaunchedEffect(sg) { kotlinx.coroutines.delay(60L * i); shown.animateTo(1f, tween(260)) }
                Row(Modifier.graphicsLayer { alpha = shown.value; translationY = (1f - shown.value) * 14f }
                    .clip(RoundedCornerShape(16.dp)).border(1.dp, C.line2, RoundedCornerShape(16.dp)).clickable { Chat.send(sg) }.padding(start = 12.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.CornerDownRight, null, Modifier.size(14.dp), tint = C.faint); Spacer(Modifier.width(8.dp))
                    Text(sg, color = C.text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    viewing?.let { i -> ImageViewer(m.images.toList(), i) { viewing = null } }
}

/** Animated "Thinking" label: a soft highlight sweeps across the text. */
@Composable
fun Shimmer(text: String) {
    val x = rememberInfiniteTransition(label = "sh").animateFloat(-1f, 2f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "x").value
    val brush = androidx.compose.ui.graphics.Brush.linearGradient(listOf(C.faint, C.text, C.faint),
        start = androidx.compose.ui.geometry.Offset(x * 220f - 120f, 0f), end = androidx.compose.ui.geometry.Offset(x * 220f + 120f, 0f))
    Text(text, style = MaterialTheme.typography.bodyMedium.copy(brush = brush, fontWeight = FontWeight.Medium))
}

/** Photos and images: one large, or a tidy grid. Real photos carry a small credit. */
@Composable
private fun ImageGrid(images: List<Img>, onOpen: (Int) -> Unit) {
    val r = RoundedCornerShape(18.dp)
    @Composable fun Tile(i: Int, mod: Modifier) {
        val im = images[i]
        Box(mod.clip(RoundedCornerShape(14.dp)).background(C.surface2).clickable { onOpen(i) }) {
            NetImage(Api.abs(im.src), Modifier.fillMaxSize(),
                placeholder = { ShimmerBox() },
                failed = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Ic.Image, "Image couldn't load", Modifier.size(22.dp), tint = C.faint) } })
            if (im.found && im.credit.isNotBlank()) Text(im.credit, color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp, fontWeight = FontWeight.Medium),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, androidx.compose.ui.graphics.Color.Black.copy(alpha = .55f))))
                    .padding(start = 10.dp, end = 10.dp, top = 14.dp, bottom = 7.dp))
        }
    }
    Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(r), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (images.size) {
            1 -> { val im = images[0]; Tile(0, Modifier.fillMaxWidth().aspectRatio((im.width.toFloat() / im.height).coerceIn(0.7f, 1.8f))) }
            2 -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Tile(0, Modifier.weight(1f).aspectRatio(0.8f)); Tile(1, Modifier.weight(1f).aspectRatio(0.8f)) }
            3 -> Row(Modifier.height(260.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Tile(0, Modifier.weight(1.4f).fillMaxHeight())
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) { Tile(1, Modifier.weight(1f).fillMaxWidth()); Tile(2, Modifier.weight(1f).fillMaxWidth()) }
            }
            else -> images.indices.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row.forEach { Tile(it, Modifier.weight(1f).aspectRatio(1f)) }; if (row.size == 1) Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun ShimmerBox(modifier: Modifier = Modifier.fillMaxSize()) {
    val a = rememberInfiniteTransition(label = "sb").animateFloat(.35f, .8f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "a").value
    Box(modifier.background(C.surface3.copy(alpha = a)))
}

private fun retry(m: Msg) {
    val id = m.id
    if (id != null) Chat.send("", regenerate = id)
    else {
        // The answer never got saved: resend the question.
        val i = Chat.messages.indexOf(m); val q = Chat.messages.getOrNull(i - 1)?.takeIf { it.role == "user" } ?: return
        Chat.messages.remove(m); Chat.messages.remove(q)
        Chat.send(q.content, q.attachments)
    }
}

@Composable
private fun Act(icon: ImageVector, label: String, tint: androidx.compose.ui.graphics.Color = C.faint, onClick: () -> Unit) =
    IconButton(onClick = onClick, modifier = Modifier.size(38.dp)) { Icon(icon, label, Modifier.size(17.dp), tint = tint) }

@Composable
private fun Steps(m: Msg) {
    var open by remember { mutableStateOf(false) }
    val running = m.steps.lastOrNull { it.state == "run" }
    Column(Modifier.padding(bottom = 10.dp).clip(RoundedCornerShape(12.dp)).background(C.surface).clickable { open = !open }.padding(horizontal = 12.dp, vertical = 9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (running != null) CircularProgressIndicator(Modifier.size(13.dp), color = C.agent, strokeWidth = 1.6.dp) else Icon(Ic.Check, null, Modifier.size(14.dp), tint = C.ok)
            Spacer(Modifier.width(8.dp))
            Text(running?.label ?: "${m.steps.size} step${if (m.steps.size == 1) "" else "s"}", color = C.muted, fontSize = 13.sp, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(4.dp))
            Icon(if (open) Ic.ExpandLess else Ic.ExpandMore, null, Modifier.size(15.dp), tint = C.faint)
        }
        if (open) m.steps.forEach { s ->
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(when (s.state) { "error" -> C.err; "run" -> C.agent; else -> C.ok }))
                Spacer(Modifier.width(8.dp))
                Text(s.label + (s.error?.let { " — $it" } ?: ""), color = C.muted, fontSize = 12.5.sp)
            }
        }
    }
}

@Composable
private fun ArtCard(a: Art) {
    val runnable = a.type in setOf("html", "react", "svg", "mermaid")
    val kind = when (a.type) { "html" -> "Web app"; "react" -> "React app"; "svg" -> "SVG graphic"; "mermaid" -> "Diagram"; "code" -> a.language.ifBlank { "Code" }; else -> "Document" }
    val lines = remember(a.content) { a.content.count { it == '\n' } + 1 }
    Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.surface).border(1.dp, C.line2, RoundedCornerShape(14.dp)).clickable { Chat.openArt = a }) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(C.surface2).border(1.dp, C.line, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                Icon(when (a.type) { "code" -> Ic.Code; "markdown", "document" -> Ic.FileText; "html", "react" -> Ic.Globe; else -> Ic.Sparkle }, null, Modifier.size(19.dp), tint = C.agent)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(a.title.ifBlank { "Artifact" }, color = C.text, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(buildString { append(kind); append(" · $lines lines"); if (a.version > 1) append(" · v${a.version}") }, color = C.faint, fontSize = 12.sp)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(if (runnable) C.agent else C.surface2).clickable { Chat.openArt = a }.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (runnable) Ic.Eye else Ic.Code, null, Modifier.size(14.dp), tint = if (runnable) androidx.compose.ui.graphics.Color.White else C.text)
                Spacer(Modifier.width(6.dp))
                Text(if (runnable) "Preview" else "Open", color = if (runnable) androidx.compose.ui.graphics.Color.White else C.text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** "Saved to memory" note under an answer when Cairn remembered something about the user. */
@Composable
private fun MemoryNote(facts: List<String>) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 10.dp).clip(RoundedCornerShape(10.dp)).clickable { open = !open }.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.Brain, null, Modifier.size(14.dp), tint = C.agent)
            Spacer(Modifier.width(6.dp))
            Text(if (facts.size == 1) "Memory updated" else "Memory updated (${facts.size})", color = C.muted, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            Icon(if (open) Ic.ExpandLess else Ic.ExpandMore, null, Modifier.size(14.dp), tint = C.faint)
        }
        if (open) facts.forEach { Text("• $it", color = C.faint, fontSize = 12.5.sp, modifier = Modifier.padding(start = 20.dp, top = 4.dp)) }
    }
}

private fun num(o: JSONObject, k: String): Double? = if (o.has(k) && !o.isNull(k)) o.optDouble(k).takeIf { !it.isNaN() } else null
private fun fmt(d: Double?, dp: Int = 2) = d?.let { String.format(Locale.US, "%,.${dp}f", it) } ?: "—"

@Composable
private fun LiveCard(c: JSONObject) {
    Column(Modifier.padding(bottom = 10.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.surface).border(1.dp, C.line, RoundedCornerShape(16.dp)).padding(14.dp)) {
        when (c.optString("kind")) {
            "weather" -> {
                val now = c.optJSONObject("now") ?: JSONObject()
                Text(c.optString("place"), color = C.muted, fontSize = 12.5.sp)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("${fmt(num(now, "tempC"), 0)}°", color = C.text, fontSize = 40.sp, fontWeight = FontWeight.Light)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.padding(bottom = 6.dp)) {
                        Text(now.optString("sky"), color = C.text, fontSize = 14.sp)
                        Text("Feels ${fmt(num(now, "feelsC"), 0)}° · Humidity ${fmt(num(now, "humidity"), 0)}% · Wind ${fmt(num(now, "windKmh"), 0)} km/h", color = C.faint, fontSize = 12.sp)
                    }
                }
                val days = c.optJSONArray("days")
                if (days != null && days.length() > 0) Row(Modifier.padding(top = 8.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (i in 0 until minOf(4, days.length())) { val d = days.getJSONObject(i)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            val label = runCatching { java.time.LocalDate.parse(d.optString("date")).dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()) }.getOrDefault("")
                            Text(if (i == 0) "Today" else label, color = C.faint, fontSize = 11.5.sp)
                            Text("${fmt(num(d, "maxC"), 0)}° / ${fmt(num(d, "minC"), 0)}°", color = C.text, fontSize = 12.5.sp)
                            num(d, "rainChance")?.let { Text("${it.toInt()}% rain", color = C.agent, fontSize = 11.sp) }
                        }
                    }
                }
            }
            "market", "crypto" -> {
                val crypto = c.optString("kind") == "crypto"
                val ch = num(c, if (crypto) "change24hPct" else "changePct")
                Text(c.optString("name") + (c.optString("symbol").takeIf { it.isNotBlank() }?.let { " · ${it.uppercase()}" } ?: ""), color = C.muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val price = if (crypto) "₹" + fmt(num(c, "priceInr")) else (c.optString("currency").let { if (it == "INR") "₹" else if (it == "USD") "$" else "$it " }) + fmt(num(c, "price"))
                    Text(price, color = C.text, fontSize = 28.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.width(10.dp))
                    if (ch != null) { val up = ch >= 0
                        Icon(if (up) Ic.TrendingUp else Ic.TrendingDown, null, Modifier.size(16.dp), tint = if (up) C.ok else C.err)
                        Text(" ${if (up) "+" else ""}${fmt(ch)}%", color = if (up) C.ok else C.err, fontSize = 14.sp)
                    }
                }
                Text(if (crypto) "$" + fmt(num(c, "priceUsd")) + " · ${c.optString("source")}" else listOfNotNull(c.optString("exchange").ifBlank { null }, num(c, "dayLow")?.let { "Day ${fmt(it)} – ${fmt(num(c, "dayHigh"))}" }, c.optString("source")).joinToString(" · "),
                    color = C.faint, fontSize = 12.sp)
            }
            else -> Text(c.toString().take(200), color = C.muted, fontSize = 12.sp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ImageViewer(images: List<Img>, start: Int, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = start) { images.size }
    val white = androidx.compose.ui.graphics.Color.White
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
            androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxSize(), pageSpacing = 12.dp) { p ->
                NetImage(Api.abs(images[p].src), Modifier.fillMaxSize(), scale = ContentScale.Fit,
                    placeholder = { CircularProgressIndicator(Modifier.size(26.dp), color = white.copy(alpha = .7f), strokeWidth = 2.dp) })
            }
            val im = images[pager.currentPage]
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Black.copy(alpha = .6f), androidx.compose.ui.graphics.Color.Transparent)))
                .systemBarsPadding().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Ic.Close, "Close", tint = white) }
                Text(if (images.size > 1) "${pager.currentPage + 1} / ${images.size}" else "", color = white.copy(alpha = .8f), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                if (im.link.isNotBlank()) IconButton(onClick = { openLink(ctx, im.link) }) { Icon(Ic.OpenInNew, "Open source", tint = white) }
                IconButton(onClick = { download(ctx, Api.abs(im.src), "cairn-image-${im.id.ifBlank { System.currentTimeMillis().toString() }}.jpg", if (im.found) "image/jpeg" else "image/png") }) { Icon(Ic.Download, "Save", tint = white) }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, androidx.compose.ui.graphics.Color.Black.copy(alpha = .7f))))
                .systemBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp)) {
                if (im.prompt.isNotBlank()) Text(im.prompt, color = white, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                val meta = listOf(im.credit, im.license).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { if (!im.found) "Made with AI by Cairn" else "" }
                if (meta.isNotBlank()) Text(meta, color = white.copy(alpha = .6f), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** Before the first words arrive: three soft lines with a light sweep across them. */
@Composable
fun ThinkingSkeleton() {
    val x = rememberInfiniteTransition(label = "sk").animateFloat(-0.6f, 1.6f, infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing)), label = "x").value
    val base = C.surface2
    val cols = listOf(base, C.agent.copy(alpha = .28f), C.agent.copy(alpha = .38f), C.agent.copy(alpha = .28f), base)
    Column(Modifier.padding(top = 2.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        listOf(0.94f, 0.82f, 0.56f).forEachIndexed { i, w ->
            androidx.compose.foundation.Canvas(Modifier.fillMaxWidth(w).height(11.dp)) {
                val shift = (x - i * 0.12f) * size.width * 1.6f
                val brush = androidx.compose.ui.graphics.Brush.linearGradient(cols, start = androidx.compose.ui.geometry.Offset(shift - size.width * 0.8f, 0f), end = androidx.compose.ui.geometry.Offset(shift, 0f))
                drawRoundRect(base, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
                drawRoundRect(brush, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
            }
        }
    }
}

/** While words stream in: three aurora dots in a soft wave. */
@Composable
fun TypingDots() {
    val t = rememberInfiniteTransition(label = "dots").animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "t").value
    Row(Modifier.padding(top = 8.dp, bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(C.g1, C.g2, C.g3).forEachIndexed { i, c ->
            val ph = ((t - i * 0.16f) % 1f + 1f) % 1f
            val k = kotlin.math.sin(ph * Math.PI).toFloat().coerceAtLeast(0f)
            Box(Modifier.size(7.dp).graphicsLayer { translationY = -k * 5f; scaleX = 0.8f + .3f * k; scaleY = 0.8f + .3f * k; alpha = 0.45f + 0.55f * k }.clip(CircleShape).background(c))
        }
    }
}

/** A sent voice message: aurora waveform, length. */
@Composable
fun VoiceChip(seconds: Int) {
    Row(Modifier.clip(RoundedCornerShape(18.dp)).background(C.bubble).padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(C.aurora), contentAlignment = Alignment.Center) { Icon(Ic.AudioLines, null, Modifier.size(14.dp), tint = androidx.compose.ui.graphics.Color.White) }
        Spacer(Modifier.width(10.dp))
        val brush = C.auroraH
        val seed = remember(seconds) { List(22) { i -> 0.25f + 0.75f * kotlin.math.abs(kotlin.math.sin(i * 1.7f + seconds)) } }
        androidx.compose.foundation.Canvas(Modifier.width(92.dp).height(20.dp)) {
            val gap = size.width / seed.size; val w = gap * .5f
            seed.forEachIndexed { k, v -> val h = size.height * v
                drawRoundRect(brush, topLeft = androidx.compose.ui.geometry.Offset(k * gap, (size.height - h) / 2), size = androidx.compose.ui.geometry.Size(w, h), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2)) }
        }
        Spacer(Modifier.width(10.dp))
        Text(if (seconds > 0) mmss(seconds) else "Voice", color = C.muted, style = MaterialTheme.typography.labelMedium)
    }
}
