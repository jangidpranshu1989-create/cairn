package app.cairn.chat.ui

import androidx.compose.ui.text.withStyle
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice as TtsVoice
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cairn.chat.ChatApp
import app.cairn.chat.data.Chat
import app.cairn.chat.data.Msg
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Cairn Live: a hands-free voice conversation. It listens, sends what you said, speaks the answer sentence by sentence
 * while it is still streaming, then listens again — round and round until you end the call. Tap the circle to interrupt.
 */
object Voice {
    var open by mutableStateOf(false)
    var mode by mutableStateOf(OrbMode.Idle)
    var level by mutableFloatStateOf(0f)
    var heard by mutableStateOf("")
    var reply by mutableStateOf("")
    var muted by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var hindi by mutableStateOf(Locale.getDefault().language == "hi")

    private val main = Handler(Looper.getMainLooper())
    private var sr: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var watch: Job? = null
    private var spoken = 0
    private var queued = 0
    private var streamDone = false
    private var utter = 0
    private var session = 0
    /** Server speech-to-text is available: use the always-open [LiveMic] (hands-free, barge-in). Otherwise Android's recognizer. */
    var server by mutableStateOf(false); private set
    private var sttChecked: Boolean? = null
    private var turn = 0

    private fun prefs() = ChatApp.instance.getSharedPreferences("voice", Context.MODE_PRIVATE)

    fun available(ctx: Context) = SpeechRecognizer.isRecognitionAvailable(ctx)

    fun start(ctx: Context) {
        session++
        val my = session
        hindi = prefs().getBoolean("hindi", hindi)
        open = true; muted = false; error = null; heard = ""; reply = ""; mode = OrbMode.Idle
        Speaker.stop()
        initTts(ctx.applicationContext)
        Chat.scope.launch {
            val st = Chat.status?.takeIf { sttChecked != null } ?: runCatching { app.cairn.chat.data.Api.status() }.getOrNull()?.also { Chat.status = it }
            val ok = (st?.optBoolean("voice") ?: false).also { sttChecked = it }
            if (my != session || !open) return@launch
            server = ok
            if (ok) { LiveMic.paused = false; LiveMic.guarded = false; LiveMic.start(micEvents); listen() }
            else if (available(ctx)) listen()
            else { error = "Voice recognition isn't available on this phone"; mode = OrbMode.Idle }
        }
    }

