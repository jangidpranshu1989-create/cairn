package app.kairo.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Passwords and OTPs, kept away from the model (Section 6). Credentials are encrypted with AES-256-GCM under a key
 * that lives in the Android Keystore and never leaves it. The agent only ever sees a handle like `cred_blinkit`;
 * the tool executor resolves the handle and types the value straight into the Cairn browser's page.
 * OTPs are held in memory for a few minutes only, never written to disk.
 */
/** What the agent needs from the vault (lets tests use an in-memory one). */
interface VaultApi {
    fun has(handle: String): Boolean
    fun resolve(ref: String): String?
    fun secretValues(): List<String>
    fun putOtp(code: String): String
    fun dropOtp(h: String)
}

class Vault(private val file: File) : VaultApi {
    private val alias = "kairo_vault_v1"
    private val otps = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return g.generateKey()
    }
    private fun enc(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(c.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }
    private fun dec(s: String): String {
        val (iv, ct) = s.split(':', limit = 2)
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        return String(c.doFinal(Base64.decode(ct, Base64.NO_WRAP)))
    }
    private fun all(): JSONObject = runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() }
    @Synchronized private fun save(j: JSONObject) { file.parentFile?.mkdirs(); file.writeText(j.toString()) }

    /** Saves a login for [site]; returns its handle. */
    @Synchronized fun putLogin(site: String, user: String, pass: String): String {
        val h = handleFor(site)
        save(all().put(h, JSONObject().put("site", site).put("u", enc(user)).put("p", enc(pass)).put("at", System.currentTimeMillis())))
        return h
    }
    override fun has(handle: String) = all().has(handle)
    fun sites(): List<Pair<String, Long>> = all().let { j -> j.keys().asSequence().map { j.getJSONObject(it).optString("site") to j.getJSONObject(it).optLong("at") }.toList() }
    @Synchronized fun remove(site: String) { val j = all(); j.remove(handleFor(site)); save(j) }

    /** Resolves `cred_x.user` / `cred_x.pass` / `otp_x`. Only the tool executor calls this, never the prompt builder. */
    override fun resolve(ref: String): String? {
        if (ref.startsWith("otp_")) return otps[ref]?.takeIf { System.currentTimeMillis() - it.second < 5 * 60_000 }?.first
        val h = ref.substringBefore('.'); val field = ref.substringAfter('.', "pass")
        val e = all().optJSONObject(h) ?: return null
        return runCatching { dec(e.getString(if (field == "user") "u" else "p")) }.getOrNull()
    }
    /** Every secret value currently in the vault, for SecretScan (so they're redacted if a page echoes them). */
    override fun secretValues(): List<String> = all().let { j -> j.keys().asSequence().flatMap { k -> listOfNotNull(resolve("$k.user"), resolve("$k.pass")).asSequence() }.toList() } + otps.values.map { it.first }

    override fun putOtp(code: String): String { val h = "otp_" + Store.id().take(6); otps[h] = code to System.currentTimeMillis(); return h }
    override fun dropOtp(h: String) { otps.remove(h) }
    @Synchronized fun wipe() { file.delete(); otps.clear(); runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias) } }

    companion object {
        fun handleFor(site: String) = "cred_" + site.lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.").substringBefore('/').substringBefore('.').replace(Regex("[^a-z0-9]"), "")
    }
}
