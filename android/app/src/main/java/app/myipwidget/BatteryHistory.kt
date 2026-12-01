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
import java.util.concurrent.Executors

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

    // Keep events ordered even if Android delivers plug/unplug broadcasts back-to-back.
    private val receiverExecutor = Executors.newSingleThreadExecutor()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Read a real percentage only when Android provides a valid level and scale. */
    fun currentLevel(context: Context): Int? {
        val battery = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0 || level > scale) return null
        return (level * 100 / scale).coerceIn(0, 100)
    }

    /** Seed an in-progress session on first launch, and recover one after Android recreates the process. */
    fun syncCurrentState(context: Context) {
        val battery = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val level = currentLevel(context) ?: return
        val plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        if (plugged) {
            startIfNeeded(context, level, System.currentTimeMillis())
        } else {
            finish(context, level, System.currentTimeMillis())
        }
    }

    /** Called after the receiver has captured the system's power transition and battery level. */
    fun enqueuePowerEvent(context: Context, connected: Boolean, level: Int?, eventTime: Long = System.currentTimeMillis()) {
        val app = context.applicationContext
        receiverExecutor.execute {
            if (connected) {
                if (level != null) startIfNeeded(app, level, eventTime)
            } else if (level != null) {
                finish(app, level, eventTime)
            }
        }
    }

    @Synchronized
    private fun startIfNeeded(context: Context, level: Int, startedAt: Long) {
        if (level !in 0..100 || startedAt <= 0L) return
        val p = prefs(context)
        if (p.contains(OPEN_SESSION)) return
        val open = JSONObject()
            .put("startedAt", startedAt)
            .put("startLevel", level)
        // commit() is intentional: a manifest receiver may be killed immediately after it returns.
        p.edit().putString(OPEN_SESSION, open.toString()).commit()
    }

    @Synchronized
    private fun finish(context: Context, level: Int, endedAt: Long) {
        if (level !in 0..100 || endedAt <= 0L) return
        val p = prefs(context)
        val rawOpen = p.getString(OPEN_SESSION, null) ?: return
        try {
            val open = JSONObject(rawOpen)
            val startedAt = open.getLong("startedAt")
            val startLevel = open.getInt("startLevel")
            // Reject malformed, duplicate, or zero-duration events instead of persisting a partial record.
            if (startedAt <= 0L || startLevel !in 0..100 || endedAt <= startedAt) return

            val all = readCompleted(p.getString(SESSIONS, null)).toMutableList()
            if (all.any { it.startedAt == startedAt }) {
                p.edit().remove(OPEN_SESSION).commit()
                return
            }
            all.add(Session(startedAt, startLevel, endedAt, level))
            val encoded = JSONArray()
            all.sortedBy { it.startedAt }.takeLast(MAX_SESSIONS).forEach { encoded.put(it.toJson()) }
            // Update the history and clear the open marker atomically. If disk write fails, keep the open session.
            p.edit().putString(SESSIONS, encoded.toString()).remove(OPEN_SESSION).commit()
        } catch (_: Exception) {
            // Remove an unreadable marker; never turn it into a fabricated 0%-to-0% session.
            p.edit().remove(OPEN_SESSION).commit()
        }
    }

    fun sessions(context: Context): List<Session> {
        val p = prefs(context)
        val completed = readCompleted(p.getString(SESSIONS, null))
        val open = try {
            p.getString(OPEN_SESSION, null)?.let {
                val obj = JSONObject(it)
                val startedAt = obj.getLong("startedAt")
                val startLevel = obj.getInt("startLevel")
                if (startedAt > 0L && startLevel in 0..100) Session(startedAt, startLevel, null, null) else null
            }
        } catch (_: Exception) { null }
        return (completed + listOfNotNull(open)).distinctBy { it.startedAt }.sortedByDescending { it.startedAt }
    }

    private fun readCompleted(raw: String?): List<Session> {
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                try {
                    val obj = array.getJSONObject(index)
                    val startedAt = obj.getLong("startedAt")
                    val startLevel = obj.getInt("startLevel")
                    val endedAt = obj.getLong("endedAt")
                    val endLevel = obj.getInt("endLevel")
                    if (startedAt <= 0L || endedAt <= startedAt || startLevel !in 0..100 || endLevel !in 0..100) null
                    else Session(startedAt, startLevel, endedAt, endLevel)
                } catch (_: Exception) { null }
            }.distinctBy { it.startedAt }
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
        val connected = when (intent.action) {
            Intent.ACTION_POWER_CONNECTED -> true
            Intent.ACTION_POWER_DISCONNECTED -> false
            else -> return
        }
        // Capture the level and event time before handing work off; do not assume power broadcasts contain extras.
        BatteryHistory.enqueuePowerEvent(context, connected, BatteryHistory.currentLevel(context), System.currentTimeMillis())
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
        // Reconcile any transition missed while the process was stopped before reading the durable history.
        BatteryHistory.syncCurrentState(activity)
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
                    activity.getString(R.string.charge_history_ongoing, session.startLevel, BatteryHistory.currentLevel(activity) ?: session.startLevel)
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
}
