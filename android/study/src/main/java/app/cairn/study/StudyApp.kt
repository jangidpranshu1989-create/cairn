package app.cairn.study

import android.app.Application
import app.cairn.study.data.Prefs
import app.cairn.study.data.StudyDb
import app.cairn.study.service.Alarms
import app.cairn.study.service.DailyWorker
import app.cairn.study.service.Notify

class StudyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        app = this
        db = StudyDb.get(this)
        prefs = Prefs(this)
        Notify.channels(this)
        DailyWorker.ensure(this)
        Alarms.rescheduleAll(this)
    }

    companion object {
        lateinit var app: StudyApp; private set
        lateinit var db: StudyDb; private set
        lateinit var prefs: Prefs; private set
    }
}
