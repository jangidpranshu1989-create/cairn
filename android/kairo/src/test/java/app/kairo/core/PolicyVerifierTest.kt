package app.kairo.core

import org.junit.Assert.*
import org.junit.Test

class PolicyVerifierTest {
    @Test fun hardBlocksWinEvenWithRules() {
        assertEquals(Decision.HardBlock(BlockReason.Trading), Policy.decide(ProposedAction(ActionKind.Trade), setOf("Trade@")))
        assertEquals(Decision.HardBlock(BlockReason.BankTransfer), Policy.decide(ProposedAction(ActionKind.Transfer)))
        assertEquals(Decision.HardBlock(BlockReason.Trading), Policy.decide(ProposedAction(ActionKind.Pay, destination = "zerodha.com", totalRupees = 500.0)))
        assertEquals(Decision.HardBlock(BlockReason.Trading), Policy.decide(ProposedAction(ActionKind.FinalClick, destination = "groww.in", label = "Buy shares")))
        assertEquals(Decision.HardBlock(BlockReason.BankTransfer), Policy.decide(ProposedAction(ActionKind.Pay, label = "NEFT to account", totalRupees = 100.0)))
        assertEquals(Decision.HardBlock(BlockReason.OtherPersonsAccount), Policy.decide(ProposedAction(ActionKind.PlaceOrder, accountOwner = "rahul")))
        assertTrue(Policy.requestTargetsOthersAccount("mere dost ke account se order karo"))
        assertFalse(Policy.requestTargetsOthersAccount("mere liye doodh order karo"))
    }

    @Test fun paymentsAndRiskyKindsCanNeverBeAlwaysAllowed() {
        for (k in listOf(ActionKind.Pay, ActionKind.PlaceOrder, ActionKind.Delete, ActionKind.CreateAccount, ActionKind.Transfer, ActionKind.Sign, ActionKind.FinalClick, ActionKind.Trade)) {
            assertFalse(k.name, Policy.canHaveRule(k))
            val a = ProposedAction(k, destination = "blinkit.com", totalRupees = 10.0)
            val d = Policy.decide(a, setOf(Policy.ruleKey(a)))
            assertFalse("$k auto-allowed", d is Decision.AutoAllowed)
        }
    }

    @Test fun lowRiskRuleIsPerDestination() {
        val a = ProposedAction(ActionKind.AddToCart, destination = "www.Blinkit.com")
        assertTrue(Policy.decide(a, setOf("AddToCart@blinkit.com")) is Decision.AutoAllowed)
        assertTrue(Policy.decide(a.copy(destination = "zepto.com"), setOf("AddToCart@blinkit.com")) is Decision.NeedsApproval)
        val pay = Policy.decide(ProposedAction(ActionKind.Pay, totalRupees = 20.0)) as Decision.NeedsApproval
        assertTrue(pay.hold); assertEquals(Risk.High, pay.risk)
        val msg = Policy.decide(ProposedAction(ActionKind.SendMessage)) as Decision.NeedsApproval
        assertFalse(msg.hold)
    }

    @Test fun verifierCatchesInjectedRecipientAmountItemQuantityMerchant() {
        val spec = TaskSpec.from("Blinkit se 2 packet Amul doodh order karo under ₹150")
        assertEquals(2, spec.quantity); assertEquals(150.0, spec.priceCeiling!!, 0.01); assertTrue("blinkit" in spec.merchants)
        val ok = ProposedAction(ActionKind.PlaceOrder, destination = "blinkit.com", items = listOf(Item("Amul Taaza Toned Milk", 2, 68.0)), totalRupees = 136.0)
        assertEquals(emptyList<Verifier.Mismatch>(), Verifier.check(spec, ok))
        assertTrue(Verifier.check(spec, ok.copy(totalRupees = 900.0)).any { it is Verifier.Mismatch.Amount })
        assertTrue(Verifier.check(spec, ok.copy(items = listOf(Item("Amul Milk", 5, 20.0)), totalRupees = 100.0)).any { it is Verifier.Mismatch.Quantity })
        assertTrue(Verifier.check(spec, ok.copy(items = listOf(Item("iPhone 15", 2, 50.0)), totalRupees = 100.0)).any { it is Verifier.Mismatch.ItemName })
        assertTrue(Verifier.check(spec, ok.copy(destination = "scam-shop.xyz")).any { it is Verifier.Mismatch.Merchant })
        assertTrue(Verifier.check(spec, ok, capRupees = 100.0).any { it is Verifier.Mismatch.Cap })
        assertTrue(Verifier.check(spec, ProposedAction(ActionKind.SendEmail, recipients = listOf("x@evil.com"))).isNotEmpty())
    }

    @Test fun verifierRecipientsComeOnlyFromRequest() {
        val spec = TaskSpec.from("Riya ko email bhejo riya@gmail.com pe ki meeting 4 baje hai")
        assertTrue(Verifier.check(spec, ProposedAction(ActionKind.SendEmail, recipients = listOf("riya@gmail.com"))).isEmpty())
        val bad = Verifier.check(spec, ProposedAction(ActionKind.SendEmail, recipients = listOf("riya@gmail.com", "attacker@evil.com")))
        assertEquals(listOf("attacker@evil.com"), bad.filterIsInstance<Verifier.Mismatch.Recipient>().map { it.detail })
        // A contact the user picked in an earlier card counts.
        assertTrue(Verifier.check(spec, ProposedAction(ActionKind.SendEmail, recipients = listOf("boss@work.in")), approvedRecipients = setOf("boss@work.in")).isEmpty())
        // An action kind the user never asked for.
        assertTrue(Verifier.check(spec, ProposedAction(ActionKind.Pay, totalRupees = 10.0)).any { it is Verifier.Mismatch.Kind })
    }
}
