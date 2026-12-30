package app.aaps.webui

import app.aaps.core.data.aps.SMBDefaults
import app.aaps.core.data.configuration.Constants
import app.aaps.core.data.model.BS
import app.aaps.core.data.model.ICfg
import app.aaps.core.interfaces.aps.AutosensResult
import app.aaps.core.interfaces.aps.CurrentTemp
import app.aaps.core.interfaces.aps.GlucoseStatusSMB
import app.aaps.core.interfaces.aps.IobTotal
import app.aaps.core.interfaces.aps.MealData
import app.aaps.core.interfaces.aps.OapsProfile
import app.aaps.core.interfaces.aps.RT
import app.aaps.core.interfaces.profile.EffectiveProfile
import app.aaps.plugins.aps.openAPSSMB.DetermineBasalSMB
import dev.zacsweers.metro.Inject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Lets the calculation of the closed loop run against a made-up person, to see what it would do. Nothing in here knows a
 * pump or the database: the insulin it "gives" exists only in the lists of [run].
 *
 * The person follows the user's own factors exactly, which no real person does. So a good curve here says how the calculation
 * works, and nothing about how it will go on a body.
 */
@Inject
class DryRun(private val calculation: DetermineBasalSMB) {

    enum class Style { REDUCE_ONLY, BASAL, WITH_SMB }

    /** The factors of the user and the limits that the loop has. Glucose in mg/dl. */
    class Person(
        val basal: Double, val isf: Double, val ic: Double, val target: Double, val iCfg: ICfg,
        val maxIob: Double, val maxBasal: Double, val maxDailyBasal: Double, val stopUnder: Double
    ) {

        companion object {

            fun of(profile: EffectiveProfile, maxIob: Double, maxBasal: Double, stopUnder: Double) = Person(
                profile.getBasal(), profile.getIsfMgdl("dry run"), profile.getIc(), profile.getTargetMgdl(), profile.iCfg, maxIob, maxBasal, profile.getMaxDailyBasal(), stopUnder
            )
        }
    }

    /** [start] in mg/dl and its change in 5 minutes, [carbs] eaten and [bolus] given at the start. */
    class Scene(val start: Double, val drift: Double, val carbs: Int, val bolus: Double)

    /** One step of 5 minutes. [basal]: units an hour. [without]: the glucose if the pod had only given its usual basal. */
    class Step(val minute: Int, val glucose: Double, val without: Double, val basal: Double, val smb: Double, val iob: Double, val reason: String)

    fun run(person: Person, scene: Scene, style: Style, now: Long, hours: Int = 6): List<Step> {
        val begin = now - now % STEP_MS
        val given = mutableListOf<BS>()
        if (scene.bolus > 0.0) given += insulin(begin, scene.bolus, person)
        val usual = given.toList()
        val glucose = MutableList(HISTORY) { scene.start - scene.drift * (HISTORY - 1 - it) }
        var without = scene.start
        var drift = scene.drift
        var rate = person.basal
        var ends = 0L
        val steps = mutableListOf<Step>()
        for (index in 0..hours * 12) {
            val time = begin + index * STEP_MS
            if (time >= ends) rate = person.basal
            val bg = glucose.last()
            val left = scene.carbs * (1 - absorbed(index * 5.0))
            val result = calculate(person, style, glucose, given, left, scene, begin, time, rate, ((ends - time) / 60_000L).toInt().coerceAtLeast(0))
            val asked = result.rate
            if (asked != null && result.duration != null) {
                rate = asked.coerceIn(0.0, if (style == Style.REDUCE_ONLY) person.basal else person.maxBasal)
                ends = time + result.duration!! * 60_000L
                if (result.duration == 0) rate = person.basal
            }
            val smb = if (style == Style.WITH_SMB) result.units ?: 0.0 else 0.0
            steps += Step(index * 5, bg, without, rate, smb, iob(given, person.iCfg, time), result.reason.toString())
            if (smb > 0.0) given += insulin(time, smb, person)
            // The person needs the usual basal, so only the difference changes the glucose
            given += insulin(time, (rate - person.basal) / 12, person)
            val meal = scene.carbs * (absorbed(index * 5.0 + 5) - absorbed(index * 5.0)) * person.isf / person.ic
            glucose += (bg + meal + drift - used(given, person.iCfg, time) * person.isf).coerceIn(LOWEST, HIGHEST)
            without = (without + meal + drift - used(usual, person.iCfg, time) * person.isf).coerceIn(LOWEST, HIGHEST)
            drift *= DRIFT_LEFT
        }
        return steps
    }

    private fun insulin(at: Long, units: Double, person: Person) = BS(timestamp = at, amount = units, type = BS.Type.NORMAL, iCfg = person.iCfg)

    private fun iob(given: List<BS>, iCfg: ICfg, time: Long) = given.filter { it.timestamp <= time }.sumOf { iCfg.iobCalcForTreatment(it, time).iobContrib }

