package app.kairo.system

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.provider.CalendarContract
import androidx.work.*
import app.kairo.agent.CloudException
import app.kairo.core.AuditLog
import app.kairo.data.RunStatus
import app.kairo.l10n.S
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * Background work that survives the app closing and the phone restarting (WorkManager persists it):
 * - RunWorker: one per task, resumes from the task's checkpoint; waits for network (offline queue).
 * - BriefWorker: the daily brief at the user's time, rescheduling itself; retried with backoff on failure.
 * - CalendarWorker: fires when the calendar provider changes (content-URI trigger, not polling).
 * - GoalWorker: long-term goals on their own schedule.
 */
object Workers {
    private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun run(ctx: Context, runId: String, delayMs: Long = 0) {
        val req = OneTimeWorkRequestBuilder<RunWorker>().setInputData(workDataOf("run" to runId)).setConstraints(net)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS).addTag("run").addTag("run-$runId")
            .apply { if (delayMs > 0) setInitialDelay(delayMs, TimeUnit.MILLISECONDS) }.build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("run-$runId", if (delayMs > 0) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }
    fun cancelRun(ctx: Context, runId: String) { WorkManager.getInstance(ctx).cancelUniqueWork("run-$runId") }
    fun isQueued(ctx: Context, runId: String): Boolean = runCatching {
        WorkManager.getInstance(ctx).getWorkInfosForUniqueWork("run-$runId").get().any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.BLOCKED }
    }.getOrDefault(false)

    fun brief(ctx: Context, replace: Boolean = false) {
        val s = Kairo.get(ctx).store.settings.value
        val now = ZonedDateTime.now(); var at = now.withHour(s.briefHour).withMinute(s.briefMinute).withSecond(0).withNano(0)
        if (!at.isAfter(now)) at = at.plusDays(1)
        val req = OneTimeWorkRequestBuilder<BriefWorker>().setInitialDelay(Duration.between(now, at).toMillis(), TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES).addTag("brief").build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("brief", if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, req)
    }
    fun briefNow(ctx: Context) { WorkManager.getInstance(ctx).enqueueUniqueWork("brief-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<BriefWorker>().setInputData(workDataOf("now" to true)).build()) }

    fun calendar(ctx: Context) {
        if (!Kairo.get(ctx).hasCalendar()) return
        val c = Constraints.Builder().addContentUriTrigger(CalendarContract.Events.CONTENT_URI, true).addContentUriTrigger(CalendarContract.Instances.CONTENT_URI, true)
            .setTriggerContentUpdateDelay(Duration.ofSeconds(5)).setTriggerContentMaxDelay(Duration.ofMinutes(2)).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("calendar", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<CalendarWorker>().setConstraints(c).build())
    }

    fun goals(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("goals", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<GoalWorker>(1, TimeUnit.HOURS).setConstraints(net).build())
    }

    /** App start and boot: make sure every schedule exists, and resume tasks that were mid-way. */
    fun ensure(ctx: Context) {
        brief(ctx); calendar(ctx); goals(ctx)
        val k = Kairo.get(ctx)
        k.store.runs.value.filter { it.active && !it.paused && it.pending == null && it.ask == null }.forEach { if (!isQueued(ctx, it.id)) run(ctx, it.id) }
    }
}

class RunWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    private val k = Kairo.get(ctx)
    private val runId get() = inputData.getString("run").orEmpty()

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val n = k.notifier.running(k.store.run(runId)?.title.orEmpty())
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(runId.hashCode() xor 0x5151, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(runId.hashCode() xor 0x5151, n)
    }

    override suspend fun doWork(): Result {
        if (k.store.run(runId) == null) return Result.success()
        // Long tasks keep a visible "working" notification. Android may refuse this from the background; the work still runs.
        runCatching { setForeground(getForegroundInfo()) }
        return try {
            k.agent.work(runId); Result.success()
        } catch (e: CloudException) {
            if (e.quota) { k.store.updateRun(runId) { it.copy(status = RunStatus.Paused, paused = true, sentence = S.usageOut()) }; k.store.audit.append(AuditLog.Type.Failed, runId, "AI daily limit reached"); Result.success() }
            else if (runAttemptCount < 4) { k.store.updateRun(runId) { it.copy(events = it.events + app.kairo.data.RunEvent(System.currentTimeMillis(), "retry", app.kairo.core.HumanError.of(e.message)())) }; Result.retry() }
            else { fail(e.message); Result.success() }
        } catch (e: java.io.IOException) {
            // Offline or a dropped connection: WorkManager waits for the network and retries with backoff.
            k.store.updateRun(runId) { it.copy(events = it.events + app.kairo.data.RunEvent(System.currentTimeMillis(), "retry", app.kairo.core.HumanError.of(e.toString())())) }
            if (runAttemptCount < 8) Result.retry() else { fail(e.message); Result.success() }
        } catch (e: Exception) { fail(e.toString()); Result.success() }
    }

    private fun fail(m: String?) {
        val why = S.hardFail()
        k.store.updateRun(runId) { it.copy(status = RunStatus.Stuck, sentence = why, events = it.events + app.kairo.data.RunEvent(System.currentTimeMillis(), "fail", app.kairo.core.HumanError.of(m)())) }
        k.store.audit.append(AuditLog.Type.Failed, runId, (m ?: "error").take(200)); k.store.run(runId)?.let(k.notifier::needsYou)
    }
}

class BriefWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val k = Kairo.get(applicationContext)
        return try {
            Proactive(k).brief()
            if (!inputData.getBoolean("now", false)) Workers.brief(applicationContext, replace = true) // tomorrow's
            Result.success()
        } catch (e: Exception) {
            k.store.audit.append(AuditLog.Type.Failed, "-", "brief: ${e.message}".take(200))
            if (runAttemptCount < 5) Result.retry() else { Workers.brief(applicationContext, replace = true); Result.failure() }
        }
    }
}

class CalendarWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        runCatching { Proactive(Kairo.get(applicationContext)).calendarChanged() }
        // Content-URI triggers fire once; re-arm for the next change.
        androidx.work.WorkManager.getInstance(applicationContext).enqueueUniqueWork("calendar-rearm", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<RearmWorker>().build())
        return Result.success()
    }
}
class RearmWorker(ctx: Context, p: WorkerParameters) : Worker(ctx, p) { override fun doWork(): Result { Workers.calendar(applicationContext); return Result.success() } }

class GoalWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val k = Kairo.get(applicationContext); val now = System.currentTimeMillis()
        k.store.goals.value.filter { it.active && now - it.lastRun >= it.everyHours * 3_600_000L }.forEach { g ->
            // One task per goal at a time.
            if (k.store.runs.value.any { it.goalId == g.id && (it.active || it.status == RunStatus.NeedsYou) }) return@forEach
            k.store.putGoal(g.copy(lastRun = now))
            k.agent.startRun(g.text.take(48), g.text + "\n(This is a standing goal. Check, and only report or propose something if there's news.)", null, null, g.id)
        }
        return Result.success()
    }
}
