package app.aaps.plugins.sync.tidepool.comm

import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.receivers.ReceiverStatusStore
import app.aaps.core.interfaces.resources.TextResolver
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.plugins.sync.connectivity.ConnectivityGate
import app.aaps.plugins.sync.connectivity.ConnectivitySettings
import app.aaps.plugins.sync.tidepool.keys.TidepoolBooleanKey
import app.aaps.plugins.sync.tidepool.keys.TidepoolStringKey
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

/** The [ConnectivityGate] for Tidepool, with [TidepoolConnectivitySettings]. */
@SingleIn(AppScope::class)
@Inject
class TidepoolReceiverDelegate(
    aapsLogger: AAPSLogger,
    rh: TextResolver,
    preferences: Preferences,
    receiverStatusStore: ReceiverStatusStore
) : ConnectivityGate(aapsLogger, rh, receiverStatusStore, TidepoolConnectivitySettings(preferences), LTag.TIDEPOOL)

/** The Tidepool connection settings: when it may upload. */
class TidepoolConnectivitySettings(private val preferences: Preferences) : ConnectivitySettings {

    override val useCellular: Boolean get() = preferences.get(TidepoolBooleanKey.UseCellular)
    override val useRoaming: Boolean get() = preferences.get(TidepoolBooleanKey.UseRoaming)
    override val useWifi: Boolean get() = preferences.get(TidepoolBooleanKey.UseWifi)
    override val wifiSsids: String get() = preferences.get(TidepoolStringKey.WifiSsids)
    override val useOnBattery: Boolean get() = preferences.get(TidepoolBooleanKey.UseOnBattery)
    override val useOnCharging: Boolean get() = preferences.get(TidepoolBooleanKey.UseOnCharging)

    override val networkSettingChanges: Flow<Unit> = merge(
        preferences.observe(TidepoolBooleanKey.UseCellular).drop(1).map { },
        preferences.observe(TidepoolBooleanKey.UseRoaming).drop(1).map { },
        preferences.observe(TidepoolBooleanKey.UseWifi).drop(1).map { },
        preferences.observe(TidepoolStringKey.WifiSsids).drop(1).map { }
    )

    override val chargingSettingChanges: Flow<Unit> = merge(
        preferences.observe(TidepoolBooleanKey.UseOnBattery).drop(1).map { },
        preferences.observe(TidepoolBooleanKey.UseOnCharging).drop(1).map { }
    )
}
