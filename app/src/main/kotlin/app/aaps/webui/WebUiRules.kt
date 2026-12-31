package app.aaps.webui

import app.aaps.core.data.model.TrendArrow
import app.aaps.core.data.model.data.Block
import app.aaps.core.data.model.data.TargetBlock
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt

/** The rules of the home page that need no Android class, so they are tested on their own. */
object WebUiRules {

    private val REFUSED = Regex("NakResponse\\{.*?nakErrorType=(\\w+)", RegexOption.DOT_MATCHES_ALL)
    private val CLASS_NAME = Regex("(?:[a-z]\\w*\\.){2,}\\w+(?::\\s*)?")

    /** The reason a step of the pod change failed, without the names of the code. The log keeps the whole text. */
    fun podError(text: String): String =
        REFUSED.find(text)?.let { "Podden avviste en innstilling (${it.groupValues[1]}). Prøv igjen." } ?: text.replace(CLASS_NAME, "").trim()

    /**
     * How far apart the predicted lines are at each of the next [count] times, so the page can show that nobody knows the
     * future. The first value of a line is the reading itself. A line that ends early stays at its last value. With only
     * one line there is nothing to compare, and nothing is shown.
     *
     * The caller leaves out the line for "no basal at all": that is not what is going to happen.
     */
    fun spread(lines: List<List<Int>>, count: Int): List<IntRange> {
        if (lines.size < 2) return emptyList()
        return (1..minOf(count, lines.first().lastIndex)).map { i ->
            val values = lines.map { it.getOrElse(i) { _ -> it.last() } }
            values.min()..values.max()
        }
    }

    const val SLOT_MS = 5 * 60_000L
    private const val DAY_MINUTES = 24 * 60
    private const val MINUTE_MS = 60_000L
    private const val SAME_DOSE_MS = 2 * MINUTE_MS
    private const val POD_STEP = 0.05
    private const val MAX_ASKED = 60

    /** A sensor sends every 5 minutes. After this time one reading is missing: the value is shown with its age, without an arrow. */
    const val LATE_MS = 6 * MINUTE_MS

    /** After this time two readings are missing: the value is not shown as the glucose of now, and no dose is worked out from it. */
    const val OLD_MS = 12 * MINUTE_MS

    /** The one rule for the age of a reading, for the home page, the panel, the number in the status bar and the dose. */
    enum class Age { FRESH, LATE, OLD }

    fun age(reading: Long, now: Long): Age = when {
        now - reading >= OLD_MS  -> Age.OLD
        now - reading >= LATE_MS -> Age.LATE
        else                     -> Age.FRESH
    }

    /** Doses whose labels would meet share one: the place in the middle and the sum. [doses] is place to units, in order. */
    fun together(doses: List<Pair<Float, Double>>, width: Float): List<Pair<Float, Double>> {
        val groups = mutableListOf<MutableList<Pair<Float, Double>>>()
        doses.forEach { dose -> groups.lastOrNull()?.takeIf { dose.first - it.first().first < width }?.add(dose) ?: groups.add(mutableListOf(dose)) }
        return groups.map { group -> (group.first().first + group.last().first) / 2 to round2(group.sumOf { it.second }) }
    }

    /** When [age] changes next, or null when it does not change any more. */
    fun nextAgeChange(reading: Long, now: Long): Long? = when (age(reading, now)) {
        Age.FRESH -> reading + LATE_MS
        Age.LATE  -> reading + OLD_MS
        Age.OLD   -> null
    }

    /** A dose the user asked the pod for. */
    data class Asked(val at: Long, val units: Double, val stopped: Boolean = false)

    /** What the user asked for, when the pod gave clearly less. Null when it gave all, or when the dose is not from this page. */
    fun askedFor(given: Double, at: Long, asked: List<Asked>): Asked? =
        asked.filter { abs(it.at - at) <= SAME_DOSE_MS }.minByOrNull { abs(it.at - at) }?.takeIf { given < it.units - POD_STEP / 2 }

    fun writeAsked(list: List<Asked>): String = list.takeLast(MAX_ASKED).joinToString(";") { "${it.at},${it.units},${if (it.stopped) 1 else 0}" }

