package app.aaps.webui

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import app.aaps.core.data.plugin.PluginType
import app.aaps.core.interfaces.configuration.ConfigBuilder
import app.aaps.core.interfaces.plugin.ActivePlugin
import app.aaps.core.interfaces.plugin.PluginBase
import app.aaps.plugins.dexcomg7.DexcomG7Plugin
import app.aaps.plugins.source.DexcomSharePlugin
import app.aaps.plugins.source.NotificationReaderPlugin
import app.aaps.plugins.source.XdripSourcePlugin
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlin.reflect.KClass

/** The four ways a Dexcom G7 value can reach the app. [key] is the name the page uses. */
enum class WebUiSource(val key: String, val plugin: KClass<out PluginBase>) {

    ACCOUNT("konto", DexcomSharePlugin::class),
    DIRECT("direkte", DexcomG7Plugin::class),
    NOTIFICATION("varsel", NotificationReaderPlugin::class),
    XDRIP("xdrip", XdripSourcePlugin::class)
}

@SingleIn(AppScope::class)
@Inject
class WebUiSources(private val context: Context, private val activePlugin: ActivePlugin, private val configBuilder: ConfigBuilder) {

    fun plugin(source: WebUiSource): PluginBase? = activePlugin.getPluginsList().firstOrNull { source.plugin.isInstance(it) }

    fun current(): WebUiSource? = WebUiSource.entries.firstOrNull { it.plugin.isInstance(activePlugin.activeBgSource) }

    fun choose(source: WebUiSource): Boolean {
        val plugin = plugin(source) ?: return false
        configBuilder.performPluginSwitch(plugin, true, PluginType.BGSOURCE)
        return true
    }

    fun mayReadNotifications(): Boolean = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
}
