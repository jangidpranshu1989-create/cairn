package app.cairn.browser.ui

import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.DateUtils
import android.text.format.Formatter
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cairn.browser.BuildConfig
import app.cairn.browser.agent.Llm
import app.cairn.browser.agent.PageTools
import app.cairn.browser.browser.Browser
import app.cairn.browser.data.*
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import app.cairn.browser.service.ReadAloud
import app.cairn.browser.service.SyncService
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

@Composable
fun Screens(route: String) {
    BackHandler { Ui.back() }
    Column(Modifier.fillMaxSize().background(C.bg).navigationBarsPadding()) {
        when (route) {
            "history" -> HistoryScreen()
            "bookmarks" -> BookmarksScreen()
            "downloads" -> DownloadsScreen()
            "reader" -> ReaderScreen()
            "offline" -> OfflineScreen()
            "offline/view" -> OfflineViewer()
            "settings" -> SettingsHome()
            "settings/general" -> GeneralSettings()
            "settings/privacy" -> PrivacySettings()
            "settings/sites" -> SiteSettings()
            "settings/site" -> SiteDetail()
            "settings/dns" -> SecureDnsScreen()
            "settings/payments" -> AutofillScreen("cards")
            "settings/addresses" -> AutofillScreen("addresses")
            "settings/clear" -> ClearData()
            "settings/passwords" -> PasswordSettings()
            "settings/ai" -> AiSettings()
            "settings/account" -> AccountScreen()
            "settings/pair" -> PairScreen()
            "settings/files" -> FilesScreen()
            "settings/about" -> AboutScreen()
            "settings/support" -> SupportScreen()
            "settings/pro" -> ProScreen()
            "settings/profile" -> ProfileScreen()
            "settings/cards" -> CardsScreen()
            "settings/prices" -> PricesScreen()
            "settings/recall" -> RecallScreen()
            else -> SettingsHome()
        }
    }
}

private fun openUrl(url: String) { Ui.screen = null; Ui.stack.clear(); Browser.newTab(url, Browser.current?.incognito == true) }
private fun dayLabel(at: Long): String {
    val now = Calendar.getInstance(); val c = Calendar.getInstance().apply { timeInMillis = at }
    val same = now.get(Calendar.YEAR) == c.get(Calendar.YEAR)
    return when {
        DateUtils.isToday(at) -> "Today"
        DateUtils.isToday(at + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
        else -> DateFormat.getDateInstance(if (same) DateFormat.MEDIUM else DateFormat.LONG).format(Date(at))
    }
}

@Composable
private fun SearchField(value: String, hint: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(24.dp),
        placeholder = { Text(hint, color = C.faint) }, leadingIcon = { Icon(Ic.Search, null, tint = C.faint) },
        trailingIcon = { if (value.isNotEmpty()) IconBtn(Ic.Close, "Clear", tint = C.faint) { onChange("") } }, colors = fieldColors())
}

// ---------------------------------------------------------------- History
@Composable
fun HistoryScreen() {
    var q by remember { mutableStateOf("") }
    val v = BrowserDb.version.intValue
    // Paged off the main thread: 80 rows at a time, the next page loads as you near the end (infinite scroll).
    var limit by remember(q) { mutableIntStateOf(80) }
    var loaded by remember { mutableStateOf<List<app.cairn.browser.data.HistoryItem>?>(null) }
    LaunchedEffect(q, v, limit) {
        if (q.isNotEmpty()) kotlinx.coroutines.delay(120)
        loaded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { BrowserDb.history(q, limit) }.getOrDefault(emptyList()) }
    }
    val list = loaded.orEmpty()
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    val nearEnd by remember { derivedStateOf { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= state.layoutInfo.totalItemsCount - 12 } == true } }
    LaunchedEffect(nearEnd, list.size) { if (nearEnd && list.size >= limit && limit < 5000) limit += 80 }
    ScreenHeader("History", { Ui.back() }) { TextButton(onClick = { Ui.go("settings/clear") }) { Text("Clear data", color = C.muted) } }
    SearchField(q, "Search history") { q = it }
    if (loaded == null) SkeletonRows(9)
    else if (list.isEmpty()) EmptyState(Ic.History, if (q.isEmpty()) "No history yet" else "No matches", if (q.isEmpty()) "Pages you visit appear here. Private tabs are never saved." else "Try a different word.", Modifier.fillMaxSize())
    else LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = 24.dp)) {
        list.groupBy { dayLabel(it.at) }.forEach { (day, items) ->
            item(key = "h-$day") { SectionLabel(day) }
            items(items, key = { it.id }) { h ->
                Row(Modifier.fillMaxWidth().clickable { openUrl(h.url) }.padding(start = 20.dp, end = 4.dp).height(60.dp), verticalAlignment = Alignment.CenterVertically) {
                    Favicon(h.url, size = 20.dp); Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(h.title.ifBlank { h.url }, color = C.text, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${hostOf(h.url)} · ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(h.at))}", color = C.faint, fontSize = 12.sp, maxLines = 1)
                    }
                    IconBtn(Ic.Close, "Remove", tint = C.faint) { BrowserDb.deleteHistory(h.id) }
                }
            }
        }
        if (list.size >= limit) item(key = "more") { SkeletonRows(2) }
    }
}

