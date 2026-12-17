package app.kairo.core

/**
 * Finds secrets before any text reaches the model, the audit log or a push (Section 7.5). Detected values are
 * replaced with a typed placeholder; the original never leaves the device process.
 */
object SecretScan {
    enum class Kind { Aadhaar, Pan, Card, Otp, BankAccount, ApiKey, VaultSecret, UpiPin }
    data class Finding(val kind: Kind, val range: IntRange)

    private val AADHAAR = Regex("(?<![\\d])([2-9]\\d{3})[ -]?(\\d{4})[ -]?(\\d{4})(?![\\d])")
    private val PAN = Regex("\\b([A-Z]{3}[PCHFATBLJG][A-Z]\\d{4}[A-Z])\\b")
    private val CARD = Regex("(?<![\\d])(\\d[ -]?){12,18}\\d(?![\\d])")
    // Two separate patterns: "OTP is 123456" and "123456 is your OTP". As one alternation, the second form could
    // swallow the word OTP after an unrelated number and hide the real code.
    private val OTP_AFTER = Regex("(?i)(otp|one[- ]time (password|code)|verification code|security code|code is|code:|पासवर्ड|ओटीपी)[^\\d]{0,24}(\\d{4,8})(?!\\d)")
    private val OTP_BEFORE = Regex("(?i)(?<!\\d)(\\d{4,8})(?!\\d)[^\\d]{0,12}(is your|is the|hai aapka|aapka)\\s*(otp|verification code|one[- ]time)")
    private val ACCOUNT = Regex("(?i)(a/c|acct|account)\\s*(no\\.?|number|num|#)?\\s*[:.-]?\\s*(?:x+|\\*+)?(\\d{9,18})(?!\\d)")
    private val UPI_PIN = Regex("(?i)(upi ?pin|mpin|atm pin|card pin)\\D{0,12}(\\d{4,6})(?!\\d)")
    private val API_KEYS = listOf(
        Regex("\\bsk-[A-Za-z0-9_-]{20,}"), Regex("\\bAKIA[0-9A-Z]{16}\\b"), Regex("\\bgh[pousr]_[A-Za-z0-9]{30,}"),
        Regex("\\bAIza[0-9A-Za-z_-]{35}\\b"), Regex("\\bxox[abpr]-[A-Za-z0-9-]{10,}"), Regex("\\bgsk_[A-Za-z0-9]{20,}"),
    )

    /** Verhoeff checksum, used by UIDAI for Aadhaar. Cuts false positives on random 12-digit numbers. */
    private val D = arrayOf(intArrayOf(0,1,2,3,4,5,6,7,8,9), intArrayOf(1,2,3,4,0,6,7,8,9,5), intArrayOf(2,3,4,0,1,7,8,9,5,6),
        intArrayOf(3,4,0,1,2,8,9,5,6,7), intArrayOf(4,0,1,2,3,9,5,6,7,8), intArrayOf(5,9,8,7,6,0,4,3,2,1), intArrayOf(6,5,9,8,7,1,0,4,3,2),
        intArrayOf(7,6,5,9,8,2,1,0,4,3), intArrayOf(8,7,6,5,9,3,2,1,0,4), intArrayOf(9,8,7,6,5,4,3,2,1,0))
    private val P = arrayOf(intArrayOf(0,1,2,3,4,5,6,7,8,9), intArrayOf(1,5,7,6,2,8,3,0,9,4), intArrayOf(5,8,0,3,7,9,6,1,4,2),
        intArrayOf(8,9,1,6,0,4,3,5,2,7), intArrayOf(9,4,5,3,1,2,6,8,7,0), intArrayOf(4,2,8,6,5,7,3,9,0,1), intArrayOf(2,7,9,3,8,0,6,4,1,5),
        intArrayOf(7,0,4,6,9,1,3,2,5,8))
    fun verhoeff(num: String): Boolean {
        var c = 0
        num.reversed().forEachIndexed { i, ch -> c = D[c][P[i % 8][ch - '0']] }
        return c == 0
    }
    fun luhn(num: String): Boolean {
        var sum = 0; var alt = false
        for (i in num.indices.reversed()) { var d = num[i] - '0'; if (alt) { d *= 2; if (d > 9) d -= 9 }; sum += d; alt = !alt }
        return num.length in 13..19 && sum % 10 == 0
    }

    fun scan(text: String, vaultSecrets: Collection<String> = emptyList()): List<Finding> {
        val out = ArrayList<Finding>()
        for (s in vaultSecrets) if (s.length >= 4) { var i = text.indexOf(s); while (i >= 0) { out += Finding(Kind.VaultSecret, i until i + s.length); i = text.indexOf(s, i + 1) } }
        UPI_PIN.findAll(text).forEach { m -> m.groups[2]?.let { out += Finding(Kind.UpiPin, it.range) } }
        OTP_AFTER.findAll(text).forEach { m -> m.groups[3]?.let { out += Finding(Kind.Otp, it.range) } }
        OTP_BEFORE.findAll(text).forEach { m -> m.groups[1]?.let { out += Finding(Kind.Otp, it.range) } }
        CARD.findAll(text).forEach { m -> if (luhn(m.value.filter(Char::isDigit))) out += Finding(Kind.Card, m.range) }
        AADHAAR.findAll(text).forEach { m -> val d = m.value.filter(Char::isDigit); if (d.length == 12 && verhoeff(d)) out += Finding(Kind.Aadhaar, m.range) }
        PAN.findAll(text).forEach { out += Finding(Kind.Pan, it.range) }
        ACCOUNT.findAll(text).forEach { m -> m.groups[3]?.let { out += Finding(Kind.BankAccount, it.range) } }
        API_KEYS.forEach { r -> r.findAll(text).forEach { out += Finding(Kind.ApiKey, it.range) } }
        // Keep the earliest, widest finding where ranges overlap.
        val sorted = out.sortedWith(compareBy<Finding> { it.range.first }.thenByDescending { it.range.last })
        val merged = ArrayList<Finding>()
        for (f in sorted) if (merged.isEmpty() || f.range.first > merged.last().range.last) merged += f
        return merged
    }

    fun redact(text: String, vaultSecrets: Collection<String> = emptyList()): String {
        val f = scan(text, vaultSecrets); if (f.isEmpty()) return text
        val sb = StringBuilder(); var at = 0
        for (x in f) { sb.append(text, at, x.range.first).append("[").append(x.kind.name.uppercase()).append("]"); at = x.range.last + 1 }
        return sb.append(text, at, text.length).toString()
    }

    fun containsSecret(text: String, vaultSecrets: Collection<String> = emptyList()) = scan(text, vaultSecrets).isNotEmpty()
}
