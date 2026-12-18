package app.kairo.system

import android.content.Context
import android.os.Build
import app.kairo.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * If Kairo ever closes on its own, the stack trace is kept on the phone (never uploaded) so the next launch can offer
 * "Share report". This is how a "Kairo keeps stopping" gets a real root cause instead of a guess.
 */
object CrashLog {
    private fun file(ctx: Context) = File(ctx.filesDir, "last_crash.txt")

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { file(app).writeText(format(t.name, e)) }
            previous?.uncaughtException(t, e)
        }
    }

    fun format(thread: String, e: Throwable): String {
        val sw = StringWriter(); e.printStackTrace(PrintWriter(sw))
        return "Kairo ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}\n" +
            "thread: $thread · ${java.util.Date()}\n\n" + sw.toString().take(12_000)
    }

    fun last(ctx: Context): String? = file(ctx).takeIf { it.exists() }?.readText()
    fun clear(ctx: Context) { file(ctx).delete() }
}
