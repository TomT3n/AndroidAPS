package app.aaps.webui

import app.aaps.core.data.configuration.Constants
import app.aaps.core.interfaces.aps.Loop
import app.aaps.core.interfaces.aps.RT
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What a suggestion of the loop does and why, in plain words for the page. It only reads the result: nothing here changes
 * a suggestion. The technical reason of the algorithm stays on the page with the last calculation.
 */
object SuggestionText {

    /** All glucose values in mmol/L, the basal in U/h and the insulin in U. */
    data class Facts(
        val rate: Double,
        val minutes: Int,
        /** The basal of the profile. */
        val normal: Double?,
        /** The temporary basal that runs now, or null when the normal basal runs. */
        val running: Double?,
        val active: Double?,
        val carbs: Double?,
        val now: Double?,
        /** The change in 5 minutes. */
        val change: Double?,
        val expected: Double?,
        val target: Double?,
        /** The limit the glucose can go below. Null when that is not the reason. */
        val limit: Double? = null,
        /** The most active insulin the loop gives basal for. Null when that is not the reason. */
        val mostActive: Double? = null,
        /** The reading could not be used, so nothing was calculated. */
        val sensorUnusable: Boolean = false,
        val aborted: Boolean = false
    )

    fun facts(run: Loop.LastRun): Facts? {
        val result = run.constraintsProcessed ?: return null
        // The copy after the constraints has only the answer of the algorithm. What went into it is at the request
        val asked = run.request
        val raw = result.rawData() as? RT
        return Facts(
            rate = result.rate,
            minutes = result.duration,
            normal = asked?.oapsProfile?.current_basal ?: asked?.oapsProfileAutoIsf?.current_basal,
            running = asked?.currentTemp?.takeIf { it.duration > 0 }?.rate,
            active = asked?.iobData?.firstOrNull()?.iob ?: raw?.IOB,
            carbs = asked?.mealData?.mealCOB ?: raw?.COB,
            now = asked?.glucoseStatus?.glucose?.let(::mmol),
            change = asked?.glucoseStatus?.delta?.let(::mmol),
            expected = raw?.eventualBG?.let(::mmol),
            target = result.targetBG.takeIf { it > 0 }?.let(::mmol),
            limit = LIMIT.find(result.reason)?.let { number(it.groupValues[1]) }?.let { if (it > HIGHEST) mmol(it) else it },
            mostActive = MOST_ACTIVE.find(result.reason)?.let { number(it.groupValues[1]) },
            sensorUnusable = result.stoppedEarly,
            aborted = "Aborting run" in result.reason
        )
    }

    /** What and why in one text, or null when a dose is part of the suggestion: the words here are only about the basal. */
    fun sentence(run: Loop.LastRun): String? {
        if (run.constraintsProcessed?.isBolusRequested == true) return null
        val facts = facts(run) ?: return null
        return listOf(title(facts) + ".", reason(facts)).filter { it.isNotEmpty() }.joinToString(" ")
    }

    fun title(facts: Facts): String {
        val rate = "${WebUiText.number(facts.rate, 2)} E/t"
        val time = duration(facts.minutes)
        val normal = facts.normal
        val running = facts.running ?: normal
        return when {
            facts.minutes <= 0                                         -> "Tilbake til vanlig basal" + (normal?.let { ", ${WebUiText.number(it, 2)} E/t" } ?: "")
            facts.rate < SAME && facts.running?.let { it < SAME } == true -> "Hold basalen stoppet i $time"
            facts.rate < SAME                                          -> "Stopp basalen i $time"
            normal != null && abs(facts.rate - normal) < SAME          -> "Tilbake til vanlig basal, $rate"
            // Only when it is so both against the normal basal and against what runs now
            normal != null && running != null && facts.rate < normal && facts.rate < running - SAME -> "Senk basalen til $rate i $time"
            normal != null && running != null && facts.rate > normal && facts.rate > running + SAME -> "Øk basalen til $rate i $time"
            else                                                       -> "Sett basalen til $rate i $time"
        }
    }

    fun reason(facts: Facts): String {
        val limit = facts.limit
        val expected = facts.expected
        val target = facts.target
        val active = facts.active ?: 0.0
        return when {
            facts.sensorUnusable -> "Sensorverdien er for gammel eller usikker til å regne med."
            facts.aborted        -> "Beregningen kunne ikke fullføres."
            limit != null        -> when {
                facts.now != null && facts.now < limit          -> "Blodsukkeret er under ${one(limit)}."
                active >= NOTABLE                               -> "${onBoard(facts)} Blodsukkeret kan falle under ${one(limit)}."
                facts.change != null && facts.change <= FALLING -> "Blodsukkeret faller og kan komme under ${one(limit)}."
                else                                            -> "Blodsukkeret kan falle under ${one(limit)}."
            }

            facts.mostActive != null -> "Aktivt insulin er ${one(active)} E, over grensen på ${one(facts.mostActive)} E."
            expected == null || target == null -> ""
            abs(expected - target) < NEAR      -> "Forventet blodsukker er nær målet på ${one(target)}."
            else                               ->
                "${onBoard(facts)} Forventet blodsukker er ${shown(expected)}, ${if (expected < target) "under" else "over"} målet på ${one(target)}."
        }
    }

    private fun onBoard(facts: Facts): String {
        val insulin = facts.active?.takeIf { it >= SHOWN }?.let { "${one(it)} E aktivt insulin" }
        val carbs = facts.carbs?.roundToInt()?.takeIf { it > 0 }?.let { "$it g aktive karbohydrater" }
        return when {
            insulin != null && carbs != null -> "Du har $insulin og $carbs."
            insulin != null                  -> "Du har $insulin og ingen aktive karbohydrater."
            carbs != null                    -> "Du har $carbs og ikke noe aktivt insulin."
            else                             -> "Du har verken aktivt insulin eller aktive karbohydrater."
        }
    }

    private fun duration(minutes: Int): String {
        val hours = minutes / 60
        val rest = minutes % 60
        val whole = if (hours == 1) "1 time" else "$hours timer"
        return if (hours == 0) "$rest min" else if (rest == 0) whole else "$whole og $rest min"
    }

    /** Outside what a sensor can show, the calculation is only a number and no glucose. */
    private fun shown(mmol: Double): String = if (mmol < LOWEST) "under ${one(LOWEST)}" else if (mmol > HIGHEST) "over ${one(HIGHEST)}" else one(mmol)

    private fun one(value: Double): String = WebUiText.number(value, 1)
    private fun number(text: String): Double? = text.replace(',', '.').toDoubleOrNull()
    private fun mmol(mgdl: Double): Double = mgdl * Constants.MGDL_TO_MMOLL

    private val LIMIT = Regex("""minGuardBG \S+ < (\d+(?:[.,]\d+)?)""")
    private val MOST_ACTIVE = Regex("""> max_iob (\d+(?:[.,]\d+)?)""")
    private const val SAME = 0.005
    private const val SHOWN = 0.05
    private const val NOTABLE = 0.5
    private const val FALLING = -0.1
    private const val NEAR = 0.3
    private const val LOWEST = 2.2
    private const val HIGHEST = 22.2
}
