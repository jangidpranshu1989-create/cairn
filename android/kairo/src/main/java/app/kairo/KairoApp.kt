package app.kairo

import android.app.Application

class KairoApp : Application() {
    override fun onCreate() { super.onCreate(); instance = this }
    companion object { lateinit var instance: KairoApp private set }
}
