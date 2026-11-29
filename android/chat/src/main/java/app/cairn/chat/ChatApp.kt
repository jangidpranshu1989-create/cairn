package app.cairn.chat

import android.app.Application
import app.cairn.chat.data.Store

class ChatApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        Store.init(this)
    }
    companion object { lateinit var instance: ChatApp; private set }
}
