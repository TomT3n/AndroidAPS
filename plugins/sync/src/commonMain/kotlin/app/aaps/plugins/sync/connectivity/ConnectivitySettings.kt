package app.aaps.plugins.sync.connectivity

import kotlinx.coroutines.flow.Flow

/**
 * The connection rules of one uploader: on which networks and in which charging state it may send.
 * [ConnectivityGate] applies them.
 */
interface ConnectivitySettings {

    val useCellular: Boolean
    val useRoaming: Boolean
    val useWifi: Boolean

    /** Allowed WiFi names, separated by `;`. Empty allows every WiFi. */
    val wifiSsids: String
    val useOnBattery: Boolean
    val useOnCharging: Boolean

    /** Emits when a setting of the network rule changes, but not for the current values. */
    val networkSettingChanges: Flow<Unit>

    /** Emits when a setting of the charging rule changes, but not for the current values. */
    val chargingSettingChanges: Flow<Unit>
}
