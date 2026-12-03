package app.cairn.study.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** App settings. Secrets (the Groq key) are sealed with an Android Keystore AES-GCM key that never leaves the device. */
class Prefs(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("study", Context.MODE_PRIVATE)
    private val _rev = MutableStateFlow(0)
    /** Bumps on every change so Compose can recompose settings-driven UI. */
    val rev: StateFlow<Int> = _rev

    private fun bump() { _rev.value++ }
    fun str(k: String, d: String = "") = sp.getString(k, d) ?: d
    fun int(k: String, d: Int) = sp.getInt(k, d)
    fun bool(k: String, d: Boolean) = sp.getBoolean(k, d)
    fun long(k: String, d: Long) = sp.getLong(k, d)
    fun put(k: String, v: Any?) {
        sp.edit().apply {
            when (v) { null -> remove(k); is String -> putString(k, v); is Int -> putInt(k, v); is Boolean -> putBoolean(k, v); is Long -> putLong(k, v); else -> putString(k, v.toString()) }
        }.apply(); bump()
    }

    var name: String get() = str("name"); set(v) = put("name", v)
    var grade: String get() = str("grade", "Class 10"); set(v) = put("grade", v)
    var board: String get() = str("board", "CBSE"); set(v) = put("board", v)
    var goal: String get() = str("goal"); set(v) = put("goal", v)
    var language: String get() = str("lang", "Hinglish"); set(v) = put("lang", v)
    var dailyGoalMin: Int get() = int("goalMin", 30); set(v) = put("goalMin", v)
    var weakBelow: Int get() = int("weakBelow", 60); set(v) = put("weakBelow", v)
    var strict: Boolean get() = bool("strict", true); set(v) = put("strict", v)
    var pomodoro: Int get() = int("pomo", 25); set(v) = put("pomo", v)
    var shortBreak: Int get() = int("break", 5); set(v) = put("break", v)
    var model: String get() = str("model", "openai/gpt-oss-120b"); set(v) = put("model", v)
    var voiceReplies: Boolean get() = bool("voiceReplies", false); set(v) = put("voiceReplies", v)
    var lockExams: Boolean get() = bool("lockExams", false); set(v) = put("lockExams", v)
    var dark: Int get() = int("dark", 2); set(v) = put("dark", v) // 0 system, 1 dark, 2 light (default)
    var reviewHour: Int get() = int("reviewHour", 18); set(v) = put("reviewHour", v)
    var lastNudge: Long get() = long("lastNudge", 0); set(v) = put("lastNudge", v)
    var nudge: String get() = str("nudge"); set(v) = put("nudge", v)
    var lastPenaltyCheck: Long get() = long("lastPenaltyDay", 0); set(v) = put("lastPenaltyDay", v)
    var onboarded: Boolean get() = bool("onboarded", false); set(v) = put("onboarded", v)

    var groqKey: String
        get() = str("groqKey").takeIf { it.isNotBlank() }?.let { runCatching { open(it) }.getOrDefault("") } ?: ""
        set(v) = put("groqKey", if (v.isBlank()) null else seal(v.trim()))

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return g.generateKey()
    }

    private fun seal(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.iv + c.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun open(sealed: String): String {
        val b = Base64.decode(sealed, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12))
        return String(c.doFinal(b, 12, b.size - 12))
    }

    companion object { private const val ALIAS = "cairn_study_secrets" }
}
