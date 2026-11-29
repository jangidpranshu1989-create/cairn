package app.cairn.chat.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.shadow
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
    val list = rememberLazyListState()
    ModalNavigationDrawer(drawerState = drawer, scrimColor = C.scrim, drawerContent = {
        ModalDrawerSheet(drawerContainerColor = C.chrome, drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp), modifier = Modifier.width(312.dp)) {
            Sidebar(onPick = { scope.launch { drawer.close() } })
        }
    }) {
        Column(Modifier.fillMaxSize().background(C.bg).systemBarsPadding().imePadding()) {
            val scrolled by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 4 } }
            TopBar(divider = scrolled && Chat.messages.isNotEmpty(), onMenu = { Chat.loadThreads(); scope.launch { drawer.open() } })
            Box(Modifier.weight(1f).fillMaxWidth()) {
                androidx.compose.animation.Crossfade(Chat.messages.isEmpty() && !Chat.loading, label = "home") { home -> if (home) Home() else Conversation(list) }
                if (Chat.loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp).align(Alignment.TopCenter), color = C.agent, trackColor = androidx.compose.ui.graphics.Color.Transparent)
            }
            AnimatedVisibility(Chat.banner != null) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.err.copy(alpha = .12f)).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.WarningAmber, null, Modifier.size(16.dp), tint = C.err); Spacer(Modifier.width(10.dp))
                    Text(Chat.banner.orEmpty(), color = C.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { Chat.banner = null }, modifier = Modifier.size(32.dp)) { Icon(Ic.Close, "Dismiss", Modifier.size(16.dp), tint = C.muted) }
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
    androidx.compose.animation.AnimatedVisibility(Voice.open, enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(initialScale = .96f),
        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.scaleOut(targetScale = .96f)) { VoiceScreen() }
}

