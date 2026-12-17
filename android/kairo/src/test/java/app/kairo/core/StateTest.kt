package app.kairo.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StateTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun idempotencyRetryNeverDuplicatesAndSurvivesRestart() {
        val f = tmp.newFile("idem.tsv")
        val a = ProposedAction(ActionKind.PlaceOrder, destination = "blinkit.com", items = listOf(Item("Milk", 2)), totalRupees = 136.0)
        val k = IdempotencyLedger.key("run1", 3, a)
        assertEquals(k, IdempotencyLedger.key("run1", 3, a.copy()))
        assertNotEquals(k, IdempotencyLedger.key("run1", 4, a))
        var placed = 0
        val l = IdempotencyLedger(f)
        fun attempt(ledger: IdempotencyLedger) = when (val b = ledger.begin(k)) {
            IdempotencyLedger.Begin.Proceed -> { placed++; ledger.done(k, "order#1"); "order#1" }
            is IdempotencyLedger.Begin.AlreadyDone -> b.result
            IdempotencyLedger.Begin.Unknown -> "ask"
        }
        assertEquals("order#1", attempt(l)); assertEquals("order#1", attempt(l)); assertEquals("order#1", attempt(IdempotencyLedger(f)))
        assertEquals(1, placed)
        // Crash after begin, before done: after restart it must not be redone.
        val k2 = IdempotencyLedger.key("run2", 1, a)
        assertEquals(IdempotencyLedger.Begin.Proceed, IdempotencyLedger(f).begin(k2))
        assertEquals(IdempotencyLedger.Begin.Unknown, IdempotencyLedger(f).begin(k2))
        // The user confirms it did not happen: now it may proceed once.
        IdempotencyLedger(f).resolveUnknown(k2, happened = false)
        assertEquals(IdempotencyLedger.Begin.Proceed, IdempotencyLedger(f).begin(k2))
    }

    @Test fun handoffNeverAsksTwiceAndYouDoItGoesToSecureCard() {
        val h = Handoff()
        val login = Ask(HandoffReason.LoginRequired, site = "blinkit.com")
        assertNull(h.block(login)); assertTrue(h.state is RunState.AwaitingUser)
        assertThrows(IllegalStateException::class.java) { h.answer(Answer.Value("mypassword")) }  // secrets never as plain values
        assertNull(h.answer(Answer.Handle("cred_blinkit"))); assertEquals(RunState.Running, h.state)
        // Same need later in the run: answered from memory, no new card.
        assertEquals(Answer.Handle("cred_blinkit"), h.block(login.copy(site = "www.blinkit.com")))
        assertEquals(RunState.Running, h.state)
        val order = h.history.map { it::class.simpleName }
        assertEquals(listOf("Blocked", "AwaitingUser", "Resumed", "Running"), order)
        // "Tum hi kar do" on an OTP: secure card, not a repeat chat question.
        val otp = Ask(HandoffReason.OtpRequired, site = "blinkit.com")
        h.block(otp); val next = h.answer(Answer.YouDoIt)
        assertNotNull(next); assertEquals(HandoffReason.OtpRequired, next!!.reason); assertTrue(h.state is RunState.AwaitingUser)
        h.answer(Answer.Handle("otp_1")); assertEquals(RunState.Running, h.state)
    }

    @Test fun auditIsAppendOnlyAndTamperEvident() {
        val f = tmp.newFile("audit.tsv"); var t = 1000L
        val log = AuditLog(f) { t++ }
        log.append(AuditLog.Type.Planned, "r1", "Order 2 milk on blinkit")
        log.append(AuditLog.Type.Approved, "r1", "User approved, OTP 482913")
        log.append(AuditLog.Type.Done, "r1", "Order placed")
        assertNull(log.verify()); assertEquals(3, AuditLog(f).readAll().size)
        assertFalse("482913" in f.readText())                         // secrets never written
        AuditLog(f).append(AuditLog.Type.Done, "r1", "continues after reopen"); assertNull(AuditLog(f).verify())
        f.writeText(f.readText().replace("Order placed", "Order cancelled")); assertEquals(3L, AuditLog(f).verify())
        val lines = tmp.newFile("a2.tsv"); val l2 = AuditLog(lines); l2.append(AuditLog.Type.Done, "r", "a"); l2.append(AuditLog.Type.Done, "r", "b")
        lines.writeText(lines.readLines().drop(1).joinToString("\n") + "\n"); assertEquals(2L, AuditLog(lines).verify())
    }

    @Test fun ladderRetriesGreyThenFallsBackRedOnlyAtEnd() = runBlocking {
        val events = ArrayList<Event>(); val waits = ArrayList<Long>()
        val ladder = Ladder(waiter = { waits += it }, onEvent = { events += it })
        var browserCalls = 0
        val r = ladder.run(listOf<Pair<Rung, suspend (Int) -> Outcome<String>>>(
            Rung.Api to { _ -> Outcome.Unsupported("no api") },
            Rung.DeepLink to { _ -> Outcome.Transient("timeout") },
            Rung.Browser to { n -> browserCalls++; if (n < 2) Outcome.Transient("selector not found") else Outcome.Ok("done") },
        ))
        assertEquals(Outcome.Ok("done"), r); assertEquals(3, browserCalls)
        assertEquals(listOf(800L, 1600L, 800L, 1600L), waits)
        assertTrue(events.none { it is Event.Failed })
        assertEquals(4, events.count { it is Event.Retry })
        events.clear()
        val r2 = ladder.run(listOf<Pair<Rung, suspend (Int) -> Outcome<String>>>(Rung.Api to { _ -> Outcome.Transient("503") }))
        assertTrue(r2 is Outcome.Transient); assertTrue(events.last() is Event.Failed); assertEquals(1, events.count { it is Event.Failed })
        events.clear()
        val ask = Ask(HandoffReason.LoginRequired, "blinkit.com")
        val r3 = ladder.run(listOf<Pair<Rung, suspend (Int) -> Outcome<String>>>(Rung.Browser to { _ -> Outcome.NeedsUser(ask) }))
        assertEquals(Outcome.NeedsUser(ask), r3); assertTrue(events.none { it is Event.Failed })
    }
}

class HumanErrorTest {
    @Test fun translatesTechnicalErrors() {
        assertEquals(app.kairo.l10n.S.errSlow, HumanError.of("SocketTimeoutException: timeout"))
        assertEquals(app.kairo.l10n.S.errServer, HumanError.of("HTTP 503"))
        assertEquals(app.kairo.l10n.S.errOffline, HumanError.of("java.net.UnknownHostException"))
        assertEquals(app.kairo.l10n.S.errGeneric, HumanError.of("weird"))
    }
}
