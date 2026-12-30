package app.aaps.core.ui

import androidx.annotation.RawRes
import app.aaps.core.interfaces.notifications.AlarmSound

/**
 * The Android resource behind an [AlarmSound].
 *
 * This is the single place that knows sounds are `R.raw` files at all, which is what lets every
 * declaring interface stay free of Android. It lives in `:core:ui` because that is the module owning
 * the audio files; the `when` is exhaustive, so a new [AlarmSound] fails to compile until it is
 * given a file here.
 */
@get:RawRes
val AlarmSound.rawRes: Int
    get() = when (this) {
        AlarmSound.ALARM        -> R.raw.alarm
        AlarmSound.URGENT_ALARM -> R.raw.urgentalarm
        AlarmSound.ERROR        -> R.raw.error
        AlarmSound.BOLUS_ERROR  -> R.raw.boluserror
        AlarmSound.EAT_REMINDER -> R.raw.eatreminder
        AlarmSound.BELL -> R.raw.alarm_bell
        AlarmSound.MARIMBA -> R.raw.alarm_marimba
        AlarmSound.PULSE -> R.raw.alarm_pulse
        AlarmSound.RISE -> R.raw.alarm_rise
        AlarmSound.ECHO -> R.raw.alarm_echo
        AlarmSound.TONE_LOW_SOON -> R.raw.tone_low_soon
        AlarmSound.TONE_URGENT_LOW -> R.raw.tone_urgent_low
        AlarmSound.TONE_LOW -> R.raw.tone_low
        AlarmSound.TONE_HIGH -> R.raw.tone_high
        AlarmSound.TONE_RISING -> R.raw.tone_rising
        AlarmSound.TONE_FALLING -> R.raw.tone_falling
        AlarmSound.TONE_SIGNAL_LOSS -> R.raw.tone_signal_loss
        AlarmSound.TONE_SENSOR -> R.raw.tone_sensor
        AlarmSound.TONE_REMINDER -> R.raw.tone_reminder
    }
