package app.aaps.plugins.sync.di

import app.aaps.core.interfaces.alerts.SharedSilence
import app.aaps.core.interfaces.alerts.SharedSilenceLink
import app.aaps.core.interfaces.aps.APSResult
import app.aaps.core.interfaces.clientcontrol.ActionProgress
import app.aaps.core.interfaces.clientcontrol.ClientControlActionDispatcher
import app.aaps.core.interfaces.clientcontrol.FailureReason
import app.aaps.core.interfaces.clientcontrol.PendingAction
import app.aaps.core.interfaces.nsclient.ProcessedDeviceStatusData
import app.aaps.core.interfaces.smsCommunicator.Sms
import app.aaps.core.interfaces.smsCommunicator.SmsCommunicator
import app.aaps.core.interfaces.sync.NsClient
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf

/*
 * This app has no Nightscout, no follower phones and no SMS control. The dose, queue and alert code asks for these
 * interfaces all the same. It gets the classes below, which answer as the removed ones did on a phone that runs the loop
 * and has none of them set up. So that code stays as it is.
 */

/** No SMS control: always off, as with the SMS plugin switched off. */
@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
@Inject
class NoSmsCommunicator : SmsCommunicator {

    override var messages: ArrayList<Sms> = ArrayList()
    override fun sendNotificationToAllNumbers(text: String): Boolean = false
    override fun sendSMS(sms: Sms): Boolean = false
    override fun isEnabled(): Boolean = false
}

/** No Nightscout: never connected. The defaults of [NsClient] are those of a phone that runs the loop itself. */
@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
@Inject
class NoNsClient : NsClient {

    override val hasWritePermission: Boolean = false
    override val connected: Boolean = false
    override val status: String = ""
    override fun detectedNsVersion(): String? = null
}

/** No follower phone: the alerts of this phone are silenced on this phone only. */
@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
@Inject
class NoSharedSilenceLink : SharedSilenceLink {

    override fun available(): Boolean = false
    override fun send(silence: SharedSilence) = Unit
}

/** No status of another phone. */
@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
@Inject
class NoDeviceStatusData : ProcessedDeviceStatusData {

    override var pumpData: ProcessedDeviceStatusData.PumpData? = null
    override var device: ProcessedDeviceStatusData.Device? = null
    override val uploaderMap = HashMap<String, ProcessedDeviceStatusData.Uploader>()
    override val activeUploaders: Map<String, ProcessedDeviceStatusData.Uploader> = emptyMap()
    override var openAPSData = ProcessedDeviceStatusData.OpenAPSData()
    override val openApsTimestamp: Long = -1
    override fun getAPSResult(): APSResult? = null
    override val uploaderStatus: String = ""
}

/**
 * Runs every action on this phone. A failure goes to [pendingAction], and the app shows it from there.
 * A request that only makes sense for a second phone is refused: nothing was applied.
 */
@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
@Inject
class LocalActionDispatcher : ClientControlActionDispatcher {

    private val _pending = MutableStateFlow<PendingAction?>(null)
    override val pendingAction: StateFlow<PendingAction?> = _pending.asStateFlow()

    override fun dismissActionProgress() {
        _pending.value = null
    }

    override suspend fun execute(
        command: ClientControlActionDispatcher.Command,
        label: String,
        localExecute: suspend () -> ActionProgress
    ): ActionProgress {
        val result = localExecute()
        if (result !is ActionProgress.Applied) _pending.value = PendingAction(result, label)
        return result
    }

    override suspend fun run(command: ClientControlActionDispatcher.Command, label: String): ActionProgress = refused

    override fun dispatch(command: ClientControlActionDispatcher.Command): Flow<ActionProgress> = flowOf(refused)

    private val refused = ActionProgress.Rejected(FailureReason.NotPaired)
}
