package app.aaps.implementation.resources

import app.aaps.core.interfaces.configuration.Config
import app.aaps.core.interfaces.ui.AppIcon
import app.aaps.core.interfaces.ui.AppIconSwitcher
import app.aaps.core.interfaces.ui.IconsProvider
import app.aaps.implementation.R
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
@Inject
class IconsProviderImplementation(private val config: Config, private val iconSwitcher: AppIconSwitcher) : IconsProvider {

    override fun getIcon(): Int =
        when {
            config.AAPSCLIENT3 -> app.aaps.core.ui.R.mipmap.ic_greenowl
            config.AAPSCLIENT2 -> app.aaps.core.ui.R.mipmap.ic_blueowl
            config.AAPSCLIENT1 -> app.aaps.core.ui.R.mipmap.ic_yellowowl
            config.PUMPCONTROL -> app.aaps.core.ui.R.mipmap.ic_pumpcontrol
            // Pictures, not the launcher's own icons: a notification cannot decode those, nor can Compose paint them
            else               -> when (iconSwitcher.current()) {
                AppIcon.NIGHT_CURVE -> R.drawable.ic_app_icon_night
                AppIcon.DROP        -> R.drawable.ic_app_icon_drop
                AppIcon.WAVE        -> R.drawable.ic_app_icon_wave
            }
        }

    override fun getNotificationIcon(): Int =
        when {
            config.AAPSCLIENT  -> R.drawable.ic_notif_nsclient
            config.PUMPCONTROL -> R.drawable.ic_notif_pumpcontrol
            else               -> when (iconSwitcher.current()) {
                AppIcon.NIGHT_CURVE -> app.aaps.core.ui.R.drawable.ic_notif_aaps
                AppIcon.DROP        -> app.aaps.core.ui.R.drawable.ic_notif_drop
                AppIcon.WAVE        -> app.aaps.core.ui.R.drawable.ic_notif_wave
            }
        }
}
