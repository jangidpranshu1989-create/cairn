package app.cairn.browser.browser

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build

/**
 * Sign-in flows that start in another app ("Sign in with GitHub" from an app, CLI device login, Firebase/Supabase/
 * AppAuth OAuth) and must end back in that app.
 *
 * What used to break:
 *  - The final OAuth redirect (myapp://callback?code=…) is a server 302 or a JS redirect with no user gesture, and
 *    Cairn silently dropped every non-gesture jump to an app. GitHub skips the "Authorize" page for apps you already
 *    approved, so the redirect never had a tap at all and nothing happened.
 *  - https App Link callbacks (https://app.example.com/oauth/callback) stayed inside Cairn instead of reaching the app.
 *  - window.open() sign-in popups opened after an async step were blocked.
 */
object AuthFlow {
    private val AUTH_HOSTS = listOf("github.com", "accounts.google.com", "appleid.apple.com", "login.microsoftonline.com", "login.live.com",
        "gitlab.com", "bitbucket.org", "auth0.com", "okta.com", "clerk.", "supabase.co", "firebaseapp.com", "web.app", "discord.com",
        "twitter.com", "x.com", "facebook.com", "linkedin.com", "slack.com", "atlassian.com", "vercel.com", "netlify.com", "auth.", "login.", "sso.", "id.")
    private val AUTH_PATH = Regex("(?i)/(login|signin|sign-in|sign_in|session|sessions|oauth2?|authorize|auth|sso|saml|openid|connect|consent|device|callback|__/auth)(/|\\?|$)")
    private val CALLBACK_KEYS = setOf("code", "state", "access_token", "id_token", "oauth_token", "oauth_verifier", "error", "token", "auth_code", "authorization_code", "session_state")

    /** The URL belongs to a sign-in / consent page. */
    fun isAuthPage(u: Uri?): Boolean {
        u ?: return false
        val h = u.host?.lowercase() ?: return false
        val path = u.encodedPath.orEmpty()
        if (AUTH_PATH.containsMatchIn(path + (if (u.encodedQuery != null) "?" else ""))) return true
        return AUTH_HOSTS.any { a -> if (a.endsWith(".")) h.startsWith(a) else h == a || h.endsWith(".$a") } &&
            (path.contains("login", true) || path.contains("oauth", true) || path.contains("auth", true) || path.contains("session", true))
    }

    /** Looks like the redirect that finishes a sign-in (carries code/state/token in the query or fragment). */
    fun isCallback(u: Uri): Boolean {
        val keys = runCatching { u.queryParameterNames }.getOrDefault(emptySet()).map { it.lowercase() } +
            u.encodedFragment.orEmpty().split('&').map { it.substringBefore('=').lowercase() }
        return keys.any { it in CALLBACK_KEYS }
    }

    /** Remembers that this tab is in the middle of a sign-in, so the closing jump back to the app is allowed. */
    fun track(t: Tab, u: Uri?) { if (isAuthPage(u)) t.authAt = System.currentTimeMillis() }

    /** The tab is part of a sign-in started by an app, or a sign-in page was open in it within the last 10 minutes. */
    fun inFlow(t: Tab): Boolean = t.external || System.currentTimeMillis() - t.authAt < 10 * 60_000

    /**
     * An https callback that a native app has claimed (verified App Link). Hands it to that app the way Chrome does
     * and returns true. Browsers are never chosen (FLAG_ACTIVITY_REQUIRE_NON_BROWSER), so ordinary links stay here.
     */
    fun handToApp(act: android.app.Activity, t: Tab, u: Uri, mainFrame: Boolean): Boolean {
        if (!mainFrame || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        if (!inFlow(t) || !isCallback(u)) return false
        val h = u.host?.lowercase().orEmpty()
        // Callbacks that land on the identity provider itself (github.com/login/oauth/…?code) are part of the flow, not the app.
        if (AUTH_HOSTS.any { a -> !a.endsWith(".") && (h == a || h.endsWith(".$a")) } && !h.endsWith("firebaseapp.com") && !h.endsWith("web.app")) return false
        return try {
            act.startActivity(Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER))
            true
        } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }
    }
}
