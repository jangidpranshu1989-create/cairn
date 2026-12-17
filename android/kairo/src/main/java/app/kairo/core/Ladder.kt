package app.kairo.core

/**
 * The fallback ladder (Section 7.1): API -> deep link -> headless browser -> hand off to the user. Each rung gets the
 * first try plus 2 retries with exponential backoff; only when every rung has failed is the step a real failure (red).
 * Retries are reported as [Event.Retry] (grey clock in the UI). Backoff goes through [waiter], injected so tests run
 * instantly and production uses coroutine delay; there are no fixed sleeps.
 */
enum class Rung { Api, DeepLink, Browser, Handoff }

sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    /** Worth retrying (timeout, element not found yet, 5xx). [human] is the translated message. */
    data class Transient(val human: String) : Outcome<Nothing>
    /** This rung can't do it at all (no API, app not installed); go to the next rung without retrying. */
    data class Unsupported(val human: String) : Outcome<Nothing>
    /** Needs the user (login, OTP). Stops the ladder; the run goes to handoff. */
    data class NeedsUser(val ask: Ask) : Outcome<Nothing>
}

sealed interface Event {
    data class Attempt(val rung: Rung, val n: Int) : Event
    data class Retry(val rung: Rung, val n: Int, val human: String, val waitMs: Long) : Event
    data class Fallback(val from: Rung, val to: Rung, val human: String) : Event
    data class Success(val rung: Rung) : Event
    data class NeedsUser(val rung: Rung, val ask: Ask) : Event
    /** Every rung failed. The only event the UI draws in red. */
    data class Failed(val human: String) : Event
}

class Ladder(
    private val retries: Int = 2,
    private val baseBackoffMs: Long = 800,
    private val waiter: suspend (Long) -> Unit,
    private val onEvent: (Event) -> Unit = {},
) {
    suspend fun <T> run(rungs: List<Pair<Rung, suspend (attempt: Int) -> Outcome<T>>>): Outcome<T> {
        var last = "unknown"
        for ((idx, pair) in rungs.withIndex()) {
            val (rung, block) = pair
            var attempt = 0
            while (true) {
                onEvent(Event.Attempt(rung, attempt))
                when (val r = block(attempt)) {
                    is Outcome.Ok -> { onEvent(Event.Success(rung)); return r }
                    is Outcome.NeedsUser -> { onEvent(Event.NeedsUser(rung, r.ask)); return r }
                    is Outcome.Unsupported -> { last = r.human; break }
                    is Outcome.Transient -> {
                        last = r.human
                        if (attempt >= retries) break
                        val wait = baseBackoffMs shl attempt
                        attempt++
                        onEvent(Event.Retry(rung, attempt, r.human, wait))
                        waiter(wait)
                    }
                }
            }
            rungs.getOrNull(idx + 1)?.let { onEvent(Event.Fallback(rung, it.first, last)) }
        }
        onEvent(Event.Failed(last))
        return Outcome.Transient(last)
    }
}

/** Plain-language versions of technical errors (Section 4.4). Text comes from the localization file. */
object HumanError {
    fun of(raw: String?): app.kairo.l10n.Str {
        val s = raw.orEmpty().lowercase()
        val S = app.kairo.l10n.S
        return when {
            "timeout" in s || "timed out" in s -> S.errSlow
            "unknownhost" in s || "unable to resolve" in s || "no internet" in s || "network" in s -> S.errOffline
            "selector" in s || "not found" in s || "no element" in s -> S.errNotFound
            "401" in s || "403" in s || "login" in s || "sign in" in s -> S.errLogin
            "429" in s || "rate limit" in s || "quota" in s -> S.errRate
            Regex("\\b5\\d\\d\\b").containsMatchIn(s) -> S.errServer
            "captcha" in s -> S.errCaptcha
            "bridge" in s || "browser not installed" in s -> S.errBridge
            else -> S.errGeneric
        }
    }
}
