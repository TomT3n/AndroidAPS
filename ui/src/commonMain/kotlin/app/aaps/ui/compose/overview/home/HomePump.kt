package app.aaps.ui.compose.overview.home

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * What the home screen shows about the pump.
 *
 * @param lastContact time of the last answer from the pump in milliseconds. 0 when there was none since the app started
 * @param ready false without an active pod
 * @param activity what the app does with the pump now, for example "Connecting". Empty when it does nothing
 */
@Immutable
data class HomePump(
    val name: String,
    val icon: ImageVector,
    val lastContact: Long,
    val ready: Boolean,
    val activity: String
)

/** How fresh the last contact with the pump is. */
enum class PumpContact {

    /** The pump answered within the normal time between two readings. */
    FRESH,

    /** At least one planned reading is missing. */
    LATE,

    /** Several planned readings are missing. */
    LOST,

    /** There is no active pump, or it has not answered since the app started. */
    NONE
}

/** The app reads the pump again after 15 minutes. It checks this each 5 minutes, so 20 minutes is still normal. */
private const val FRESH_LIMIT_MS = 21 * 60_000L

/** Two readings in a row are missing. */
private const val LATE_LIMIT_MS = 45 * 60_000L

/**
 * A pod is not connected all the time. The app opens the connection, reads the pod and closes it. So the age of the
 * last answer is the only honest sign of contact, not the state of the Bluetooth link at this moment.
 *
 * A time in the future comes from a changed clock. It says nothing about the pump, so it does not count as contact.
 */
internal fun pumpContact(ready: Boolean, lastContact: Long, now: Long): PumpContact {
    val age = now - lastContact
    return when {
        !ready || lastContact <= 0L -> PumpContact.NONE
        age < -FUTURE_TOLERANCE_MS  -> PumpContact.LOST
        age <= FRESH_LIMIT_MS       -> PumpContact.FRESH
        age <= LATE_LIMIT_MS        -> PumpContact.LATE
        else                        -> PumpContact.LOST
    }
}

/** The screen reads the time each 30 seconds, so an answer can be a little newer than its "now". */
private const val FUTURE_TOLERANCE_MS = 2 * 60_000L