// ---------------------------------------------------------------- Bookmarks
@Composable
fun BookmarksScreen() {
    var q by remember { mutableStateOf("") }
    var edit by remember { mutableStateOf<Bookmark?>(null) }
    val v = BrowserDb.version.intValue
    val list = remember(q, v) { runCatching { BrowserDb.bookmarks(q) }.getOrDefault(emptyList()) }
    ScreenHeader("Bookmarks", { Ui.back() })
    SearchField(q, "Search bookmarks") { q = it }
    if (list.isEmpty()) EmptyState(Ic.BookmarkBorder, if (q.isEmpty()) "No bookmarks yet" else "No matches", "Tap ⋮ → Bookmark on any page to save it here.", Modifier.fillMaxSize())
    else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        items(list, key = { it.id }) { b ->
            var menu by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().clickable { openUrl(b.url) }.padding(start = 20.dp, end = 4.dp).height(62.dp), verticalAlignment = Alignment.CenterVertically) {
                Favicon(b.url, size = 20.dp); Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(b.title.ifBlank { b.url }, color = C.text, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(hostOf(b.url), color = C.faint, fontSize = 12.sp, maxLines = 1)
                }
                Box {
                    IconBtn(Ic.MoreVert, "Options", tint = C.faint) { menu = true }
                    DropdownMenu(menu, { menu = false }, containerColor = C.surface2) {
                        DropdownMenuItem({ Text("Open in new tab", color = C.text) }, { menu = false; openUrl(b.url) })
                        DropdownMenuItem({ Text("Open in private tab", color = C.text) }, { menu = false; Ui.screen = null; Browser.newTab(b.url, incognito = true) })
                        DropdownMenuItem({ Text("Edit", color = C.text) }, { menu = false; edit = b })
                        DropdownMenuItem({ Text("Delete", color = C.err) }, { menu = false; BrowserDb.deleteBookmark(b.id) })
                    }
                }
            }
        }
    }
    edit?.let { b ->
        var t by remember(b) { mutableStateOf(b.title) }; var u by remember(b) { mutableStateOf(b.url) }
        AlertDialog(onDismissRequest = { edit = null }, containerColor = C.surface2, title = { Text("Edit bookmark", color = C.text) },
            text = { Column {
                OutlinedTextField(t, { t = it }, label = { Text("Name") }, singleLine = true, colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(u, { u = it }, label = { Text("URL") }, singleLine = true, colors = fieldColors(), modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            } },
            confirmButton = { TextButton(onClick = { BrowserDb.renameBookmark(b.id, t.trim(), u.trim()); edit = null }, enabled = u.isNotBlank()) { Text("Save", color = C.text) } },
            dismissButton = { TextButton(onClick = { edit = null }) { Text("Cancel", color = C.muted) } })
    }
}

// ---------------------------------------------------------------- Downloads
@Composable
fun DownloadsScreen() {
    val ctx = LocalContext.current
    val v = BrowserDb.version.intValue
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); tick++ } }
    var loadedD by remember { mutableStateOf<List<app.cairn.browser.data.DownloadItem>?>(null) }
    LaunchedEffect(v) { loadedD = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { BrowserDb.downloads() }.getOrDefault(emptyList()) } }
    val list = loadedD.orEmpty()
    val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val jobs = app.cairn.browser.service.Downloader.jobs
    var cat by rememberSaveable { mutableStateOf("all") }
    var q by rememberSaveable { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf<app.cairn.browser.data.DownloadItem?>(null) }
    val cats = listOf("all" to "All", "images" to "Images", "videos" to "Videos", "audio" to "Audio", "docs" to "Docs", "apks" to "APKs", "other" to "Other")
    val shown = list.filter { (cat == "all" || app.cairn.browser.service.Downloader.categoryOf(it.name, it.mime) == cat) && (q.isBlank() || it.name.contains(q.trim(), true) || it.url.contains(q.trim(), true)) }
    val fileUri = { d: app.cairn.browser.data.DownloadItem -> if (d.uri.isNotEmpty()) Uri.parse(d.uri) else if (d.dmId > 0) runCatching { dm.getUriForDownloadedFile(d.dmId) }.getOrNull() else null }
    // Chrome-style "Deleted": the file is gone from storage but still in the list
    val missing = remember(loadedD, tick / 5) { list.filter { jobs[it.id] == null && it.uri.isNotEmpty() }.take(150).filter { d ->
        val u = Uri.parse(d.uri)
        if (u.scheme == "file") !java.io.File(u.path ?: "").exists()
        else runCatching { ctx.contentResolver.openFileDescriptor(u, "r")?.use { false } ?: true }.getOrElse { it is java.io.FileNotFoundException } }.map { it.id }.toSet() }
    fun deleteFile(d: app.cairn.browser.data.DownloadItem) {
        runCatching {
            val u = fileUri(d)
            when {
                d.dmId > 0 && d.dmId != app.cairn.browser.service.Downloader.ENGINE -> dm.remove(d.dmId)
                u?.scheme == "file" -> java.io.File(u.path ?: "").delete()
                u != null -> ctx.contentResolver.delete(u, null, null)
            }
        }.onSuccess { BrowserDb.deleteDownload(d.id); act.toast("Deleted ${d.name}") }.onFailure { act.toast("Couldn't delete this file: ${it.message ?: "permission denied"}") }
    }
    confirmDelete?.let { d ->
        AlertDialog(onDismissRequest = { confirmDelete = null }, containerColor = C.surface2,
            title = { Text("Delete file?", color = C.text) }, text = { Text("\"${d.name}\" will be removed from your phone.", color = C.muted) },
            confirmButton = { TextButton(onClick = { deleteFile(d); confirmDelete = null }) { Text("Delete", color = C.err) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel", color = C.muted) } })
    }
    ScreenHeader("Downloads", { Ui.back() }) {
        if (list.isNotEmpty()) TextButton(onClick = { list.filter { jobs[it.id] == null }.forEach { BrowserDb.deleteDownload(it.id) } }) { Text("Clear list", color = C.muted) }
    }
    if (loadedD == null) { SkeletonRows(6); return }
    if (list.isEmpty()) { EmptyState(Ic.Download, "No downloads", "Files you download, PDFs and screenshots Cairn saves appear here.", Modifier.fillMaxSize()); return }
    SearchField(q, "Search downloads") { q = it }
    val active = list.count { jobs[it.id]?.let { j -> j.state == app.cairn.browser.service.Downloader.State.RUNNING || j.state == app.cairn.browser.service.Downloader.State.QUEUED } == true }
    val onDisk = list.filter { it.id !in missing }.sumOf { it.size.coerceAtLeast(0) }
    Text(listOf("${list.size} item${if (list.size == 1) "" else "s"}", if (active > 0) "$active downloading" else "", if (onDisk > 0) Formatter.formatShortFileSize(ctx, onDisk) + " on this phone" else "").filter { it.isNotEmpty() }.joinToString(" · "),
        color = C.faint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        cats.forEach { (k, label) ->
            val n = if (k == "all") list.size else list.count { app.cairn.browser.service.Downloader.categoryOf(it.name, it.mime) == k }
            if (k == "all" || n > 0) Box(Modifier.clip(CircleShape).background(if (cat == k) C.text else C.surface).clickable { cat = k }.padding(horizontal = 14.dp, vertical = 7.dp)) {
                Text("$label${if (k != "all") " · $n" else ""}", color = if (cat == k) C.bg else C.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
    if (shown.isEmpty()) EmptyState(Ic.Download, "Nothing here", if (q.isNotBlank()) "No downloads match \"$q\"." else "No downloads in this category yet.", Modifier.fillMaxSize())
    else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
      shown.groupBy { dayLabel(it.at) }.forEach { (day, group) ->
        item(key = "day:$day") { Text(day, color = C.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp)) }
        items(group, key = { it.id }) { d ->
            val job = jobs[d.id]
            // Legacy rows from the system DownloadManager (before Cairn 2.3)
            val st = remember(tick, d.dmId) {
                if (d.dmId <= 0) null else runCatching { dm.query(DownloadManager.Query().setFilterById(d.dmId)).use { c ->
                    if (!c.moveToFirst()) null else Triple(c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                        c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)), c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)))
                } }.getOrNull()
            }
            val legacyRunning = st != null && (st.first == DownloadManager.STATUS_RUNNING || st.first == DownloadManager.STATUS_PENDING || st.first == DownloadManager.STATUS_PAUSED)
            val running = job != null && (job.state == app.cairn.browser.service.Downloader.State.RUNNING || job.state == app.cairn.browser.service.Downloader.State.QUEUED)
            val paused = job?.state == app.cairn.browser.service.Downloader.State.PAUSED
            val failed = job?.state == app.cairn.browser.service.Downloader.State.FAILED || st?.first == DownloadManager.STATUS_FAILED || (d.dmId == app.cairn.browser.service.Downloader.ENGINE && d.uri.isEmpty() && job == null)
            val busy = running || paused || legacyRunning
            val uri = if (d.uri.isNotEmpty()) Uri.parse(d.uri) else if (d.dmId > 0) dm.getUriForDownloadedFile(d.dmId) else null
            Row(Modifier.fillMaxWidth().clickable(enabled = !busy && uri != null) {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, d.mime.ifBlank { "*/*" }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }.onFailure { act.toast("No app can open this file") }
            }.padding(start = 20.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(C.surface), contentAlignment = Alignment.Center) {
                    Icon(when (app.cairn.browser.service.Downloader.categoryOf(d.name, d.mime)) { "images" -> Ic.Image; "videos" -> Ic.Movie; "audio" -> Ic.MusicNote; "apks" -> Ic.PhoneAndroid
                        else -> if (d.mime.contains("pdf")) Ic.PictureAsPdf else if (d.mime.contains("zip")) Ic.FolderZip else Ic.InsertDriveFile }, null, Modifier.size(20.dp), tint = C.muted)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(d.name, color = C.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    when {
                        job != null && (running || paused) -> {
                            Spacer(Modifier.height(6.dp))
                            if (job.total > 0) LinearProgressIndicator({ (job.received / job.total.toFloat()).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(3.dp).clip(CircleShape), color = if (paused) C.faint else C.text, trackColor = C.surface3)
                            else if (running) LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape), color = C.text, trackColor = C.surface3)
                            val size = Formatter.formatShortFileSize(ctx, job.received) + if (job.total > 0) " of " + Formatter.formatShortFileSize(ctx, job.total) else ""
                            val info = if (paused) "Paused · $size" else listOf(size, if (job.speed > 0) Formatter.formatShortFileSize(ctx, job.speed) + "/s" else "", app.cairn.browser.service.Downloader.eta(job.etaSec)).filter { it.isNotEmpty() }.joinToString(" · ")
                            Text(info, color = C.faint, fontSize = 11.5.sp, modifier = Modifier.padding(top = 4.dp), maxLines = 1)
                        }
                        legacyRunning -> {
                            Spacer(Modifier.height(6.dp))
                            if (st!!.third > 0) LinearProgressIndicator({ st.second / st.third.toFloat() }, Modifier.fillMaxWidth().height(3.dp).clip(CircleShape), color = C.text, trackColor = C.surface3)
                            else LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape), color = C.text, trackColor = C.surface3)
                        }
                        failed -> Text("Failed${job?.error?.let { " · $it" } ?: ""} · ${hostOf(d.url)}", color = C.err, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        d.id in missing -> Text("Deleted · ${hostOf(d.url).ifBlank { "Cairn" }}", color = C.faint, fontSize = 12.sp, maxLines = 1, textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough)
                        else -> Text("${Formatter.formatShortFileSize(ctx, if (d.size > 0) d.size else st?.third ?: 0)} · ${hostOf(d.url).ifBlank { "Cairn" }} · ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(d.at))}", color = C.faint, fontSize = 12.sp, maxLines = 1)
                    }
                }
                when {
                    running -> { IconBtn(Ic.Pause, "Pause", tint = C.muted) { app.cairn.browser.service.Downloader.pause(d.id) }; IconBtn(Ic.Close, "Cancel", tint = C.faint) { app.cairn.browser.service.Downloader.cancel(d.id) } }
                    paused -> { IconBtn(Ic.PlayArrow, "Resume", tint = C.text) { app.cairn.browser.service.Downloader.resume(d.id) }; IconBtn(Ic.Close, "Cancel", tint = C.faint) { app.cairn.browser.service.Downloader.cancel(d.id) } }
                    legacyRunning -> IconBtn(Ic.Close, "Cancel", tint = C.faint) { dm.remove(d.dmId); BrowserDb.deleteDownload(d.id) }
                    failed -> IconBtn(Ic.Refresh, "Retry", tint = C.muted) {
                        if (job != null) app.cairn.browser.service.Downloader.resume(d.id)
                        else { BrowserDb.deleteDownload(d.id); app.cairn.browser.browser.Downloads.enqueue(ctx, d.url, null, null, d.mime, null, false, d.name) }
                    }
                }
                if (!running && !legacyRunning) {
                    var menu by remember { mutableStateOf(false) }
                    val gone = d.id in missing
                    Box {
                        IconBtn(Ic.MoreVert, "More actions", tint = C.faint) { menu = true }
                        DropdownMenu(menu, { menu = false }, containerColor = C.surface2) {
                            val MI: @Composable (androidx.compose.ui.graphics.vector.ImageVector, String, androidx.compose.ui.graphics.Color?, () -> Unit) -> Unit = { ic, label, tint, f -> DlMenuItem(ic, label, tint ?: C.text) { menu = false; f() } }
                            if (!failed && !paused && !gone && uri != null) {
                                MI(Ic.FolderOpen, "Open", null) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, d.mime.ifBlank { "*/*" }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }.onFailure { act.toast("No app can open this file") } }
                                MI(Ic.Share, "Share", null) { runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(d.mime.ifBlank { "*/*" }).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) } }
                            }
                            if (d.url.startsWith("http")) {
                                MI(Ic.ContentCopy, "Copy download link", null) { copyText(ctx, "Download link", d.url); act.toast("Link copied") }
                                MI(Ic.Refresh, if (failed || gone) "Retry download" else "Download again", null) { if (job != null) app.cairn.browser.service.Downloader.cancel(d.id); BrowserDb.deleteDownload(d.id); app.cairn.browser.browser.Downloads.enqueue(ctx, d.url, null, null, d.mime, null, false, d.name) }
                            }
                            if (!paused) MI(Ic.Close, "Remove from list", null) { BrowserDb.deleteDownload(d.id) }
                            if (!failed && !paused && !gone && uri != null) MI(Ic.Delete, "Delete file", C.err) { confirmDelete = d }
                        }
                    }
                }
            }
        }
      }
    }
}

@Composable
private fun DlMenuItem(ic: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) =
    DropdownMenuItem({ Text(label, color = tint) }, onClick, leadingIcon = { Icon(ic, null, Modifier.size(18.dp), tint = tint) })

// ---------------------------------------------------------------- Sync passphrase
/** mode: "set" | "unlock" | "manage" (change / remove) | "reset" */
@Composable
private fun PassphraseDialog(start: String, close: () -> Unit) {
    var mode by remember { mutableStateOf(start) }
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val S = app.cairn.browser.vault.Sync
    fun run(block: () -> Unit, ok: String) { busy = true; err = null
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val r = runCatching(block)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { busy = false; r.onSuccess { act.toast(ok); Haptics.confirm(); close() }.onFailure { err = it.message ?: "Something went wrong" } }
        } }
    val title = when (mode) { "unlock" -> "Enter sync passphrase"; "manage" -> "Sync passphrase"; "remove" -> "Remove passphrase"; "reset" -> "Reset sync"; else -> "Set a sync passphrase" }
    AlertDialog(onDismissRequest = { if (!busy) close() }, containerColor = C.surface2, title = { Text(title, color = C.text) },
        text = { Column {
            Text(when (mode) {
                "unlock" -> "Your synced data is encrypted with a passphrase only you know. Enter it to start syncing on this phone."
                "manage" -> "Type a new passphrase to change it. Your other signed-in devices keep syncing."
                "remove" -> "Enter your Cairn account password. Sync will be protected by your account password again."
                "reset" -> "Forgot the passphrase? Resetting deletes the encrypted copy on the server and this phone uploads its data again with a new key. Enter your account password."
                else -> "Encrypts bookmarks, history, passwords, passkeys, cards and addresses with a passphrase that never leaves your devices. Cairn can't recover it if you forget it."
            }, color = C.muted, fontSize = 13.5.sp)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(a, { a = it }, label = { Text(if (mode == "remove" || mode == "reset") "Account password" else if (mode == "manage") "New passphrase" else "Passphrase") }, singleLine = true,
                colors = fieldColors(), shape = RoundedCornerShape(12.dp), visualTransformation = PasswordVisualTransformation())
            if (mode == "set" || mode == "manage") { Spacer(Modifier.height(8.dp))
                OutlinedTextField(b, { b = it }, label = { Text("Confirm passphrase") }, singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp), visualTransformation = PasswordVisualTransformation()) }
            err?.let { Spacer(Modifier.height(8.dp)); Text(it, color = C.err, fontSize = 13.sp) }
            if (mode == "unlock") TextButton(onClick = { mode = "reset"; a = ""; err = null }) { Text("Forgot passphrase?", color = C.muted) }
            if (mode == "manage") TextButton(onClick = { mode = "remove"; a = ""; b = ""; err = null }) { Text("Remove passphrase", color = C.err) }
        } },
        confirmButton = { TextButton(enabled = !busy && a.isNotEmpty(), onClick = {
            when (mode) {
                "unlock" -> run({ S.unlockPassphrase(a) }, "Sync unlocked")
                "remove" -> run({ S.removePassphrase(a) }, "Passphrase removed")
                "reset" -> run({ S.resetSync(a) }, "Sync reset")
                else -> if (a != b) err = "Passphrases don't match" else run({ S.setPassphrase(a) }, "Passphrase saved")
            }
        }) { Text(if (busy) "Please wait…" else when (mode) { "unlock" -> "Unlock"; "remove" -> "Remove"; "reset" -> "Reset"; else -> "Save" }, color = if (mode == "reset" || mode == "remove") C.err else C.text) } },
        dismissButton = { TextButton(enabled = !busy, onClick = close) { Text("Cancel", color = C.muted) } })
}

// ---------------------------------------------------------------- Offline pages
private var offlineOpen: app.cairn.browser.browser.Offline.Page? = null

