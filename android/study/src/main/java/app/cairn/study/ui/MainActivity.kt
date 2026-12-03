package app.cairn.study.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush as GBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import app.cairn.study.ai.Teacher
import app.cairn.study.data.AppState
import app.cairn.study.data.Note
import app.cairn.study.data.Repo
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class Route(val name: String, val id: Long = 0, val arg: String = "")

/** Back stack + navigation shared by every screen. */
class Nav(start: Route) {
    val stack = mutableStateListOf(start)
    val top: Route get() = stack.last()
    fun go(r: Route) { if (r.name in TABS) { stack.clear(); stack.add(r) } else stack.add(r); AppState.screen.value = r.name + if (r.id > 0) ":${r.id}" else "" }
    fun go(name: String, id: Long = 0, arg: String = "") = go(Route(name, id, arg))
    fun back(): Boolean { if (stack.size <= 1) { if (top.name != "home") { stack.clear(); stack.add(Route("home")); return true }; return false }; stack.removeAt(stack.lastIndex); AppState.screen.value = top.name; return true }
    fun replace(r: Route) { stack.removeAt(stack.lastIndex); stack.add(r) }
    companion object { val TABS = setOf("home", "notes", "exams", "teacher", "review", "timer") }
}

class MainActivity : FragmentActivity() {
    private val pendingIntent = mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        pendingIntent.value = intent
        val perms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            perms.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        setContent {
            val rev by Repo.prefs.rev.collectAsState()
            val mode = rev.let { Repo.prefs.dark }
            val dark = when (mode) { 1 -> true; 0 -> androidx.compose.foundation.isSystemInDarkTheme(); else -> false }
            androidx.compose.runtime.DisposableEffect(dark) {
                val t = android.graphics.Color.TRANSPARENT
                enableEdgeToEdge(if (dark) androidx.activity.SystemBarStyle.dark(t) else androidx.activity.SystemBarStyle.light(t, t), if (dark) androidx.activity.SystemBarStyle.dark(t) else androidx.activity.SystemBarStyle.light(t, t))
                onDispose { }
            }
            StudyTheme(mode) {
                var onboarded by remember { mutableStateOf(Repo.prefs.onboarded) }
                if (!onboarded) OnboardingScreen { Repo.prefs.onboarded = true; onboarded = true } else App(this, pendingIntent)
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); pendingIntent.value = intent }

    /** Fingerprint / face / device PIN. Unlocks locked notes and marks for 5 minutes. */
    suspend fun unlock(reason: String = "Unlock your private notes"): Boolean {
        if (AppState.unlocked()) return true
        val strong = BiometricManager.Authenticators.BIOMETRIC_WEAK
        val auth = if (Build.VERSION.SDK_INT >= 30) strong or BiometricManager.Authenticators.DEVICE_CREDENTIAL else strong
        if (BiometricManager.from(this).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) { toast("Set a fingerprint or screen lock to use note lock"); return false }
        return suspendCancellableCoroutine { c ->
            val p = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { AppState.unlockedUntil = System.currentTimeMillis() + 5 * 60_000; if (c.isActive) c.resume(true) }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { if (c.isActive) c.resume(false) }
            })
            val info = BiometricPrompt.PromptInfo.Builder().setTitle("Cairn Study").setSubtitle(reason).setAllowedAuthenticators(auth)
                .apply { if (Build.VERSION.SDK_INT < 30) setNegativeButtonText("Cancel") }.build()
            p.authenticate(info)
        }
    }
}

