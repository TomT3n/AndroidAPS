package app.aaps.webui

import app.aaps.core.interfaces.alerts.Alert
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.alerts.CoreAlert
import app.aaps.core.interfaces.pump.BolusProgressData
import app.aaps.core.interfaces.pump.BolusProgressState
import app.aaps.core.interfaces.queue.CommandQueue
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.shared.tests.TestBase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** When the app may stop a pod by itself, and when it may not. */
class PodGuardTest : TestBase() {

    private val pod: PodControl = mock()
    private val prefs: WebUiPrefs = mock()
    private val queue: CommandQueue = mock()
    private val alerts: Alerts = mock()
    private val progress: BolusProgressData = mock()
    private val dateUtil: DateUtil = mock()
    private val dose = MutableStateFlow<BolusProgressState?>(null)
    private val now = 1_800_000_000_000L
    private val minute = 60_000L
    private val hour = 60 * minute
    private lateinit var sut: PodGuard

    @BeforeEach
    fun setUp() = runBlocking {
        whenever(dateUtil.now()).thenReturn(now)
        whenever(progress.state).thenReturn(dose)
        whenever(pod.inUse()).thenReturn(true)
        whenever(pod.deactivate()).thenReturn(PodResult(true, ""))
        sut = PodGuard(mock(), prefs, queue, progress, alerts, mock(), dateUtil, aapsLogger, setOf(pod))
    }

    private fun podIs(reservoir: Double?, alarm: String? = null, age: Long = 10 * hour, contact: Long = now) =
        whenever(pod.info()).thenReturn(PodInfo(alarm == null, now - age, reservoir, contact, alarm, false, PodStep.COMPLETE, null, true, true, false))

    @Test
    fun `without a choice of the user nothing is done`() = runBlocking {
        podIs(0.0, alarm = "EMPTY_RESERVOIR")

        assertThat(sut.check()).isNull()
        verify(pod, never()).deactivate()
        Unit
    }

    @Test
    fun `a pod with a fault is stopped, and the phone tells it`() = runBlocking {
        whenever(prefs.stopTone).thenReturn(true)
        podIs(0.0, alarm = "EMPTY_RESERVOIR")

        assertThat(sut.check()).isNull()
        verify(pod).deactivate()
        val told = argumentCaptor<Alert>()
        verify(alerts).raise(told.capture())
        assertThat(told.firstValue.kind).isEqualTo(CoreAlert.POD_STOPPED_BY_APP)
    }

    @Test
    fun `a pod that works is never stopped by the choice for faults alone`() = runBlocking {
        whenever(prefs.stopTone).thenReturn(true)
        podIs(0.1, age = 80 * hour - minute)

        assertThat(sut.check()).isEqualTo(now + minute)
        verify(pod, never()).deactivate()
        Unit
    }

    @Test
    fun `just before its end a pod is stopped only when the user wants that, and not into a dose`() = runBlocking {
        whenever(prefs.stopBeforeAlarm).thenReturn(true)
        podIs(0.55)
        sut.check()
        verify(pod, never()).deactivate()

        podIs(0.5)
        dose.value = mock()
        sut.check()
        verify(pod, never()).deactivate()

        dose.value = null
        sut.check()
        verify(pod).deactivate()

        podIs(null, age = 80 * hour - 10 * minute)
        sut.check()
        verify(pod, times(2)).deactivate()
        Unit
    }

    @Test
    fun `a pod that does not answer is tried again, less and less often`() = runBlocking {
        whenever(prefs.stopTone).thenReturn(true)
        whenever(pod.deactivate()).thenReturn(PodResult(false, ""))
        podIs(0.0, alarm = "OCCLUSION")

        assertThat(sut.check()).isEqualTo(now + 15_000)
        // Not again before that time
        assertThat(sut.check()).isEqualTo(now + 15_000)
        verify(pod, times(1)).deactivate()
        verify(alerts, never()).raise(any())
        whenever(dateUtil.now()).thenReturn(now + 15_000)
        assertThat(sut.check()).isEqualTo(now + 45_000)
        assertThat(WebUiRules.podRetryMs(20)).isEqualTo(10 * minute)
    }

    @Test
    fun `the pod is asked more often near its end`() {
        val start = now - 10 * hour
        assertThat(listOf(null, 10.0, 5.0, 1.0).map { WebUiRules.podCheckMs(it, start, now) / minute }).containsExactly(10L, 5L, 2L, 1L).inOrder()
        assertThat(WebUiRules.podCheckMs(null, now - 80 * hour + 25 * minute, now)).isEqualTo(5 * minute)
        assertThat(WebUiRules.podCheckMs(null, now - 80 * hour + 5 * minute, now)).isEqualTo(minute)
    }
}