@Composable
fun OfflineScreen() {
    val ctx = LocalContext.current
    val v = app.cairn.browser.browser.Offline.version.intValue
    val list = remember(v) { app.cairn.browser.browser.Offline.list(ctx) }
    ScreenHeader("Offline pages", { Ui.back() })
    if (list.isEmpty()) EmptyState(Ic.CloudOff, "No offline pages", "Open the menu on any page and tap Save for offline to read it later without internet.", Modifier.fillMaxSize())
    else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        items(list, key = { it.id }) { p ->
            Row(Modifier.fillMaxWidth().clickable { offlineOpen = p; Ui.go("offline/view") }.padding(start = 20.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(C.surface), contentAlignment = Alignment.Center) { Icon(Ic.CloudOff, null, Modifier.size(20.dp), tint = C.muted) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.title, color = C.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${hostOf(p.url)} · ${Formatter.formatShortFileSize(ctx, p.size)} · ${dayLabel(p.at)}", color = C.faint, fontSize = 12.sp, maxLines = 1)
                }
                IconBtn(Ic.OpenInNew, "Open live page", tint = C.faint) { Ui.back(); Browser.newTab(p.url) }
                IconBtn(Ic.Delete, "Delete", tint = C.faint) { app.cairn.browser.browser.Offline.delete(ctx, p.id) }
            }
        }
    }
}

/** Shows a saved archive in an isolated WebView: scripts off, no network, file access limited to this one view. */
@Composable
fun OfflineViewer() {
    val p = offlineOpen ?: run { Ui.back(); return }
    ScreenHeader(p.title, { Ui.back() }) { IconBtn(Ic.OpenInNew, "Open live page") { Ui.back(); Ui.back(); Browser.newTab(p.url) } }
    androidx.compose.ui.viewinterop.AndroidView({ c ->
        android.webkit.WebView(c).apply {
            settings.javaScriptEnabled = false; settings.allowFileAccess = true; settings.blockNetworkLoads = true
            settings.allowContentAccess = false; settings.builtInZoomControls = true; settings.displayZoomControls = false
            webViewClient = object : android.webkit.WebViewClient() {
                override fun shouldOverrideUrlLoading(view: android.webkit.WebView, r: android.webkit.WebResourceRequest): Boolean {
                    if (r.url.scheme == "http" || r.url.scheme == "https") { Ui.back(); Ui.back(); Browser.newTab(r.url.toString()) }
                    return true
                }
            }
            loadUrl(android.net.Uri.fromFile(p.file).toString())
        }
    }, Modifier.fillMaxSize())
}

// ---------------------------------------------------------------- Reader view
@Composable
fun ReaderScreen() {
    val tab = Browser.current
    val art by produceState<app.cairn.browser.agent.Article?>(null, tab) { value = tab?.web?.let { runCatching { PageTools.article(it) }.getOrNull() } }
    var size by remember { mutableIntStateOf(18) }
    ScreenHeader("Reader", { Ui.back() }) {
        IconBtn(Ic.TextDecrease, "Smaller text") { size = (size - 1).coerceAtLeast(14) }
        IconBtn(Ic.TextIncrease, "Larger text") { size = (size + 1).coerceAtMost(26) }
        IconBtn(Ic.Headphones, "Listen") { art?.let { ReadAloud.speak(it.title, it.text, it.lang) }; Ui.back() }
    }
    val a = art
    if (a == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(22.dp), color = C.muted, strokeWidth = 2.dp) }
    else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 12.dp)) {
        Text(hostOf(a.url), color = C.faint, fontSize = 12.5.sp)
        Spacer(Modifier.height(8.dp))
        Text(a.title, color = C.text, fontSize = (size + 8).sp, lineHeight = (size + 14).sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Serif)
        if (a.byline.isNotBlank()) Text(a.byline, color = C.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(20.dp))
        a.text.split(Regex("\n{2,}")).filter { it.isNotBlank() }.forEach { p ->
            Text(p.trim(), color = C.text, fontSize = size.sp, lineHeight = (size * 1.6f).sp, fontFamily = FontFamily.Serif, modifier = Modifier.padding(bottom = 16.dp))
        }
        Spacer(Modifier.height(40.dp))
    }
}

// ---------------------------------------------------------------- Settings
@Composable
fun SettingsHome() {
    val paired by AppState.paired.collectAsStateWithLifecycle()
    ScreenHeader("Settings", { Ui.back() })
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
        Spacer(Modifier.height(4.dp))
        Group {
            Row(Modifier.fillMaxWidth().clickable { Ui.go("settings/account") }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(CircleShape).background(if (Prefs.hasAccount) C.accent else C.surface3), contentAlignment = Alignment.Center) {
                    if (Prefs.hasAccount) Text(Prefs.userName.take(1).uppercase().ifEmpty { "S" }, color = C.accentInk, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                    else Icon(Ic.Person, null, tint = C.muted)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (Prefs.hasAccount) Prefs.userName else "Create your Cairn account", color = C.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Text(if (Prefs.hasAccount) Prefs.userEmail else "One account for every phone and computer", color = C.muted, fontSize = 12.5.sp, maxLines = 2)
                }
                Icon(Ic.ChevronRight, null, tint = C.faint)
            }
        }
        if (!runCatching { act.isDefaultBrowser }.getOrDefault(true)) {
            Spacer(Modifier.height(12.dp))
            Group { Row2(Ic.Language, "Make Cairn your default browser", "Open links from other apps in Cairn", onClick = { act.requestDefaultBrowser { } }) }
        }
        SectionLabel("Basics")
        Group {
            Row2(Ic.Tune, "General", "Search engine, theme, tabs, text size", onClick = { Ui.go("settings/general") }); Divider()
            Row2(Ic.Shield, "Privacy and security", if (Prefs.shield) "Shield on · ${"%,d".format(Prefs.shieldTotal)} blocked" else "Shield off", onClick = { Ui.go("settings/privacy") }); Divider()
            Row2(Ic.Key, "Passwords and passkeys", "Saved with your device's password manager", onClick = { Ui.go("settings/passwords") }); Divider()
            Row2(Ic.CreditCard, "Payment methods", "Saved cards, filled on checkout forms", onClick = { Ui.go("settings/payments") }); Divider()
            Row2(Ic.Home, "Addresses and more", "Shipping and billing addresses", onClick = { Ui.go("settings/addresses") }); Divider()
            Row2(Ic.Download, "Downloads", null, onClick = { Ui.go("downloads") })
        }
        SectionLabel("Cairn")
        Group {
            Row2(Ic.AutoAwesome, "AI and assistant", "Built in · ready to use", onClick = { Ui.go("settings/ai") }); Divider()
            Row2(Ic.Wand, "Delivery profile", "Checkout forms filled for you", onClick = { Ui.go("settings/profile") }); Divider()
            Row2(Ic.BadgePercent, "Cards and offers", "Best bank discount and coupon at checkout", onClick = { Ui.go("settings/cards") }); Divider()
            Row2(Ic.BellRing, "Price alerts", "Price drops and back-in-stock", onClick = { Ui.go("settings/prices") }); Divider()
            Row2(Ic.Brain, "Recall", if (Prefs.memory) "Find pages by what they said" else "Off", onClick = { Ui.go("settings/recall") }); Divider()
            Row2(Ic.Devices, "Phone and computer", if (paired) "Connected to your account" else "Approve payments and get files from your computer", onClick = { Ui.go("settings/pair") }); Divider()
            Row2(Ic.FolderOpen, "Files from your computer", null, onClick = { Ui.go("settings/files") })
        }
        SectionLabel("More")
        val ctx = LocalContext.current
        Group {
            Row2(Ic.Notifications, "Notifications", null, onClick = { ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)) }); Divider()
            Row2(Ic.WorkspacePremium, "Cairn Pro", if (app.cairn.browser.data.Plan.isPro) "Active until ${app.cairn.browser.data.Plan.untilLabel()}" else "Free plan · unlimited agent from ₹199/month", onClick = { Ui.go("settings/pro") }); Divider()
            Row2(Ic.Payments, "Support & contact", "Email or WhatsApp us", onClick = { Ui.go("settings/support") }); Divider()
            Row2(Ic.Info, "About Cairn", "Version ${BuildConfig.VERSION_NAME}", onClick = { Ui.go("settings/about") })
        }
    }
}

@Composable
private fun Choice(title: String, options: List<Pair<String, String>>, value: String, onPick: (String) -> Unit, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    var open by remember { mutableStateOf(false) }
    Row2(icon, title, options.firstOrNull { it.first == value }?.second ?: value, onClick = { open = true })
    if (open) AlertDialog(onDismissRequest = { open = false }, containerColor = C.surface2, title = { Text(title, color = C.text) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            options.forEach { (k, label) ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onPick(k); open = false }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(k == value, { onPick(k); open = false }, colors = RadioButtonDefaults.colors(selectedColor = C.text, unselectedColor = C.muted))
                    Text(label, color = C.text, fontSize = 15.sp)
                }
            }
        } }, confirmButton = { TextButton(onClick = { open = false }) { Text("Cancel", color = C.muted) } })
}

@Composable
fun GeneralSettings() {
    ScreenHeader("General", { Ui.back() })
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
        SectionLabel("Search")
        Group {
            Choice("Search engine", Search.engines.map { it.id to it.name }, Prefs.searchEngine, { Prefs.searchEngine = it }, Ic.Search); Divider()
            Toggle(Ic.Lightbulb, "Search suggestions", "Shows suggestions from your search engine as you type. Off in private tabs.", Prefs.searchSuggestions) { Prefs.searchSuggestions = it }; Divider()
            Toggle(Ic.Sparkle, "AI answers on Cairn Search", "A short answer with linked sources above your results", Prefs.searchAnswers, enabled = Prefs.searchEngine == "cairn") { Prefs.searchAnswers = it }
        }
        Text("Typing a site's name — like youtube or amazon — opens the site directly.", color = C.faint, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        SectionLabel("Home screen")
        Group {
            val ctx = LocalContext.current
            Row2(Ic.Search, "Add search widget", "A Cairn search bar on your Home screen", onClick = { if (!CairnWidget.pin(ctx, false)) act.toast("Long-press your Home screen → Widgets → Cairn") }); Divider()
            Row2(Ic.Grid, "Add quick actions widget", "Search, new tab, private tab, ask and photo", onClick = { if (!CairnWidget.pin(ctx, true)) act.toast("Long-press your Home screen → Widgets → Cairn") })
        }
        SectionLabel("Appearance")
        Group {
            Choice("Theme", listOf("system" to "System default", "dark" to "Dark", "light" to "Light"), Prefs.theme, { Prefs.theme = it }, Ic.DarkMode); Divider()
            Toggle(Ic.Contrast, "Dark web pages", "Darken sites that don't have a dark theme", Prefs.darkPages) { Prefs.darkPages = it; Browser.applySettings() }; Divider()
            Toggle(Ic.UnfoldLess, "Hide the dock while reading", "Scroll down to hide it, up to bring it back", Prefs.compactBar) { Prefs.compactBar = it; if (!it) Ui.collapsed = false }; Divider()
            Toggle(Ic.Refresh, "Pull to refresh", "Pull down at the very top of a page to reload it", Prefs.pullToRefresh) { Prefs.pullToRefresh = it }; Divider()
            Toggle(Ic.TouchApp, "Haptic feedback", "Subtle vibrations for taps, gestures and agent actions", Prefs.haptics) { Prefs.haptics = it; if (it) Haptics.confirm() }
            Row2(Ic.FormatSize, "Text size", "${Prefs.textZoom}%")
            Slider(Prefs.textZoom.toFloat(), { Prefs.textZoom = (it / 5).toInt() * 5 }, Modifier.padding(start = 56.dp, end = 20.dp), valueRange = 50f..200f,
                onValueChangeFinished = { Browser.applySettings() }, colors = SliderDefaults.colors(thumbColor = C.text, activeTrackColor = C.text, inactiveTrackColor = C.surface3))
            Text("The quick brown fox jumps over the lazy dog.", color = C.muted, fontSize = (15 * Prefs.textZoom / 100f).sp, modifier = Modifier.padding(start = 56.dp, end = 20.dp, bottom = 16.dp))
        }
        SectionLabel("Tabs")
        Group {
            Toggle(Ic.Restore, "Reopen tabs on start", "Pick up where you left off", Prefs.restoreTabs) { Prefs.restoreTabs = it }; Divider()
            Choice("Close unused tabs", listOf("0" to "Never", "1" to "After 1 day", "3" to "After 3 days", "7" to "After 7 days", "14" to "After 14 days", "30" to "After 30 days"),
                Prefs.autoCloseTabsDays.toString(), { Prefs.autoCloseTabsDays = it.toInt(); Prefs.lastTidyAt = 0L }, Ic.Tab); Divider()
            Toggle(Ic.ContentCopy, "Close duplicate tabs", "The same page open twice keeps only the newest tab", Prefs.closeDuplicateTabs) { Prefs.closeDuplicateTabs = it }; Divider()
            LaunchedEffect(Unit) { Browser.loadAutoClosed() }
            Row2(Ic.History, "Tidy tabs now", if (Browser.autoClosed.isEmpty()) "Close unused, duplicate and empty tabs" else "${Browser.autoClosed.size} closed tabs can be restored", onClick = {
                val n = Browser.tidyTabs(force = true); act.toast(if (n > 0) "Closed $n tabs" else "Nothing to tidy")
            }); Divider()
            if (Browser.autoClosed.isNotEmpty()) { Row2(Ic.Restore, "Restore auto-closed tabs", "${Browser.autoClosed.size} tabs", onClick = { Browser.restoreAutoClosed(); act.toast("Tabs restored") }); Divider() }
            Toggle(Ic.Tab, "Open links in background", "Long-press → Open in new tab keeps you on the current page", Prefs.openLinksInBackground) { Prefs.openLinksInBackground = it }; Divider()
            Toggle(Ic.DesktopWindows, "Request desktop sites", "Use for every new tab", Prefs.desktopDefault) { Prefs.desktopDefault = it }
        }
        SectionLabel("Content")
        Group {
            Toggle(Ic.Code, "JavaScript", "Most sites need it to work", Prefs.javascript) { Prefs.javascript = it; Browser.applySettings() }; Divider()
            Toggle(Ic.OpenInNew, "Pop-ups and redirects", "Allow sites to open new windows without a tap", Prefs.popups) { Prefs.popups = it; Browser.applySettings() }
        }
    }
}

