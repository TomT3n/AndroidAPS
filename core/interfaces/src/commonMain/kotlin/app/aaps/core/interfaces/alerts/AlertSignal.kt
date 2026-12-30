package app.aaps.core.interfaces.alerts

import kotlinx.serialization.Serializable

/** How the phone vibrates for an alert. Stored by name: never rename one. */
enum class AlertVibration(
    /** Off, on, off, on... in ms. It starts again from the start while the alert rings. */
    val pattern: LongArray
) {

    /** No vibration with the sound. An alert that is set to vibrate only uses [STEADY] then. */
    NONE(longArrayOf()),

    /** As long on as off. */
    STEADY(longArrayOf(0, 1000, 1000)),

    /** Two short ones. */
    DOUBLE(longArrayOf(0, 200, 150, 200, 1200)),

    /** Three short ones. */
    TRIPLE(longArrayOf(0, 200, 150, 200, 150, 200, 1200)),

    /** One long one, of 3 seconds. */
    LONG(longArrayOf(0, 3000, 1500)),

    /** One for each tone of the sound, in its rhythm: [AlertRhythm]. Also when the alert only vibrates. */
    FOLLOW(longArrayOf())
}

/**
 * How an alert of one kind rings and comes back, when the user or the home page set it ([Alerts.signals]).
 *
 * A kind without one rings as before: an alarm until it is answered, a warning one time.
 */
@Serializable
data class AlertSignal(
    /** How long an alarm rings before it rests, in seconds. [UNTIL_ANSWERED]: it does not rest. A warning plays its sound one time. */
    val ringSeconds: Int = UNTIL_ANSWERED,
    /** An alert with no answer rings again after this time, in minutes. 0: it does not. */
    val repeatMinutes: Int = 0,
    /** An alert that was answered, and still holds, rings again after this time, in minutes. 0: only when it gets worse. */
    val reminderMinutes: Int = 0,
    val vibration: AlertVibration = AlertVibration.STEADY,
    /** An alert that rings only vibrates for this time first, in minutes. Nobody answered then: its sound plays. 0: the sound plays at once. */
    val vibrateFirstMinutes: Int = 0
) {

    companion object {

        const val UNTIL_ANSWERED = 0

        /** As good as "not again" for an alert with no reminder. The alert is forgotten when its cause is over. */
        const val NO_REMINDER_MINUTES = 7 * 24 * 60
    }
}

/**
 * The alerts at night: the kinds in [choices] do that between [fromMinute] and [toMinute] (minutes of the day), and not
 * what they do in the day. A kind that is not in it does the same all day.
 */
@Serializable
data class AlertNight(
    val enabled: Boolean = false,
    val fromMinute: Int = 23 * 60,
    val toMinute: Int = 7 * 60,
    val choices: Map<String, AlertChoice> = emptyMap()
) {

    /** Whether the night is on at [minuteOfDay]. The night can go over midnight. The same start and end: it is never on. */
    fun isOnAt(minuteOfDay: Int): Boolean = enabled && when {
        fromMinute == toMinute -> false
        fromMinute < toMinute  -> minuteOfDay in fromMinute until toMinute
        else                   -> minuteOfDay >= fromMinute || minuteOfDay < toMinute
    }
}