@Composable
private fun TopBar(divider: Boolean, onMenu: () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onMenu) { Icon(Ic.Menu, "Chats", Modifier.size(22.dp), tint = C.text) }
            Row(Modifier.weight(1f).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                androidx.compose.animation.AnimatedContent(if (Chat.messages.isEmpty()) "" else Chat.title, label = "title") { t ->
                    if (t.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Cairn", color = C.text, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.width(6.dp))
                        Text("Chat", color = C.faint, style = MaterialTheme.typography.titleMedium)
                    } else Text(t, color = C.text, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = { Chat.newChat(); Ui.editing = null; Ui.draft = ""; Ui.attachments.clear() }) { Icon(Ic.SquarePen, "New chat", Modifier.size(21.dp), tint = C.text) }
        }
        HorizontalDivider(color = if (divider) C.line else androidx.compose.ui.graphics.Color.Transparent)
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
private data class Idea(val icon: androidx.compose.ui.graphics.vector.ImageVector, val title: String, val sub: String, val prompt: String)

@Composable
private fun Home() {
    val ctx = LocalContext.current
    val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val hello = when (h) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; in 17..21 -> "Good evening"; else -> "Up late" }
    val name = if (Store.signedIn) Store.firstName() else ""
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
        Column(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Orb(Modifier.size(92.dp).clip(CircleShape).clickable { Ui.act.startLive() }, mode = OrbMode.Idle, halo = false)
            Spacer(Modifier.height(20.dp))
            Text(if (name.isNotBlank()) "$hello, $name" else hello, style = MaterialTheme.typography.headlineMedium.copy(brush = C.auroraH), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text("What's on your mind today?", color = C.muted, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.padding(top = 16.dp).clip(RoundedCornerShape(50)).background(C.surface).border(1.dp, C.aurora, RoundedCornerShape(50)).clickable { Ui.act.startLive() }
                .padding(start = 12.dp, end = 16.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.AudioLines, null, Modifier.size(16.dp), tint = C.agent); Spacer(Modifier.width(8.dp))
                Text("Talk with Cairn Live", color = C.text, style = MaterialTheme.typography.labelMedium)
            }
        }
        val ideas = listOf(
            Idea(Ic.Newspaper, "Today's news", "Top stories in India", "Aaj ki top news kya hai?"),
            Idea(Ic.Images, "Show photos", "Beautiful real pictures", "Show me beautiful photos of Ladakh"),
            Idea(Ic.Code, "Build an app", "Live, runnable preview", "Build a beautiful to-do app with dark mode"),
            Idea(Ic.FileText, "Make a PDF", "Plans, notes, resumes", "Make a one-page PDF study plan for learning Python in 30 days"),
            Idea(Ic.TrendingUp, "Markets", "Nifty, Sensex, crypto", "Nifty 50 aur Sensex abhi kaise chal rahe hain?"),
            Idea(Ic.Lightbulb, "Explain simply", "Any topic, like a friend", "Explain black holes to me like a friend would"),
        )
        Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val tints = listOf(C.g3, C.g2, C.g1, C.err, C.ok, C.warn)
            ideas.chunked(2).forEachIndexed { ri, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEachIndexed { ci, it2 -> val tint = tints[(ri * 2 + ci) % tints.size]
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(C.surface).border(1.dp, C.line, RoundedCornerShape(18.dp)).clickable { Chat.send(it2.prompt) }.padding(14.dp)) {
                            Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = .15f)), contentAlignment = Alignment.Center) { Icon(it2.icon, null, Modifier.size(16.dp), tint = tint) }
                            Spacer(Modifier.height(12.dp))
                            Text(it2.title, color = C.text, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(it2.sub, color = C.faint, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
            }
        }
        if (Chat.live.isNotEmpty()) {
            Row(Modifier.padding(start = 20.dp, top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                val pulse = rememberInfiniteTransition(label = "live").animateFloat(.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "p").value
                Box(Modifier.size(7.dp).clip(CircleShape).background(C.err.copy(alpha = pulse))); Spacer(Modifier.width(8.dp))
                Text("HAPPENING NOW", color = C.muted, style = MaterialTheme.typography.labelSmall)
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(Chat.live.toList()) { n ->
                    Column(Modifier.width(236.dp).height(128.dp).clip(RoundedCornerShape(18.dp)).background(C.surface).border(1.dp, C.line, RoundedCornerShape(18.dp))
                        .clickable { Chat.send("What's the latest on: ${n.optString("title")}") }.padding(14.dp)) {
                        Text(n.optString("topic").replace("top", "Top story").replaceFirstChar { it.uppercase() }, color = C.agent, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 11.5.sp))
                        Spacer(Modifier.height(6.dp))
                        Text(n.optString("title"), color = C.text, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 19.sp), maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(n.optString("source"), color = C.faint, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (Store.mode == Mode.GUEST) Text("You're chatting as a guest. Sign in from Settings to keep chats across devices.", color = C.faint, style = MaterialTheme.typography.bodySmall,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 20.dp).clickable { Ui.settings = true })
        if (!browserInstalled(ctx)) Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.agentSoft).clickable {
            openLink(ctx, "https://github.com/jangidpranshu1989-create/cairn/releases/latest/download/Cairn-Android.apk")
        }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.Compass, null, Modifier.size(18.dp), tint = C.agent); Spacer(Modifier.width(10.dp))
            Text("Get the Cairn browser to ask Cairn Chat about any page you're reading", color = C.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        }
    }
}

// ---------------------------------------------------------------- Conversation
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Conversation(list: androidx.compose.foundation.lazy.LazyListState) {
    val scope = rememberCoroutineScope()
    val last = Chat.messages.lastOrNull()
    val n = Chat.messages.size
    LaunchedEffect(n) { if (n > 0) list.animateScrollToItem(n - 1) }
    // Follow the streaming answer while the reader is at the bottom.
    LaunchedEffect(last?.content?.length, last?.steps?.size, last?.images?.size, last?.suggestions?.size) {
        if (n > 0) {
            val info = list.layoutInfo
            val atEnd = info.visibleItemsInfo.lastOrNull()?.index == n - 1
            if (atEnd) list.scrollToItem(n - 1, Int.MAX_VALUE / 2)
        }
    }
    val atBottom by remember { derivedStateOf { !list.canScrollForward } }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            itemsIndexed(Chat.messages, key = { i, m -> "${i}_${m.role}" }) { i, m ->
                Box(Modifier.animateItem(fadeInSpec = tween(220), placementSpec = null, fadeOutSpec = null)) {
                    if (m.role == "user") UserBubble(m) else AssistantMessage(m, isLast = i == Chat.messages.lastIndex)
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(!atBottom && n > 0, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
            enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(), exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.scaleOut()) {
            Box(Modifier.size(38.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(C.surface).border(1.dp, C.line2, CircleShape)
                .clickable { scope.launch { list.animateScrollToItem((n - 1).coerceAtLeast(0), Int.MAX_VALUE / 2) } }, contentAlignment = Alignment.Center) {
                Icon(Ic.ArrowDown, "Scroll to bottom", Modifier.size(18.dp), tint = C.text)
            }
        }
    }
}

// ---------------------------------------------------------------- Composer
/** Icon and tint for a file chip. */
fun kindIcon(kind: String): Pair<androidx.compose.ui.graphics.vector.ImageVector, androidx.compose.ui.graphics.Color> = when (kind) {
    "image" -> Ic.Image to C.g2
    "voice" -> Ic.AudioLines to C.g1
    "audio" -> Ic.Music to C.g3
    "video" -> Ic.Video to C.g3
    "pdf" -> Ic.PictureAsPdf to C.err
    "sheet" -> Ic.Sheet to C.ok
    "slides" -> Ic.Presentation to C.warn
    "archive" -> Ic.Archive to C.muted
    "code" -> Ic.Code to C.g2
    "doc" -> Ic.FileText to C.g1
    else -> Ic.FileText to C.muted
}

fun kindLabel(kind: String, name: String): String = when (kind) {
    "voice" -> "Voice message"; "audio" -> "Audio"; "video" -> "Video"; "pdf" -> "PDF"; "sheet" -> "Spreadsheet"; "slides" -> "Slides"
    "archive" -> "Archive"; "code" -> name.substringAfterLast('.', "Text").uppercase(); "doc" -> "Document"; "image" -> "Photo"
    else -> name.substringAfterLast('.', "File").uppercase().take(6)
}

fun mmss(s: Int) = "%d:%02d".format(s / 60, s % 60)

@Composable
private fun FileChip(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: androidx.compose.ui.graphics.Color, title: String, sub: String, progress: Float? = null) {
    Row(Modifier.height(60.dp).widthIn(min = 150.dp, max = 230.dp).clip(RoundedCornerShape(16.dp)).background(C.surface2).border(1.dp, C.line, RoundedCornerShape(16.dp))
        .padding(start = 8.dp, end = 26.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
            if (progress != null) CircularProgressIndicator(progress = { progress.coerceAtLeast(.04f) }, modifier = Modifier.size(26.dp), color = tint, trackColor = tint.copy(alpha = .18f), strokeWidth = 2.5.dp)
            Icon(icon, null, Modifier.size(if (progress != null) 13.dp else 19.dp), tint = tint)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f, fill = false)) {
            Text(title, color = C.text, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = C.faint, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AttachSheet(onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun go(f: () -> Unit) { scope.launch { state.hide() }.invokeOnCompletion { onDismiss(); f() } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = C.surface, scrimColor = C.scrim,
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(36.dp, 4.dp).clip(CircleShape).background(C.line2)) }) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            Text("Add to your message", color = C.text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp, bottom = 14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(Triple(Ic.Camera, "Camera", C.g2) to { Ui.act.takePhoto(); Unit }, Triple(Ic.Images, "Photos", C.g1) to { Ui.act.pickPhoto(); Unit },
                    Triple(Ic.Paperclip, "Files", C.g3) to { Ui.act.pickDocument(); Unit }, Triple(Ic.Mic, "Voice", C.ok) to { Ui.act.recordVoice(); Unit }).forEach { (t, f) ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(C.surface2).clickable { go(f) }.padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(44.dp).clip(CircleShape).background(t.third.copy(alpha = .16f)), contentAlignment = Alignment.Center) { Icon(t.first, null, Modifier.size(21.dp), tint = t.third) }
                        Spacer(Modifier.height(8.dp))
                        Text(t.second, color = C.text, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.surface2).clickable { go { Ui.act.startLive() } }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Orb(Modifier.size(40.dp), mode = OrbMode.Idle, halo = false)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Talk with Cairn Live", color = C.text, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                    Text("Hands-free voice chat. Just talk, interrupt anytime.", color = C.faint, style = MaterialTheme.typography.bodySmall)
                }
                Icon(Ic.ChevronRight, null, Modifier.size(18.dp), tint = C.faint)
            }
            Text("Any file up to 100 MB: photos, PDFs, Word, Excel, slides, code, ZIPs, audio and video.", color = C.faint, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 14.dp, start = 4.dp, end = 4.dp))
        }
    }
}

