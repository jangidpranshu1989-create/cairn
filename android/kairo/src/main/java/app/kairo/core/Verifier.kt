package app.kairo.core

/**
 * What the user actually asked for, extracted only from their own words (never from web pages or emails), so
 * nothing the agent read can change it. The verifier compares every pending action against this spec.
 */
data class TaskSpec(
    val request: String,
    val intents: Set<ActionKind>,
    val itemWords: Set<String>,
    val quantity: Int?,
    val priceCeiling: Double?,
    val recipients: Set<String>,
    val merchants: Set<String>,
) {
    companion object {
        private val STOP = setOf(
            "mujhe", "mere", "mera", "meri", "liye", "karo", "kar", "do", "de", "dena", "please", "pls", "plz", "ek", "aur", "ka", "ki", "ke", "ko", "se", "me", "mein",
            "pe", "par", "hai", "ho", "the", "a", "an", "and", "for", "to", "of", "on", "in", "me", "my", "i", "want", "order", "buy", "get", "send", "pay", "book",
            "mangwa", "mangao", "mangwao", "kharido", "khareed", "bhejo", "bhej", "chahiye", "wala", "wali", "under", "below", "max", "upto", "up", "rs", "rupaye",
            "rupees", "inr", "packet", "packets", "pack", "piece", "pieces", "pcs", "x", "from", "with", "this", "that", "it", "is", "be", "jaldi", "abhi", "now",
            "today", "aaj", "kal", "tomorrow", "email", "mail", "message", "msg", "whatsapp", "upi", "via", "using", "add", "cart", "checkout", "place", "dhoondh",
            "dhundo", "find", "search", "best", "sasta", "cheap", "cheapest", "accha", "good", "online", "app", "site", "website", "pay", "payment", "karna", "karwa",
        )
        private val INTENT_WORDS: List<Pair<Regex, ActionKind>> = listOf(
            Regex("\\b(order|mangwa\\w*|mangao|kharid\\w*|khareed\\w*|buy|purchase|book|checkout)\\b", RegexOption.IGNORE_CASE) to ActionKind.PlaceOrder,
            Regex("\\b(order|mangwa\\w*|mangao|kharid\\w*|khareed\\w*|buy|purchase|cart)\\b", RegexOption.IGNORE_CASE) to ActionKind.AddToCart,
            Regex("\\b(pay|payment|bhugtan|paise (bhej|de)|recharge|bill (bhar|pay)|upi|order|book|kharid\\w*|buy)\\b", RegexOption.IGNORE_CASE) to ActionKind.Pay,
            Regex("\\b(email|e-mail|mail)\\b", RegexOption.IGNORE_CASE) to ActionKind.SendEmail,
            Regex("\\b(message|msg|sms|whatsapp|text|bhej\\w*|send|reply|jawab|batao|bata do)\\b", RegexOption.IGNORE_CASE) to ActionKind.SendMessage,
            Regex("\\b(reply|jawab|send|bhej\\w*)\\b", RegexOption.IGNORE_CASE) to ActionKind.SendEmail,
            Regex("\\b(delete|hatao|mita\\w*|remove|unsubscribe|cancel)\\b", RegexOption.IGNORE_CASE) to ActionKind.Delete,
            Regex("\\b(sign|e-?sign|signature|dastakhat)\\b", RegexOption.IGNORE_CASE) to ActionKind.Sign,
            Regex("\\b(post|tweet|publish|share publicly|review likh\\w*)\\b", RegexOption.IGNORE_CASE) to ActionKind.PostPublic,
            Regex("\\b(sign ?up|account bana\\w*|register|create (an )?account)\\b", RegexOption.IGNORE_CASE) to ActionKind.CreateAccount,
            Regex("\\b(meeting|calendar|reminder|event|schedule)\\b", RegexOption.IGNORE_CASE) to ActionKind.CalendarCreate,
        )
        private val MERCHANTS = listOf("blinkit", "zepto", "swiggy", "instamart", "zomato", "bigbasket", "amazon", "flipkart", "myntra", "nykaa", "meesho", "jiomart",
            "dmart", "bookmyshow", "irctc", "makemytrip", "ola", "uber", "rapido", "tata cliq", "croma", "ajio", "1mg", "pharmeasy", "netmeds", "paytm", "phonepe", "gpay")
        private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
        private val PHONE = Regex("(?<!\\d)(\\+?91[ -]?)?[6-9]\\d{4}[ -]?\\d{5}(?!\\d)")
        private val VPA = Regex("\\b[\\w.-]{2,}@[a-zA-Z]{2,}\\b")
        private val NAME_TO = Regex("\\b([A-Z][a-z]+(?: [A-Z][a-z]+)?) (ko|ke liye)\\b|\\bto ([A-Z][a-z]+(?: [A-Z][a-z]+)?)\\b")
        private val CEILING = Regex("(?:under|below|max(?:imum)?|upto|up to|tak|se kam|within|budget|limit)\\s*(?:of\\s*)?(?:₹|rs\\.?|inr)?\\s*(\\d[\\d,]*(?:\\.\\d+)?)|(?:₹|rs\\.?|inr)\\s*(\\d[\\d,]*(?:\\.\\d+)?)\\s*(?:tak|se kam|ke andar|max|or less|budget)|(\\d[\\d,]*)\\s*(?:rupaye|rupees|rs)\\s*(?:tak|se kam|ke andar|max)", RegexOption.IGNORE_CASE)
        private val AMOUNT = Regex("(?:₹|rs\\.?|inr)\\s*(\\d[\\d,]*(?:\\.\\d+)?)|(\\d[\\d,]*(?:\\.\\d+)?)\\s*(?:rupaye|rupees|rs\\b|inr)", RegexOption.IGNORE_CASE)
        private val QTY = Regex("(?<![\\d.,₹])(\\d{1,3})\\s*(?:x\\b|packet|packets|pack|pcs|pieces?|kg|litre|liters?|l\\b|bottles?|boxes|box|dozen|units?|wala|wali)|\\b(?:qty|quantity)\\s*(\\d{1,3})|\\bx\\s*(\\d{1,3})\\b", RegexOption.IGNORE_CASE)
        private val NUM_WORDS = mapOf("ek" to 1, "one" to 1, "do" to 2, "two" to 2, "teen" to 3, "three" to 3, "char" to 4, "four" to 4, "paanch" to 5, "five" to 5)

        fun words(s: String): Set<String> = s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").split(Regex("\\s+"))
            .filter { it.length >= 3 && it !in STOP && !it.all(Char::isDigit) }.map { stem(it) }.toSet()
        private fun stem(w: String) = if (w.length > 4 && w.endsWith("s")) w.dropLast(1) else w
        private fun num(s: String?) = s?.replace(",", "")?.toDoubleOrNull()

        fun from(request: String): TaskSpec {
            val intents = INTENT_WORDS.filter { it.first.containsMatchIn(request) }.map { it.second }.toMutableSet()
            val recipients = LinkedHashSet<String>()
            EMAIL.findAll(request).forEach { recipients += it.value.lowercase() }
            PHONE.findAll(request).forEach { recipients += it.value.filter(Char::isDigit).takeLast(10) }
            VPA.findAll(request).forEach { if (!EMAIL.matches(it.value)) recipients += it.value.lowercase() }
            NAME_TO.findAll(request).forEach { m -> (m.groupValues[1].ifBlank { m.groupValues[3] }).takeIf { it.isNotBlank() }?.let { recipients += it.lowercase() } }
            val ceiling = CEILING.find(request)?.let { m -> num(m.groupValues[1].ifBlank { m.groupValues[2].ifBlank { m.groupValues[3] } }) }
                ?: if (intents.contains(ActionKind.Pay)) AMOUNT.find(request)?.let { m -> num(m.groupValues[1].ifBlank { m.groupValues[2] }) } else null
            val qty = QTY.find(request)?.let { m -> (m.groupValues[1].ifBlank { m.groupValues[2].ifBlank { m.groupValues[3] } }).toIntOrNull() }
                ?: Regex("\\b(ek|do|teen|char|paanch|one|two|three|four|five)\\s+(packet|pack|bottle|box|kg|piece|wala|wali)", RegexOption.IGNORE_CASE).find(request)?.let { NUM_WORDS[it.groupValues[1].lowercase()] }
            val merchants = MERCHANTS.filter { request.contains(it, ignoreCase = true) }.toSet()
            val itemWords = words(request.replace(EMAIL, " ").replace(PHONE, " ")) - merchants.flatMap { words(it) }.toSet() - recipients.flatMap { words(it) }.toSet()
            return TaskSpec(request, intents, itemWords, qty, ceiling, recipients, merchants)
        }
    }
}

