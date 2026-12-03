package app.cairn.study.service

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.Locale

/** On-device dictation with Android's SpeechRecognizer (prefers the offline model). */
class Dictation(private val ctx: Context, private val onPartial: (String) -> Unit, private val onFinal: (String) -> Unit, private val onEnd: () -> Unit = {}) {
    private var sr: SpeechRecognizer? = null
    val listening = MutableStateFlow(false)
    val level = MutableStateFlow(0f)

    fun start(lang: String = "en-IN", continuous: Boolean = false) {
        stop()
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) { onFinal(""); onEnd(); return }
        val r = if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx) && !continuous) runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) }.getOrNull() ?: SpeechRecognizer.createSpeechRecognizer(ctx) else SpeechRecognizer.createSpeechRecognizer(ctx)
        sr = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { listening.value = true }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) { level.value = ((rmsdB + 2) / 12f).coerceIn(0f, 1f) }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { listening.value = false }
            override fun onError(error: Int) { listening.value = false; onEnd() }
            override fun onResults(results: Bundle?) {
                listening.value = false
                onFinal(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
                onEnd()
            }
            override fun onPartialResults(partial: Bundle?) { partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onPartial) }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, if (continuous) 4000L else 1800L)
        })
    }

    fun stop() { runCatching { sr?.stopListening(); sr?.destroy() }; sr = null; listening.value = false }
}

/** Lecture recorder (AAC .m4a) for audio notes. */
class LectureRecorder(private val ctx: Context) {
    private var rec: MediaRecorder? = null
    var file: File? = null; private set
    var startedAt = 0L; private set

    fun start(dir: File): File {
        val f = File(dir, "rec-${System.currentTimeMillis()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioEncodingBitRate(96_000); r.setAudioSamplingRate(44_100)
        r.setOutputFile(f.absolutePath); r.prepare(); r.start()
        rec = r; file = f; startedAt = System.currentTimeMillis(); return f
    }

    fun amplitude(): Int = runCatching { rec?.maxAmplitude ?: 0 }.getOrDefault(0)

    fun stop(): File? { runCatching { rec?.stop() }; runCatching { rec?.release() }; rec = null; return file }
}

object Player {
    private var mp: MediaPlayer? = null
    val playing = MutableStateFlow<String?>(null)
    fun toggle(f: File) {
        if (playing.value == f.absolutePath) { stop(); return }
        stop()
        mp = MediaPlayer().apply { setDataSource(f.absolutePath); setOnCompletionListener { this@Player.stop() }; prepare(); start() }
        playing.value = f.absolutePath
    }
    fun stop() { runCatching { mp?.stop(); mp?.release() }; mp = null; playing.value = null }
}

/** Teacher's voice. Picks an Indian English / Hindi voice when available. */
object Speaker {
    private var tts: TextToSpeech? = null
    private var ready = false
    val speaking = MutableStateFlow(false)

    fun init(ctx: Context) {
        if (tts != null) return
        tts = TextToSpeech(ctx.applicationContext) { st ->
            ready = st == TextToSpeech.SUCCESS
            if (ready) { tts?.language = Locale("en", "IN"); tts?.setSpeechRate(1.02f) }
        }
        tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(id: String?) { speaking.value = true }
            override fun onDone(id: String?) { speaking.value = false }
            @Deprecated("") override fun onError(id: String?) { speaking.value = false }
        })
    }

    fun say(text: String, hindi: Boolean = false) {
        if (!ready) return
        val clean = text.replace(Regex("\\$\\$[\\s\\S]*?\\$\\$|```[\\s\\S]*?```"), " ").replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1").replace(Regex("[*#_`>|]"), "").take(3500)
        tts?.language = if (hindi) Locale("hi", "IN") else Locale("en", "IN")
        tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "guru")
    }

    fun stop() { tts?.stop(); speaking.value = false }
}
