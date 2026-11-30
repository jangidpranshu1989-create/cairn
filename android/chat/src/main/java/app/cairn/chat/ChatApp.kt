package app.cairn.chat

import android.app.Application
import app.cairn.chat.data.Store

class ChatApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        Store.init(this)
        app.cairn.chat.ui.Replies.channels(this)
        app.cairn.chat.data.Chat.onBusy = { app.cairn.chat.ui.Replies.busy(this, it) }
        app.cairn.chat.data.Chat.onReplied = { tid, title, text -> app.cairn.chat.ui.Replies.replied(this, tid, title, text) }
    }
    companion object { lateinit var instance: ChatApp; private set }
}