/** Live recording bar: cancel, timer with a pulsing dot, a scrolling waveform, "to text", and send. */
@Composable
private fun RecordingBar() {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val pulse = rememberInfiniteTransition(label = "rec").animateFloat(.35f, 1f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "p").value
    Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).clickable { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); Recorder.cancel() }, contentAlignment = Alignment.Center) {
            Icon(Ic.Trash, "Discard", Modifier.size(19.dp), tint = C.err)
        }
        Box(Modifier.size(8.dp).clip(CircleShape).background(C.err.copy(alpha = pulse)))
        Spacer(Modifier.width(8.dp))
        Text(mmss(Recorder.seconds), color = C.text, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"))
        Spacer(Modifier.width(12.dp))
        val bars = Recorder.bars.toList()
        val brush = C.auroraH
        androidx.compose.foundation.Canvas(Modifier.weight(1f).height(30.dp)) {
            val n = 40; val gap = size.width / n; val w = gap * 0.5f
            for (k in 0 until n) {
                val v = bars.getOrNull(bars.size - n + k) ?: 0f
                val h = (size.height * (0.12f + 0.88f * v)).coerceAtLeast(w)
                drawRoundRect(brush, topLeft = androidx.compose.ui.geometry.Offset(k * gap + (gap - w) / 2, (size.height - h) / 2), size = androidx.compose.ui.geometry.Size(w, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2), alpha = if (v == 0f) 0.35f else 1f)
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(40.dp).clip(CircleShape).background(C.surface2).clickable { Recorder.finish(Ui.act, asText = true) }, contentAlignment = Alignment.Center) {
            Icon(Ic.Type, "Turn into text", Modifier.size(18.dp), tint = C.text)
        }
        Spacer(Modifier.width(6.dp))
        Box(Modifier.size(42.dp).clip(CircleShape).background(C.aurora).clickable { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); Recorder.finish(Ui.act, asText = false) }, contentAlignment = Alignment.Center) {
            Icon(Ic.ArrowUpward, "Send voice message", Modifier.size(19.dp), tint = androidx.compose.ui.graphics.Color.White)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Composer() {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(Ui.focusComposer) { if (Ui.focusComposer > 0) { kotlinx.coroutines.delay(150); runCatching { focus.requestFocus() }; keyboard?.show() } }
    if (Ui.attachSheet) AttachSheet { Ui.attachSheet = false }
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 8.dp)) {
        Chat.pendingContext?.let { (_, p) ->
            Row(Modifier.padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(C.agentSoft).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Globe, null, Modifier.size(15.dp), tint = C.agent); Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f, fill = false)) {
                    Text("Asking about this page", color = C.agent, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp))
                    Text(p.title, color = C.text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { Chat.pendingContext = null }, modifier = Modifier.size(30.dp)) { Icon(Ic.Close, "Remove page", Modifier.size(15.dp), tint = C.muted) }
            }
        }
        Ui.editing?.let {
            Row(Modifier.padding(start = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Edit, null, Modifier.size(14.dp), tint = C.agent); Spacer(Modifier.width(6.dp))
                Text("Editing your message", color = C.agent, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                Text("Cancel", color = C.muted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Ui.editing = null; Ui.draft = "" }.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }
        AnimatedVisibility(Ui.attachments.isNotEmpty() || Ui.uploads.isNotEmpty()) {
            Row(Modifier.padding(bottom = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Ui.attachments.forEach { a ->
                    Box {
                        if (a.kind == "image" && a.id != null) NetImage(Api.abs("blob/${a.id}"), Modifier.size(60.dp).clip(RoundedCornerShape(16.dp)).background(C.surface2))
                        else { val (ic, tint) = kindIcon(a.fileKind)
                            FileChip(ic, tint, a.name, listOf(kindLabel(a.fileKind, a.name), if (a.duration > 0) mmss(a.duration) else humanSize(a.size)).filter { it.isNotBlank() }.joinToString(" · ")) }
                        Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp).clip(CircleShape).background(C.scrim).clickable { Ui.attachments.remove(a) }, contentAlignment = Alignment.Center) {
                            Icon(Ic.Close, "Remove", Modifier.size(12.dp), tint = androidx.compose.ui.graphics.Color.White)
                        }
                    }
                }
                Ui.uploads.forEach { u -> val (ic, tint) = kindIcon(u.kind)
                    FileChip(ic, tint, u.name, if (u.progress in 0.01f..0.99f) "Uploading ${(u.progress * 100).toInt()}%" else if (u.kind == "voice" || u.kind == "audio" || u.kind == "video") "Listening…" else "Reading…", u.progress) }
            }
        }
        val shape = RoundedCornerShape(28.dp)
        val focused = remember { mutableStateOf(false) }
        val border by androidx.compose.animation.animateColorAsState(if (focused.value) C.agent.copy(alpha = .55f) else C.line2, label = "b")
        Row(Modifier.fillMaxWidth().shadow(if (C.dark) 0.dp else 12.dp, shape, ambientColor = C.g1.copy(alpha = .10f), spotColor = C.g1.copy(alpha = .12f))
            .clip(shape).background(C.surface).border(1.dp, border, shape).padding(6.dp).animateContentSize(), verticalAlignment = Alignment.Bottom) {
            if (Recorder.active) RecordingBar() else {
            Box(Modifier.size(40.dp).clip(CircleShape).background(C.surface2).clickable { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); Ui.attachSheet = true }, contentAlignment = Alignment.Center) {
                Icon(Ic.Plus, "Add photos, files or voice", Modifier.size(21.dp), tint = C.text)
            }
            Box(Modifier.weight(1f).heightIn(min = 40.dp, max = 168.dp).padding(start = 10.dp, end = 4.dp), contentAlignment = Alignment.CenterStart) {
                if (Ui.draft.isEmpty()) Text("Ask Cairn anything", color = C.faint, style = MaterialTheme.typography.bodyLarge)
                BasicTextField(Ui.draft, { Ui.draft = it }, textStyle = MaterialTheme.typography.bodyLarge.copy(color = C.text), cursorBrush = C.aurora,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).focusRequester(focus).onFocusChanged { focused.value = it.isFocused }.verticalScroll(rememberScrollState()))
            }
            val canSend = (Ui.draft.isNotBlank() || Ui.attachments.isNotEmpty()) && Ui.uploading == 0
            if (!canSend && !Chat.busy) Box(Modifier.size(40.dp).clip(CircleShape).combinedClickable(onClick = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); Ui.act.recordVoice() },
                onLongClick = { Ui.act.startVoice() }), contentAlignment = Alignment.Center) { Icon(Ic.Mic, "Voice message (hold to dictate)", Modifier.size(20.dp), tint = C.muted) }
            Spacer(Modifier.width(4.dp))
            val state = when { Chat.busy -> 2; canSend -> 1; else -> 0 }
            val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val pressed by press.collectIsPressedAsState()
            val sc by animateFloatAsState(if (pressed) .9f else 1f, spring(.5f, 600f), label = "s")
            Box(Modifier.size(40.dp).graphicsLayer { scaleX = sc; scaleY = sc }.clip(CircleShape)
                .then(if (state == 2) Modifier.background(C.surface3) else Modifier.background(C.aurora))
                .clickable(press, null) {
                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                    when (state) {
                        2 -> Chat.stop()
                        1 -> { val t = Ui.draft.trim(); val att = Ui.attachments.toList(); val edit = Ui.editing
                            Ui.draft = ""; Ui.attachments.clear(); Ui.editing = null
                            Chat.send(t, att, editFrom = edit) }
                        else -> Ui.act.startLive()
                    }
                }, contentAlignment = Alignment.Center) {
                androidx.compose.animation.AnimatedContent(state, label = "send", transitionSpec = { (androidx.compose.animation.fadeIn(tween(150)) + androidx.compose.animation.scaleIn(initialScale = .7f)) togetherWith androidx.compose.animation.fadeOut(tween(100)) }) { st ->
                    when (st) {
                        2 -> Icon(Ic.Square, "Stop", Modifier.size(15.dp), tint = C.text)
                        1 -> Icon(Ic.ArrowUpward, "Send", Modifier.size(19.dp), tint = androidx.compose.ui.graphics.Color.White)
                        else -> Icon(Ic.AudioLines, "Cairn Live", Modifier.size(19.dp), tint = androidx.compose.ui.graphics.Color.White)
                    }
                }
            }
            }
        }
        AnimatedVisibility(Chat.messages.isNotEmpty()) {
            Text("Cairn can make mistakes. Check important info.", color = C.faint, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp), modifier = Modifier.fillMaxWidth().padding(top = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}
