package app.aaps.webui

import app.aaps.core.data.model.PS
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/**
 * What happens again and again, and what a change of the settings did (`stat.js`). It only counts. It gives no advice about a
 * dose or a setting.
 *
 * The times are epoch ms, and the glucose is mmol/L. [low] and [high] are the lines the user sees.
 */
class Patterns(private val low: Double, private val high: Double, private val zone: ZoneId) {

    /** A change of the settings. It can be some changes on one day, from [from] to [to]. */
    class Change(val from: Long, val to: Long, val what: Set<String>)

    private val statistics = Statistics(low, high, zone)

    /** @param readings by time. @param meals time and grams. @param doses time and units, without those the loop gave. */
    fun again(readings: List<Statistics.Reading>, meals: List<Pair<Long, Double>>, doses: List<Pair<Long, Double>>): JsonObject = buildJsonObject {
        put("ok", true)
        val lows = statistics.lows(readings)
        putJsonArray("r") {
            afterDose(readings, lows, together(doses).filter { it.second >= LEAST_DOSE }.map { it.first })
            atNight(readings, lows)
            afterMeals(readings, together(meals).filter { it.second >= LEAST_MEAL }.map { it.first })
            row("hoyt", longHighs(readings), readings.map { day(it.time) }.distinct().size)
        }
    }

    /** A low belongs to the last dose before it. */
    private fun JsonArrayBuilder.afterDose(readings: List<Statistics.Reading>, lows: List<LongRange>, doses: List<Long>) {
        val seen = doses.filter { enough(readings, it, it + DOSE_MS) }
        val followed = lows.mapNotNull { low -> doses.lastOrNull { it < low.first }?.takeIf { low.first - it <= DOSE_MS } }.distinct().filter { it in seen }
        row("dose", followed, seen.size)
    }

    private fun JsonArrayBuilder.atNight(readings: List<Statistics.Reading>, lows: List<LongRange>) {
        val nights = readings.filter { hour(it.time) < NIGHT_END }.groupBy { day(it.time) }.filterValues { it.size >= ENOUGH_A_NIGHT }.keys
        // A low that began before midnight is a low of that night too
        row("natt", nights.count { night ->
            val from = night.atStartOfDay(zone).toInstant().toEpochMilli()
            val to = night.atTime(NIGHT_END, 0).atZone(zone).toInstant().toEpochMilli()
            lows.any { it.first < to && it.last >= from }
        }, nights.size)
    }

    /** A meal with another one close after it says nothing about itself, so it is left out. */
    private fun JsonArrayBuilder.afterMeals(readings: List<Statistics.Reading>, meals: List<Long>) {
        fun alone(length: Long) = meals.filterIndexed { i, meal -> (meals.getOrNull(i + 1) ?: Long.MAX_VALUE) - meal > length && enough(readings, meal, meal + length) }
        fun highest(from: Long, to: Long) = between(readings, from, to).maxOf { it.value }
        fun at(time: Long) = readings.minBy { abs(it.time - time) }.takeIf { abs(it.time - time) <= NEAR_MS }?.value

        val early = alone(MEAL_MS).mapNotNull { meal -> at(meal)?.let { meal to it } }
        row("mat", early.filter { (meal, before) -> highest(meal, meal + MEAL_MS).let { it > high && it - before >= RISE } }.map { it.first }, early.size)
        val late = alone(LATE_MS).mapNotNull { meal -> at(meal + MEAL_MS)?.let { meal to it } }
        row("sen", late.filter { (meal, before) -> highest(meal, meal + MEAL_MS) <= high && highest(meal + MEAL_MS, meal + LATE_MS).let { it > high && it - before >= LATE_RISE } }.map { it.first }, late.size)
    }

    private fun longHighs(readings: List<Statistics.Reading>): List<Long> {
        val found = mutableListOf<Long>()
        var from = 0L
        var to = 0L
        readings.forEach { reading ->
            val goesOn = from > 0 && reading.time - to <= GAP_MS
            if (reading.value > high) {
                if (!goesOn) from = reading.time
                val before = if (goesOn) to - from else 0L
                to = reading.time
                if (before < LONG_MS && to - from >= LONG_MS) found += from
            } else from = 0L
        }
        return found
    }

    private fun JsonArrayBuilder.row(key: String, count: Int, of: Int, part: Int? = null) {
        addJsonObject { put("k", key); put("n", count); put("av", of); put("del", part) }
    }

    /** With the part of the day (0 is the night) where at least half of them are, when there are enough to say it. */
    private fun JsonArrayBuilder.row(key: String, times: List<Long>, of: Int) {
        val (part, most) = times.groupingBy { hour(it) / 6 }.eachCount().maxByOrNull { it.value } ?: return row(key, 0, of)
        row(key, times.size, of, part.takeIf { times.size >= ENOUGH_TIMES && most * 2 >= times.size })
    }

