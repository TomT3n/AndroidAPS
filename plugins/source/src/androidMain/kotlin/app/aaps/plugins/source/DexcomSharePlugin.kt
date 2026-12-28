package app.aaps.plugins.source

import android.content.Context
import app.aaps.core.data.model.GV
import app.aaps.core.data.model.SourceSensor
import app.aaps.core.data.plugin.PluginType
import app.aaps.core.data.ue.Sources
import app.aaps.core.interfaces.configuration.Config
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.notifications.NotificationManager
import app.aaps.core.interfaces.plugin.PluginBase
import app.aaps.core.interfaces.plugin.PluginDescription
import app.aaps.core.interfaces.protection.SecureEncrypt
import app.aaps.core.interfaces.resources.ResourceHelper
import app.aaps.core.interfaces.source.BgSource
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.core.keys.interfaces.TextRef
import app.aaps.core.ui.compose.icons.IcPluginByoda
import app.aaps.plugins.source.dexcomshare.DexcomShareClient
import app.aaps.plugins.source.dexcomshare.DexcomShareComposeContent
import app.aaps.plugins.source.dexcomshare.DexcomShareRules
import app.aaps.plugins.source.dexcomshare.HttpShareTransport
import app.aaps.plugins.source.dexcomshare.ShareAccount
import app.aaps.plugins.source.dexcomshare.ShareAlarm
import app.aaps.plugins.source.dexcomshare.ShareReading
import app.aaps.plugins.source.dexcomshare.ShareRegion
import app.aaps.plugins.source.dexcomshare.ShareResult
import app.aaps.plugins.source.keys.DexcomShareStringKey
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.IntKey
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Reads the glucose values from the user's own Dexcom account over the internet (Dexcom Share).
 *
 * The Dexcom app keeps the sensor, its alarms and its followers. Each value has the time of the sensor, and a gap is
 * filled when the network is back. While the server does not answer, the value of the Dexcom notification is used, when
 * AAPS may read notifications ([onDexcomNotification]).
 */
