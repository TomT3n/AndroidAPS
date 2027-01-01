package app.aaps.webui

import app.aaps.core.interfaces.alerts.Alert
import app.aaps.core.interfaces.alerts.AlertChoice
import app.aaps.core.interfaces.alerts.AlertKind
import app.aaps.core.interfaces.alerts.AlertLifetime
import app.aaps.core.interfaces.alerts.AlertPlatform
import app.aaps.core.interfaces.alerts.AlertSeverity
import app.aaps.core.interfaces.alerts.AlertSignal
import app.aaps.core.interfaces.alerts.AlertSound
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.alerts.BgAlarmRules
import app.aaps.core.interfaces.alerts.BgAlert
import app.aaps.core.interfaces.alerts.CoreAlert
import app.aaps.core.interfaces.configuration.Config
import app.aaps.core.interfaces.notifications.AapsNotification
import app.aaps.core.interfaces.notifications.AlarmSound
import app.aaps.core.interfaces.notifications.SystemNotificationPlatform
import app.aaps.core.interfaces.resources.TextResolver
import app.aaps.core.interfaces.rx.bus.RxBus
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.keys.StringNonKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.core.keys.interfaces.TextRef
import app.aaps.implementation.alerts.AlertsImpl
import app.aaps.implementation.notifications.CommonNotificationManager
import app.aaps.plugins.dexcomg7.DexcomG7AlertKind
import app.aaps.pump.omnipod.common.alerts.OmnipodAlertKind
import app.aaps.shared.tests.TestBase
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyVararg
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/** Every alert of the app with each of the four choices, through the real alert engine: when it rings, how, and when it stops. */
@OptIn(ExperimentalCoroutinesApi::class)
class AlertMatrixTest : TestBase() {

    private val kinds: List<AlertKind> = BgAlert.entries + DexcomG7AlertKind.entries + OmnipodAlertKind.entries + CoreAlert.entries
    private val minute = 60_000L

    /** A phone that writes down what it is told to do. One for each case, so no case can help another. */
    private inner class Phone {

        var now = 1_000_000_000L
        var sounding: AlarmSound? = null
        var vibrates = false
        var signal: AlertSignal? = null

        /** Each start of a sound or a vibration. */
        var rings = 0
        var waiting = emptyList<Alert>()
        private val scope = TestScope(StandardTestDispatcher())
        private val stored = mutableMapOf<StringNonKey, String>()

        private fun rang(sound: AlarmSound?, vibrateOnly: Boolean, by: AlertSignal?) {
            rings++
            sounding = sound
            vibrates = vibrateOnly
            signal = by
        }

        private val tray = object : SystemNotificationPlatform {
            override fun show(notification: AapsNotification, title: String) {}
            override fun cancel(instanceKey: Int) {}
            override fun cancelAll() {}
            private var key: Int? = null
            override fun setAudibleAlarm(instanceKey: Int?, sound: AlarmSound?, breakThroughDnd: Boolean, ringtoneUri: String?, vibrateOnly: Boolean) = set(instanceKey, sound, vibrateOnly, null)
            override fun setAudibleSignal(instanceKey: Int, sound: AlarmSound?, breakThroughDnd: Boolean, ringtoneUri: String?, vibrateOnly: Boolean, signal: AlertSignal) =
                set(instanceKey, sound, vibrateOnly, signal)

            private fun set(instanceKey: Int?, sound: AlarmSound?, vibrateOnly: Boolean, by: AlertSignal?) {
                if (instanceKey == null) sounding = null
                else if (instanceKey != key || sounding == null) rang(sound, vibrateOnly, by)
                key = instanceKey
            }

            override fun onDismissed(callback: (Int) -> Unit) {}
            override fun clearLeftovers(isCurrent: (Int) -> Boolean) {}
        }
        private val platform = object : AlertPlatform {
            override val canVibrate = true
            override fun showAlarmScreen(alert: Alert, vibrate: Boolean) {}
            override fun ringing(alerts: List<Alert>) { waiting = alerts }
            override fun chime(alert: Alert, sound: AlarmSound, ringtoneUri: String?, vibrateOnly: Boolean, breakThroughDnd: Boolean) = rang(sound, vibrateOnly, null)
            override fun chimeSignal(alert: Alert, sound: AlarmSound, ringtoneUri: String?, vibrateOnly: Boolean, breakThroughDnd: Boolean, signal: AlertSignal) = rang(sound, vibrateOnly, signal)
            override fun snoozed(alert: Alert, until: Long) {}
            override fun withdrawn(source: String, key: String) {}
            override fun book(alert: Alert, at: Long, ring: Boolean) = true
            override fun unbook(source: String, key: String) {}
        }
        val alerts: Alerts
        val settings: WebUiAlerts

        init {
            val dateUtil: DateUtil = mock()
            whenever(dateUtil.now()).thenAnswer { now }
            val rh: TextResolver = mock()
            whenever(rh.gs(any<TextRef>())).thenReturn("x")
            whenever(rh.gs(any<TextRef>(), anyVararg())).thenReturn("x")
            val preferences: Preferences = mock()
            whenever(preferences.get(any<StringNonKey>())).thenAnswer { call -> call.getArgument<StringNonKey>(0).let { stored[it] ?: it.defaultValue } }
            doAnswer { stored[it.getArgument(0)] = it.getArgument(1); Unit }.whenever(preferences).put(any<StringNonKey>(), any<String>())
            val config: Config = mock()
            whenever(config.appInitialized).thenReturn(true)
            val bus: RxBus = mock()
            alerts = AlertsImpl(aapsLogger, CommonNotificationManager(aapsLogger, rh, tray, bus, scope), platform, preferences, mock(), mock(), config, mock(), rh, bus, dateUtil, mock(), { mock() }, scope, { emptySet() })
            val rules: BgAlarmRules = mock()
            whenever(rules.rules).thenReturn(MutableStateFlow(BgAlarmRules.DEFAULT))
            settings = WebUiAlerts(alerts, rules, preferences, mock(), rh, emptySet()) { emptySet() }
            settings.reset(emptyList())
        }

        fun passes(ms: Long) {
            now += ms
            scope.testScheduler.advanceTimeBy(ms)
            scope.testScheduler.runCurrent()
        }

        fun raise(kind: AlertKind, severity: AlertSeverity, lifetime: AlertLifetime = AlertLifetime.CONDITION) =
            alerts.raise(Alert(kind = kind, key = "k", severity = severity, title = TextRef.Literal("t"), raisedAt = now, lifetime = lifetime))
    }