@Composable
fun PrivacySettings() {
    ScreenHeader("Privacy and security", { Ui.back() })
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
        Spacer(Modifier.height(4.dp))
        Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.surface).padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Shield, null, tint = C.text); Spacer(Modifier.width(12.dp))
                Text("Shield", color = C.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                CairnSwitch(Prefs.shield) { Prefs.shield = it }
            }
            Spacer(Modifier.height(10.dp))
            Text("%,d".format(Prefs.shieldTotal), color = C.text, fontSize = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp)
            Text("trackers and ads blocked on this device", color = C.muted, fontSize = 13.sp)
        }
        SectionLabel("Tracking")
        Group {
            Toggle(Ic.Cookie, "Block third-party cookies", "Stops sites from following you across the web. Can break bank payments and some logins", Prefs.blockThirdPartyCookies) { Prefs.blockThirdPartyCookies = it; Browser.applySettings() }; Divider()
            Toggle(Ic.DoNotDisturbOn, "Send “Do Not Track” and GPC", "Ask sites not to sell or share your data", Prefs.doNotTrack) { Prefs.doNotTrack = it }; Divider()
            Toggle(Ic.Info, "Share anonymous usage stats", "Counts like app opens and Cairn version. Never sites, searches or anything you type", Prefs.usageStats) { Prefs.usageStats = it }; Divider()
            Toggle(Ic.History, "Save browsing history", "Turn off to never record history, even in normal tabs", Prefs.saveHistory) { Prefs.saveHistory = it }; Divider()
            Toggle(Ic.Speed, "Preload pages", "Like Chrome: connects to sites early and loads likely next pages in advance so they open instantly", Prefs.preloadPages) { Prefs.preloadPages = it }; Divider()
            Toggle(Ic.Login, "Stay signed in to sites", "Keep logins (Amazon, Flipkart…) after restarting, so you aren't asked for OTPs again", Prefs.keepSignedIn) { Prefs.keepSignedIn = it }; Divider()
            Row2(Ic.Brain, "Recall memory", if (Prefs.memory) "On · stored only on this phone" else "Off", onClick = { Ui.go("settings/recall") })
        }
        SectionLabel("Security")
        Group {
            Toggle(Ic.GppBad, "Safe Browsing", "Warns you before dangerous sites open. Checked privately, Cairn never sees which sites you visit", Prefs.safeBrowsing) { Prefs.safeBrowsing = it }; Divider()
            Toggle(Ic.Https, "Always use secure connections", "Upgrade links to HTTPS when possible", Prefs.httpsUpgrade) { Prefs.httpsUpgrade = it }; Divider()
            Row2(Ic.Public, "Use secure DNS", when (Prefs.dohMode) { "cloudflare" -> "Cloudflare (1.1.1.1)"; "google" -> "Google (8.8.8.8)"; "custom" -> Prefs.dohUrl.removePrefix("https://").substringBefore('/'); else -> "Off · uses your network's DNS" }, onClick = { Ui.go("settings/dns") }); Divider()
            Row2(Ic.ManageAccounts, "Site settings", "Camera, microphone, location, notifications and pop-ups", onClick = { Ui.go("settings/sites") })
        }
        SectionLabel("Data")
        Group { Row2(Ic.DeleteSweep, "Clear browsing data", "History, cookies, cache and site data", onClick = { Ui.go("settings/clear") }) }
    }
}

private val PERMS = listOf(
    Triple("camera", "Camera", Ic.Videocam), Triple("microphone", "Microphone", Ic.Mic), Triple("location", "Location", Ic.LocationOn),
    Triple("notifications", "Notifications", Ic.Notifications), Triple("popups", "Pop-ups and redirects", Ic.OpenInNew))
private var siteDetailOrigin by mutableStateOf("")

@Composable
fun SiteSettings() {
    val v = BrowserDb.version.intValue
    val list = remember(v) { runCatching { BrowserDb.perms() }.getOrDefault(emptyList()) }
    var adding by remember { mutableStateOf(false) }; var newSite by remember { mutableStateOf("") }
    ScreenHeader("Site settings", { Ui.back() }) { if (list.isNotEmpty()) TextButton(onClick = { BrowserDb.clearPerms() }) { Text("Reset all", color = C.muted) } }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            SectionLabel("Default for all sites")
            Group {
                PERMS.forEachIndexed { i, (k, label, icon) ->
                    if (i > 0) Divider()
                    if (k == "popups") Toggle(icon, label, if (Prefs.popups) "Allowed" else "Blocked (recommended)", Prefs.popups) { Prefs.popups = it; Browser.applySettings() }
                    else Row2(icon, label, if (k == "notifications") "Ask before sending (recommended)" else "Ask first (recommended)")
                }
            }
            SectionLabel("Sites")
            Group { Row2(Ic.Add, "Add a site", "Choose permissions for a site before you visit it", onClick = { newSite = ""; adding = true }) }
            if (list.isEmpty()) Text("When a site asks for a permission, your choice appears here. Tap a site to change it.", color = C.faint, fontSize = 13.sp, modifier = Modifier.padding(20.dp))
            Spacer(Modifier.height(8.dp))
        }
        list.groupBy { it.first }.forEach { (origin, ps) ->
            item(key = origin) {
                Row(Modifier.fillMaxWidth().clickable { siteDetailOrigin = origin; Ui.go("settings/site") }.padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Favicon(origin, size = 20.dp); Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(hostOf(origin), color = C.text, fontSize = 14.5.sp)
                        Text(ps.joinToString(" · ") { p -> if (p.second == "shield") "Shield: ${if (p.third) "On" else "Off"}" else "${PERMS.firstOrNull { it.first == p.second }?.second ?: p.second.replace("+", " & ").replaceFirstChar { c -> c.uppercase() }}: ${if (p.third) "Allowed" else "Blocked"}" }, color = C.faint, fontSize = 12.sp, maxLines = 2)
                    }
                    IconBtn(Ic.Delete, "Reset", tint = C.faint) { BrowserDb.clearPerms(origin) }
                }
            }
        }
    }
    if (adding) AlertDialog(onDismissRequest = { adding = false }, containerColor = C.surface2, title = { Text("Add a site", color = C.text) },
        text = { OutlinedTextField(newSite, { newSite = it.trim() }, singleLine = true, placeholder = { Text("example.com") }, colors = fieldColors(), shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false)) },
        confirmButton = { TextButton(enabled = newSite.contains('.'), onClick = {
            val u = Uri.parse(if (newSite.startsWith("http")) newSite else "https://$newSite")
            siteDetailOrigin = "${u.scheme}://${u.authority}"; adding = false; Ui.go("settings/site")
        }) { Text("Next", color = C.text) } },
        dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel", color = C.muted) } })
}

@Composable
fun SiteDetail() {
    val origin = siteDetailOrigin
    val v = BrowserDb.version.intValue
    ScreenHeader(hostOf(origin), { Ui.back() })
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Favicon(origin, size = 22.dp); Spacer(Modifier.width(12.dp)); Text(origin, color = C.muted, fontSize = 13.sp)
        }
        SectionLabel("Permissions")
        Group {
            PERMS.forEachIndexed { i, (k, label, icon) ->
                if (i > 0) Divider()
                val cur = remember(v) { BrowserDb.perm(origin, k) ?: if (k == "camera" || k == "microphone") BrowserDb.perm(origin, "camera+microphone") else null }
                val value = when (cur) { true -> "allow"; false -> "block"; else -> "ask" }
                Choice(label, listOf("ask" to (if (k == "popups") "Use default (${if (Prefs.popups) "allowed" else "blocked"})" else "Ask"), "allow" to "Allow", "block" to "Block"), value, { pick ->
                    BrowserDb.clearPerm(origin, "camera+microphone")
                    when (pick) { "allow" -> BrowserDb.setPerm(origin, k, true); "block" -> BrowserDb.setPerm(origin, k, false); else -> BrowserDb.clearPerm(origin, k) }
                }, icon)
            }
        }
        SectionLabel("Cairn Shield")
        Group {
            val off = remember(v) { BrowserDb.perm(origin, "shield") == false }
            Toggle(Ic.Shield, "Block ads and trackers", if (off) "Off for this site" else "On (recommended). Turn off if the site doesn't work properly", !off) {
                app.cairn.browser.browser.Browser.setShieldOff(origin, !it)
            }
        }
        Spacer(Modifier.height(16.dp))
        Group { Row2(Ic.Delete, "Reset permissions", "This site will ask again", tint = C.err, onClick = { BrowserDb.clearPerms(origin); Ui.back() }) }
    }
}

