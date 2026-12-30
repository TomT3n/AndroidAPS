package app.aaps.webui

import android.content.Context
import app.aaps.core.data.configuration.Constants
import app.aaps.core.data.model.BS
import app.aaps.core.data.model.GlucoseUnit
import app.aaps.core.data.model.RM
import app.aaps.core.data.model.TB
import app.aaps.core.data.model.TE
import app.aaps.core.data.time.T
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.profile.Profile
import app.aaps.core.interfaces.profile.ProfileFunction
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.objects.extensions.convertedToAbsolute
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The report for the clinic: the data of the app, and of Glooko for the time before it.
 *
 * It only reads the database, and never writes to it. What it keeps is in files of its own, so nothing here can change a
 * dose, the active insulin or the loop.
 */
@SingleIn(AppScope::class)
@Inject
class Reports(private val context: Context, private val persistenceLayer: PersistenceLayer, private val profileFunction: ProfileFunction, private val dateUtil: DateUtil) {

    /** The numbers of one month. They stay when the database has deleted its readings, which it does after six months. */
    data class Month(val month: YearMonth, val count: Int, val average: Double, val deviation: Double, val shares: List<Double>, val bolus: Double, val basal: Double, val carbs: Double) {

        fun write() = (listOf(month, count, average, deviation) + shares + listOf(bolus, basal, carbs)).joinToString(";")

        companion object {

            fun read(line: String): Month? = line.split(';').takeIf { it.size == 12 }?.let { part ->
                val number = part.drop(2).map { it.toDoubleOrNull() ?: return null }
                Month(YearMonth.parse(part[0]), part[1].toInt(), number[0], number[1], number.subList(2, 7), number[7], number[8], number[9])
            }
        }
    }

    private class Dose(val time: Long, val units: Double, val glucose: Double?, val carbs: Double, val automatic: Boolean)

    /** Everything of a time, from both sources. */
    private class Span(val glucose: List<Pair<Long, Double>>, val finger: List<Pair<Long, Double>>, val doses: List<Dose>, val carbs: List<Pair<Long, Double>>, val days: Map<LocalDate, Pair<Double, Double>>, val rates: List<Pair<Long, Double>>, val events: List<Pair<Long, String>>)

    private val lock = Mutex()
    private val folder get() = File(context.filesDir, "report").apply { mkdirs() }
    private val glookoFile get() = File(folder, "glooko.txt")
    private val monthsFile get() = File(folder, "months.txt")
    private val suggestionsFile get() = File(folder, "suggestions.txt")

    @Volatile private var loaded: GlookoExport.Data? = null

    private fun glooko(): GlookoExport.Data = loaded ?: (if (glookoFile.exists()) GlookoExport.read(glookoFile.readText()) else GlookoExport.Data()).also { loaded = it }

    suspend fun imported(): GlookoExport.Data = lock.withLock { glooko() }

    /** Adds [data] to what was taken from Glooko before. */
    suspend fun add(data: GlookoExport.Data): Unit = lock.withLock {
        val all = glooko() + data
        save(glookoFile, GlookoExport.write(all))
        loaded = all
    }

    suspend fun forgetImported(): Unit = lock.withLock {
        // The months in that time hold numbers of Glooko. Those the database still has are worked out again
        val zone = ZoneId.systemDefault()
        val periods = glooko().periods
        val kept = (if (monthsFile.exists()) monthsFile.readLines().mapNotNull(Month::read) else emptyList()).filter { month ->
            val from = month.month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val to = month.month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            periods.none { it.from < to && it.to > from }
        }
        save(monthsFile, kept.joinToString("\n") { it.write() })
        glookoFile.delete()
        loaded = GlookoExport.Data()
    }

    /** Keeps what the calculator suggested, for the share of doses that the user changed. */
    suspend fun keep(suggestion: GlookoExport.Suggestion): Unit = lock.withLock {
        val old = suggestions().filter { it.time > suggestion.time - KEPT_MS }
        save(suggestionsFile, GlookoExport.write(GlookoExport.Data(suggestions = old + suggestion)))
    }

    private fun suggestions() = if (suggestionsFile.exists()) GlookoExport.read(suggestionsFile.readText()).suggestions else emptyList()