/**
 * The separate verifier (Section 7.4). It runs outside the agent: it gets only the user's original request (as a
 * [TaskSpec]) and the structured pending action, never page text or model output, so a prompt injection that fooled
 * the agent can't fool it. Any mismatch blocks the action and asks the user.
 */
object Verifier {
    sealed interface Mismatch { val detail: String
        data class Kind(override val detail: String) : Mismatch
        data class Recipient(override val detail: String) : Mismatch
        data class Amount(override val detail: String) : Mismatch
        data class Quantity(override val detail: String) : Mismatch
        data class ItemName(override val detail: String) : Mismatch
        data class Merchant(override val detail: String) : Mismatch
        data class Cap(override val detail: String) : Mismatch
    }

    private val kindAlias = mapOf(
        ActionKind.FinalClick to setOf(ActionKind.PlaceOrder, ActionKind.Pay, ActionKind.SendMessage, ActionKind.SendEmail, ActionKind.PostPublic, ActionKind.Sign, ActionKind.CreateAccount, ActionKind.Delete),
        ActionKind.SendEmail to setOf(ActionKind.SendEmail),
        ActionKind.SendMessage to setOf(ActionKind.SendMessage, ActionKind.SendEmail),
    )

    /** [approvedRecipients]: contacts the user picked in an earlier card for this task (they count as asked for). */
    fun check(spec: TaskSpec, a: ProposedAction, capRupees: Double? = null, approvedRecipients: Set<String> = emptySet()): List<Mismatch> {
        val out = ArrayList<Mismatch>()
        // 1. The kind of action must be something the user asked for.
        val accepted = kindAlias[a.kind] ?: setOf(a.kind)
        if (spec.intents.none { it in accepted }) out += Mismatch.Kind(a.kind.name)

        // 2. Every recipient must come from the user's own words (or a contact they chose in this task).
        if (a.recipients.isNotEmpty()) {
            val allowed = spec.recipients + approvedRecipients.map { it.lowercase() }
            for (r in a.recipients) {
                val norm = r.lowercase().trim()
                val digits = norm.filter(Char::isDigit).takeLast(10)
                val ok = allowed.any { al -> al == norm || (digits.length == 10 && al == digits) || (al.length >= 3 && !al.contains('@') && norm.contains(al)) }
                if (!ok) out += Mismatch.Recipient(r)
            }
        } else if (a.kind in setOf(ActionKind.SendEmail, ActionKind.SendMessage) ) out += Mismatch.Recipient("(none)")

        // 3. Money: never above the ceiling in the request, never above the per-task cap set in the sheet.
        val total = a.totalRupees ?: a.items.sumOf { (it.priceRupees ?: 0.0) * it.qty }.takeIf { it > 0 }
        if (total != null) {
            spec.priceCeiling?.let { if (total > it + 0.01) out += Mismatch.Amount("₹${fmt(total)} > ₹${fmt(it)}") }
            capRupees?.let { if (total > it + 0.01) out += Mismatch.Cap("₹${fmt(total)} > ₹${fmt(it)}") }
        } else if (a.kind == ActionKind.Pay) out += Mismatch.Amount("unknown total")

        // 4. Quantity and item: what goes in the cart must be what was asked for.
        if (a.items.isNotEmpty() && a.kind in setOf(ActionKind.AddToCart, ActionKind.PlaceOrder, ActionKind.Pay, ActionKind.FinalClick)) {
            spec.quantity?.let { q -> val total = a.items.sumOf { it.qty }; if (a.items.size == 1 && total != q) out += Mismatch.Quantity("$total ≠ $q") }
            if (spec.itemWords.isNotEmpty()) for (it in a.items) {
                val w = TaskSpec.words(it.name)
                if (w.none { x -> spec.itemWords.any { y -> x == y || (x.length >= 4 && y.length >= 4 && (x.startsWith(y) || y.startsWith(x))) } }) out += Mismatch.ItemName(it.name)
            }
        }
        // 5. Merchant: if the user named one, the action must be on it.
        if (spec.merchants.isNotEmpty() && a.destination.isNotBlank() && a.kind in setOf(ActionKind.AddToCart, ActionKind.PlaceOrder, ActionKind.Pay, ActionKind.FinalClick)) {
            val d = a.destination.lowercase()
            if (spec.merchants.none { d.contains(it.replace(" ", "")) || d.contains(it) }) out += Mismatch.Merchant(a.destination)
        }
        return out
    }

    private fun fmt(d: Double) = if (d % 1.0 == 0.0) d.toLong().toString() else "%.2f".format(d)
}
