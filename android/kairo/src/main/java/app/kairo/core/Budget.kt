package app.kairo.core

import java.time.LocalTime

/**
 * Proactive timing (Section 10): at most 3 pushes a day, ranked; quiet hours (default 23:00-07:00, wrapping midnight)
 * where only urgent items push; everything else is batched into the next brief. Feedback (Useful / Not useful) adjusts
 * the weight of each trigger type. Every push carries a reason line.
 */
enum class Trigger { ImportantEmail, CalendarConflict, BillDue, OrderStatus, PriceDrop, NeedsApproval, Brief }

data class Candidate(val id: String, val trigger: Trigger, val title: String, val reason: String, val priority: Int, val urgent: Boolean = false)

data class Plan(val push: List<Candidate>, val batch: List<Candidate>)

class Budget(
    val maxPerDay: Int = 3,
    val quietStart: LocalTime = LocalTime.of(23, 0),
    val quietEnd: LocalTime = LocalTime.of(7, 0),
    private val weights: MutableMap<Trigger, Double> = Trigger.values().associateWith { 1.0 }.toMutableMap(),
) {
    fun inQuiet(t: LocalTime): Boolean = if (quietStart == quietEnd) false
        else if (quietStart < quietEnd) !t.isBefore(quietStart) && t.isBefore(quietEnd)
        else !t.isBefore(quietStart) || t.isBefore(quietEnd)

    fun weight(t: Trigger) = weights[t] ?: 1.0

    /** Useful raises the weight, Not useful lowers it; kept in [0.25, 2]. */
    fun feedback(t: Trigger, useful: Boolean) { weights[t] = (weight(t) * if (useful) 1.15 else 0.7).coerceIn(0.25, 2.0) }
    fun weightsSnapshot(): Map<Trigger, Double> = HashMap(weights)

    fun score(c: Candidate) = c.priority * weight(c.trigger) + if (c.urgent) 1000.0 else 0.0

    /**
     * [sentToday] = pushes already sent today. Urgent items always push (approvals waiting, a conflict starting
     * within the hour), even in quiet hours, but still count toward the day. The brief itself is not counted.
     */
    fun plan(cands: List<Candidate>, now: LocalTime, sentToday: Int): Plan {
        require(cands.all { it.reason.isNotBlank() }) { "every push needs a reason line" }
        val ranked = cands.sortedByDescending { score(it) }
        val push = ArrayList<Candidate>(); val batch = ArrayList<Candidate>()
        var used = sentToday
        val quiet = inQuiet(now)
        for (c in ranked) {
            val counts = c.trigger != Trigger.Brief
            when {
                c.urgent -> { push += c; if (counts) used++ }
                quiet -> batch += c
                !counts -> push += c
                used < maxPerDay && score(c) >= 3.0 -> { push += c; used++ }
                else -> batch += c
            }
        }
        return Plan(push, batch)
    }
}
