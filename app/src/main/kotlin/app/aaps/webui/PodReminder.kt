package app.aaps.webui

import app.aaps.core.interfaces.alerts.AlertChoice
import app.aaps.core.interfaces.alerts.AlertLifetime
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.alerts.CoreAlert
import app.aaps.core.interfaces.alerts.chosenFor
import app.aaps.core.interfaces.rx.bus.RxBus
import app.aaps.core.interfaces.rx.events.EventPumpStatusChanged
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.keys.interfaces.TextRef
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.onStart
import kotlin.math.roundToInt

/**
 * Two reminders that the Omnipod controller has too: a pod was stopped and no new one is active, and "measure the glucose"
 * some time after a dose. Both are booked with the alerts, so they come also when the app does not run then. It only reads
 * the state of the pod, and sends nothing to it.
 */
@SingleIn(AppScope::class)
@Inject
class PodReminder(
    private val alerts: Alerts,
    private val rxBus: RxBus,
    private val prefs: WebUiPrefs,
    private val dateUtil: DateUtil,
    podControls: Set<PodControl>
) {

    private val pod = podControls.firstOrNull()

    /** Null until the first look: a start of the app with no pod is not a pod that was stopped. */
    private var wasActive: Boolean? = null

    /** Runs until it is cancelled. */
    suspend fun watch() = rxBus.toFlow(EventPumpStatusChanged::class).onStart { look() }.collect { look() }

    internal fun look() {
        val active = pod?.takeIf { it.inUse() }?.info()?.active ?: return
        val before = wasActive
        wasActive = active
        when {
            active && before != true  -> {
                alerts.unschedule(CoreAlert.NO_ACTIVE_POD.source, CoreAlert.NO_ACTIVE_POD.key)
                CoreAlert.NO_ACTIVE_POD.resolve(alerts)
            }

            !active && before == true -> {
                val at = dateUtil.now() + WAIT_MS
                alerts.schedule(CoreAlert.NO_ACTIVE_POD.alert(AlertLifetime.CONDITION, TextRef.Literal("Du får ingen basal. Sett på en ny pod."), at), at)
            }
        }
    }

    /** After a dose that the pod gave. A new dose moves the reminder. */
    fun dosed() {
        if (chosenFor(CoreAlert.CHECK_BG, alerts.choices.value) == AlertChoice.OFF) return
        val minutes = prefs.checkAfterDose.roundToInt()
        val at = dateUtil.now() + minutes * 60_000L
        val since = if (minutes % 60 == 0) "${minutes / 60} t" else "$minutes min"
        alerts.schedule(CoreAlert.CHECK_BG.alert(AlertLifetime.EVENT, TextRef.Literal("Det er $since siden dosen."), at), at)
    }

    private companion object {

        /** Changing the pod takes some minutes. */
        const val WAIT_MS = 15 * 60_000L
    }
}
