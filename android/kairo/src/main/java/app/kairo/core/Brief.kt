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
        val md = StringBuilder()
        md.append("# ").append(t.title).append("\n\n").append(glance).append("\n\n")
        md.append("## ").append(t.hCalendar).append("\n")
        if (i.events.isEmpty()) md.append("- ").append(t.none).append("\n")
        i.events.sortedBy { it.start }.forEach { md.append("- ").append(if (it.allDay) t.allDay else hm(it.start, i.zone) + "–" + hm(it.end, i.zone)).append(" · ").append(it.title).append("\n") }
        conflicts.forEach { md.append("> [!warning] ").append(t.conflict(it.a.title, it.b.title, hm(maxOf(it.a.start, it.b.start), i.zone))).append("\n") }
        md.append("\n## ").append(t.hEmails).append("\n")
        if (replies.isEmpty()) md.append("- ").append(t.none).append("\n")
        replies.take(5).forEach { md.append("- **").append(it.from).append("**: ").append(it.subject).append("\n") }
        md.append("\n## ").append(t.hTasks).append("\n")
        if (i.tasksDue.isEmpty()) md.append("- ").append(t.none).append("\n")
        i.tasksDue.forEach { md.append("- [ ] ").append(it).append("\n") }
        md.append("\n## ").append(t.hMoney).append("\n")
        if (i.bills.isEmpty() && i.orders.isEmpty()) md.append("- ").append(t.none).append("\n")
        i.bills.forEach { md.append("- ").append(t.bill(it.biller, it.amountRupees, it.dueText)).append("\n") }
        i.orders.forEach { md.append("- ").append(it.merchant).append(": ").append(it.status.name).append("\n") }
        if (i.batched.isNotEmpty()) { md.append("\n## ").append(t.hBatched).append("\n"); i.batched.forEach { md.append("- ").append(it.title).append(" (").append(it.reason).append(")\n") } }
        md.append("\n## ").append(t.hProud).append("\n- ").append(i.doneYesterday.firstOrNull() ?: t.proudDefault).append("\n")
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
