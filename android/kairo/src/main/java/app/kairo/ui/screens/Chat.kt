package app.kairo.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.kairo.core.MdText
import app.kairo.data.*
import app.kairo.l10n.S
import app.kairo.ui.app.AppState
import app.kairo.ui.components.*
import app.kairo.ui.mascot.Mascot
import app.kairo.ui.mascot.MascotState
import app.kairo.ui.md.Markdown
import app.kairo.ui.theme.*

/** Chat (Section 4.3): Kairo writes on the page (no bubble), the user in userBubble; the mic becomes Send. */
@Composable
fun ChatScreen(app: AppState) {
    val c = K.c
    val chats by app.store.chats.collectAsState(); val runs by app.store.runs.collectAsState(); val usage by app.store.usage.collectAsState()
    val chat = chats.firstOrNull { it.id == app.chatId }
    var history by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val msgs = chat?.messages.orEmpty()
    LaunchedEffect(msgs.size, app.thinking) { if (msgs.isNotEmpty()) list.animateScrollToItem(msgs.size + (if (app.thinking) 1 else 0)) }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.x2, vertical = Space.x1), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Lucide.history, S.history(), { history = true })
            Column(Modifier.weight(1f)) {
                Text(chat?.title ?: S.newChat(), style = K.t.bodyStrong.forText(chat?.title.orEmpty()), color = c.ink, maxLines = 1)
                chat?.channel?.let { Text("# $it", style = K.t.caption, color = c.accentAI) }
            }
            IconBtn(if (app.voice.live) Lucide.x else Lucide.volume2, S.liveVoice(), { if (app.voice.live) app.voice.stop() else app.voice.start(true) }, tint = if (app.voice.live) c.accentAI else c.inkSoft)
            IconBtn(Lucide.plus, S.newChat(), { app.newChat(chat?.channel) })
        }
        if (!app.online) Text(S.offlineBanner(), style = K.t.caption, color = c.ink, modifier = Modifier.fillMaxWidth().background(c.surfaceAlt).padding(horizontal = Space.screen, vertical = Space.x2))
        if (usage.warn) Text(S.usageWarn(usage.count, usage.limit), style = K.t.caption, color = c.warningInk, modifier = Modifier.fillMaxWidth().background(c.warning.copy(alpha = 0.12f)).padding(horizontal = Space.screen, vertical = Space.x2))
        if (usage.out) Text(S.usageOut(), style = K.t.caption, color = c.ink, modifier = Modifier.fillMaxWidth().background(c.surfaceAlt).padding(horizontal = Space.screen, vertical = Space.x2))
        Box(Modifier.weight(1f)) {
            if (msgs.isEmpty()) EmptyChat(app)
            else LazyColumn(state = list, contentPadding = PaddingValues(horizontal = Space.screen, vertical = Space.x3), verticalArrangement = Arrangement.spacedBy(Space.x5)) {
                // The newest reply gets Regenerate. A new chat has only the user's message until the reply arrives.
                val lastReply = msgs.lastOrNull { it.role == "assistant" || it.role == "error" }?.id
                items(msgs, key = { it.id }) { m -> Message(app, chat!!, m, runs, m.id == lastReply) }
                if (app.thinking) item(key = "live") { LiveActivity(app.live.toList()) }
            }
        }
        Composer(app)
        // Keyboard open: the tab bar hides behind it, so the composer sits just above the keys. Closed: clear the tab bar.
        @OptIn(ExperimentalLayoutApi::class) val ime = WindowInsets.isImeVisible
        Spacer(Modifier.height(if (ime) Space.x2 else belowTabBar(withFab = false)))
    }
    if (history) HistorySheet(app) { history = false }
}

@Composable
private fun EmptyChat(app: AppState) {
    val c = K.c
    Column(Modifier.fillMaxSize().padding(Space.screen), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Mascot(MascotState.Idle, 80.dp); Spacer(Modifier.height(Space.x4))
        Text(S.emptyChat(), style = K.t.title1, color = c.ink); Text(S.emptyChatSub(), style = K.t.body, color = c.inkSoft)
    }
}

