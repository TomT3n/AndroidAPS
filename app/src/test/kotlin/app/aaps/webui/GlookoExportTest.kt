package app.aaps.webui

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GlookoExportTest {

    private val zone = ZoneId.of("Europe/Oslo")
    private fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    private fun files(range: String = "01/03/2026 - 02/03/2026") = listOf(
        "cgm_data_1.csv" to "\uFEFFName:Test Person,Date range:$range\nTimestamp,CGM Glucose Value (mmol/L),Serial number\n02/03/2026 17:53,5.3,1\n02/03/2026 17:48,0.1,1\n01/03/2026 00:02,8.4,1\n",
        "bolus_data_1.csv" to "Name:Test Person,Date range:$range\nTimestamp,Insulin type,Blood glucose input (mmol/L),Carbs input (g),Carbs ratio,Insulin delivered (U),Initial delivery (U),Extended delivery (U),Serial number\n01/03/2026 02:41,Normal,6.4,50.0,5.0,9.55,,,1\n01/03/2026 09:07,Normal,0.0,0.0,5.0,3.0,,,1\n",
        "insulin_data_1.csv" to "Name:Test Person,Date range:$range\nTimestamp,Total bolus (U),Total insulin (U),Total basal (U),Serial number\n01/03/2026 23:59,12.55,32.55,20.0,1\n",
        "basal_data_1.csv" to "something else",
        "alarms_data_1.csv" to "Name:Test Person,Date range:$range\nTimestamp,Alarm/Event,Serial number\n01/03/2026 16:31,\"Low, change soon.\",1\n"
    )

    @Test
    fun `an export is read, and a zip of it gives the same`() {
        val data = GlookoExport.readCsv(files(), zone)

        assertThat(data.glucose).containsExactly(at("2026-03-01T00:02") to 8.4, at("2026-03-02T17:48") to GlookoExport.LO, at("2026-03-02T17:53") to 5.3).inOrder()
        assertThat(data.boluses).containsExactly(GlookoExport.Bolus(at("2026-03-01T02:41"), 9.55, 6.4, 50.0), GlookoExport.Bolus(at("2026-03-01T09:07"), 3.0, null, 0.0)).inOrder()
        assertThat(data.days).containsExactly(GlookoExport.Day(LocalDate.of(2026, 3, 1), 12.55, 20.0))
        assertThat(data.alarms.single().second).isEqualTo("Low, change soon.")

        val zip = ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { zip -> files().forEach { (name, text) -> zip.putNextEntry(ZipEntry("Insulin data/$name")); zip.write(text.toByteArray()); zip.closeEntry() } } }
        assertThat(GlookoExport.readCsv(GlookoExport.unpack("export.zip", zip.toByteArray()), zone)).isEqualTo(data)
    }

    /** The export was made at 17:53 on its last day. What the app gives after that is not in it. */
    @Test
    fun `the last day counts only until the export was made`() {
        val data = GlookoExport.readCsv(files(), zone)

        assertThat(data.covers(at("2026-03-01T00:00"))).isTrue()
        assertThat(data.covers(at("2026-03-02T17:50"))).isTrue()
        assertThat(data.covers(at("2026-03-02T18:30"))).isFalse()
    }

    @Test
    fun `the same export two times counts one time`() {
        val once = GlookoExport.readCsv(files(), zone)
        assertThat(once + once).isEqualTo(once)
        assertThat(GlookoExport.read(GlookoExport.write(once))).isEqualTo(once)
    }

    @Test
    fun `two equal doses in one minute stay two`() {
        val bolus = GlookoExport.Bolus(5L, 1.0, null, 0.0)
        val data = GlookoExport.Data(boluses = listOf(bolus, bolus))
        assertThat((data + data).boluses).hasSize(2)
    }

    @Test
    fun `a file that is not from Glooko is refused`() {
        assertThrows<GlookoExport.NotReadable> { GlookoExport.readCsv(listOf("budget.csv" to "a,b\n1,2"), zone) }
        assertThrows<GlookoExport.NotReadable> { GlookoExport.readCsv(files(range = "05/03/2026 - 06/03/2026"), zone) }
    }

    /** The order of the words is the one that Android reads from such a page. */
    @Test
    fun `the suggestions come from the printed report`() {
        val page = "Bolus Delivered\nSuggested\nMEAL\nCorrection\nInsulin On Board\nInitial\nExtended\nDuration Glucose (CGM)\nGlucose (BG)\nCarbs\n8\n4.9\n0\n4.9\n0\n-\n-\n-\n-15\n0\n13.7\n13.7\n14\n-0.3\n4.25\n-\n-\n- 10.2\n-50\n" +
            "-\n-\n-\n-\n-\n-\n-\n-\n-\n- System (Omnipod 5)\nPump Boluses\nStatistics\nTuesday, 1 Dec 2026\n00 01 02 03\n1\n00:46\n2\n01:49\n3 4 5 6 7 8 9 10 1/DEC 30/NOV - 29/DEC"

        assertThat(GlookoExport.readPdf(listOf("Another page", page), zone)).containsExactly(
            GlookoExport.Suggestion(at("2026-12-01T00:46"), 8.0, 4.9, 0.0, 4.9, 0.0), GlookoExport.Suggestion(at("2026-12-01T01:49"), 13.7, 13.7, 14.0, -0.3, 4.25)
        ).inOrder()
    }

    @Test
    fun `the app fills only the gaps of the other source`() {
        val minute = 60_000L
        val merged = Reports.merge(listOf(0L to 5.0, 5 * minute to 5.1, 30 * minute to 6.0), listOf(2 * minute to 9.0, 15 * minute to 5.5, 33 * minute to 9.0, 40 * minute to 6.2))
        assertThat(merged.map { it.second }).containsExactly(5.0, 5.1, 5.5, 6.0, 6.2).inOrder()
    }

    @Test
    fun `a month keeps its numbers`() {
        val month = Reports.month(YearMonth.of(2026, 3), listOf(2.5, 3.5, 5.0, 10.0, 12.0, 15.0, 7.0, 8.0, 9.0, 10.0), listOf(60.0 to 30.0, 50.0 to 34.0), 500.0)
        assertThat(month.shares).containsExactly(0.1, 0.1, 0.6, 0.1, 0.1).inOrder()
        assertThat(month.average).isWithin(1e-9).of(8.2)
        assertThat(month.bolus).isEqualTo(55.0)
        assertThat(month.carbs).isEqualTo(250.0)
        assertThat(Reports.Month.read(month.write())).isEqualTo(month)
    }

    @Test
    fun `the name and the date of birth come from the files`() {
        assertThat(GlookoExport.nameIn(listOf("cgm_data_1.csv" to "\uFEFFName:Test Person,Date range:01/03/2026 - 02/03/2026\nTimestamp"))).isEqualTo("Test Person")
        assertThat(GlookoExport.nameIn(listOf("cgm_data_1.csv" to "Timestamp,Value"))).isNull()
        assertThat(GlookoExport.bornIn(listOf("Side 1", "Test Person\nDOB: 1 Jan 2000\nDiabetes: Type 1"))).isEqualTo("1 Jan 2000")
        assertThat(GlookoExport.bornIn(listOf("Side 1"))).isNull()
    }
}
