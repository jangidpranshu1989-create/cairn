package app.cairn.chat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.media.AudioAttributes
import android.media.MediaPlayer
import app.cairn.chat.ChatApp
import app.cairn.chat.data.Api
import app.cairn.chat.data.Chat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/**
 * Natural voice from ElevenLabs (through Cairn Cloud). Sentences are fetched in parallel as soon as they are queued
 * and played one after another, so speech starts quickly and has no gaps. Falls back to the phone's voice when the
 * server has no ElevenLabs key or a request fails.
 */
object NaturalVoice {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var gen = 0
    private var tail: Job? = null
    private val pending = mutableListOf<Job>()
    private var player: MediaPlayer? = null
    private var failures = 0
    private var file = 0

    private var failedAt = 0L

    /** Cloud voice is on (ElevenLabs or Google through Cairn Cloud). After 3 failures in a row it rests for a minute,
     *  using the phone's voice meanwhile, then tries again — one bad minute never turns it off for the whole session. */
    val enabled: Boolean get() {
        if (failures >= 3 && System.currentTimeMillis() - failedAt > 60_000) failures = 0
        val tts = Chat.status?.optString("tts")
        return (tts == null || tts.isNotBlank()) && failures < 3
    }

    /** Word-by-word captions: the sentence being spoken right now and how far into it the voice is (0..1). */
    var nowText by androidx.compose.runtime.mutableStateOf("")
    var progress by androidx.compose.runtime.mutableFloatStateOf(0f)

    /** Queues [text]. [onStart] runs when its audio starts, [onDone] when it finishes, [onFail] if it couldn't be spoken. */
    fun enqueue(text: String, onStart: () -> Unit = {}, onDone: () -> Unit = {}, onFail: () -> Unit = {}, lang: String? = null) {
        val my = gen
        // One quick retry before giving up on a sentence: most failures are a single dropped request.
        val fetch: Deferred<ByteArray?> = scope.async(Dispatchers.IO) {
            runCatching { Api.tts(text, lang) }.getOrNull() ?: run { kotlinx.coroutines.delay(350); runCatching { Api.tts(text, lang) }.getOrNull() }
        }
        val prev = tail
        val job = scope.launch {
            prev?.join()
            if (my != gen) return@launch
            val bytes = fetch.await()
            if (my != gen) return@launch
            if (bytes == null) { failures++; failedAt = System.currentTimeMillis(); onFail(); return@launch }
            failures = 0
            onStart()
            nowText = text; progress = 0f
            play(bytes)
            if (my == gen) { progress = 1f; onDone() }
        }
        pending += fetch; pending += job
        tail = job
    }

    /** Stops speaking and drops everything queued. */
    fun stop() {
        gen++
        pending.forEach { it.cancel() }; pending.clear(); tail = null
        runCatching { player?.stop() }; runCatching { player?.release() }; player = null
        nowText = ""; progress = 0f
    }

    val speaking: Boolean get() = player != null

    private suspend fun play(bytes: ByteArray) {
        val f = withContext(Dispatchers.IO) {
            File(ChatApp.instance.cacheDir, "voice_${file++ % 8}.mp3").also { it.writeBytes(bytes) }
        }
        suspendCancellableCoroutine { cont ->
            val mp = MediaPlayer()
            player = mp
            fun finish() { if (player === mp) player = null; runCatching { mp.release() }; if (cont.isActive) cont.resume(Unit) }
            runCatching {
                mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                mp.setDataSource(f.absolutePath)
                mp.setOnCompletionListener { finish() }
                mp.setOnErrorListener { _, _, _ -> finish(); true }
                mp.setOnPreparedListener {
                    it.start()
                    // Drive the captions from the real playback position.
                    scope.launch { while (player === mp) { runCatching { if (mp.duration > 0) progress = (mp.currentPosition.toFloat() / mp.duration).coerceIn(0f, 1f) }; kotlinx.coroutines.delay(60) } }
                }
                mp.prepareAsync()
            }.onFailure { finish() }
            cont.invokeOnCancellation { scope.launch { if (player === mp) player = null; runCatching { mp.stop() }; runCatching { mp.release() } } }
        }
    }

    /** Splits text into sentence groups of up to ~[max] characters (for read-aloud). */
    fun chunks(text: String, max: Int = 420): List<String> {
        val parts = text.split(Regex("(?<=[.!?।])\\s+|\\n+")).map { it.trim() }.filter { it.isNotBlank() }
        val out = mutableListOf<String>(); val sb = StringBuilder()
        for (p in parts) {
            if (sb.isNotEmpty() && sb.length + p.length + 1 > max) { out += sb.toString(); sb.clear() }
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(p)
        }
        if (sb.isNotEmpty()) out += sb.toString()
        return out
    }
}
