package app.myipwidget

import android.app.Application

/** Runs once when the app's process starts (before the widget, the service or the screen). */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        PersianDate.hijriShift = Prefs.hijriShift(this)
    }
}
