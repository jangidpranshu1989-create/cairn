package app.kairo.shots

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.kairo.core.*
import app.kairo.data.*
import app.kairo.system.Kairo
import app.kairo.ui.app.AppState
import app.kairo.ui.app.KairoRoot
import app.kairo.ui.app.Launcher
import kotlinx.coroutines.MainScope
import org.junit.Rule
import org.junit.Test

/** Every tab, light and dark, with realistic data (Section 13: screenshots of each tab in both themes). */
class AppShots {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6.copy(softButtons = false), maxPercentDifference = 1.0)

    private val stub = object : Launcher {
        override fun start(i: Intent) = true
        override fun upi(uri: String, onResult: (String?) -> Unit) = true
        override fun requestMic(onGranted: () -> Unit) {}
        override fun requestPermission(perm: String, onResult: (Boolean) -> Unit) {}
    }

    private fun seed(s: Store, theme: String) {
        s.wipe()
        val now = System.currentTimeMillis(); val m = 60_000L
        s.settings { it.copy(name = "Pranshu", onboarded = true, theme = theme, accounts = listOf(Account("email", "com.google.android.gm", "Gmail", Access.Read), Account("calendar", "*", "Calendar", Access.Read))) }
        s.putRun(Run("r3", "Bijli ka bill check karo", "", null, RunStatus.Done, "JVVNL bill ₹1,240, due 22 Dec.", 3, 3, emptyList(), now - 200 * m, now - 90 * m))
        s.putRun(Run("r2", "Jaipur–Delhi train dhoondho", "", null, RunStatus.Working, "IRCTC pe Shatabdi ke seats dekh raha hoon", 2, 4,
            listOf(RunEvent(now - 3 * m, "step", "irctc.co.in khola"), RunEvent(now - 2 * m, "retry", "Site dheere chal rahi hai, dobara try kar raha hoon")), now - 5 * m, now - m))
        s.putRun(Run("r1", "Blinkit se doodh aur bread", "", null, RunStatus.NeedsYou, "Login chahiye, phir cart taiyaar", 1, 4, emptyList(), now - 10 * m, now - 4 * m,
            ask = Ask(HandoffReason.LoginRequired, "blinkit.com", "login", "", "")))
        s.putRun(Run("r0", "Amul doodh 1L × 2, bread", "", null, RunStatus.NeedsYou, "Order ready, aapke haan ka intezaar", 3, 4, emptyList(), now - 20 * m, now - 6 * m,
            pending = Pending(ProposedAction(ActionKind.PlaceOrder, "blinkit.com", content = "Order", items = listOf(Item("Amul Taaza 1L", 2, 68.0), Item("Harvest Gold bread", 1, 50.0)),
                totalRupees = 186.0, address = "Home, Malviya Nagar, Jaipur", paymentMethod = "UPI"), emptyList(), "k", "t", now, true, false, "High")))
        s.putCard(Card("c1", "Calendar", "Calendar mein takraav", "\"Team sync\" aur \"Dentist\" dono 4:00 PM pe", "Dono aaj 4:00 PM ko hain", now - 30 * m, listOf("reschedule")))
        s.putCard(Card("c0", "Brief", "Aaj ek nazar mein", "Aaj 2 meeting, 1 jawab dene wala email\nPehli meeting: Team sync, 11:00 baje", "brief", now - 60 * m, emptyList()))
        s.putDoc(Doc("d0", DocKind.Brief, "Daily Brief", "## Aaj ek nazar mein\nAaj 2 meeting.", emptyList(), now - 60 * m))
        val src = listOf(Source("https://www.jvvnl.org/bill", "JVVNL bill"), Source("https://www.bijlibachao.com/tariff", "Tariff"))
        s.putDoc(Doc("d1", DocKind.Table, "Bijli bill comparison", "| Mahina | Units | Bill |\n|---|---|---|\n| Oct | 210 | ₹1,480 [1] |\n| Nov | 180 | ₹1,240 [1] |", src, now - 100 * m))
        s.putDoc(Doc("d2", DocKind.Checklist, "Goa trip packing", "- [x] Tickets\n- [ ] Sunscreen\n- [ ] Charger", emptyList(), now - 300 * m))
        s.putDoc(Doc("d3", DocKind.Draft, "Landlord ko email", "Namaste Sharma ji, **rent** is mahine 5 tareekh tak bhej dunga.", emptyList(), now - 900 * m))
        s.remember(MemCat.Prefs, "Doodh hamesha Amul Taaza", "chat")
        s.remember(MemCat.People, "Mummy ka birthday 14 March", "chat")
        s.upsertChat(Chat("ch1", "Bijli bill", null, listOf(
            Msg("m1", "user", "Is mahine ka bijli bill kitna hai? Pichle mahine se compare karo", now - 12 * m),
            Msg("m2", "assistant", "Is mahine ka bill **₹1,240** hai, pichle mahine se **₹240 kam** [1].\n\n| Mahina | Units | Bill |\n|---|---|---|\n| Oct | 210 | ₹1,480 |\n| Nov | 180 | ₹1,240 |\n\n> [!tip] 22 Dec tak pay karoge to late fee nahi lagegi.\n\nBachat: \\(\\frac{240}{1480} \\approx 16\\%\\)", now - 11 * m, src, remembered = null),
        ), now - 11 * m))
        // A new chat right after its first message is sent: only the user's message, the reply is still coming.
        s.upsertChat(Chat("ch2", "Kal ka mausam", null, listOf(Msg("m3", "user", "Kal Jaipur ka mausam kaisa rahega?", now)), now))
    }

    @Composable private fun Screen(theme: String, tab: String, page: String? = null, approval: String? = null, chat: String = "ch1", thinking: Boolean = false, fontScale: Float = 1f) {
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) { Inner(theme, tab, page, approval, chat, thinking) }
    }

    @Composable private fun Inner(theme: String, tab: String, page: String?, approval: String?, chat: String, thinking: Boolean) {
        val ctx = LocalContext.current
        val app = remember { val k = Kairo.get(ctx); seed(k.store, theme); AppState(k, MainScope(), stub).also { it.tab = tab; it.chatId = chat; it.thinking = thinking; it.page = page; it.approvalFor = approval } }
        KairoRoot(app)
    }

    // Phase 1 pass rule: nothing clipped at 130% font size, both themes.
    @Test fun todayLightFont130() = paparazzi.snapshot { Screen("Light", "today", fontScale = 1.3f) }
    @Test fun todayDarkFont130() = paparazzi.snapshot { Screen("Dark", "today", fontScale = 1.3f) }
    @Test fun chatLightFont130() = paparazzi.snapshot { Screen("Light", "chat", fontScale = 1.3f) }
    @Test fun chatDarkFont130() = paparazzi.snapshot { Screen("Dark", "chat", fontScale = 1.3f) }
    @Test fun tasksLightFont130() = paparazzi.snapshot { Screen("Light", "tasks", fontScale = 1.3f) }
    @Test fun youDarkFont130() = paparazzi.snapshot { Screen("Dark", "you", fontScale = 1.3f) }
    @Test fun makeLightFont130() = paparazzi.snapshot { Screen("Light", "make", fontScale = 1.3f) }

    @Test fun todayLight() = paparazzi.snapshot { Screen("Light", "today") }
    @Test fun todayDark() = paparazzi.snapshot { Screen("Dark", "today") }
    @Test fun chatLight() = paparazzi.snapshot { Screen("Light", "chat") }
    @Test fun chatDark() = paparazzi.snapshot { Screen("Dark", "chat") }
    @Test fun tasksLight() = paparazzi.snapshot { Screen("Light", "tasks") }
    @Test fun tasksDark() = paparazzi.snapshot { Screen("Dark", "tasks") }
    @Test fun makeLight() = paparazzi.snapshot { Screen("Light", "make") }
    @Test fun makeDark() = paparazzi.snapshot { Screen("Dark", "make") }
    @Test fun youLight() = paparazzi.snapshot { Screen("Light", "you") }
    @Test fun youDark() = paparazzi.snapshot { Screen("Dark", "you") }
    @Test fun memoryLight() = paparazzi.snapshot { Screen("Light", "you", page = "memory") }
    @Test fun privacyDark() = paparazzi.snapshot { Screen("Dark", "you", page = "privacy") }
    @Test fun approvalLight() = paparazzi.snapshot { Screen("Light", "tasks", approval = "r0") }
    @Test fun connectedLight() = paparazzi.snapshot { Screen("Light", "you", page = "connected") }
    /** Regression: sending the first message of a new chat closed the app ("Kairo keeps stopping"). */
    @Test fun chatFirstMessage() = paparazzi.snapshot { Screen("Light", "chat", chat = "ch2", thinking = true) }
    @Test fun notificationsDark() = paparazzi.snapshot { Screen("Dark", "you", page = "notifications") }
}
