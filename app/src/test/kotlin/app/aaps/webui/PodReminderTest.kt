package app.aaps.webui

import app.aaps.core.interfaces.alerts.Alert
import app.aaps.core.interfaces.alerts.AlertChoice
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.alerts.CoreAlert
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.shared.tests.TestBase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class PodReminderTest : TestBase() {

    private val alerts: Alerts = mock()
    private val pod: PodControl = mock()
    private val prefs: WebUiPrefs = mock()
    private val dateUtil: DateUtil = mock()
    private val choices = MutableStateFlow<Map<String, AlertChoice>>(emptyMap())
    private val now = 1_000_000_000L
    private lateinit var sut: PodReminder

    @BeforeEach
    fun setUp() {
        whenever(alerts.choices).thenReturn(choices)
        whenever(dateUtil.now()).thenReturn(now)
        whenever(pod.inUse()).thenReturn(true)
        sut = PodReminder(alerts, mock(), prefs, dateUtil, setOf(pod))
    }

    private fun active(on: Boolean) {
        whenever(pod.info()).thenReturn(PodInfo(on, now, null, now, null, false, if (on) PodStep.COMPLETE else PodStep.NONE, null, true, true, false))
        sut.look()
    }

    @Test
    fun `a start without a pod says nothing`() {
        active(false)
        active(false)
        verify(alerts, never()).schedule(any(), any())
    }

    @Test
    fun `a stopped pod is told after 15 minutes, and a new pod takes it back`() {
        active(true)
        active(false)
        active(false)
        val told = argumentCaptor<Alert>()
        verify(alerts).schedule(told.capture(), eq(now + 15 * 60_000L))
        assertThat(told.firstValue.kind).isEqualTo(CoreAlert.NO_ACTIVE_POD)

        active(true)
        verify(alerts, org.mockito.kotlin.atLeastOnce()).unschedule(CoreAlert.NO_ACTIVE_POD.source, CoreAlert.NO_ACTIVE_POD.key)
    }

    @Test
    fun `measuring after a dose is booked only when the user wants it`() {
        whenever(prefs.checkAfterDose).thenReturn(120.0)
        choices.value = mapOf(CoreAlert.CHECK_BG.id to AlertChoice.OFF)
        sut.dosed()
        verify(alerts, never()).schedule(any(), any())

        choices.value = mapOf(CoreAlert.CHECK_BG.id to AlertChoice.RING)
        sut.dosed()
        verify(alerts).schedule(any(), eq(now + 120 * 60_000L))
    }
}
