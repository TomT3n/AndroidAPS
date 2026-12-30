package app.aaps.webui

import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.IsoFields
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * The numbers of the page with statistics (`stat.js`), worked out from a list of readings. It only calculates.
 *
 * The times of the readings are epoch ms, and the glucose is mmol/L. [low] and [high] are the lines the user sees.
 */
class Statistics(private val low: Double, private val high: Double, private val zone: ZoneId) {

    class Reading(val time: Long, val value: Double)

    /** The insulin of one whole day. */
    class Day(val date: LocalDate, val bolus: Double, val basal: Double)

    /** @param before the same length of time before [readings]. @param carbs grams in a day, or null when it is not known. */
    fun of(days: Int, now: Long, readings: List<Reading>, before: List<Reading>, insulin: List<Day>, carbs: Double?): JsonObject = buildJsonObject {
        put("ok", true)
        put("d", days)
        putJsonArray("ins") { insulin.forEach { addJsonObject { put("t", it.date.toString()); put("a", it.bolus); put("b", it.basal) } } }
        put("kh", carbs)
        if (readings.isEmpty()) return@buildJsonObject
        val values = readings.map { it.value }
        val average = values.average()
        val measured = readings.map { dayOf(it.time) }.distinct().size
        put("n", measured)
        putShares("z", values)
        put("f", before.takeIf { it.size >= ENOUGH_A_DAY * days }?.let { list -> list.count { it.value in low..high }.toDouble() / list.size })
        put("m", average)
        put("cv", sqrt(values.sumOf { (it - average) * (it - average) } / values.size) / average)
        put("gmi", if (measured >= GMI_DAYS && readings.size >= ENOUGH_A_DAY * GMI_DAYS) GMI_BASE + GMI_SLOPE * average * MGDL else null)

        val hours = readings.groupBy({ hourOf(it.time) }, { it.value })
        putJsonArray("h") {
            repeat(24) { hour ->
                val sorted = hours[hour]?.takeIf { it.size > LEAST_IN_HOUR }?.sorted()
                if (sorted == null) add(JsonNull) else addJsonArray { PLACES.forEach { add(place(sorted, it)) } }
            }
        }
        putJsonArray("b") {
            repeat(4) { part ->
                val list = (part * 6 until part * 6 + 6).flatMap { hours[it].orEmpty() }
                if (list.isEmpty()) add(JsonNull) else add(list.count { it in low..high }.toDouble() / list.size)
            }
        }
        val lows = lows(readings)
        putJsonObject("lav") {
            put("n", lows.size)
            put("min", lows.map { (it.last - it.first) / 60_000 + 5 }.sorted().let { if (it.isEmpty()) 0 else it[it.size / 2] })
            put("natt", lows.count { hourOf(it.first) < 6 })
        }
        putJsonArray("uk") { if (days >= 14) putWeeks(readings, days, now) }
    }

    /** Each time the glucose was under the line for ten minutes or more. A gap of a quarter of an hour ends it. */
    fun lows(readings: List<Reading>): List<LongRange> {
        val found = mutableListOf<LongRange>()
        var from = 0L
        var to = 0L
        fun end() {
            if (from > 0 && to - from >= LOW_MS) found += from..to
            from = 0L
        }
        readings.forEach { reading ->
            if (from > 0 && reading.time - to > GAP_MS) end()
            if (reading.value < low) {
                if (from == 0L) from = reading.time
                to = reading.time
            } else end()
        }
        end()
        return found
    }

    private fun JsonArrayBuilder.putWeeks(readings: List<Reading>, days: Int, now: Long) {
        for (back in (days + 6) / 7 - 1 downTo 0) {
            val end = now - back * WEEK_MS
            val list = readings.filter { it.time > end - WEEK_MS && it.time <= end }.map { it.value }
            if (list.size < ENOUGH_A_WEEK) continue
            addJsonObject {
                put("n", Instant.ofEpochMilli(end).atZone(zone).get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
                put("l", list.count { it < low }.toDouble() / list.size)
                put("ok", list.count { it in low..high }.toDouble() / list.size)
                put("h", list.count { it > high }.toDouble() / list.size)
            }
        }
    }

    private fun JsonObjectBuilder.putShares(key: String, values: List<Double>) = putJsonObject(key) {
        fun share(name: String, fits: (Double) -> Boolean) = put(name, values.count(fits).toDouble() / values.size)
        share("vl") { it < VERY_LOW }
        share("l") { it >= VERY_LOW && it < low }
        share("ok") { it in low..high }
        share("h") { it > high && it <= VERY_HIGH }
        share("vh") { it > maxOf(high, VERY_HIGH) }
    }

    private fun dayOf(time: Long): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    private fun hourOf(time: Long): Int = Instant.ofEpochMilli(time).atZone(zone).hour

    companion object {

        const val VERY_LOW = 3.0
        const val VERY_HIGH = 13.9

        /** Seven tenths of the 288 readings of a day. */
        const val ENOUGH_A_DAY = 200
        private const val ENOUGH_A_WEEK = 500
        private const val GMI_DAYS = 10
        private const val GMI_BASE = 3.31
        private const val GMI_SLOPE = 0.02392
        private const val MGDL = 18.018
        private const val LEAST_IN_HOUR = 4
        private const val LOW_MS = 10 * 60_000L
        private const val GAP_MS = 15 * 60_000L
        private const val WEEK_MS = 7 * 86_400_000L
        private val PLACES = listOf(.1, .25, .5, .75, .9)

        /** The value that the share [at] of the list is under. */
        fun place(sorted: List<Double>, at: Double): Double {
            val index = (sorted.size - 1) * at
            val under = floor(index).toInt()
            return sorted[under] + (sorted[minOf(under + 1, sorted.lastIndex)] - sorted[under]) * (index - under)
        }
    }
}
