package app.kairo.core

/** Everything Kairo can do that leaves the phone or changes something. Reads (search, browse, read) are not actions. */
enum class ActionKind(val sideEffect: Boolean) {
    SendMessage(true), SendEmail(true), PlaceOrder(true), Pay(true), Sign(true), Delete(true), CreateAccount(true),
    PostPublic(true), AddToCart(true), CalendarCreate(true), Transfer(true), Trade(true),
    /** Clicking a button whose label looks final (Place order, Pay, Submit) on a live site. */
    FinalClick(true),
}

data class Item(val name: String, val qty: Int = 1, val priceRupees: Double? = null)

/** A pending side effect, described in full so the approval sheet can show exactly what will happen. */
data class ProposedAction(
    val kind: ActionKind,
    /** Merchant, site or app (blinkit.com, Gmail, PhonePe...). */
    val destination: String = "",
    val recipients: List<String> = emptyList(),
    val content: String = "",
    val items: List<Item> = emptyList(),
    val totalRupees: Double? = null,
    val address: String? = null,
    val paymentMethod: String? = null,
    /** UPI payee for Pay (VPA like name@bank). */
    val upiVpa: String? = null,
    val upiName: String? = null,
    /** True when it can be taken back during the 10-second undo window (scheduled message, cancellable order). */
    val reversible: Boolean = false,
    /** For FinalClick: the button text. Also free-form notes from the agent; never trusted for routing. */
    val label: String = "",
    /** Whose account this acts in, when the agent knows (the user is "self"). */
    val accountOwner: String = "self",
)

enum class Risk { Low, Medium, High }

sealed interface Decision {
    /** Refused even if the user approves (Section 5 hard blocks). */
    data class HardBlock(val reason: BlockReason) : Decision
    /** Needs the approval sheet. [hold] = 1-second press-and-hold; [ruleAllowed] = an always-allow rule may exist. */
    data class NeedsApproval(val risk: Risk, val hold: Boolean, val ruleAllowed: Boolean) : Decision
    /** A low-risk repeat action covered by a rule the user created (and can revoke in Settings). */
    data class AutoAllowed(val rule: String) : Decision
}

enum class BlockReason { Trading, BankTransfer, OtherPersonsAccount }