    /** Works out the months again and keeps the best of old and new. */
    suspend fun keepMonths(): List<Month> = lock.withLock {
        val zone = ZoneId.systemDefault()
        val current = YearMonth.from(Instant.ofEpochMilli(dateUtil.now()).atZone(zone))
        val kept = (if (monthsFile.exists()) monthsFile.readLines().mapNotNull(Month::read) else emptyList()).associateBy { it.month }.toMutableMap()
        for (back in MONTHS - 1L downTo 0L) {
            val month = current.minusMonths(back)
            val from = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val to = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val span = span(from, minOf(to, dateUtil.now()), zone)
            if (span.glucose.isEmpty() || span.glucose.size < (kept[month]?.count ?: 0)) continue
            kept[month] = month(month, span.glucose.map { it.second }, span.days.values, span.carbs.sumOf { it.second })
        }
        save(monthsFile, kept.values.sortedBy { it.month }.joinToString("\n") { it.write() })
        (MONTHS - 1L downTo 0L).mapNotNull { kept[current.minusMonths(it)] }
    }

    /** The report, as `rapport.js` reads it. [settings] are the tables of the last page. */
    suspend fun build(name: String, born: String, settings: List<Pair<String, List<Pair<String, String>>>>, target: Double, days: Long = DAYS): JsonObject {
        val months = keepMonths()
        return lock.withLock {
            val zone = ZoneId.systemDefault()
            val today = Instant.ofEpochMilli(dateUtil.now()).atZone(zone).toLocalDate()
            val first = today.minusDays(days - 1)
            val from = first.atStartOfDay(zone).toInstant().toEpochMilli()
            val span = span(from, dateUtil.now(), zone)
            val modes = modes(from, dateUtil.now())
            val glooko = glooko()
            val known = (glooko.suggestions + suggestions()).filter { it.time > from }
            // The rate of the basal is shown day by day only, and those pages are for two weeks
            val ratesFrom = today.minusDays(DAILY - 1).atStartOfDay(zone).toInstant().toEpochMilli()
            fun clock(time: Long) = Instant.ofEpochMilli(time).atZone(zone).toLocalDateTime().toInstant(ZoneOffset.UTC).toEpochMilli()
            buildJsonObject {
                put("navn", name)
                put("fdt", born)
                put("laget", today.format(DATE))
                put("dager", days)
                put("mal", target)
                put("fra", first.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
                put("til", today.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
                putPairs("cgm", span.glucose.map { clock(it.first) to it.second })
                putPairs("bg", span.finger.map { clock(it.first) to it.second })
                putJsonArray("bolus") {
                    span.doses.forEach { dose ->
                        val suggested = if (dose.automatic) null else suggestionFor(dose.time, dose.units, known)
                        addJsonObject {
                            put("t", clock(dose.time)); put("u", dose.units); put("g", dose.glucose); put("c", dose.carbs); if (dose.automatic) put("x", 1)
                            suggested?.let { put("s", it.total); put("m", it.meal); put("k", it.correction); put("iob", it.active) }
                        }
                    }
                }
                putJsonArray("karb") { span.carbs.forEach { (time, grams) -> addJsonObject { put("t", clock(time)); put("c", grams) } } }
                putJsonArray("alarm") { span.events.forEach { (time, text) -> addJsonArray { add(clock(time)); add(text) } } }
                putJsonObject("dag") { span.days.forEach { (day, units) -> putJsonArray(day.toString()) { add(units.first); add(units.second) } } }
                putPairs("rate", span.rates.filter { it.first >= ratesFrom }.map { clock(it.first) to it.second })
                put("steg", STEP_MS)
                putJsonArray("pause") { }
                putJsonArray("styring") { modes.forEach { (mode, share) -> addJsonArray { add(mode.first); add(max(share, 0.001)); add(mode.second); add("${Math.round(share * 100)} %") } } }
                putJsonArray("mnd") {
                    val current = YearMonth.from(today)
                    for (back in MONTHS - 1L downTo 0L) {
                        val month = current.minusMonths(back)
                        addJsonObject {
                            put("n", month.format(MONTH))
                            val numbers = months.firstOrNull { it.month == month }
                            if (numbers == null) put("u", JsonNull) else putJsonObject("u") {
                                put("m", numbers.average); put("sd", numbers.deviation)
                                SHARES.zip(numbers.shares).forEach { (key, share) -> put(key, share) }
                                put("bo", numbers.bolus); put("ba", numbers.basal); put("khd", numbers.carbs)
                                put("akt", (numbers.count / (READINGS_A_DAY * (if (month == current) today.dayOfMonth else month.lengthOfMonth()))).coerceAtMost(1.0))
                            }
                        }
                    }
                }
                putJsonArray("innst") { settings.forEach { (title, rows) -> addJsonArray { add(title); addJsonArray { rows.forEach { (what, value) -> addJsonArray { add(what); add(value) } } } } } }
            }
        }
    }

    /** The numbers of the page with statistics, for the last [days]. */
    suspend fun statistics(days: Int, low: Double, high: Double): JsonObject = lock.withLock {
        val zone = ZoneId.systemDefault()
        val now = dateUtil.now()
        val from = now - T.days(days.toLong()).msecs()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        // Insulin is counted for whole days. For the last day it is the one that goes on now
        val first = if (days == 1) today else today.minusDays(days.toLong())
        val firstMs = first.atStartOfDay(zone).toInstant().toEpochMilli()
        val span = span(minOf(from, firstMs), now, zone)
        fun counts(day: LocalDate) = days == 1 && day == today || days > 1 && day >= first && day < today
        val insulin = span.days.filter { counts(it.key) && it.value.first + it.value.second > 0 }.map { Statistics.Day(it.key, it.value.first, it.value.second) }
        val carbs = span.carbs.filter { counts(Instant.ofEpochMilli(it.first).atZone(zone).toLocalDate()) }
        fun readings(list: List<Pair<Long, Double>>) = list.map { Statistics.Reading(it.first, it.second) }
        val before = merge(glooko().glucose.filter { it.first in from - (now - from) until from }, ownReadings(from - (now - from), from))
        Statistics(low, high, zone).of(
            days, now, readings(span.glucose.filter { it.first > from }), readings(before), insulin,
            if (carbs.isEmpty()) null else carbs.sumOf { it.second } / insulin.size.coerceAtLeast(carbs.map { Instant.ofEpochMilli(it.first).atZone(zone).toLocalDate() }.distinct().size)
        )
    }

    /** What happened again and again in the last [days]. */
    suspend fun patterns(days: Int, low: Double, high: Double): JsonObject = lock.withLock {
        val now = dateUtil.now()
        val span = span(now - T.days(days.toLong()).msecs(), now, ZoneId.systemDefault())
        Patterns(low, high, ZoneId.systemDefault()).again(span.glucose.map { Statistics.Reading(it.first, it.second) }, span.carbs, span.doses.filter { !it.automatic }.map { it.time to it.units })
    }

    /** The time before and after the last changes of the profile. */
    suspend fun changes(low: Double, high: Double): JsonObject = lock.withLock {
        val now = dateUtil.now()
        val changes = Patterns.changesOf(persistenceLayer.getProfileSwitches())
        val from = Patterns.neededFrom(changes) ?: now
        val readings = merge(glooko().glucose.filter { it.first in from until now }, ownReadings(from, now))
        Patterns(low, high, ZoneId.systemDefault()).changes(changes, readings.map { Statistics.Reading(it.first, it.second) }, now)
    }

    private suspend fun ownReadings(from: Long, to: Long): List<Pair<Long, Double>> =
        persistenceLayer.getBgReadingsDataFromTimeToTime(from, to, ascending = true).filter { it.isValid && it.value > MIN_BG }.map { it.timestamp to it.value * Constants.MGDL_TO_MMOLL }

    private suspend fun span(from: Long, to: Long, zone: ZoneId): Span {
        val glooko = glooko()
        val taken = glooko.glucose.filter { it.first in from until to }
        val own = ownReadings(from, to)
        val events = persistenceLayer.getTherapyEventDataFromToTime(from - POD_MS, to).filter { it.isValid }.sortedBy { it.timestamp }
        val pods = events.filter { it.type == TE.Type.CANNULA_CHANGE }.map { it.timestamp }
        // The app counts its basal also when no pod is on. Insulin of the app counts only while a pod of the app can give it
        fun appGives(time: Long) = !glooko.covers(time) && pods.any { time - it in 0 until POD_MS }
        fun day(time: Long) = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

        val carbs = persistenceLayer.getCarbsFromTimeToTimeExpanded(from, to, ascending = true).filter { it.isValid && it.amount > 0 && !glooko.covers(it.timestamp) }.map { it.timestamp to it.amount }
        val glucose = merge(taken, own)
        val doses = persistenceLayer.getBolusesFromTimeToTime(from, to, ascending = true).filter { it.isValid && it.type != BS.Type.PRIMING && !glooko.covers(it.timestamp) && (it.ids.pumpSerial == null || appGives(it.timestamp)) }.map { bolus ->
            Dose(bolus.timestamp, bolus.amount, glucose.lastOrNull { it.first <= bolus.timestamp }?.takeIf { bolus.timestamp - it.first < FRESH_MS }?.second, carbs.filter { abs(it.first - bolus.timestamp) < SAME_MS }.sumOf { it.second }, bolus.type == BS.Type.SMB)
        }
        val given = glooko.boluses.filter { it.time in from until to }
        val rates = if (pods.isEmpty()) emptyList() else rates(from, to, ::appGives)
        val days = glooko.days.associate { it.date to (it.bolus to it.basal) }.filterKeys { it >= day(from) && it <= day(to - 1) }.toMutableMap()
        doses.forEach { dose -> days.merge(day(dose.time), dose.units to 0.0) { a, b -> a.first + b.first to a.second + b.second } }
        rates.forEach { (time, rate) -> days.merge(day(time), 0.0 to rate * STEP_MS / T.hours(1).msecs()) { a, b -> a.first + b.first to a.second + b.second } }
        return Span(
            glucose = glucose,
            finger = glooko.finger.filter { it.first in from until to } + events.filter { it.type == TE.Type.FINGER_STICK_BG_VALUE && it.timestamp >= from && !glooko.covers(it.timestamp) }.mapNotNull { event ->
                event.glucose?.let { event.timestamp to if (event.glucoseUnit == GlucoseUnit.MGDL) it * Constants.MGDL_TO_MMOLL else it }
            },
            doses = (given.map { Dose(it.time, it.units, it.glucose, it.carbs, automatic = false) } + doses).sortedBy { it.time },
            carbs = (given.filter { it.carbs > 0 }.map { it.time to it.carbs } + carbs).sortedBy { it.first },
            days = days.toSortedMap(),
            rates = rates,
            events = (glooko.alarms.filter { it.first in from until to } + events.filter { it.timestamp >= from && !glooko.covers(it.timestamp) }.mapNotNull { event ->
                CHANGES[event.type]?.let { event.timestamp to it }
            }).sortedBy { it.first }
        )
    }

    private suspend fun rates(from: Long, to: Long, isGiven: (Long) -> Boolean): List<Pair<Long, Double>> {
        val temporary = persistenceLayer.getTemporaryBasalsStartingFromTimeToTime(from - T.days(1).msecs(), to, ascending = true).filter { it.isValid }
        val profiles = HashMap<Long, Profile?>()
        var next = 0
        var last: TB? = null
        return (from until to step STEP_MS).mapNotNull { time ->
            while (next < temporary.size && temporary[next].timestamp <= time) last = temporary[next++]
            if (!isGiven(time)) return@mapNotNull null
            val hour = time / T.hours(1).msecs()
            if (hour !in profiles) profiles[hour] = profileFunction.getProfile(time)
            val profile = profiles[hour] ?: return@mapNotNull null
            time to (last?.takeIf { time < it.end }?.convertedToAbsolute(time, profile) ?: profile.getBasal(time))
        }
    }

    /** The share of each mode, while a pod of the app was on. */
    private suspend fun modes(from: Long, to: Long): List<Pair<Pair<String, String>, Double>> {
        val glooko = glooko()
        val pods = persistenceLayer.getTherapyEventDataFromToTime(from - POD_MS, to).filter { it.isValid && it.type == TE.Type.CANNULA_CHANGE }.map { it.timestamp }
        val hours = (from until to step T.hours(1).msecs()).filter { time -> !glooko.covers(time) && pods.any { time - it in 0 until POD_MS } }
        if (hours.isEmpty()) return emptyList()
        return hours.map { MODES[persistenceLayer.getRunningModeActiveAt(it).mode] ?: OTHER_MODE }.groupingBy { it }.eachCount().map { (mode, count) -> mode to count.toDouble() / hours.size }.sortedByDescending { it.second }
    }

    private fun JsonObjectBuilder.putPairs(key: String, list: List<Pair<Long, Double>>) = putJsonArray(key) { list.forEach { (time, value) -> addJsonArray { add(time); add(Math.round(value * 100) / 100.0) } } }

    /** Never half a file: the app can be ended at any time. */
    private fun save(file: File, text: String) {
        val new = File(file.path + ".new")
        new.writeText(text)
        check(new.renameTo(file)) { "Not saved: ${file.name}" }
    }

    companion object {

        const val DAYS = 30L
        val PERIODS = listOf(14L, 30L, 90L, 365L)
        private const val DAILY = 14L
        private const val MONTHS = 12
        private const val STEP_MS = 10 * 60_000L
        private const val MIN_BG = 38.0
        private const val READINGS_A_DAY = 288.0

        /** A pod gives insulin for 80 hours. */
        private const val POD_MS = 80 * 3_600_000L
        private const val FRESH_MS = 12 * 60_000L
        private const val SAME_MS = 2 * 60_000L
        private const val KEPT_MS = 400 * 86_400_000L
        private const val SAME_READING_MS = 4 * 60_000L
        private val DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
        private val MONTH = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)
        private val SHARES = listOf("vl", "l", "ok", "h", "vh")
        private val CHANGES = mapOf(TE.Type.CANNULA_CHANGE to "Pod change", TE.Type.SENSOR_CHANGE to "Sensor change")
        private val OTHER_MODE = "Manual Mode" to "#D9A300"
        private val MODES = mapOf(
            RM.Mode.CLOSED_LOOP to ("Automated Mode" to "#0A5AA0"), RM.Mode.CLOSED_LOOP_LGS to ("Automated: only less insulin" to "#0AA97F"), RM.Mode.OPEN_LOOP to ("Manual with suggestions" to "#7FA8D8"),
            RM.Mode.DISCONNECTED_PUMP to ("Paused" to "#69727C"), RM.Mode.SUSPENDED_BY_PUMP to ("Paused" to "#69727C"), RM.Mode.SUSPENDED_BY_USER to ("Paused" to "#69727C")
        )

        /** [first], and what [second] has where [first] has nothing. */
        fun merge(first: List<Pair<Long, Double>>, second: List<Pair<Long, Double>>): List<Pair<Long, Double>> {
            val times = first.map { it.first }
            return (first + second.filter { (time, _) ->
                val at = times.binarySearch(time).let { if (it < 0) -it - 1 else it }
                (at >= times.size || times[at] - time > SAME_READING_MS) && (at == 0 || time - times[at - 1] > SAME_READING_MS)
            }).sortedBy { it.first }
        }

        /** The suggestion for the dose of [units] at [time]. The export has whole minutes, and the pod can take some time to start. */
        fun suggestionFor(time: Long, units: Double, known: List<GlookoExport.Suggestion>): GlookoExport.Suggestion? =
            known.filter { time - it.time in -SAME_MS..SAME_MS && units <= it.given + 0.06 }.minByOrNull { abs(it.given - units) * 1e6 + abs(it.time - time) }

        fun month(month: YearMonth, glucose: List<Double>, days: Collection<Pair<Double, Double>>, carbs: Double): Month {
            val average = glucose.average()
            fun share(fits: (Double) -> Boolean) = glucose.count(fits).toDouble() / glucose.size
            val count = days.size.coerceAtLeast(1)
            return Month(
                month, glucose.size, average, sqrt(glucose.sumOf { (it - average) * (it - average) } / glucose.size),
                listOf(share { it < 3.0 }, share { it >= 3.0 && it < 3.9 }, share { it in 3.9..10.0 }, share { it > 10.0 && it <= 13.9 }, share { it > 13.9 }),
                days.sumOf { it.first } / count, days.sumOf { it.second } / count, carbs / count
            )
        }
    }
}
