package app.cairn.chat.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cairn.chat.data.Api
import app.cairn.chat.data.Chat
import app.cairn.chat.data.Mode
import app.cairn.chat.data.Store
import app.cairn.chat.data.ThreadInfo
import kotlinx.coroutines.launch
import java.util.Calendar

@Composable
fun ChatScreen() {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        ModalDrawerSheet(drawerContainerColor = C.chrome, modifier = Modifier.width(310.dp)) {
            Sidebar(onPick = { scope.launch { drawer.close() } })
        }
    }) {
        Column(Modifier.fillMaxSize().background(C.bg).systemBarsPadding().imePadding()) {
            TopBar(onMenu = { Chat.loadThreads(); scope.launch { drawer.open() } })
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (Chat.messages.isEmpty() && !Chat.loading) Home() else Conversation()
                if (Chat.loading) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter), color = C.agent, trackColor = C.line)
            }
            Chat.banner?.let { b ->
                Row(Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.err.copy(alpha = .12f)).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(b, color = C.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Icon(Ic.Close, "Dismiss", Modifier.size(18.dp).clickable { Chat.banner = null }, tint = C.muted)
                }
            }
            Composer()
        }
    }
    if (Ui.settings) SettingsSheet { Ui.settings = false }
    Chat.openArt?.let { a ->
        ArtifactViewer(a, onDismiss = { Chat.openArt = null }) { art, err ->
            Chat.openArt = null
            Chat.send("The \"${art.title}\" artifact shows this error:\n\n$err\n\nPlease fix it and update the artifact.")
        }
    }
}

@Composable
private fun TopBar(onMenu: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onMenu) { Icon(Ic.Menu, "Chats", tint = C.text) }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (Chat.messages.isEmpty()) { Logo(20.dp); Spacer(Modifier.width(8.dp)); Text("Cairn Chat", color = C.text, style = MaterialTheme.typography.titleMedium) }
            else Text(Chat.title, color = C.text, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { Chat.newChat(); Ui.editing = null; Ui.draft = ""; Ui.attachments.clear() }) { Icon(Ic.SquarePen, "New chat", tint = C.text) }
    }
}

