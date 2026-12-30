package app.aaps.implementation.utils.fabric

import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.rx.weardata.EventData
import app.aaps.core.interfaces.utils.fabric.FabricPrivacy
import com.google.firebase.Firebase
import com.google.firebase.analytics.analytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

/**
 * This app sends no usage data and no crash reports. What the app reports goes only to its own log on the phone.
 */
@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
@Inject
class FabricPrivacyImpl(
    private val aapsLogger: AAPSLogger
) : FabricPrivacy {

    /** Turns the collection off, and removes reports of an earlier version that were not sent yet. */
    fun start() {
        Firebase.analytics.setAnalyticsCollectionEnabled(false)
        FirebaseCrashlytics.getInstance().apply {
            isCrashlyticsCollectionEnabled = false
            deleteUnsentReports()
        }
    }

    override fun setUserProperty(key: String, value: String) = Unit

    override fun logCustom(name: String, params: Map<String, Long>) = aapsLogger.debug(LTag.CORE, "Event: $name $params")

    override fun logCustom(event: String) = aapsLogger.debug(LTag.CORE, "Event: $event")

    override fun logMessage(message: String) = aapsLogger.info(LTag.CORE, "Message: $message")

    override fun logException(throwable: Throwable) = aapsLogger.error("Exception: ", throwable)

    override fun fabricEnabled(): Boolean = false

    override fun logWearException(wearException: EventData.WearException) = Unit
}
