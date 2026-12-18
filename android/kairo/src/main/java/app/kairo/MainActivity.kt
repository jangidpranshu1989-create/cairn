package app.kairo

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import app.kairo.system.Kairo
import app.kairo.system.Notifier
import app.kairo.ui.app.AppState
import app.kairo.ui.app.KairoRoot
import app.kairo.ui.app.Launcher

class MainActivity : ComponentActivity(), Launcher {
    private lateinit var app: AppState
    private var upiCallback: ((String?) -> Unit)? = null
    private var permCallback: ((Boolean) -> Unit)? = null

    private val upiLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        // UPI apps return "response" (NPCI spec); some return nothing, which stays "unknown", never "success".
        val resp = r.data?.getStringExtra("response") ?: r.data?.getStringExtra("Status")?.let { "Status=$it" }
        upiCallback?.invoke(resp ?: if (r.resultCode == Activity.RESULT_CANCELED) "Status=CANCELLED" else null); upiCallback = null
    }
    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> permCallback?.invoke(ok); permCallback = null }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        app = AppState(Kairo.get(this), lifecycleScope, this)
        handle(intent)
        setContent { KairoRoot(app) }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    /** Taps on notifications and the widget land here: open the task, the card's tab, a tab or a document. */
    private fun handle(i: Intent?) {
        i ?: return
        i.getStringExtra(Notifier.EXTRA_RUN)?.let { id -> app.tab = "tasks"; val r = app.store.run(id); if (r?.pending != null) app.approvalFor = id else app.openRun = id }
        i.getStringExtra(Notifier.EXTRA_CARD)?.let { app.tab = "today" }
        i.getStringExtra(Notifier.EXTRA_TAB)?.let { app.tab = it }
        i.getStringExtra(Notifier.EXTRA_DOC)?.let { app.openDoc = it }
        // 2x2 widget mic: open Chat already listening (after the first frame, so the permission prompt can show).
        if (i.getBooleanExtra(Notifier.EXTRA_VOICE, false)) { i.removeExtra(Notifier.EXTRA_VOICE); window.decorView.post { app.voice.start(false) } }
        // Debug builds only (CI end-to-end proof): skip onboarding and type a message into a fresh chat, exactly like the user would.
        if (BuildConfig.DEBUG) {
            i.getStringExtra("kairo.debug.name")?.let { n -> app.store.settings { it.copy(name = n, onboarded = true) } }
            i.getStringExtra("kairo.debug.ask")?.let { q -> i.removeExtra("kairo.debug.ask"); app.tab = "chat"; app.newChat(); app.send(q) }
        }
    }

    override fun start(i: Intent): Boolean = try { startActivity(i); true } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }

    override fun upi(uri: String, onResult: (String?) -> Unit): Boolean {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        if (packageManager.queryIntentActivities(i, 0).isEmpty()) return false
        upiCallback = onResult
        return try { upiLauncher.launch(Intent.createChooser(i, null)); true } catch (_: ActivityNotFoundException) { upiCallback = null; false }
    }

    override fun requestMic(onGranted: () -> Unit) = requestPermission(Manifest.permission.RECORD_AUDIO) { if (it) onGranted() }

    override fun requestPermission(perm: String, onResult: (Boolean) -> Unit) {
        if (ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED) { onResult(true); return }
        permCallback = onResult; permLauncher.launch(perm)
    }

    override fun onDestroy() { if (::app.isInitialized) app.voice.release(); super.onDestroy() }
}
