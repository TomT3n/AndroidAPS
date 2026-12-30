package app.aaps.webui

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Reads what the user takes out of Glooko: the export (a zip, or its CSV files) and the printed report.
 *
 * Only for the report to the clinic ([Reports]). Nothing of it goes into the database: the active insulin, the calculator
 * and the loop work on that, and insulin that another device gave must not come into them here.
 */
object GlookoExport {

    /** One bolus. All glucose is in mmol/L. */
    data class Bolus(val time: Long, val units: Double, val glucose: Double?, val carbs: Double)

    /** What the calculator of the pump suggested for the bolus at [time], from the printed report. The export does not have it. */
    data class Suggestion(val time: Long, val given: Double, val total: Double, val meal: Double, val correction: Double, val active: Double)

    /** The insulin of one day. */
    data class Day(val date: LocalDate, val bolus: Double, val basal: Double)

    /** From [from] until [to]. In that time the data of Glooko count, and not the insulin of the app. */
    data class Period(val from: Long, val to: Long)

    data class Data(
        val glucose: List<Pair<Long, Double>> = emptyList(), val finger: List<Pair<Long, Double>> = emptyList(), val boluses: List<Bolus> = emptyList(),
        val days: List<Day> = emptyList(), val alarms: List<Pair<Long, String>> = emptyList(), val suggestions: List<Suggestion> = emptyList(), val periods: List<Period> = emptyList()
    ) {

        fun covers(time: Long) = periods.any { time >= it.from && time < it.to }

        /** Both together. The same record from two files counts once, and the newest total of a day counts. */
        operator fun plus(other: Data) = Data(
            (glucose + other.glucose).distinctBy { it.first }.sortedBy { it.first }, (finger + other.finger).distinct().sortedBy { it.first },
            together(boluses, other.boluses), (days + other.days).groupBy { it.date }.map { (_, same) -> same.maxBy { it.bolus + it.basal } }.sortedBy { it.date },
            (alarms + other.alarms).distinct().sortedBy { it.first }, (suggestions + other.suggestions).distinct().sortedBy { it.time }, joined(periods + other.periods)
        )

        /** Two equal doses in one minute of one file are two doses. The same one in two files is one. */
        private fun together(old: List<Bolus>, new: List<Bolus>): List<Bolus> {
            val counted = old.groupingBy { it }.eachCount().toMutableMap()
            return (old + new.filter { bolus -> counted.getOrDefault(bolus, 0).let { left -> if (left > 0) { counted[bolus] = left - 1; false } else true } }).sortedBy { it.time }
        }
    }

    class NotReadable(message: String) : Exception(message)

    /** The name of the user, as it stands in the first line of the tables, or null. */
    fun nameIn(files: List<Pair<String, String>>): String? = files.firstNotNullOfOrNull { (_, text) -> OWNER.find(text.removePrefix("\uFEFF").lineSequence().firstOrNull().orEmpty())?.groupValues?.get(1)?.trim()?.ifEmpty { null } }

    /** The date of birth, as it stands on the printed report, or null. */
    fun bornIn(pages: List<String>): String? = pages.firstNotNullOfOrNull { page -> BORN.find(page)?.groupValues?.get(1)?.replace(WHITE, " ") }

