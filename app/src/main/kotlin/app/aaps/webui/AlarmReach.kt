package app.aaps.webui

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Why no alarm of the app can be heard. The page uses the names. */
enum class AlarmBlock { NOTIFICATIONS, DO_NOT_DISTURB, VOLUME }

/**
 * Whether the phone lets the alarms be heard. An app cannot lift Do Not Disturb that the user turned on, and cannot give
 * itself notifications, so all it can do is say so while the user still looks at the phone. It changes nothing.
 */
@SingleIn(AppScope::class)
@Inject
class AlarmReach(private val context: Context, private val aapsLogger: AAPSLogger) {

    private val notifications: NotificationManager? get() = context.getSystemService(NotificationManager::class.java)
    private val audio: AudioManager? get() = context.getSystemService(AudioManager::class.java)

    fun blocked(): AlarmBlock? = block(
        notificationsOn = NotificationManagerCompat.from(context).areNotificationsEnabled(),
        filter = notifications?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_UNKNOWN,
        alarmsAllowed = ::alarmsAllowed,
        volume = audio?.getStreamVolume(AudioManager.STREAM_ALARM) ?: 1
    )

    /** The alarm volume is at its lowest step, which is hard to hear from another room or while asleep. */
    fun isQuiet(): Boolean = audio?.let { it.getStreamVolume(AudioManager.STREAM_ALARM) <= maxOf(1, it.getStreamMinVolume(AudioManager.STREAM_ALARM)) } == true

    /** Not known counts as allowed: a warning that is wrong would teach the user to ignore it. */
    private fun alarmsAllowed(): Boolean = try {
        notifications?.consolidatedNotificationPolicy?.let { it.priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS != 0 } != false
    } catch (e: RuntimeException) {
        aapsLogger.warn(LTag.UI, "The rule of Do Not Disturb cannot be read: ${e.message}")
        true
    }

    /** Do Not Disturb was turned on, off or changed. The volume has no such message, so the page finds it at its next look. */
    fun changes(): Flow<Unit> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(Unit)
            }
        }
        val filter = IntentFilter(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        awaitClose { context.unregisterReceiver(receiver) }
    }

    companion object {

        /** Do Not Disturb comes before the volume: it also sets the volume to 0, and then the volume is not what is wrong. */
        internal fun block(notificationsOn: Boolean, filter: Int, alarmsAllowed: () -> Boolean, volume: Int): AlarmBlock? = when {
            !notificationsOn                                                                        -> AlarmBlock.NOTIFICATIONS
            filter == NotificationManager.INTERRUPTION_FILTER_NONE                                  -> AlarmBlock.DO_NOT_DISTURB
            filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY && !alarmsAllowed()          -> AlarmBlock.DO_NOT_DISTURB
            volume <= 0                                                                             -> AlarmBlock.VOLUME
            else                                                                                    -> null
        }
    }
}
