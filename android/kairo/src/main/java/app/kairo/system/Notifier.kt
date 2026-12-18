package app.kairo.system

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.kairo.MainActivity
import app.kairo.R
import app.kairo.data.Run
import app.kairo.l10n.S

/** Notification channels and every push Kairo sends. Each push carries its reason line (Section 10). */
class Notifier(private val ctx: Context) {
    companion object {
        const val CH_TASKS = "kairo_tasks"; const val CH_PROACTIVE = "kairo_proactive"; const val CH_BRIEF = "kairo_brief"; const val CH_RUNNING = "kairo_running"
        const val EXTRA_RUN = "run"; const val EXTRA_CARD = "card"; const val EXTRA_TAB = "tab"; const val EXTRA_DOC = "doc"; const val EXTRA_VOICE = "voice"
    }
    /** Channels are created on first use, not at app start (keeps cold start light). */
    private val channels by lazy {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH_TASKS, S.nChannelTasks(), NotificationManager.IMPORTANCE_HIGH))
            nm.createNotificationChannel(NotificationChannel(CH_PROACTIVE, S.nChannelProactive(), NotificationManager.IMPORTANCE_DEFAULT))
            nm.createNotificationChannel(NotificationChannel(CH_BRIEF, S.nChannelBrief(), NotificationManager.IMPORTANCE_DEFAULT))
            nm.createNotificationChannel(NotificationChannel(CH_RUNNING, S.nChannelRunning(), NotificationManager.IMPORTANCE_LOW))
        }
    }
    private fun allowed() = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun open(extra: String, value: String): PendingIntent = PendingIntent.getActivity(ctx, (extra + value).hashCode(),
        Intent(ctx, MainActivity::class.java).putExtra(extra, value).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun post(id: Int, ch: String, title: String, body: String, why: String, tap: PendingIntent) {
        if (!allowed()) return
        channels
        val n = NotificationCompat.Builder(ctx, ch).setSmallIcon(R.drawable.ic_stat_kairo).setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$body\n$why")).setSubText(why).setContentIntent(tap).setAutoCancel(true)
            .setColor(0xFF7B5BA6.toInt()).build()
        runCatching { NotificationManagerCompat.from(ctx).notify(id, n) }
    }

    /** Approvals and handoffs are urgent: they always notify (even in quiet hours), because a task is waiting. */
    fun needsYou(run: Run) {
        val why = if (run.pending != null) S.nWhyApproval() else S.nWhyAsk()
        post(run.id.hashCode(), CH_TASKS, S.nNeedsYou(), run.title + " · " + run.sentence, why, open(EXTRA_RUN, run.id))
    }
    fun finished(run: Run) = post(run.id.hashCode(), CH_TASKS, S.nDoneTitle(run.title), run.sentence.take(140), S.doneQuestion(), open(EXTRA_RUN, run.id))
    fun proactive(id: String, title: String, body: String, why: String) = post(id.hashCode(), CH_PROACTIVE, title, body, S.whyShowing(why), open(EXTRA_CARD, id))
    fun brief(docId: String, glance: String, why: String) = post(7730, CH_BRIEF, S.nBriefReady(), glance, why, open(EXTRA_DOC, docId))

    fun running(title: String) = channels.let { _ -> NotificationCompat.Builder(ctx, CH_RUNNING).setSmallIcon(R.drawable.ic_stat_kairo).setContentTitle(S.nWorking())
        .setContentText(title).setSubText(S.nWorkingBody()).setOngoing(true).setSilent(true).setColor(0xFF7B5BA6.toInt()).build() }
}
