package app.kairo.system

import android.content.Context
import app.kairo.core.*
import app.kairo.data.*
import app.kairo.l10n.L
import app.kairo.l10n.S
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime

/**
 * The proactive layer (Section 10). Event-driven: a new notification, a calendar change, the brief time. Every
 * candidate gets a reason line; at most N pushes a day (ranked, urgent first); the rest wait for the brief; quiet
 * hours hold everything but urgent; Useful / Not useful re-weights the trigger. Never sends, pays or deletes.
 */
class Proactive(private val k: Kairo) {
    private val store = k.store
    private val prefs = k.ctx.getSharedPreferences("kairo_push", Context.MODE_PRIVATE)
    private fun today() = LocalDate.now(k.zone).toString()
    private fun sentToday() = prefs.getInt("n_" + today(), 0)

    private fun budget(): Budget {
        val s = store.settings.value
        val w = Trigger.values().associateWith { s.weights[it.name] ?: 1.0 }.toMutableMap()
        return Budget(s.maxPushes, LocalTime.of(s.quietStart / 60, s.quietStart % 60), LocalTime.of(s.quietEnd / 60, s.quietEnd % 60), w)
    }

    fun feedback(card: Card, useful: Boolean) {
        val t = runCatching { Trigger.valueOf(card.trigger) }.getOrNull() ?: return
        val b = budget(); b.feedback(t, useful)
        store.settings { s -> s.copy(weights = b.weightsSnapshot().mapKeys { it.key.name }) }
        store.updateCard(card.id) { it.copy(feedback = if (useful) 1 else -1) }
        store.audit.append(AuditLog.Type.Setting, "-", "feedback ${t.name}: ${if (useful) "useful" else "not useful"}")
    }

    /** Adds the card to Today and decides whether it may push now. */
    private fun offer(card: Card, priority: Int, urgent: Boolean) {
        if (!store.settings.value.proactive) return
        if (store.cards.value.any { it.id == card.id }) return // already seen this event
        store.putCard(card)
        val c = Candidate(card.id, Trigger.valueOf(card.trigger), card.title, card.reason, priority, urgent)
        val plan = budget().plan(listOf(c), LocalTime.now(k.zone), sentToday())
        if (plan.push.isNotEmpty()) {
            k.notifier.proactive(card.id, card.title, card.body, card.reason)
            prefs.edit().putInt("n_" + today(), sentToday() + 1).apply()
            store.updateCard(card.id) { it.copy(pushed = true) }
            store.audit.append(AuditLog.Type.Notify, "-", "push ${card.trigger}: ${card.reason}".take(200))
        } else store.audit.append(AuditLog.Type.Notify, "-", "held for brief ${card.trigger}")
    }

