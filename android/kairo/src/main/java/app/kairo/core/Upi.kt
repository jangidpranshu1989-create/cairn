package app.kairo.core

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * UPI intent payments (Section 5): Kairo builds a standard `upi://pay` link and hands it to the user's UPI app. The PIN
 * is typed in that app; Kairo never sees it, never stores card numbers, and never pays more than the per-task cap.
 */
object Upi {
    private val VPA = Regex("^[a-zA-Z0-9.\\-_]{2,256}@[a-zA-Z][a-zA-Z0-9]{1,63}$")
    fun validVpa(v: String) = VPA.matches(v.trim())

    sealed interface Build { data class Ok(val uri: String) : Build; data class Refused(val why: String) : Build }

    fun build(vpa: String, name: String, amount: Double, note: String, txnRef: String, capRupees: Double?): Build {
        if (!validVpa(vpa)) return Build.Refused("invalid_vpa")
        if (amount <= 0.0 || amount > 100_000.0) return Build.Refused("bad_amount")
        if (capRupees != null && amount > capRupees + 0.001) return Build.Refused("over_cap")
        if (!Regex("^[A-Za-z0-9]{6,35}$").matches(txnRef)) return Build.Refused("bad_ref")
        fun e(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        val am = "%.2f".format(java.util.Locale.ROOT, amount)
        return Build.Ok("upi://pay?pa=${e(vpa.trim())}&pn=${e(name.take(50))}&am=$am&cu=INR&tn=${e(note.take(60))}&tr=${e(txnRef)}")
    }

    enum class Status { Success, Submitted, Failure, Cancelled, Unknown }
    data class Result(val status: Status, val txnId: String?, val ref: String?, val code: String?)

    /**
     * Parses the `response` extra UPI apps return (`txnId=..&responseCode=00&Status=SUCCESS&txnRef=..`). Keys vary in
     * case between apps. A missing response means the user backed out. A SUBMITTED status is not success: the brief
     * follows up, and the order is never placed on the strength of it alone.
     */
    fun parse(response: String?, expectedRef: String): Result {
        if (response.isNullOrBlank()) return Result(Status.Cancelled, null, null, null)
        val kv = response.split('&').mapNotNull { p -> val i = p.indexOf('='); if (i <= 0) null else p.substring(0, i).lowercase() to URLDecoder.decode(p.substring(i + 1), "UTF-8") }.toMap()
        val ref = kv["txnref"] ?: kv["tr"]
        val st = (kv["status"] ?: "").uppercase()
        val code = kv["responsecode"]
        val status = when {
            ref != null && ref != expectedRef -> Status.Unknown
            st == "SUCCESS" || st == "S" -> Status.Success
            st == "SUBMITTED" || st == "PENDING" -> Status.Submitted
            st.startsWith("FAIL") || st == "F" -> Status.Failure
            else -> Status.Unknown
        }
        return Result(status, kv["txnid"], ref, code)
    }
}
