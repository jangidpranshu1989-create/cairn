package app.kairo.system

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import app.kairo.agent.*
import app.kairo.core.CalEvent
import app.kairo.data.*
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** Wires the app together once per process: store, vault, AI, browser bridge, agent, scheduling. */
class Kairo private constructor(val ctx: Context) {
    val zone: ZoneId = ZoneId.systemDefault()
    val store = Store(File(ctx.filesDir, "kairo"))
    val vault = Vault(File(ctx.noBackupFilesDir, "vault.json"))
    val bridge = Bridge(ctx)
    val cloud = Cloud(ctx, onUsage = { limit -> store.countAi(limit) }, noTraining = { store.settings.value.trainingOptOut })
    val notifier = Notifier(ctx)

    val host = object : AgentHost {
        override fun schedule(runId: String, delayMs: Long) = Workers.run(ctx, runId, delayMs)
        override fun needsYou(run: Run) = notifier.needsYou(run)
        override fun finished(run: Run) = notifier.finished(run)
        override fun calendarAllowed() = hasCalendar()
        override fun calendar(fromDays: Int, days: Int): List<CalEvent>? = events(LocalDate.now(zone).plusDays(fromDays.toLong()), days)
        override fun addGoal(g: Goal) = Workers.goals(ctx)
        override fun export(d: Doc, format: String): File? = runCatching { when (format) {
            "docx" -> Exporter.docx(ctx, d, Exporter.saved(ctx)); "md" -> Exporter.md(ctx, d, Exporter.saved(ctx)); else -> Exporter.pdf(ctx, d, Exporter.saved(ctx)) } }.getOrNull()
        override suspend fun download(url: String, name: String): Pair<File, String> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Downloader.fetch(url, name, Exporter.saved(ctx)) }
    }
    val agent = Agent(store, vault, { m, t -> cloud.chat(m, t) }, bridge, host, zone)

    fun hasCalendar() = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Calendar instances (recurring events expanded) from the phone's calendar provider. Read-only. */
    fun events(from: LocalDate, days: Int): List<CalEvent>? {
        if (!hasCalendar()) return null
        val start = from.atStartOfDay(zone).toInstant().toEpochMilli(); val end = from.plusDays(days.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, start); ContentUris.appendId(it, end) }.build()
        val proj = arrayOf(CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.AVAILABILITY, CalendarContract.Instances.CALENDAR_DISPLAY_NAME, CalendarContract.Instances.CALENDAR_ID)
        val allowed = store.settings.value.accounts.filter { it.connector == "calendar" }.associate { it.id to it.access }
        return runCatching {
            ctx.contentResolver.query(uri, proj, null, null, CalendarContract.Instances.BEGIN)?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val calId = c.getLong(7).toString()
                        // Per-account access: a calendar set to "None" is never read.
                        if (allowed[calId] == Access.None) continue
                        add(CalEvent(c.getLong(0).toString() + "@" + c.getLong(2), c.getString(1).orEmpty(), c.getLong(2), c.getLong(3), c.getInt(4) == 1,
                            c.getInt(5) != CalendarContract.Instances.AVAILABILITY_FREE, c.getString(6).orEmpty()))
                    }
                }
            }
        }.getOrNull()
    }

    /** The phone's calendars, for per-account access in Connected apps. */
    fun calendars(): List<Pair<String, String>> {
        if (!hasCalendar()) return emptyList()
        return runCatching { ctx.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, CalendarContract.Calendars.ACCOUNT_NAME), null, null, null)?.use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0).toString() to "${c.getString(1)} · ${c.getString(2)}") } } }.getOrNull().orEmpty()
    }

    companion object {
        @Volatile private var inst: Kairo? = null
        fun get(ctx: Context): Kairo = inst ?: synchronized(this) { inst ?: Kairo(ctx.applicationContext).also { inst = it } }
    }
}
