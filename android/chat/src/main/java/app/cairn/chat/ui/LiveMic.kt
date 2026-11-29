package app.cairn.chat.ui

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The always-open microphone behind Cairn Live (like Gemini Live): one continuous 16 kHz stream with echo cancelling,
 * an adaptive voice detector that finds where you start and stop talking, and barge-in — speak over Cairn and it stops.
 * Each finished turn is handed over as a small WAV clip for transcription. No beeps, no tapping.
 */
object LiveMic {
    interface Events {
        fun level(l: Float)
        fun speechStart()
        fun utterance(wav: ByteArray)
        fun failed(msg: String)
    }

    private const val RATE = 16_000
    private const val FRAME = 480 // 30 ms

    @Volatile var running = false; private set
    /** True while Cairn is speaking or thinking: a louder, longer sound is needed to count as you interrupting. */
    @Volatile var guarded = false
    @Volatile var paused = false

    private var thread: Thread? = null
    private val main = Handler(Looper.getMainLooper())

    @SuppressLint("MissingPermission")
    fun start(ev: Events) {
        if (running) return
        running = true
        thread = Thread({ loop(ev) }, "cairn-live-mic").apply { priority = Thread.MAX_PRIORITY; start() }
    }

    fun stop() { running = false; thread?.interrupt(); thread = null }

    @SuppressLint("MissingPermission")
    private fun loop(ev: Events) {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = runCatching {
            AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(min, FRAME * 2 * 8))
        }.getOrNull()
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { running = false; main.post { ev.failed("Couldn't open the microphone") }; rec?.release(); return }
        val fx = listOfNotNull(
            if (AcousticEchoCanceler.isAvailable()) runCatching { AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull() else null,
            if (NoiseSuppressor.isAvailable()) runCatching { NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull() else null,
            if (AutomaticGainControl.isAvailable()) runCatching { AutomaticGainControl.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull() else null,
        )
        try { rec.startRecording() } catch (e: Exception) { running = false; main.post { ev.failed("Couldn't open the microphone") }; rec.release(); return }

        val frame = ShortArray(FRAME)
        val pre = ArrayDeque<ShortArray>() // ~300 ms of audio before speech is detected, so first syllables aren't cut
        val speech = ByteArrayOutputStream()
        var floor = 0.004f
        var loudRun = 0; var quietRun = 0; var voiced = 0; var inSpeech = false; var frames = 0
        var shown = 0f
        try {
            while (running) {
                var got = 0
                while (got < FRAME && running) { val n = rec.read(frame, got, FRAME - got); if (n <= 0) break; got += n }
                if (got < FRAME) continue
                var sum = 0.0
                for (s in frame) { val v = s / 32768.0; sum += v * v }
                val rms = sqrt(sum / FRAME).toFloat()
                // Adaptive noise floor: falls fast, rises slowly (so steady talking doesn't become "noise").
                floor = if (rms < floor) floor * 0.9f + rms * 0.1f else floor * 0.997f + rms * 0.003f
                floor = floor.coerceIn(0.0015f, 0.05f)
                val disp = ((rms - floor) / 0.09f).coerceIn(0f, 1f)
                shown = shown * 0.6f + disp * 0.4f
                if (++frames % 2 == 0) { val l = shown; main.post { ev.level(if (paused) 0f else l) } }
                if (paused) { inSpeech = false; loudRun = 0; speech.reset(); pre.clear(); continue }

                val g = guarded
                val startTh = if (g) max(floor * 5.5f, 0.045f) else max(floor * 3.2f, 0.012f)
                val needStart = if (g) 9 else 4 // 270 ms / 120 ms of continuous voice
                val keepTh = max(floor * 2.0f, 0.008f)

                if (!inSpeech) {
                    pre.addLast(frame.copyOf()); while (pre.size > 10) pre.removeFirst()
                    loudRun = if (rms > startTh) loudRun + 1 else 0
                    if (loudRun >= needStart) {
                        inSpeech = true; quietRun = 0; voiced = loudRun; speech.reset()
                        pre.forEach { speech.write(pcm(it)) }; pre.clear()
                        main.post { ev.speechStart() }
                    }
                } else {
                    speech.write(pcm(frame))
                    if (rms > keepTh) { quietRun = 0; voiced++ } else quietRun++
                    val long = speech.size() > RATE * 2 * 45 // 45 s cap
                    if (quietRun >= 26 || long) { // ~780 ms of quiet ends your turn
                        inSpeech = false; loudRun = 0
                        val bytes = speech.toByteArray(); speech.reset()
                        if (voiced >= 10) { val wav = wav(bytes); main.post { ev.utterance(wav) } }
                    }
                }
            }
        } finally {
            runCatching { rec.stop() }; rec.release(); fx.forEach { runCatching { it.release() } }
        }
    }

    private fun pcm(f: ShortArray): ByteArray = ByteBuffer.allocate(f.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply { asShortBuffer().put(f) }.array()

    private fun wav(pcm: ByteArray): ByteArray {
        val b = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(pcm.size).put(pcm)
        return b.array()
    }
}