@Composable
fun SecureDnsScreen() {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(Prefs.dohMode) }; var custom by remember { mutableStateOf(Prefs.dohUrl) }
    var status by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    fun save(m: String, c: String) {
        busy = true; status = null
        scope.launch {
            val err = if (m == "off") null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.cairn.browser.browser.SecureDns.test(m, c) }
            busy = false
            if (err != null) { status = "Couldn't use this provider: $err"; return@launch }
            Prefs.dohMode = m; Prefs.dohUrl = c; mode = m
            app.cairn.browser.browser.SecureDns.apply()
            status = if (m == "off") "Secure DNS is off" else "Secure DNS is on. New pages use it now."
            Haptics.confirm()
        }
    }
    ScreenHeader("Use secure DNS", { Ui.back() })
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(bottom = 28.dp)) {
        Text("Secure DNS (DNS-over-HTTPS) encrypts the lookups that turn site names into addresses, so your network or internet provider can't see or change them.",
            color = C.muted, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        Group {
            listOf("off" to ("Off" to "Use your network's DNS"), "cloudflare" to ("Cloudflare" to "1.1.1.1 · fast, privacy-first"), "google" to ("Google" to "8.8.8.8 · Google Public DNS"), "custom" to ("Custom" to "Any DNS-over-HTTPS address")).forEachIndexed { i, (k, t) ->
                if (i > 0) Divider()
                Row2(null, t.first, t.second, onClick = { if (k == "custom") mode = "custom" else save(k, custom) },
                    trailing = { RadioButton(selected = mode == k, onClick = { if (k == "custom") mode = "custom" else save(k, custom) }) })
            }
        }
        if (mode == "custom") {
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(custom, { custom = it.trim() }, Modifier.padding(horizontal = 16.dp).fillMaxWidth(), label = { Text("DoH address") }, placeholder = { Text("https://dns.example/dns-query") },
                singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
            Spacer(Modifier.height(10.dp))
            PrimaryButton("Save", Modifier.padding(horizontal = 16.dp).fillMaxWidth(), enabled = custom.startsWith("https://"), busy = busy) { save("custom", custom) }
        }
        status?.let { Text(it, color = if (it.startsWith("Couldn't")) C.err else C.ok, fontSize = 13.sp, modifier = Modifier.padding(20.dp)) }
        if (!app.cairn.browser.browser.SecureDns.supported) Text("Your Android System WebView is too old for in-app secure DNS. Update \"Android System WebView\" from the Play Store.", color = C.warn, fontSize = 12.5.sp, modifier = Modifier.padding(20.dp))
    }
}

@Composable
fun ClearData() {
    val ctx = LocalContext.current
    var range by remember { mutableStateOf("all") }
    var history by remember { mutableStateOf(true) }; var cookies by remember { mutableStateOf(true) }; var cache by remember { mutableStateOf(true) }
    var tabs by remember { mutableStateOf(false) }; var perms by remember { mutableStateOf(false) }; var passwords by remember { mutableStateOf(false) }
    var autofill by remember { mutableStateOf(false) }
    var confirmPw by remember { mutableStateOf(false) }
    ScreenHeader("Clear browsing data", { Ui.back() })
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
        Spacer(Modifier.height(4.dp))
        Group { Choice("Time range", listOf("hour" to "Last hour", "day" to "Last 24 hours", "week" to "Last 7 days", "all" to "All time"), range, { range = it }, Ic.Schedule) }
        Spacer(Modifier.height(12.dp))
        Group {
            Toggle(Ic.History, "Browsing history", null, history) { history = it }; Divider()
            Toggle(Ic.Cookie, "Cookies and site data", "Signs you out of most sites", cookies) { cookies = it }; Divider()
            Toggle(Ic.Image, "Cached images and files", null, cache) { cache = it }; Divider()
            Toggle(Ic.Key, "Saved passwords", "Also removed from your other signed-in devices", passwords) { passwords = it }; Divider()
            Toggle(Ic.CreditCard, "Autofill form data", "Saved cards and addresses", autofill) { autofill = it }; Divider()
            Toggle(Ic.ManageAccounts, "Site permissions", null, perms) { perms = it }; Divider()
            Toggle(Ic.Tab, "Close all tabs", null, tabs) { tabs = it }
        }
        Spacer(Modifier.height(20.dp))
        fun run() {
            val since = when (range) { "hour" -> System.currentTimeMillis() - 3_600_000; "day" -> System.currentTimeMillis() - 86_400_000; "week" -> System.currentTimeMillis() - 7 * 86_400_000L; else -> 0L }
            if (history) BrowserDb.clearHistory(since)
            if (cookies) { CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush(); WebStorage.getInstance().deleteAllData() }
            if (cache) { WebView(ctx).apply { clearCache(true); destroy() }; Browser.tabs.forEach { it.web?.clearCache(true) } }
            if (perms) BrowserDb.clearPerms()
            if (passwords) runCatching { app.cairn.browser.vault.Vault.clearSince(since) }
            if (autofill) runCatching { app.cairn.browser.vault.Vault.clearAutofillSince(since) }
            if (passwords || autofill) app.cairn.browser.vault.Sync.soon()
            if (tabs) { Browser.closeAll(false); Browser.closeAll(true) }
            act.toast("Browsing data cleared"); Ui.back()
        }
        PrimaryButton("Clear data", Modifier.padding(horizontal = 16.dp).fillMaxWidth(), enabled = history || cookies || cache || tabs || perms || passwords || autofill) {
            if (passwords || autofill) confirmPw = true else run()
        }
        if (confirmPw) AlertDialog(onDismissRequest = { confirmPw = false }, containerColor = C.surface2,
            title = { Text("Delete saved data?", color = C.text) },
            text = { Text("${listOfNotNull("Passwords".takeIf { passwords }, "cards and addresses".takeIf { autofill }).joinToString(" and ")} saved or changed ${when (range) { "hour" -> "in the last hour"; "day" -> "in the last 24 hours"; "week" -> "in the last 7 days"; else -> "at any time" }} are deleted from this phone and every device synced with your Cairn Account. This can't be undone.", color = C.muted) },
            confirmButton = { TextButton(onClick = { confirmPw = false; run() }) { Text("Delete", color = C.err) } },
            dismissButton = { TextButton(onClick = { confirmPw = false }) { Text("Cancel", color = C.muted) } })
        Text("Clearing cookies affects all time ranges because Android WebView can't remove cookies by date.", color = C.faint, fontSize = 12.sp, modifier = Modifier.padding(20.dp))
    }
}

// ---------------------------------------------------------------- AI settings
@Composable
fun AiSettings() {
    val scope = rememberCoroutineScope()
    ScreenHeader("AI and assistant", { Ui.back() })
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
        SectionLabel("Cairn AI")
        Group {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(C.agentSoft), contentAlignment = Alignment.Center) { Icon(Ic.AutoAwesome, null, Modifier.size(20.dp), tint = C.agent) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Built in · ready to use", color = C.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(if (Prefs.isSignedIn) "Included with your Cairn Account on every device. Nothing to set up." else "Works without any setup. Sign in to your Cairn Account for a higher daily limit.", color = C.muted, fontSize = 12.5.sp, lineHeight = 17.sp)
                }
            }
            if (!Prefs.isSignedIn) { Divider(); Row2(Ic.Login, "Sign in to Cairn", null, onClick = { Ui.go("settings/account") }) }
        }
        SectionLabel("Assistant")
        Group {
            Choice("Reply language", listOf("auto" to "Same as my message", "en" to "English", "hi" to "Hindi", "hinglish" to "Hinglish", "es" to "Spanish", "fr" to "French", "de" to "German", "pt" to "Portuguese", "ar" to "Arabic", "ja" to "Japanese", "bn" to "Bengali", "ta" to "Tamil", "te" to "Telugu", "mr" to "Marathi"),
                Prefs.replyLanguage, { Prefs.replyLanguage = it }, Ic.Translate); Divider()
            Choice("Shopping region", listOf("IN" to "India", "US" to "United States", "GB" to "United Kingdom"), Prefs.shoppingCountry, { Prefs.shoppingCountry = it }, Ic.ShoppingBag); Divider()
            Choice("Max steps per task", listOf("20" to "20", "45" to "45", "60" to "60", "80" to "80"), Prefs.agentMaxSteps.toString(), { Prefs.agentMaxSteps = it.toInt() }, Ic.Route); Divider()
            Toggle(Ic.PanTool, "Ask before every click", "Slower, but you confirm each action", Prefs.agentConfirmEach) { Prefs.agentConfirmEach = it }; Divider()
            Toggle(Ic.Pip, "Live preview of background work", "A small floating window shows the pages Cairn is working on", Prefs.agentLivePreview) { Prefs.agentLivePreview = it }
        }
        SectionLabel("Memory")
        var memOn by remember { mutableStateOf(Prefs.chatMemory) }
        val facts = remember { mutableStateListOf<String>().apply { addAll(app.cairn.browser.agent.Memory.facts()) } }
        Group {
            Toggle(Ic.Brain, "Remember things I tell you", "Cairn remembers facts you share in chats, like your city, studies or diet, to make replies more personal. Stored only on this phone, never in private tabs.", memOn) { memOn = it; Prefs.chatMemory = it }
            facts.toList().forEach { f ->
                Divider()
                Row2(null, f, null, trailing = { IconBtn(Ic.Close, "Forget", tint = C.faint, size = 36.dp) { app.cairn.browser.agent.Memory.remove(f); facts.remove(f) } })
            }
            if (facts.isNotEmpty()) { Divider(); Row2(Ic.DeleteSweep, "Clear all memory", null, tint = C.err, onClick = { app.cairn.browser.agent.Memory.clear(); facts.clear() }) }
        }
        SectionLabel("Agent payments (UPI)")
        var auto by remember { mutableStateOf(Prefs.autopay) }
        var upi by remember { mutableStateOf(Prefs.upiId) }
        var lim by remember { mutableStateOf(Prefs.payLimit.toString()) }
        var daily by remember { mutableStateOf(Prefs.payDailyLimit.toString()) }
        val spent = if (Prefs.paySpentDay == java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())) Prefs.paySpent else 0
        Group {
            Toggle(Ic.Payments, "Let the agent pay up to my limit", if (auto) "On · up to ₹${Prefs.payLimit} per payment, ₹${Prefs.payDailyLimit} a day (₹$spent used today)" else "Off · every payment asks for your fingerprint", auto) { on ->
                scope.launch {
                    // Turning autopay on is itself protected by the device lock.
                    if (!on || Browser.activity.authenticate("Allow Cairn to pay for you", "Payments up to ₹${Prefs.payLimit} will be approved without asking")) { Prefs.autopay = on; auto = on }
                }
            }
            Divider()
            OutlinedTextField(upi, { upi = it.trim(); Prefs.upiId = upi }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(), label = { Text("Your UPI ID") }, placeholder = { Text("name@okaxis") },
                singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp), isError = upi.isNotBlank() && !Regex("^[\\w.\\-]{2,}@[a-zA-Z]{2,}$").matches(upi))
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(lim, { v -> lim = v.filter { it.isDigit() }.take(6); lim.toIntOrNull()?.let { Prefs.payLimit = it } }, Modifier.weight(1f), label = { Text("Per payment ₹") },
                    singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(daily, { v -> daily = v.filter { it.isDigit() }.take(6); daily.toIntOrNull()?.let { Prefs.payDailyLimit = it } }, Modifier.weight(1f), label = { Text("Per day ₹") },
                    singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            Text("Within these limits the agent approves the payment itself, chooses UPI, enters your UPI ID and taps Pay. Your bank then sends a request to your UPI app — you finish it with your UPI PIN (NPCI rules: no app can enter the PIN for you). Above the limit, Cairn always asks first.",
                color = C.faint, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 14.dp))
        }
        SectionLabel("AI connection")
        AiConnectionTest()
        SectionLabel("Your AI keys: Groq, NVIDIA NIM, Gemini")
        Group {
            Text("Paste your free keys below. Cairn uses them in the order you pick; if one is down, rate limited or cuts off mid-answer, the next one takes over instantly and finishes the same answer. Keys stay encrypted on this phone and are never sent to Cairn Cloud.",
                color = C.faint, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp))
            KeyField("Groq API key", "gsk_… · console.groq.com/keys", Prefs.groqKey.ifEmpty { if (Prefs.aiKeyProvider == "groq") Prefs.aiKey else "" }) { Prefs.groqKey = it; if (Prefs.aiKeyProvider == "groq") Prefs.aiKey = "" }
            KeyField("NVIDIA NIM API key", "nvapi-… · build.nvidia.com", Prefs.nvidiaKey) { Prefs.nvidiaKey = it }
            KeyField("Gemini API key", "AIza… · aistudio.google.com/apikey", Prefs.geminiKey.ifEmpty { if (Prefs.aiKeyProvider == "gemini") Prefs.aiKey else "" }) { Prefs.geminiKey = it; if (Prefs.aiKeyProvider == "gemini") Prefs.aiKey = "" }
            KeyField("OpenRouter key (optional)", "openrouter.ai/keys", Prefs.openrouterKey.ifEmpty { if (Prefs.aiKeyProvider == "openrouter") Prefs.aiKey else "" }) { Prefs.openrouterKey = it; if (Prefs.aiKeyProvider == "openrouter") Prefs.aiKey = "" }
            Spacer(Modifier.height(6.dp)); Divider()
            var ownFirst by remember { mutableStateOf(Prefs.ownKeysFirst) }
            Toggle(Ic.Speed, "Use my keys first", if (ownFirst) "Your keys answer first, Cairn Cloud is the backup" else "Cairn Cloud answers first, your keys are the backup", ownFirst) { ownFirst = it; Prefs.ownKeysFirst = it }
            Divider()
            Choice("Fallback order", listOf(
                "groq,nvidia,gemini,openrouter" to "Groq → NVIDIA NIM → Gemini",
                "nvidia,groq,gemini,openrouter" to "NVIDIA NIM → Groq → Gemini",
                "gemini,groq,nvidia,openrouter" to "Gemini → Groq → NVIDIA NIM",
                "groq,gemini,nvidia,openrouter" to "Groq → Gemini → NVIDIA NIM"), Prefs.providerOrder, { Prefs.providerOrder = it }, Ic.Brain)
            Divider()
            var nimModel by remember { mutableStateOf(Prefs.nvidiaModel) }
            OutlinedTextField(nimModel, { nimModel = it.trim(); Prefs.nvidiaModel = nimModel }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(), label = { Text("NVIDIA NIM model (optional)") },
                placeholder = { Text("e.g. meta/llama-3.3-70b-instruct") }, singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp))
            Text("Tap Test AI connection above to check every key.", color = C.faint, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 12.dp))
        }
        SectionLabel("Read aloud")
        Group {
            Choice("Speed", listOf(75, 100, 125, 150, 175, 200).map { it.toString() to "${it / 100f}×" }, Prefs.ttsRate.toString(), { ReadAloud.setRate(it.toInt()) }, Ic.Speed); Divider()
            val voices = remember { ReadAloud.voices() }
            Choice("Voice", listOf("" to "Automatic (matches the page language)") + voices.map { it to it }, Prefs.ttsVoice, { Prefs.ttsVoice = it }, Ic.RecordVoiceOver)
        }
        Text("Payments always need your approval (fingerprint, face or PIN) unless you turned on agent payments above — and then only within your limits. The assistant can't change these settings.", color = C.faint, fontSize = 12.5.sp, lineHeight = 18.sp, modifier = Modifier.padding(20.dp))
    }
}

