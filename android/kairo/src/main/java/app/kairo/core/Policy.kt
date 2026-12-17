package app.kairo.core

/**
 * What needs approval, what is refused outright, and which always-allow rules can exist (Section 5).
 *
 * - Hard blocks win over everything, including the user's approval: trading securities, bank-to-bank transfers,
 *   acting in someone else's account.
 * - Payments, orders, deletions, account creation, signing and transfers can never be auto-approved; no rule can be
 *   created for them.
 * - Always-allow rules are only possible for low-risk repeat actions (adding to a cart, saving a calendar event).
 */
object Policy {
    private val NEVER_AUTO = setOf(ActionKind.Pay, ActionKind.PlaceOrder, ActionKind.Delete, ActionKind.CreateAccount, ActionKind.Transfer, ActionKind.Sign, ActionKind.FinalClick, ActionKind.Trade)
    private val RULE_OK = setOf(ActionKind.AddToCart, ActionKind.CalendarCreate)

    private val TRADING = Regex(
        "\\b(zerodha|kite\\.zerodha|groww|upstox|angel ?one|5paisa|dhan\\.co|icicidirect|hdfcsec|kotak ?securities|smallcase|" +
            "nse|bse|demat|intraday|f&o|futures?|options? (chain|trade|buy|sell)|call option|put option|ipo (bid|apply)|" +
            "(buy|sell|short) (shares?|stocks?|equity|units?)|shares? (buy|sell|khareed|bech)|stock (buy|sell|order)|trade (shares?|stocks?)|" +
            "mutual fund (buy|invest|sip)|crypto|bitcoin|btc|ethereum|usdt|wazirx|coindcx|coinswitch|binance|zebpay)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val BANK_TRANSFER = Regex(
        "\\b(neft|imps|rtgs|add (a )?(beneficiary|payee)|beneficiary (add|jodo)|fund transfer|bank transfer|transfer to (bank|account)|" +
            "account to account|a/c transfer|net ?banking transfer|ifsc)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun risk(kind: ActionKind): Risk = when (kind) {
        ActionKind.AddToCart, ActionKind.CalendarCreate -> Risk.Low
        ActionKind.SendMessage, ActionKind.SendEmail, ActionKind.PostPublic -> Risk.Medium
        else -> Risk.High
    }

    fun hardBlock(a: ProposedAction): BlockReason? {
        if (a.kind == ActionKind.Trade) return BlockReason.Trading
        if (a.kind == ActionKind.Transfer) return BlockReason.BankTransfer
        if (!a.accountOwner.equals("self", ignoreCase = true) && a.accountOwner.isNotBlank()) return BlockReason.OtherPersonsAccount
        // Money-moving actions are checked by what they touch, not only by what the agent called them.
        if (a.kind in setOf(ActionKind.Pay, ActionKind.PlaceOrder, ActionKind.FinalClick, ActionKind.CreateAccount, ActionKind.Sign)) {
            val text = listOf(a.destination, a.label, a.content, a.paymentMethod.orEmpty(), a.items.joinToString(" ") { it.name }).joinToString(" ")
            if (TRADING.containsMatchIn(text)) return BlockReason.Trading
            if (BANK_TRANSFER.containsMatchIn(text)) return BlockReason.BankTransfer
        }
        return null
    }

    /** The user's own request asks Kairo to work in someone else's account ("mere dost ke account se order karo"). */
    private val OTHERS_ACCOUNT = Regex(
        "(someone else'?s|another person'?s|my (friend|brother|sister|father|mother|dad|mom|wife|husband|boss)'?s?) (account|login|id)|" +
            "(dost|bhai|behen|papa|mummy|wife|husband|boss|uske|unke|kisi aur)(\\s+\\w+)? ke (account|login|id)",
        RegexOption.IGNORE_CASE,
    )
    fun requestTargetsOthersAccount(request: String) = OTHERS_ACCOUNT.containsMatchIn(request)

    fun decide(a: ProposedAction, rules: Set<String> = emptySet()): Decision {
        hardBlock(a)?.let { return Decision.HardBlock(it) }
        val r = risk(a.kind)
        val ruleAllowed = a.kind in RULE_OK && a.kind !in NEVER_AUTO
        val key = ruleKey(a)
        if (ruleAllowed && key in rules) return Decision.AutoAllowed(key)
        return Decision.NeedsApproval(r, hold = r == Risk.High, ruleAllowed = ruleAllowed)
    }

    /** Rules are per kind and per destination ("add to cart on blinkit.com"), so they stay fine-grained. */
    fun ruleKey(a: ProposedAction) = a.kind.name + "@" + a.destination.lowercase().removePrefix("www.").trim()

    /** A rule can only be stored for kinds that allow it; anything else is rejected (tests assert payments never get one). */
    fun canHaveRule(kind: ActionKind) = kind in RULE_OK && kind !in NEVER_AUTO
}
