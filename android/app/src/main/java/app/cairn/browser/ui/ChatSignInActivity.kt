package app.cairn.browser.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import app.cairn.browser.data.Api
import app.cairn.browser.data.Prefs
import kotlinx.coroutines.launch

/**
 * Hands a one-time sign-in code to the Cairn Chat app, so it gets its own session for the same
 * Cairn Account without asking for a password. Only answers the real Cairn Chat app: the caller
 * must be app.cairn.chat and signed with the same key as this browser.
 */
class ChatSignInActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val caller = callingActivity?.packageName
        if (caller != CHAT_PKG || packageManager.checkSignatures(caller, packageName) != PackageManager.SIGNATURE_MATCH) {
            fail("Only the official Cairn Chat app can sign in with the Cairn browser"); return
        }
        if (!Prefs.isSignedIn) { fail("Sign in to the Cairn browser first (Settings, Cairn Account), then try again"); return }
        lifecycleScope.launch {
            runCatching { Api.chatLink() }.onSuccess { url ->
                val code = url.substringAfter("#code=", "").substringBefore('&')
                if (code.isBlank()) { fail("The Cairn browser couldn't create a sign-in code"); return@onSuccess }
                Toast.makeText(this@ChatSignInActivity, "Signed in to Cairn Chat", Toast.LENGTH_SHORT).show()
                setResult(Activity.RESULT_OK, Intent().putExtra("code", code).putExtra("server", Prefs.server.trimEnd('/')))
                finish()
            }.onFailure { fail("Cairn Cloud isn't reachable right now: ${it.message}") }
        }
    }

    private fun fail(msg: String) { setResult(Activity.RESULT_CANCELED, Intent().putExtra("error", msg)); finish() }

    companion object { const val CHAT_PKG = "app.cairn.chat" }
}
