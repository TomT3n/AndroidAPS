package app.aaps.plugins.source.dexcomshare

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat

/**
 * Wakes the phone for the next question to the server. A coroutine `delay` stands still while the phone sleeps, and then
 * the readings would come late in the night.
 */
class ShareAlarm(private val context: Context, private val onAlarm: () -> Unit) {

    private val action = "${context.packageName}.DEXCOM_SHARE_READ"
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val wakeLock = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AAPS:DexcomShare")
        .apply { setReferenceCounted(false) }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            keepAwake()
            onAlarm()
        }
    }

    fun start() {
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun stop() {
        alarmManager.cancel(pendingIntent())
        runCatching { context.unregisterReceiver(receiver) }
        letSleep()
    }

    /** Keeps the phone awake for one question. Ends by itself, so a lost answer does not empty the battery. */
    fun keepAwake() = wakeLock.acquire(AWAKE_MS)

    fun letSleep() {
        if (wakeLock.isHeld) wakeLock.release()
    }

    /** Replaces the alarm that was set before. */
    fun setIn(waitMs: Long) {
        val at = SystemClock.elapsedRealtime() + waitMs
        if (alarmManager.canScheduleExactAlarms()) alarmManager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pendingIntent())
        else alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pendingIntent())
    }

    private fun pendingIntent(): PendingIntent =
        PendingIntent.getBroadcast(context, 0, Intent(action).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private companion object {

        const val AWAKE_MS = 60_000L
    }
}
