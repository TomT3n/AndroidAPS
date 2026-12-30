package app.aaps.webui

import app.aaps.core.data.model.RM
import app.aaps.core.interfaces.aps.Loop
import app.aaps.core.interfaces.aps.Predictions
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

/**
 * The points ahead of the last reading.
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
    private val dateUtil: DateUtil,
    private val aapsLogger: AAPSLogger
) {

    private class Made(val at: Long, val predictions: Predictions?)

    @Volatile private var made: Made? = null

    /** Runs until it is cancelled. */
    suspend fun watch() = rxBus.toFlow(EventAutosensCalculationFinished::class).collect { calculate() }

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

    private companion object {

        const val FRESH_MS = 10 * 60_000L
    }
}