@Composable
fun App(act: MainActivity, pending: androidx.compose.runtime.MutableState<Intent?>) {
    val nav = remember { Nav(Route("home")) }
    val scope = rememberCoroutineScope()
    var quickAdd by remember { mutableStateOf(false) }
    val haze = remember { HazeState() }

    // Deep links from notifications / widgets / shortcuts, and "Save to Cairn Study" shares.
    LaunchedEffect(pending.value) {
        val i = pending.value ?: return@LaunchedEffect; pending.value = null
        handleIntent(i, nav)
    }
    LaunchedEffect(Unit) { Teacher.commands.collect { c -> when (c.screen) { "note" -> if (c.id > 0) nav.go("note", c.id); "exam" -> if (c.id > 0) nav.go("exam", c.id) else nav.go("exams"); "search" -> nav.go("search", arg = c.arg); "cards" -> nav.go("review"); else -> nav.go(c.screen, c.id) } } }
    BackHandler(enabled = nav.stack.size > 1 || nav.top.name != "home" || quickAdd) { if (quickAdd) quickAdd = false else nav.back() }

    Box(Modifier.fillMaxSize().background(P.bg)) {
        Box(Modifier.fillMaxSize().statusBarsPadding().haze(haze)) {
            AnimatedContent(nav.top, label = "nav", transitionSpec = { fadeIn() togetherWith fadeOut() }) { r ->
                Screen(r, nav, act)
            }
        }
        val showDock = nav.top.name in Nav.TABS || nav.top.name in setOf("library", "graph", "reminders", "settings", "search")
        AnimatedVisibility(showDock, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            Dock(nav, haze) { quickAdd = !quickAdd }
        }
        AnimatedVisibility(quickAdd, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
            QuickAddSheet(onDismiss = { quickAdd = false }) { what ->
                quickAdd = false
                scope.launch {
                    when (what) {
                        "note" -> nav.go("note", Repo.saveNote(Note(title = "", body = "")))
                        "voice" -> nav.go("note", Repo.saveNote(Note(title = "Voice note", body = "")), "voice")
                        "photo" -> nav.go("note", Repo.saveNote(Note(title = "Photo note", body = "")), "camera")
                        "pdf" -> nav.go("library", arg = "pdf")
                        "canvas" -> nav.go("canvas")
                        "focus" -> nav.go("focus")
                        "card" -> nav.go("review", arg = "new")
                        "exam" -> nav.go("exams", arg = "new")
                    }
                }
            }
        }
    }
}

suspend fun handleIntent(i: Intent, nav: Nav) {
    if (i.action == Intent.ACTION_SEND) {
        val type = i.type.orEmpty()
        @Suppress("DEPRECATION") val stream = i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        when {
            type.startsWith("text/") -> {
                val text = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty(); val subj = i.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
                val url = Regex("https?://\\S+").find(text)?.value
                val body = buildString { append("# ").append(subj.ifBlank { url?.let { Uri.parse(it).host } ?: "Clipped" }).append("\n\n"); append(text.replace(url ?: "\u0000", "").trim()); if (url != null) append("\n\nSource: [${Uri.parse(url).host}]($url)") }
                nav.go("note", Repo.saveNote(Note(title = subj.ifBlank { url?.let { Uri.parse(it).host } ?: "" }, body = body, tags = "clip")))
            }
            stream != null && type == "application/pdf" -> { Repo.importUri(stream, "pdf", null)?.let { nav.go("pdf", it.id) } }
            stream != null && type.startsWith("image/") -> { val id = Repo.saveNote(Note(title = "Photo", body = "")); Repo.importUri(stream, "image", id); nav.go("note", id) }
        }
        return
    }
    val s = i.getStringExtra("screen") ?: return
    val id = i.getLongExtra("id", 0)
    when (s) { "newnote" -> nav.go("note", Repo.saveNote(Note())); else -> nav.go(s, id) }
}

@Composable
fun Screen(r: Route, nav: Nav, act: MainActivity) {
    when (r.name) {
        "home" -> HomeScreen(nav)
        "notes" -> NotesScreen(nav, act)
        "note" -> NoteEditor(r.id, nav, act, r.arg)
        "review" -> ReviewScreen(nav, r.arg)
        "exams" -> ExamsScreen(nav, act, r.arg)
        "exam" -> ExamDetail(r.id, nav, act)
        "focus" -> FocusScreen(nav, r.id, r.arg)
        "timer" -> TimerScreen(nav)
        "graph" -> GraphScreen(nav)
        "canvas" -> CanvasScreen(nav, r.id, r.arg)
        "pdf" -> PdfScreen(r.id, nav)
        "image" -> ImageScreen(r.id, nav)
        "library" -> LibraryScreen(nav, r.arg)
        "reminders" -> RemindersScreen(nav)
        "teacher" -> TeacherScreen(nav)
        "settings" -> SettingsScreen(nav, act)
        "search" -> SearchScreen(nav, r.arg)
        else -> HomeScreen(nav)
    }
}

