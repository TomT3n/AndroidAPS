package app.aaps.webui

import app.aaps.core.data.model.RM
import app.aaps.core.interfaces.aps.APS
import app.aaps.core.interfaces.aps.APSResult
import app.aaps.core.interfaces.aps.Loop
import app.aaps.core.interfaces.aps.Predictions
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
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class HomeForecastTest : TestBase() {

    private var now = 1_000_000_000L
    private val loop: Loop = mock()
    private val prefs: WebUiPrefs = mock()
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
        mode(RM.Mode.DISABLED_LOOP)
        sut = HomeForecast(loop, active, rxBus, prefs, dateUtil, aapsLogger)
    }

    private fun mode(mode: RM.Mode) = runBlocking { whenever(loop.runningModeRecord()).thenReturn(RM(timestamp = now, mode = mode, duration = 0)) }

    @Test
    fun `in manual mode the algorithm is asked, and its lines are shown while they are new`() = runBlocking<Unit> {
        sut.calculate()
        verify(aps).invoke(any(), any())
        assertThat(sut.predictions(now)).isEqualTo(lines)
        assertThat(sut.predictions(now + 11 * 60_000L)).isNull()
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
