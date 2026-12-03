package app.cairn.study.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationManagerCompat
import app.cairn.study.data.Note
import app.cairn.study.data.Reminder
import app.cairn.study.data.Repo
import app.cairn.study.service.Alarms
import app.cairn.study.service.Dictation
import app.cairn.study.widget.Widgets
import kotlinx.coroutines.launch

/** Floating quick-capture dialog launched from the widget, shortcuts, or the share sheet. */
class QuickNoteActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val voice = intent.getBooleanExtra("voice", false)
        val shared = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        setContent { StudyTheme(Repo.prefs.dark) { QuickNote(voice, shared) { finish() } } }
    }

    @Composable
    private fun QuickNote(voice: Boolean, initial: String, done: () -> Unit) {
        val p = P
        var text by remember { mutableStateOf(initial) }
        var partial by remember { mutableStateOf("") }
        val dict = remember { Dictation(this, onPartial = { partial = it }, onFinal = { t -> partial = ""; if (t.isNotBlank()) text = (text.trimEnd() + " " + t).trim() }) }
        val listening by dict.listening.collectAsState()
        val focus = remember { FocusRequester() }
        val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) dict.start(if (Repo.prefs.language == "Hindi") "hi-IN" else "en-IN", continuous = true) }
        fun listen() { if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) dict.start(if (Repo.prefs.language == "Hindi") "hi-IN" else "en-IN", continuous = true) else mic.launch(Manifest.permission.RECORD_AUDIO) }
        LaunchedEffect(Unit) { if (voice) listen() else runCatching { focus.requestFocus() } }
        fun save() {
            dict.stop()
            val body = text.trim(); if (body.isEmpty()) { done(); return }
            Repo.launch { Repo.saveNote(Note(title = Repo.firstLine(body), body = body, tags = "quick")); Widgets.refresh(applicationContext) }
            toast("Saved to Cairn Study"); done()
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(p.surface).border(1.dp, p.edge, RoundedCornerShape(28.dp)).padding(18.dp)) {
            Text("Quick note", style = MaterialTheme.typography.titleMedium, color = p.text)
            Box(Modifier.fillMaxWidth().heightIn(min = 120.dp).padding(vertical = 12.dp)) {
                BasicTextField(if (listening && partial.isNotEmpty()) "$text $partial" else text, { if (!listening) text = it }, Modifier.fillMaxWidth().focusRequester(focus),
                    textStyle = TextStyle(color = p.text, fontSize = 17.sp, lineHeight = 24.sp), cursorBrush = SolidColor(p.accent))
                if (text.isEmpty() && partial.isEmpty()) Text(if (listening) "Listening…" else "Type or tap the mic…", color = p.faint, fontSize = 17.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val pulse = rememberInfiniteTransition(label = "m").animateFloat(1f, 1.15f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "s")
                IconBtn(if (listening) Icons.Rounded.Stop else Icons.Rounded.Mic, "Voice", { if (listening) dict.stop() else listen() }, tint = p.text, bg = if (listening) p.err else p.surface2)
                Spacer(Modifier.weight(1f).scale(pulse.value))
                GhostButton("Cancel") { dict.stop(); done() }
                PrimaryButton("Save") { save() }
            }
        }
    }
}

/** Full-screen study alarm. */
class AlarmActivity : ComponentActivity() {
    private var ring: android.media.Ringtone? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val title = intent.getStringExtra("title") ?: "Study time"
        val id = intent.getLongExtra("id", 0)
        runCatching {
            ring = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))?.apply {
                audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
                if (Build.VERSION.SDK_INT >= 28) isLooping = true
                play()
            }
            @Suppress("DEPRECATION") (getSystemService(VIBRATOR_SERVICE) as? Vibrator)?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0))
        }
        setContent { StudyTheme(1) { AlarmUi(title, onDismiss = { stopAll(id); finish() }, onSnooze = { snooze(id, title); finish() }, onFocus = { stopAll(id); startActivity(Intent(this, MainActivity::class.java).putExtra("screen", "focus").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() }) } }
    }

    private fun stopAll(id: Long) {
        runCatching { ring?.stop() }
        @Suppress("DEPRECATION") runCatching { (getSystemService(VIBRATOR_SERVICE) as? Vibrator)?.cancel() }
        NotificationManagerCompat.from(this).cancel(5000 + id.toInt())
    }

    private fun snooze(id: Long, title: String) {
        stopAll(id)
        Repo.launch {
            val r = Reminder(title = "$title (snoozed)", at = System.currentTimeMillis() + 10 * 60_000L, kind = "alarm")
            Alarms.schedule(applicationContext, r.copy(id = Repo.db.reminders().insert(r)))
        }
        toast("Snoozed 10 minutes")
    }

    override fun onDestroy() { runCatching { ring?.stop() }; @Suppress("DEPRECATION") runCatching { (getSystemService(VIBRATOR_SERVICE) as? Vibrator)?.cancel() }; super.onDestroy() }
}

@Composable
private fun AlarmUi(title: String, onDismiss: () -> Unit, onSnooze: () -> Unit, onFocus: () -> Unit) {
    val p = P
    val t = rememberInfiniteTransition(label = "a").animateFloat(0.9f, 1.1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "s")
    val time = remember { java.time.LocalTime.now().withSecond(0).withNano(0).toString() }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(p.flame.copy(alpha = 0.35f), p.bg, p.bg))).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(130.dp).scale(t.value).clip(CircleShape).background(p.flame.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Alarm, null, tint = p.flame, modifier = Modifier.size(64.dp)) }
        Spacer(Modifier.height(28.dp))
        Text(time, style = MaterialTheme.typography.displayLarge, color = p.text)
        Text(title, style = MaterialTheme.typography.headlineSmall, color = p.text, modifier = Modifier.padding(top = 8.dp))
        Text("Uth jao — padhai ka time. Streak mat todna.", style = MaterialTheme.typography.bodyLarge, color = p.muted, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(40.dp))
        PrimaryButton("Start focus session", Modifier.fillMaxWidth(), color = p.flame) { onFocus() }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Snooze 10 min", Modifier.weight(1f)) { onSnooze() }
            GhostButton("Dismiss", Modifier.weight(1f)) { onDismiss() }
        }
    }
}
