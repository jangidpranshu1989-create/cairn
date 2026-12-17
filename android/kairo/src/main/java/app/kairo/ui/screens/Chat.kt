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
                if (app.thinking) item { Row(verticalAlignment = Alignment.CenterVertically) { Mascot(MascotState.Thinking, 28.dp); Spacer(Modifier.width(Space.x2)); Skeleton(Modifier.width(160.dp).height(14.dp)) } }
            }
        }
        Composer(app)
        Spacer(Modifier.height(96.dp))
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
            Markdown(m.text, sources = m.sources)
            m.runId?.let { id -> runs.firstOrNull { it.id == id }?.let { RunCard(app, it, primary = false) } }
            m.remembered?.let { mid -> if (app.store.memory.value.any { it.id == mid }) Row(verticalAlignment = Alignment.CenterVertically) {
                KChip(S.rememberedChip(), tone = ChipTone.AI, icon = Lucide.brain); Spacer(Modifier.width(Space.x2))
                KButton(S.undo(), { app.store.forget(mid) }, kind = BtnKind.Text) } }
            SourceChips(m.sources) { app.k.bridge.open(it.url) }
            Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                IconBtn(Lucide.copy, S.copy(), { clip.setText(AnnotatedString(MdText.strip(m.text))); app.toast(S.copied()) })
                IconBtn(Lucide.volume2, S.speak(), { app.voice.speak(MdText.strip(m.text)) })
                IconBtn(Lucide.thumbsUp, S.like(), { app.store.updateChat(chat.id) { ch -> ch.copy(messages = ch.messages.map { if (it.id == m.id) it.copy(liked = !it.liked) else it }) } }, tint = if (m.liked) c.accentAI else c.inkSoft)
                IconBtn(Lucide.share2, S.share(), { app.share(MdText.strip(m.text)) })
                if (last) IconBtn(Lucide.refreshCw, S.regenerate(), { app.regenerate(chat.id) })
            }
        }
    }
}

@Composable
private fun Composer(app: AppState) {
    val c = K.c; var text by remember { mutableStateOf("") }
    val v = app.voice
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.x4)) {
        if (v.listening || v.partial.isNotBlank()) Row(Modifier.padding(bottom = Space.x2), verticalAlignment = Alignment.CenterVertically) {
            Mascot(MascotState.Listening, 28.dp); Spacer(Modifier.width(Space.x2))
            Text(v.partial.ifBlank { S.listening() }, style = K.t.body.forText(v.partial), color = c.accentAI, modifier = Modifier.weight(1f))
            KButton(S.tapToStop(), { v.stop() }, kind = BtnKind.Text)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            KInput(text, { text = it }, S.composerHint(), Modifier.weight(1f), singleLine = false, ime = ImeAction.Default, maxLines = 6)
            Spacer(Modifier.width(Space.x2))
            AnimatedContent(text.isNotBlank(), label = "mic-send") { hasText ->
                Box(Modifier.size(52.dp).clip(CircleShape).background(if (hasText) c.primary else c.surfaceAlt)
                    .clickable(role = Role.Button) { if (hasText) { app.send(text); text = "" } else if (v.listening) v.stop() else v.start(false) }
                    .semantics { contentDescription = if (hasText) S.send() else S.voice() }, contentAlignment = Alignment.Center) {
                    Icon(if (hasText) Lucide.arrowUp else Lucide.mic, null, tint = if (hasText) c.onPrimary else if (v.listening) c.accentAI else c.ink, modifier = Modifier.size(22.dp))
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
