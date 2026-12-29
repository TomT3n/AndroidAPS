package app.aaps.webui

import android.content.Context
import android.os.PowerManager
import app.aaps.core.data.model.BS
import app.aaps.core.data.model.RM
import app.aaps.core.data.ue.Sources
import app.aaps.core.interfaces.alerts.Alert
import app.aaps.core.interfaces.alerts.AlertLifetime
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.alerts.CoreAlert
import app.aaps.core.interfaces.aps.Loop
import app.aaps.core.interfaces.bolus.BatchAction
import app.aaps.core.interfaces.bolus.MasterActionExecutor
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.di.ApplicationScope
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.pump.BolusProgressData
import app.aaps.core.interfaces.queue.CommandQueue
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.keys.UnitDoubleKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.core.keys.interfaces.TextRef
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/**
 * A large dose in several smaller ones with a pause between them, so less insulin is under the skin at one time.
 *
 * Each part is an ordinary dose: [MasterActionExecutor] limits it, and the pod says what it gave. The next part is given only
 * when the one before was given in full. Everything that is not as expected ends the plan or holds it, and the phone rings:
 * a missing part is told, never made up for. A plan does not go on after a restart of the app, because it is not known then
 * what the user did meanwhile.
 */
@SingleIn(AppScope::class)
@Inject
class SplitDose(
    private val context: Context,
    private val executor: MasterActionExecutor,
    private val commandQueue: CommandQueue,
    private val bolusProgressData: BolusProgressData,
    private val persistenceLayer: PersistenceLayer,
    private val loop: Loop,
    private val prefs: WebUiPrefs,
    private val preferences: Preferences,
    private val alerts: Alerts,
    private val dateUtil: DateUtil,
    private val aapsLogger: AAPSLogger,
    @ApplicationScope private val appScope: CoroutineScope,
    podControls: Set<PodControl>
) {

    enum class State { GIVING, WAITING, HELD }

    /** [index] is the part that runs or comes next, from 0. [given] is what the pod gave of the parts before it. */
    data class Plan(val parts: List<Double>, val pauseMinutes: Int, val startedAt: Long, val index: Int, val given: Double, val state: State, val nextAt: Long, val why: String = "") {

        val total: Double get() = WebUiRules.round2(parts.sum())
    }

    private val pod = podControls.firstOrNull()
    private val current = MutableStateFlow<Plan?>(null)
    val plan: StateFlow<Plan?> = current.asStateFlow()

    @Volatile private var stopped = false
    @Volatile private var goOn: CompletableDeferred<Unit>? = null

    /** The loop would see a meal with too little insulin, and add its own to what is still to come. */
    suspend fun isAllowed(): Boolean = loop.runningModeRecord().mode.let { it != RM.Mode.CLOSED_LOOP && it != RM.Mode.CLOSED_LOOP_LGS }

    /** Gives the first part with the carbs of [first] and starts the pauses. Returns what went wrong, or null. */
    suspend fun start(first: BatchAction.Bolus, parts: List<Double>, pauseMinutes: Int): String? {
        if (!isAllowed()) return "En dose kan ikke deles når appen styrer insulinet selv."
        val now = dateUtil.now()
        if (!current.compareAndSet(null, Plan(parts, pauseMinutes, now, 0, 0.0, State.GIVING, 0L))) return BUSY
        stopped = false
        store()
        val failure = try {
            give(first.copy(insulin = parts[0]))
        } catch (e: Exception) {
            clear()
            throw e
        }
        if (failure != null) {
            clear()
            return failure
        }
        appScope.launch { follow(now) }
        return null
    }

    /** Ends the plan: the part that runs is stopped, and no other one comes. */
    fun stop() {
        stopped = true
        goOn?.complete(Unit)
    }

    /** The user looked at why the plan is held and wants the next part now. */
    fun resume() {
        goOn?.complete(Unit)
    }

    /** At the start of the app: a plan that was cut short is told, not continued. */
    suspend fun tellInterrupted() {
        if (current.value != null) return
        val (startedAt, total) = prefs.splitPlan.split(',').let { (it.getOrNull(0)?.toLongOrNull() ?: return) to (it.getOrNull(1)?.toDoubleOrNull() ?: return) }
        prefs.splitPlan = ""
        val given = givenSince(startedAt)
        if (given < total - HALF_PULSE) tell(given, total, "Appen startet på nytt underveis.")
    }

    private suspend fun follow(startedAt: Long) {
        val lock = context.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AAPS:SplitDose")?.apply { setReferenceCounted(false) }
        var partStart = startedAt
        try {
            while (true) {
                // Again for each part: a plan of many parts with long pauses must not outlive it
                lock?.acquire(LONGEST_PART_MS)
                val now = current.value ?: return
                waitUntilGiven()
                val given = givenSince(partStart)
                val total = WebUiRules.round2(now.given + given)
                current.value = now.copy(given = total)
                if (stopped) return
                if (given < now.parts[now.index] - HALF_PULSE) return tell(total, now.total, "Podden ga ikke hele del ${now.index + 1}.")
                if (now.index == now.parts.lastIndex) return
                val next = now.copy(index = now.index + 1, given = total, state = State.WAITING, nextAt = dateUtil.now() + now.pauseMinutes * 60_000L)
                current.value = next
                while (dateUtil.now() < next.nextAt) {
                    if (stopped) return
                    delay(POLL_MS)
                }
                obstacle()?.let { why -> if (!heldUntilOk(next, why)) return }
                if (stopped) return
                // The driver records a part in full when it sends it, and corrects it when the pod tells more
                val settled = givenSince(partStart)
                val sure = WebUiRules.round2(now.given + settled)
                if (settled < now.parts[now.index] - HALF_PULSE) return tell(sure, now.total, "Podden ga ikke hele del ${now.index + 1}.")
                fatal()?.let { return tell(sure, next.total, it) }
                current.value = next.copy(state = State.GIVING, nextAt = 0L, given = sure)
                partStart = dateUtil.now()
                give(BatchAction.Bolus(insulin = next.parts[next.index], carbs = 0, carbsTimeOffsetMinutes = 0, carbsDurationHours = 0, recordOnly = false, notes = "Del ${next.index + 1} av ${next.parts.size}", timestamp = partStart, iCfg = null))
                    ?.let { return tell(sure, next.total, it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            aapsLogger.error(LTag.UI, "Split dose ended by an error", e)
            current.value?.let { plan -> tell(runCatching { givenSince(plan.startedAt) }.getOrDefault(plan.given), plan.total, "Noe gikk galt i appen.") }
        } finally {
            clear()
            runCatching { lock?.release() }
        }
    }

    /** Waits for the user. False when the plan is over. */
    private suspend fun heldUntilOk(next: Plan, why: String): Boolean {
        val answer = CompletableDeferred<Unit>()
        goOn = answer
        current.value = next.copy(state = State.HELD, nextAt = 0L, why = why)
        raise("Delt dose venter på deg", "$why ${amounts(next.given, next.total)} er gitt.")
        val answered = withTimeoutOrNull(HOLD_MS) { answer.await() } != null
        goOn = null
        if (!answered) tell(next.given, next.total, "Du svarte ikke på en halv time.")
        return answered && !stopped
    }

    /** What the user has to look at before more insulin is given. */
    private suspend fun obstacle(): String? {
        val now = dateUtil.now()
        val newest = persistenceLayer.getLastGlucoseValue()
        return when {
            newest != null && WebUiRules.age(newest.timestamp, now) != WebUiRules.Age.OLD && newest.value < preferences.getRaw(UnitDoubleKey.OverviewLowMark) -> "Blodsukkeret er lavt."
            pod?.info()?.uncertainDose != null                                                                                                            -> "Podden har ikke bekreftet forrige del."
            else                                                                                                                                         -> null
        }
    }

    /** What makes the rest of the plan impossible. */
    private suspend fun fatal(): String? = when {
        pod?.info()?.let { it.active && !it.suspended } != true -> "Podden gir ikke insulin."
        !isAllowed()                                            -> "Appen styrer nå insulinet selv."
        else                                                    -> null
    }

    /** One part, by the way every dose goes. Never another amount than the plan has. */
    private suspend fun give(action: BatchAction.Bolus): String? {
        val prepared = when (val result = executor.prepareBatch(listOf(action))) {
            is MasterActionExecutor.PrepareResult.Preview -> result
            is MasterActionExecutor.PrepareResult.Error   -> return result.message
            MasterActionExecutor.PrepareResult.NoAction   -> return "Dosen kunne ikke gis."
        }
        if (stopped || abs(prepared.insulin - action.insulin) > EXACT) {
            executor.discard(prepared.bolusId)
            return if (stopped) "Du stoppet dosen." else "En grense i appen stoppet dosen."
        }
        prefs.askedDoses += WebUiRules.Asked(dateUtil.now(), action.insulin)
        var failure: String? = null
        return when (executor.confirm(prepared.bolusId, Sources.WizardDialog, onError = { failure = it.comment })) {
            MasterActionExecutor.ConfirmResult.Delivered -> failure
            else                                         -> failure ?: "Dosen kunne ikke gis."
        }
    }

    private suspend fun waitUntilGiven() {
        val from = dateUtil.now()
        while (true) {
            delay(POLL_MS)
            val running = bolusProgressData.state.value != null || commandQueue.bolusInQueue()
            // Also when Stop came in the moment before the dose was in the queue
            if (stopped && running && !bolusProgressData.isStopPressed) commandQueue.cancelAllBoluses(null)
            // The dose needs a moment to get into the queue
            if (!running && dateUtil.now() - from > QUEUE_MS) return
        }
    }

    /** What the pod gave since [time], from the records its driver writes. */
    private suspend fun givenSince(time: Long): Double =
        WebUiRules.round2(persistenceLayer.getBolusesFromTime(time - 1000, ascending = true).filter { it.isValid && it.type == BS.Type.NORMAL && it.ids.pumpSerial != null }.sumOf { it.amount })

    private fun amounts(given: Double, total: Double) = "${WebUiText.number(given, 2)} av ${WebUiText.number(total, 2)} E"
    private fun tell(given: Double, total: Double, why: String) = raise("Delt dose er avbrutt", "$why ${amounts(given, total)} er gitt. Resten gis ikke.")

    private fun raise(title: String, text: String) {
        aapsLogger.warn(LTag.UI, "$title: $text")
        alerts.raise(
            Alert(
                kind = CoreAlert.BOLUS_FAILED, key = ALERT_KEY, severity = CoreAlert.BOLUS_FAILED.severity, title = TextRef.Literal(title), text = TextRef.Literal(text),
                raisedAt = dateUtil.now(), lifetime = AlertLifetime.EVENT
            )
        )
    }

    /** Before the first part goes out, so a restart in the middle of it is known too. */
    private fun store() {
        prefs.splitPlan = current.value?.let { "${it.startedAt},${it.total}" }.orEmpty()
    }

    private fun clear() {
        current.value = null
        goOn = null
        prefs.splitPlan = ""
    }

    companion object {

        const val BUSY = "En delt dose er i gang."
        private const val ALERT_KEY = "split_dose"
        private const val POLL_MS = 1000L
        private const val QUEUE_MS = 3000L
        private const val HOLD_MS = 30 * 60_000L
        private const val LONGEST_PART_MS = 2 * 3_600_000L
        private const val HALF_PULSE = 0.026
        private const val EXACT = 1e-6
    }
}
