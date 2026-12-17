package app.kairo.core

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalTime
import java.time.ZoneId

class ProactiveTest {
    private fun c(id: String, t: Trigger, p: Int, urgent: Boolean = false) = Candidate(id, t, "t$id", "reason $id", p, urgent)

    @Test fun maxThreePushesRankedRestBatched() {
        val b = Budget()
        val plan = b.plan(listOf(c("a", Trigger.PriceDrop, 3), c("b", Trigger.ImportantEmail, 8), c("c", Trigger.BillDue, 6), c("d", Trigger.OrderStatus, 5), c("e", Trigger.CalendarConflict, 9)), LocalTime.of(10, 0), 0)
        assertEquals(listOf("e", "b", "c"), plan.push.map { it.id }); assertEquals(setOf("d", "a"), plan.batch.map { it.id }.toSet())
        assertEquals(1, b.plan(listOf(c("x", Trigger.BillDue, 9), c("y", Trigger.BillDue, 8)), LocalTime.of(12, 0), 2).push.size)
    }

    @Test fun quietHoursWrapMidnightAndOnlyUrgentPushes() {
        val b = Budget()
        assertTrue(b.inQuiet(LocalTime.of(23, 30))); assertTrue(b.inQuiet(LocalTime.of(2, 0))); assertTrue(b.inQuiet(LocalTime.of(6, 59)))
        assertFalse(b.inQuiet(LocalTime.of(7, 0))); assertFalse(b.inQuiet(LocalTime.of(22, 59)))
        val p = b.plan(listOf(c("n", Trigger.ImportantEmail, 9), c("u", Trigger.NeedsApproval, 5, urgent = true)), LocalTime.of(1, 0), 0)
        assertEquals(listOf("u"), p.push.map { it.id }); assertEquals(listOf("n"), p.batch.map { it.id })
        assertThrows(IllegalArgumentException::class.java) { b.plan(listOf(Candidate("z", Trigger.BillDue, "t", "", 5)), LocalTime.NOON, 0) }
    }

    @Test fun feedbackChangesRanking() {
        val b = Budget()
        repeat(4) { b.feedback(Trigger.PriceDrop, useful = false) }
        assertTrue(b.weight(Trigger.PriceDrop) < 0.3)
        assertEquals(listOf<String>(), b.plan(listOf(c("p", Trigger.PriceDrop, 9)), LocalTime.NOON, 0).push.map { it.id })
        repeat(10) { b.feedback(Trigger.BillDue, useful = true) }; assertEquals(2.0, b.weight(Trigger.BillDue), 1e-9)
    }

    @Test fun calendarConflicts() {
        val h = 3_600_000L
        val ev = listOf(CalEvent("1", "Standup", 10 * h, 11 * h), CalEvent("2", "Dentist", 10 * h + h / 2, 12 * h), CalEvent("3", "Lunch", 12 * h, 13 * h),
            CalEvent("4", "Holiday", 0, 24 * h, allDay = true), CalEvent("5", "Focus", 10 * h, 11 * h, busy = false), CalEvent("6", "Standup", 10 * h, 11 * h, calendar = "work"))
        val cs = CalendarLogic.conflicts(ev)
        assertEquals(setOf("1+2", "1+6", "2+6"), cs.map { it.key }.toSet())
        assertTrue(cs.first { it.key == "1+6" }.duplicate)
        assertTrue(CalendarLogic.urgent(cs.first(), 10 * h - h / 2)); assertFalse(CalendarLogic.urgent(cs.first(), 5 * h))
    }

    @Test fun notificationParsing() {
        assertNull(NotifParse.parse(Notif("com.google.android.apps.messaging", "HDFC", "482913 is your OTP for login", 0)))
        val e = NotifParse.parse(Notif("com.google.android.gm", "Anita Sharma", "Contract approval needed\nCan you confirm by today?", 0), setOf("Anita")) as Signal.Email
        assertTrue(e.important); assertTrue(e.needsReply)
        val promo = NotifParse.parse(Notif("com.google.android.gm", "Store", "Mega sale 50% off\nUnsubscribe anytime", 0)) as Signal.Email
        assertFalse(promo.important); assertFalse(promo.needsReply)
        val o = NotifParse.parse(Notif("com.grofers.customerapp", "Blinkit", "Your order is out for delivery", 0)) as Signal.Order
        assertEquals(OrderStatus.OutForDelivery, o.status); assertEquals("Blinkit", o.merchant)
        val bill = NotifParse.parse(Notif("com.dreamplug.androidapp", "CRED", "Your credit card bill of ₹4,250 is due on 21 Dec", 0)) as Signal.Bill
        assertEquals(4250.0, bill.amountRupees!!, 0.01); assertEquals("21 Dec", bill.dueText)
    }

    @Test fun upiBuildAndParse() {
        val ok = Upi.build("shop.blinkit@icici", "Blinkit Store", 136.0, "Order milk", "KAIRO1234ab", capRupees = 200.0) as Upi.Build.Ok
        assertEquals("upi://pay?pa=shop.blinkit%40icici&pn=Blinkit%20Store&am=136.00&cu=INR&tn=Order%20milk&tr=KAIRO1234ab", ok.uri)
        assertEquals(Upi.Build.Refused("over_cap"), Upi.build("asha@ybl", "A", 500.0, "", "KAIRO1234ab", 200.0))
        assertEquals(Upi.Build.Refused("invalid_vpa"), Upi.build("not a vpa", "A", 5.0, "", "KAIRO1234ab", null))
        assertEquals(Upi.Status.Success, Upi.parse("txnId=AX1&responseCode=00&Status=SUCCESS&txnRef=KAIRO1234ab", "KAIRO1234ab").status)
        assertEquals(Upi.Status.Submitted, Upi.parse("Status=SUBMITTED&txnRef=KAIRO1234ab", "KAIRO1234ab").status)
        assertEquals(Upi.Status.Failure, Upi.parse("status=FAILURE&txnref=KAIRO1234ab", "KAIRO1234ab").status)
        assertEquals(Upi.Status.Cancelled, Upi.parse(null, "KAIRO1234ab").status)
        assertEquals(Upi.Status.Unknown, Upi.parse("Status=SUCCESS&txnRef=OTHER999", "KAIRO1234ab").status)  // someone else's success isn't ours
    }
}
