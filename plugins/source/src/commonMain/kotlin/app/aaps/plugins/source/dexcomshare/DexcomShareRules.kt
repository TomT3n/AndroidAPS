package app.aaps.plugins.source.dexcomshare

import kotlin.math.abs
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** When to ask the server, and which readings to store. No state and no platform code, so it is easy to test. */
object DexcomShareRules {

    private val period = 5.minutes.inWholeMilliseconds

    /** The Dexcom app needs some seconds to send a new reading to the server. */
    private val uploadTime = 20.seconds.inWholeMilliseconds
    private val shortWait = 30.seconds.inWholeMilliseconds
    private val longWait = 2.minutes.inWholeMilliseconds

    /** Two readings closer than this are the same measurement: a sensor gives one every five minutes. */
    val sameReading = 150.seconds.inWholeMilliseconds

    /** The time in ms until the next question, or null when only the user can go on (the login was refused). */
    fun nextWait(now: Long, newestReading: Long?, result: ShareResult): Long? {
        if (result is ShareResult.LoginRefused) return null
        if (newestReading == null) return longWait
        val due = newestReading + period + uploadTime
        return when {
            due > now + period + uploadTime -> period // the reading is in the future: a wrong phone clock
            due > now                       -> due - now
            now - due < 2 * period          -> shortWait
            else                            -> longWait
        }
    }

    /** How many minutes to ask for: back to the newest stored reading, so a gap is filled. */
    fun minutesToRead(now: Long, newestReading: Long?): Int =
        if (newestReading == null) DexcomShareClient.MAX_MINUTES
        else ((now - newestReading) / 60_000 + 2 * DexcomShareClient.READING_MINUTES)
            .coerceIn(2L * DexcomShareClient.READING_MINUTES, DexcomShareClient.MAX_MINUTES.toLong()).toInt()

    /**
     * The readings that are not stored yet. A reading that came by notification has the time of the notification and not
     * the time of the sensor, so the same measurement can be stored with a time some seconds away.
     */
    fun notStored(readings: List<ShareReading>, stored: List<Long>, now: Long): List<ShareReading> =
        readings.filter { reading ->
            reading.timestamp <= now + sameReading && stored.none { abs(it - reading.timestamp) < sameReading }
        }

    /**
     * Whether to store the value of the Dexcom notification of [notificationAt] in place of a reading from the server:
     * the server did not answer, or it still has no reading of that time after one minute.
     */
    fun useNotification(now: Long, notificationAt: Long, newestReading: Long?, result: ShareResult): Boolean {
        if (newestReading != null && notificationAt - newestReading < sameReading) return false
        return result !is ShareResult.Readings || now - notificationAt >= 60.seconds.inWholeMilliseconds
    }
}
