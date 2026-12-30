package app.aaps.webui

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import android.os.SystemClock
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

/**
 * Hears that the pod has a fault, without a connection to it.
 *
 * A pod with a fault sends another id than a pod that works. The Bluetooth chip looks for that one id and wakes the app only
 * when it comes. The scan has the lowest power and a filter of its own, so it does not touch the scans of the sensor and of the
 * pump drivers. It is only a hint: [PodGuard] asks the pod before it does anything.
 */
@SingleIn(AppScope::class)
@Inject
class PodFaultListener(private val context: Context, private val aapsLogger: AAPSLogger) {

    private class Running(val id: String, val since: Long, val scanner: BluetoothLeScanner, val callback: ScanCallback)

    private var running: Running? = null

    /** Listens for [id] until [stop]. Call it often: it starts again when the scan is old, which Android would slow down. */
    @Synchronized
    @SuppressLint("MissingPermission") // Without the permission it throws, and there is only no hint
    fun listen(id: String, onHeard: () -> Unit) {
        val now = SystemClock.elapsedRealtime()
        running?.let { if (it.id == id && now - it.since < RENEW_MS) return }
        stop()
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        try {
            if (!adapter.isEnabled) return
            val scanner = adapter.bluetoothLeScanner ?: return
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) = heard(this, onHeard)

                override fun onBatchScanResults(results: MutableList<ScanResult>) {
                    if (results.isNotEmpty()) heard(this, onHeard)
                }

                override fun onScanFailed(errorCode: Int) {
                    aapsLogger.warn(LTag.PUMPBTCOMM, "Cannot listen for a pod fault: $errorCode")
                }
            }
            scanner.startScan(
                listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid.fromString(id)).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_POWER).build(),
                callback
            )
            running = Running(id, now, scanner, callback)
            // Never the id itself: it holds the number of the controller
            aapsLogger.debug(LTag.PUMPBTCOMM, "Listening for a pod fault")
        } catch (e: Exception) {
            aapsLogger.warn(LTag.PUMPBTCOMM, "Cannot listen for a pod fault: ${e.message}")
        }
    }

    /** One time for each scan. */
    private fun heard(callback: ScanCallback, onHeard: () -> Unit) {
        synchronized(this) {
            if (running?.callback !== callback) return
            stop()
        }
        aapsLogger.warn(LTag.PUMPBTCOMM, "The pod sends its fault signal")
        onHeard()
    }

    @Synchronized
    @SuppressLint("MissingPermission")
    fun stop() {
        val old = running ?: return
        running = null
        try {
            old.scanner.stopScan(old.callback)
        } catch (e: Exception) {
            // Bluetooth was switched off: the system has ended the scan
            aapsLogger.debug(LTag.PUMPBTCOMM, "Scan stop: ${e.message}")
        }
    }

    private companion object {

        /** Android slows a scan down after some time. [PodGuard] comes here every ten minutes or more often. */
        const val RENEW_MS = 9 * 60_000L
    }
}
