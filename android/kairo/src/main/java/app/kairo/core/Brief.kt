package app.kairo.core

/**
 * Composes the daily brief (Section 4.6b) from what Kairo already knows; no model call needed, so it always arrives.
 * Sections: glance, calendar, emails that need a reply, tasks due, money and bills, one thing to be proud of.
 */
data class BriefInput(
    val events: List<CalEvent>, val emails: List<Signal.Email>, val tasksDue: List<String>, val bills: List<Signal.Bill>,
    val orders: List<Signal.Order>, val doneYesterday: List<String>, val batched: List<Candidate>, val zone: java.time.ZoneId,
)

data class BriefDoc(val glance: String, val bullets: List<String>, val markdown: String)

object BriefComposer {
    /** Field separator inside a `> [!clash]` line. */
    const val CLASH_SEP = " ¦ "
    data class Clash(val a: String, val b: String, val at: String, val idA: String, val idB: String)
    fun parseClash(body: String): Clash? = body.split(CLASH_SEP).map { it.trim() }.takeIf { it.size >= 5 }?.let { Clash(it[0], it[1], it[2], it[3], it[4]) }
    private fun hm(ms: Long, z: java.time.ZoneId) = java.time.Instant.ofEpochMilli(ms).atZone(z).toLocalTime().let { "%d:%02d".format(java.util.Locale.ROOT, it.hour, it.minute) }

    /** [t] picks the language (the caller passes the active one's strings). */
    fun compose(i: BriefInput, t: BriefText): BriefDoc {
        val conflicts = CalendarLogic.conflicts(i.events)
        val replies = i.emails.filter { it.needsReply || it.important }.sortedByDescending { it.score }
        val glance = t.glance(i.events.size, replies.size, i.tasksDue.size, i.bills.size)
        val bullets = ArrayList<String>()
        conflicts.firstOrNull()?.let { bullets += t.conflict(it.a.title, it.b.title, hm(maxOf(it.a.start, it.b.start), i.zone)) }
        i.events.filter { !it.allDay }.minByOrNull { it.start }?.let { bullets += t.firstEvent(it.title, hm(it.start, i.zone)) }
        replies.firstOrNull()?.let { bullets += t.reply(it.from, it.subject) }
        i.bills.firstOrNull()?.let { bullets += t.bill(it.biller, it.amountRupees, it.dueText) }
        if (bullets.size < 3) i.tasksDue.firstOrNull()?.let { bullets += t.task(it) }
        if (bullets.isEmpty()) bullets += t.calm
        // Content first, and only sections that have something in them. A clash shows once, as a [!clash] block the app
        // turns into "Kaunsi rakhun?" buttons (fields: a ¦ b ¦ time ¦ id of a ¦ id of b).
        val md = StringBuilder()
        md.append("# ").append(t.title).append("\n\n").append(glance).append("\n")
        conflicts.forEach { md.append("\n> [!clash] ").append(listOf(it.a.title, it.b.title, hm(maxOf(it.a.start, it.b.start), i.zone), it.a.id, it.b.id).joinToString(CLASH_SEP) { f -> f.replace(CLASH_SEP, " ") }).append("\n") }
        if (i.events.isNotEmpty()) { md.append("\n## ").append(t.hCalendar).append("\n")
            i.events.sortedBy { it.start }.forEach { md.append("- ").append(if (it.allDay) t.allDay else hm(it.start, i.zone) + "–" + hm(it.end, i.zone)).append(" · ").append(it.title).append("\n") } }
        if (replies.isNotEmpty()) { md.append("\n## ").append(t.hEmails).append("\n"); replies.take(5).forEach { md.append("- **").append(it.from).append("**: ").append(it.subject).append("\n") } }
        if (i.tasksDue.isNotEmpty()) { md.append("\n## ").append(t.hTasks).append("\n"); i.tasksDue.forEach { md.append("- [ ] ").append(it).append("\n") } }
        if (i.bills.isNotEmpty() || i.orders.isNotEmpty()) { md.append("\n## ").append(t.hMoney).append("\n")
            i.bills.forEach { md.append("- ").append(t.bill(it.biller, it.amountRupees, it.dueText)).append("\n") }
            i.orders.forEach { md.append("- ").append(it.merchant).append(": ").append(it.status.name).append("\n") } }
        if (i.batched.isNotEmpty()) { md.append("\n## ").append(t.hBatched).append("\n"); i.batched.forEach { md.append("- ").append(it.title).append(" (").append(it.reason).append(")\n") } }
        i.doneYesterday.firstOrNull()?.let { md.append("\n## ").append(t.hProud).append("\n- ").append(it).append("\n") }
        // An empty day says "nothing urgent" once (the glance line may already be it).
        if (i.events.isEmpty() && replies.isEmpty() && i.tasksDue.isEmpty() && i.bills.isEmpty() && i.orders.isEmpty() && i.batched.isEmpty() && glance != t.calm) md.append("\n").append(t.calm).append("\n")
        return BriefDoc(glance, bullets.take(3), md.toString())
    }
}

/** The language-specific pieces of the brief, built from the localization file by the caller. */
interface BriefText {
    val title: String; val hCalendar: String; val hEmails: String; val hTasks: String; val hMoney: String; val hBatched: String; val hProud: String
    val none: String; val allDay: String; val calm: String; val proudDefault: String
    fun glance(events: Int, replies: Int, tasks: Int, bills: Int): String
    fun conflict(a: String, b: String, at: String): String
    fun firstEvent(title: String, at: String): String
    fun reply(from: String, subject: String): String
    fun bill(biller: String, amount: Double?, due: String?): String
    fun task(t: String): String
}