    /** [name] and the content of a file. A zip gives its CSV files. */
    fun unpack(name: String, content: ByteArray): List<Pair<String, String>> {
        if (!name.endsWith(".zip", ignoreCase = true)) return listOf(name.substringAfterLast('/') to content.toString(Charsets.UTF_8))
        val files = mutableListOf<Pair<String, String>>()
        var size = 0L
        ZipInputStream(ByteArrayInputStream(content)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory || !entry.name.endsWith(".csv", ignoreCase = true)) continue
                val buffer = ByteArrayOutputStream()
                val part = ByteArray(16_384)
                while (true) {
                    val read = zip.read(part)
                    if (read < 0) break
                    size += read
                    if (size > MAX_BYTES) throw NotReadable("Filen er for stor.")
                    buffer.write(part, 0, read)
                }
                files += entry.name.substringAfterLast('/') to buffer.toString(Charsets.UTF_8.name())
            }
        }
        return files
    }

    /** The CSV files of one export. */
    fun readCsv(files: List<Pair<String, String>>, zone: ZoneId): Data {
        val tables = files.mapNotNull { (name, text) -> table(name, text) }
        fun rows(kind: String) = tables.filter { it.kind == kind }
        val glucose = rows("cgm_data").flatMap { table -> table.rows.map { time(it[0], zone) to maxOf(LO, number(it[1]) * table.factor) } }
        val finger = rows("bg_data").flatMap { table -> table.rows.map { time(it[0], zone) to number(it[1]) * table.factor } }
        val boluses = rows("bolus_data").flatMap { table ->
            table.rows.map { Bolus(time(it[0], zone), number(it[5]), it[2].toNumber()?.takeIf { value -> value > 0 }?.times(table.factor), it[3].toNumber() ?: 0.0) }
        }
        val days = rows("insulin_data").flatMap { table -> table.rows.map { Day(moment(it[0]).toLocalDate(), number(it[1]), number(it[3])) } }
        val alarms = rows("alarms_data").flatMap { table -> table.rows.map { time(it[0], zone) to it[1] } }
        if (glucose.isEmpty() && boluses.isEmpty()) throw NotReadable("Fant ingen data fra Glooko i filen. Velg eksporten med CSV-filer.")
        val range = tables.firstNotNullOfOrNull { it.range } ?: (day(glucose.minOfOrNull { it.first } ?: boluses.minOf { it.time }, zone) to day(glucose.maxOfOrNull { it.first } ?: boluses.maxOf { it.time }, zone))
        val times = glucose.map { it.first } + boluses.map { it.time }
        // A date of the wrong form can be read as another day
        if (times.any { day(it, zone) < range.first || day(it, zone) > range.second }) throw NotReadable("Datoene i filen kunne ikke leses.")
        // The last day of an export ends when it was made
        val last = times.max()
        val end = range.second.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val to = if (end - last < NIGHT_MS) end else last + 60_000L
        return Data() + Data(glucose, finger, boluses, days, alarms, emptyList(), listOf(Period(range.first.atStartOfDay(zone).toInstant().toEpochMilli(), to)))
    }

    /**
     * The table "Pump Boluses" of the page of a day. In the text of the PDF come first the five numbers of each bolus, then
     * the marks of an extended bolus, and at the end the times. A day whose numbers and times do not go together is left out.
     */
    fun readPdf(pages: List<String>, zone: ZoneId): List<Suggestion> = pages.filter { "Pump Boluses" in it && "Insulin On Board" in it }.flatMap { page ->
        val date = DAY.find(page)?.let { runCatching { LocalDate.parse("${it.groupValues[1]} ${it.groupValues[2]} ${it.groupValues[3]}", PDF_DATE) }.getOrNull() } ?: return@flatMap emptyList()
        val words = page.split(WHITE).filter { it.isNotEmpty() }
        val start = words.indexOf("Carbs") + 1
        val end = words.indexOf("System").takeIf { it > start } ?: return@flatMap emptyList()
        val table = words.subList(start, end)
        val numbers = mutableListOf<List<Double>>()
        var i = 0
        while (i + 6 < table.size) {
            val five = table.subList(i, i + 5).map { it.toDoubleOrNull() }
            if (five.all { it != null } && table[i + 5] == "-" && table[i + 6] == "-") {
                numbers += five.filterNotNull()
                i += 7
            } else i++
        }
        val times = COLUMN.findAll(page.substring(page.indexOf("Pump Boluses"))).map { it.groupValues[1] }.toList()
        if (times.size != numbers.size) return@flatMap emptyList()
        times.zip(numbers) { time, (given, total, meal, correction, active) ->
            Suggestion(date.atTime(time.substring(0, 2).toInt(), time.substring(3, 5).toInt()).atZone(zone).toInstant().toEpochMilli(), given, total, meal, correction, active)
        }
    }

    // region the file of the app

    fun write(data: Data): String = buildString {
        data.periods.forEach { appendLine("p;${it.from};${it.to}") }
        data.days.forEach { appendLine("d;${it.date};${it.bolus};${it.basal}") }
        data.glucose.forEach { appendLine("g;${it.first};${it.second}") }
        data.finger.forEach { appendLine("f;${it.first};${it.second}") }
        data.boluses.forEach { appendLine("b;${it.time};${it.units};${it.glucose ?: ""};${it.carbs}") }
        data.suggestions.forEach { appendLine("s;${it.time};${it.given};${it.total};${it.meal};${it.correction};${it.active}") }
        data.alarms.forEach { appendLine("a;${it.first};${it.second}") }
    }

    fun read(text: String): Data {
        val rows = text.lineSequence().filter { it.isNotEmpty() }.map { it.split(';', limit = 7) }.groupBy { it[0] }
        fun <T> of(kind: String, make: (List<String>) -> T) = rows[kind].orEmpty().map(make)
        return Data(
            of("g") { it[1].toLong() to it[2].toDouble() }, of("f") { it[1].toLong() to it[2].toDouble() }, of("b") { Bolus(it[1].toLong(), it[2].toDouble(), it[3].toDoubleOrNull(), it[4].toDouble()) },
            of("d") { Day(LocalDate.parse(it[1]), it[2].toDouble(), it[3].toDouble()) }, of("a") { it[1].toLong() to it.drop(2).joinToString(";") },
            of("s") { Suggestion(it[1].toLong(), it[2].toDouble(), it[3].toDouble(), it[4].toDouble(), it[5].toDouble(), it[6].toDouble()) }, of("p") { Period(it[1].toLong(), it[2].toLong()) }
        )
    }

    // endregion

    private class Table(val kind: String, val rows: List<List<String>>, val factor: Double, val range: Pair<LocalDate, LocalDate>?)

    private fun table(name: String, text: String): Table? {
        val kind = KINDS.firstOrNull { name.startsWith(it) } ?: return null
        val lines = text.removePrefix("\uFEFF").lines().filter { it.isNotBlank() }
        val head = lines.indexOfFirst { it.startsWith("Timestamp") }
        if (head < 0) throw NotReadable("Filen $name har en form appen ikke kjenner. Ta eksporten fra Glooko på engelsk.")
        val columns = cells(lines[head])
        val range = RANGE.find(lines.take(head).joinToString(" "))?.let { date(it.groupValues[1]) to date(it.groupValues[2]) }
        return Table(kind, lines.drop(head + 1).map(::cells).filter { it.size >= columns.size - 1 }, if (columns.any { "mg/dl" in it.lowercase() }) MGDL else 1.0, range)
    }

    private fun cells(line: String): List<String> {
        val cells = mutableListOf(StringBuilder())
        var quoted = false
        line.forEach { if (it == '"') quoted = !quoted else if (it == ',' && !quoted) cells += StringBuilder() else cells.last().append(it) }
        return cells.map { it.toString().trim() }
    }

    private fun joined(periods: List<Period>): List<Period> = periods.sortedBy { it.from }.fold(mutableListOf()) { list, next ->
        val last = list.lastOrNull()
        if (last != null && next.from <= last.to) list[list.lastIndex] = Period(last.from, maxOf(last.to, next.to)) else list += next
        list
    }

    private fun String.toNumber(): Double? = toDoubleOrNull()?.takeIf { it.isFinite() }

    // The sensor writes LO and HI where it cannot measure, and Glooko writes 0.1 for LO
    private fun number(text: String): Double = when (text.lowercase()) {
        "lo", "low" -> 0.1
        "hi", "high" -> HI
        else -> text.toNumber() ?: throw NotReadable("Et tall i filen kunne ikke leses: $text")
    }

    private fun moment(text: String): LocalDateTime {
        MOMENTS.forEach { form -> try { return LocalDateTime.parse(text, form) } catch (_: DateTimeParseException) { } }
        throw NotReadable("En dato i filen kunne ikke leses: $text")
    }

    private fun date(text: String): LocalDate = moment("$text 00:00").toLocalDate()
    private fun time(text: String, zone: ZoneId): Long = moment(text).atZone(zone).toInstant().toEpochMilli()
    private fun day(time: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

    /** Under what the sensor can measure. */
    const val LO = 2.1
    private const val HI = 22.3
    private const val MGDL = 1 / 18.018
    private const val MAX_BYTES = 200_000_000L
    private const val NIGHT_MS = 30 * 60_000L
    private val OWNER = Regex("^\"?Name:([^,\"]+)")
    private val BORN = Regex("DOB:\\s*(\\d{1,2}\\s+\\p{L}{3,}\\s+\\d{4})")
    private val KINDS = listOf("cgm_data", "bg_data", "bolus_data", "insulin_data", "alarms_data")
    private val MOMENTS = listOf("dd/MM/yyyy HH:mm", "yyyy-MM-dd HH:mm", "dd.MM.yyyy HH:mm").map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }
    private val RANGE = Regex("""Date range:\s*([\d/.-]+)\s+-\s+([\d/.-]+)""")
    private val DAY = Regex("""day, (\d{1,2}) ([A-Z][a-z]{2}) (\d{4})""")
    private val PDF_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    private val COLUMN = Regex("""\b\d{1,2}\s+(\d\d:\d\d)\b""")
    private val WHITE = Regex("""\s+""")
}
