package app.kairo

import android.app.Application
import app.kairo.l10n.L
import app.kairo.l10n.Lang
import app.kairo.system.CrashLog
import app.kairo.system.Kairo
import app.kairo.system.KairoWidget
import app.kairo.system.Workers

class KairoApp : Application() {
    override fun onCreate() {
        super.onCreate(); instance = this
        CrashLog.install(this)
        val k = Kairo.get(this)
        L.lang = runCatching { Lang.valueOf(k.store.settings.value.lang) }.getOrDefault(Lang.Hinglish)
        k.store.onChange += { KairoWidget.changed(this) }
        Workers.ensure(this)
    }
    companion object { lateinit var instance: KairoApp private set }
}
