package app.aaps.webui

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat
import app.aaps.core.interfaces.alerts.Alert
import app.aaps.core.interfaces.alerts.AlertLifetime
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.alerts.CoreAlert
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.pump.BolusProgressData
import app.aaps.core.interfaces.queue.CommandQueue
import app.aaps.core.interfaces.rx.bus.RxBus
import app.aaps.core.interfaces.rx.events.EventPumpStatusChanged
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.keys.interfaces.TextRef
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * Keeps the alarm tone of a failed pod short, or keeps it from starting.
 *
 * The pod makes that tone itself and has no setting for it. It ends when the pod is deactivated. So this asks the pod more
 * often when it is nearly empty or nearly out of time, and deactivates it as soon as it reports a fault: a pod with a fault
 * gives no insulin any more. When the user chose that too, it deactivates a working pod just before it runs empty or out of
 * time. For a sudden fault it also listens for the signal of the pod, see [PodFaultListener]. Both are off until the user turns them on, and the phone always tells what was done.
 */
@SingleIn(AppScope::class)
@Inject
class PodGuard(
    private val context: Context,
    private val prefs: WebUiPrefs,
    private val commandQueue: CommandQueue,
    private val bolusProgressData: BolusProgressData,
    private val alerts: Alerts,
    private val rxBus: RxBus,
    private val dateUtil: DateUtil,
    private val aapsLogger: AAPSLogger,
    private val listener: PodFaultListener,
    podControls: Set<PodControl>
) {

    private val pod = podControls.firstOrNull()

    /** Many events while a check runs make one more check. */
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var scope: CoroutineScope? = null

    /** Failed tries in a row. A pod out of reach is asked less often, so the phone does not search all the time. */
    private var failures = 0
    private var lastTry = 0L
    @Volatile private var booked: Long? = null

    /** The pod sent its fault signal, and has not been asked since. */
    @Volatile private var heard = false

    /** The signal came but the pod told of no fault. Until then it is not listened for, or the pod would be asked all the time. */
    private var deafUntil = 0L

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            wakeUp()
        }
    }

    private fun wakeUp() {
        // Until the command queue has its own wake lock
        context.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AAPS:PodGuard")?.acquire(WAKE_MS)
        wake.trySend(Unit)
    }

    @Synchronized
    fun start() {
        if (scope != null) return
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION_CHECK), ContextCompat.RECEIVER_NOT_EXPORTED)
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { running ->
            running.launch { rxBus.toFlow(EventPumpStatusChanged::class).collect { wake.trySend(Unit) } }
            running.launch {
                for (signal in wake) {
                    try {
                        book(check())
                        listenForFault()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        aapsLogger.error(LTag.PUMP, "Pod guard failed, it tries again", e)
                        book(dateUtil.now() + WebUiRules.POD_CHECK_MS)
                    }
                }
            }
        }
        wake.trySend(Unit)
    }

    @Synchronized
    fun stop() {
        scope?.cancel() ?: return
        scope = null
        runCatching { context.unregisterReceiver(receiver) }
        listener.stop()
        book(null)
    }

    /** After a change of the user's choices. */
    fun checkSoon() {
        failures = 0
        lastTry = 0L
        wake.trySend(Unit)
    }

    /** Only for a pod that works, and only with the choice of the user. Never during a pod change. */
    internal fun listenForFault() {
        val control = pod?.takeIf { prefs.stopTone && it.inUse() && it.info().active }
        val signal = control?.faultSignal()
        if (signal == null || heard || dateUtil.now() < deafUntil) listener.stop()
        else listener.listen(signal) {
            heard = true
            wakeUp()
        }
    }

    /** What was left at the read before the last one, see [WebUiRules.podBeepsAt]. Over 50 U counts as much. */
    private var leftBefore: Double? = null
    private var leftNow: Double? = null
    private var leftAt = 0L

    private fun remember(info: PodInfo) {
        if (info.lastContact == leftAt) return
        leftBefore = leftNow.takeIf { leftAt > 0L }
        leftNow = info.reservoir ?: Double.MAX_VALUE
        leftAt = info.lastContact
    }

    /** Null: the pod is not expected to beep. */
    private fun beepsAt(control: PodControl, info: PodInfo): Long? {
        remember(info)
        return WebUiRules.podBeepsAt(info, control.beeps(), control.lowReservoirUnits, control.basalRate(), control.reminderHoursBeforeExpiry, leftBefore)
    }

    /** Does what is due now. Returns when to look again, or null when there is nothing to watch. */
    internal suspend fun check(): Long? {
        val control = pod?.takeIf { it.inUse() } ?: return null
        val guards = prefs.stopTone || prefs.stopBeforeAlarm
        val now = dateUtil.now()
        val info = control.info()
        // During a pod change the user has the pod in hand, and the change has its own steps
        val fault = info.step == PodStep.COMPLETE && info.alarm != null && info.alarm != ACTIVATION_EXCEEDED
        if (!info.active) heard = false
        if (!info.active && !fault) {
            failures = 0
            return null
        }
        val early = info.active && prefs.stopBeforeAlarm && WebUiRules.podEndsNow(info.reservoir, info.activatedAt, now)
        if (guards && fault && info.canBeStopped || early) {
            val due = lastTry + WebUiRules.podRetryMs(failures)
            if (failures > 0 && now < due) return due
            // Never into a dose, and a command that runs now ends first. Its end is an event that comes here again
            if (bolusProgressData.state.value != null || commandQueue.performing() != null) return now + SHORT_MS
            lastTry = now
            aapsLogger.warn(LTag.PUMP, "Pod guard deactivates the pod: ${info.alarm ?: "it is about to end, reservoir ${info.reservoir}"}")
            if (control.deactivate().success) {
                failures = 0
                tell(info.alarm)
                return null
            }
            failures++
            return dateUtil.now() + WebUiRules.podRetryMs(failures)
        }
        if (fault) return null
        fun wait(of: PodInfo, at: Long): Long? =
            listOfNotNull(WebUiRules.podCheckMs(of.reservoir, of.activatedAt, at).takeIf { guards }, beepsAt(control, of)?.let { it - of.lastContact }).minOrNull()

        val wait = if (heard) 0L else wait(info, now) ?: return null
        val due = if (failures > 0) lastTry + maxOf(wait.coerceAtMost(WebUiRules.POD_CHECK_MS), WebUiRules.podRetryMs(failures)) else info.lastContact + wait
        if (now < due) return due
        if (commandQueue.performing() != null || commandQueue.size() > 0) return now + SHORT_MS
        lastTry = now
        commandQueue.readStatus("pod guard")
        val after = control.info()
        // A pod in alarm answers too, but the command may say that it failed
        if (after.lastContact > info.lastContact || after.alarm != null) {
            failures = 0
            if (heard && after.alarm == null) {
                aapsLogger.warn(LTag.PUMP, "The pod sent its fault signal, but it tells of no fault")
                deafUntil = dateUtil.now() + WebUiRules.POD_CHECK_MS
            }
            heard = false
        } else failures++
        // At once when the answer was a fault
        return if (guards && after.alarm != null || failures == 0 && prefs.stopBeforeAlarm && WebUiRules.podEndsNow(after.reservoir, after.activatedAt, dateUtil.now())) check()
        else dateUtil.now() + if (failures > 0) maxOf(wait.coerceAtMost(WebUiRules.POD_CHECK_MS), WebUiRules.podRetryMs(failures)) else wait(after, dateUtil.now()) ?: return null
    }

    private fun tell(alarm: String?) {
        val why = when {
            alarm == null                                    -> "Appen stoppet podden før alarmen"
            "EMPTY" in alarm                                 -> "Podden er tom"
            "OCCL" in alarm                                  -> "Podden er tilstoppet"
            "PUMP_EXPIRED" in alarm || "POD_EXPIRED" in alarm -> "Podden er utløpt"
            else                                             -> "Podden har en feil"
        }
        alerts.raise(
            Alert(
                kind = CoreAlert.POD_STOPPED_BY_APP, key = CoreAlert.POD_STOPPED_BY_APP.key, severity = CoreAlert.POD_STOPPED_BY_APP.severity, title = TextRef.Literal(why),
                text = TextRef.Literal("Du får ingen basal. Bytt pod nå."), raisedAt = dateUtil.now(), lifetime = AlertLifetime.EVENT
            )
        )
    }

    private fun book(at: Long?) {
        if (at == booked) return
        booked = at
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(context, 0, Intent(ACTION_CHECK).setPackage(context.packageName), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        when {
            at == null                       -> alarms.cancel(intent)
            alarms.canScheduleExactAlarms()  -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
            else                             -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        }
    }

    private companion object {

        const val ACTION_CHECK = "app.aaps.webui.POD_CHECK"
        const val ACTIVATION_EXCEEDED = "ACTIVATION_TIME_EXCEEDED"
        const val WAKE_MS = 20_000L
        const val SHORT_MS = 15_000L
    }
}
