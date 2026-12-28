package app.aaps.implementations

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.ui.AppIcon
import app.aaps.core.interfaces.ui.AppIconSwitcher
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

/**
 * Android has one icon for each launcher entry of the manifest. The full flavour has one `activity-alias` for each
 * icon, and only the chosen one is on.
 */
@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
@Inject
class AndroidAppIconSwitcher(private val context: Context, private val aapsLogger: AAPSLogger) : AppIconSwitcher {

    private val AppIcon.component: ComponentName
        get() = ComponentName(
            context,
            when (this) {
                AppIcon.NIGHT_CURVE -> "app.aaps.IconNightCurve"
                AppIcon.DROP        -> "app.aaps.IconDrop"
                AppIcon.WAVE        -> "app.aaps.IconWave"
            }
        )

    override fun current(): AppIcon =
        AppIcon.entries.firstOrNull { context.packageManager.getComponentEnabledSetting(it.component) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED } ?: DEFAULT

    override fun choose(icon: AppIcon) {
        if (icon == current()) return
        // The new one goes on first: with none on, the app would be gone from the phone
        setEnabled(icon, true)
        AppIcon.entries.filter { it != icon }.forEach { setEnabled(it, false) }
        aapsLogger.debug(LTag.CORE, "App icon: $icon")
    }

    private fun setEnabled(icon: AppIcon, enabled: Boolean) = context.packageManager.setComponentEnabledSetting(
        icon.component,
        if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        // Without this Android ends the app, and the loop with it
        PackageManager.DONT_KILL_APP
    )

    private companion object {

        /** The one that is on in the manifest. */
        val DEFAULT = AppIcon.NIGHT_CURVE
    }
}