    private fun between(readings: List<Statistics.Reading>, from: Long, to: Long): List<Statistics.Reading> {
        fun place(time: Long) = readings.binarySearch { it.time.compareTo(time) }.let { if (it < 0) -it - 1 else it }
        return readings.subList(place(from), place(to + 1))
    }

    /** Seven tenths of the readings of that time are there. */
    private fun enough(readings: List<Statistics.Reading>, from: Long, to: Long) = between(readings, from, to).size >= (to - from) / READING_MS * .7

    /** Parts of one dose, or of one meal, are one. */
    private fun together(list: List<Pair<Long, Double>>): List<Pair<Long, Double>> = list.sortedBy { it.first }.fold(mutableListOf<Triple<Long, Long, Double>>()) { found, (time, amount) ->
        val last = found.lastOrNull()
        if (last != null && time - last.second <= TOGETHER_MS) found[found.lastIndex] = Triple(last.first, time, last.third + amount) else found += Triple(time, time, amount)
        found
    }.map { it.first to it.third }

    /** The newest changes, each with the time before and after it, up to two weeks and not over another change. */
    fun changes(changes: List<Change>, readings: List<Statistics.Reading>, now: Long): JsonObject = buildJsonObject {
        put("ok", true)
        putJsonArray("e") {
            changes.withIndex().toList().takeLast(SHOWN_CHANGES).reversed().forEach { (i, change) ->
                addJsonObject {
                    put("t", change.to)
                    putJsonArray("k") { change.what.forEach { add(it) } }
                    putTime("f", readings, maxOf(change.from - COMPARED_MS, changes.getOrNull(i - 1)?.to ?: 0L), change.from)
                    putTime("a", readings, change.to, minOf(now, change.to + COMPARED_MS, changes.getOrNull(i + 1)?.from ?: Long.MAX_VALUE))
                }
            }
        }
    }

    /** Nothing while there are not readings of three days. */
    private fun JsonObjectBuilder.putTime(key: String, readings: List<Statistics.Reading>, from: Long, to: Long) {
        val values = if (from < to) between(readings, from, to - 1).map { it.value } else emptyList()
        if (values.size < Statistics.ENOUGH_A_DAY * LEAST_DAYS) return
        putJsonObject(key) {
            put("d", Math.round((to - from).toDouble() / DAY_MS))
            put("ok", values.count { it in low..high }.toDouble() / values.size)
            put("l", values.count { it < low }.toDouble() / values.size)
            put("m", values.average())
        }
    }

    private fun day(time: Long) = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    private fun hour(time: Long) = Instant.ofEpochMilli(time).atZone(zone).hour

    companion object {

        private const val HOUR_MS = 3_600_000L
        private const val DAY_MS = 24 * HOUR_MS
        private const val READING_MS = 5 * 60_000L
        private const val NEAR_MS = 10 * 60_000L
        private const val GAP_MS = 15 * 60_000L
        private const val TOGETHER_MS = 30 * 60_000L
        private const val DOSE_MS = 4 * HOUR_MS
        private const val MEAL_MS = 2 * HOUR_MS
        private const val LATE_MS = 5 * HOUR_MS
        private const val LONG_MS = 3 * HOUR_MS
        private const val COMPARED_MS = 14 * DAY_MS
        private const val LEAST_DOSE = 0.5
        private const val LEAST_MEAL = 10.0
        private const val RISE = 4.0
        private const val LATE_RISE = 3.0
        private const val NIGHT_END = 6
        private const val ENOUGH_A_NIGHT = 50
        private const val ENOUGH_TIMES = 3
        private const val LEAST_DAYS = 3
        private const val SHOWN_CHANGES = 3

        /** How far back [changes] needs the readings. */
        fun neededFrom(changes: List<Change>): Long? = changes.takeLast(SHOWN_CHANGES).firstOrNull()?.let { it.from - COMPARED_MS }

        /** The changes of the profile that were meant to last. Those within a day of each other are one, because nobody can tell them apart. */
        fun changesOf(switches: List<PS>): List<Change> {
            val found = mutableListOf<Change>()
            switches.filter { it.isValid && it.duration == 0L }.sortedBy { it.timestamp }.zipWithNext { old, new ->
                val what = buildSet {
                    if (old.basalBlocks != new.basalBlocks) add("basal")
                    if (old.icBlocks != new.icBlocks) add("karbo")
                    if (old.isfBlocks != new.isfBlocks) add("korr")
                    if (old.targetBlocks != new.targetBlocks) add("mal")
                    if (old.percentage != new.percentage) add("behov")
                    if (old.iCfg.insulinEndTime != new.iCfg.insulinEndTime || old.iCfg.insulinPeakTime != new.iCfg.insulinPeakTime) add("insulin")
                }
                if (what.isEmpty()) return@zipWithNext
                val last = found.lastOrNull()
                if (last != null && new.timestamp - last.to <= DAY_MS) found[found.lastIndex] = Change(last.from, new.timestamp, last.what + what)
                else found += Change(new.timestamp, new.timestamp, what)
            }
            return found
        }
    }
}
