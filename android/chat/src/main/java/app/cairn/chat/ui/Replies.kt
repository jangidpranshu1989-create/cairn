package app.cairn.chat.ui

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.cairn.chat.R
import app.cairn.chat.data.Chat
import app.cairn.chat.data.Store

/**
 * Background answers: while Cairn is writing, a quiet foreground service keeps the app alive so you can send a message
 * and leave; when the answer lands and the app isn't on screen, a "Cairn replied" notification opens that chat.
 */
object Replies {
    private const val CH_WORK = "writing"
    private const val CH_DONE = "replies"
    const val WORK_ID = 41
    private const val DONE_ID = 42

    fun channels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_WORK, "Writing an answer", NotificationManager.IMPORTANCE_MIN).apply {
            description = "Shown while Cairn finishes an answer in the background"; setShowBadge(false)
        })
        nm.createNotificationChannel(NotificationChannel(CH_DONE, "Replies", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "When Cairn finishes an answer while the app is closed"
        })
    }

    fun openThread(ctx: Context, tid: String?, req: Int = 7, focus: Boolean = false): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_THREAD).putExtra("thread", tid).putExtra("focus", focus)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun working(ctx: Context): Notification = NotificationCompat.Builder(ctx, CH_WORK)
        .setSmallIcon(R.drawable.ic_launcher_monochrome).setContentTitle("Cairn is writing your answer")
        .setContentText("You can leave the app. You'll get a notification when it's ready.")
        .setOngoing(true).setSilent(true).setPriority(NotificationCompat.PRIORITY_MIN)
        .setContentIntent(openThread(ctx, Chat.threadId, 8)).build()

    /** Called by [Chat] when an answer finishes. */
    fun replied(ctx: Context, tid: String, title: String, text: String) {
        Store.lastReply = Triple(title.ifBlank { "Cairn" }, text.take(400), tid)
        ReplyWidget.refresh(ctx)
        if (Chat.foreground || !Store.notifyReplies) return
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val n = NotificationCompat.Builder(ctx, CH_DONE)
            .setSmallIcon(R.drawable.ic_launcher_monochrome).setContentTitle(title.ifBlank { "Cairn replied" })
            .setContentText(text.take(160)).setStyle(NotificationCompat.BigTextStyle().bigText(text.take(600)))
            .setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_MESSAGE).setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openThread(ctx, tid)).build()
        runCatching { NotificationManagerCompat.from(ctx).notify(DONE_ID, n) }
    }

    fun clear(ctx: Context) = runCatching { NotificationManagerCompat.from(ctx).cancel(DONE_ID) }

    /** Keeps the process alive while [busy] (started only from the foreground, when the user sends a message). */
    fun busy(ctx: Context, busy: Boolean) {
        val i = Intent(ctx, ChatService::class.java)
        if (busy) runCatching { if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) }
        else runCatching { ctx.stopService(i) }
    }
}

class ChatService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Replies.working(this)
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(Replies.WORK_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(Replies.WORK_ID, n)
        }.onFailure { stopSelf(); return START_NOT_STICKY }
        if (!Chat.busy) stopSelf()
        return START_NOT_STICKY
    }
    // Android 15 limits dataSync services to 6 hours a day; an answer takes minutes, so just stop if asked.
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }
    override fun onTimeout(startId: Int) { stopSelf() }
}

/** Home-screen widget: Cairn's newest answer; tap to continue that chat, or ask something new. */
class ReplyWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) { ids.forEach { draw(ctx, mgr, it) } }

    companion object {
        fun refresh(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            mgr.getAppWidgetIds(ComponentName(ctx, ReplyWidget::class.java)).forEach { draw(ctx, mgr, it) }
        }
        private fun draw(ctx: Context, mgr: AppWidgetManager, id: Int) {
            val v = RemoteViews(ctx.packageName, R.layout.widget_reply)
            val last = Store.lastReply
            v.setTextViewText(R.id.wr_title, last?.first?.ifBlank { null } ?: "Cairn")
            v.setTextViewText(R.id.wr_text, last?.second?.ifBlank { null } ?: "Your latest answer from Cairn shows up here.")
            v.setOnClickPendingIntent(R.id.wr_body, Replies.openThread(ctx, last?.third, 11))
            v.setOnClickPendingIntent(R.id.wr_ask, Replies.openThread(ctx, last?.third, 12, focus = true))
            mgr.updateAppWidget(id, v)
        }
    }
}