    fun readAsked(text: String): List<Asked> = text.split(';').mapNotNull { entry ->
        val parts = entry.split(',')
        Asked(parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null, parts.getOrNull(1)?.toDoubleOrNull() ?: return@mapNotNull null, parts.getOrNull(2) == "1")
    }

    /** A time of the day in minutes, and the value from then on. */
    data class Segment(val fromMinute: Int, val value: Double)

    /** How many steps it takes until [values] stay under [limit]. 0 when they are under it all the time, null when they never are. */
    fun stepsUntilGone(values: List<Double>, limit: Double): Int? = (values.indexOfLast { abs(it) >= limit } + 1).takeIf { it < values.size || values.isEmpty() }

    /** 0 points right, 90 points down. Null without a trend: no arrow is shown then. */
    fun degrees(arrow: TrendArrow?): Int? = when (arrow) {
        TrendArrow.DOUBLE_UP, TrendArrow.SINGLE_UP     -> -90
        TrendArrow.FORTY_FIVE_UP                       -> -45
        TrendArrow.FLAT                                -> 0
        TrendArrow.FORTY_FIVE_DOWN                     -> 45
        TrendArrow.SINGLE_DOWN, TrendArrow.DOUBLE_DOWN -> 90
        else                                           -> null
    }

    /** [total] in the fewest equal parts of at most [largest], in whole pulses of the pod. Together they are exactly [total]. */
    fun split(total: Double, largest: Double): List<Double> {
        val pulses = (total / POD_STEP).roundToInt()
        val most = (largest / POD_STEP).roundToInt().coerceAtLeast(1)
        val count = ((pulses + most - 1) / most).coerceAtLeast(1)
        return List(count) { round2((pulses / count + if (it < pulses % count) 1 else 0) * POD_STEP) }
    }

    /** The pod gives no more insulin after this time. */
    const val POD_END_MS = 80 * 3_600_000L

    /** What stays in the pod, and how long before its end it is stopped, when the user wants no alarm tone. */
    const val POD_LAST_UNITS = 0.5
    private const val POD_END_MARGIN_MS = 10 * MINUTE_MS
    private const val POD_LIFE_HOURS = 72
    const val POD_CHECK_MS = 10 * MINUTE_MS

    /** A working pod is so near its end that it would soon start its alarm. */
    fun podEndsNow(reservoir: Double?, activatedAt: Long?, now: Long): Boolean =
        reservoir != null && reservoir <= POD_LAST_UNITS + POD_STEP / 2 || activatedAt != null && now >= activatedAt + POD_END_MS - POD_END_MARGIN_MS

    /** How long to wait until the pod is asked again: the nearer its end, the shorter. [reservoir] is null over 50 U. */
    fun podCheckMs(reservoir: Double?, activatedAt: Long?, now: Long): Long {
        val byInsulin = when {
            reservoir == null || reservoir > 10 -> POD_CHECK_MS
            reservoir > 5                       -> 5 * MINUTE_MS
            reservoir > 1                       -> 2 * MINUTE_MS
            else                                -> MINUTE_MS
        }
        val left = activatedAt?.let { it + POD_END_MS - now } ?: return byInsulin
        val byTime = if (left <= 20 * MINUTE_MS) MINUTE_MS else minOf(POD_CHECK_MS, left - 20 * MINUTE_MS)
        return maxOf(MINUTE_MS, minOf(byInsulin, byTime))
    }

    /**
     * When the pod is expected to beep next after [info] was read, so that the phone can read it then and show why. Null when that
     * is not known. The clock of the pod counts whole minutes, so it is asked a moment later.
     *
     * @param before what was left at the read before [info]: a dose can take the pod under [limit] a moment before it notices.
     */
    fun podBeepsAt(info: PodInfo, beeps: Map<PodBeep, Boolean>, limit: Int, basal: Double, reminderHours: Int, before: Double?): Long? {
        val times = buildList {
            info.activatedAt?.let { start ->
                if (beeps[PodBeep.EXPIRY_REMINDER] == true) add(start + (POD_LIFE_HOURS - reminderHours) * 3_600_000L)
                if (beeps[PodBeep.EXPIRY] == true) { add(start + POD_LIFE_HOURS * 3_600_000L); add(start + POD_END_MS - 3_600_000L) }
            }
        }.map { it + MINUTE_MS }.filter { it > info.lastContact }
        val left = info.reservoir
        val byInsulin = when {
            beeps[PodBeep.LOW_RESERVOIR] != true || left == null -> null
            left > limit                                         -> if (basal <= 0.0) null else info.lastContact + maxOf(2 * MINUTE_MS, ((left - limit) / basal * 3_600_000).toLong() + MINUTE_MS)
            before != null && before > limit && !info.hasActiveAlerts -> info.lastContact + MINUTE_MS + 10_000L
            else                                                 -> null
        }
        return (times + listOfNotNull(byInsulin)).minOrNull()
    }

