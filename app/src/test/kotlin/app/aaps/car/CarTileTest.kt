package app.aaps.car

import app.aaps.core.data.model.TrendArrow
import app.aaps.core.interfaces.alerts.Alert
import app.aaps.core.interfaces.alerts.AlertChoice
import app.aaps.core.interfaces.alerts.AlertKind
import app.aaps.core.interfaces.alerts.AlertSeverity
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.alerts.BgAlert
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
        assertThat(CarText.of(old, null)).isEqualTo("18 min siden" to "")
        assertThat(CarText.of(old, "Mangler verdi")).isEqualTo("Mangler verdi" to "18 min siden")
        assertThat(CarText.of(glance(null), null)).isEqualTo("Ingen verdier" to "")
    }

    @Test
    fun `a late value has no arrow and no colour of its own`() {
        val late = glance(3.2, minutes = 8)
        assertThat(late.state).isEqualTo(Glance.State.LATE)
        assertThat(CarText.of(late, null)).isEqualTo("8 min siden" to "")
    }

    @Test
    fun `an alert is named only when the picture does not say it`() {
        assertThat(CarText.of(glance(3.2).copy(alerted = Glance.State.LOW), "Lavt blodsukker")).isEqualTo("1 min siden" to "")
        assertThat(CarText.of(glance(8.3), "Podden er tom")).isEqualTo("Podden er tom" to "1 min siden")
        // The value is late, so the picture is grey and says nothing of a high
        assertThat(CarText.of(glance(8.3, minutes = 8).copy(alerted = Glance.State.HIGH), "Høyt blodsukker")).isEqualTo("Høyt blodsukker" to "8 min siden")
    }

    @Test
    fun `while a high alert waits the picture says high, also inside the target`() {
        assertThat(glance(8.3).copy(alerted = Glance.State.HIGH).state).isEqualTo(Glance.State.HIGH)
        assertThat(glance(4.2).copy(alerted = Glance.State.LOW).state).isEqualTo(Glance.State.LOW)
        assertThat(glance(3.5).copy(alerted = Glance.State.VERY_LOW).state).isEqualTo(Glance.State.VERY_LOW)
    }

    @Test
    fun `an old alert never hides what the sensor says now`() {
        assertThat(glance(3.5).copy(alerted = Glance.State.HIGH).state).isEqualTo(Glance.State.LOW)
        assertThat(glance(12.0).copy(alerted = Glance.State.LOW).state).isEqualTo(Glance.State.HIGH)
        assertThat(glance(2.9).copy(alerted = Glance.State.LOW).state).isEqualTo(Glance.State.VERY_LOW)
        assertThat(glance(8.3, minutes = 18).copy(alerted = Glance.State.HIGH).state).isEqualTo(Glance.State.NONE)
    }

    @Test
    fun `only the alerts for a low and a high change the picture`() {
        fun of(kind: AlertKind) = CarTile.stateOf(Alert(kind, "x", AlertSeverity.WARNING, TextRef.Literal("x"), raisedAt = now))
        assertThat(listOf(BgAlert.URGENT_LOW, BgAlert.LOW, BgAlert.HIGH, BgAlert.PERSISTENT_HIGH).map(::of))
            .containsExactly(Glance.State.VERY_LOW, Glance.State.LOW, Glance.State.HIGH, Glance.State.HIGH).inOrder()
        assertThat(listOf(BgAlert.STALE, BgAlert.FALLING_FAST, BgAlert.PREDICTED_LOW, CoreAlert.CHECK_BG).mapNotNull(::of)).isEmpty()
    }

    @Test
    fun `the worst alert waits first, and then the newest`() {
        active.value = listOf(alert("old", AlertSeverity.WARNING, now - minute), alert("new", AlertSeverity.WARNING), alert("bad", AlertSeverity.CRITICAL, now - 9 * minute))
        assertThat(CarTile.waiting(alerts, now)?.key).isEqualTo("bad")
        active.value = active.value.dropLast(1)
        assertThat(CarTile.waiting(alerts, now)?.key).isEqualTo("new")
    }

    @Test
    fun `a pod that beeps waits in the car too, also when the phone is silent about it`() {
        val pod = Alert(CoreAlert.CHECK_BG, "pod", AlertSeverity.WARNING, TextRef.Literal("pod"), raisedAt = now, answeredByAction = true)
        active.value = listOf(pod)
        whenever(alerts.nightChoice(any(), any())).thenReturn(AlertChoice.SILENT)
        assertThat(CarTile.waiting(alerts, now)?.key).isEqualTo("pod")
        assertThat(pod.canDismiss).isTrue()
        whenever(alerts.nightChoice(any(), any())).thenReturn(AlertChoice.OFF)
        assertThat(CarTile.waiting(alerts, now)).isNull()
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
