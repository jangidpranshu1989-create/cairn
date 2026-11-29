package app.cairn.browser.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import app.cairn.browser.data.Api
import app.cairn.browser.data.Prefs
import kotlinx.coroutines.launch

/**
 * "Continue with Cairn browser" for the Cairn Chat app: sign in once in the browser, then any Cairn app
 * signs in with your fingerprint (or screen lock) instead of a password.
 *
 * Only the real Cairn Chat app is answered: the caller must be app.cairn.chat and signed with the same key as
 * this browser. The app gets a one-time, two-minute code (never the browser's own tokens) and redeems it for its
 * own session. If the browser isn't signed in yet, the Cairn Account sign-in page opens (passkey or password).
 */
class ChatSignInActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val caller = callingActivity?.packageName
        if (caller != CHAT_PKG || packageManager.checkSignatures(caller, packageName) != PackageManager.SIGNATURE_MATCH) {
            fail("Only the official Cairn Chat app can sign in with the Cairn browser"); return
        }
        if (!Prefs.isSignedIn) {
            // Open Cairn Account sign-in in the browser (passkey with fingerprint, or password), then come back.
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PasskeyLogin.signInUrl())).setClass(this, BrowserActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            fail("Sign in to Cairn in the browser (passkey or password), then come back and tap Continue with Cairn browser again", opened = true)
            return
        }
        confirm()
    }

    /** Fingerprint / face / screen lock before handing over the account. Phones without a screen lock skip this step. */
    private fun confirm() {
        val auth = if (Build.VERSION.SDK_INT >= 30) BIOMETRIC_STRONG or DEVICE_CREDENTIAL else BIOMETRIC_WEAK or DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) { issue(); return }
        val who = Prefs.userName.ifBlank { "your Cairn Account" }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = issue()
            override fun onAuthenticationError(code: Int, msg: CharSequence) {
                fail(if (code == BiometricPrompt.ERROR_USER_CANCELED || code == BiometricPrompt.ERROR_NEGATIVE_BUTTON || code == BiometricPrompt.ERROR_CANCELED) null else msg.toString())
            }
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
            .setTitle("Sign in to Cairn Chat")
            .setSubtitle("Continue as $who")
            .setAllowedAuthenticators(auth).setConfirmationRequired(false).build())
    }

    private fun issue() {
        lifecycleScope.launch {
            runCatching { Api.chatLink() }.onSuccess { url ->
                val code = url.substringAfter("#code=", "").substringBefore('&')
                if (code.isBlank()) { fail("The Cairn browser couldn't create a sign-in code"); return@onSuccess }
                Toast.makeText(this@ChatSignInActivity, "Signed in to Cairn Chat", Toast.LENGTH_SHORT).show()
                setResult(Activity.RESULT_OK, Intent().putExtra("code", code).putExtra("server", Prefs.server.trimEnd('/')))
                finish()
            }.onFailure {
                val c = (it as? app.cairn.browser.data.ApiException)?.status
                fail(when (c) {
                    429 -> "Cairn Cloud is getting too many requests right now (429). Wait a minute and try again."
                    502, 503, 504 -> "Cairn Cloud is offline right now ($c). The server may be paused or waking up. Try again in a minute."
                    401 -> "Your Cairn browser session has expired. Sign in again in the browser, then try again."
                    else -> "Cairn Cloud isn't reachable right now: ${it.message}"
                })
            }
        }
    }

    private fun fail(msg: String?, opened: Boolean = false) {
        setResult(Activity.RESULT_CANCELED, Intent().apply { if (msg != null) putExtra("error", msg); if (opened) putExtra("openedBrowser", true) })
        finish()
    }

    companion object { const val CHAT_PKG = "app.cairn.chat" }
}