// ---------------------------------------------------------------- Sidebar
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Sidebar(onPick: () -> Unit) {
    val ctx = LocalContext.current
    var q by remember { mutableStateOf("") }
    var menuFor by remember { mutableStateOf<ThreadInfo?>(null) }
    var renaming by remember { mutableStateOf<ThreadInfo?>(null) }
    LaunchedEffect(q) { kotlinx.coroutines.delay(250); Chat.loadThreads(q) }
    Column(Modifier.fillMaxHeight().systemBarsPadding().padding(horizontal = 12.dp)) {
        Row(Modifier.padding(vertical = 14.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Logo(24.dp); Spacer(Modifier.width(10.dp)); Text("Cairn Chat", color = C.text, style = MaterialTheme.typography.titleLarge)
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.accent).clickable { Chat.newChat(); Ui.draft = ""; Ui.attachments.clear(); onPick() }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.SquarePen, null, Modifier.size(18.dp), tint = C.accentInk); Spacer(Modifier.width(10.dp)); Text("New chat", color = C.accentInk, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.surface).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.Search, null, Modifier.size(16.dp), tint = C.faint); Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (q.isEmpty()) Text("Search chats", color = C.faint, fontSize = 14.sp)
                BasicTextField(q, { q = it }, singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = C.text), cursorBrush = SolidColor(C.agent), modifier = Modifier.fillMaxWidth())
            }
        }
        val groups = remember(Chat.threads.toList()) { group(Chat.threads) }
        LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
            if (groups.isEmpty()) item { Text(if (q.isBlank()) "Your chats will show up here." else "No chats match.", color = C.faint, fontSize = 13.sp, modifier = Modifier.padding(12.dp)) }
            groups.forEach { (label, list) ->
                item(key = "h$label") { Text(label, color = C.faint, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 10.dp, top = 14.dp, bottom = 4.dp)) }
                items(list, key = { it.id }) { t ->
                    val active = t.id == Chat.threadId
                    Box {
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (active) C.surface2 else androidx.compose.ui.graphics.Color.Transparent)
                            .combinedClickable(onClick = { Chat.open(t.id); onPick() }, onLongClick = { menuFor = t }).padding(horizontal = 10.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (t.pinned) { Icon(Ic.Pin, null, Modifier.size(13.dp), tint = C.agent); Spacer(Modifier.width(6.dp)) }
                            Text(t.title, color = if (active) C.text else C.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Icon(Ic.MoreVert, "Options", Modifier.size(16.dp).clickable { menuFor = t }, tint = C.faint)
                        }
                        DropdownMenu(menuFor == t, { menuFor = null }, containerColor = C.surface2) {
                            DropdownMenuItem(text = { Text(if (t.pinned) "Unpin" else "Pin", color = C.text) }, leadingIcon = { Icon(Ic.Pin, null, tint = C.muted) }, onClick = { menuFor = null; Chat.pin(t.id, !t.pinned) })
                            DropdownMenuItem(text = { Text("Rename", color = C.text) }, leadingIcon = { Icon(Ic.Edit, null, tint = C.muted) }, onClick = { menuFor = null; renaming = t })
                            DropdownMenuItem(text = { Text("Delete", color = C.err) }, leadingIcon = { Icon(Ic.Delete, null, tint = C.err) }, onClick = { menuFor = null; Chat.delete(t.id) })
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = C.line)
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { Ui.settings = true; onPick() }.padding(horizontal = 8.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            val name = Store.user?.optString("name").orEmpty().ifBlank { Store.user?.optString("email").orEmpty() }
            Box(Modifier.size(32.dp).clip(CircleShape).background(C.agentSoft), contentAlignment = Alignment.Center) {
                if (Store.mode == Mode.ACCOUNT && name.isNotBlank()) Text(name.take(1).uppercase(), color = C.agent, fontWeight = FontWeight.SemiBold) else Icon(Ic.Person, null, Modifier.size(16.dp), tint = C.agent)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(if (Store.mode == Mode.ACCOUNT) name.ifBlank { "Cairn Account" } else "Guest", color = C.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (Store.mode == Mode.ACCOUNT) "Settings and memory" else "Sign in to keep your chats", color = C.faint, fontSize = 12.sp)
            }
            Icon(Ic.Settings, null, Modifier.size(18.dp), tint = C.muted)
        }
        if (browserInstalled(ctx)) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
            ctx.packageManager.getLaunchIntentForPackage(BROWSER_PKG)?.let { ctx.startActivity(it) }
        }.padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) { Icon(Ic.Compass, null, Modifier.size(18.dp), tint = C.muted) }
            Spacer(Modifier.width(10.dp)); Text("Open Cairn browser", color = C.muted, fontSize = 14.sp)
        }
        Spacer(Modifier.height(6.dp))
    }
    renaming?.let { t ->
        var name by remember(t) { mutableStateOf(t.title) }
        AlertDialog(onDismissRequest = { renaming = null }, containerColor = C.surface,
            title = { Text("Rename chat", color = C.text) },
            text = { OutlinedTextField(name, { name = it.take(100) }, singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp)) },
            confirmButton = { TextButton(onClick = { if (name.isNotBlank()) Chat.rename(t.id, name.trim()); renaming = null }) { Text("Save", color = C.agent) } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel", color = C.muted) } })
    }
}

private fun group(list: List<ThreadInfo>): List<Pair<String, List<ThreadInfo>>> {
    val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
    val today = cal.timeInMillis; val day = 86_400_000L
    val out = linkedMapOf<String, MutableList<ThreadInfo>>()
    list.forEach { t ->
        val k = when { t.pinned -> "PINNED"; t.updatedAt >= today -> "TODAY"; t.updatedAt >= today - day -> "YESTERDAY"; t.updatedAt >= today - 7 * day -> "PREVIOUS 7 DAYS"; t.updatedAt >= today - 30 * day -> "PREVIOUS 30 DAYS"; else -> "OLDER" }
        out.getOrPut(k) { mutableListOf() } += t
    }
    return out.map { it.key to it.value }
}

