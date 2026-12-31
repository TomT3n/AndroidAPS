package app.aaps.webui

import app.aaps.core.interfaces.alerts.Alert
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.alerts.CoreAlert
import app.aaps.core.interfaces.pump.BolusProgressData
import app.aaps.core.interfaces.pump.BolusProgressState
import app.aaps.core.interfaces.pump.PumpEnactResult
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
    private val listener: PodFaultListener = mock()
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
        sut = PodGuard(mock(), prefs, queue, progress, alerts, mock(), dateUtil, aapsLogger, listener, setOf(pod))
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

    /** What the listener was given to call when the pod sends its signal. */
    private fun signal(): () -> Unit = argumentCaptor<() -> Unit>().also { verify(listener).listen(any(), it.capture()) }.firstValue

    private fun podBeeps(vararg on: PodBeep) {
        whenever(pod.beeps()).thenReturn(on.associateWith { true })
        whenever(pod.lowReservoirUnits).thenReturn(20)
        whenever(pod.reminderHoursBeforeExpiry).thenReturn(4)
        whenever(pod.basalRate()).thenReturn(1.0)
    }

    @Test
    fun `without a choice the pod is read when it is about to beep, and never stopped`() = runBlocking<Unit> {
        podBeeps(PodBeep.LOW_RESERVOIR)
        podIs(20.5)
        assertThat(sut.check()).isEqualTo(now + 31 * minute)
        verify(queue, never()).readStatus(any())

        podIs(20.5, contact = now - 31 * minute)
        whenever(queue.readStatus(any())).thenAnswer { podIs(19.9, contact = now + 1); mock<PumpEnactResult>() }
        // The pod may need a moment more to notice
        assertThat(sut.check()).isEqualTo(now + 70_000)
        verify(queue).readStatus(any())
        verify(pod, never()).deactivate()
    }

    @Test
    fun `a pod that is long under the limit is not read more often`() = runBlocking<Unit> {
        podBeeps(PodBeep.LOW_RESERVOIR)
        podIs(17.0)
        assertThat(sut.check()).isNull()
    }

    @Test
    fun `the pod is read when its time beeps come`() = runBlocking<Unit> {
        podBeeps(PodBeep.EXPIRY_REMINDER, PodBeep.EXPIRY)
        podIs(null, age = 60 * hour)
        assertThat(sut.check()).isEqualTo(now + 8 * hour + minute)
        podIs(null, age = 70 * hour)
        assertThat(sut.check()).isEqualTo(now + 2 * hour + minute)
        podIs(null, age = 73 * hour)
        assertThat(sut.check()).isEqualTo(now + 6 * hour + minute)
        podIs(null, age = 79 * hour + 5 * minute)
        assertThat(sut.check()).isNull()
    }

    @Test
    fun `the fault signal is listened for only with the choice for it, and only for a pod that works`() = runBlocking {
        whenever(pod.faultSignal()).thenReturn("id")
        podIs(50.0)
        sut.listenForFault()
        whenever(prefs.stopBeforeAlarm).thenReturn(true)
        sut.listenForFault()
        whenever(prefs.stopTone).thenReturn(true)
        podIs(0.0, alarm = "OCCLUSION")
        sut.listenForFault()
        verify(listener, never()).listen(any(), any())
        verify(listener, times(3)).stop()

        podIs(50.0)
        sut.listenForFault()
        verify(listener).listen(any(), any())
    }

    @Test
    fun `after the signal the pod is asked at once, and stopped only when it tells of a fault itself`() = runBlocking<Unit> {
        whenever(prefs.stopTone).thenReturn(true)
        whenever(pod.faultSignal()).thenReturn("id")
        podIs(50.0)
        assertThat(sut.check()).isEqualTo(now + 10 * minute)
        verify(queue, never()).readStatus(any())
        sut.listenForFault()
        signal()()

        whenever(queue.readStatus(any())).thenAnswer { podIs(50.0, alarm = "OCCLUSION", contact = now + 1); mock<PumpEnactResult>() }
        sut.check()
        verify(queue).readStatus(any())
        verify(pod).deactivate()
    }

    @Test
    fun `a signal with no fault behind it does not make the app ask again and again`() = runBlocking<Unit> {
        whenever(prefs.stopTone).thenReturn(true)
        whenever(pod.faultSignal()).thenReturn("id")
        podIs(50.0)
        sut.listenForFault()
        signal()()
        whenever(queue.readStatus(any())).thenAnswer { podIs(50.0, contact = now + 1); mock<PumpEnactResult>() }

        assertThat(sut.check()).isEqualTo(now + 10 * minute)
        sut.listenForFault()
        sut.check()
        verify(listener, times(1)).listen(any(), any())
        verify(queue, times(1)).readStatus(any())
        verify(pod, never()).deactivate()

        whenever(dateUtil.now()).thenReturn(now + 10 * minute)
        sut.listenForFault()
        verify(listener, times(2)).listen(any(), any())
    }

    @Test
    fun `a pod that sent its signal but does not answer is asked again soon`() = runBlocking<Unit> {
        whenever(prefs.stopTone).thenReturn(true)
        whenever(pod.faultSignal()).thenReturn("id")
        podIs(50.0)
        sut.listenForFault()
        signal()()

        assertThat(sut.check()).isEqualTo(now + 15_000)
        verify(pod, never()).deactivate()
    }

    @Test
    fun `the pod is asked more often near its end`() {
        val start = now - 10 * hour
        assertThat(listOf(null, 10.0, 5.0, 1.0).map { WebUiRules.podCheckMs(it, start, now) / minute }).containsExactly(10L, 5L, 2L, 1L).inOrder()
        assertThat(WebUiRules.podCheckMs(null, now - 80 * hour + 25 * minute, now)).isEqualTo(5 * minute)
        assertThat(WebUiRules.podCheckMs(null, now - 80 * hour + 5 * minute, now)).isEqualTo(minute)
    }
}