@Composable
private fun KeyField(label: String, hint: String, initial: String, onSave: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    OutlinedTextField(v, { v = it.trim(); onSave(v) }, Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth(), label = { Text(label) }, placeholder = { Text(hint) },
        singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp), visualTransformation = PasswordVisualTransformation(),
        trailingIcon = { if (v.isNotEmpty()) Icon(Ic.CheckCircle, "Saved", Modifier.size(18.dp), tint = C.agent) })
}

// ---------------------------------------------------------------- Account
@Composable
fun AccountScreen(embedded: Boolean = false, startMode: String? = null, prefillName: String = "", prefillEmail: String = "", onDone: (() -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var mode by remember(startMode) { mutableStateOf(startMode ?: if (LocalAccount.exists) "signup" else "signin") } // signup | signin | forgot
    var name by remember { mutableStateOf(prefillName.ifBlank { runCatching { org.json.JSONObject(Prefs.localAccountS).optString("name") }.getOrDefault("") }) }
    var email by remember { mutableStateOf(prefillEmail.ifBlank { if (LocalAccount.exists) LocalAccount.email else "" }) }; var pw by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf<Api.Captcha?>(null) }; var captchaAnswer by remember { mutableStateOf("") }
    var showPw by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }; var error by remember { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) } // signout | delete | rename | password
    val local = Prefs.hasAccount && !Prefs.isSignedIn

    if (embedded && Prefs.isSignedIn) { LaunchedEffect(Unit) { onDone?.invoke() }; return }
    if (!embedded) ScreenHeader(if (Prefs.hasAccount) "Account" else "", { Ui.back() })
    if (Prefs.hasAccount && !embedded) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(12.dp))
            Box(Modifier.size(76.dp).clip(CircleShape).background(C.accent), contentAlignment = Alignment.Center) { Text(Prefs.userName.take(1).uppercase().ifEmpty { "C" }, color = C.accentInk, fontSize = 31.sp, fontWeight = FontWeight.SemiBold) }
            Spacer(Modifier.height(14.dp))
            Text(Prefs.userName, color = C.text, fontSize = 21.sp, fontFamily = InterDisplay, fontWeight = FontWeight.SemiBold)
            Text(Prefs.userEmail, color = C.muted, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.clip(CircleShape).background(C.agentSoft).padding(horizontal = 11.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (local) Ic.PhoneAndroid else Ic.Devices, null, Modifier.size(13.dp), tint = C.agent); Spacer(Modifier.width(6.dp))
                Text(if (local) "Stored securely on this phone" else "Synced with Cairn Cloud", color = C.agent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(24.dp))
            Group {
                if (local) { Row2(Ic.Edit, "Name", Prefs.userName, onClick = { name = Prefs.userName; dialog = "rename" }); Divider() }
                Row2(Ic.Truck, "Delivery profile", "Used by Checkout Magic to fill forms", onClick = { Ui.go("settings/profile") }); Divider()
                Row2(Ic.Key, "Passwords and passkeys", "Saved sign-ins for websites", onClick = { Ui.go("settings/passwords") }); Divider()
                Row2(Ic.Devices, "Phone and computer", "Approvals and files", onClick = { Ui.go("settings/pair") }); Divider()
                if (local) Row2(Ic.Password, "Change password", null, onClick = { pw = ""; name = ""; dialog = "password" })
                else { Row2(Ic.Key, "Create a passkey", "Sign in next time with your fingerprint or screen lock, no password", onClick = { PasskeyLogin.openSetup() }); Divider()
                    Row2(Ic.Password, "Security and connected apps", "Password, passkeys, devices, Continue with Cairn", onClick = { PasskeyLogin.openSetup("security") }) }
            }
            if (local) {
                Spacer(Modifier.height(12.dp))
                Group { Row2(Ic.Devices, "Use this account on every device", "Move to a Cairn Account: sign in on any phone or computer and sync everything", onClick = {
                    name = Prefs.userName; email = LocalAccount.email; pw = ""; mode = "signup"; LocalAccount.signOut() }) }
            }
            if (!local) {
                Spacer(Modifier.height(12.dp))
                val S = app.cairn.browser.vault.Sync
                var on by remember { mutableStateOf(Prefs.syncOn) }
                var ppMode by remember { mutableStateOf<String?>(null) }
                val unlocked = app.cairn.browser.vault.Vault.ready.value
                Group {
                    Toggle(Ic.Devices, "Sync", when {
                        !unlocked -> "Sign out and back in with your password to unlock encrypted sync"
                        S.status.value.isNotEmpty() -> S.status.value
                        Prefs.syncLast > 0 -> "End-to-end encrypted · synced " + android.text.format.DateUtils.getRelativeTimeSpanString(Prefs.syncLast)
                        else -> "Bookmarks, history, tabs, passwords, passkeys and settings"
                    }, on) { on = it; Prefs.syncOn = it; if (it) S.soon(0) }
                    if (on && unlocked) { Divider(); Row2(Ic.Refresh, if (S.busy.value) "Syncing…" else "Sync now", null, onClick = { scope.launch(kotlinx.coroutines.Dispatchers.IO) { S.syncNow() } }) }
                    if (S.needPassphrase.value) { Divider(); Row2(Ic.Lock, "Enter sync passphrase", "Your synced data is protected with a custom passphrase", onClick = { ppMode = "unlock" }) }
                    else if (unlocked) { Divider(); Row2(Ic.Lock, "Sync passphrase", if (Prefs.syncPassphrase) "On · only you can decrypt your synced data" else "Off · optional extra protection the server can never see",
                        onClick = { ppMode = if (Prefs.syncPassphrase) "manage" else "set" }) }
                }
                ppMode?.let { m -> PassphraseDialog(m) { ppMode = null } }
            }
            Spacer(Modifier.height(12.dp))
            Group {
                Row2(Ic.Logout, "Sign out", "Browser data on this phone stays", tint = C.err, onClick = { dialog = "signout" })
                if (local) { Divider(); Row2(Ic.Delete, "Delete account", "Removes your Cairn account from this phone", tint = C.err, onClick = { dialog = "delete" }) }
            }
        }
        when (dialog) {
            "signout" -> AlertDialog(onDismissRequest = { dialog = null }, containerColor = C.surface2,
                title = { Text("Sign out of Cairn?", color = C.text) }, text = { Text(if (local) "You can sign back in any time with your email and password." else "Payment approvals and files from your computer will stop until you sign in again.", color = C.muted) },
                confirmButton = { TextButton(onClick = { dialog = null; if (local) { LocalAccount.signOut(); mode = "signin"; email = LocalAccount.email; pw = "" } else scope.launch { SyncService.stop(ctx); Api.unpair(); AppState.paired.value = false; AppState.approvals.value = emptyList() } }) { Text("Sign out", color = C.err) } },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel", color = C.muted) } })
            "delete" -> AlertDialog(onDismissRequest = { dialog = null }, containerColor = C.surface2,
                title = { Text("Delete your account?", color = C.text) }, text = { Text("Your Cairn account is removed from this phone. History, bookmarks, passwords and settings stay.", color = C.muted) },
                confirmButton = { TextButton(onClick = { dialog = null; LocalAccount.delete(); mode = "signup"; email = ""; pw = ""; Haptics.confirm() }) { Text("Delete", color = C.err) } },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel", color = C.muted) } })
            "rename" -> AlertDialog(onDismissRequest = { dialog = null }, containerColor = C.surface2, title = { Text("Your name", color = C.text) },
                text = { OutlinedTextField(name, { name = it }, singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp)) },
                confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { LocalAccount.rename(name); dialog = null; Haptics.confirm() }) { Text("Save", color = C.text) } },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel", color = C.muted) } })
            "password" -> AlertDialog(onDismissRequest = { dialog = null }, containerColor = C.surface2, title = { Text("Change password", color = C.text) },
                text = { Column {
                    OutlinedTextField(pw, { pw = it }, label = { Text("Current password") }, singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp), visualTransformation = PasswordVisualTransformation())
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(name, { name = it }, label = { Text("New password") }, singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp), visualTransformation = PasswordVisualTransformation(),
                        supportingText = { Text(LocalAccount.passwordProblem(name)?.takeIf { name.isNotEmpty() } ?: "At least 8 characters", color = C.faint) })
                    error?.let { Text(it, color = C.err, fontSize = 13.sp) }
                } },
                confirmButton = { TextButton(enabled = !busy && LocalAccount.passwordProblem(name) == null, onClick = {
                    busy = true; scope.launch { val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { LocalAccount.changePassword(pw, name) }; busy = false
                        if (ok) { dialog = null; error = null; pw = ""; name = ""; act.toast("Password changed") } else error = "Current password is incorrect" }
                }) { Text("Change", color = C.text) } },
                dismissButton = { TextButton(onClick = { dialog = null; error = null }) { Text("Cancel", color = C.muted) } })
        }
        return
    }
    fun cloudProblem(p: String): String? = when {
        p.length < 10 -> "Use at least 10 characters"
        !p.any { it.isLetter() } || !p.any { it.isDigit() } -> "Use letters and numbers (any language works)"
        p.lowercase() in setOf("password12", "1234567890", "qwertyuiop", "cairn12345") -> "That password is too common"
        else -> null
    }
    val problem = if (mode == "signup" && pw.isNotEmpty()) cloudProblem(pw) else null
    fun loadCaptcha() { scope.launch { captcha = runCatching { Api.captcha() }.getOrNull(); captchaAnswer = captcha?.devAnswer ?: "" } }
    LaunchedEffect(mode) { if (mode == "signup" && captcha == null) loadCaptcha() }
    fun netError(e: Exception) = when (e) {
        is ApiException -> e.message ?: "Something went wrong"
        is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketTimeoutException -> "Can't reach Cairn right now. Check your internet and try again."
        else -> e.message ?: "Something went wrong"
    }
    fun submit() {
        error = null
        if (!LocalAccount.validEmail(email)) { error = "Enter a valid email address"; return }
        if (mode == "forgot") {
            busy = true
            scope.launch { try { Api.forgot(email); act.toast("If that email has a Cairn Account, a reset link is on its way"); mode = "signin" } catch (e: Exception) { error = netError(e) } finally { busy = false } }
            return
        }
        if (mode == "signup") {
            if (name.isBlank()) { error = "Enter your name"; return }
            cloudProblem(pw)?.let { error = it; return }
            if (captcha != null && captchaAnswer.isBlank()) { error = "Type the characters in the picture"; return }
        }
        busy = true
        scope.launch {
            try {
                kotlinx.coroutines.withTimeout(20000) { Api.signIn(email, pw, captcha?.token, captchaAnswer.takeIf { captcha != null }, name, create = mode == "signup") }
                if (LocalAccount.exists && LocalAccount.email.equals(email.trim(), true)) LocalAccount.delete()  // moved to the Cairn Account
                AppState.paired.value = true; SyncService.start(ctx); Prefs.syncOn = true; app.cairn.browser.vault.Sync.soon(0)
                Haptics.confirm(); act.toast(if (mode == "signup") "Welcome to Cairn, ${name.trim().substringBefore(' ')}" else "Signed in. Your stuff is syncing."); if (onDone != null) onDone() else Ui.back()
                // New account: create a passkey right away so the next sign-in needs no password.
                if (mode == "signup") PasskeyLogin.openSetup()
            } catch (e: ApiException) {
                Haptics.reject()
                when {
                    e.status == 428 -> { error = "Type the characters in the picture to continue"; loadCaptcha() }
                    mode == "signup" -> { error = e.message; loadCaptcha() }
                    e.status == 401 -> error = "Email or password is incorrect"
                    else -> error = e.message
                }
            } catch (e: Exception) { error = netError(e) }
            finally { busy = false }
        }
    }
    Column(Modifier.fillMaxWidth().then(if (embedded) Modifier else Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 24.dp))) {
        if (!embedded) { Logo(40.dp); Spacer(Modifier.height(20.dp)) }
        Text(when (mode) { "signup" -> "Create your Cairn Account"; "forgot" -> "Reset your password"; else -> "Sign in to Cairn" }, color = C.text, fontSize = 27.sp, fontFamily = InterDisplay, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, lineHeight = 33.sp)
        Spacer(Modifier.height(6.dp))
        Text(when (mode) {
            "forgot" -> "We'll email you a link to choose a new password."
            "signup" -> if (LocalAccount.exists) "Turn the account on this phone into a Cairn Account. Then sign in on any phone or computer, anywhere, and your bookmarks, history, passwords and passkeys follow you." else "One account for every phone and computer. Bookmarks, history, passwords and passkeys sync end-to-end encrypted."
            else -> "Use your Cairn Account on any device. Everything syncs, end-to-end encrypted."
        }, color = C.muted, fontSize = 14.sp, lineHeight = 20.sp)
        Spacer(Modifier.height(24.dp))
        if (mode == "signup") { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Full name") }, singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next)); Spacer(Modifier.height(12.dp)) }
        OutlinedTextField(email, { email = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Email") }, singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false, imeAction = if (mode == "forgot") ImeAction.Done else ImeAction.Next), keyboardActions = KeyboardActions(onDone = { submit() }))
        if (mode != "forgot") {
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(pw, { pw = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp),
                visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { IconBtn(if (showPw) Ic.VisibilityOff else Ic.Visibility, if (showPw) "Hide password" else "Show password", tint = C.faint) { showPw = !showPw } },
                supportingText = if (mode == "signup") ({ Text(problem ?: if (pw.isEmpty()) "At least 10 characters with letters and numbers" else "Strong enough", color = if (problem == null && pw.isNotEmpty()) C.ok else C.faint) }) else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { submit() }))
        }
        if (mode == "signup" && pw.isNotEmpty()) {
            val score = listOf(pw.length >= 10, pw.length >= 14, pw.any(Char::isDigit) && pw.any(Char::isLetter), pw.any { !it.isLetterOrDigit() }, pw.any(Char::isUpperCase) && pw.any(Char::isLowerCase)).count { it }
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(4) { i -> Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(if (i < score.coerceAtMost(4)) (if (score >= 3) C.ok else C.warn) else C.line)) }
            }
        }
        captcha?.takeIf { mode != "forgot" }?.let { c ->
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CaptchaImage(c.svg, Modifier.weight(1f).height(64.dp).clip(RoundedCornerShape(12.dp)))
                Spacer(Modifier.width(8.dp)); IconBtn(Ic.Refresh, "New picture", tint = C.muted) { loadCaptcha() }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(captchaAnswer, { captchaAnswer = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Characters in the picture") }, singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { submit() }))
        }
        error?.let { Spacer(Modifier.height(10.dp)); Text(it, color = C.err, fontSize = 13.5.sp, lineHeight = 19.sp) }
        Spacer(Modifier.height(20.dp))
        PrimaryButton(when (mode) { "signup" -> "Create account"; "forgot" -> "Send reset link"; else -> "Sign in" }, Modifier.fillMaxWidth(), busy = busy,
            enabled = email.isNotBlank() && (mode == "forgot" || pw.isNotEmpty()) && (mode != "signup" || name.isNotBlank())) { submit() }
        if (mode == "signin") {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, C.line, RoundedCornerShape(14.dp)).clickable { openUrl(PasskeyLogin.signInUrl()) }.padding(vertical = 13.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Key, null, Modifier.size(18.dp), tint = C.text); Spacer(Modifier.width(8.dp))
                Text("Sign in with a passkey", color = C.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (mode == "signin") {
                Text("Forgot password?", color = C.muted, fontSize = 14.sp, modifier = Modifier.clickable { mode = "forgot"; error = null }.padding(vertical = 8.dp))
                Text("Create account", color = C.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clickable { mode = "signup"; error = null }.padding(vertical = 8.dp))
            } else Text(if (mode == "forgot") "Back to sign in" else "I already have an account", color = C.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clickable { mode = "signin"; error = null }.padding(vertical = 8.dp))
        }
        if (!embedded) {
        Spacer(Modifier.height(28.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            HorizontalDivider(Modifier.weight(1f), color = C.line); Text("  or  ", color = C.faint, fontSize = 12.sp); HorizontalDivider(Modifier.weight(1f), color = C.line)
        }
        Spacer(Modifier.height(16.dp))
        SecondaryButton("Pair with your computer", Modifier.fillMaxWidth(), Ic.QrCodeScanner) { Ui.go("settings/pair") }
        }
        Spacer(Modifier.height(20.dp))
        Text("By continuing you agree to the Terms of Service and Privacy Policy.", color = C.faint, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().clickable { openUrl("${BuildConfig.SITE}/terms.html") })
        Spacer(Modifier.height(28.dp))
    }
}

/**
 * The server's captcha, drawn natively as an image: the SVG's <path> shapes are parsed and painted on a Canvas,
 * scaled to fit and centred — so it can never be clipped or scrolled the way a WebView-rendered SVG could.
 */
@Composable
fun CaptchaImage(svg: String, modifier: Modifier = Modifier) {
    val parsed = remember(svg) { runCatching { parseCaptchaSvg(svg) }.getOrNull() }
    if (parsed == null || parsed.shapes.isEmpty()) {
        Box(modifier.background(Color(0xFFF4EFE6)), contentAlignment = Alignment.Center) { Text("Tap ↻ for a new picture", color = Color(0xFF6B6459), fontSize = 13.sp) }
        return
    }
    androidx.compose.foundation.Canvas(modifier.background(parsed.bg).padding(horizontal = 6.dp, vertical = 4.dp)) {
        val sc = minOf(size.width / parsed.w, size.height / parsed.h)
        val dx = (size.width - parsed.w * sc) / 2f; val dy = (size.height - parsed.h * sc) / 2f
        val m = android.graphics.Matrix().apply { setScale(sc, sc); postTranslate(dx, dy) }
        drawIntoCanvas { cv ->
            parsed.shapes.forEach { sh ->
                val path = android.graphics.Path(sh.path).apply { transform(m) }
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = sh.color
                    if (sh.stroke) { style = android.graphics.Paint.Style.STROKE; strokeWidth = (sc * 1.1f).coerceAtLeast(1f) } else style = android.graphics.Paint.Style.FILL
                }
                cv.nativeCanvas.drawPath(path, paint)
            }
        }
    }
}

private class CaptchaShape(val path: android.graphics.Path, val color: Int, val stroke: Boolean)
private class CaptchaSvg(val w: Float, val h: Float, val bg: Color, val shapes: List<CaptchaShape>)

private fun parseCaptchaSvg(svg: String): CaptchaSvg {
    fun attr(tag: String, name: String) = Regex("""\b$name\s*=\s*"([^"]*)"""").find(tag)?.groupValues?.get(1)
    fun color(v: String?): Int? = v?.takeIf { it.startsWith("#") }?.let { c ->
        val hex = if (c.length == 4) "#" + c.drop(1).map { "$it$it" }.joinToString("") else c
        runCatching { android.graphics.Color.parseColor(hex) }.getOrNull() }
    val root = Regex("""<svg[^>]*>""").find(svg)?.value ?: error("no svg")
    val vb = attr(root, "viewBox")?.split(Regex("[,\\s]+"))?.mapNotNull { it.toFloatOrNull() }
    val w = vb?.getOrNull(2) ?: attr(root, "width")?.toFloatOrNull() ?: 150f
    val h = vb?.getOrNull(3) ?: attr(root, "height")?.toFloatOrNull() ?: 50f
    val bg = Regex("""<rect[^>]*>""").find(svg)?.value?.let { color(attr(it, "fill")) } ?: 0xFFF4EFE6.toInt()
    val shapes = Regex("""<path[^>]*>""").findAll(svg).mapNotNull { m ->
        val tag = m.value; val d = attr(tag, "d") ?: return@mapNotNull null
        val p = runCatching { androidx.core.graphics.PathParser.createPathFromPathData(d) }.getOrNull() ?: return@mapNotNull null
        val fill = attr(tag, "fill"); val stroke = attr(tag, "stroke")
        if (fill == "none" || fill == null && stroke != null) CaptchaShape(p, color(stroke) ?: 0xFF555555.toInt(), true)
        else CaptchaShape(p, color(fill) ?: 0xFF333333.toInt(), false)
    }.toList()
    return CaptchaSvg(w, h, Color(bg), shapes)
}

// ---------------------------------------------------------------- Pairing
@Composable
fun PairScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val paired by AppState.paired.collectAsStateWithLifecycle()
    val conn by AppState.conn.collectAsStateWithLifecycle()
    val approvals by AppState.approvals.collectAsStateWithLifecycle()
    var code by remember { mutableStateOf("") }
    var server by remember { mutableStateOf(Prefs.server) }
    var showServer by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // A pairing request that needs the user's OK first (any link from outside the app, or a QR for another server).
    var confirm by remember { mutableStateOf<Triple<String, String, String?>?>(null) }
    fun pair(c: String, s: String, secret: String? = null) {
        if (busy) return
        val base = Api.normalizeServer(s)
        if (base == null) { error = "That server address isn't valid. Cairn only connects to https:// servers."; return }
        busy = true; error = null
        scope.launch {
            try { Api.completePairing(base, c, secret); AppState.paired.value = true; SyncService.start(ctx) }
            catch (e: Exception) { error = when { e is ApiException -> e.message; e is java.net.UnknownHostException || e is java.net.ConnectException -> "Can't reach the server. Check your internet or the server address."; else -> e.message ?: "Pairing failed" } }
            finally { busy = false }
        }
    }
    /**
     * [external] = the link came from outside this screen (a web page, another app or a notification). Those never pair
     * on their own: a malicious page could otherwise pair this phone to someone else's account or server. The user
     * always sees which server it is and confirms. In-app QR scans for the usual server pair straight away.
     */
    fun handle(u: Uri, external: Boolean) {
        if (u.scheme != "cairn" || u.host != "pair") return
        val c = u.getQueryParameter("code")?.takeIf { it.matches(Regex("\\d{6}")) } ?: run { error = "This pairing code isn't valid."; return }
        val secret = u.getQueryParameter("s")?.takeIf { it.length in 20..100 }
        val target = u.getQueryParameter("server")?.let { Api.normalizeServer(it) ?: run { error = "This pairing link points to an invalid server address."; return } } ?: (Api.normalizeServer(server) ?: Prefs.server)
        code = c
        if (external || Api.hostOfServer(target) != Api.hostOfServer(Prefs.server)) { confirm = Triple(c, target, secret); return }
        server = target; pair(c, target, secret)
    }
    LaunchedEffect(Ui.pairLink) { Ui.pairLink?.let { handle(it, external = true); Ui.pairLink = null } }
    confirm?.let { (c, target, secret) ->
        val host = Api.hostOfServer(target)
        val usual = host == Api.hostOfServer(BuildConfig.DEFAULT_SERVER)
        AlertDialog(onDismissRequest = { confirm = null }, containerColor = C.surface2,
            title = { Text("Pair this phone?", color = C.text) },
            text = { Text((if (usual) "This connects your phone to the Cairn account that showed code $c on $host." else "This connects your phone to a different server: $host. Only continue if you set up this server yourself.") +
                "\n\nOnly continue if you just started pairing on your own computer. Never pair from a link someone sent you.", color = C.muted, fontSize = 14.sp, lineHeight = 20.sp) },
            confirmButton = { TextButton(onClick = { confirm = null; server = target; pair(c, target, secret) }) { Text("Pair", color = C.agent) } },
            dismissButton = { TextButton(onClick = { confirm = null; code = "" }) { Text("Cancel", color = C.muted) } })
    }
    val scan = rememberLauncherForActivityResult(ScanContract()) { r -> r.contents?.let { runCatching { handle(Uri.parse(it), external = false) } } }

    ScreenHeader("Phone and computer", { Ui.back() })
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(bottom = 28.dp)) {
        if (paired) {
            Spacer(Modifier.height(4.dp))
            Group {
                val (col, t, s) = when (conn) {
                    Conn.ONLINE -> Triple(C.ok, "Connected", "Approvals from your computer appear here instantly")
                    Conn.CONNECTING -> Triple(C.warn, "Connecting…", "Reaching Cairn Cloud")
                    Conn.SIGNED_OUT -> Triple(C.err, "Signed out", "Sign in again to reconnect")
                    else -> Triple(C.faint, "Offline", "Retrying automatically")
                }
                Row2(Ic.Devices, t, s, trailing = { Box(Modifier.size(9.dp).clip(CircleShape).background(col)) })
            }
            if (approvals.isNotEmpty()) {
                SectionLabel("Waiting for you")
                Group {
                    approvals.forEachIndexed { i, a ->
                        if (i > 0) Divider()
                        Row2(if (a.kind == "payment") Ic.Payments else Ic.VerifiedUser, a.title, listOf(a.amount, a.merchant).filter { it.isNotEmpty() }.joinToString(" · "),
                            onClick = { ctx.startActivity(ApproveActivity.intent(ctx, a.id)) }, trailing = { Text("Review", color = C.agent, fontSize = 13.5.sp, fontWeight = FontWeight.Medium) })
                    }
                }
            }
            SectionLabel("Files")
            Group {
                Toggle(Ic.Download, "Save incoming files automatically", "To Download/Cairn on this phone", Prefs.autoSave) { Prefs.autoSave = it }; Divider()
                Row2(Ic.FolderOpen, "Files from your computer", null, onClick = { Ui.go("settings/files") })
            }
            Text("Payments are only approved after your fingerprint, face or screen lock. Cairn never sees your UPI PIN or card details.", color = C.faint, fontSize = 12.5.sp, lineHeight = 18.sp, modifier = Modifier.padding(20.dp))
            return@Column
        }
        Column(Modifier.padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(8.dp))
            Text("Approve payments from your phone", color = C.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp)
            Spacer(Modifier.height(8.dp))
            Text("When Cairn on your computer reaches a payment page, your phone asks for your fingerprint before anything is paid. Files you send from your computer land here too.", color = C.muted, fontSize = 14.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(20.dp))
            listOf("Open Cairn on your computer", "Go to Settings → Phone", "Scan the QR code or type the 6-digit code").forEachIndexed { i, s ->
                Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(24.dp).clip(CircleShape).background(C.surface2), contentAlignment = Alignment.Center) { Text("${i + 1}", color = C.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                    Spacer(Modifier.width(12.dp)); Text(s, color = C.text, fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(20.dp))
            PrimaryButton("Scan QR code", Modifier.fillMaxWidth(), enabled = !busy, icon = Ic.QrCodeScanner) {
                scan.launch(ScanOptions().setPrompt("Scan the code shown in Cairn → Settings → Phone").setBeepEnabled(false).setOrientationLocked(false).setDesiredBarcodeFormats(ScanOptions.QR_CODE))
            }
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) { HorizontalDivider(Modifier.weight(1f), color = C.line); Text("  or enter the code  ", color = C.faint, fontSize = 12.sp); HorizontalDivider(Modifier.weight(1f), color = C.line) }
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(code, { v -> code = v.filter(Char::isDigit).take(6); if (code.length == 6) pair(code, server) }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                placeholder = { Text("000000", fontFamily = FontFamily.Monospace, letterSpacing = 8.sp, color = C.faint, fontSize = 24.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
                textStyle = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace, letterSpacing = 8.sp, textAlign = TextAlign.Center, color = C.text),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), shape = RoundedCornerShape(14.dp), colors = fieldColors())
            error?.let { Spacer(Modifier.height(10.dp)); Text(it, color = C.err, fontSize = 13.5.sp) }
            if (busy) Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = C.muted); Spacer(Modifier.width(10.dp)); Text("Pairing…", color = C.muted) }
            Spacer(Modifier.height(14.dp))
            TextButton(onClick = { showServer = !showServer }, contentPadding = PaddingValues(0.dp)) { Text(if (showServer) "Hide advanced" else "Advanced: server address", color = C.muted, fontSize = 13.sp) }
            if (showServer) OutlinedTextField(server, { server = it }, Modifier.fillMaxWidth(), label = { Text("Cairn server") }, singleLine = true, colors = fieldColors(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        }
    }
}

