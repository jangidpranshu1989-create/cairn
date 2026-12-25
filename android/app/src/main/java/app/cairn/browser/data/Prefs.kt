package app.cairn.browser.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import app.cairn.browser.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

data class SavedFile(val id: String, val name: String, val path: String, val uri: String, val size: Long, val at: Long)

/**
 * App preferences. Every setting is backed by Compose state, so screens that read a value
 * recompose automatically when it changes. Secrets (tokens, API keys) are AES-GCM encrypted
 * with a non-exportable Android Keystore key.
 */
object Prefs {
    private lateinit var p: SharedPreferences
    fun init(ctx: Context) { p = ctx.getSharedPreferences("cairn", Context.MODE_PRIVATE) }
    /** Used by JVM screenshot tests, where the platform SharedPreferences is a stub. */
    fun initWith(prefs: SharedPreferences) { p = prefs }

    private fun str(key: String, def: String) = object : ReadWriteProperty<Any?, String> {
        val s by lazy { mutableStateOf(p.getString(key, def) ?: def) }
        override fun getValue(thisRef: Any?, property: KProperty<*>) = s.value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) { s.value = value; p.edit().putString(key, value).apply() }
    }
    private fun bool(key: String, def: Boolean) = object : ReadWriteProperty<Any?, Boolean> {
        val s by lazy { mutableStateOf(p.getBoolean(key, def)) }
        override fun getValue(thisRef: Any?, property: KProperty<*>) = s.value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) { s.value = value; p.edit().putBoolean(key, value).apply() }
    }
    private fun int(key: String, def: Int) = object : ReadWriteProperty<Any?, Int> {
        val s by lazy { mutableStateOf(p.getInt(key, def)) }
        override fun getValue(thisRef: Any?, property: KProperty<*>) = s.value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) { s.value = value; p.edit().putInt(key, value).apply() }
    }
    private fun long(key: String, def: Long) = object : ReadWriteProperty<Any?, Long> {
        val s by lazy { mutableStateOf(p.getLong(key, def)) }
        override fun getValue(thisRef: Any?, property: KProperty<*>) = s.value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Long) { s.value = value; p.edit().putLong(key, value).apply() }
    }
    private fun secret(key: String) = object : ReadWriteProperty<Any?, String> {
        val s by lazy { mutableStateOf(runCatching { SecureStore.decrypt(p.getString(key, null)) }.getOrNull() ?: "") }
        override fun getValue(thisRef: Any?, property: KProperty<*>) = s.value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) {
            s.value = value; p.edit().putString(key, value.takeIf { it.isNotEmpty() }?.let { runCatching { SecureStore.encrypt(it) }.getOrNull() }).apply()
        }
    }

    // ---- Experience ----
    var haptics by bool("haptics", true)
    var memory by bool("memory", true)                  // on-device "Recall" index of pages you read
    var keepSignedIn by bool("keepSignedIn", true)      // keep site logins (cookies) across restarts
    var agentLivePreview by bool("agentPip", true)      // floating live view while the agent works in the background
    var autoOffers by bool("autoOffers", true)          // look for coupons and bank offers at checkout
    var autofillProfile by bool("autofillProfile", true)
    /** Encrypted JSON: {first,last,email,phone,line1,line2,city,state,pin,country}. */
    var profileJson by secret("profile")
    /** Encrypted JSON array of the user's cards as bank + network + type only (never numbers): [{bank,network,type}]. */
    var cardsJson by secret("cards")
    var tracksJson by str("tracks", "[]")               // price-drop / back-in-stock trackers

    // ---- Browser ----
    var theme by str("theme", "system")                 // system | dark | light
    var searchEngine by str("searchEngineV3", "cairn") // see Search.engines — Cairn Search is the default (no Google services anywhere in Cairn)
    var searchAnswers by bool("searchAnswers", true) // AI answer with sources on Cairn Search
    var searchSuggestions by bool("searchSuggestions", true)
    var shield by bool("shield", true)                   // ad & tracker blocking
    var shieldTotal by long("shieldTotal", 0)
    var homeAgent by bool("homeAgent", true)
    var blockThirdPartyCookies by bool("block3pCookies", false)   // off by default: blocking broke bank 3-D Secure, UPI and "Sign in with Google" frames; Shield already blocks tracker hosts
    var doNotTrack by bool("dnt", true)
    var usageStats by bool("usageStats", true)            // anonymous counts only, see Telemetry
    var telemetryId by str("telemetryId", "")
    var javascript by bool("javascript", true)
    var popups by bool("popups", false)                  // allow sites to open windows without a tap
    var desktopDefault by bool("desktopDefault", false)
    var textZoom by int("textZoom", 100)
    var darkPages by bool("darkPages", false)            // algorithmic darkening of web content
    var saveHistory by bool("saveHistory", true)
    var restoreTabs by bool("restoreTabs", true)
    var autoCloseTabsDays by int("autoCloseTabsDays", 14)     // close tabs unused for this many days (0 = never)
    var closeDuplicateTabs by bool("closeDuplicateTabs", true) // the same page open twice → keep the newest
    var lastTidyAt by long("lastTidyAt", 0L)
    var autoClosedJson by str("autoClosedTabs", "[]")
    var httpsUpgrade by bool("httpsUpgrade", true)
    var compactBar by bool("compactBar", true)           // shrink the address bar while scrolling
    var pullToRefresh by bool("pullToRefresh", true)     // pull down at the very top of a page to reload
    var openLinksInBackground by bool("bgLinks", false)
    var onboarded by bool("onboarded", false)
    /** First-launch setup (name, delivery address, account) finished or skipped. Shown once, also to people updating. */
    var setupDone by bool("setupDone", false)
    /** What Cairn calls you when you haven't signed in to an account. */
    var nick by str("nick", "")
    var tabsJson by str("tabs", "[]")

    // ---- AI & agent ----
    var aiMode by str("aiModeV2", "builtin")             // builtin (keys shipped with Cairn) | cloud (Cairn account) | byok
    var groqKey by secret("groqKey")
    var nvidiaKey by secret("nvidiaKey")
    var preferredProvider by str("preferredProvider", "groq")
    var groqModel by str("groqModel", "openai/gpt-oss-120b")
    var groqFastModel by str("groqFastModel", "openai/gpt-oss-20b")
    var nvidiaModel by str("nvidiaModel", "nvidia/nemotron-3.5-super-vl-120b-a12b")
    var nvidiaFastModel by str("nvidiaFastModel", "nvidia/nemotron-3.5-bolt-e4b")
    // Optional personal AI key (Groq / Gemini / OpenRouter free tiers). Used when Cairn Cloud is unavailable.
    var aiKeyProvider by str("aiKeyProvider", "none")     // none | groq | gemini | openrouter
    var aiKey by secret("aiKeyV1")
    // Several free keys at once: when one hits its rate limit (429) the next one answers immediately.
    var geminiKey by secret("geminiKeyV1")
    var openrouterKey by secret("openrouterKeyV1")
    /** Your keys answer before Cairn Cloud (no cold-start wait). Order of personal providers, comma separated. */
    var ownKeysFirst by bool("ownKeysFirst", true)
    /** Developer tools: lets a computer inspect Cairn's tabs over USB at chrome://inspect. */
    var remoteDebug by bool("remoteDebug", false)
    var providerOrder by str("providerOrder", "groq,nvidia,gemini,openrouter")
    // ---- Agent payments (UPI autopay up to a limit) ----
    var autopay by bool("autopay", false)
    var upiId by secret("upiId")
    // Cairn Pro subscription (stored encrypted) and today's AI usage for the free plan
    var planIdS by secret("planId")
    var planUntilS by secret("planUntil")
    var planRefS by secret("planRef")
    var usageJson by str("aiUsage", "{}")
    var payLimit by int("payLimit", 500)                 // per payment, in rupees
    var payDailyLimit by int("payDailyLimit", 1000)      // all agent payments in a day
    var paySpentDay by str("paySpentDay", "")
    var paySpent by int("paySpent", 0)
    /** Sites you've approved a payment on yourself (fingerprint). Autopay only ever runs on these. */
    var payMerchants by str("payMerchants", "")
    var replyLanguage by str("replyLanguage", "auto")
    var translateTo by str("translateTo", "")              // last language picked in Translate (remembered)
    var shoppingCountry by str("shoppingCountry", "IN")
    var agentMaxSteps by int("agentMaxStepsV2", 45)
    var agentUseProfile by bool("agentUseProfile", true)
    var chatMemory by bool("chatMemory", true)            // the assistant remembers facts the user shares (Settings → AI → Memory)
    var memoryFacts by str("memoryFacts", "[]")
    var savePasswords by bool("savePasswords", true)
    var autofillForms by bool("autofillForms", true)      // offer saved cards and addresses on web forms
    var syncPassphrase by bool("syncPassphrase", false)   // vault key wrapped with a custom passphrase instead of the password
    var cairnPasskeys by bool("cairnPasskeys", true)      // create/use synced Cairn passkeys (falls back to the system)
    var syncOn by bool("syncOn", true)                    // sync bookmarks, history, tabs, passwords, passkeys, settings
    var syncLast by long("syncLast", 0)
    var anonAiToken by secret("anonAi")  // let tasks use your name, email, phone and address
    var agentConfirmEach by bool("agentConfirmEach", false)
    var ttsRate by int("ttsRate", 100)                   // percent
    var ttsVoice by str("ttsVoice", "")

    // ---- Account / companion ----
    var server by str("server", BuildConfig.DEFAULT_SERVER)
    var serverAuto by bool("serverAuto", true)
    var approvalKeySent by bool("approvalKeySent", false)  // this phone's Keystore approval key is registered with the server
    var safeBrowsing by bool("safeBrowsing", true)
    var preloadPages by bool("preloadPages", true)
    var dohMode by str("dohMode", "off")                  // off | cloudflare | google | custom
    var dohUrl by str("dohUrl", "")          // follow the published Cairn server address (server.json) unless set by hand
    var deviceIdS by str("deviceId", "")
    var userJsonS by str("user", "")
    var accessTokenS by secret("at")
    var refreshTokenS by secret("rt")
    var autoSave by bool("autoSave", true)
    var localAccountS by secret("localAccount")          // on-device account: name, email, PBKDF2 password hash
    var localSignedIn by bool("localSignedIn", false)

    var deviceId: String?
        get() = deviceIdS.ifEmpty { null }
        set(v) { deviceIdS = v ?: "" }
    var userJson: String?
        get() = userJsonS.ifEmpty { null }
        set(v) { userJsonS = v ?: "" }
    var accessToken: String?
        get() = accessTokenS.ifEmpty { null }
        set(v) { accessTokenS = v ?: "" }
    var refreshToken: String?
        get() = refreshTokenS.ifEmpty { null }
        set(v) { refreshTokenS = v ?: ""; p.edit().commit() }

    val isSignedIn get() = refreshToken != null
    val isPaired get() = deviceId != null && refreshToken != null
    /** Signed in with any Cairn account — the on-device one or a cloud one. */
    val hasAccount get() = isSignedIn || (localSignedIn && localAccountS.isNotEmpty())
    private val acct get() = userJson ?: localAccountS.takeIf { localSignedIn && it.isNotEmpty() }
    val userName get() = acct?.let { runCatching { JSONObject(it).optString("name").ifEmpty { JSONObject(it).optString("email") } }.getOrNull() } ?: ""
    val userEmail get() = acct?.let { runCatching { JSONObject(it).optString("email") }.getOrNull() } ?: ""
    /** Account name, else the name given during setup. */
    val displayName get() = userName.takeIf { it.isNotBlank() && !it.contains('@') } ?: nick.trim()
    val userPlan get() = acct?.let { runCatching { JSONObject(it).optString("plan", "free") }.getOrNull() } ?: "free"

    fun files(): List<SavedFile> = runCatching {
        val a = JSONArray(p.getString("files", "[]")); (0 until a.length()).map { a.getJSONObject(it) }.map {
            SavedFile(it.getString("id"), it.getString("name"), it.getString("path"), it.getString("uri"), it.optLong("size"), it.getLong("at"))
        }
    }.getOrDefault(emptyList())

    fun addFile(f: SavedFile) {
        val list = (listOf(f) + files().filter { it.id != f.id }).take(100)
        val a = JSONArray(); list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("path", it.path).put("uri", it.uri).put("size", it.size).put("at", it.at)) }
        p.edit().putString("files", a.toString()).apply()
    }

    /** Signs out of the Cairn account (keeps browser settings, history and API keys). */
    fun clearAccount() {
        deviceId = null; userJson = null; accessToken = null; refreshToken = null
        runCatching { app.cairn.browser.vault.Sync.signOut() }
        p.edit().remove("files").apply()
    }
}
