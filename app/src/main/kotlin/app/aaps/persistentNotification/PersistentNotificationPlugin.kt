package app.aaps.persistentNotification

import android.app.Notification
import android.app.NotificationManager as AndroidNotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import app.aaps.car.CarTile
import app.aaps.car.Glance
import app.aaps.car.GlucoseWidgets
import app.aaps.core.data.configuration.Constants
import app.aaps.core.data.model.BS
import app.aaps.core.data.model.GV
import app.aaps.core.data.model.GlucoseUnit
import app.aaps.core.data.model.TrendArrow
import app.aaps.core.data.plugin.PluginType
import app.aaps.core.interfaces.R as InterfacesR
import app.aaps.core.interfaces.aps.Loop
import app.aaps.core.interfaces.configuration.Config
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.db.ProcessedTbrEbData
import app.aaps.core.interfaces.insulin.ConcentrationHelper
import app.aaps.core.interfaces.iob.GlucoseStatusProvider
import app.aaps.core.interfaces.iob.IobCobCalculator
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.notifications.NotificationHolder
import app.aaps.core.interfaces.notifications.NotificationManager
import app.aaps.core.interfaces.nsclient.ProcessedDeviceStatusData
import app.aaps.core.interfaces.plugin.ActivePlugin
import app.aaps.core.interfaces.plugin.EnforcedState
import app.aaps.core.interfaces.plugin.PluginBase
import app.aaps.core.interfaces.plugin.PluginDescription
import app.aaps.core.interfaces.profile.ProfileFunction
import app.aaps.core.interfaces.profile.ProfileUtil
import app.aaps.core.interfaces.resources.ResourceHelper
import app.aaps.core.interfaces.rx.bus.RxBus
import app.aaps.core.interfaces.rx.collectResilient
import app.aaps.core.interfaces.rx.events.EventAutosensCalculationFinished
import app.aaps.core.interfaces.rx.events.EventInitializationChanged
import app.aaps.core.interfaces.rx.events.EventRefreshOverview
import app.aaps.core.interfaces.ui.IconsProvider
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.interfaces.utils.DecimalFormatter
import app.aaps.core.interfaces.utils.TrendCalculator
import app.aaps.core.interfaces.utils.fabric.FabricPrivacy
import app.aaps.core.keys.interfaces.TextRef
import app.aaps.core.objects.extensions.apsAdjustedTargetMgdl
import app.aaps.core.objects.extensions.convertedToAbsolute
import app.aaps.core.objects.extensions.round
import app.aaps.core.ui.R as CoreUiR
import app.aaps.core.ui.compose.leftToRightText
import app.aaps.core.ui.extensions.generateCOBString
import app.aaps.core.ui.extensions.toStringShort
import app.aaps.core.utils.DeferredForegroundStart
import app.aaps.plugins.main.R
import app.aaps.webui.BluetoothGuard
import app.aaps.webui.PodGuard
import app.aaps.webui.HomeForecast
import app.aaps.webui.ObjectiveProgress
import app.aaps.webui.PodReminder
import app.aaps.webui.SplitDose
import app.aaps.webui.WebUiPrefs
import app.aaps.webui.WebUiRules
import app.aaps.webui.WebUiText
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.IntKey
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

