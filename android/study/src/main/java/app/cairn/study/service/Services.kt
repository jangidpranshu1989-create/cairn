package app.cairn.study.service

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.cairn.study.R
import app.cairn.study.data.Day
import app.cairn.study.data.Penalty
import app.cairn.study.data.Reminder
import app.cairn.study.data.Repo
import app.cairn.study.ui.AlarmActivity
import app.cairn.study.ui.MainActivity
import app.cairn.study.widget.Widgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

object Notify {
    const val CH_REMIND = "remind"; const val CH_ALARM = "alarm"; const val CH_TEACHER = "teacher"; const val CH_FOCUS = "focus"

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_REMIND, "Reminders & revision", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_ALARM, "Study alarms", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            enableVibration(true); vibrationPattern = longArrayOf(0, 600, 400, 600, 400, 600)
        })
        nm.createNotificationChannel(NotificationChannel(CH_TEACHER, "AI teacher (Guru)", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_FOCUS, "Focus timer", NotificationManager.IMPORTANCE_HIGH))
    }

    fun open(ctx: Context, screen: String = "home", id: Long = 0, req: Int = 0): PendingIntent = PendingIntent.getActivity(ctx, req,
        Intent(ctx, MainActivity::class.java).putExtra("screen", screen).putExtra("id", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun can(ctx: Context) = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    @android.annotation.SuppressLint("MissingPermission")
    fun show(ctx: Context, id: Int, channel: String, title: String, text: String, screen: String = "home", target: Long = 0) {
        if (!can(ctx)) return
        val n = NotificationCompat.Builder(ctx, channel).setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(open(ctx, screen, target, id)).setColor(0xFF4C8DFF.toInt()).build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun post(ctx: Context, id: Int, n: android.app.Notification) { if (can(ctx)) NotificationManagerCompat.from(ctx).notify(id, n) }

    fun penalty(ctx: Context, p: Penalty) = show(ctx, 7000 + (p.id % 1000).toInt(), CH_TEACHER, "Guru: penalty", p.task, "home")
}

/** Exact alarms & reminders on AlarmManager; repeats re-arm themselves when they fire. */
object Alarms {
    private fun pi(ctx: Context, r: Reminder) = PendingIntent.getBroadcast(ctx, r.id.toInt(), Intent(ctx, ReminderReceiver::class.java).putExtra("id", r.id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun next(r: Reminder, now: Long = System.currentTimeMillis()): Long {
        var t = r.at; val step = when (r.repeat) { "daily" -> 86_400_000L; "weekly" -> 7 * 86_400_000L; else -> 0L }
        if (step > 0) while (t <= now) t += step
        return t
    }

    fun schedule(ctx: Context, r: Reminder) {
        val am = ctx.getSystemService(AlarmManager::class.java); cancel(ctx, r)
        if (!r.enabled) return
        val at = next(r); if (at <= System.currentTimeMillis()) return
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        when {
            r.kind == "alarm" && exact -> am.setAlarmClock(AlarmManager.AlarmClockInfo(at, Notify.open(ctx, "reminders")), pi(ctx, r))
            exact -> am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(ctx, r))
            else -> am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(ctx, r))
        }
    }

    fun cancel(ctx: Context, r: Reminder) = ctx.getSystemService(AlarmManager::class.java).cancel(pi(ctx, r))

    fun rescheduleAll(ctx: Context) = Repo.launch { Repo.db.reminders().list().forEach { schedule(ctx, it) } }

    /** The end-of-Pomodoro alarm so the bell rings even when the app is in the background. */
    fun focusEnd(ctx: Context, at: Long?) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val p = PendingIntent.getBroadcast(ctx, 424242, Intent(ctx, FocusReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        am.cancel(p); if (at == null) return
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getLongExtra("id", 0); val res = goAsync()
        Repo.launch {
            try {
                val r = Repo.db.reminders().get(id) ?: return@launch
                if (r.kind == "alarm") {
                    val full = Intent(ctx, AlarmActivity::class.java).putExtra("title", r.title).putExtra("id", r.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val fpi = PendingIntent.getActivity(ctx, 9000 + r.id.toInt(), full, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    if (Notify.can(ctx)) {
                        val n = NotificationCompat.Builder(ctx, Notify.CH_ALARM).setSmallIcon(R.drawable.ic_stat).setContentTitle(r.title).setContentText("Study time — tap to open")
                            .setCategory(NotificationCompat.CATEGORY_ALARM).setPriority(NotificationCompat.PRIORITY_MAX).setFullScreenIntent(fpi, true).setContentIntent(fpi).setAutoCancel(true).setOngoing(true).build()
                        Notify.post(ctx, 5000 + r.id.toInt(), n)
                    }
                } else Notify.show(ctx, 5000 + r.id.toInt(), Notify.CH_REMIND, r.title, if (r.kind == "revision") "Revision time — your due cards are waiting" else "Reminder", if (r.noteId != null) "note" else if (r.kind == "revision") "review" else "home", r.noteId ?: 0)
                if (r.repeat != "none") Alarms.schedule(ctx, r) else Repo.db.reminders().update(r.copy(enabled = false))
            } finally { res.finish() }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED && intent.action != "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED") return
        Alarms.rescheduleAll(ctx); DailyWorker.ensure(ctx)
    }
}

class FocusReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) { Pomodoro.finished(ctx) }
}

/** Pomodoro timer. State is an end timestamp, so it survives the screen going off; an exact alarm rings the bell. */
object Pomodoro {
    data class State(val running: Boolean = false, val endsAt: Long = 0, val total: Int = 25, val subject: String = "", val onBreak: Boolean = false, val paused: Long = 0, val sessions: Int = 0)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    private var ticker: Job? = null
    private val scope = CoroutineScope(Dispatchers.Main)
    val now = MutableStateFlow(System.currentTimeMillis())

    fun start(ctx: Context, minutes: Int, subject: String = "", onBreak: Boolean = false) {
        val end = System.currentTimeMillis() + minutes * 60_000L
        _state.value = _state.value.copy(running = true, endsAt = end, total = minutes, subject = subject, onBreak = onBreak, paused = 0)
        Alarms.focusEnd(ctx, end); tick()
    }

    fun pause(ctx: Context) {
        val s = _state.value; if (!s.running) return
        _state.value = s.copy(running = false, paused = (s.endsAt - System.currentTimeMillis()).coerceAtLeast(0)); Alarms.focusEnd(ctx, null)
    }

    fun resume(ctx: Context) {
        val s = _state.value; if (s.running || s.paused <= 0) return
        val end = System.currentTimeMillis() + s.paused
        _state.value = s.copy(running = true, endsAt = end, paused = 0); Alarms.focusEnd(ctx, end); tick()
    }

    fun stop(ctx: Context, log: Boolean = true) {
        val s = _state.value
        if (log && !s.onBreak && (s.running || s.paused > 0)) {
            val left = if (s.running) s.endsAt - System.currentTimeMillis() else s.paused
            val done = ((s.total * 60_000L - left) / 60_000L).toInt()
            if (done >= 1) Repo.launch { Repo.logFocus(done, s.subject, null); Repo.checkPenalties() }
        }
        _state.value = State(sessions = s.sessions); Alarms.focusEnd(ctx, null)
    }

    fun remaining(): Long { val s = _state.value; return if (s.running) (s.endsAt - now.value).coerceAtLeast(0) else s.paused }

    private fun tick() {
        ticker?.cancel()
        ticker = scope.launch { while (_state.value.running) { now.value = System.currentTimeMillis(); if (now.value >= _state.value.endsAt) break; delay(250) } }
    }

    fun finished(ctx: Context) {
        val s = _state.value
        if (!s.running && s.endsAt == 0L) return
        if (!s.onBreak) Repo.launch { Repo.logFocus(s.total, s.subject, null); Repo.checkPenalties() }
        Notify.show(ctx, 4242, Notify.CH_FOCUS, if (s.onBreak) "Break over" else "Pomodoro done", if (s.onBreak) "Back to focus." else "${s.total} min logged. Take a ${Repo.prefs.shortBreak}-min break.", "focus")
        _state.value = State(sessions = s.sessions + if (s.onBreak) 0 else 1)
        Alarms.focusEnd(ctx, null)
    }
}

/**
 * Runs a few times a day: exam-aware revision reminders, strict-mode penalties, evening streak warning,
 * and refreshes the widgets.
 */
class DailyWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext; val today = Day.today()
        Repo.checkPenalties()
        Repo.autoPenalty()?.let { Notify.penalty(ctx, it) }
        val hour = java.time.LocalTime.now().hour
        val due = Repo.db.cards().dueNow(today)
        val exam = Repo.db.exams().upcoming(today).firstOrNull()
        val weak = Repo.weak().firstOrNull()
        if (hour >= Repo.prefs.reviewHour - 1 && due > 0) {
            val examTxt = exam?.let { " • ${it.name} in ${it.date - today} days" } ?: ""
            Notify.show(ctx, 3001, Notify.CH_REMIND, "$due cards due for revision$examTxt", weak?.let { "Start with ${it.chapter} — you scored ${it.pct.toInt()}%." } ?: "10 minutes now keeps them fresh.", "review")
        }
        if (exam != null && exam.date - today in listOf(1L, 3L, 7L) && hour in 8..11)
            Notify.show(ctx, 3002, Notify.CH_REMIND, "${exam.name} in ${exam.date - today} day(s)", "Weak chapters first. Open the revision plan.", "exams")
        val s = Repo.streakNow()
        if (hour >= 20 && !s.todayDone && s.current > 0) Notify.show(ctx, 3003, Notify.CH_TEACHER, "🔥 ${s.current}-day streak at risk", "Ek Pomodoro ya 15 flashcards — abhi karo, warna streak tootegi.", "focus")
        Widgets.refresh(ctx)
        return Result.success()
    }

    companion object {
        fun ensure(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("daily", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<DailyWorker>(3, TimeUnit.HOURS).build())
        }
    }
}
