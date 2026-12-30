package app.aaps.core.interfaces.alerts

import app.aaps.core.interfaces.notifications.AlarmSound
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AlertRhythmTest {

    private val follow = AlertSignal(vibration = AlertVibration.FOLLOW)

    /** How many times it vibrates in one round: every second number is on. */
    private fun LongArray.times() = filterIndexed { i, _ -> i % 2 == 1 }.size

    @Test
    fun oneVibrationForEachTone() {
        val file = { name: String -> AlertRhythm.patternOf(follow, AlarmSound.ALARM, "file:///data/sounds/$name") }
        assertEquals(6, file("urgent_low_soon.mp3").times())
        assertEquals(4, file("urgent_low.wav").times())
        assertEquals(3, file("low_alert.wav").times())
        assertEquals(2, file("high_alert.wav").times())
        assertEquals(1, file("rise_rate.wav").times())
        assertEquals(1, file("signal_loss_alert.wav").times())
        assertEquals(3760L, file("urgent_low_soon.mp3").sum())
        assertEquals(4, AlertRhythm.of(AlarmSound.TONE_URGENT_LOW, null).times())
        assertEquals(1, AlertRhythm.of(AlarmSound.TONE_SIGNAL_LOSS, null).times())
    }

    @Test
    fun aSoundThatIsNotKnownVibratesEvenly() {
        assertContentEquals(AlertVibration.STEADY.pattern, AlertRhythm.of(AlarmSound.BELL, null))
        assertContentEquals(AlertVibration.STEADY.pattern, AlertRhythm.of(AlarmSound.TONE_LOW, "content://media/12"))
    }

    @Test
    fun anotherChoiceStaysAsItIs() =
        assertContentEquals(AlertVibration.LONG.pattern, AlertRhythm.patternOf(AlertSignal(vibration = AlertVibration.LONG), AlarmSound.TONE_LOW, null))

    @Test
    fun theLastTimeOfEachRhythmIsOff() = AlarmSound.entries.forEach { sound ->
        val pattern = AlertRhythm.of(sound, null)
        assertTrue(pattern.all { it >= 0 }, sound.name)
        assertTrue(pattern.sum() > 0, sound.name)
    }
}
