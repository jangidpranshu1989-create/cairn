package app.cairn.chat.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.cairn.chat.BuildConfig
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AES-256-GCM with a non-exportable Android Keystore key. Session tokens are only ever stored encrypted. */
private object Sealed {
    private const val ALIAS = "cairn_chat_tokens_v1"
    private val ks: KeyStore by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }
    private fun key(): SecretKey {
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return gen.generateKey()
    }
    fun seal(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }
    fun open(enc: String?): String? = try {
        if (enc.isNullOrEmpty()) null else {
            val b = Base64.decode(enc, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12))
            String(c.doFinal(b, 12, b.size - 12))
        }
    } catch (_: Exception) { null }
}

/** Who is using the app: nobody yet, a guest (anonymous device token) or a Cairn Account. */
enum class Mode { NONE, GUEST, ACCOUNT }

object Store {
    private lateinit var sp: SharedPreferences
    fun init(c: Context) {
        sp = c.getSharedPreferences("cairn_chat", Context.MODE_PRIVATE)
        // The old server host (cairn-cloud.onrender.com) is suspended: forget it and its sessions so the app uses the live server.
        val saved = sp.getString("server", null)
        if (saved != null && Regex("""pplx\.app|//cairn-cloud\.onrender\.com(/|$)""").containsMatchIn(saved)) {
            sp.edit().remove("server").remove("at").remove("rt").remove("guest").remove("user").apply()
        }
        mode = compute(); theme = sp.getString("theme", "system") ?: "system" }

    private fun secret(k: String): String? = Sealed.open(sp.getString(k, null))
    private fun putSecret(k: String, v: String?) = sp.edit().apply { if (v == null) remove(k) else putString(k, Sealed.seal(v)) }.apply()

    var server: String
        get() = sp.getString("server", null) ?: BuildConfig.DEFAULT_SERVER
        set(v) = sp.edit().putString("server", v.trimEnd('/')).apply()

    var accessToken: String? get() = secret("at"); set(v) = putSecret("at", v)
    var refreshToken: String? get() = secret("rt"); set(v) { putSecret("rt", v); mode = compute() }
    var guestToken: String? get() = secret("guest"); set(v) { putSecret("guest", v); mode = compute() }
    var userJson: String? get() = sp.getString("user", null); set(v) { sp.edit().putString("user", v).apply(); user = v?.let { runCatching { JSONObject(it) }.getOrNull() } }

    /** Observable for the UI. */
    var mode by mutableStateOf(Mode.NONE); private set
    var user by mutableStateOf<JSONObject?>(null); private set
    var theme by mutableStateOf("system")
    fun setThemePref(t: String) { theme = t; sp.edit().putString("theme", t).apply() }
    /** Notify when an answer finishes while the app is in the background. */
    var notifyReplies: Boolean
        get() = sp.getBoolean("notify", true)
        set(v) { sp.edit().putBoolean("notify", v).apply() }
    var askedNotify: Boolean
        get() = sp.getBoolean("askedNotify", false)
        set(v) { sp.edit().putBoolean("askedNotify", v).apply() }
    /** The newest answer, for the "Last reply" home-screen widget: title, preview, thread id. */
    var lastReply: Triple<String, String, String>?
        get() = sp.getString("lastReply", null)?.let { runCatching { JSONObject(it) }.getOrNull() }?.let { Triple(it.optString("title"), it.optString("text"), it.optString("thread")) }
        set(v) { sp.edit().apply { if (v == null) remove("lastReply") else putString("lastReply", JSONObject().put("title", v.first).put("text", v.second).put("thread", v.third).toString()) }.apply() }

    private fun compute(): Mode {
        if (user == null) user = sp.getString("user", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        return when { secret("rt") != null -> Mode.ACCOUNT; secret("guest") != null -> Mode.GUEST; else -> Mode.NONE }
    }
    val signedIn get() = mode == Mode.ACCOUNT

    fun firstName(): String = user?.optString("name").orEmpty().trim().split(Regex("\\s+")).firstOrNull().orEmpty()

    fun signOut() {
        accessToken = null; refreshToken = null; userJson = null
        sp.edit().remove("lastThread").apply()
        mode = compute()
    }
    var lastThread: String? get() = sp.getString("lastThread", null); set(v) = sp.edit().putString("lastThread", v).apply()
}
