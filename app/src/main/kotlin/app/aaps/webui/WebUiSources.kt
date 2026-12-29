package app.aaps.webui

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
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
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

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

    /** False only when the phone has Bluetooth and it is off: then neither the pod nor the sensor can be reached. */
    fun bluetoothOn(): Boolean = context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled != false

    fun bluetoothChanges(): Flow<Unit> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(Unit)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        awaitClose { context.unregisterReceiver(receiver) }
    }
}
