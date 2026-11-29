package app.cairn.chat.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import app.cairn.chat.R

/** Home-screen widget: "Ask Cairn anything", Cairn Live, and one-tap Camera / Photos / Files / Voice message. */
class CairnWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) { ids.forEach { update(ctx, mgr, it) } }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, newOptions: Bundle?) = update(ctx, mgr, id)

    private fun update(ctx: Context, mgr: AppWidgetManager, id: Int) {
        val v = RemoteViews(ctx.packageName, R.layout.widget_cairn)
        fun tap(viewId: Int, action: String, req: Int) {
            val i = Intent(ctx, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            v.setOnClickPendingIntent(viewId, PendingIntent.getActivity(ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
        tap(R.id.w_ask, MainActivity.ACTION_TYPE, 1)
        tap(R.id.w_live, MainActivity.ACTION_LIVE, 2)
        tap(R.id.w_camera, MainActivity.ACTION_CAMERA, 3)
        tap(R.id.w_photo, MainActivity.ACTION_PHOTO, 4)
        tap(R.id.w_file, MainActivity.ACTION_FILE, 5)
        tap(R.id.w_voice, MainActivity.ACTION_VOICE_NOTE, 6)
        // Short widgets (1 row) hide the shortcut tiles.
        val h = mgr.getAppWidgetOptions(id)?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) ?: 110
        v.setViewVisibility(R.id.w_row, if (h in 1..99) View.GONE else View.VISIBLE)
        mgr.updateAppWidget(id, v)
    }
}
