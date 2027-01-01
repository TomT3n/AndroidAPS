package app.aaps.webui

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A forecast that is learned from the glucose of the user alone: where it is, and which way it went in the last half hour.
 *
 * It does not use the insulin or the food: in trials they made it no better. Without them a wrong or a missing dose cannot
 * teach it anything wrong.
 *
 * Only for the eye: no dose, suggestion or alert uses it. All values are mmol/L, and a step is five minutes.
 */
class GlucoseModel private constructor(private val weights: Array<DoubleArray>) {

    /** The next [STEPS] values after the last one, or null when a reading that it needs is missing. */
    fun line(readings: List<Pair<Long, Double>>, newest: Long): List<Double>? {
        fun near(minutes: Int): Double? = (newest - minutes * 60_000L).let { at ->
            readings.minByOrNull { abs(it.first - at) }?.takeIf { abs(it.first - at) <= NEAR_MS }?.second
        }
        val now = near(0) ?: return null
        val facts = facts(now, near(5) ?: return null, near(15) ?: return null, near(30) ?: return null)
        return weights.map { (now + times(it, facts)).coerceIn(LOWEST, HIGHEST) }
    }

    companion object {

        const val STEPS = 12

        /** Under this value, [DANGER_STEP] steps ahead, a low glucose is likely enough to be shown in red. The line itself goes too seldom under the limit. */
        const val DANGER = 5.0
        const val DANGER_STEP = 9

        /** Five days of pairs. With less it is no better than a guess. */
        const val ENOUGH = 1440
        private const val SLOT_MS = 300_000L
        private const val NEAR_MS = 150_000L
        private const val LOWEST = 2.2
        private const val HIGHEST = 22.2
        private const val FACTS = 7
        private const val ROUNDS = 15
        private const val RIDGE = 1e-3

        /**
         * Learns from [readings], or null when they are too few, or when the result does not beat "it stays where it is" on the
         * last quarter, which it did not see.
         */
        fun learn(readings: List<Pair<Long, Double>>): GlucoseModel? {
            if (readings.size < ENOUGH) return null
            val first = readings.minOf { it.first }
            val slots = arrayOfNulls<Double>(((readings.maxOf { it.first } - first) / SLOT_MS).toInt() + 2)
            readings.forEach { (time, value) -> slots[((time - first + SLOT_MS / 2) / SLOT_MS).toInt()] = value.coerceIn(LOWEST, HIGHEST) }
            val starts = (6 until slots.size).filter { at -> listOf(0, 1, 3, 6).all { slots[at - it] != null } }
            val split = starts.getOrNull(starts.size * 3 / 4) ?: return null

            fun pairs(step: Int, of: List<Int>) = of.mapNotNull { at ->
                slots.getOrNull(at + step)?.let { later -> facts(slots[at]!!, slots[at - 1]!!, slots[at - 3]!!, slots[at - 6]!!) to later - slots[at]!! }
            }
            for (step in listOf(STEPS / 2, STEPS)) {
                // The step ahead of a start must not reach into the quarter of the test
                val trained = fit(pairs(step, starts.filter { it + step < split })) ?: return null
                val test = pairs(step, starts.filter { it >= split }).ifEmpty { return null }
                if (median(test.map { (facts, change) -> abs(change - times(trained, facts)) }) >= median(test.map { abs(it.second) })) return null
            }
            return GlucoseModel(Array(STEPS) { fit(pairs(it + 1, starts)) ?: return null })
        }

        private fun facts(now: Double, five: Double, fifteen: Double, thirty: Double) =
            doubleArrayOf(now - five, now - fifteen, fifteen - thirty, now - 9, max(now - 12, 0.0), min(now - 6, 0.0), 1.0)

        private fun times(weights: DoubleArray, facts: DoubleArray): Double {
            var sum = 0.0
            for (i in 0 until FACTS) sum += weights[i] * facts[i]
            return sum
        }

        private fun median(values: List<Double>): Double = values.sorted().let { it[it.size / 2] }

        /** Least squares, where a pair that is far off counts less and less: a meal nobody could know of must not bend the line. */
        private fun fit(pairs: List<Pair<DoubleArray, Double>>): DoubleArray? {
            if (pairs.size < ENOUGH / 2) return null
            val scale = DoubleArray(FACTS) { i ->
                val mean = pairs.sumOf { it.first[i] } / pairs.size
                pairs.sumOf { (it.first[i] - mean) * (it.first[i] - mean) } / pairs.size
            }
            val weight = DoubleArray(pairs.size) { 1.0 }
            var found = DoubleArray(FACTS)
            repeat(ROUNDS) {
                val left = Array(FACTS) { DoubleArray(FACTS) }
                val right = DoubleArray(FACTS)
                pairs.forEachIndexed { at, (facts, change) ->
                    for (i in 0 until FACTS) {
                        val part = weight[at] * facts[i]
                        right[i] += part * change
                        for (j in 0 until FACTS) left[i][j] += part * facts[j]
                    }
                }
                for (i in 0 until FACTS) left[i][i] += RIDGE * pairs.size * (scale[i] + 1e-9)
                found = solve(left, right) ?: return null
                val off = pairs.map { (facts, change) -> abs(change - times(found, facts)) }
                val limit = 1.345 * 1.4826 * max(median(off), 1e-6)
                off.forEachIndexed { at, value -> weight[at] = min(1.0, limit / max(value, 1e-9)) }
            }
            return found.takeIf { all -> all.all { it.isFinite() } }
        }

        /** The matrix is symmetric and, with the ridge, positive: Cholesky. */
        private fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
            val l = Array(FACTS) { DoubleArray(FACTS) }
            for (i in 0 until FACTS) for (j in 0..i) {
                var sum = a[i][j]
                for (k in 0 until j) sum -= l[i][k] * l[j][k]
                if (i == j) l[i][i] = if (sum > 0) sqrt(sum) else return null else l[i][j] = sum / l[j][j]
            }
            val y = DoubleArray(FACTS)
            for (i in 0 until FACTS) y[i] = (b[i] - (0 until i).sumOf { l[i][it] * y[it] }) / l[i][i]
            val x = DoubleArray(FACTS)
            for (i in FACTS - 1 downTo 0) x[i] = (y[i] - (i + 1 until FACTS).sumOf { l[it][i] * x[it] }) / l[i][i]
            return x
        }
    }
}