    /** As the raisers send them. A glucose alert has the severity of its rule. */
    private fun severity(kind: AlertKind): AlertSeverity = when (kind) {
        is BgAlert -> if (kind in listOf(BgAlert.HIGH, BgAlert.RISING_FAST, BgAlert.FALLING_FAST, BgAlert.PERSISTENT_HIGH)) AlertSeverity.WARNING else AlertSeverity.CRITICAL
        else       -> kind.levels.first()
    }

    private fun eachCase(case: (Phone, AlertKind, String) -> Unit) = kinds.filter { severity(it) != AlertSeverity.INFO }.forEach { case(Phone(), it, it.id) }

    @Test
    fun `sound, vibration, silent and off do what they say for every alert`() {
        var cases = 0
        AlertChoice.entries.forEach { choice ->
            eachCase { phone, kind, name ->
                phone.alerts.setOwnChoice(kind, choice)
                phone.raise(kind, severity(kind))
                val case = "$name on $choice"
                assertWithMessage(case).that(phone.rings).isEqualTo(if (choice.rings) 1 else 0)
                if (choice.rings) assertWithMessage(case).that(phone.vibrates).isEqualTo(choice == AlertChoice.VIBRATE)
                assertWithMessage(case).that(phone.waiting.isNotEmpty()).isEqualTo(choice.rings)
                cases++
            }
        }
        assertThat(cases).isAtLeast(4 * 40)
    }

    @Test
    fun `every alert has the sound, the length and the vibration of its standard`() = eachCase { phone, kind, name ->
        val standard = AlertDefaults.all[kind]
        phone.alerts.setOwnChoice(kind, AlertChoice.RING)
        phone.raise(kind, severity(kind))
        assertWithMessage(name).that(phone.signal).isEqualTo(standard?.signal)
        standard?.sound?.let { assertWithMessage(name).that(phone.sounding).isEqualTo(it) }
        val seconds = standard?.signal?.ringSeconds ?: 0
        if (severity(kind) == AlertSeverity.CRITICAL) {
            phone.passes(maxOf(seconds, 1) * 1000L)
            // Without a standard, as every alert of the pod, it rings until it is answered
            assertWithMessage("$name after $seconds s").that(phone.sounding != null).isEqualTo(seconds == 0)
        }
    }

