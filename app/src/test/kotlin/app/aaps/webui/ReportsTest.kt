package app.aaps.webui

import android.content.Context
import app.aaps.core.data.model.BS
import app.aaps.core.data.model.CA
import app.aaps.core.data.model.GV
import app.aaps.core.data.model.ICfg
import app.aaps.core.data.model.IDs
import app.aaps.core.data.model.RM
import app.aaps.core.data.model.SourceSensor
import app.aaps.core.data.model.TE
import app.aaps.core.data.model.TrendArrow
import app.aaps.core.data.model.GlucoseUnit
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.profile.EffectiveProfile
import app.aaps.core.interfaces.profile.ProfileFunction
import app.aaps.core.interfaces.utils.DateUtil
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class ReportsTest {

    @TempDir lateinit var folder: File
    private val zone = ZoneId.systemDefault()
    private val hour = 3_600_000L
    private fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
    private val now = at("2026-03-20T18:00")
    private val context: Context = mock()
    private val persistence: PersistenceLayer = mock()
    private val profiles: ProfileFunction = mock()
    private val dateUtil: DateUtil = mock()
    private val events = mutableListOf<TE>()
    private val readings = mutableListOf<GV>()
    private lateinit var sut: Reports

    @BeforeEach
    fun setUp(): Unit = runBlocking {
        whenever(context.filesDir).thenReturn(folder)
        whenever(dateUtil.now()).thenReturn(now)
        val profile: EffectiveProfile = mock()
        whenever(profile.getBasal(any())).thenReturn(1.2)
        whenever(profiles.getProfile(any())).thenReturn(profile)
        whenever(persistence.getBgReadingsDataFromTimeToTime(any(), any(), any())).thenAnswer { call -> readings.filter { it.timestamp >= call.getArgument<Long>(0) && it.timestamp < call.getArgument<Long>(1) } }
        whenever(persistence.getTherapyEventDataFromToTime(any(), any())).thenAnswer { call -> events.filter { it.timestamp >= call.getArgument<Long>(0) && it.timestamp < call.getArgument<Long>(1) } }
        whenever(persistence.getCarbsFromTimeToTimeExpanded(any(), any(), any())).thenReturn(listOf(CA(timestamp = now - 2 * hour + 30_000L, duration = 0, amount = 40.0), CA(timestamp = now - 60 * hour, duration = 0, amount = 99.0)))
        val bolus = BS(timestamp = now - 2 * hour, amount = 5.0, type = BS.Type.NORMAL, iCfg = ICfg("Test", 75, 5.0, 1.0), ids = IDs(pumpSerial = "pod"))
        whenever(persistence.getBolusesFromTimeToTime(any(), any(), any())).thenReturn(listOf(bolus, bolus.copy(timestamp = now - 60 * hour, amount = 9.0)))
        whenever(persistence.getTemporaryBasalsStartingFromTimeToTime(any(), any(), any())).thenReturn(emptyList())
        whenever(persistence.getRunningModeActiveAt(any())).thenReturn(RM(timestamp = 0, mode = RM.Mode.OPEN_LOOP, duration = 0))
        readings += (0 until 12).map { GV(timestamp = now - 60_000L - it * hour, value = 126.0, raw = null, noise = null, trendArrow = TrendArrow.FLAT, sourceSensor = SourceSensor.UNKNOWN) }
        sut = Reports(context, persistence, profiles, dateUtil)
    }

    @Test
    fun `the patterns count the meals and doses of the app`() = runBlocking {
        val rows = sut.patterns(7, 3.9, 10.0).getValue("r").jsonArray.map { it.jsonObject.getValue("k").jsonPrimitive.content }
        assertThat(rows).containsExactly("dose", "natt", "mat", "sen", "hoyt").inOrder()
    }

    @Test
    fun `with no change of the profile there is nothing to compare`() = runBlocking {
        whenever(persistence.getProfileSwitches()).thenReturn(emptyList())
        assertThat(sut.changes(3.9, 10.0).getValue("e").jsonArray).isEmpty()
    }

    private suspend fun report() = sut.build("Test Person", "1 Jan 2000", listOf("Basal" to listOf("00:00" to "1.20 U/h")), 6.0)
    private fun JsonObject.day(day: String) = getValue("dag").jsonObject[day]?.jsonArray?.map { it.jsonPrimitive.double }

    /** The app works out a basal also with no pod. In a report for the clinic that would be insulin nobody got. */
    @Test
    fun `without a pod of the app its insulin is not in the report`() = runBlocking {
        val report = report()

        assertThat(report.getValue("bolus").jsonArray).isEmpty()
        assertThat(report.getValue("rate").jsonArray).isEmpty()
        assertThat(report.getValue("cgm").jsonArray).hasSize(12)
    }

    @Test
    fun `with a pod the dose, its suggestion, its carbs and the basal are there`() = runBlocking {
        events += TE(timestamp = now - 10 * hour, type = TE.Type.CANNULA_CHANGE, glucoseUnit = GlucoseUnit.MGDL)
        sut.keep(GlookoExport.Suggestion(now - 2 * hour - 20_000L, 5.0, 4.2, 4.0, 0.2, 0.0))

        val report = report()

        val dose = report.getValue("bolus").jsonArray.single().jsonObject
        assertThat(dose.getValue("s").jsonPrimitive.double).isEqualTo(4.2)
        assertThat(dose.getValue("c").jsonPrimitive.double).isEqualTo(40.0)
        val (bolus, basal) = report.day("2026-03-20")!!
        assertThat(bolus).isEqualTo(5.0)
        assertThat(basal).isWithin(0.25).of(12.0)
    }

    /** The insulin of two sources must never add up for the same time. */
    @Test
    fun `in the time that Glooko covers the insulin of the app does not count`() = runBlocking {
        events += TE(timestamp = now - 70 * hour, type = TE.Type.CANNULA_CHANGE, glucoseUnit = GlucoseUnit.MGDL)
        val end = now - 24 * hour
        sut.add(
            GlookoExport.Data(
                glucose = listOf(now - 60 * hour to 8.0), boluses = listOf(GlookoExport.Bolus(now - 60 * hour, 3.0, 8.0, 20.0)),
                days = listOf(GlookoExport.Day(LocalDate.of(2026, 3, 18), 3.0, 15.0)), periods = listOf(GlookoExport.Period(now - 500 * hour, end))
            )
        )

        val report = report()

        assertThat(report.day("2026-03-18")).containsExactly(3.0, 15.0).inOrder()
        assertThat(report.getValue("bolus").jsonArray).hasSize(2)
        assertThat(report.getValue("karb").jsonArray).hasSize(2)
        assertThat(report.getValue("rate").jsonArray).isNotEmpty()
    }

    @Test
    fun `a month stays when the database has forgotten it`() = runBlocking {
        readings += GV(timestamp = at("2025-11-10T12:00"), value = 180.0, raw = null, noise = null, trendArrow = TrendArrow.FLAT, sourceSensor = SourceSensor.UNKNOWN)
        sut.keepMonths()
        readings.removeAt(readings.lastIndex)

        val months = report().getValue("mnd").jsonArray.map { it.jsonObject }

        assertThat(months).hasSize(12)
        assertThat(months.single { it.getValue("n").jsonPrimitive.content == "Nov" }.getValue("u").jsonObject.getValue("m").jsonPrimitive.double).isWithin(0.05).of(10.0)
        assertThat(months.single { it.getValue("n").jsonPrimitive.content == "Oct" }.getValue("u")).isEqualTo(JsonNull)
    }

    @Test
    fun `forgetting Glooko keeps the other months`() = runBlocking {
        readings += GV(timestamp = at("2025-11-10T12:00"), value = 180.0, raw = null, noise = null, trendArrow = TrendArrow.FLAT, sourceSensor = SourceSensor.UNKNOWN)
        sut.add(GlookoExport.Data(glucose = listOf(at("2026-01-10T12:00") to 7.0), periods = listOf(GlookoExport.Period(at("2026-01-10T00:00"), at("2026-01-11T00:00")))))
        sut.keepMonths()
        readings.removeAt(readings.lastIndex)

        sut.forgetImported()

        assertThat(sut.keepMonths().map { it.month.monthValue }).containsExactly(11, 3).inOrder()
        assertThat(sut.imported().periods).isEmpty()
    }
}
