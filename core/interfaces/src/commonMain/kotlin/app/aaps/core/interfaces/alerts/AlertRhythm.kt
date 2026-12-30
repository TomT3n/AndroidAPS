package app.aaps.core.interfaces.alerts

import app.aaps.core.interfaces.notifications.AlarmSound

/**
 * The rhythm of the sounds, for [AlertVibration.FOLLOW]: off, on, off, on... in ms, as long as the sound itself. So the
 * vibration of an alarm that starts again and again stays with its sound.
 */
object AlertRhythm {

    /** What the phone vibrates for [signal] while [sound] plays, or [ringtoneUri] in its place. Empty: it does not vibrate. */
    fun patternOf(signal: AlertSignal, sound: AlarmSound, ringtoneUri: String?): LongArray =
        if (signal.vibration == AlertVibration.FOLLOW) of(sound, ringtoneUri) else signal.vibration.pattern

    /** A sound with a rhythm that is not known vibrates as [AlertVibration.STEADY]. */
    fun of(sound: AlarmSound, ringtoneUri: String?): LongArray =
        (if (ringtoneUri != null) ofFile(ringtoneUri.substringAfterLast('/')) else BUNDLED[sound]) ?: AlertVibration.STEADY.pattern

    /** The files that the user takes in from the phone have a known name. The longer name is asked first. */
    private fun ofFile(name: String): LongArray? = FILES.firstOrNull { name.startsWith(it.first) }?.second

    /** [count] tones of [on] ms, one every [every] ms, the first one at [start]. [length]: of the whole sound. */
    private fun tones(count: Int, start: Long, on: Long, every: Long, length: Long): LongArray {
        val pattern = mutableListOf<Long>()
        repeat(count) { i ->
            pattern += if (i == 0) start else every - on
            pattern += on
        }
        return (pattern + (length - start - (count - 1) * every - on)).toLongArray()
    }

    private val FILES: List<Pair<String, LongArray>> = listOf(
        "urgent_low_soon" to tones(6, start = 500, on = 250, every = 500, length = 3760),
        "urgent_low" to tones(4, start = 500, on = 250, every = 500, length = 2760),
        "low_alert" to tones(3, start = 500, on = 300, every = 600, length = 2500),
        "high_alert" to tones(2, start = 500, on = 500, every = 1000, length = 2510),
        "rise_rate" to tones(1, start = 500, on = 800, every = 0, length = 1810),
        // Its tones are so close that they are one for the hand
        "signal_loss" to tones(1, start = 0, on = 1550, every = 0, length = 1760)
    )

    private val BUNDLED: Map<AlarmSound, LongArray> = mapOf(
        AlarmSound.TONE_LOW_SOON to longArrayOf(50, 130, 90, 130, 170, 130, 90, 130, 170, 130, 90, 130, 620),
        AlarmSound.TONE_URGENT_LOW to tones(4, start = 50, on = 240, every = 380, length = 2020),
        AlarmSound.TONE_LOW to longArrayOf(50, 280, 160, 280, 160, 340, 450),
        AlarmSound.TONE_HIGH to longArrayOf(50, 420, 200, 460, 450),
        AlarmSound.TONE_RISING to tones(1, start = 50, on = 950, every = 0, length = 1450),
        AlarmSound.TONE_FALLING to tones(1, start = 50, on = 950, every = 0, length = 1450),
        AlarmSound.TONE_SIGNAL_LOSS to tones(1, start = 50, on = 1500, every = 0, length = 2000),
        AlarmSound.TONE_SENSOR to longArrayOf(50, 200, 100, 200, 100, 400, 450),
        AlarmSound.TONE_REMINDER to longArrayOf(50, 350, 100, 500, 450)
    )
}
