package app.kairo.core

/**
 * The run state machine for asking the user (Section 6):
 * running -> blocked(reason) -> awaiting_user -> resumed -> running.
 *
 * A question is identified by reason + site (+ field). Once answered it is remembered for the run, so the same thing is
 * never asked twice; logins and addresses are also remembered across runs by the vault and memory.
 */
enum class HandoffReason { LoginRequired, OtpRequired, Captcha, AddressNeeded, PaymentNeeded, PermissionNeeded, AmbiguousChoice, OutcomeUnknown }

sealed interface RunState {
    object Running : RunState
    data class Blocked(val ask: Ask) : RunState
    data class AwaitingUser(val ask: Ask) : RunState
    data class Resumed(val ask: Ask, val answer: Answer) : RunState
}

/** What the card shows: what is needed, why, and what happens next. */
data class Ask(val reason: HandoffReason, val site: String = "", val field: String = "", val why: String = "", val next: String = "", val options: List<String> = emptyList()) {
    val key get() = "${reason.name}|${site.lowercase().removePrefix("www.")}|${field.lowercase()}"
    /** Answers that must go to the browser or vault, never to the model. */
    val secret get() = reason == HandoffReason.LoginRequired || reason == HandoffReason.OtpRequired
}

sealed interface Answer {
    /** The user did it themselves in the secure browser (login, captcha). */
    object DoneInBrowser : Answer
    /** A non-secret value (address id, chosen option). */
    data class Value(val value: String) : Answer
    /** A vault handle like cred_blinkit or otp_ab12; the model only ever sees the handle. */
    data class Handle(val handle: String) : Answer
    /** "Tum hi kar do": show the secure input card instead of re-asking in chat. */
    object YouDoIt : Answer
    object Cancel : Answer
}

class Handoff {
    var state: RunState = RunState.Running; private set
    private val answered = LinkedHashMap<String, Answer>()
    val history = ArrayList<RunState>()

    private fun go(s: RunState) { state = s; history += s }

    /**
     * The agent hit a wall. If this exact question was already answered in this run, returns that answer and stays
     * running (no repeat). Otherwise moves to blocked -> awaiting_user and returns null.
     */
    fun block(ask: Ask): Answer? {
        check(state == RunState.Running) { "block() while $state" }
        answered[ask.key]?.let { if (it !is Answer.YouDoIt) return it }
        go(RunState.Blocked(ask)); go(RunState.AwaitingUser(ask)); return null
    }

    /** Returns the card the UI should show next, or null when the run resumes. */
    fun answer(a: Answer): Ask? {
        val s = state as? RunState.AwaitingUser ?: error("answer() while $state")
        if (a is Answer.YouDoIt) {
            // Never re-ask in chat: switch to the secure input card for the same need.
            val secure = s.ask.copy(why = s.ask.why, field = s.ask.field.ifBlank { "secure" })
            answered[s.ask.key] = a
            go(RunState.AwaitingUser(secure)); return secure
        }
        if (s.ask.secret && a is Answer.Value) error("secret answers must be a vault handle or done in the browser")
        answered[s.ask.key] = a
        go(RunState.Resumed(s.ask, a)); go(RunState.Running); return null
    }

    fun answeredCount() = answered.size
    fun wasAnswered(ask: Ask) = answered[ask.key]?.let { it !is Answer.YouDoIt } == true
}
