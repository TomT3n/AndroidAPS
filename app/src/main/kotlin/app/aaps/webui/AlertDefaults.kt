package app.aaps.webui

import app.aaps.core.interfaces.alerts.AlertChoice
import app.aaps.core.interfaces.alerts.AlertKind
import app.aaps.core.interfaces.alerts.AlertSignal
import app.aaps.core.interfaces.alerts.AlertVibration
import app.aaps.core.interfaces.alerts.BgAlert
import app.aaps.core.interfaces.alerts.CoreAlert
import app.aaps.core.interfaces.notifications.AlarmSound
import app.aaps.plugins.dexcomg7.DexcomG7AlertKind

/**
 * How the alerts ring until the user changes them. It is the one list for the page, the reset and the tests.
 *
 * The glucose and the sensor follow the guide of the Dexcom G7: an alert with no answer comes again every 5 minutes, urgent low
 * comes back 30 minutes after the answer, and the reminder of the others is off. No alert of the pod is in it: those ring as
 * the engine makes them, until the user changes one.
 */
object AlertDefaults {

    class Default(val choice: AlertChoice, val sound: AlarmSound?, val signal: AlertSignal?)

    private const val ALARM_SECONDS = 10
    private const val SHORT_SECONDS = 5
    private const val AGAIN = 5

    private fun ring(sound: AlarmSound, seconds: Int, repeat: Int = AGAIN, reminder: Int = 0) =
        Default(AlertChoice.RING, sound, AlertSignal(seconds, repeat, reminder, AlertVibration.FOLLOW))

    val all: Map<AlertKind, Default> = mapOf(
        BgAlert.URGENT_LOW to ring(AlarmSound.TONE_URGENT_LOW, ALARM_SECONDS, reminder = 30),
        BgAlert.PREDICTED_LOW to ring(AlarmSound.TONE_LOW_SOON, ALARM_SECONDS),
        BgAlert.LOW to ring(AlarmSound.TONE_LOW, SHORT_SECONDS),
        BgAlert.HIGH to ring(AlarmSound.TONE_HIGH, SHORT_SECONDS),
        BgAlert.FALLING_FAST to ring(AlarmSound.TONE_FALLING, SHORT_SECONDS),
        BgAlert.RISING_FAST to ring(AlarmSound.TONE_RISING, SHORT_SECONDS),
        BgAlert.STALE to ring(AlarmSound.TONE_SIGNAL_LOSS, SHORT_SECONDS, reminder = 30),

        DexcomG7AlertKind.SENSOR_FAILED to ring(AlarmSound.TONE_SENSOR, SHORT_SECONDS, reminder = 30),
        DexcomG7AlertKind.SENSOR_ENDED to ring(AlarmSound.TONE_SENSOR, SHORT_SECONDS, reminder = 30),
        DexcomG7AlertKind.SENSOR_ISSUE to ring(AlarmSound.TONE_SENSOR, SHORT_SECONDS, reminder = 30),
        DexcomG7AlertKind.LINK_BROKEN to ring(AlarmSound.TONE_SENSOR, SHORT_SECONDS, reminder = 30),
        DexcomG7AlertKind.SWITCH_NOT_COMPLETE to ring(AlarmSound.TONE_SENSOR, SHORT_SECONDS),
        DexcomG7AlertKind.ENDING_SOON to ring(AlarmSound.TONE_REMINDER, SHORT_SECONDS),
        DexcomG7AlertKind.EXPIRED to ring(AlarmSound.TONE_REMINDER, SHORT_SECONDS),
        DexcomG7AlertKind.WARMUP_DONE to ring(AlarmSound.TONE_REMINDER, SHORT_SECONDS, repeat = 0),
        DexcomG7AlertKind.PRE_SOAK_READY to ring(AlarmSound.TONE_REMINDER, SHORT_SECONDS, repeat = 0),
        DexcomG7AlertKind.SWITCHED to ring(AlarmSound.TONE_REMINDER, SHORT_SECONDS, repeat = 0),

        // As the Omnipod controller: once more after 15 minutes, here until the user answers. After the answer once an hour, as there is no basal
        CoreAlert.NO_ACTIVE_POD to ring(AlarmSound.TONE_REMINDER, SHORT_SECONDS, repeat = 15, reminder = 60),
        CoreAlert.CHECK_BG to Default(AlertChoice.OFF, AlarmSound.TONE_REMINDER, AlertSignal(SHORT_SECONDS, 15, 0, AlertVibration.FOLLOW)),
        CoreAlert.LOOP_SUGGESTION to Default(AlertChoice.OFF, AlarmSound.TONE_REMINDER, AlertSignal(SHORT_SECONDS, 0, 0, AlertVibration.FOLLOW)),
        CoreAlert.CARBS_REQUIRED to Default(AlertChoice.OFF, AlarmSound.TONE_FALLING, AlertSignal(SHORT_SECONDS, AGAIN, 0, AlertVibration.FOLLOW)),
        // The user stopped the dose, or sees that it stopped: a message on the screen is enough
        CoreAlert.BOLUS_CANCELLED to Default(AlertChoice.SILENT, null, null)
    )

    /** What the vibration was until version 15. A user who never changed it gets the new one. */
    fun oldVibration(kind: AlertKind): AlertVibration = when (kind) {
        BgAlert.URGENT_LOW                 -> AlertVibration.LONG
        BgAlert.PREDICTED_LOW, BgAlert.LOW -> AlertVibration.TRIPLE
        else                               -> AlertVibration.DOUBLE
    }
}