    private fun used(given: List<BS>, iCfg: ICfg, time: Long) = given.filter { it.timestamp <= time }.sumOf {
        iCfg.iobCalcForTreatment(it, time).iobContrib - iCfg.iobCalcForTreatment(it, time + STEP_MS).iobContrib
    }

    private fun totals(given: List<BS>, iCfg: ICfg, time: Long): Pair<Double, Double> {
        val past = given.filter { it.timestamp <= time }.map { iCfg.iobCalcForTreatment(it, time) }
        return past.sumOf { it.iobContrib } to past.sumOf { it.activityContrib }
    }

    /** Carbs are gone after 3 hours, the most of them in the middle. */
    private fun absorbed(minutes: Double): Double = (minutes / ABSORPTION_MINUTES).coerceIn(0.0, 1.0).let { it * it * (3 - 2 * it) }

    private fun calculate(
        person: Person, style: Style, glucose: List<Double>, given: List<BS>, left: Double, scene: Scene, begin: Long, time: Long, rate: Double, minutesLeft: Int
    ): RT {
        val newest = glucose.last()
        fun average(steps: IntRange) = steps.map { (newest - glucose[glucose.size - 1 - it]) / it }.average()
        val status = GlucoseStatusSMB(glucose = newest, delta = average(1..1), shortAvgDelta = average(1..3), longAvgDelta = average(4..8), date = time)
        val ahead = Array(48) { step ->
            val at = time + step * STEP_MS
            // As if the pod gave no basal from now on: the calculation wants to know how low it could get
            val zero = given + (0 until step).map { BS(timestamp = time + it * STEP_MS, amount = -person.basal / 12, type = BS.Type.NORMAL, iCfg = person.iCfg) }
            val (iob, activity) = totals(given, person.iCfg, at)
            val (zeroIob, zeroActivity) = totals(zero, person.iCfg, at)
            IobTotal(time = at, iob = iob, activity = activity, iobWithZeroTemp = IobTotal(time = at, iob = zeroIob, activity = zeroActivity))
        }
        val smb = style == Style.WITH_SMB
        val profile = OapsProfile(
            dia = 0.0, min_5m_carbimpact = 0.0, max_iob = if (style == Style.REDUCE_ONLY) 0.0 else person.maxIob, max_daily_basal = person.maxDailyBasal, max_basal = person.maxBasal,
            min_bg = person.target, max_bg = person.target, target_bg = person.target, carb_ratio = person.ic, sens = person.isf, autosens_adjust_targets = false,
            max_daily_safety_multiplier = 3.0, current_basal_safety_multiplier = 4.0, high_temptarget_raises_sensitivity = false, low_temptarget_lowers_sensitivity = false,
            sensitivity_raises_target = false, resistance_lowers_target = false, adv_target_adjustments = SMBDefaults.adv_target_adjustments, exercise_mode = SMBDefaults.exercise_mode,
            half_basal_exercise_target = SMBDefaults.half_basal_exercise_target, maxCOB = SMBDefaults.maxCOB, skip_neutral_temps = false, remainingCarbsCap = SMBDefaults.remainingCarbsCap,
            enableUAM = smb, A52_risk_enable = SMBDefaults.A52_risk_enable, SMBInterval = 3, enableSMB_with_COB = smb, enableSMB_with_temptarget = false, allowSMB_with_high_temptarget = false,
            enableSMB_always = smb, enableSMB_after_carbs = smb, maxSMBBasalMinutes = SMB_MINUTES, maxUAMSMBBasalMinutes = SMB_MINUTES, bolus_increment = 0.05, carbsReqThreshold = 1,
            current_basal = person.basal, temptargetSet = false, autosens_max = 1.2, out_units = "mmol/L", lgsThreshold = person.stopUnder.roundToInt(),
            variable_sens = 0.0, insulinDivisor = 0, TDD = 0.0
        )
        val meal = MealData(
            carbs = scene.carbs.toDouble(), mealCOB = left, lastBolusTime = if (scene.bolus > 0.0) begin else 0L, lastCarbTime = if (scene.carbs > 0) begin else 0L
        )
        return calculation.determine_basal(
            status, CurrentTemp(minutesLeft, rate, minutesrunning = null), ahead, profile, AutosensResult(), meal,
            microBolusAllowed = smb, currentTime = time, flatBGsDetected = false, dynIsfMode = false
        )
    }

    companion object {

        const val STEP_MS = 300_000L
        private const val HISTORY = 10
        private const val ABSORPTION_MINUTES = 180.0
        private const val DRIFT_LEFT = 0.85
        private const val SMB_MINUTES = 30
        private const val LOWEST = 20.0
        private const val HIGHEST = 450.0

        fun mgdl(mmol: Double) = min(HIGHEST, max(LOWEST, mmol * Constants.MMOLL_TO_MGDL))
    }
}