// ---------------------------------------------------------------- Home
@Composable
private fun Home() {
    val ctx = LocalContext.current
    val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val hello = when (h) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; in 17..21 -> "Good evening"; else -> "Hello" }
    val name = if (Store.signedIn) Store.firstName() else ""
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
        Spacer(Modifier.height(24.dp))
        Text(if (name.isNotBlank()) "$hello, $name" else hello, color = C.text, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 20.dp))
        Text("Ask anything. Cairn checks the live web when it matters.", color = C.muted, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        if (Chat.live.isNotEmpty()) {
            Row(Modifier.padding(start = 20.dp, top = 22.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(C.err)); Spacer(Modifier.width(8.dp))
                Text("HAPPENING NOW", color = C.muted, style = MaterialTheme.typography.labelSmall)
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(Chat.live.toList()) { n ->
                    Column(Modifier.width(230.dp).height(124.dp).clip(RoundedCornerShape(16.dp)).background(C.surface).border(1.dp, C.line, RoundedCornerShape(16.dp))
                        .clickable { Chat.send("What's the latest on: ${n.optString("title")}") }.padding(14.dp)) {
                        Text(n.optString("topic").replace("top", "Top story").replaceFirstChar { it.uppercase() }, color = C.agent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Text(n.optString("title"), color = C.text, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(n.optString("source"), color = C.faint, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Text("TRY", color = C.muted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 20.dp, top = 24.dp, bottom = 10.dp))
        val ideas = listOf(
            Triple(Ic.Newspaper, "Today's top news", "What are the top news stories in India today?"),
            Triple(Ic.TrendingUp, "Nifty and Sensex", "How are Nifty 50 and Sensex doing right now?"),
            Triple(Ic.Cloud, "Weather", "What's the weather in Kota today and tomorrow?"),
            Triple(Ic.FileText, "Make a document", "Make a one-page PDF study plan for learning Python in 30 days"),
            Triple(Ic.Code, "Build an app", "Build a to-do list app with React and save tasks locally"),
            Triple(Ic.Image, "Create an image", "Create an image of a cozy chai stall on a rainy evening in Jaipur"),
        )
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ideas.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (ic, t, p) ->
                        Row(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(C.surface).border(1.dp, C.line, RoundedCornerShape(14.dp)).clickable { Chat.send(p) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(ic, null, Modifier.size(17.dp), tint = C.agent); Spacer(Modifier.width(10.dp))
                            Text(t, color = C.text, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (Store.mode == Mode.GUEST) Text("You're chatting as a guest. Sign in from Settings to keep chats across devices.", color = C.faint, fontSize = 12.sp,
            modifier = Modifier.padding(20.dp).clickable { Ui.settings = true })
        if (!browserInstalled(ctx)) Row(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.agentSoft).clickable {
            openLink(ctx, "https://github.com/jangidpranshu1989-create/cairn/releases/latest/download/Cairn-Android.apk")
        }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.Compass, null, Modifier.size(18.dp), tint = C.agent); Spacer(Modifier.width(10.dp))
            Text("Get the Cairn browser to ask Cairn Chat about any page you're reading", color = C.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
        }
    }
}

// ---------------------------------------------------------------- Conversation
@Composable
private fun Conversation() {
    val list = rememberLazyListState()
    val last = Chat.messages.lastOrNull()
    val n = Chat.messages.size
    LaunchedEffect(n) { if (n > 0) list.animateScrollToItem(n - 1) }
    // Follow the streaming answer while the reader is at the bottom.
    LaunchedEffect(last?.content?.length, last?.steps?.size, last?.images?.size) {
        if (last?.streaming == true && n > 0) {
            val info = list.layoutInfo
            val atEnd = info.visibleItemsInfo.lastOrNull()?.index == n - 1
            if (atEnd) list.scrollToItem(n - 1, Int.MAX_VALUE / 2)
        }
    }
    LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        itemsIndexed(Chat.messages, key = { i, m -> "${i}_${m.role}" }) { i, m ->
            if (m.role == "user") UserBubble(m) else AssistantMessage(m, isLast = i == Chat.messages.lastIndex)
        }
    }
}

// ---------------------------------------------------------------- Composer
@Composable
private fun Composer() {
    var plus by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Chat.pendingContext?.let { (_, p) ->
            Row(Modifier.padding(bottom = 6.dp).clip(RoundedCornerShape(12.dp)).background(C.agentSoft).padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Globe, null, Modifier.size(15.dp), tint = C.agent); Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f, fill = false)) {
                    Text("Asking about this page", color = C.agent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Text(p.title, color = C.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { Chat.pendingContext = null }, modifier = Modifier.size(30.dp)) { Icon(Ic.Close, "Remove page", Modifier.size(15.dp), tint = C.muted) }
            }
        }
        Ui.editing?.let {
            Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Edit, null, Modifier.size(14.dp), tint = C.agent); Spacer(Modifier.width(6.dp))
                Text("Editing your message", color = C.agent, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                Text("Cancel", color = C.muted, fontSize = 12.5.sp, modifier = Modifier.clickable { Ui.editing = null; Ui.draft = "" }.padding(6.dp))
            }
        }
        if (Ui.attachments.isNotEmpty() || Ui.uploading > 0) Row(Modifier.padding(bottom = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Ui.attachments.forEach { a ->
                Box {
                    if (a.kind == "image" && a.id != null) NetImage(Api.abs("blob/${a.id}"), Modifier.size(60.dp).clip(RoundedCornerShape(12.dp)).background(C.surface2))
                    else Row(Modifier.height(60.dp).widthIn(max = 200.dp).clip(RoundedCornerShape(12.dp)).background(C.surface2).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Ic.FileText, null, Modifier.size(18.dp), tint = C.agent); Spacer(Modifier.width(8.dp))
                        Text(a.name, color = C.text, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Box(Modifier.align(Alignment.TopEnd).padding(3.dp).size(20.dp).clip(CircleShape).background(C.scrim).clickable { Ui.attachments.remove(a) }, contentAlignment = Alignment.Center) {
                        Icon(Ic.Close, "Remove", Modifier.size(12.dp), tint = androidx.compose.ui.graphics.Color.White)
                    }
                }
            }
            repeat(Ui.uploading) { Box(Modifier.size(60.dp).clip(RoundedCornerShape(12.dp)).background(C.surface2), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), color = C.agent, strokeWidth = 2.dp) } }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(C.surface).border(1.dp, C.line2, RoundedCornerShape(24.dp)).padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 6.dp)) {
            Box(Modifier.fillMaxWidth().heightIn(min = 24.dp, max = 160.dp)) {
                if (Ui.draft.isEmpty()) Text("Ask Cairn anything", color = C.faint, style = MaterialTheme.typography.bodyLarge)
                BasicTextField(Ui.draft, { Ui.draft = it }, textStyle = MaterialTheme.typography.bodyLarge.copy(color = C.text), cursorBrush = SolidColor(C.agent),
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()))
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    IconButton(onClick = { plus = true }, modifier = Modifier.size(40.dp)) { Icon(Ic.Plus, "Attach", tint = C.muted) }
                    DropdownMenu(plus, { plus = false }, containerColor = C.surface2) {
                        DropdownMenuItem(text = { Text("Photo", color = C.text) }, leadingIcon = { Icon(Ic.Image, null, tint = C.muted) }, onClick = { plus = false; Ui.act.pickPhoto() })
                        DropdownMenuItem(text = { Text("File (PDF, Word, Excel, code)", color = C.text) }, leadingIcon = { Icon(Ic.Paperclip, null, tint = C.muted) }, onClick = { plus = false; Ui.act.pickDocument() })
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { Ui.act.startVoice() }, modifier = Modifier.size(40.dp)) { Icon(Ic.Mic, "Voice", tint = C.muted) }
                Spacer(Modifier.width(4.dp))
                val canSend = (Ui.draft.isNotBlank() || Ui.attachments.isNotEmpty()) && Ui.uploading == 0
                Box(Modifier.size(40.dp).clip(CircleShape).background(if (Chat.busy || canSend) C.accent else C.surface3).clickable(enabled = Chat.busy || canSend) {
                    if (Chat.busy) Chat.stop() else {
                        val t = Ui.draft.trim(); val att = Ui.attachments.toList(); val edit = Ui.editing
                        Ui.draft = ""; Ui.attachments.clear(); Ui.editing = null
                        Chat.send(t, att, editFrom = edit)
                    }
                }, contentAlignment = Alignment.Center) {
                    Icon(if (Chat.busy) Ic.Stop else Ic.ArrowUpward, if (Chat.busy) "Stop" else "Send", Modifier.size(18.dp), tint = if (Chat.busy || canSend) C.accentInk else C.faint)
                }
            }
        }
        AnimatedVisibility(Chat.messages.isNotEmpty()) {
            Text("Cairn can make mistakes. Check important info.", color = C.faint, fontSize = 11.sp, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}
