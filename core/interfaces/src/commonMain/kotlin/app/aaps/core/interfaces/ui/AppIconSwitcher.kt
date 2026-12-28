package app.aaps.core.interfaces.ui

/** The icons the user can choose for the app on the home screen of the phone. */
enum class AppIcon { NIGHT_CURVE, DROP, WAVE }

/** Changes the icon of the app on the home screen of the phone. */
interface AppIconSwitcher {

    fun current(): AppIcon

    /** The phone can take some seconds to show the new icon, and it can move the icon to another place. */
    fun choose(icon: AppIcon)
}
