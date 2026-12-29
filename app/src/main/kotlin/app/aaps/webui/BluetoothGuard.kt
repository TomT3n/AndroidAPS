package app.aaps.webui

import app.aaps.core.interfaces.InterfacesStrings
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.alerts.CoreAlert
import app.aaps.core.interfaces.utils.DateUtil
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onStart

/** Tells the user that Bluetooth is off, long before the first reading is missing. */
@SingleIn(AppScope::class)
@Inject
class BluetoothGuard(
    private val sources: WebUiSources,
    private val alerts: Alerts,
    private val dateUtil: DateUtil,
    podControls: Set<PodControl>
) {

    private val pod = podControls.firstOrNull()

    /** Runs until it is cancelled. */
    suspend fun watch() = sources.bluetoothChanges().onStart { emit(Unit) }.collectLatest {
        if (sources.bluetoothOn()) return@collectLatest CoreAlert.BLUETOOTH_OFF.resolve(alerts)
        // Off and on again is a common cure, and no reason to ring
        delay(WAIT_MS)
        if (pod?.inUse() == true || sources.current() == WebUiSource.DIRECT)
            CoreAlert.BLUETOOTH_OFF.raiseCondition(alerts, InterfacesStrings.alert_bluetooth_off_text, dateUtil.now())
    }

    private companion object {

        const val WAIT_MS = 60_000L
    }
}