    fun onNotification(n: Notif) {
        val s = store.settings.value
        val connector = when {
            n.pkg in NotifParse.EMAIL_APPS -> "email"
            else -> null
        }
        // Per-account access: each app the user switched on. Shopping and payment apps are grouped by connector.
        val access = s.accounts.firstOrNull { it.id == n.pkg }?.access ?: connector?.let { s.access(it) } ?: Access.None
        if (access == Access.None) return
        val people = store.memory.value.filter { it.cat == MemCat.People }.map { it.text.substringBefore(' ').substringBefore(',') }.toSet()
        when (val sig = NotifParse.parse(n, people)) {
            is Signal.Email -> if (sig.important || sig.needsReply) offer(Card("mail:" + (n.pkg + sig.from + sig.subject).hashCode(), Trigger.ImportantEmail.name, S.nEmail(sig.from), sig.subject,
                if (sig.needsReply) S.nEmailWhyAsk(sig.from) else S.nEmailWhyImp(), n.postedAt, listOf("reply", "open"),
                JSONObject().put("t", "email").put("from", sig.from).put("subject", sig.subject).put("snippet", sig.snippet).put("imp", sig.important).put("reply", sig.needsReply).put("score", sig.score).toString()), 50 + sig.score * 5, false)
            is Signal.Bill -> offer(Card("bill:" + (sig.biller + sig.dueText).hashCode(), Trigger.BillDue.name, S.nBill(sig.biller), listOfNotNull(sig.amountRupees?.let { "₹" + it.toLong() }, sig.dueText).joinToString(" · "),
                S.nBillWhy(), n.postedAt, listOf("open"), JSONObject().put("t", "bill").put("biller", sig.biller).put("amt", sig.amountRupees ?: JSONObject.NULL).put("due", sig.dueText ?: JSONObject.NULL).toString()), 70, sig.dueText?.lowercase() in setOf("today", "aaj"))
            is Signal.Order -> offer(Card("order:" + (sig.merchant + sig.status + n.postedAt / 600_000).hashCode(), Trigger.OrderStatus.name, S.nOrder(sig.merchant), sig.text.take(140), S.nOrderWhy(sig.merchant),
                n.postedAt, listOf("open"), JSONObject().put("t", "order").put("m", sig.merchant).put("s", sig.status.name).put("x", sig.text).toString()), if (sig.status == OrderStatus.Delayed || sig.status == OrderStatus.OutForDelivery) 60 else 30, false)
            is Signal.PriceDrop -> offer(Card("price:" + (sig.source + sig.text).hashCode(), Trigger.PriceDrop.name, S.nPrice(sig.source, sig.priceRupees?.toLong()?.toString() ?: "?"), sig.text.take(140),
                S.nPriceWhy(), n.postedAt, listOf("open"), JSONObject().put("t", "price").toString()), 40, false)
            null -> {}
        }
    }

    fun calendarChanged() {
        if (store.settings.value.access("calendar") == Access.None) return
        val ev = k.events(LocalDate.now(k.zone), 7) ?: return
        val now = System.currentTimeMillis()
        CalendarLogic.conflicts(ev).filter { maxOf(it.a.start, it.b.start) > now }.forEach { c ->
            val at = java.time.Instant.ofEpochMilli(maxOf(c.a.start, c.b.start)).atZone(k.zone)
            val when_ = at.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM, HH:mm"))
            offer(Card("cal:" + c.key, Trigger.CalendarConflict.name, S.nConflict(), S.nConflictBody(c.a.title, c.b.title), S.nConflictWhy(when_), now, listOf("reschedule", "open"),
                JSONObject().put("t", "conflict").put("a", c.a.title).put("b", c.b.title).put("at", at.toInstant().toEpochMilli()).toString()), 80, CalendarLogic.urgent(c, now))
        }
    }

