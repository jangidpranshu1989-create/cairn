package app.kairo.ui.gallery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.kairo.l10n.S
import app.kairo.ui.components.BtnKind
import app.kairo.ui.components.ChipTone
import app.kairo.ui.components.IconBtn
import app.kairo.ui.components.KButton
import app.kairo.ui.components.KCard
import app.kairo.ui.components.KChip
import app.kairo.ui.components.KInput
import app.kairo.ui.components.KSwitch
import app.kairo.ui.components.KText
import app.kairo.ui.components.KairoBackground
import app.kairo.ui.components.Lucide
import app.kairo.ui.components.PillTabBar
import app.kairo.ui.components.SectionHeader
import app.kairo.ui.components.SegmentedProgress
import app.kairo.ui.components.SkeletonCard
import app.kairo.ui.components.TabSpec
import app.kairo.ui.components.ToastHost
import app.kairo.ui.components.ToastSpec
import app.kairo.ui.mascot.Mascot
import app.kairo.ui.mascot.MascotState
import app.kairo.ui.theme.K
import app.kairo.ui.theme.KairoTheme
import app.kairo.ui.theme.Space
import app.kairo.ui.theme.ThemeMode

/** Hidden Design Gallery (Section 12.1): every base component, in the theme passed in. Opened from You → Help. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesignGallery(onBack: () -> Unit = {}, initialDark: Boolean? = null, initialScroll: Int = 0) {
    var dark by remember { mutableStateOf(initialDark) }
    KairoTheme(mode = when (dark) { true -> ThemeMode.Dark; false -> ThemeMode.Light; null -> ThemeMode.System }) {
        KairoBackground {
            var toast by remember { mutableStateOf<ToastSpec?>(null) }
            var sw by remember { mutableStateOf(true) }
            var text by remember { mutableStateOf("") }
            Column(Modifier.statusBarsPadding().verticalScroll(rememberScrollState(initialScroll)).padding(horizontal = Space.screen, vertical = Space.x4)) {
                Row { IconBtn(Lucide.chevronLeft, S.back(), onBack); Spacer(Modifier.size(Space.x2)); KText(S.designGallery(), K.t.title1) }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                    KChip(S.themeLight(), selected = dark == false, onClick = { dark = false })
                    KChip(S.themeDark(), selected = dark == true, onClick = { dark = true })
                    KChip(S.themeSystem(), selected = dark == null, onClick = { dark = null })
                }
                SectionHeader("Type")
                KText("Display · Good evening", K.t.display); KText("Title 1 · Daily Brief", K.t.title1); KText("Title 2 · Needs you", K.t.title2)
                KText("Body · Kairo ko batao kya karna hai", K.t.body); KText("Body strong · Blinkit pe dhoondh raha hoon", K.t.bodyStrong)
                KText("Caption · Kyun dikha raha hoon", K.t.caption, K.c.inkSoft); KText("MICRO · LABEL", K.t.micro, K.c.inkSoft)
                KText("हिंदी: आज का दिन हल्का है, बस 2 चीज़ें बाकी हैं।", K.t.body); KText("cred_blinkit · run_7f2a", K.t.mono, K.c.inkSoft)
                SectionHeader("Colour")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.x2), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                    val c = K.c
                    listOf("bg" to c.bg, "surface" to c.surface, "surfaceAlt" to c.surfaceAlt, "elevated" to c.elevated, "primary" to c.primary, "accentAI" to c.accentAI,
                        "success" to c.success, "warning" to c.warning, "danger" to c.danger, "info" to c.info, "userBubble" to c.userBubble, "line" to c.line).forEach { (n, col) ->
                        Column { Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(col)); KText(n, K.t.micro, K.c.inkSoft) }
                    }
                }
                SectionHeader("Buttons")
                KButton(S.approve(), {}, Modifier.fillMaxWidth()); Spacer(Modifier.height(Space.x2))
                KButton(S.approve(), { toast = ToastSpec(S.doneUndo(), S.undo(), 10) }, Modifier.fillMaxWidth(), holdToConfirmMs = 1000, holdHint = S.holdToApprove()); Spacer(Modifier.height(Space.x2))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                    KButton(S.edit(), {}, kind = BtnKind.Secondary, icon = Lucide.pencil); KButton(S.cancel(), {}, kind = BtnKind.Text)
                }
                SectionHeader("Chips")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.x2), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                    KChip(S.riskLow(), tone = ChipTone.Success); KChip(S.riskMedium(), tone = ChipTone.Warning); KChip(S.riskHigh(), tone = ChipTone.Danger)
                    KChip(S.rememberedChip(), tone = ChipTone.AI, icon = Lucide.brain); KChip("blinkit.com", icon = Lucide.globe, onClick = {}); KChip(S.makeDocs(), selected = true, onClick = {})
                }
                SectionHeader("Card")
                KCard(Modifier.fillMaxWidth(), accentEdge = K.c.accentAI) {
                    KText("Kal ki meeting do baar book hai", K.t.bodyStrong)
                    KText(S.whyShowing("Dono 4 baje hain"), K.t.caption, K.c.inkSoft)
                    Spacer(Modifier.height(Space.x3)); SegmentedProgress(3, 6)
                }
                SectionHeader("Input")
                KInput(text, { text = it }, S.composerHint(), Modifier.fillMaxWidth(), leading = Lucide.search)
                Row { KText(S.haptics(), modifier = Modifier.weight(1f).padding(top = Space.x3)); KSwitch(sw, { sw = it }, S.haptics()) }
                SectionHeader("Skeleton"); SkeletonCard()
                SectionHeader("Mascot")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.x3)) { MascotState.entries.forEach { s -> Column { Mascot(s, 56.dp); KText(s.name, K.t.micro, K.c.inkSoft) } } }
                Mascot(MascotState.Happy, 120.dp)
                SectionHeader("Tab bar")
                PillTabBar(listOf(TabSpec("today", S.tabToday(), Lucide.sun), TabSpec("chat", S.tabChat(), Lucide.messageCircle), TabSpec("tasks", S.tabTasks(), Lucide.listChecks, badge = 2),
                    TabSpec("make", S.tabMake(), Lucide.filePen), TabSpec("you", S.tabYou(), Lucide.user)), "today", {})
                KText("Toast", K.t.caption, K.c.primaryInk, Modifier.clickable { toast = ToastSpec(S.copied()) }.padding(vertical = Space.x3))
                Spacer(Modifier.height(80.dp))
            }
            ToastHost(toast, { toast = null }, Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(bottom = 24.dp))
        }
    }
}

@Suppress("unused") private val unused = Color.Unspecified
