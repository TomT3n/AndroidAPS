package app.aaps.webui

import app.aaps.core.interfaces.alerts.AlertChoice
import app.aaps.core.interfaces.alerts.AlertKindCatalogue
import app.aaps.core.interfaces.alerts.AlertNight
import app.aaps.core.interfaces.alerts.AlertSignal
import app.aaps.core.interfaces.alerts.AlertVibration
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.alerts.BgAlarmRules
import app.aaps.core.interfaces.alerts.BgAlert
import app.aaps.core.interfaces.alerts.CoreAlert
import app.aaps.core.interfaces.alerts.ownChoiceKey
import app.aaps.core.keys.UnitDoubleKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.core.keys.interfaces.TextRef
import app.aaps.core.interfaces.resources.TextResolver
import app.aaps.shared.tests.TestBase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.clearInvocations
import org.mockito.Mockito.mockingDetails
import org.mockito.kotlin.argThat
import app.aaps.pump.omnipod.common.alerts.OmnipodAlertKind
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** The user decides over every alert, also over the ones that AAPS protects. */
class WebUiAlertsTest : TestBase() {

    private val alerts: Alerts = mock()
    private val pod: PodControl = mock()
    private val prefs: WebUiPrefs = mock()
    private val choices = MutableStateFlow<Map<String, AlertChoice>>(emptyMap())
    private val pauses = MutableStateFlow<Map<String, Long>>(emptyMap())
    private lateinit var sut: WebUiAlerts

    @BeforeEach
    fun setUp() {
        whenever(alerts.choices).thenReturn(choices)
        whenever(alerts.pauses).thenReturn(pauses)
        whenever(alerts.signals).thenReturn(MutableStateFlow(emptyMap()))
        whenever(alerts.sounds).thenReturn(MutableStateFlow(emptyMap()))
        whenever(alerts.night).thenReturn(MutableStateFlow(AlertNight()))
        whenever(prefs.vibrating).thenReturn(emptySet())
        val rules: BgAlarmRules = mock()
        whenever(rules.rules).thenReturn(MutableStateFlow(BgAlarmRules.DEFAULT))
        val preferences: Preferences = mock()
        whenever(preferences.getRaw(UnitDoubleKey.AlertUrgentLow)).thenReturn(54.0)
        val texts: TextResolver = mock()
        whenever(texts.gs(any<TextRef>())).thenReturn("x")
        val app: AlertKindCatalogue = mock()
        whenever(app.kindsInUse()).thenReturn(CoreAlert.entries)
        sut = WebUiAlerts(alerts, rules, preferences, prefs, texts, setOf(pod)) { setOf(app) }
    }

    @Test
    fun `each kind is there once, with all its choices`() {
        val ids = sut.rows().map { it.kind.id }

        assertThat(ids).containsNoDuplicates()
        assertThat(ids).containsAtLeast(BgAlert.URGENT_LOW.id, CoreAlert.BOLUS_FAILED.id, CoreAlert.NO_ACTIVE_POD.id)
        assertThat(ids).containsNoneOf(BgAlert.PERSISTENT_HIGH.id, CoreAlert.EAT_REMINDER.id, CoreAlert.BOLUS_CANCELLED.id)
    }

    @Test
    fun `a protected kind can be turned off alone, and the page shows it`() {
        assertThat(sut.save(BgAlert.URGENT_LOW.id, AlertChoice.OFF, null)).isTrue()
        verify(alerts).setOwnChoice(BgAlert.URGENT_LOW, AlertChoice.OFF)

        choices.value = mapOf(ownChoiceKey(BgAlert.URGENT_LOW) to AlertChoice.OFF)
        val rows = sut.rows()
        assertThat(rows.first { it.kind == BgAlert.URGENT_LOW }.choice).isEqualTo(AlertChoice.OFF)
        assertThat(rows.first { it.kind == CoreAlert.BOLUS_FAILED }.choice).isEqualTo(AlertChoice.RING)
    }

    @Test
    fun `the phone is silent without an end, and the pod is left alone`() {
        sut.silenceEverything(-1, 1_000L, phone = true, ofPod = false)

        verify(alerts).silenceEverything(Alerts.NO_END)
        verify(pod, never()).setSilentUntil(any())
    }

    @Test
    fun `the vibration follows the sound from version 15 on, but not where the user chose another one`() {
        whenever(prefs.alertStandard).thenReturn(1)
        val urgent = AlertSignal(10, 5, 30, AlertVibration.LONG)
        whenever(alerts.signals).thenReturn(MutableStateFlow(mapOf(BgAlert.URGENT_LOW.id to urgent, BgAlert.LOW.id to AlertSignal(5, 5, 0, AlertVibration.NONE))))
        sut.takeNewDefaults(emptyList())

        // Everything else the user has stays as it is
        verify(alerts).setSignal(BgAlert.URGENT_LOW, urgent.copy(vibration = AlertVibration.FOLLOW))
        verify(alerts, never()).setSignal(eq(BgAlert.LOW), any())
        verify(alerts, never()).setOwnChoice(argThat { source != OmnipodAlertKind.SOURCE }, any())
        verify(alerts, never()).setSound(any(), any())
        verify(prefs).alertStandard = 4
    }

    @Test
    fun `the phone makes no sound for what the pod beeps for, but a choice of the user stays`() {
        whenever(prefs.alertStandard).thenReturn(2)
        choices.value = mapOf(OmnipodAlertKind.EXPIRY_REMINDER.id to AlertChoice.VIBRATE)
        sut.takeNewDefaults(emptyList())

        verify(alerts).setOwnChoice(OmnipodAlertKind.LOW_RESERVOIR, AlertChoice.SILENT)
        verify(alerts).setOwnChoice(OmnipodAlertKind.POD_EXPIRES, AlertChoice.SILENT)
        verify(alerts, never()).setOwnChoice(eq(OmnipodAlertKind.EXPIRY_REMINDER), any())
        verify(alerts, never()).setOwnChoice(eq(OmnipodAlertKind.POD_SHUTS_OFF_SOON), any())
        verify(alerts, never()).setOwnChoice(eq(OmnipodAlertKind.EMPTY_RESERVOIR), any())
    }

    @Test
    fun `a missing pod comes back every hour from version 28 on, but not where the user changed how it rings`() {
        val standard = checkNotNull(AlertDefaults.all[CoreAlert.NO_ACTIVE_POD]?.signal)
        assertThat(standard.reminderMinutes).isEqualTo(60)
        fun taken(before: AlertSignal, from: Int): Boolean {
            clearInvocations(alerts)
            whenever(prefs.alertStandard).thenReturn(from)
            whenever(alerts.signals).thenReturn(MutableStateFlow(mapOf(CoreAlert.NO_ACTIVE_POD.id to before)))
            sut.takeNewDefaults(emptyList())
            return mockingDetails(alerts).invocations.any { it.method.name == "setSignal" && it.arguments[1] == standard }
        }
        assertThat(taken(standard.copy(reminderMinutes = 0), 3)).isTrue()
        assertThat(taken(standard.copy(reminderMinutes = 0, repeatMinutes = 5), 3)).isFalse()
        // Turned off after version 28: it stays off
        assertThat(taken(standard.copy(reminderMinutes = 0), 4)).isFalse()
    }
}
