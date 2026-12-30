package app.aaps.webui

import kotlin.math.sqrt

/**
 * How far off the forecast was, for each step of five minutes ahead: the mean of the squares, the mean, and how many they are made
 * of. The hours with food or a dose at work are kept apart from the quiet ones, because the first are much harder to foresee.
 *
 * A forecast is one line, and a line looks sure. This gives it the width that it had on the days before. Old days weigh less and
 * less, so it follows the user.
 */
class ForecastErrors private constructor(private val steps: Array<Step>) {

    private class Step(val square: Double, val mean: Double, val count: Int)

    /** Eight of ten values ended within [width], and [lean] is how much higher (or lower, under 0) they were on average. In mmol/L. */
    class Hits(val width: Double, val lean: Double)

    private fun at(step: Int, busy: Boolean) = step - 1 + if (busy) STEPS else 0

    /** @param step 1 is five minutes ahead. @param error what came minus what was foreseen. */
    fun with(step: Int, busy: Boolean, error: Double): ForecastErrors {
        if (step !in 1..STEPS) return this
        val place = at(step, busy)
        val old = steps[place]
        val count = minOf(old.count + 1, MEMORY)
        return ForecastErrors(steps.clone().also { it[place] = Step(old.square + (error * error - old.square) / count, old.mean + (error - old.mean) / count, count) })
    }

    /**
     * Half the width in which eight of ten values ended, in mmol/L. Until there are readings of some days, it is not less than
     * the usual change of a glucose in that time.
     */
    fun width(step: Int, busy: Boolean): Double {
        val own = steps[at(step, busy)]
        val measured = EIGHT_OF_TEN * sqrt(own.square)
        return if (own.count >= ENOUGH) measured.coerceAtLeast(LEAST) else maxOf(measured, USUAL[step - 1])
    }

    /** All hours together, or null while there are too few to tell. */
    fun hits(step: Int): Hits? {
        val both = listOf(steps[at(step, false)], steps[at(step, true)])
        val count = both.sumOf { it.count }
        if (count < ENOUGH_TO_TELL) return null
        return Hits(EIGHT_OF_TEN * sqrt(both.sumOf { it.square * it.count } / count), both.sumOf { it.mean * it.count } / count)
    }

    fun write(): String = steps.joinToString(";") { "${it.square},${it.mean},${it.count}" }

    companion object {

        const val STEPS = 12

        /** Two days of readings. */
        const val ENOUGH = 576

        /** One day of readings. */
        const val ENOUGH_TO_TELL = 288

        /** A week. */
        private const val MEMORY = 2016
        private const val EIGHT_OF_TEN = 1.28
        private const val LEAST = 0.2
        private val USUAL = doubleArrayOf(.3, .6, .9, 1.2, 1.4, 1.65, 1.85, 2.1, 2.3, 2.5, 2.75, 3.0)

        /** Anything that cannot be read starts from nothing. So does the text of version 20 and older, which did not keep the hours apart. */
        fun read(text: String): ForecastErrors {
            val steps = text.split(';').mapNotNull { part ->
                val (square, mean, count) = part.split(',').takeIf { it.size == 3 } ?: return@mapNotNull null
                Step(
                    square.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: return@mapNotNull null,
                    mean.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null,
                    count.toIntOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null
                )
            }
            return ForecastErrors(if (steps.size == 2 * STEPS) steps.toTypedArray() else Array(2 * STEPS) { Step(0.0, 0.0, 0) })
        }
    }
}
