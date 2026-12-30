package app.aaps.car

import app.aaps.core.data.model.TrendArrow
import app.aaps.core.interfaces.alerts.Alert
import app.aaps.core.interfaces.alerts.AlertChoice
import app.aaps.core.interfaces.alerts.AlertSeverity
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.alerts.CoreAlert
import app.aaps.core.keys.interfaces.TextRef
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class CarTileTest {

    private val now = 1_800_000_000_000L
    private val minute = 60_000L
    private val alerts: Alerts = mock()
    private val active = MutableStateFlow(emptyList<Alert>())
    private val choices = MutableStateFlow(emptyMap<String, AlertChoice>())

    @BeforeEach
    fun setUp() {
        whenever(alerts.active).thenReturn(active)
        whenever(alerts.choices).thenReturn(choices)
        whenever(alerts.pauses).thenReturn(MutableStateFlow(emptyMap()))
        whenever(alerts.silencedUntil(any(), any())).thenReturn(0L)
        whenever(alerts.nightChoice(any(), any())).thenReturn(null)
    }

    private fun glance(value: Double?, minutes: Long = 1, arrow: TrendArrow? = TrendArrow.FLAT) =
        Glance(value, value?.let { now - minutes * minute }, arrow, 3.9, 10.0, emptyList(), now)

    private fun alert(key: String, severity: AlertSeverity, at: Long = now) = Alert(CoreAlert.CHECK_BG, key, severity, TextRef.Literal(key), raisedAt = at)

    @Test
    fun `the state follows the lines of the home page`() {
        assertThat(glance(2.9).state).isEqualTo(Glance.State.VERY_LOW)
        assertThat(glance(3.8).state).isEqualTo(Glance.State.LOW)
        assertThat(glance(3.9).state).isEqualTo(Glance.State.TARGET)
        assertThat(glance(10.0).state).isEqualTo(Glance.State.TARGET)
        assertThat(glance(10.1).state).isEqualTo(Glance.State.HIGH)
    }

    @Test
    fun `an old value is never shown as a number`() {
        val old = glance(3.2, minutes = 18)
        assertThat(old.number).isEqualTo("– –")
        assertThat(CarText.of(old, null)).isEqualTo("Ingen ny verdi" to "18 min siden")
        assertThat(CarText.of(old, "Mangler verdi").first).isEqualTo("Mangler verdi")
        assertThat(CarText.of(glance(null), null)).isEqualTo("Ingen ny verdi" to "Ingen verdier")
    }

    @Test
    fun `a late value has no arrow and no colour of its own`() {
        val late = glance(3.2, minutes = 8)
        assertThat(late.state).isEqualTo(Glance.State.LATE)
        assertThat(CarText.of(late, null)).isEqualTo("3,2  Venter på ny verdi" to "8 min siden")
    }

    @Test
    fun `an alert comes before the value and tells how to answer it`() =
        assertThat(CarText.of(glance(3.2), "Lavt blodsukker")).isEqualTo("Lavt blodsukker  3,2 →" to "Trykk ✓ for mottatt")

    @Test
    fun `the worst alert waits first, and then the newest`() {
        active.value = listOf(alert("old", AlertSeverity.WARNING, now - minute), alert("new", AlertSeverity.WARNING), alert("bad", AlertSeverity.CRITICAL, now - 9 * minute))
        assertThat(CarTile.waiting(alerts, now)?.key).isEqualTo("bad")
        active.value = active.value.dropLast(1)
        assertThat(CarTile.waiting(alerts, now)?.key).isEqualTo("new")
    }

    @Test
    fun `what is answered, silent or only information does not take the screen`() {
        active.value = listOf(alert("info", AlertSeverity.INFO))
        assertThat(CarTile.waiting(alerts, now)).isNull()
        active.value = listOf(alert("a", AlertSeverity.CRITICAL))
        whenever(alerts.silencedUntil(any(), any())).thenReturn(now + minute)
        assertThat(CarTile.waiting(alerts, now)).isNull()
        whenever(alerts.silencedUntil(any(), any())).thenReturn(0L)
        assertThat(CarTile.waiting(alerts, now)?.key).isEqualTo("a")
        whenever(alerts.nightChoice(any(), any())).thenReturn(AlertChoice.SILENT)
        assertThat(CarTile.waiting(alerts, now)).isNull()
    }
}
