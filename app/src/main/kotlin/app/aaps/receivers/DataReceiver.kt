package app.aaps.receivers

import android.content.Context
import android.content.Intent
import androidx.annotation.VisibleForTesting
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.receivers.Intents
import app.aaps.core.interfaces.utils.fabric.FabricPrivacy
import app.aaps.core.objects.workflow.MetroBroadcastReceiver
import app.aaps.core.utils.receivers.BundleLogger
import app.aaps.core.utils.receivers.DataInbox
import app.aaps.implementation.maintenance.KeepAliveRunner
import app.aaps.implementation.receivers.KeepAliveWorker
import app.aaps.plugins.source.XdripInbox
import dev.zacsweers.metro.HasMemberInjections
import dev.zacsweers.metro.Inject

// Metro reads this class now that interop is on for `:app`. It is `open`, so it has to say its injected
// fields are meant to be filled - Metro will not infer that for a subclassable type.
@HasMemberInjections
open class DataReceiver : MetroBroadcastReceiver() {

    @Inject lateinit var aapsLogger: AAPSLogger
    @Inject lateinit var dataInbox: DataInbox
    @Inject lateinit var fabricPrivacy: FabricPrivacy
    @Inject lateinit var keepAliveRunner: KeepAliveRunner

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        processIntent(context, intent)
    }

    @VisibleForTesting
    fun processIntent(context: Context, intent: Intent) {
        val bundle = intent.extras ?: return
        aapsLogger.debug(LTag.CORE, "onReceive ${intent.action} ${BundleLogger.log(bundle)}")
        when (intent.action) {
            Intents.ACTION_NEW_BG_ESTIMATE            ->
                dataInbox.putAndEnqueue(XdripInbox, bundle)
        }

        // Verify KeepAlive is running
        // Sometimes the schedule fail
        KeepAliveWorker.scheduleIfNotRunning(context, keepAliveRunner, aapsLogger, fabricPrivacy)
    }
}
