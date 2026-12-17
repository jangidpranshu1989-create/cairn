package app.kairo.core

/**
 * Reads posted notifications (from the NotificationListener, so it's event-based, not polling) and turns the ones
 * that matter into signals. OTP and other secret-bearing notifications are dropped here, before anything is stored.
 */
data class Notif(val pkg: String, val title: String, val text: String, val postedAt: Long)

sealed interface Signal {
    data class Email(val from: String, val subject: String, val snippet: String, val important: Boolean, val needsReply: Boolean, val score: Int) : Signal
    data class Bill(val biller: String, val amountRupees: Double?, val dueText: String?) : Signal
    data class Order(val merchant: String, val status: OrderStatus, val text: String) : Signal
    data class PriceDrop(val source: String, val text: String, val priceRupees: Double?) : Signal
}
enum class OrderStatus { Placed, Shipped, OutForDelivery, Delivered, Delayed, Cancelled }

object NotifParse {
    val EMAIL_APPS = setOf("com.google.android.gm", "com.microsoft.office.outlook", "com.yahoo.mobile.client.android.mail", "ch.protonmail.android", "com.samsung.android.email.provider", "me.bluemail.mail", "com.zoho.mail")
    private val SHOP = mapOf("com.grofers.customerapp" to "Blinkit", "com.zeptoconsumerapp" to "Zepto", "in.swiggy.android" to "Swiggy", "com.application.zomato" to "Zomato",
        "in.amazon.mShop.android.shopping" to "Amazon", "com.flipkart.android" to "Flipkart", "com.myntra.android" to "Myntra", "com.bigbasket.mobileapp" to "BigBasket",
        "com.jio.jiomart" to "JioMart", "com.meesho.supply" to "Meesho")
    private val PAY = mapOf("com.phonepe.app" to "PhonePe", "net.one97.paytm" to "Paytm", "com.google.android.apps.nbu.paisa.user" to "Google Pay", "in.org.npci.upiapp" to "BHIM", "com.dreamplug.androidapp" to "CRED")

    private val IMPORTANT = Regex("(?i)\\b(urgent|asap|important|action required|deadline|interview|offer letter|invoice|payment due|overdue|contract|approval|final notice|kal tak|aaj tak|jaldi)\\b")
    private val ASK = Regex("(?i)(\\?|\\b(can you|could you|please (reply|confirm|share|send)|let me know|kindly|reply|confirm|batao|bata do|bhej do)\\b)")
    private val NOISE = Regex("(?i)\\b(newsletter|unsubscribe|sale|% off|offer ends|promo|deal of the day|webinar|digest|no-?reply)\\b")
    private val BILL = Regex("(?i)\\b(bill|due|statement|emi|premium|recharge|electricity|postpaid|broadband|credit card)\\b.{0,60}\\b(due|pay by|last date|expires?|overdue|generated)\\b|\\b(due|pay by|last date)\\b.{0,40}\\b(bill|emi|statement|premium)\\b")
    private val AMOUNT = Regex("(?:₹|rs\\.?|inr)\\s*([\\d,]+(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE)
    private val DUE = Regex("(?i)(due (on|by|date)?|pay by|last date( is)?)\\s*[:-]?\\s*([0-9]{1,2}[ /.-]?[A-Za-z]{3,9}[ /.-]?[0-9]{0,4}|[0-9]{1,2}[/.-][0-9]{1,2}([/.-][0-9]{2,4})?|today|tomorrow|aaj|kal)")
    private val PRICE_DROP = Regex("(?i)(price (drop|dropped|down)|now at|back in stock|lowest price|ki keemat kam)")

    fun parse(n: Notif, knownPeople: Set<String> = emptySet()): Signal? {
        val all = "${n.title} ${n.text}"
        if (SecretScan.scan(all).any { it.kind == SecretScan.Kind.Otp || it.kind == SecretScan.Kind.UpiPin }) return null
        if (n.pkg in EMAIL_APPS) {
            val from = n.title.trim(); val subject = n.text.substringBefore('\n').take(140); val snippet = n.text.substringAfter('\n', "").take(200)
            var score = 0
            if (IMPORTANT.containsMatchIn(all)) score += 3
            if (ASK.containsMatchIn(all)) score += 2
            if (knownPeople.any { it.isNotBlank() && from.contains(it, ignoreCase = true) }) score += 3
            if (NOISE.containsMatchIn(all)) score -= 4
            return Signal.Email(from, subject, snippet, important = score >= 3, needsReply = ASK.containsMatchIn(all) && !NOISE.containsMatchIn(all), score = score)
        }
        val merchant = SHOP[n.pkg]
        if (merchant != null || Regex("(?i)\\border\\b").containsMatchIn(all)) {
            val st = when {
                Regex("(?i)out for delivery|on the way|raste me|arriving (in|soon)|rider").containsMatchIn(all) -> OrderStatus.OutForDelivery
                Regex("(?i)\\bdelivered\\b|pahunch gaya").containsMatchIn(all) -> OrderStatus.Delivered
                Regex("(?i)\\b(shipped|dispatched)\\b").containsMatchIn(all) -> OrderStatus.Shipped
                Regex("(?i)\\b(delay|delayed|late)\\b").containsMatchIn(all) -> OrderStatus.Delayed
                Regex("(?i)\\b(cancelled|canceled|refund)\\b").containsMatchIn(all) -> OrderStatus.Cancelled
                Regex("(?i)order (placed|confirmed)|confirmed your order").containsMatchIn(all) -> OrderStatus.Placed
                else -> null
            }
            if (st != null) return Signal.Order(merchant ?: n.title.take(40), st, n.text.take(160))
            if (PRICE_DROP.containsMatchIn(all)) return Signal.PriceDrop(merchant ?: n.title.take(40), n.text.take(160), AMOUNT.find(all)?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull())
        }
        if (BILL.containsMatchIn(all)) {
            return Signal.Bill(PAY[n.pkg] ?: n.title.take(40), AMOUNT.find(all)?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull(), DUE.find(all)?.groupValues?.get(4))
        }
        if (PRICE_DROP.containsMatchIn(all)) return Signal.PriceDrop(n.title.take(40), n.text.take(160), AMOUNT.find(all)?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull())
        return null
    }
}
