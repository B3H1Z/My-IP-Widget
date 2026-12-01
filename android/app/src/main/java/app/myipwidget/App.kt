package app.myipwidget

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.View

/** App-wide initialization and wiring for UI that is shared across screens. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        PersianDate.hijriShift = Prefs.hijriShift(this)
        BatteryHistory.syncCurrentState(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                val batteryCard = activity.findViewById<View?>(R.id.card_battery) ?: return
                batteryCard.isClickable = true
                batteryCard.isFocusable = true
                batteryCard.setOnClickListener { BatteryHistoryDialog.show(activity) }
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}
