package app.myipwidget

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Stores completed charging sessions locally and keeps the current session across process restarts. */
object BatteryHistory {
    data class Session(
        val startedAt: Long,
        val startLevel: Int,
        val endedAt: Long?,
        val endLevel: Int?,
    ) {
        val isOngoing: Boolean get() = endedAt == null
    }

    private const val PREFS = "battery_history"
    private const val OPEN_SESSION = "open_session"
    private const val SESSIONS = "sessions"
    private const val MAX_SESSIONS = 100

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun currentLevel(context: Context): Int? {
        val battery = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        return if (level >= 0) (level * 100 / scale).coerceIn(0, 100) else null
    }

    /** Seed an in-progress session on first launch, and recover one after Android recreates the process. */
    fun syncCurrentState(context: Context) {
        val battery = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        if (plugged && (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)) {
            startIfNeeded(context, currentLevel(context) ?: return)
        } else if (prefs(context).contains(OPEN_SESSION)) {
            finish(context, currentLevel(context) ?: 0)
        }
    }

    fun onPowerConnected(context: Context) {
        val level = currentLevel(context) ?: return
        startIfNeeded(context, level)
    }

    fun onPowerDisconnected(context: Context) {
        val level = currentLevel(context) ?: 0
        finish(context, level)
    }

    @Synchronized
    private fun startIfNeeded(context: Context, level: Int) {
        val p = prefs(context)
        if (p.contains(OPEN_SESSION)) return
        p.edit().putString(OPEN_SESSION, JSONObject()
            .put("startedAt", System.currentTimeMillis())
            .put("startLevel", level.coerceIn(0, 100)).toString()).apply()
    }

    @Synchronized
    private fun finish(context: Context, level: Int) {
        val p = prefs(context)
        val json = p.getString(OPEN_SESSION, null) ?: return
        try {
            val open = JSONObject(json)
            val session = Session(
                open.getLong("startedAt"),
                open.getInt("startLevel").coerceIn(0, 100),
                System.currentTimeMillis(),
                level.coerceIn(0, 100),
            )
            val all = readCompleted(p.getString(SESSIONS, null)).toMutableList()
            all.add(session)
            val encoded = JSONArray()
            all.takeLast(MAX_SESSIONS).forEach { encoded.put(it.toJson()) }
            p.edit().remove(OPEN_SESSION).putString(SESSIONS, encoded.toString()).apply()
        } catch (_: Exception) {
            p.edit().remove(OPEN_SESSION).apply()
        }
    }

    fun sessions(context: Context): List<Session> {
        val p = prefs(context)
        val completed = readCompleted(p.getString(SESSIONS, null))
        val open = try {
            p.getString(OPEN_SESSION, null)?.let {
                val obj = JSONObject(it)
                Session(obj.getLong("startedAt"), obj.getInt("startLevel").coerceIn(0, 100), null, null)
            }
        } catch (_: Exception) { null }
        return (completed + listOfNotNull(open)).sortedByDescending { it.startedAt }
    }

    private fun readCompleted(raw: String?): List<Session> {
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                try {
                    val obj = array.getJSONObject(index)
                    Session(obj.getLong("startedAt"), obj.getInt("startLevel").coerceIn(0, 100), obj.getLong("endedAt"), obj.getInt("endLevel").coerceIn(0, 100))
                } catch (_: Exception) { null }
            }
        } catch (_: Exception) { emptyList() }
    }

    private fun Session.toJson() = JSONObject()
        .put("startedAt", startedAt)
        .put("startLevel", startLevel)
        .put("endedAt", endedAt)
        .put("endLevel", endLevel)
}

/** Receives system plug/unplug events even when the main screen is not open. */
class BatteryHistoryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_POWER_CONNECTED -> BatteryHistory.onPowerConnected(context)
            Intent.ACTION_POWER_DISCONNECTED -> BatteryHistory.onPowerDisconnected(context)
        }
    }
}

/** Displays charging sessions when the battery card on the main screen is tapped. */
object BatteryHistoryDialog {
    private fun dp(activity: Activity, value: Int) = (value * activity.resources.displayMetrics.density).toInt()

    fun show(activity: Activity) {
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 8), dp(activity, 20), dp(activity, 4))
        }
        val entries = BatteryHistory.sessions(activity)
        if (entries.isEmpty()) {
            body.addView(TextView(activity).apply {
                text = activity.getString(R.string.charge_history_empty)
                textSize = 14f
                setPadding(0, dp(activity, 8), 0, dp(activity, 8))
            })
        } else {
            val dateFormat = SimpleDateFormat("yyyy/MM/dd  HH:mm", Locale.getDefault())
            for ((index, session) in entries.withIndex()) {
                val endLevel = session.endLevel
                val amount = if (endLevel == null) null else endLevel - session.startLevel
                val details = if (session.isOngoing) {
                    activity.getString(R.string.charge_history_ongoing, session.startLevel, endLevelNow(activity))
                } else {
                    activity.getString(R.string.charge_history_levels, session.startLevel, endLevel, amount ?: 0)
                }
                body.addView(TextView(activity).apply {
                    text = details
                    textSize = 15f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    gravity = Gravity.END
                    setPadding(0, dp(activity, 8), 0, dp(activity, 2))
                })
                val started = dateFormat.format(Date(session.startedAt))
                val timeText = if (session.endedAt == null) {
                    activity.getString(R.string.charge_history_started, started)
                } else {
                    val ended = dateFormat.format(Date(session.endedAt))
                    activity.getString(R.string.charge_history_time, started, ended)
                }
                body.addView(TextView(activity).apply {
                    text = timeText
                    textSize = 12f
                    alpha = 0.75f
                    gravity = Gravity.END
                    setPadding(0, 0, 0, dp(activity, 8))
                })
                if (index != entries.lastIndex) {
                    body.addView(View(activity).apply { setBackgroundColor(0x33888888) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 1)))
                }
            }
        }
        AlertDialog.Builder(activity)
            .setTitle(R.string.charge_history_title)
            .setView(ScrollView(activity).apply { addView(body) })
            .setPositiveButton(R.string.detail_close, null)
            .show()
    }

    private fun endLevelNow(context: Context): Int {
        val battery = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return 0
        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
        val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        return (level * 100 / scale).coerceIn(0, 100)
    }
}