    private val micEvents = object : LiveMic.Events {
        override fun level(l: Float) { if (open && mode == OrbMode.Listening) level = l }
        override fun speechStart() {
            if (!open || muted) return
            // You started talking: if Cairn was speaking or thinking, stop it — your turn now.
            if (mode == OrbMode.Speaking || mode == OrbMode.Thinking) interrupt()
            turn++; heard = ""; mode = OrbMode.Listening; LiveMic.guarded = false
        }
        override fun utterance(wav: ByteArray) {
            if (!open || muted) return
            val my = ++turn
            heard = "…"
            Chat.scope.launch {
                val said = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.cairn.chat.data.Api.stt(wav, if (hindi) "hi" else null) } }
                    .onFailure { error = it.message?.take(80) ?: "Couldn't hear that"; main.postDelayed({ error = null }, 2500) }.getOrNull().orEmpty()
                if (my != turn || !open) return@launch
                if (said.isBlank()) { heard = ""; return@launch }
                heard = said
                ask(said)
            }
        }
        override fun failed(msg: String) { error = msg; mode = OrbMode.Idle }
    }

    /** Stop Cairn mid-answer (you spoke over it or tapped the circle). */
    private fun interrupt() {
        watch?.cancel(); tts?.stop(); NaturalVoice.stop(); queued = 0
        if (Chat.busy) Chat.stop()
    }

    fun end() {
        session++
        open = false
        watch?.cancel(); watch = null
        runCatching { sr?.cancel(); sr?.destroy() }; sr = null
        LiveMic.stop()
        tts?.stop(); NaturalVoice.stop(); queued = 0
        if (Chat.busy && Chat.messages.lastOrNull()?.voice == true) Chat.stop()
        mode = OrbMode.Idle; level = 0f
    }

    fun setLanguage(h: Boolean) {
        hindi = h; prefs().edit().putBoolean("hindi", h).apply()
        if (mode == OrbMode.Listening && !server) { runCatching { sr?.cancel() }; listen() }
    }

    fun toggleMute() {
        muted = !muted
        if (server) { LiveMic.paused = muted; if (muted) { if (mode == OrbMode.Listening) mode = OrbMode.Muted; level = 0f } else if (mode == OrbMode.Muted || mode == OrbMode.Idle) listen(); return }
        if (muted) { runCatching { sr?.cancel() }; if (mode == OrbMode.Listening) mode = OrbMode.Muted; level = 0f }
        else if (mode == OrbMode.Muted || mode == OrbMode.Idle) listen()
    }

    /** Circle tap: interrupt Cairn while it speaks or thinks; otherwise start listening. */
    fun tap() {
        when (mode) {
            OrbMode.Speaking, OrbMode.Thinking -> { interrupt(); muted = false; LiveMic.paused = false; listen() }
            OrbMode.Muted, OrbMode.Idle -> { muted = false; listen() }
            OrbMode.Listening -> if (!server) runCatching { sr?.stopListening() }
        }
    }

    // ---------------- Listening ----------------
    private fun listen() {
        if (!open) return
        if (muted) { mode = OrbMode.Muted; return }
        heard = ""; error = null
        mode = OrbMode.Listening
        if (server) { LiveMic.guarded = false; return }
        val ctx = ChatApp.instance
        val rec = sr ?: SpeechRecognizer.createSpeechRecognizer(ctx).also { sr = it; it.setRecognitionListener(listener) }
        val tag = if (hindi) "hi-IN" else "en-IN"
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag).putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, tag)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
        runCatching { rec.startListening(i) }.onFailure { error = "Couldn't start the microphone"; mode = OrbMode.Idle }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) { if (mode == OrbMode.Listening) level = ((rmsdB + 1.5f) / 11f).coerceIn(0f, 1f) }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() { level = 0f }
        override fun onPartialResults(b: Bundle?) { b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { heard = it } }
        override fun onEvent(eventType: Int, params: Bundle?) {}
        override fun onResults(b: Bundle?) {
            val said = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty().ifBlank { heard.trim() }
            level = 0f
            if (!open) return
            if (said.isBlank()) { main.postDelayed({ if (open && mode == OrbMode.Listening) listen() }, 250); return }
            heard = said
            ask(said)
        }
        override fun onError(code: Int) {
            level = 0f
            if (!open || mode != OrbMode.Listening) return
            when (code) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> main.postDelayed({ if (open && mode == OrbMode.Listening) listen() }, 200)
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT -> {
                    runCatching { sr?.destroy() }; sr = null
                    main.postDelayed({ if (open && mode == OrbMode.Listening) listen() }, 400)
                }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { error = "Allow microphone access to talk to Cairn"; mode = OrbMode.Idle }
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> {
                    error = "Voice recognition needs internet. Retrying…"
                    main.postDelayed({ if (open && mode == OrbMode.Listening) listen() }, 1500)
                }
                else -> main.postDelayed({ if (open && mode == OrbMode.Listening) listen() }, 600)
            }
        }
    }

    // ---------------- Thinking + speaking ----------------
    private fun ask(text: String) {
        mode = OrbMode.Thinking; reply = ""
        LiveMic.guarded = true
        if (Chat.busy) Chat.stop()
        val m = Chat.send(text, voice = true) ?: run { listen(); return }
        follow(m)
    }

    private fun follow(m: Msg) {
        spoken = 0; queued = 0; streamDone = false
        val my = session
        watch?.cancel()
        watch = Chat.scope.launch {
            snapshotFlow { Triple(m.content, m.streaming, m.error) }.collectLatest { (content, streaming, err) ->
                if (my != session || !open) return@collectLatest
                reply = cleanForSpeech(content)
                if (err != null && content.isBlank() && !streaming) {
                    reply = if (err == "Stopped") "" else err
                    if (err != "Stopped") speak(if (hindi) "माफ़ करना, कुछ गड़बड़ हो गई। फिर से बोलो?" else "Sorry, something went wrong. Could you say that again?")
                    streamDone = true; checkDone(); return@collectLatest
                }
                // Speak every finished sentence as soon as it arrives.
                val clean = cleanForSpeech(content)
                var cut = lastBoundary(clean, spoken)
                if (!streaming) cut = clean.length
                if (cut > spoken) {
                    val chunk = clean.substring(spoken, cut).trim()
                    spoken = cut
                    if (chunk.isNotBlank()) speak(chunk)
                }
                if (!streaming) { streamDone = true; checkDone() }
            }
        }
    }

    private fun lastBoundary(s: String, from: Int): Int {
        var best = -1
        for (i in from until s.length) {
            val ch = s[i]
            if (ch == '\n' || ((ch == '.' || ch == '!' || ch == '?' || ch == '।') && (i + 1 >= s.length || s[i + 1].isWhitespace()))) {
                // Avoid tiny fragments like "Hmm." on their own unless they're all we have.
                if (i + 1 - from >= 12 || best < 0) best = i + 1
            }
        }
        return best
    }

    private fun speak(text: String) {
        if (NaturalVoice.enabled) {
            // ElevenLabs: natural, human-like voice in any language. Falls back to the phone's voice if a sentence fails.
            queued++
            val my = session
            NaturalVoice.enqueue(text,
                onStart = { if (open && my == session) mode = OrbMode.Speaking },
                onDone = { if (my == session) { queued--; checkDone() } },
                onFail = { if (my == session) { queued--; if (open) deviceSpeak(text) } })
            return
        }
        deviceSpeak(text)
    }

    private fun deviceSpeak(text: String, tries: Int = 0) {
        val t = tts
        if (t == null || !ttsReady) {
            // The phone's engine is still starting; give it ~6 s, then move on instead of waiting forever.
            if (tries < 20) main.postDelayed({ if (open) deviceSpeak(text, tries + 1) }, 300) else { error = "Couldn't speak that — check your phone's text-to-speech"; checkDone() }
            return
        }
        val dev = text.count { it in '\u0900'..'\u097F' } > text.length / 6
        pickVoice(t, dev)
        queued++
        val id = "u${++utter}"
        utterText[id] = text
        t.speak(text, TextToSpeech.QUEUE_ADD, Bundle(), id)
    }
    private val utterText = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** Word-by-word captions for the phone's voice (the engine reports each word as it says it). */
    var deviceNow by mutableStateOf(""); private set
    var deviceAt by mutableIntStateOf(0); private set

    private fun checkDone() {
        if (streamDone && queued <= 0 && open && (mode == OrbMode.Speaking || mode == OrbMode.Thinking)) main.postDelayed({ if (open && queued <= 0 && streamDone) listen() }, 250)
    }

    private fun initTts(ctx: Context) {
        if (tts != null) return
        var created: TextToSpeech? = null
        created = TextToSpeech(ctx) { st ->
            if (st == TextToSpeech.SUCCESS) {
                ttsReady = true
                created?.setSpeechRate(1.04f); created?.setPitch(1.0f)
                created?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) { main.post { if (open) { mode = OrbMode.Speaking; deviceNow = utterText[id].orEmpty(); deviceAt = 0 } } }
                    override fun onRangeStart(id: String?, start: Int, end: Int, frame: Int) { main.post { deviceAt = end } }
                    override fun onDone(id: String?) { main.post { utterText.remove(id); deviceAt = deviceNow.length; queued--; checkDone() } }
                    override fun onStop(id: String?, interrupted: Boolean) { main.post { queued = 0 } }
                    @Deprecated("Deprecated in Java") override fun onError(id: String?) { main.post { queued--; checkDone() } }
                })
            } else { error = "Text-to-speech isn't available on this phone" }
        }
        tts = created
    }

    private var lastVoiceKey = ""
    /** The most natural installed voice: highest quality, offline first, Indian accent preferred. */
    private fun pickVoice(t: TextToSpeech, devanagari: Boolean) {
        val key = if (devanagari) "hi" else "en"
        if (key == lastVoiceKey) return
        lastVoiceKey = key
        val want = if (devanagari) Locale("hi", "IN") else Locale("en", "IN")
        val voices: Set<TtsVoice> = runCatching { t.voices }.getOrNull().orEmpty()
        val best = voices.filter { it.locale.language == want.language && !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            .sortedWith(compareByDescending<TtsVoice> { it.locale.country == want.country }.thenByDescending { it.quality }.thenBy { it.isNetworkConnectionRequired }.thenBy { it.latency })
            .firstOrNull()
        if (best != null) runCatching { t.voice = best } else t.language = want
    }

    fun cleanForSpeech(s: String): String = s
        .replace(Regex("```[\\s\\S]*?```"), " ")
        .replace(Regex("\\[(\\d{1,2})]"), "")
        .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
        .replace(Regex("https?://\\S+"), "")
        .replace(Regex("(?m)^\\s*[-*•]\\s+"), "")
        .replace(Regex("(?m)^\\s*#{1,6}\\s*"), "")
        .replace(Regex("[*_`>|#]"), "")
        .replace(Regex("[ \\t]+"), " ")
}