@ContributesIntoMap(AppScope::class, binding = binding<PluginBase>())
@IntKey(435)
@SingleIn(AppScope::class)
@Inject
class DexcomSharePlugin(
    rh: ResourceHelper,
    aapsLogger: AAPSLogger,
    preferences: Preferences,
    config: Config,
    notificationManager: NotificationManager,
    private val context: Context,
    private val persistenceLayer: PersistenceLayer,
    private val dateUtil: DateUtil,
    private val secureEncrypt: SecureEncrypt
) : AbstractBgSourcePlugin(
    pluginDescription = PluginDescription()
        .mainType(PluginType.BGSOURCE)
        .composeContent { plugin -> DexcomShareComposeContent(plugin as DexcomSharePlugin, rh.gs(R.string.dexcom_share)) }
        .icon(IcPluginByoda)
        .pluginName(TextRef.AndroidRes(R.string.dexcom_share))
        .preferencesVisibleInSimpleMode(false)
        .description(TextRef.AndroidRes(R.string.description_source_dexcom_share)),
    ownPreferences = DexcomShareStringKey.entries,
    aapsLogger, rh, preferences, config, notificationManager
), BgSource {

    enum class Status { SIGNED_OUT, SAVED, WORKING, CONNECTED, NO_ANSWER, LOGIN_REFUSED }

    private val _status by lazy { MutableStateFlow(statusAtRest()) }
    val status: StateFlow<Status> get() = _status

    private val client = DexcomShareClient(HttpShareTransport())
    private val mutex = Mutex()
    private var alarm: ShareAlarm? = null

    /** Ends with [onStop], so no reading is stored after the user chose another source. */
    private var scope: CoroutineScope? = null

    /** The newest value of the Dexcom notification, until a reading of the same time is stored. */
    @Volatile private var fromNotification: GV? = null

    /** The CGM button opens the Dexcom app: the sensor and its calibration are there. */
    override val appPackages: List<String> get() = listOf("com.dexcom.g7")

    val user: String get() = preferences.get(DexcomShareStringKey.User)
    val region: ShareRegion get() = ShareRegion.fromName(preferences.get(DexcomShareStringKey.Region))

    override suspend fun onStart() {
        super.onStart()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        alarm = ShareAlarm(context) { readSoon() }.also { it.start() }
        readSoon()
    }

    override suspend fun onStop() {
        scope?.cancel()
        scope = null
        alarm?.stop()
        alarm = null
        client.reset()
        _status.value = statusAtRest()
        super.onStop()
    }

    /** Stores the account and reads at once. Returns false when the phone cannot encrypt the password: nothing is stored then. */
    fun signIn(user: String, password: String, region: ShareRegion): Boolean {
        val encrypted = secureEncrypt.encrypt(password, KEY_ALIAS)
        if (encrypted.isEmpty()) return false
        preferences.put(DexcomShareStringKey.User, user.trim())
        preferences.put(DexcomShareStringKey.Password, encrypted)
        preferences.put(DexcomShareStringKey.Region, region.name)
        // While another source is in use the account is only kept
        _status.value = if (scope == null) Status.SAVED else Status.WORKING
        scope?.launch { read(newAccount = true) }
        return true
    }

    fun signOut() {
        preferences.put(DexcomShareStringKey.Password, "")
        _status.value = Status.SIGNED_OUT
        scope?.launch { mutex.withLock { client.reset() } }
    }

    /** The Dexcom app has a new value: ask the server now, and keep [value] for when it does not answer. */
    fun onDexcomNotification(value: GV) {
        fromNotification = value
        readSoon()
    }

    private fun readSoon() {
        alarm?.keepAwake()
        scope?.launch { read(newAccount = false) }
    }

    private fun statusAtRest() = if (preferences.get(DexcomShareStringKey.Password).isEmpty()) Status.SIGNED_OUT else Status.SAVED

    private fun account(): ShareAccount? {
        val stored = preferences.get(DexcomShareStringKey.Password).ifEmpty { return null }
        val password = secureEncrypt.decrypt(stored).ifEmpty { return null }
        return ShareAccount(user, password, region)
    }

    private suspend fun read(newAccount: Boolean) = mutex.withLock {
        try {
            if (newAccount) client.reset()
            // A refused login stays refused until the user signs in again. More tries can lock the Dexcom account.
            else if (_status.value == Status.LOGIN_REFUSED) return@withLock
            val account = account()
            if (account == null) {
                _status.value = Status.SIGNED_OUT
                return@withLock
            }
            val before = persistenceLayer.getLastGlucoseValue()?.timestamp
            val result = client.read(account, DexcomShareRules.minutesToRead(dateUtil.now(), before))
            when (result) {
                is ShareResult.Readings -> store(result.readings)
                is ShareResult.Failed   -> aapsLogger.warn(LTag.BGSOURCE, "Dexcom Share did not answer: ${result.reason}")
                ShareResult.LoginRefused -> aapsLogger.warn(LTag.BGSOURCE, "Dexcom Share refused the login")
            }
            _status.value = when (result) {
                is ShareResult.Readings  -> Status.CONNECTED
                is ShareResult.Failed    -> Status.NO_ANSWER
                ShareResult.LoginRefused -> Status.LOGIN_REFUSED
            }
            storeNotification(result)
            val newest = persistenceLayer.getLastGlucoseValue()?.timestamp
            DexcomShareRules.nextWait(dateUtil.now(), newest, result)?.let { alarm?.setIn(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The scope has no handler, so an error here would end the app
            aapsLogger.error(LTag.BGSOURCE, "Dexcom Share reading failed", e)
            alarm?.setIn(RETRY_MS)
        } finally {
            alarm?.letSleep()
        }
    }

    private suspend fun store(readings: List<ShareReading>) {
        if (readings.isEmpty()) return
        val near = DexcomShareRules.sameReading
        val stored = persistenceLayer.getBgReadingsDataFromTimeToTime(readings.first().timestamp - near, readings.last().timestamp + near, true).map { it.timestamp }
        val new = DexcomShareRules.notStored(readings, stored, dateUtil.now()).map {
            GV(timestamp = it.timestamp, value = it.mgdl, raw = null, noise = null, trendArrow = it.trendArrow, sourceSensor = SourceSensor.DEXCOM_UNKNOWN)
        }
        if (new.isNotEmpty()) persistenceLayer.insertCgmSourceData(Sources.Dexcom, new, emptyList(), null)
    }

    private suspend fun storeNotification(result: ShareResult) {
        val value = fromNotification ?: return
        val newest = persistenceLayer.getLastGlucoseValue()?.timestamp
        val now = dateUtil.now()
        if (DexcomShareRules.useNotification(now, value.timestamp, newest, result)) {
            aapsLogger.debug(LTag.BGSOURCE, "Dexcom Share has no new reading, the notification is used")
            persistenceLayer.insertCgmSourceData(Sources.NotificationReader, listOf(value), emptyList(), null)
            fromNotification = null
        } else if (newest != null && value.timestamp - newest < DexcomShareRules.sameReading) fromNotification = null
    }

    private companion object {

        const val KEY_ALIAS = "DexcomSharePassword"
        const val RETRY_MS = 60_000L
    }
}
