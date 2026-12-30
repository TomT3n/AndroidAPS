package app.aaps.webui

import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.plugin.ActivePlugin
import app.aaps.core.interfaces.receivers.ReceiverStatusStore
import app.aaps.core.interfaces.rx.bus.RxBus
import app.aaps.core.interfaces.rx.events.EventSWUpdate
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.plugins.constraints.objectives.ObjectivesPlugin
import app.aaps.plugins.constraints.objectives.SntpClient
import app.aaps.plugins.constraints.objectives.events.EventObjectivesUpdateGui
import app.aaps.plugins.constraints.objectives.objectives.Objective
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Finishes a goal as soon as all its tasks are done, and starts the next one, so the user does not have to press for it.
 *
 * It decides nothing else: which tasks there are, how long a goal lasts and what a goal opens is as in AAPS. A goal that has
 * to last some days is started and finished by the time of the network, never by the clock of the phone alone. The others
 * have nothing to measure, so they need no network.
 */
@SingleIn(AppScope::class)
@Inject
class ObjectiveProgress(
    private val activePlugin: ActivePlugin,
    private val sntpClient: SntpClient,
    private val receiverStatusStore: ReceiverStatusStore,
    private val prefs: WebUiPrefs,
    private val rxBus: RxBus,
    private val dateUtil: DateUtil,
    private val aapsLogger: AAPSLogger
) {

    private val lock = Mutex()

    /** The time of the network is asked again from this moment on. */
    private var askFrom = 0L
    private var failures = 0

    /** Everything is done, and only the time of the network is missing. */
    @Volatile var waitsForClock = false
        private set

    /** Runs until it is cancelled. */
    suspend fun watch() = coroutineScope {
        // The questions are answered on a screen of AAPS, which tells it this way
        launch { rxBus.toFlow(EventObjectivesUpdateGui::class).collect { look() } }
        while (true) {
            look()
            delay(LOOK_MS)
        }
    }

    suspend fun look() = lock.withLock {
        val objectives = activePlugin.getPluginsList().filterIsInstance<ObjectivesPlugin>().firstOrNull()?.objectives ?: return@withLock
        var waits = false
        while (true) {
            val index = objectives.indexOfFirst { !it.isAccomplished }
            val objective = objectives.getOrNull(index) ?: break
            if (objective.isStarted && !objective.isCompleted()) break
            val starts = !objective.isStarted
            val time = if (objective.lasts) networkTime() else dateUtil.now()
            if (time == null) {
                waits = true
                break
            }
            // The clock of the phone may be ahead: only the true time counts then
            if (!starts && objective.lasts && !objective.isCompleted(time)) break
            if (starts) objective.startedOn = time
            // A moment ago: a goal counts as finished only after its time
            else {
                objective.accomplishedOn = dateUtil.now() - 1000
                prefs.backupDue = true
            }
            aapsLogger.info(LTag.CORE, "Goal ${index + 1} ${if (starts) "started" else "finished"} by itself")
            rxBus.send(EventObjectivesUpdateGui())
            rxBus.send(EventSWUpdate(false))
        }
        waitsForClock = waits
    }

    private val Objective.lasts: Boolean get() = tasks.any { it is Objective.MinimumDurationTask }

    /** Null when there is no answer. It is then asked less and less often. */
    private suspend fun networkTime(): Long? {
        val now = dateUtil.now()
        if (now < askFrom) return null
        receiverStatusStore.updateNetworkStatus()
        val answer = sntpClient.ntpTime(receiverStatusStore.isKnownNetworkStatus && receiverStatusStore.isConnected)
        if (answer.success) {
            failures = 0
            return answer.time
        }
        askFrom = now + minOf(MOST_WAIT_MS, LOOK_MS * (1L shl minOf(failures++, 6)))
        return null
    }

    private companion object {

        const val LOOK_MS = 60_000L
        const val MOST_WAIT_MS = 30 * 60_000L
    }
}
