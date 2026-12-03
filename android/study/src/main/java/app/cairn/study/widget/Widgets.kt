package app.cairn.study.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.cairn.study.data.Day
import app.cairn.study.data.Repo
import app.cairn.study.ui.MainActivity
import app.cairn.study.ui.QuickNoteActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private val BG = ColorProvider(Color(0xFFF4F1F9))
private val TILE = ColorProvider(Color(0xFFCBB7F6))
private val LEMON = ColorProvider(Color(0xFFF8E79C))
private val PINK = ColorProvider(Color(0xFFEBAAF3))
private val INK = ColorProvider(Color(0xFF16141A))
private val WHITE = ColorProvider(Color(0xFFFFFFFF))
private val TEXT = INK
private val MUTED = ColorProvider(Color(0xFF6E6878))
private val FLAME = INK
private val BLUE = INK
private val OK = ColorProvider(Color(0xFF239B62))

object Widgets {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    fun refresh(ctx: Context) {
        scope.launch { runCatching { StreakWidget().updateAll(ctx) }; runCatching { QuickWidget().updateAll(ctx) } }
    }
}

private fun openIntent(ctx: Context, screen: String) = Intent(ctx, MainActivity::class.java).putExtra("screen", screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

class TickAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Repo.tickToday(); StreakWidget().updateAll(context)
    }
}

/** Streak + tick today + next exam countdown + due cards. */
class StreakWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val s = Repo.streakNow(); val today = Day.today()
        val exam = Repo.db.exams().upcoming(today).firstOrNull()
        val due = Repo.db.cards().dueNow(today)
        provideContent { StreakContent(context, s.current, s.todayDone, s.week, exam?.name, exam?.let { (it.date - today).toInt() }, due) }
    }

    @Composable
    private fun StreakContent(ctx: Context, streak: Int, done: Boolean, week: List<Boolean>, exam: String?, days: Int?, due: Int) {
        Column(GlanceModifier.fillMaxSize().background(BG).cornerRadius(24.dp).padding(14.dp).clickable(actionStartActivity(openIntent(ctx, "home")))) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = GlanceModifier.fillMaxWidth()) {
                Column(GlanceModifier.defaultWeight()) {
                    Text("$streak day streak", style = TextStyle(color = TEXT, fontSize = 17.sp, fontWeight = FontWeight.Bold))
                    Text(if (done) "Today done" else "Not done yet today", style = TextStyle(color = if (done) OK else MUTED, fontSize = 12.sp))
                }
                Box(GlanceModifier.background(if (done) TILE else INK).cornerRadius(18.dp).padding(horizontal = 14.dp, vertical = 8.dp).clickable(actionRunCallback<TickAction>())) {
                    Text(if (done) "Done" else "Tick", style = TextStyle(color = if (done) INK else WHITE, fontWeight = FontWeight.Bold, fontSize = 13.sp))
                }
            }
            Spacer(GlanceModifier.height(10.dp))
            Row(GlanceModifier.fillMaxWidth()) {
                week.forEachIndexed { i, d ->
                    Box(GlanceModifier.size(14.dp).background(if (d) INK else TILE).cornerRadius(7.dp)) {}
                    if (i < week.size - 1) Spacer(GlanceModifier.width(6.dp))
                }
            }
            Spacer(GlanceModifier.height(10.dp))
            Row(GlanceModifier.fillMaxWidth()) {
                Column(GlanceModifier.defaultWeight().background(TILE).cornerRadius(14.dp).padding(8.dp).clickable(actionStartActivity(openIntent(ctx, "exams")))) {
                    Text(if (days != null) (if (days == 0) "Today" else "$days days") else "—", style = TextStyle(color = BLUE, fontSize = 16.sp, fontWeight = FontWeight.Bold))
                    Text(exam ?: "No exam added", style = TextStyle(color = MUTED, fontSize = 11.sp), maxLines = 1)
                }
                Spacer(GlanceModifier.width(8.dp))
                Column(GlanceModifier.defaultWeight().background(LEMON).cornerRadius(14.dp).padding(8.dp).clickable(actionStartActivity(openIntent(ctx, "review")))) {
                    Text("$due", style = TextStyle(color = TEXT, fontSize = 16.sp, fontWeight = FontWeight.Bold))
                    Text("cards due", style = TextStyle(color = MUTED, fontSize = 11.sp))
                }
            }
        }
    }
}

/** Quick note / voice note / ask Guru, without opening the app. */
class QuickWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val s = Repo.streakNow()
        provideContent {
            val ctx = context
            Column(GlanceModifier.fillMaxSize().background(BG).cornerRadius(24.dp).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = GlanceModifier.fillMaxWidth()) {
                    Text("Cairn Study", style = TextStyle(color = TEXT, fontWeight = FontWeight.Bold, fontSize = 14.sp), modifier = GlanceModifier.defaultWeight())
                    Text("${s.current} day streak", style = TextStyle(color = FLAME, fontWeight = FontWeight.Bold, fontSize = 14.sp))
                }
                Spacer(GlanceModifier.height(8.dp))
                Box(GlanceModifier.fillMaxWidth().background(WHITE).cornerRadius(16.dp).padding(12.dp).clickable(actionStartActivity(Intent(ctx, QuickNoteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)))) {
                    Text("Quick note…", style = TextStyle(color = MUTED, fontSize = 14.sp))
                }
                Spacer(GlanceModifier.height(8.dp))
                Row(GlanceModifier.fillMaxWidth()) {
                    Chip(ctx, "Voice", TILE, Intent(ctx, QuickNoteActivity::class.java).putExtra("voice", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), GlanceModifier.defaultWeight())
                    Spacer(GlanceModifier.width(6.dp))
                    Chip(ctx, "Guru", PINK, openIntent(ctx, "teacher"), GlanceModifier.defaultWeight())
                    Spacer(GlanceModifier.width(6.dp))
                    Chip(ctx, "Focus", LEMON, openIntent(ctx, "focus"), GlanceModifier.defaultWeight())
                }
            }
        }
    }

    @Composable
    private fun Chip(ctx: Context, label: String, bg: ColorProvider, i: Intent, m: GlanceModifier) {
        Box(m.background(bg).cornerRadius(14.dp).padding(vertical = 9.dp).clickable(actionStartActivity(i)), contentAlignment = Alignment.Center) {
            Text(label, style = TextStyle(color = TEXT, fontSize = 12.sp, fontWeight = FontWeight.Medium))
        }
    }
}

class StreakWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = StreakWidget() }
class QuickWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = QuickWidget() }