@Composable
private fun Message(app: AppState, chat: Chat, m: Msg, runs: List<Run>, last: Boolean) {
    val c = K.c; val clip = LocalClipboardManager.current
    when (m.role) {
        "user" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Column(horizontalAlignment = Alignment.End) {
                Text(m.text, style = K.t.chatBody.forText(m.text), color = c.ink, modifier = Modifier.widthIn(max = 300.dp).clip(Radii.bubbleUser).background(c.userBubble).padding(horizontal = Space.x4, vertical = Space.x3))
                if (m.queued) IconLabel(Lucide.clock, S.queued())
            }
        }
        "error" -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.info, null, tint = c.inkSoft, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(Space.x2))
            Text(m.text, style = K.t.body.forText(m.text), color = c.inkSoft, modifier = Modifier.weight(1f))
            KButton(S.tryAgain(), { app.regenerate(chat.id) }, kind = BtnKind.Text, icon = Lucide.refreshCw)
        }
        else -> Column(verticalArrangement = Arrangement.spacedBy(Space.x2)) {
            if (m.steps.isNotEmpty()) StepsSummary(m.steps, m.sources.size)
            Markdown(m.text, sources = m.sources)
            if (m.kind == "brief") m.docId?.let { BriefInline(app, it) }
            m.files.forEach { FileCard(app, it) }
            if (m.kind != "brief" && m.files.none { it.docId == m.docId }) m.docId?.let { DocCard(app, it) }
            Offers(app, chat, m)
            m.runId?.let { id -> runs.firstOrNull { it.id == id }?.let { RunCard(app, it, primary = false) } }
            m.remembered?.let { mid -> if (app.store.memory.value.any { it.id == mid }) Row(verticalAlignment = Alignment.CenterVertically) {
                KChip(S.rememberedChip(), tone = ChipTone.AI, icon = Lucide.brain); Spacer(Modifier.width(Space.x2))
                KButton(S.undo(), { app.store.forget(mid) }, kind = BtnKind.Text) } }
            SourceChips(m.sources) { app.k.bridge.open(it.url) }
            // Copy / speak / like / share / regenerate only under the latest reply, and small, so older answers stay clean.
            if (last) Row(horizontalArrangement = Arrangement.spacedBy(0.dp), modifier = Modifier.offset(x = (-8).dp)) {
                val sz = 40.dp; val ic = 18.dp
                IconBtn(Lucide.copy, S.copy(), { clip.setText(AnnotatedString(MdText.strip(m.text))); app.toast(S.copied()) }, size = sz, iconSize = ic)
                IconBtn(Lucide.volume2, S.speak(), { app.voice.speak(MdText.strip(m.text)) }, size = sz, iconSize = ic)
                IconBtn(Lucide.thumbsUp, S.like(), { app.store.updateChat(chat.id) { ch -> ch.copy(messages = ch.messages.map { if (it.id == m.id) it.copy(liked = !it.liked) else it }) } }, tint = if (m.liked) c.accentAI else c.inkSoft, size = sz, iconSize = ic)
                IconBtn(Lucide.share2, S.share(), { app.share(MdText.strip(m.text)) }, size = sz, iconSize = ic)
                IconBtn(Lucide.refreshCw, S.regenerate(), { app.regenerate(chat.id) }, size = sz, iconSize = ic)
            }
        }
    }
}

