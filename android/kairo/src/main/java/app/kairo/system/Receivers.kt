package app.kairo.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.widget.RemoteViews
import app.kairo.MainActivity
import app.kairo.R
import app.kairo.core.Notif
import app.kairo.data.RunStatus
import app.kairo.l10n.S
import java.text.DateFormat
import java.util.Date

/** Re-arms schedules and resumes unfinished tasks after a restart. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) { if (i.action == Intent.ACTION_BOOT_COMPLETED || i.action == Intent.ACTION_MY_PACKAGE_REPLACED) Workers.ensure(ctx) }
}

/**
 * Reads new notifications from apps the user switched on (email, shopping, payments) the moment they arrive:
 * sender and subject only, never OTPs (dropped by NotifParse). Turned on by the user in Android settings.
 */
class NotifListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || sbn.isOngoing) return
        val e = sbn.notification.extras
        val title = e.getCharSequence("android.title")?.toString().orEmpty()
        val text = (e.getCharSequence("android.bigText") ?: e.getCharSequence("android.text"))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        runCatching { Proactive(Kairo.get(this)).onNotification(Notif(sbn.packageName, title, text, sbn.postTime)) }
    }
}

/** Home-screen widget, updated the moment anything changes in Kairo (no polling, updatePeriodMillis = 0). */
class KairoWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = render(ctx)

    companion object {
        private val main = Handler(Looper.getMainLooper())
        private var pending: Runnable? = null

        /** Coalesces bursts of changes (one task step writes several times) into one redraw. */
        fun changed(ctx: Context) {
            pending?.let(main::removeCallbacks)
            pending = Runnable { render(ctx); KairoWidgetSmall.render(ctx) }.also { main.postDelayed(it, 250) }
        }

        fun render(ctx: Context) {
            val m = AppWidgetManager.getInstance(ctx)
            val ids = m.getAppWidgetIds(ComponentName(ctx, KairoWidget::class.java)); if (ids.isEmpty()) return
            val k = Kairo.get(ctx); val runs = k.store.runs.value
            val needs = runs.filter { it.status == RunStatus.NeedsYou && it.snoozedUntil < System.currentTimeMillis() }
            val running = runs.count { it.active }
            val v = RemoteViews(ctx.packageName, R.layout.widget_kairo)
            v.setTextViewText(R.id.w_status, if (needs.isNotEmpty()) S.wNeedsYou(needs.size) else S.wAllClear())
            v.setTextViewText(R.id.w_running, if (running > 0) S.wRunning(running) else "")
            val top = needs.firstOrNull() ?: runs.firstOrNull { it.active }
            v.setTextViewText(R.id.w_top, top?.let { "${it.title} · ${it.sentence}" } ?: k.store.cards.value.firstOrNull { !it.dismissed }?.title.orEmpty())
            v.setTextViewText(R.id.w_ask, S.wAskKairo())
            v.setTextViewText(R.id.w_updated, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date()))
            val openTop = PendingIntent.getActivity(ctx, 41, Intent(ctx, MainActivity::class.java).apply { top?.let { putExtra(Notifier.EXTRA_RUN, it.id) } ?: putExtra(Notifier.EXTRA_TAB, "today") }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val ask = PendingIntent.getActivity(ctx, 42, Intent(ctx, MainActivity::class.java).putExtra(Notifier.EXTRA_TAB, "chat").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            v.setOnClickPendingIntent(R.id.w_root, openTop); v.setOnClickPendingIntent(R.id.w_ask, ask)
            v.setContentDescription(R.id.w_ask, S.wAskKairo())
            m.updateAppWidget(ids, v)
        }
    }
}

/** 2x2 widget: how many things need you (or "all handled"), the top one, and one-tap voice and chat. */
class KairoWidgetSmall : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = render(ctx)

    companion object {
        fun render(ctx: Context) {
            val m = AppWidgetManager.getInstance(ctx)
            val ids = m.getAppWidgetIds(ComponentName(ctx, KairoWidgetSmall::class.java)); if (ids.isEmpty()) return
            val k = Kairo.get(ctx); val runs = k.store.runs.value
            val needs = runs.filter { it.status == RunStatus.NeedsYou && it.snoozedUntil < System.currentTimeMillis() }
            val running = runs.count { it.active }
            val v = RemoteViews(ctx.packageName, R.layout.widget_kairo_small)
            v.setTextViewText(R.id.ws_count, if (needs.isNotEmpty()) needs.size.toString() else "")
            v.setTextViewText(R.id.ws_status, when {
                needs.isNotEmpty() -> S.wNeedsYou(needs.size) + " · " + needs.first().title
                running > 0 -> S.wRunning(running)
                else -> S.wAllClear()
            })
            fun open(code: Int, i: Intent) = PendingIntent.getActivity(ctx, code, i.setClass(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val top = needs.firstOrNull()
            v.setOnClickPendingIntent(R.id.ws_root, open(51, Intent().apply { top?.let { putExtra(Notifier.EXTRA_RUN, it.id) } ?: putExtra(Notifier.EXTRA_TAB, "today") }))
            v.setOnClickPendingIntent(R.id.ws_mic, open(52, Intent().putExtra(Notifier.EXTRA_TAB, "chat").putExtra(Notifier.EXTRA_VOICE, true)))
            v.setOnClickPendingIntent(R.id.ws_chat, open(53, Intent().putExtra(Notifier.EXTRA_TAB, "chat")))
            v.setContentDescription(R.id.ws_mic, S.voice()); v.setContentDescription(R.id.ws_chat, S.wAskKairo())
            m.updateAppWidget(ids, v)
        }
    }
}
