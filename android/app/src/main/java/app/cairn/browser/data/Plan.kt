package app.cairn.browser.data

import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.cairn.browser.browser.Browser
import app.cairn.browser.ui.Support
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cairn Pro. Browsing, Cairn Search, translation, reader, downloads and every other browser feature are always free.
 * Only the AI agent is metered: free users get a few agent tasks and AI chats per day; Pro removes the limit
 * (with a generous fair-use cap so one device can't run up the AI bill).
 */
object Plan {
    data class Tier(val id: String, val name: String, val price: Int, val days: Int, val note: String)

    val tiers = listOf(
        Tier("monthly", "Monthly", 199, 30, "₹199 / month"),
        Tier("halfyear", "6 months", 999, 182, "₹166 / month · save 16%"),
        Tier("annual", "Annual", 1799, 365, "₹150 / month · save 25%"),
    )
    fun tier(id: String?) = tiers.firstOrNull { it.id == id }

    const val FREE_TASKS = 5      // browser agent tasks per day (it clicks, fills and shops for you)
    const val FREE_CHATS = 25     // AI answers, summaries, mind maps and circle-to-search per day
    const val PRO_TASKS = 200     // fair use
    const val PRO_CHATS = 1000

    /** Bumped whenever plan or usage changes so Compose screens refresh. */
    var version by mutableStateOf(0)
        private set

    val until: Long get() = Prefs.planUntilS.toLongOrNull() ?: 0L
    val isPro: Boolean get() { version; return until > System.currentTimeMillis() }
    val current: Tier? get() = if (isPro) tier(Prefs.planIdS) else null
    fun untilLabel(): String = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(until))

    // ---------------- Usage ----------------
    private fun today() = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
    private fun usage(): JSONObject = runCatching { JSONObject(Prefs.usageJson) }.getOrDefault(JSONObject()).let { if (it.optString("d") != today()) JSONObject().put("d", today()) else it }
    fun used(kind: String): Int { version; return usage().optInt(kind) }
    fun limit(kind: String) = if (kind == "task") (if (isPro) PRO_TASKS else FREE_TASKS) else (if (isPro) PRO_CHATS else FREE_CHATS)
    fun left(kind: String) = (limit(kind) - used(kind)).coerceAtLeast(0)

    /**
     * Counts one AI use. Returns null when allowed, otherwise a message explaining the limit (in Hinglish/English) —
     * the caller shows it and the upgrade screen. kind = "task" (browser agent) or "chat" (AI answers).
     */
    fun use(kind: String): String? {
        val u = usage(); val n = u.optInt(kind)
        if (n >= limit(kind)) {
            return if (isPro) "You've reached today's fair-use limit (${limit(kind)} ${if (kind == "task") "agent tasks" else "AI answers"}). It resets at midnight."
            else "You've used today's ${limit(kind)} free ${if (kind == "task") "agent tasks" else "AI answers"}. Browsing stays free. Get **Cairn Pro** (from ₹199/month) for unlimited agent use, or come back tomorrow.\n\nAaj ki free limit khatam ho gayi. Browsing free hai; unlimited agent ke liye Cairn Pro lein.\n\n[Get Cairn Pro: Monthly ₹199 · 6 months ₹999 · Annual ₹1,799](cairn://pro)"
        }
        u.put(kind, n + 1); Prefs.usageJson = u.toString(); version++
        return null
    }

    // ---------------- Activation ----------------
    fun activate(t: Tier, ref: String) {
        val start = maxOf(System.currentTimeMillis(), until)   // renewing early adds to the remaining time
        Prefs.planIdS = t.id; Prefs.planUntilS = (start + t.days * 86_400_000L).toString(); Prefs.planRefS = ref
        version++
        claim(t, ref)
    }

    /** The plan being paid for while the UPI app is open, and whether to ask for the UTR afterwards. */
    var paying by mutableStateOf<Tier?>(null)
    var askUtr by mutableStateOf<Tier?>(null)
    private var txnRef = ""

    fun pay(t: Tier) {
        val act = Browser.activity
        if (Support.upiId.isBlank()) { act.toast("UPI is not set up yet"); return }
        txnRef = "CAIRN" + System.currentTimeMillis()
        val i = Intent(Intent.ACTION_VIEW, Support.upiLink(t.price, "Cairn Pro ${t.name}", txnRef))
        val apps = runCatching { act.packageManager.queryIntentActivities(i, 0) }.getOrDefault(emptyList())
        if (apps.isEmpty()) {
            app.cairn.browser.ui.copyText(act, "UPI ID", Support.upiId)
            act.toast("No UPI app found. UPI ID copied: pay ₹${t.price} to ${Support.upiId}, then enter the reference number")
            askUtr = t; return
        }
        paying = t
        runCatching { act.upiLauncher.launch(Intent.createChooser(i, "Pay ₹${t.price} with")) }.onFailure { paying = null; act.toast("Couldn't open a UPI app") }
    }

    /** Parses the UPI app's reply. SUCCESS activates Pro; no reply (common with some apps) asks for the UTR. */
    fun onUpiResult(code: Int, data: Intent?) {
        val t = paying ?: return; paying = null
        val raw = data?.getStringExtra("response") ?: data?.extras?.keySet()?.joinToString("&") { k -> "$k=${data.extras?.get(k)}" }.orEmpty()
        val kv = raw.split('&').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].lowercase() to it[1] } }.toMap()
        val status = (kv["status"] ?: "").uppercase()
        val ref = kv["approvalrefno"]?.takeIf { it.isNotBlank() && it != "null" } ?: kv["txnid"]?.takeIf { it.isNotBlank() && it != "null" } ?: txnRef
        when {
            status == "SUCCESS" -> { activate(t, ref); Browser.activity.toast("Cairn Pro is active until ${untilLabel()}. Thank you!") }
            status == "FAILURE" || status == "FAILED" -> Browser.activity.toast("Payment failed or was cancelled. No money was taken.")
            else -> askUtr = t   // SUBMITTED / PENDING / no reply: let the user confirm with the UPI reference number
        }
    }

    /** Manual confirmation with the 12-digit UPI reference (UTR) shown in the payment app. */
    fun confirmUtr(t: Tier, utr: String): Boolean {
        val u = utr.filter { it.isLetterOrDigit() }
        if (u.length !in 10..22) return false
        activate(t, "UTR:$u"); askUtr = null
        Browser.activity.toast("Cairn Pro is active until ${untilLabel()}. We'll match your payment ($u).")
        return true
    }

    /** Sends the payment record to Cairn Cloud so the team can match it with the UPI statement. Best effort. */
    private fun claim(t: Tier, ref: String) {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching {
                val body = JSONObject().put("plan", t.id).put("amount", t.price).put("ref", ref).put("until", until)
                    .put("device", Prefs.deviceId ?: "").put("email", Prefs.userEmail).put("app", app.cairn.browser.BuildConfig.VERSION_NAME)
                Api.http.newCall(Request.Builder().url(Api.ep("/public/payment")).post(body.toString().toRequestBody("application/json".toMediaType())).build()).execute().close()
            }
        }
    }
}
