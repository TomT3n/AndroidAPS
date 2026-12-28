package app.aaps.plugins.sync.di

import app.aaps.core.interfaces.smsCommunicator.Sms
import app.aaps.core.interfaces.smsCommunicator.SmsCommunicator
import app.aaps.core.interfaces.sync.DataSyncSelector
import app.aaps.core.interfaces.sync.XDripBroadcast
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

/**
 * This app has no SMS control. The queue and the alerts ask for a [SmsCommunicator] all the same, so they get one that
 * is always off. They behave as with the SMS plugin switched off.
 */
@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
@Inject
class NoSmsCommunicator : SmsCommunicator {

    override var messages: ArrayList<Sms> = ArrayList()
    override fun sendNotificationToAllNumbers(text: String): Boolean = false
    override fun sendSMS(sms: Sms): Boolean = false
    override fun isEnabled(): Boolean = false
}

/** This app sends nothing to xDrip+. Always off, as with the broadcast plugin switched off. */
@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
@Inject
class NoXDripBroadcast : XDripBroadcast {

    override fun isEnabled(): Boolean = false
    override fun sendCalibration(bg: Double): Boolean = false
    override fun sendToXdrip(collection: String, dataPair: DataSyncSelector.DataPair, progress: String) = Unit
    override fun sendToXdrip(collection: String, dataPairs: List<DataSyncSelector.DataPair>, progress: String) = Unit
}
