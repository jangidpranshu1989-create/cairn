package app.kairo.shots

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.kairo.core.*
import app.kairo.data.*
import app.kairo.system.Kairo
import app.kairo.system.LocalBriefText
import app.kairo.ui.app.AppState
import app.kairo.ui.app.KairoRoot
import app.kairo.ui.app.Launcher
import kotlinx.coroutines.MainScope
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** Proof shots for the behaviour fixes: brief in chat, research with live steps, file cards, wide tables, last-reply icons. */
class BehaviourShots {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6.copy(softButtons = false), maxPercentDifference = 1.0)
    private val stub = object : Launcher {
        override fun start(i: Intent) = true
        override fun upi(uri: String, onResult: (String?) -> Unit) = true
        override fun requestMic(onGranted: () -> Unit) {}
        override fun requestPermission(perm: String, onResult: (Boolean) -> Unit) {}
    }
    private val z = ZoneId.of("Asia/Kolkata")
    private fun at(h: Int, m: Int = 0) = LocalDate.now(z).atTime(h, m).atZone(z).toInstant().toEpochMilli()

    private fun seed(k: Kairo, theme: String) {
        val s = k.store; s.wipe(); val now = System.currentTimeMillis(); val m = 60_000L
        s.settings { it.copy(name = "Pranshu", onboarded = true, theme = theme) }
        // 2. "Daily brief bhejna": the real composer, with a real clash
        val ev = listOf(CalEvent("11@${at(11)}", "Team sync", at(11), at(12)), CalEvent("12@${at(11, 30)}", "Dentist", at(11, 30), at(12, 15)), CalEvent("13@${at(18)}", "Gym", at(18), at(19)))
        val b = BriefComposer.compose(BriefInput(ev, listOf(Signal.Email("Rahul", "Invoice for December", "", true, true, 5)), listOf("Bijli bill pay karna"), emptyList(), emptyList(), emptyList(), emptyList(), z), LocalBriefText)
        s.putDoc(Doc("brief-x", DocKind.Brief, "Daily Brief", b.markdown, emptyList(), now))
        s.upsertChat(Chat("brief", "Daily brief", null, listOf(Msg("b1", "user", "Daily brief bhejna", now - m),
            Msg("b2", "assistant", "Ye raha aaj ka brief.", now, docId = "brief-x", kind = "brief", offers = listOf("time:07:00", "time:07:30", "time:08:00", "time:09:00", "no"))), now))
        // 3. research: plan, 9 sources, a wide table that becomes cards, no closing question
        val src = (1..9).map { Source("https://site$it.example/p", listOf("GSMArena", "The Verge", "Apple", "Google Store", "91mobiles", "Smartprix", "Android Authority", "MKBHD", "Flipkart")[it - 1]) }
        val steps = listOf(Step("think", "Soch raha hoon", now), Step("plan", "Specs, battery, camera aur India price check karunga", now), Step("search", "Search: iPhone 16 vs Pixel 9 specs", now),
            Step("found", "3 sources mile", now), Step("search", "Search: iPhone 16 battery test", now), Step("found", "6 sources mile", now), Step("search", "Search: Pixel 9 price India", now),
            Step("found", "9 sources mile", now), Step("read", "Padh raha hoon: gsmarena.com", now))
        val wide = "## Faisla\nPixel 9 camera aur software ke liye, iPhone 16 battery aur resale ke liye [1][4].\n\n| Phone | Weight | Battery | Camera | Price (India) |\n|---|---|---|---|---|\n" +
            "| iPhone 16 | 170 g [1] | 22 h video [4] | 48 MP main [3] | ₹79,900 [9] |\n| Pixel 9 | 198 g [1] | 20 h video [5] | 50 MP main [2] | ₹74,999 [6] |\n\n- Battery test mein iPhone 16 aage [4]\n- Pixel 9 ko 7 saal updates [2]"
        s.upsertChat(Chat("research", "Phone compare", null, listOf(
            Msg("r0", "user", "Jaipur mein aaj kitni garmi hai?", now - 30 * m), Msg("r00", "assistant", "Aaj Jaipur mein **24°C**, shaam ko thandi hawa [1].", now - 29 * m, listOf(Source("https://mausam.imd.gov.in", "IMD"))),
            Msg("r1", "user", "iPhone 16 vs Pixel 9 compare karo", now - 2 * m), Msg("r2", "assistant", wide, now, src, steps = steps)), now))
        // 4. a real file on disk, shown as a card
        val dir = File(k.ctx.filesDir, "files").apply { mkdirs() }
        val f = File(dir, "Climate Change Notes.pdf").apply { writeBytes("%PDF-1.4\n".toByteArray() + ByteArray(48_000) { 32 }) }
        s.putDoc(Doc("doc-c", DocKind.Doc, "Climate Change Notes", "# Climate Change\nCO2 420 ppm [1]", emptyList(), now))
        s.upsertChat(Chat("file", "PDF", null, listOf(Msg("f1", "user", "climate change pe PDF bana do", now - m),
            Msg("f2", "assistant", "PDF ready hai, 3 pages.", now, files = listOf(FileRef(f.name, f.absolutePath, f.length(), "application/pdf", "doc-c", "Climate Change: CO2 ab 420 ppm par hai, 1850 se 50% zyada. India mein garmi ki lehrein badh rahi hain...")), docId = "doc-c")), now))
        s.upsertChat(Chat("live", "Research", null, listOf(Msg("l1", "user", "Rajasthan solar subsidy 2026 pe research karo", now)), now))
    }

    @Composable private fun Screen(theme: String, chat: String, thinking: Boolean = false, live: List<Step> = emptyList(), tab: String = "chat", doc: String? = null, fontScale: Float = 1f) {
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
            val ctx = LocalContext.current
            val app = remember { val k = Kairo.get(ctx); seed(k, theme); AppState(k, MainScope(), stub).also { it.tab = tab; it.chatId = chat; it.thinking = thinking; it.live.addAll(live); it.openDoc = doc } }
            KairoRoot(app)
        }
    }
    private val now = System.currentTimeMillis()
    private val liveSteps = listOf(Step("think", "Soch raha hoon", now), Step("plan", "Subsidy rate, eligibility, apply process check karunga", now),
        Step("search", "Search: PM Surya Ghar subsidy Rajasthan 2026", now), Step("found", "4 sources mile", now), Step("read", "Padh raha hoon: pmsuryaghar.gov.in", now))

    @Test fun briefInChatLight() = paparazzi.snapshot { Screen("Light", "brief") }
    @Test fun briefInChatDark() = paparazzi.snapshot { Screen("Dark", "brief") }
    @Test fun briefDocLight() = paparazzi.snapshot { Screen("Light", "brief", tab = "make", doc = "brief-x") }
    @Test fun researchLight() = paparazzi.snapshot { Screen("Light", "research") }
    @Test fun researchDark() = paparazzi.snapshot { Screen("Dark", "research") }
    @Test fun researchLightFont130() = paparazzi.snapshot { Screen("Light", "research", fontScale = 1.3f) }
    @Test fun fileCardLight() = paparazzi.snapshot { Screen("Light", "file") }
    @Test fun fileCardDark() = paparazzi.snapshot { Screen("Dark", "file") }
    @Test fun liveLight() = paparazzi.snapshot { Screen("Light", "live", thinking = true, live = liveSteps) }
    @Test fun liveDark() = paparazzi.snapshot { Screen("Dark", "live", thinking = true, live = liveSteps) }
}
