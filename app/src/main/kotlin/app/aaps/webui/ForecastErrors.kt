package app.aaps.webui

import kotlin.math.sqrt

/**
 * How far off the forecast was, for each step of five minutes ahead: the mean of the squares and how many it is made of.
 *
 * A forecast is one line, and a line looks sure. This gives it the width that it had on the days before. Old days weigh less and
 * less, so it follows the user.
 */
class ForecastErrors private constructor(private val steps: Array<Step>) {

    private class Step(val square: Double, val count: Int)

    /** @param step 1 is five minutes ahead. */
    fun with(step: Int, error: Double): ForecastErrors {
        if (step !in 1..STEPS) return this
        val old = steps[step - 1]
        val count = minOf(old.count + 1, MEMORY)
        return ForecastErrors(steps.clone().also { it[step - 1] = Step(old.square + (error * error - old.square) / count, count) })
    }

    /**
     * Half the width in which eight of ten values ended, in mmol/L. Until there are readings of some days, it is not less than
     * the usual change of a glucose in that time.
     */
    fun width(step: Int): Double {
        val own = steps[step - 1]
        val measured = EIGHT_OF_TEN * sqrt(own.square)
        return if (own.count >= ENOUGH) measured.coerceAtLeast(LEAST) else maxOf(measured, USUAL[step - 1])
    }

    fun write(): String = steps.joinToString(";") { "${it.square},${it.count}" }

    companion object {

        const val STEPS = 12

        /** Two days of readings. */
        const val ENOUGH = 576

        /** A week. */
        private const val MEMORY = 2016
        private const val EIGHT_OF_TEN = 1.28
        private const val LEAST = 0.2
        private val USUAL = doubleArrayOf(.3, .6, .9, 1.2, 1.4, 1.65, 1.85, 2.1, 2.3, 2.5, 2.75, 3.0)

        /** Anything that cannot be read starts from nothing. */
        fun read(text: String): ForecastErrors {
            val steps = text.split(';').mapNotNull { part ->
                val (square, count) = part.split(',').takeIf { it.size == 2 } ?: return@mapNotNull null
                Step(square.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: return@mapNotNull null, count.toIntOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null)
            }
            return ForecastErrors(if (steps.size == STEPS) steps.toTypedArray() else Array(STEPS) { Step(0.0, 0) })
        }
    }
}
