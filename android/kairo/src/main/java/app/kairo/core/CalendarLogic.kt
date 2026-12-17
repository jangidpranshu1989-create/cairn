package app.kairo.core

/** Calendar conflict detection for the proactive alert (Section 10). Times are epoch millis. */
data class CalEvent(val id: String, val title: String, val start: Long, val end: Long, val allDay: Boolean = false, val busy: Boolean = true, val calendar: String = "")

data class Conflict(val a: CalEvent, val b: CalEvent) {
    val overlapMs get() = minOf(a.end, b.end) - maxOf(a.start, b.start)
    /** Same title at the same time in two calendars: probably booked twice. */
    val duplicate get() = a.title.trim().equals(b.title.trim(), ignoreCase = true)
    val key get() = listOf(a.id, b.id).sorted().joinToString("+")
}

object CalendarLogic {
    /** Overlapping busy, timed events. All-day and "free" events never conflict. Sweep line, O(n log n + k). */
    fun conflicts(events: List<CalEvent>): List<Conflict> {
        val ev = events.filter { !it.allDay && it.busy && it.end > it.start }.sortedBy { it.start }
        val out = ArrayList<Conflict>(); val active = ArrayList<CalEvent>()
        for (e in ev) {
            active.removeAll { it.end <= e.start }
            for (o in active) out += Conflict(o, e)
            active += e
        }
        return out
    }

    /** Urgent when the clash starts within [withinMs] (default 1 hour): allowed to push in quiet hours. */
    fun urgent(c: Conflict, now: Long, withinMs: Long = 3_600_000) = maxOf(c.a.start, c.b.start) - now in 0..withinMs
}
