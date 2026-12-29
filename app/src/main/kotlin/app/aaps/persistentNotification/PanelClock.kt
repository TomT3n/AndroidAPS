package app.aaps.persistentNotification

import android.app.AlarmManager
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat
import app.aaps.webui.WebUiRules

/**
 * Calls [onTime] when the panel must be drawn again although nothing happened in the app, and [onScreen] when the screen goes
 * on or off, or Bluetooth does: then the user looks at it, and there is no time to work anything out.
 *
 * The panel follows events, and a lost sensor sends none. So the last value stood there as if it was new. While the screen
 * is on, the panel is drawn each minute, and at once when the screen goes on. While it is off, the phone wakes the app when
 * the last reading gets late and when it gets too old: the lock screen and the status bar can be seen without a touch.
 */
class PanelClock(private val context: Context, private val onScreen: () -> Unit, private val onTime: () -> Unit) {

    private var booked = 0L
    private val alarms get() = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = if (intent.action in AT_ONCE) onScreen() else onTime()
    }

    @Synchronized
    fun start() {
        val times = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(ACTION_AGE)
        }
        ContextCompat.registerReceiver(context, receiver, times, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** Off, or always on: the user has not woken the phone. */
    fun isScreenOff(): Boolean = context.getSystemService(PowerManager::class.java)?.isInteractive == false

    @Synchronized
    fun stop() {
        // Not registered when the start did not come that far
        runCatching { context.unregisterReceiver(receiver) }
        alarms?.cancel(intent())
        booked = 0L
    }

    /** @param reading the time of the last reading, or null without one. */
    @Synchronized
    fun bookNextChange(reading: Long?, now: Long) {
        val at = reading?.let { WebUiRules.nextAgeChange(it, now) } ?: return
        if (at == booked) return
        val manager = alarms ?: return
        // Without the right to exact alarms the phone may come some minutes late. The screen going on still draws the panel
        if (manager.canScheduleExactAlarms()) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent())
        else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent())
        booked = at
    }

    private fun intent(): PendingIntent =
        PendingIntent.getBroadcast(context, 0, Intent(ACTION_AGE).setPackage(context.packageName), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private companion object {

        const val ACTION_AGE = "app.aaps.persistentNotification.AGE"
        val AT_ONCE = setOf(Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF, BluetoothAdapter.ACTION_STATE_CHANGED)
    }
}
