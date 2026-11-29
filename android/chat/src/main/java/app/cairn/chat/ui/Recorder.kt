package app.cairn.chat.ui

import android.media.MediaRecorder
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** Voice messages from the composer: AAC (.m4a), with a live level for the waveform. Up to 10 minutes. */
object Recorder {
    var active by mutableStateOf(false)
    var seconds by mutableIntStateOf(0)
    var level by mutableFloatStateOf(0f)
    /** Recent levels, newest last, for the scrolling waveform. */
    val bars = mutableStateListOf<Float>()

    private var rec: MediaRecorder? = null
    private var file: File? = null
    private var ticker: Job? = null
    private var startedAt = 0L

    fun start(act: MainActivity) {
        if (active) return
        Speaker.stop()
        val f = File(act.cacheDir, "voice-${System.currentTimeMillis()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(act) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1); r.setAudioSamplingRate(32_000); r.setAudioEncodingBitRate(64_000)
            r.setMaxDuration(10 * 60 * 1000)
            r.setOutputFile(f.absolutePath)
            r.prepare(); r.start()
        } catch (e: Exception) { runCatching { r.release() }; toast("Couldn't start recording"); return }
        rec = r; file = f; active = true; seconds = 0; level = 0f; bars.clear(); startedAt = System.currentTimeMillis()
        ticker = act.lifecycleScope.launch {
            while (active) {
                val amp = runCatching { rec?.maxAmplitude ?: 0 }.getOrDefault(0)
                val l = (kotlin.math.ln(1f + amp / 600f) / kotlin.math.ln(1f + 32767f / 600f)).coerceIn(0f, 1f)
                level = l; bars += l; while (bars.size > 48) bars.removeAt(0)
                seconds = ((System.currentTimeMillis() - startedAt) / 1000).toInt()
                if (seconds >= 600) { finish(act, false); break }
                delay(80)
            }
        }
    }

    private fun stop(): File? {
        val r = rec ?: return null
        val ok = runCatching { r.stop() }.isSuccess
        runCatching { r.release() }
        rec = null; active = false; ticker?.cancel(); level = 0f
        return if (ok) file else { file?.delete(); null }
    }

    fun cancel() { stop()?.delete() }

    /** Stop and send (or, with [asText], transcribe into the composer). Very short taps are discarded. */
    fun finish(act: MainActivity, asText: Boolean) {
        val secs = ((System.currentTimeMillis() - startedAt) / 1000).toInt()
        val f = stop() ?: return
        if (System.currentTimeMillis() - startedAt < 700) { f.delete(); toast("Hold on a little longer to record"); return }
        act.sendVoiceNote(f, secs.coerceAtLeast(1), asText)
    }
}

