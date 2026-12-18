package app.kairo.system

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Kairo's own microphone (no Google voice dialog or recognizer): records m4a (AAC, 16 kHz mono) with the platform
 * MediaRecorder, shows a live level for the waveform, and stops by itself after a pause once you have spoken.
 * Transcription happens on Kairo Cloud ([app.kairo.agent.Cloud.stt]).
 */
class Mic(private val ctx: Context) {
    private var rec: MediaRecorder? = null
    private var meter: Job? = null
    private val file get() = File(ctx.cacheDir, "voice.m4a")
    private val _level = MutableStateFlow(0f); val level: StateFlow<Float> = _level
    var recording = false; private set
    /** Whisper invents words on silence ("Thank you."), so a recording with no speech is never sent. */
    private var heard = false

    /** Starts recording. [onAutoStop] runs (on the main thread) when you stop talking or after [maxMs]. */
    fun start(scope: CoroutineScope, onAutoStop: () -> Unit, maxMs: Long = 60_000): Boolean {
        stopQuietly()
        val r = (if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder())
        val ok = runCatching {
            r.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(16_000); r.setAudioChannels(1); r.setAudioEncodingBitRate(32_000)
            r.setOutputFile(file.absolutePath)
            r.prepare(); r.start()
        }.isSuccess
        if (!ok) { runCatching { r.release() }; return false }
        rec = r; recording = true; heard = false
        val started = System.currentTimeMillis()
        meter = scope.launch(Dispatchers.Main) {
            var spoke = false; var quietSince = 0L
            while (isActive && recording) {
                val amp = runCatching { r.maxAmplitude }.getOrDefault(0)
                val lv = (amp / 12_000f).coerceIn(0f, 1f); _level.value = lv
                val now = System.currentTimeMillis()
                if (lv > SPEECH) { spoke = true; heard = true; quietSince = 0L } else if (spoke) { if (quietSince == 0L) quietSince = now; if (now - quietSince > PAUSE_MS) { onAutoStop(); break } }
                if (now - started > maxMs || (!spoke && now - started > NO_SPEECH_MS)) { onAutoStop(); break }
                delay(70)
            }
        }
        return true
    }

    /** Stops and returns the recording, or null if it held no speech. */
    fun stop(): File? {
        val r = rec ?: return null
        recording = false; meter?.cancel(); _level.value = 0f; rec = null
        val ok = runCatching { r.stop() }.isSuccess // stop() throws if nothing was captured
        runCatching { r.release() }
        return file.takeIf { ok && heard && it.length() > 1_500 }
    }

    fun stopQuietly() { stop(); runCatching { file.delete() } }

    companion object { const val SPEECH = 0.08f; const val PAUSE_MS = 1_600L; const val NO_SPEECH_MS = 8_000L }
}
