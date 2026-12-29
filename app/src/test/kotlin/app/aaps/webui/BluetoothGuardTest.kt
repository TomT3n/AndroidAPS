package app.aaps.webui

import app.aaps.core.interfaces.alerts.Alert
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.alerts.CoreAlert
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.shared.tests.TestBase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class BluetoothGuardTest : TestBase() {

    private val sources: WebUiSources = mock()
    private val alerts: Alerts = mock()
    private val dateUtil: DateUtil = mock()
    private val pod: PodControl = mock()
    private val changes = MutableSharedFlow<Unit>()

    private fun TestScope.start() {
        whenever(sources.bluetoothChanges()).thenReturn(changes)
        whenever(sources.bluetoothOn()).thenReturn(true)
        whenever(alerts.active).thenReturn(MutableStateFlow(emptyList()))
        backgroundScope.launch { BluetoothGuard(sources, alerts, dateUtil, setOf(pod)).watch() }
        runCurrent()
    }

    private suspend fun TestScope.bluetoothIs(on: Boolean) {
        whenever(sources.bluetoothOn()).thenReturn(on)
        changes.emit(Unit)
        runCurrent()
    }

    @Test
    fun `it rings after a minute without Bluetooth, and ends when it is on again`() = runTest {
        whenever(pod.inUse()).thenReturn(true)
        start()
        bluetoothIs(false)
        advanceTimeBy(59_000L)
        verify(alerts, never()).raise(any())
        advanceTimeBy(2_000L)
        val told = argumentCaptor<Alert>()
        verify(alerts).raise(told.capture())
        assertThat(told.firstValue.kind).isEqualTo(CoreAlert.BLUETOOTH_OFF)

        bluetoothIs(true)
        verify(alerts, atLeastOnce()).resolve(CoreAlert.BLUETOOTH_OFF.source, CoreAlert.BLUETOOTH_OFF.key)
    }

    @Test
    fun `off and on again does not ring`() = runTest {
        whenever(pod.inUse()).thenReturn(true)
        start()
        bluetoothIs(false)
        advanceTimeBy(20_000L)
        bluetoothIs(true)
        advanceTimeBy(300_000L)
        verify(alerts, never()).raise(any())
    }

    @Test
    fun `nothing rings when nothing needs Bluetooth`() = runTest {
        start()
        bluetoothIs(false)
        advanceTimeBy(300_000L)
        verify(alerts, never()).raise(any())
    }

    @Test
    fun `it rings once for one time without Bluetooth, and can be dismissed`() = runTest {
        whenever(pod.inUse()).thenReturn(true)
        start()
        bluetoothIs(false)
        advanceTimeBy(61_000L)
        bluetoothIs(false)
        advanceTimeBy(300_000L)
        val told = argumentCaptor<Alert>()
        verify(alerts).raise(told.capture())
        assertThat(told.firstValue.canDismiss).isTrue()
        assertThat(told.firstValue.silenceMinutes).isAtLeast(12 * 60)
    }
}
