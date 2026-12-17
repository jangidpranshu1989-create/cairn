package app.kairo.ui.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.kairo.data.RunStatus
import app.kairo.l10n.L
import app.kairo.l10n.S
import app.kairo.ui.components.*
import app.kairo.ui.screens.*
import app.kairo.ui.theme.*

/** The app shell (Section 3): floating pill tab bar, Ask Kairo button on every tab except Chat, sheets and toasts. */
@Composable
fun KairoRoot(app: AppState) {
    val s by app.store.settings.collectAsState(); val runs by app.store.runs.collectAsState()
    @Suppress("UNUSED_VARIABLE") val lang = L.lang // re-render on language change
    val mode = when (s.theme) { "Light" -> ThemeMode.Light; "Dark" -> ThemeMode.Dark; else -> ThemeMode.System }
    KairoTheme(mode, KairoPrefsLocal(s.reduceMotion, s.haptics)) {
        KairoBackground(Modifier.fillMaxSize()) {
            if (!s.onboarded) { Onboarding(app); return@KairoBackground }
            val now = System.currentTimeMillis()
            val badge = runs.count { (it.status == RunStatus.NeedsYou || it.status == RunStatus.Stuck) && it.snoozedUntil < now }
            BackHandler(app.openDoc != null || app.page != null || app.tab != "today") {
                when { app.openDoc != null -> app.openDoc = null; app.page != null -> app.page = null; else -> app.tab = "today" }
            }
            Box(Modifier.fillMaxSize()) {
                val doc = app.openDoc
                if (doc != null) DocView(app, doc) { app.openDoc = null }
                else Crossfade(app.tab, animationSpec = Motion.tw(if (s.reduceMotion) 0 else Motion.SMALL), label = "tab") { t ->
                    when (t) { "chat" -> ChatScreen(app); "tasks" -> TasksScreen(app); "make" -> MakeScreen(app); "you" -> YouScreen(app); else -> TodayScreen(app) }
                }
                @OptIn(ExperimentalLayoutApi::class) val ime = WindowInsets.isImeVisible
                if (doc == null && !ime) {
                    if (app.tab != "chat") AskKairoFab(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = Space.screen, bottom = 92.dp)) { app.tab = "chat" }
                    PillTabBar(listOf(
                        TabSpec("today", S.tabToday(), Lucide.sun), TabSpec("chat", S.tabChat(), Lucide.messageCircle), TabSpec("tasks", S.tabTasks(), Lucide.listTodo, badge),
                        TabSpec("make", S.tabMake(), Lucide.fileText), TabSpec("you", S.tabYou(), Lucide.user),
                    ), app.tab, { app.tab = it; if (it != "you") app.page = null }, Modifier.align(Alignment.BottomCenter))
                }
                ToastHost(app.toast, { app.toast = null }, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp))
            }
            app.openRun?.let { RunDetail(app, it) }
            app.approvalFor?.let { ApprovalSheet(app, it) }
        }
    }
}

@Composable
private fun AskKairoFab(modifier: Modifier, onClick: () -> Unit) {
    val c = K.c
    Row(modifier.height(48.dp).clip(Radii.chip).background(c.accentAI).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = S.askKairo() }
        .padding(horizontal = Space.x4), verticalAlignment = Alignment.CenterVertically) {
        Icon(Lucide.sparkles, null, tint = c.surface, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(Space.x2))
        Text(S.askKairo(), style = K.t.bodyStrong, color = c.surface)
    }
}