@Suppress("PrivatePropertyName", "DEPRECATION")
// Registers itself into the every-build plugin bucket at order 0, replacing the @Binds @IntKey(0) in
// PersistentNotificationModule.
@ContributesIntoMap(AppScope::class, binding = binding<PluginBase>())
@IntKey(0)
@SingleIn(AppScope::class)
@Inject
class PersistentNotificationPlugin(
    aapsLogger: AAPSLogger,
    override val rh: ResourceHelper,
    private val profileFunction: ProfileFunction,
    private val profileUtil: ProfileUtil,
    private val fabricPrivacy: FabricPrivacy,
    private val activePlugins: ActivePlugin,
    private val iobCobCalculator: IobCobCalculator,
    private val processedTbrEbData: ProcessedTbrEbData,
    private val rxBus: RxBus,
    private val context: Context,
    private val notificationHolder: NotificationHolder,
    private val dummyServiceHelper: DummyServiceHelper,
    private val iconsProvider: IconsProvider,
    private val glucoseStatusProvider: GlucoseStatusProvider,
    private val config: Config,
    private val decimalFormatter: DecimalFormatter,
    private val ch: ConcentrationHelper,
    private val loop: Loop,
    private val persistenceLayer: PersistenceLayer,
    private val processedDeviceStatusData: ProcessedDeviceStatusData,
    private val dateUtil: DateUtil,
    private val trendCalculator: TrendCalculator,
    private val homePrefs: WebUiPrefs,
    private val podGuard: PodGuard,
    private val splitDose: SplitDose,
    private val bluetoothGuard: BluetoothGuard,
    private val podReminder: PodReminder,
    private val objectiveProgress: ObjectiveProgress,
    private val forecast: HomeForecast,
    private val carTile: CarTile,
    private val widgets: GlucoseWidgets,
    notificationManager: NotificationManager
) : PluginBase(
    PluginDescription()
        .mainType(PluginType.GENERAL)
        .pluginName(TextRef.AndroidRes(R.string.ongoingnotificaction))
        .enforce(EnforcedState.Enabled)
        .showInList { false }
        .description(TextRef.AndroidRes(R.string.description_persistent_notification)),
    aapsLogger, rh, notificationManager
) {

    private val panel = HomePanel(context, homePrefs)
    private val clock = PanelClock(context, onScreen = ::showAtOnce, onTime = ::updateSoon)

    /** What the panel showed last, to show it in the other form as soon as the screen goes on or off. */
    @Volatile private var lastContent: HomePanel.Content? = null

    // For Android Auto
    // Intents are not declared in manifest and not consumed, this is intentionally because actually we can't do anything with
    private val PACKAGE = "info.nightscout"
    private val READ_ACTION = "info.nightscout.androidaps.ACTION_MESSAGE_READ"
    private val REPLY_ACTION = "info.nightscout.androidaps.ACTION_MESSAGE_REPLY"
    private val CONVERSATION_ID = "conversation_id"
    private val EXTRA_VOICE_REPLY = "extra_voice_reply"
    // End Android auto

    private var scope: CoroutineScope? = null
    private val deferredStart = DeferredForegroundStart()
    private var lastAutoNotificationContent: String = ""

    @OptIn(FlowPreview::class)
    override suspend fun onStart() {
        super.onStart()
        notificationHolder.createNotificationChannel()
        // A fault here must never end the app: the pod and the sensor run in the same process
        val newScope = CoroutineScope(Dispatchers.IO + SupervisorJob() + CoroutineExceptionHandler { _, e -> aapsLogger.error(LTag.CORE, "Home panel failed", e) })
        scope = newScope
        // Rare, and the first state matters: updated at once, without the debounce of the frequent events
        rxBus.toFlow(EventInitializationChanged::class)
            .collectResilient(newScope, aapsLogger, LTag.CORE, start = CoroutineStart.UNDISPATCHED) { triggerNotificationUpdate() }
        clock.start()
        podGuard.start()
        newScope.launch { splitDose.tellInterrupted() }
        newScope.launch { bluetoothGuard.watch() }
        newScope.launch { podReminder.watch() }
        newScope.launch { objectiveProgress.watch() }
        newScope.launch { forecast.watch() }
        newScope.launch { carTile.watch() }
        // A new reading is shown as soon as it is stored. Its arrow and its change follow when they are worked out
        persistenceLayer.observeChanges(GV::class).map { }
            .collectResilient(newScope, aapsLogger, LTag.CORE) { triggerNotificationUpdate() }
        frequentUpdates(newScope)
            .collectResilient(newScope, aapsLogger, LTag.CORE) { triggerNotificationUpdate() }
        /// Android Auto - debounced to prevent rapid pop-ups
        // Flow's debounce means the same thing as Rx's: emit once the source has been quiet for the
        // period. UNDISPATCHED is not claimed here - merge subscribes to its sources in child
        // coroutines that are dispatched, so the window survives it. Harmless for this one: the worst
        // case is a notification refresh that a later event triggers anyway.
        merge(
            rxBus.toFlow(EventRefreshOverview::class).map { },
            rxBus.toFlow(EventInitializationChanged::class).map { },
            rxBus.toFlow(EventAutosensCalculationFinished::class).map { }
        )
            .debounce(10_000L)
            .collectResilient(newScope, aapsLogger, LTag.CORE) { triggerNotificationUpdate(includeAuto = true) }
        /// End Android Auto
        // The missing half of this plugin's own onStop, which stops DummyService. Until now the service
        // came back only when the next rxBus event reached triggerNotificationUpdate, so after a stop and
        // start the process sat without its foreground service for however long that took - and
        // DummyService is what keeps AAPS out of Android's background execution limits. Starting it here
        // is idempotent (startService on a running service is a no-op).
        startDummyService()
    }

    /**
     * Starts DummyService, at once when Android allows it from the background, otherwise as soon as
     * AAPS is on screen.
     *
     * At once matters. The process is often started in the background: after an update, or when
     * Android killed it and a CGM broadcast or a job brings it back. Until the foreground service runs,
     * Android may freeze the process, and the calculation and the loop then stop until the user opens
     * AAPS. With the battery optimisation exemption Android allows the start from the background. When
     * the exemption is missing, or Android refuses anyway, the start waits for the screen as before.
     */
    private fun startDummyService() {
        if (dummyServiceHelper.mayStartFromBackground(context))
            dummyServiceHelper.startService(context, onNotAllowed = ::startDummyServiceWhenOnScreen)
        else
            startDummyServiceWhenOnScreen()
    }

    private fun startDummyServiceWhenOnScreen() {
        deferredStart.start { dummyServiceHelper.startService(context) }
    }

    override suspend fun onStop() {
        clock.stop()
        podGuard.stop()
        scope?.cancel()
        scope = null
        deferredStart.cancel()
        dummyServiceHelper.stopService(context)
        super.onStop()
    }

    /**
     * The frequent events, one update for a burst of them. After a BG the calculation finishes, often
     * twice, and the overview is refreshed several times within seconds. Every update reads the running
     * temporary basal from the database and calculates IOB, so it was done several times for one BG.
     *
     * The sources are subscribed here, undispatched, into a channel. `merge` would subscribe a moment
     * later in its own coroutines, and an event sent before that would be lost (see `collectResilient`).
     * The channel keeps the request until the debounce reads it.
     */
    @OptIn(FlowPreview::class)
    internal fun frequentUpdates(scope: CoroutineScope): Flow<Unit> {
        val requests = Channel<Unit>(Channel.CONFLATED)
        rxBus.toFlow(EventRefreshOverview::class)
            .collectResilient(scope, aapsLogger, LTag.CORE, start = CoroutineStart.UNDISPATCHED) { requests.trySend(Unit) }
        rxBus.toFlow(EventAutosensCalculationFinished::class)
            .collectResilient(scope, aapsLogger, LTag.CORE, start = CoroutineStart.UNDISPATCHED) { requests.trySend(Unit) }
        return flow {
            for (request in requests) {
                // Counted from the first event. It was counted from the last one, so a long burst held the update back
                delay(UPDATE_WAIT)
                requests.tryReceive()
                emit(Unit)
            }
        }
    }

    /** After a change of what the panel shows. */
    fun updateSoon() {
        scope?.launch { triggerNotificationUpdate() }
    }

    /**
     * The screen went on or off, or Bluetooth did. The last content is shown at once in its new form, without the database: the
     * lock screen stood without the glucose until all was read again. The update follows.
     */
    private fun showAtOnce() {
        scope?.launch {
            lastContent?.let { content ->
                val builder = panelBuilder()
                panel.show(builder, content.copy(bluetoothOn = bluetoothOn()), clock.isScreenOff(), dateUtil.now())
                post(builder)
            }
            triggerNotificationUpdate()
        }
    }

    private fun bluetoothOn() = context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled != false

    private suspend fun panelContent(now: Long): HomePanel.Content {
        val readings = persistenceLayer.getBgReadingsDataFromTimeToTime(now - HomePanel.SPAN_MS, now, ascending = true).filter { it.isValid && it.value > MIN_BG }
        val status = glucoseStatusProvider.glucoseStatusData
        val temporary = processedTbrEbData.getTempBasalIncludingConvertedExtended(now)
        val profile = profileFunction.getProfile()
        val rate = profile?.let { temporary?.convertedToAbsolute(now, it) ?: it.getBasal() }
        val last = readings.lastOrNull()
        clock.bookNextChange(last?.timestamp, now)
        return HomePanel.Content(
            bluetoothOn = bluetoothOn(),
            value = last?.let { it.value * Constants.MGDL_TO_MMOLL },
            measuredAt = last?.timestamp,
            arrow = trendCalculator.getTrendArrow(iobCobCalculator.ads),
            change = status?.let { it.delta * Constants.MGDL_TO_MMOLL },
            iob = iobCobCalculator.calculateIobFromBolus().iob + iobCobCalculator.calculateIobFromTempBasalsIncludingConvertedExtended().basaliob,
            cob = iobCobCalculator.getCobInfo("home panel").displayCob,
            basal = rate?.let { "Basal ${WebUiText.number(it, 2)} E per time" } ?: "Ingen aktiv dosering",
            readings = readings,
            doses = persistenceLayer.getBolusesFromTime(now - HomePanel.SPAN_MS, ascending = true).filter { it.isValid && it.type == BS.Type.NORMAL && it.timestamp <= now },
            low = homePrefs.shownLow,
            high = homePrefs.shownHigh,
            now = now
        )
    }

    // Called from the collectors, which already run in a coroutine: no runBlocking, which held an IO
    // thread for the whole update.
    private suspend fun triggerNotificationUpdate(includeAuto: Boolean = false) {
        updateNotification(includeAuto)
        startDummyService()
    }

    private suspend fun updateNotification(includeAuto: Boolean = false) {
        if (!config.appInitialized) return
        val pump = activePlugins.activePump
        var line1: String?
        var line2: String? = null
        var line3: String? = null
        var unreadConversationBuilder: NotificationCompat.CarExtender.UnreadConversation.Builder? = null
        // Only the car reads these lines. The panel has its own content, and working them out each time made it slow
        if (!includeAuto) line1 = null
        else if (profileFunction.isProfileValid("Notification")) {
            val lastBG = iobCobCalculator.ads.lastBg()
            val glucoseStatus = glucoseStatusProvider.glucoseStatusData
            val units = profileFunction.getUnits()
            if (lastBG != null) {
                val bgText = profileUtil.fromMgdlToStringInUnits(lastBG.recalculated)
                // Show an arrow only when there really is one. This used to fall back to FLAT,
                // which told the user the glucose was stable whenever the trend was simply not
                // known yet - for example right after a start, with fewer than two readings.
                // NONE and the two triples have no glyph in TrendArrow.symbol, only the
                // placeholders "??" and "X", so they are dropped rather than printed.
                val trendSymbol = trendCalculator.getTrendArrow(iobCobCalculator.ads)
                    ?.takeIf { it != TrendArrow.NONE && it != TrendArrow.TRIPLE_UP && it != TrendArrow.TRIPLE_DOWN }
                    ?.symbol
                line1 = bgText + (trendSymbol?.let { " $it" } ?: "")
                if (glucoseStatus != null) {
                    val delta = leftToRightText(profileUtil.fromMgdlToSignedStringInUnits(glucoseStatus.delta))
                    line1 += " $delta"
                } else {
                    line1 += " " + rh.gs(R.string.old_data)
                }
            } else {
                line1 = rh.gs(CoreUiR.string.missed_bg_readings)
            }
            val activeTemp = processedTbrEbData.getTempBasalIncludingConvertedExtended(System.currentTimeMillis())
            line1 += if (activeTemp != null) {
                " • " + activeTemp.toStringShort(rh) + " "
            } else {
                " • " + rh.gs(CoreUiR.string.pump_base_basal_rate, ch.fromPump(pump.baseBasalRate)) + " "
            }
            val profileName = profileFunction.getProfileName()
            //IOB
            val bolusIob = iobCobCalculator.calculateIobFromBolus().round()
            val basalIob = iobCobCalculator.calculateIobFromTempBasalsIncludingConvertedExtended().round()
            val cobInfo = iobCobCalculator.getCobInfo("PersistentNotificationPlugin")
            val iobText = rh.gs(CoreUiR.string.value_with_unit, rh.gs(CoreUiR.string.treatments_iob_label_string), rh.gs(R.string.notification_iob_short, bolusIob.iob + basalIob.basaliob))
            val cobText = rh.gs(InterfacesR.string.confirmation_line, rh.gs(CoreUiR.string.cob), cobInfo.generateCOBString(decimalFormatter))
            line2 = "$iobText • $cobText"
            line3 = profileName
            /// For Android Auto
            // Only the Auto pass uses this. The phone pass built it every time and threw it away (#5246).
            if (includeAuto) {
                val msgReadIntent = Intent()
                    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    .setAction(READ_ACTION)
                    .putExtra(CONVERSATION_ID, notificationHolder.notificationID)
                    .setPackage(PACKAGE)
                val msgReadPendingIntent = PendingIntent.getBroadcast(
                    context,
                    notificationHolder.notificationID,
                    msgReadIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                val msgReplyIntent = Intent()
                    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    .setAction(REPLY_ACTION)
                    .putExtra(CONVERSATION_ID, notificationHolder.notificationID)
                    .setPackage(PACKAGE)
                val msgReplyPendingIntent = PendingIntent.getBroadcast(
                    context,
                    notificationHolder.notificationID,
                    msgReplyIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                // Build a RemoteInput for receiving voice input from devices
                val remoteInput = RemoteInput.Builder(EXTRA_VOICE_REPLY).build()
                // Build Android Auto message: IOB • COB • Target • Profile
                var aaTarget = ""
                val tempTarget = persistenceLayer.getTemporaryTargetActiveAt(dateUtil.now())
                if (tempTarget != null) {
                    // A target without an end (a scene without a duration) shows no remaining time, like the overview chip.
                    val range = profileUtil.toTargetRangeString(tempTarget.lowTarget, tempTarget.highTarget, GlucoseUnit.MGDL, units)
                    aaTarget = if (tempTarget.hasEnd) rh.gs(InterfacesR.string.value_with_detail, range, dateUtil.untilString(tempTarget.end, rh, withParentheses = false))
                    else range
                } else {
                    profileFunction.getProfile()?.let { profile ->
                        val adjustedTarget = profile.apsAdjustedTargetMgdl(loop, config, processedDeviceStatusData)
                        aaTarget = if (adjustedTarget != null) {
                            profileUtil.toTargetRangeString(adjustedTarget, adjustedTarget, GlucoseUnit.MGDL, units)
                        } else {
                            profileUtil.toTargetRangeString(profile.getTargetLowMgdl(), profile.getTargetHighMgdl(), GlucoseUnit.MGDL, units)
                        }
                    }
                }
                val aaMsg = rh.gs(InterfacesR.string.format_insulin_units, bolusIob.iob + basalIob.basaliob) +
                    " • " + cobInfo.generateCOBString(decimalFormatter) +
                    " • " + aaTarget +
                    " • " + profileName
                unreadConversationBuilder = NotificationCompat.CarExtender.UnreadConversation.Builder(rh.gs(config.appName))
                    .setLatestTimestamp(System.currentTimeMillis())
                    .setReadPendingIntent(msgReadPendingIntent)
                    .setReplyAction(msgReplyPendingIntent, remoteInput)
                unreadConversationBuilder.addMessage(aaMsg)
            }
            /// End Android Auto
        } else {
            line1 = rh.gs(CoreUiR.string.no_profile_set)
        }
        val content = "$line1|$line2|$line3"
        if (includeAuto && content == lastAutoNotificationContent) return
        if (includeAuto) lastAutoNotificationContent = content
        val builder = panelBuilder()
        val panelNow = panelContent(dateUtil.now())
        lastContent = panelNow
        // Read last: the screen may have gone on while the content was worked out
        panel.show(builder, panelNow, clock.isScreenOff(), dateUtil.now())
        /// Android Auto
        if (includeAuto && unreadConversationBuilder != null) {
            builder.extend(
                NotificationCompat.CarExtender()
                    .setLargeIcon(BitmapFactory.decodeResource(context.resources, iconsProvider.getIcon()))
                    .setUnreadConversation(unreadConversationBuilder.build())
            )
        }
        /// End Android Auto
        post(builder)
        // Last, and on their own: a fault in a picture must not touch the panel
        runCatching {
            val glance = Glance(panelNow.value, panelNow.measuredAt, panelNow.arrow, panelNow.low, panelNow.high, panelNow.readings, dateUtil.now())
            carTile.show(glance)
            widgets.show(glance)
        }.onFailure { aapsLogger.error(LTag.UI, "The car or the widget got no picture", it) }
    }

    private fun panelBuilder() = NotificationCompat.Builder(context, notificationHolder.channelID)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setCategory(NotificationCompat.CATEGORY_STATUS)
        .setSmallIcon(iconsProvider.getNotificationIcon())

    private fun post(builder: NotificationCompat.Builder) {
        builder.setContentIntent(notificationHolder.openAppIntent())
        val mNotificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as AndroidNotificationManager
        val notification = builder.build()
        mNotificationManager.notify(notificationHolder.notificationID, notification)
        notificationHolder.notification = notification
    }

    internal companion object {

        /** Short, so the notification shows a new BG at once, but long enough for one BG's burst. */
        val UPDATE_WAIT = 400.milliseconds
        private const val MIN_BG = 38.0
    }
}