    @Test
    fun `an alert without an answer comes again as often as its standard says`() = eachCase { phone, kind, name ->
        val repeat = AlertDefaults.all[kind]?.signal?.repeatMinutes ?: 0
        phone.alerts.setOwnChoice(kind, AlertChoice.RING)
        phone.raise(kind, severity(kind))
        repeat(60) { phone.passes(minute) }
        val expected = if (repeat == 0) 1 else 1 + 60 / repeat
        assertWithMessage("$name in an hour").that(phone.rings).isEqualTo(expected)
    }

    @Test
    fun `an answered alert is quiet, and comes back only when its reminder says so`() = eachCase { phone, kind, name ->
        phone.alerts.setOwnChoice(kind, AlertChoice.RING)
        phone.raise(kind, severity(kind))
        phone.alerts.silence(kind.source, "k", null)
        assertWithMessage(name).that(phone.waiting).isEmpty()
        val reminder = AlertDefaults.all[kind]?.signal?.let { it.reminderMinutes } ?: 30
        // An alert with no reminder is watched for as long as the others
        val before = (if (reminder == 0) 30 else reminder) - 1
        repeat(before) { phone.passes(minute) }
        assertWithMessage("$name just before").that(phone.rings).isEqualTo(1)
        repeat(2) { phone.passes(minute) }
        assertWithMessage("$name just after").that(phone.rings).isEqualTo(if (reminder == 0) 1 else 2)
        phone.alerts.resolve(kind.source, "k")
        val rang = phone.rings
        repeat(60) { phone.passes(minute) }
        assertWithMessage("$name when it is over").that(phone.rings).isEqualTo(rang)
        assertWithMessage(name).that(phone.waiting).isEmpty()
    }

    @Test
    fun `every sound can be chosen for every alert`() = eachCase { phone, kind, name ->
        AlarmSound.entries.forEach { sound ->
            phone.alerts.setSound(kind, AlertSound.Bundled(sound))
            phone.alerts.setOwnChoice(kind, AlertChoice.RING)
            phone.raise(kind, severity(kind))
            assertWithMessage("$name with $sound").that(phone.sounding).isEqualTo(sound)
            phone.alerts.resolve(kind.source, "k")
        }
    }

    @Test
    fun `all sounds off beats every alert, and what still holds rings when it is over`() = eachCase { phone, kind, name ->
        phone.alerts.setOwnChoice(kind, AlertChoice.RING)
        phone.alerts.silenceEverything(phone.now + 60 * minute)
        phone.raise(kind, severity(kind))
        // The timers start before the clock goes on
        phone.passes(0)
        phone.passes(59 * minute)
        assertWithMessage(name).that(phone.rings).isEqualTo(0)
        phone.passes(2 * minute)
        assertWithMessage(name).that(phone.rings).isEqualTo(1)
    }

    @Test
    fun `the pod has no standard, so its alerts are not changed`() {
        assertThat(AlertDefaults.all.keys.filterIsInstance<OmnipodAlertKind>()).isEmpty()
        val phone = Phone()
        phone.alerts.setOwnChoice(OmnipodAlertKind.LOW_RESERVOIR, AlertChoice.VIBRATE)
        phone.settings.reset(emptyList())
        assertThat(phone.alerts.choices.value).containsEntry("own.${OmnipodAlertKind.LOW_RESERVOIR.id}", AlertChoice.VIBRATE)
        assertThat(phone.alerts.signals.value.keys.none { it.startsWith("omnipod") }).isTrue()
    }

    @Test
    fun `two alerts at once - each is answered by itself`() {
        val phone = Phone()
        phone.raise(BgAlert.URGENT_LOW, AlertSeverity.CRITICAL)
        phone.raise(OmnipodAlertKind.EMPTY_RESERVOIR, AlertSeverity.CRITICAL)
        assertThat(phone.waiting).hasSize(2)
        phone.alerts.dismiss(BgAlert.SOURCE, "k")
        assertThat(phone.waiting.map { it.kind }).containsExactly(OmnipodAlertKind.EMPTY_RESERVOIR)
        assertThat(phone.sounding).isNotNull()
    }
}