@Composable
private fun Composer(app: AppState) {
    val c = K.c; var text by remember { mutableStateOf("") }
    val v = app.voice
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.x4)) {
        if (v.listening || v.transcribing) Row(Modifier.padding(bottom = Space.x2).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Mascot(if (v.listening) MascotState.Listening else MascotState.Thinking, 28.dp); Spacer(Modifier.width(Space.x2))
            if (v.listening) Waveform(v.level, Modifier.weight(1f).height(32.dp))
            else Text(S.transcribing(), style = K.t.body, color = c.accentAI, modifier = Modifier.weight(1f))
            if (v.listening) IconBtn(Lucide.x, S.cancel(), { v.stop() })
        }
        Row(verticalAlignment = Alignment.Bottom) {
            KInput(text, { text = it }, S.composerHint(), Modifier.weight(1f), singleLine = false, ime = ImeAction.Default, maxLines = 6)
            Spacer(Modifier.width(Space.x2))
            AnimatedContent(text.isNotBlank(), label = "mic-send") { hasText ->
                Box(Modifier.size(52.dp).clip(CircleShape).background(if (hasText) c.primary else c.surfaceAlt)
                    .clickable(role = Role.Button) { if (hasText) { app.send(text); text = "" } else if (v.listening) v.finish() else if (!v.transcribing) v.start(false) }
                    .semantics { contentDescription = if (hasText || v.listening) S.send() else S.voice() }, contentAlignment = Alignment.Center) {
                    Icon(if (hasText || v.listening) Lucide.arrowUp else Lucide.mic, null, tint = if (hasText) c.onPrimary else if (v.listening) c.accentAI else c.ink, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

@Composable
private fun HistorySheet(app: AppState, onClose: () -> Unit) {
    val c = K.c
    val chats by app.store.chats.collectAsState(); val channels by app.store.channels.collectAsState()
    var ch by remember { mutableStateOf<String?>(null) }; var newCh by remember { mutableStateOf("") }
    KSheet(onDismiss = onClose) {
        Column(Modifier.verticalScrollSafe(), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
            Text(S.channels(), style = K.t.title2, color = c.ink); Text(S.channelHint(), style = K.t.caption, color = c.inkSoft)
            FadeEdgeRow { Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                KChip(S.noChannel(), selected = ch == null, onClick = { ch = null })
                channels.forEach { n -> KChip("# $n", selected = ch == n, tone = ChipTone.AI, onClick = { ch = n }) }
            } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                KInput(newCh, { newCh = it }, S.newChannel(), Modifier.weight(1f), leading = Lucide.hash)
                IconBtn(Lucide.plus, S.newChannel(), { app.store.putChannel(newCh); ch = newCh.trim(); newCh = "" })
            }
            KButton(S.newChat(), { app.newChat(ch); onClose() }, Modifier.fillMaxWidth(), icon = Lucide.plus)
            Text(S.history(), style = K.t.bodyStrong, color = c.ink)
            chats.filter { ch == null || it.channel == ch }.forEach { x ->
                KRow(x.title, subtitle = (x.channel?.let { "# $it · " } ?: "") + dayTime(x.updated), icon = Lucide.messageSquareText, onClick = { app.chatId = x.id; onClose() },
                    trailing = { IconBtn(Lucide.trash2, S.revoke(), { app.store.deleteChat(x.id) }) })
            }
        }
    }
}

/** Live mic level as soft rounded bars (newest on the right), so you can see Kairo hears you. */
@Composable
private fun Waveform(level: kotlinx.coroutines.flow.StateFlow<Float>, modifier: Modifier) {
    val c = K.c
    val bars = remember { mutableStateListOf<Float>().apply { repeat(28) { add(0f) } } }
    LaunchedEffect(level) { level.collect { lv -> bars.removeAt(0); bars.add(lv) } }
    val reduce = K.prefs.reduceMotion
    androidx.compose.foundation.Canvas(modifier.semantics { contentDescription = S.listening() }) {
        val n = bars.size; val gap = size.width / n; val w = (gap * 0.55f).coerceAtMost(6.dp.toPx())
        for (i in 0 until n) {
            val lv = if (reduce) 0.3f else bars[i]
            val h = (size.height * (0.12f + 0.88f * kotlin.math.sqrt(lv))).coerceAtLeast(w)
            drawRoundRect(c.accentAI.copy(alpha = 0.35f + 0.65f * (i + 1) / n), topLeft = androidx.compose.ui.geometry.Offset(i * gap + (gap - w) / 2, (size.height - h) / 2),
                size = androidx.compose.ui.geometry.Size(w, h), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2))
        }
    }
}