@Composable
fun Aurora() {
    val p = P
    Box(Modifier.fillMaxSize().background(GBrush.radialGradient(listOf(p.aur1, Color.Transparent), center = androidx.compose.ui.geometry.Offset(0f, 0f), radius = 1400f)))
    Box(Modifier.fillMaxSize().background(GBrush.radialGradient(listOf(p.aur2, Color.Transparent), center = androidx.compose.ui.geometry.Offset(1300f, 500f), radius = 1100f)))
}

/** The floating glass dock. */
@Composable
fun Dock(nav: Nav, haze: HazeState, onAdd: () -> Unit) {
    val p = P
    Row(
        Modifier.navigationBarsPadding().padding(bottom = 14.dp).clip(RoundedCornerShape(50)).background(p.ink).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        DockItem(Icons.Rounded.Home, "Home", nav.top.name == "home") { nav.go("home") }
        DockItem(Icons.Rounded.Description, "Notes", nav.top.name == "notes") { nav.go("notes") }
        Box(Modifier.size(54.dp).clip(CircleShape).background(p.lemon).clickable(onClick = onAdd), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Add, "Create", tint = p.onPastel, modifier = Modifier.size(28.dp))
        }
        DockItem(Icons.Rounded.Timer, "Focus", nav.top.name == "timer") { nav.go("timer") }
        DockItem(Icons.Rounded.AutoAwesome, "Guru", nav.top.name == "teacher") { nav.go("teacher") }
    }
}

@Composable
fun DockItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val p = P
    val bg by androidx.compose.animation.animateColorAsState(if (selected) p.lilac else Color.White.copy(alpha = 0.08f), label = "dock")
    Box(Modifier.size(54.dp).clip(CircleShape).background(bg).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = if (selected) p.onPastel else Color.White.copy(alpha = 0.85f), modifier = Modifier.size(24.dp))
    }
}

@Composable
fun QuickAddSheet(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val p = P
    Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable(onClick = onDismiss)) {
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 96.dp).clip(RoundedCornerShape(32.dp)).background(p.surface).clickable(enabled = false) {}.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Create", style = MaterialTheme.typography.titleLarge, color = p.text, modifier = Modifier.weight(1f))
                IconBtn(Icons.Rounded.Close, "Close", onDismiss)
            }
            Spacer(Modifier.height(8.dp))
            val items = listOf(
                Triple("note", "Note", Icons.Rounded.EditNote), Triple("voice", "Voice", Icons.Rounded.Mic), Triple("photo", "Photo", Icons.Rounded.PhotoCamera), Triple("pdf", "PDF", Icons.Rounded.PictureAsPdf),
                Triple("canvas", "Canvas", Icons.Rounded.Brush), Triple("card", "Flashcard", Icons.Rounded.Style), Triple("exam", "Exam marks", Icons.Rounded.School),
            )
            items.chunked(4).forEach { row ->
                Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (k, label, ic) ->
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(p.surface2).clickable { onPick(k) }.padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(46.dp).clip(CircleShape).background(listOf(p.lilac, p.lemon, p.pink)[items.indexOfFirst { it.first == k } % 3]), contentAlignment = Alignment.Center) { Icon(ic, null, tint = p.onPastel, modifier = Modifier.size(22.dp)) }
                            Spacer(Modifier.height(6.dp))
                            Text(label, style = MaterialTheme.typography.labelSmall, color = p.text, maxLines = 1)
                        }
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
