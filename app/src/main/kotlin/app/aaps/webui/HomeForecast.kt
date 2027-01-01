package app.aaps.webui

import app.aaps.core.data.configuration.Constants
import app.aaps.core.data.model.GV
import app.aaps.core.data.model.RM
import app.aaps.core.interfaces.aps.Loop
import app.aaps.core.interfaces.aps.Predictions
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.iob.IobCobCalculator
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.plugin.ActivePlugin
import app.aaps.core.interfaces.plugin.PluginBase
import app.aaps.core.interfaces.rx.bus.RxBus
import app.aaps.core.interfaces.rx.events.EventAutosensCalculationFinished
import app.aaps.core.interfaces.utils.DateUtil
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The points ahead of the last reading: from [GlucoseModel], which learned from the readings of the user, as soon as it can
 * tell more than "it stays where it is". Until then they are those of the algorithm.
 *
 * With suggestions on, they come with the calculation of the loop. In manual mode the loop calculates nothing, so this class
 * asks the same algorithm for them. Only its predictions are used: the loop is the only one that acts on a result, and it does
 * not run in that mode. Nothing here reaches the pod or the log.
 */
@SingleIn(AppScope::class)
@Inject
class HomeForecast(
    private val loop: Loop,
    private val activePlugin: ActivePlugin,
    private val rxBus: RxBus,
    private val prefs: WebUiPrefs,
    private val persistenceLayer: PersistenceLayer,
    private val iobCobCalculator: IobCobCalculator,
    private val reports: Reports,
    private val dateUtil: DateUtil,
    private val aapsLogger: AAPSLogger
) {

    private class Made(val at: Long, val predictions: Predictions?)

    @Volatile private var made: Made? = null
    @Volatile private var model: GlucoseModel? = null
    private var learnedAt = 0L

    /** A line that was shown, from the reading at [from], if food or a dose was at work then, and the steps of it that a reading has been compared with. */
    private class Shown(val from: Long, val line: List<Double>, val busy: Boolean, val done: MutableSet<Int> = mutableSetOf())

    private val shown = ArrayDeque<Shown>()
    private val lock = Mutex()
    @Volatile private var errors: ForecastErrors? = null

    /** The same for the simplest guess, that the glucose stays where it is. A forecast that is not better has no use. */
    @Volatile private var errorsOfStill: ForecastErrors? = null

    /** Runs until it is cancelled. */
    suspend fun watch() = rxBus.toFlow(EventAutosensCalculationFinished::class).collect {
        train()
        if (model == null) calculate()
        learn()
    }

    /** Once in some hours, from the last month of readings of this app and what was taken in from Glooko. */
    internal suspend fun train() {
        val now = dateUtil.now()
        if (!prefs.forecast || now - learnedAt < LEARN_AGAIN_MS) return
        learnedAt = now
        try {
            val own = persistenceLayer.getBgReadingsDataFromTimeToTime(now - LEARN_FROM_MS, now, ascending = true).filter { it.isValid && it.value > MIN_BG }.map { it.timestamp to it.value * Constants.MGDL_TO_MMOLL }
            val taken = reports.imported().glucose.filter { it.first > now - LEARN_FROM_MS }
            model = withContext(Dispatchers.Default) { GlucoseModel.learn(taken + own) }
            aapsLogger.debug(LTag.UI, "Forecast learned from ${own.size} and ${taken.size} readings: ${model != null}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            aapsLogger.error(LTag.UI, "The forecast was not learned", e)
        }
    }

    /** After new readings were taken in: learn at the next reading. */
    fun learnSoon() {
        learnedAt = 0L
    }

    /** The learned line in mmol/L, which starts with the last reading, or null when there is none. */
    fun learned(readings: List<GV>): List<Double>? {
        if (!prefs.forecast) return null
        val newest = readings.maxByOrNull { it.timestamp } ?: return null
        val near = readings.filter { newest.timestamp - it.timestamp <= LOOK_BACK_MS }.map { it.timestamp to it.value * Constants.MGDL_TO_MMOLL }
        return model?.line(near, newest.timestamp)?.let { listOf(newest.value * Constants.MGDL_TO_MMOLL) + it }
    }

    internal suspend fun calculate() {
        if (!prefs.forecast || loop.runningModeRecord().mode != RM.Mode.DISABLED_LOOP) return
        val algorithm = activePlugin.activeAPS ?: return
        if ((algorithm as? PluginBase)?.isEnabled() != true) return
        try {
            algorithm.invoke("Forecast of the home page", false)
            made = Made(dateUtil.now(), algorithm.lastAPSResult?.predictions())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            aapsLogger.error(LTag.UI, "No forecast", e)
        }
    }

    /** Null when the user does not want them, or when they are too old to stand after the last reading. */
    fun predictions(now: Long): Predictions? {
        if (!prefs.forecast) return null
        val byLoop = loop.lastRun?.takeIf { now - it.lastAPSRun < FRESH_MS }?.let { Made(it.lastAPSRun, it.constraintsProcessed?.predictions()) }
        val byMe = made?.takeIf { now - it.at < FRESH_MS }
        return listOfNotNull(byLoop, byMe).maxByOrNull { it.at }?.predictions
    }

    /** Half the width of the forecast at [step], in mmol/L: see [ForecastErrors]. */
    fun width(step: Int, busy: Boolean): Double = errors().width(step, busy)

    /** Food or the insulin of a dose is at work. Then a glucose is harder to foresee than on a quiet night. */
    suspend fun isBusy(): Boolean = isBusy(iobCobCalculator.getCobInfo("home page").displayCob, iobCobCalculator.calculateIobFromBolus().iob)

    fun isBusy(carbs: Double?, insulin: Double): Boolean = (carbs ?: 0.0) > 0.0 || insulin >= ACTIVE_UNITS

    fun hits(step: Int): ForecastErrors.Hits? = errors().hits(step)

    /** How far off it would be to say that the glucose stays where it is. */
    fun hitsOfStill(step: Int): ForecastErrors.Hits? = errorsOfStill().hits(step)

    /** Starts to measure again, for example when the doses of a test are deleted. */
    suspend fun forget() = lock.withLock {
        shown.clear()
        errors = ForecastErrors.read("")
        errorsOfStill = ForecastErrors.read("")
        prefs.forecastErrors = ""
        prefs.stillErrors = ""
    }

    private fun errors() = errors ?: ForecastErrors.read(prefs.forecastErrors).also { errors = it }
    private fun errorsOfStill() = errorsOfStill ?: ForecastErrors.read(prefs.stillErrors).also { errorsOfStill = it }

    /** Compares what was shown with the readings that came, and keeps what is shown now for the next ones. */
    internal suspend fun learn(): Unit = lock.withLock {
        try {
            val now = dateUtil.now()
            val readings = persistenceLayer.getBgReadingsDataFromTimeToTime(now - SPAN_MS, now, ascending = true).filter { it.isValid && it.value > MIN_BG }
            val newest = readings.lastOrNull() ?: return@withLock
            var known = errors()
            var still = errorsOfStill()
            shown.removeAll { now - it.from > SPAN_MS }
            shown.forEach { old ->
                readings.forEach { reading ->
                    val step = ((reading.timestamp - old.from).toDouble() / WebUiRules.SLOT_MS).roundToInt()
                    val predicted = old.line.getOrNull(step)
                    if (step in 1..ForecastErrors.STEPS && predicted != null && abs(reading.timestamp - old.from - step * WebUiRules.SLOT_MS) <= NEAR_MS && old.done.add(step)) {
                        val came = reading.value * Constants.MGDL_TO_MMOLL
                        known = known.with(step, old.busy, came - predicted)
                        still = still.with(step, old.busy, came - old.line.first())
                    }
                }
            }
            if (known !== errors) {
                errors = known
                prefs.forecastErrors = known.write()
                errorsOfStill = still
                prefs.stillErrors = still.write()
            }
            val line = learned(readings) ?: predictions(now)?.line()?.map { it * Constants.MGDL_TO_MMOLL } ?: return@withLock
            // One for each reading: the line may be worked out more than once
            if (shown.none { it.from == newest.timestamp }) shown.addLast(Shown(newest.timestamp, line, isBusy()))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            aapsLogger.error(LTag.UI, "The forecast was not compared", e)
        }
    }

    private companion object {

        /** Units of a dose that are still active. */
        const val ACTIVE_UNITS = 0.3
        const val SPAN_MS = 65 * 60_000L
        const val NEAR_MS = 150_000L
        const val MIN_BG = 38.0
        const val FRESH_MS = 10 * 60_000L
        const val LOOK_BACK_MS = 35 * 60_000L
        const val LEARN_AGAIN_MS = 6 * 3_600_000L
        const val LEARN_FROM_MS = 30 * 24 * 3_600_000L
    }
}

/** The lines to look at, the best first: with carbs on board it is theirs. The line for "no basal at all" is not going to happen. */
internal fun Predictions.lines(): List<List<Int>> = listOfNotNull(COB, UAM, IOB).filter { it.isNotEmpty() }
internal fun Predictions.line(): List<Int>? = lines().firstOrNull()