    /** Builds today's brief from what Kairo already knows (no AI call, so it always arrives) and saves it in Make. */
    /** [notify] false when the user asked for it in chat: it shows right there, no push. */
    fun brief(notify: Boolean = true): Doc {
        val since = System.currentTimeMillis() - 24 * 3_600_000L
        val recent = store.cards.value.filter { it.at >= since && !it.dismissed }
        fun p(c: Card) = runCatching { JSONObject(c.payload) }.getOrElse { JSONObject() }
        val emails = recent.filter { p(it).optString("t") == "email" }.map { p(it).let { j -> Signal.Email(j.optString("from"), j.optString("subject"), j.optString("snippet"), j.optBoolean("imp"), j.optBoolean("reply"), j.optInt("score")) } }
        val bills = recent.filter { p(it).optString("t") == "bill" }.map { p(it).let { j -> Signal.Bill(j.optString("biller"), j.dblOrNull("amt"), j.strOrNull("due")) } }
        val orders = recent.filter { p(it).optString("t") == "order" }.map { p(it).let { j -> Signal.Order(j.optString("m"), runCatching { OrderStatus.valueOf(j.optString("s")) }.getOrDefault(OrderStatus.Placed), j.optString("x")) } }
        val tasks = store.runs.value.filter { it.status == RunStatus.NeedsYou }.map { it.title }
        val yStart = LocalDate.now(k.zone).minusDays(1).atStartOfDay(k.zone).toInstant().toEpochMilli()
        val done = store.runs.value.filter { it.status == RunStatus.Done && it.updatedAt >= yStart }.map { it.title }
        val batched = recent.filter { !it.pushed && it.trigger != Trigger.Brief.name }.map { Candidate(it.id, runCatching { Trigger.valueOf(it.trigger) }.getOrDefault(Trigger.Brief), it.title, it.reason, 0) }
        val ev = if (store.settings.value.access("calendar") != Access.None) k.events(LocalDate.now(k.zone), 1).orEmpty() else emptyList()
        val b = BriefComposer.compose(BriefInput(ev, emails, tasks, bills, orders, done, batched, k.zone), LocalBriefText)
        val d = Doc("brief-" + today(), DocKind.Brief, S.dailyBrief() + " · " + LocalDate.now(k.zone).format(java.time.format.DateTimeFormatter.ofPattern("d MMM")), b.markdown, emptyList(), System.currentTimeMillis())
        store.putDoc(d)
        store.putCard(Card("brief-" + today(), Trigger.Brief.name, S.dailyBrief(), b.bullets.joinToString("\n"), S.nBriefWhy("%d:%02d".format(store.settings.value.briefHour, store.settings.value.briefMinute)),
            System.currentTimeMillis(), listOf("open"), JSONObject().put("t", "brief").put("doc", d.id).put("glance", b.glance).toString(), pushed = true))
        if (notify) k.notifier.brief(d.id, b.glance, S.nBriefWhy("%d:%02d".format(store.settings.value.briefHour, store.settings.value.briefMinute)))
        store.audit.append(AuditLog.Type.Notify, "-", "brief delivered ${today()}")
        if (notify) prefs.edit().putString("last_brief", today()).apply()
        return d
    }
}

/** The brief's wording from the localization file, in the active language. */
object LocalBriefText : BriefText {
    override val title get() = S.dailyBrief(); override val hCalendar get() = S.briefCalendar(); override val hEmails get() = S.briefEmails()
    override val hTasks get() = S.briefTasks(); override val hMoney get() = S.briefMoney(); override val hBatched get() = S.briefBatched(); override val hProud get() = S.briefProud()
    override val none get() = S.briefNothing(); override val allDay get() = S.briefAllDay(); override val calm get() = S.briefCalm(); override val proudDefault get() = S.briefProudDefault()
    /** Only the counts that aren't zero: "Aaj 3 meeting aur 1 kaam." (no "0 bill"). */
    override fun glance(events: Int, replies: Int, tasks: Int, bills: Int): String {
        val parts = listOfNotNull(events.takeIf { it > 0 }?.let { S.glanceEvents(it) }, replies.takeIf { it > 0 }?.let { S.glanceReplies(it) },
            tasks.takeIf { it > 0 }?.let { S.glanceTasks(it) }, bills.takeIf { it > 0 }?.let { S.glanceBills(it) })
        if (parts.isEmpty()) return calm
        val list = if (parts.size == 1) parts[0] else parts.dropLast(1).joinToString(", ") + " " + S.glanceAnd() + " " + parts.last()
        return S.glanceToday() + (if (L.lang == app.kairo.l10n.Lang.English) ": " else " ") + list + if (L.lang == app.kairo.l10n.Lang.Hindi) "।" else "."
    }
    override fun conflict(a: String, b: String, at: String) = S.briefConflictLine(a, b, at)
    override fun firstEvent(title: String, at: String) = S.briefFirstLine(title, at)
    override fun reply(from: String, subject: String) = S.briefReplyLine(from, subject)
    override fun bill(biller: String, amount: Double?, due: String?) = S.briefBillLine(biller, amount?.let { " ₹" + it.toLong() }.orEmpty(), due?.let { S.briefDue(it) }.orEmpty())
    override fun task(t: String) = S.briefTaskLine(t)
}