    /** The wait after [failures] tries with no answer: short at first, then up to 10 minutes. */
    fun podRetryMs(failures: Int): Long = if (failures <= 0) 0L else minOf(POD_CHECK_MS, 15_000L shl minOf(failures - 1, 6))

    private val NOT_A_NUMBER = Regex("(?<=[:,\\[])-?(NaN|Infinity)(?=[,\\]}])")

    /** JSON has no NaN. One of them would make the whole text unreadable, and the page would stand still. */
    fun validJson(text: String): String = NOT_A_NUMBER.replace(text, "null")

    fun round1(value: Double): Double = round(value * 10) / 10
    fun round2(value: Double): Double = round(value * 100) / 100

    /**
     * Puts each reading in the 5 minute slot nearest to it, slot 0 at [newest]. A slot with no reading is null. With two
     * readings in a slot, the one nearest to the middle of the slot counts.
     */
    fun <T> slots(items: List<T>, newest: Long, count: Int, time: (T) -> Long): List<T?> {
        val slots = MutableList<T?>(count) { null }
        items.forEach { item ->
            val index = slotOf(time(item), newest)
            if (index !in 0 until count) return@forEach
            val before = slots[index]
            val middle = newest - index * SLOT_MS
            if (before == null || abs(time(item) - middle) < abs(time(before) - middle)) slots[index] = item
        }
        return slots
    }

    fun slotOf(time: Long, newest: Long): Int = ((newest - time) / SLOT_MS.toDouble()).roundToInt()

    fun segments(blocks: List<Block>): List<Segment> {
        var minute = 0
        return merge(blocks.map { block -> Segment(minute, block.amount).also { minute += (block.duration / MINUTE_MS).toInt() } })
    }

    /** The low target counts. A profile with a range keeps it until the user changes the target here. */
    fun targetSegments(blocks: List<TargetBlock>): List<Segment> {
        var minute = 0
        return merge(blocks.map { block -> Segment(minute, block.lowTarget).also { minute += (block.duration / MINUTE_MS).toInt() } })
    }

    /** Two following segments with the same value are one. */
    private fun merge(segments: List<Segment>): List<Segment> =
        segments.filterIndexed { index, segment -> index == 0 || segments[index - 1].value != segment.value }

    /** Null when the segments do not cover one whole day in the right order. */
    fun blocks(segments: List<Segment>): List<Block>? {
        if (!areValid(segments)) return null
        return segments.mapIndexed { index, segment -> Block((nextStart(segments, index) - segment.fromMinute) * MINUTE_MS, segment.value) }
    }

    fun targetBlocks(segments: List<Segment>): List<TargetBlock>? = blocks(segments)?.map { TargetBlock(it.duration, it.amount, it.amount) }

    private fun nextStart(segments: List<Segment>, index: Int): Int = segments.getOrNull(index + 1)?.fromMinute ?: DAY_MINUTES

    private fun areValid(segments: List<Segment>): Boolean =
        segments.isNotEmpty() && segments.first().fromMinute == 0 && segments.last().fromMinute < DAY_MINUTES &&
            segments.zipWithNext().all { (a, b) -> a.fromMinute < b.fromMinute } && segments.all { it.value.isFinite() && it.value > 0.0 }

    /** The dose for a syringe or a pen goes down to a whole step. A dose is never rounded up. */
    fun downToStep(units: Double, step: Double): Double = if (step <= 0.0 || units <= 0.0) 0.0 else round2(kotlin.math.floor(units / step + 1e-6) * step)
}