@Composable
fun FilesScreen() {
    val ctx = LocalContext.current
    val files by AppState.files.collectAsStateWithLifecycle()
    ScreenHeader("Files from your computer", { Ui.back() })
    if (files.isEmpty()) EmptyState(Ic.FolderOpen, "Nothing yet", "On your computer, ask Cairn: “Save this article as a PDF to my phone in Documents/Reading”.", Modifier.fillMaxSize())
    else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        items(files, key = { it.id }) { f ->
            Row(Modifier.fillMaxWidth().clickable {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(f.uri), ctx.contentResolver.getType(Uri.parse(f.uri)) ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
            }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(C.surface), contentAlignment = Alignment.Center) {
                    Icon(if (f.name.endsWith(".pdf", true)) Ic.PictureAsPdf else Ic.InsertDriveFile, null, Modifier.size(20.dp), tint = C.muted)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(f.name, color = C.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${f.path} · ${Formatter.formatShortFileSize(ctx, f.size)} · ${dayLabel(f.at)}", color = C.faint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun AboutScreen() {
    ScreenHeader("About Cairn", { Ui.back() })
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(24.dp))
        Logo(56.dp)
        Spacer(Modifier.height(14.dp))
        Text("cairn", color = C.text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp)
        Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", color = C.faint, fontSize = 13.sp)
        val wv = remember { runCatching { WebView.getCurrentWebViewPackage()?.versionName }.getOrNull() }
        if (wv != null) Text("Web engine: Chromium $wv", color = C.faint, fontSize = 12.sp)
        Spacer(Modifier.height(28.dp))
        val uctx = LocalContext.current
        var auto by remember { mutableStateOf(app.cairn.browser.service.Updater.enabled(uctx)) }
        val ust = app.cairn.browser.service.Updater.state.value
        Group {
            Row2(Ic.NewReleases, "Check for updates", ust.ifBlank { null }, onClick = { app.cairn.browser.service.Updater.checkNow(uctx) }); Divider()
            Toggle(null, "Update automatically", "Download new versions in the background and install them when you're not using Cairn", auto) {
                auto = it; app.cairn.browser.service.Updater.setEnabled(uctx, it)
            }
        }
        Spacer(Modifier.height(16.dp))
        Group {
            Row2(Ic.Policy, "Privacy Policy", null, onClick = { openUrl("${BuildConfig.SITE}/privacy.html") }); Divider()
            Row2(Ic.Gavel, "Terms of Service", null, onClick = { openUrl("${BuildConfig.SITE}/terms.html") }); Divider()
            Row2(Ic.Security, "Security", null, onClick = { openUrl("${BuildConfig.SITE}/security.html") }); Divider()
            Row2(Ic.NewReleases, "What's new", null, onClick = { openUrl("${BuildConfig.SITE}/changelog.html") }); Divider()
            Row2(Ic.Mail, "Contact support", Support.EMAIL, onClick = { Ui.go("settings/support") }); Divider()
            Row2(Ic.Payments, "Support Cairn with UPI", null, onClick = { Ui.go("settings/support") })
        }
        Spacer(Modifier.height(20.dp))
        Text("© 2026 Cairn. Built on Chromium and open-source software.", color = C.faint, fontSize = 12.sp)
    }
}

/** Runs a tiny request through every AI route and lists exactly what answered and what failed (with the HTTP status). */
@Composable
fun AiConnectionTest() {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val rows = remember { mutableStateListOf<app.cairn.browser.agent.Llm.Probe>() }
    var running by remember { mutableStateOf(false) }
    Group {
        Text("Checks Cairn Cloud and every backup AI from this phone. If something fails, the exact reason is shown here.",
            color = C.faint, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp))
        rows.forEach { p ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (p.ok) C.ok else C.err)); Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.name, color = C.text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(p.detail.ifBlank { if (p.ok) "OK" else "failed" }, color = if (p.ok) C.muted else C.err, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text("${p.ms} ms", color = C.faint, fontSize = 11.5.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton(if (running) "Testing…" else "Test AI connection", Modifier.weight(1f), busy = running, enabled = !running) {
                running = true; rows.clear()
                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { app.cairn.browser.agent.Llm.diagnose { p -> scope.launch { rows.add(p) } } }
                    running = false
                }
            }
            if (rows.isNotEmpty() && !running) SecondaryButton("Copy", Modifier.weight(.6f), Ic.ContentCopy) {
                val rep = "Cairn ${BuildConfig.VERSION_NAME} AI test\n" + rows.joinToString("\n") { "${if (it.ok) "OK " else "ERR"} ${it.name}: ${it.detail} (${it.ms} ms)" }
                (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Cairn AI test", rep))
                act.toast("Copied — paste it to support")
            }
        }
    }
}