/** Where to split [line] for word-by-word captions at playback [p] (0..1): weighted by characters, snapped to a word end. */
internal fun wordCut(line: String, p: Float): Int {
    if (p >= 1f) return line.length
    val raw = (line.length * p).toInt().coerceIn(0, line.length)
    val next = line.indexOf(' ', raw)
    return if (next < 0) line.length else next
}

@Composable
fun VoiceScreen() {
    val haptic = LocalHapticFeedback.current
    BackHandler { Voice.end() }
    DisposableEffect(Unit) { onDispose { if (Voice.open) Voice.end() } }
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    Box(Modifier.fillMaxSize().background(Color(0xFF0A0B0D)).clickable(remember { MutableInteractionSource() }, null) {}) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // Top bar
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).clickable { Voice.end() }, contentAlignment = Alignment.Center) {
                    Icon(Ic.ExpandMore, "Close", Modifier.size(22.dp), tint = Color.White.copy(alpha = .8f))
                }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(if (Voice.mode == OrbMode.Muted) Color(0xFF646A74) else Color(0xFF4C8DFF)))
                    Spacer(Modifier.width(8.dp))
                    Text("Cairn Live", color = Color.White, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, letterSpacing = (-0.1).sp)
                }
                // Language toggle
                Row(Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = .08f)).border(1.dp, Color.White.copy(alpha = .1f), RoundedCornerShape(50)).padding(3.dp)) {
                    listOf(false to "EN", true to "हिं").forEach { (h, l) ->
                        val on = Voice.hindi == h
                        Text(l, color = if (on) Color.Black else Color.White.copy(alpha = .7f), fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else Color.Transparent).clickable { Voice.setLanguage(h) }.padding(horizontal = 10.dp, vertical = 5.dp))
                    }
                }
            }
            Spacer(Modifier.weight(0.7f))
            Box(Modifier.size(168.dp).clip(CircleShape).background(Color(0xFF141518)).border(1.dp, Color.White.copy(alpha = .07f), CircleShape)
                .clickable(remember { MutableInteractionSource() }, null) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); Voice.tap() }, contentAlignment = Alignment.Center) {
                VoiceBars(Modifier.size(76.dp, 64.dp), level = Voice.level, mode = Voice.mode)
            }
            Spacer(Modifier.height(18.dp))
            AnimatedContent(Voice.error ?: when (Voice.mode) {
                OrbMode.Listening -> if (Voice.heard.isBlank()) (if (Voice.server) "Go ahead, I'm listening" else "Listening") else "Listening…"
                OrbMode.Thinking -> "Thinking"
                OrbMode.Speaking -> if (Voice.server) "Speak anytime to interrupt" else "Tap to interrupt"
                OrbMode.Muted -> "Mic is off"
                OrbMode.Idle -> "Tap to talk"
            }, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "status") { s ->
                Text(s, color = if (Voice.error != null) Color(0xFFFCA5A5) else Color.White.copy(alpha = .55f), fontFamily = Inter, fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp)
            }
            Spacer(Modifier.height(20.dp))
            // Captions: what you said, then what Cairn is saying.
            Column(Modifier.fillMaxWidth().heightIn(min = 120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (Voice.heard.isNotBlank() && (Voice.mode == OrbMode.Listening || Voice.mode == OrbMode.Thinking || Voice.reply.isBlank()))
                    Text("“${Voice.heard}”", color = Color.White.copy(alpha = if (Voice.mode == OrbMode.Listening) .95f else .55f), fontFamily = Inter, fontSize = 18.sp, lineHeight = 26.sp,
                        textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
                if (Voice.reply.isNotBlank() && Voice.mode != OrbMode.Listening) {
                    // Word by word: the sentence being spoken lights up as the voice reaches each word.
                    val (line, at) = when {
                        NaturalVoice.nowText.isNotBlank() -> Pair(NaturalVoice.nowText, wordCut(NaturalVoice.nowText, NaturalVoice.progress))
                        Voice.deviceNow.isNotBlank() -> Pair(Voice.deviceNow, Voice.deviceAt.coerceIn(0, Voice.deviceNow.length))
                        else -> Voice.reply.trim().takeLast(220).let { Pair(it, it.length) }
                    }
                    Text(androidx.compose.ui.text.buildAnnotatedString {
                        withStyle(androidx.compose.ui.text.SpanStyle(color = Color.White)) { append(line.take(at)) }
                        withStyle(androidx.compose.ui.text.SpanStyle(color = Color.White.copy(alpha = .32f))) { append(line.drop(at)) }
                    }, fontFamily = InterDisplay, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 30.sp,
                        letterSpacing = (-0.2).sp, textAlign = TextAlign.Center, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().padding(bottom = 28.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RoundAction(if (Voice.muted) Ic.MicOff else Ic.Mic, if (Voice.muted) "Unmute" else "Mute", if (Voice.muted) Color.White else Color.White.copy(alpha = .1f), if (Voice.muted) Color.Black else Color.White) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); Voice.toggleMute()
                }
                RoundAction(Ic.Close, "End", Color(0xFFEF4444), Color.White, size = 68) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); Voice.end() }
            }
        }
    }
}

@Composable
private fun RoundAction(icon: ImageVector, label: String, bg: Color, fg: Color, size: Int = 60, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(size.dp).clip(CircleShape).background(bg).border(1.dp, Color.White.copy(alpha = .08f), CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(24.dp), tint = fg)
        }
        Spacer(Modifier.height(8.dp))
        Text(label, color = Color.White.copy(alpha = .6f), fontFamily = Inter, fontSize = 12.sp)
    }
}
