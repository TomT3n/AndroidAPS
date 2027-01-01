package app.aaps.implementation.androidNotification

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.graphics.toColorInt

/**
 * Keeps the notification of the running service out of a group with the other notifications of the app.
 *
 * Android 16 and newer put two or more notifications of one app in a group by themselves. The group then has one icon in
 * the status bar, so the glucose was not there until the user removed the other notification (2027-01-01). The
 * notification of a foreground service with a colour of its own is never put in a group. The colour is the one the phone
 * gives a card, so the card looks as before.
 *
 * Do not use it for a live update (`setRequestPromotedOngoing`): Android does not promote a notification with a colour.
 */
fun NotificationCompat.Builder.standAlone(context: Context): NotificationCompat.Builder = setColorized(true).setColor(cardColor(context))

private fun cardColor(context: Context): Int {
    val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        context.getColor(if (dark) android.R.color.system_surface_container_low_dark else android.R.color.system_surface_bright_light)
    else (if (dark) DARK_CARD else LIGHT_CARD).toColorInt()
}

private const val DARK_CARD = "#1F1C20"
private const val LIGHT_CARD = "#FBF6FC"
