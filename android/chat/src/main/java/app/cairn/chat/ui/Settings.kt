package app.cairn.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cairn.chat.BuildConfig
import app.cairn.chat.data.Api
import app.cairn.chat.data.Chat
import app.cairn.chat.data.Mode
import app.cairn.chat.data.Store
import kotlinx.coroutines.launch
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var prefs by remember { mutableStateOf<JSONObject?>(null) }
    val memory = remember { mutableStateListOf<JSONObject>() }
    var about by remember { mutableStateOf("") }
    var instr by remember { mutableStateOf("") }
    var confirmWipe by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        runCatching { Api.prefs() }.onSuccess { j ->
            prefs = j.optJSONObject("prefs"); about = prefs?.optString("about").orEmpty(); instr = prefs?.optString("instructions").orEmpty()
            memory.clear(); j.optJSONArray("memory")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { memory += it } }
        }
        if (Store.signedIn) runCatching { Api.me() }
    }
    fun save(k: String, v: Any) { scope.launch { runCatching { Api.savePrefs(JSONObject().put(k, v)) }.onSuccess { prefs = it }.onFailure { toast(it.message ?: "Couldn't save") } } }

    ModalBottomSheet(onDismissRequest = { if (prefs != null) { if (about != prefs?.optString("about").orEmpty()) save("about", about); if (instr != prefs?.optString("instructions").orEmpty()) save("instructions", instr) }; onDismiss() },
        sheetState = sheet, containerColor = C.chrome) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Text("Settings", color = C.text, style = MaterialTheme.typography.titleLarge)
            Section("ACCOUNT")
            Card {
                if (Store.mode == Mode.ACCOUNT) {
                    Text(Store.user?.optString("name").orEmpty().ifBlank { "Cairn Account" }, color = C.text, fontWeight = FontWeight.SemiBold)
                    Text(Store.user?.optString("email").orEmpty(), color = C.muted, fontSize = 13.sp)
                    Text(Store.server, color = C.faint, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                    TextButton(onClick = { scope.launch { Api.logout(); Chat.newChat(); Chat.threads.clear(); onDismiss() } }, contentPadding = PaddingValues(0.dp)) {
                        Icon(Ic.Logout, null, Modifier.size(16.dp), tint = C.err); Spacer(Modifier.width(8.dp)); Text("Sign out", color = C.err)
                    }
                } else {
                    Text("You're chatting as a guest", color = C.text, fontWeight = FontWeight.SemiBold)
                    Text("Sign in to sync chats with the web and keep memory. Your guest chats come with you.", color = C.muted, fontSize = 13.sp)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (browserTrusted(ctx)) Button(onClick = { onDismiss(); Ui.act.signInWithBrowser() }, colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.accentInk)) { Text("Use Cairn browser") }
                        OutlinedButton(onClick = { onDismiss(); Ui.act.showSignIn() }) { Text("Sign in", color = C.text) }
                    }
                }
            }
            Section("APPEARANCE")
            Seg(listOf("system" to "System", "light" to "Light", "dark" to "Dark"), Store.theme) { Store.setThemePref(it) }
            prefs?.let { p ->
                Section("RESPONSES")
                Text("Language", color = C.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
                Seg(listOf("auto" to "Auto", "english" to "English", "hindi" to "हिंदी", "hinglish" to "Hinglish"), p.optString("language", "auto")) { save("language", it) }
                Text("Style", color = C.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                Seg(listOf("concise" to "Concise", "balanced" to "Balanced", "detailed" to "Detailed"), p.optString("style", "balanced")) { save("style", it) }
                OutlinedTextField(about, { about = it.take(1500) }, label = { Text("About you") }, placeholder = { Text("Student in Kota, learning Android") }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    colors = fieldColors(), shape = RoundedCornerShape(12.dp), minLines = 2)
                OutlinedTextField(instr, { instr = it.take(1500) }, label = { Text("How Cairn should reply") }, placeholder = { Text("Keep it short, use examples") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    colors = fieldColors(), shape = RoundedCornerShape(12.dp), minLines = 2)
                Section("PRIVACY")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Trusted providers only", color = C.text)
                        Text("Skip the free community AI gateways. Answers may be slower when the main providers are busy.", color = C.faint, fontSize = 12.sp)
                    }
                    Switch(p.optBoolean("trustedOnly", false), { save("trustedOnly", it) }, colors = SwitchDefaults.colors(checkedTrackColor = C.agent))
                }
                Section("NOTIFICATIONS")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Tell me when Cairn replies", color = C.text)
                        Text("Send a message and leave the app: Cairn keeps writing and notifies you when the answer is ready.", color = C.faint, fontSize = 12.sp)
                    }
                    var notify by remember { mutableStateOf(Store.notifyReplies) }
                    Switch(notify, { notify = it; Store.notifyReplies = it; if (it) Ui.act.askNotifications() }, colors = SwitchDefaults.colors(checkedTrackColor = C.agent))
                }
                if (Store.signedIn) {
                    Section("MEMORY")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Remember things about me", color = C.text)
                            Text("Cairn picks up important details automatically (name, projects, preferences) and uses them in future chats.", color = C.faint, fontSize = 12.sp)
                        }
                        Switch(p.optBoolean("memory", true), { save("memory", it) }, colors = SwitchDefaults.colors(checkedTrackColor = C.agent))
                    }
                    memory.forEach { m ->
                        Row(Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.surface).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(m.optString("fact"), color = C.text, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
                            IconButton(onClick = { scope.launch { runCatching { Api.forget(m.optString("id")) }.onSuccess { memory.remove(m) } } }) { Icon(Ic.Close, "Forget", Modifier.size(16.dp), tint = C.faint) }
                        }
                    }
                    if (memory.isEmpty()) Text("Nothing saved yet.", color = C.faint, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
            Section("DATA")
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { confirmWipe = true }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.DeleteSweep, null, Modifier.size(18.dp), tint = C.err); Spacer(Modifier.width(12.dp)); Text("Delete all chats", color = C.err)
            }
            Section("CAIRN BROWSER")
            if (browserInstalled(ctx)) {
                Text(if (browserTrusted(ctx)) "Connected. Use \"Ask Cairn Chat\" in the browser menu to send the page you're reading here, and links from chats open in Cairn." else "The installed Cairn browser is signed with a different key, so sign-in sharing is off.",
                    color = C.muted, fontSize = 13.sp)
                TextButton(onClick = { ctx.packageManager.getLaunchIntentForPackage(BROWSER_PKG)?.let { ctx.startActivity(it) } }, contentPadding = PaddingValues(0.dp)) { Text("Open Cairn browser", color = C.agent) }
            } else {
                Text("Install the Cairn browser to ask about any page you're reading and sign in with one tap.", color = C.muted, fontSize = 13.sp)
                TextButton(onClick = { openLink(ctx, "https://github.com/jangidpranshu1989-create/cairn/releases/latest/download/Cairn-Android.apk") }, contentPadding = PaddingValues(0.dp)) { Text("Get the Cairn browser", color = C.agent) }
            }
            Text("Cairn Chat ${BuildConfig.VERSION_NAME}", color = C.faint, fontSize = 12.sp, modifier = Modifier.padding(top = 20.dp))
        }
    }
    if (confirmWipe) AlertDialog(onDismissRequest = { confirmWipe = false }, containerColor = C.surface,
        title = { Text("Delete all chats?", color = C.text) }, text = { Text("This removes every chat on this account, on all devices.", color = C.muted) },
        confirmButton = { TextButton(onClick = { confirmWipe = false; scope.launch { runCatching { Api.deleteAll() }; Chat.newChat(); Chat.loadThreads() } }) { Text("Delete", color = C.err) } },
        dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text("Cancel", color = C.muted) } })
}

@Composable private fun Section(t: String) = Text(t, color = C.faint, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 22.dp, bottom = 8.dp))
@Composable private fun Card(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.surface).padding(14.dp), content = content)

@Composable
private fun Seg(opts: List<Pair<String, String>>, sel: String, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.surface).padding(3.dp)) {
        opts.forEach { (k, l) ->
            Box(Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(if (k == sel) C.surface3 else androidx.compose.ui.graphics.Color.Transparent).clickable { onPick(k) }.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                Text(l, color = if (k == sel) C.text else C.muted, fontSize = 13.sp, fontWeight = if (k == sel) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}
