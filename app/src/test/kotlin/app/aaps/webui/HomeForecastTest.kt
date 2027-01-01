package app.aaps.webui

import app.aaps.core.data.iob.CobInfo
import app.aaps.core.data.model.GV
import app.aaps.core.data.model.RM
import app.aaps.core.data.model.SourceSensor
import app.aaps.core.data.model.TrendArrow
import app.aaps.core.interfaces.aps.APS
import app.aaps.core.interfaces.aps.APSResult
import app.aaps.core.interfaces.aps.IobTotal
import app.aaps.core.interfaces.aps.Loop
import app.aaps.core.interfaces.aps.Predictions
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.iob.IobCobCalculator
import app.aaps.core.interfaces.plugin.ActivePlugin
import app.aaps.core.interfaces.plugin.PluginBase
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.shared.tests.TestBase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.withSettings
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class HomeForecastTest : TestBase() {

    private var now = 1_000_000_000L
    private val loop: Loop = mock()
    private val prefs: WebUiPrefs = mock()
    private val persistence: PersistenceLayer = mock()
    private val calculator: IobCobCalculator = mock()
    private val reports: Reports = mock()
    private var kept = ""
    private var still = ""
    private val algorithm: PluginBase = org.mockito.Mockito.mock(PluginBase::class.java, withSettings().extraInterfaces(APS::class.java))
    private val aps get() = algorithm as APS
    private val lines = Predictions(IOB = listOf(100, 90, 80))
    private lateinit var sut: HomeForecast

    @BeforeEach
    fun setUp() {
        val active: ActivePlugin = mock()
        val dateUtil: DateUtil = mock()
        val result: APSResult = mock()
        whenever(dateUtil.now()).thenAnswer { now }
        whenever(active.activeAPS).thenReturn(aps)
        whenever(algorithm.isEnabled()).thenReturn(true)
        whenever(result.predictions()).thenReturn(lines)
        whenever(aps.lastAPSResult).thenReturn(result)
        whenever(prefs.forecast).thenReturn(true)
        whenever(prefs.forecastErrors).thenAnswer { kept }
        doAnswer { kept = it.arguments[0] as String }.whenever(prefs).forecastErrors = any()
        whenever(prefs.stillErrors).thenAnswer { still }
        doAnswer { still = it.arguments[0] as String }.whenever(prefs).stillErrors = any()
        mode(RM.Mode.DISABLED_LOOP)
        atWork(carbs = 0.0, insulin = 0.0)
        sut = HomeForecast(loop, active, rxBus, prefs, persistence, calculator, reports, dateUtil, aapsLogger)
    }

    private fun mode(mode: RM.Mode) = runBlocking { whenever(loop.runningModeRecord()).thenReturn(RM(timestamp = now, mode = mode, duration = 0)) }

    private fun atWork(carbs: Double?, insulin: Double) = runBlocking<Unit> {
        whenever(calculator.getCobInfo(any())).thenReturn(CobInfo(now, carbs, 0.0))
        whenever(calculator.calculateIobFromBolus()).thenReturn(IobTotal(now).also { it.iob = insulin })
    }

    @Test
    fun `in manual mode the algorithm is asked, and its lines are shown while they are new`() = runBlocking<Unit> {
        sut.calculate()
        verify(aps).invoke(any(), any())
        assertThat(sut.predictions(now)).isEqualTo(lines)
        assertThat(sut.predictions(now + 11 * 60_000L)).isNull()
    }

    private fun reading(at: Long, mgdl: Double) = GV(timestamp = at, value = mgdl, raw = null, noise = null, trendArrow = TrendArrow.FLAT, sourceSensor = SourceSensor.UNKNOWN)

    @Test
    fun `what was shown is compared with the readings that came, once for each step`() = runBlocking<Unit> {
        val start = now
        val readings = mutableListOf(reading(start, 100.0))
        whenever(persistence.getBgReadingsDataFromTimeToTime(any(), any(), any())).thenAnswer { readings.toList() }
        sut.calculate()
        sut.learn()
        assertThat(kept).isEmpty()

        // It said 90 for five minutes ahead, and 108 came: 1 mmol/L wrong
        now += 5 * 60_000L
        readings += reading(now, 108.0)
        sut.learn()
        sut.learn()

        val step = kept.split(';')[0].split(',')
        assertThat(step[2]).isEqualTo("1")
        assertThat(step[0].toDouble()).isWithin(0.01).of(1.0)
        assertThat(kept.split(';')[1]).isEqualTo("0.0,0.0,0")
    }

    /** The learned line takes the place of the algorithm, also with no pod. It starts with the reading itself. */
    @Test
    fun `after enough readings the line is learned from them, and the guess that nothing changes is measured too`() = runBlocking<Unit> {
        val week = GlucoseModelTest.waves(12, now)
        val readings = week.map { (time, mmol) -> reading(time, mmol * 18.0182) }.toMutableList()
        whenever(persistence.getBgReadingsDataFromTimeToTime(any(), any(), any())).thenAnswer { call -> readings.filter { it.timestamp >= call.arguments[0] as Long } }
        whenever(reports.imported()).thenReturn(GlookoExport.Data())
        assertThat(sut.learned(readings)).isNull()
        sut.train()

        val line = checkNotNull(sut.learned(readings))
        assertThat(line).hasSize(GlucoseModel.STEPS + 1)
        assertThat(line.first()).isWithin(0.01).of(week.last().second)
        sut.learn()
        now += 5 * 60_000L
        readings += reading(now, line[1] * 18.0182)
        sut.learn()
        assertThat(kept.split(';')[0].split(',')[0].toDouble()).isWithin(0.001).of(0.0)
        assertThat(still.split(';')[0]).endsWith(",1")

        whenever(prefs.forecast).thenReturn(false)
        assertThat(sut.learned(readings)).isNull()
    }

    @Test
    fun `an error belongs to the hours in which the forecast was made`() = runBlocking<Unit> {
        val readings = mutableListOf(reading(now, 100.0))
        whenever(persistence.getBgReadingsDataFromTimeToTime(any(), any(), any())).thenAnswer { readings.toList() }
        atWork(carbs = 0.0, insulin = 2.0)
        sut.calculate()
        sut.learn()
        atWork(carbs = 0.0, insulin = 0.0)
        now += 5 * 60_000L
        readings += reading(now, 108.0)
        sut.learn()
        assertThat(kept.split(';')[0]).isEqualTo("0.0,0.0,0")
        assertThat(kept.split(';')[ForecastErrors.STEPS]).endsWith(",1")

        // After a test it starts again, also with the lines that were shown before
        sut.forget()
        assertThat(kept).isEmpty()
        now += 5 * 60_000L
        readings += reading(now, 150.0)
        sut.learn()
        assertThat(kept).isEmpty()
    }

    @Test
    fun `food or a dose makes it a busy hour`() {
        assertThat(sut.isBusy(null, 0.2)).isFalse()
        assertThat(sut.isBusy(5.0, 0.0)).isTrue()
        assertThat(sut.isBusy(0.0, 0.3)).isTrue()
    }

    @Test
    fun `while the loop calculates, nobody else does`() = runBlocking<Unit> {
        listOf(RM.Mode.OPEN_LOOP, RM.Mode.CLOSED_LOOP, RM.Mode.CLOSED_LOOP_LGS, RM.Mode.DISCONNECTED_PUMP).forEach {
            mode(it)
            sut.calculate()
        }
        verify(aps, never()).invoke(any(), any())
    }

    @Test
    fun `without the choice of the user there is no forecast`() = runBlocking<Unit> {
        sut.calculate()
        whenever(prefs.forecast).thenReturn(false)
        assertThat(sut.predictions(now)).isNull()
        now += 60_000L
        sut.calculate()
        verify(aps).invoke(any(), any())
    }
}
