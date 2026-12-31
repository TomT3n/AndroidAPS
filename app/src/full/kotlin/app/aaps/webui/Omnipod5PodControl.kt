package app.aaps.webui

import app.aaps.core.data.model.TE
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.plugin.ActivePlugin
import app.aaps.core.interfaces.pump.PumpEnactResult
import app.aaps.core.interfaces.queue.CommandQueue
import app.aaps.core.interfaces.queue.CustomCommand
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.pump.omnipod.common.bledriver.pod.definition.ActivationProgress
import app.aaps.pump.omnipod.common.bledriver.pod.definition.PodConstants
import app.aaps.pump.omnipod.common.bledriver.pod.definition.PodStatus
import app.aaps.pump.omnipod.common.bledriver.pod.definition.isFault
import app.aaps.pump.omnipod.common.bledriver.pod.util.BluetoothServiceUuids
import app.aaps.pump.omnipod.common.keys.OmnipodBooleanPreferenceKey
import app.aaps.pump.omnipod.common.keys.OmnipodIntPreferenceKey
import app.aaps.pump.omnipod.common.keys.OmnipodLongNonPreferenceKey
import app.aaps.pump.omnipod.common.queue.command.CommandDeactivatePod
import app.aaps.pump.omnipod.common.queue.command.CommandInitializePod
import app.aaps.pump.omnipod.common.queue.command.CommandInsertCannula
import app.aaps.pump.omnipod.common.queue.command.CommandPlayTestBeep
import app.aaps.pump.omnipod.common.queue.command.CommandResumeDelivery
import app.aaps.pump.omnipod.common.queue.command.CommandSilenceAlerts
import app.aaps.pump.omnipod.omnipod5.O5PumpPlugin
import app.aaps.pump.omnipod.omnipod5.bledriver.comm.pair.O5RegistrationData
import app.aaps.pump.omnipod.omnipod5.bledriver.pod.state.O5PodStateManager
import app.aaps.pump.omnipod.omnipod5.bledriver.pod.state.expiry
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoSet
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding

/** [PodControl] for the Omnipod 5 driver. It only reads the state of the driver and sends the driver's own commands. */
@ContributesIntoSet(AppScope::class, binding = binding<PodControl>())
@SingleIn(AppScope::class)
@Inject
class Omnipod5PodControl(
    private val plugin: O5PumpPlugin,
    private val state: O5PodStateManager,
    private val commandQueue: CommandQueue,
    private val activePlugin: ActivePlugin,
    private val persistenceLayer: PersistenceLayer,
    private val preferences: Preferences,
    private val dateUtil: DateUtil
) : PodControl {

    override fun inUse(): Boolean = activePlugin.activePumpInternal === plugin

    override fun info(): PodInfo {
        val progress = state.activationProgress
        val step = when {
            progress == ActivationProgress.NOT_STARTED                -> PodStep.NONE
            progress == ActivationProgress.COMPLETED                  -> PodStep.COMPLETE
            progress.isAtLeast(ActivationProgress.PRIME_COMPLETED)    -> PodStep.PRIMED
            else                                                      -> PodStep.PRIMING
        }
        // The name and not a text: the home page has its own words for each one
        val alarm = when {
            progress == ActivationProgress.NOT_STARTED -> null
            state.alarmType.isFault()                  -> state.alarmType.toString()
            state.isPodActivationTimeExceeded          -> "ACTIVATION_TIME_EXCEEDED"
            state.podStatus == PodStatus.ALARM         -> "ALARM"
            else                                       -> null
        }
        val pending = state.pendingDoseCommand
        return PodInfo(
            active = step == PodStep.COMPLETE && state.podStatus?.isRunning() == true && alarm == null,
            activatedAt = state.podActivatedAt ?: state.expiry?.let { it - POD_LIFE_MS },
            reservoir = state.reservoirPulsesRemaining?.let { it * PodConstants.POD_PULSE_BOLUS_UNITS },
            lastContact = state.lastStatusResponseReceived ?: 0L,
            alarm = alarm,
            suspended = step == PodStep.COMPLETE && state.deliverySuspended,
            step = step,
            // A command that is on its way right now is not uncertain
            uncertainDose = pending
                ?.takeIf { it.type == O5PodStateManager.PendingDoseType.BOLUS && commandQueue.performing() == null && dateUtil.now() - it.startedAt > UNCERTAIN_AFTER_MS }
                ?.let { UncertainDose(it.requestedUnits, it.startedAt) },
            hasCertificate = O5RegistrationData.pickControllerId != 0L,
            canBeStopped = state.ltk != null && state.controllerId != null && state.podId != null,
            hasActiveAlerts = !state.activeAlerts.isNullOrEmpty()
        )
    }

    override fun basalRate(): Double = plugin.baseBasalRate.cU

    override fun faultSignal(): String? = state.controllerId?.let(BluetoothServiceUuids::o5FaultAdvertisementUuidForPdmId)

    override suspend fun prepare() = run(CommandInitializePod())
    override suspend fun insertCannula() = run(CommandInsertCannula())
    override suspend fun deactivate() = run(CommandDeactivatePod())
    override suspend fun beep() = run(CommandPlayTestBeep())
    override suspend fun silenceAlerts() = run(CommandSilenceAlerts())
    override suspend fun resume() = run(CommandResumeDelivery())
    override fun discard() = plugin.removeDiscardedPod()

    private suspend fun run(command: CustomCommand): PodResult = commandQueue.customCommand(command).let { result: PumpEnactResult -> PodResult(result.success, result.comment) }

    override suspend fun saveSite(location: TE.Location) {
        val now = dateUtil.now()
        persistenceLayer.getTherapyEventDataFromTime(now - SITE_RECORD_WINDOW_MS, TE.Type.CANNULA_CHANGE, ascending = false)
            .firstOrNull()
            ?.let { persistenceLayer.insertOrUpdateTherapyEvent(it.copy(location = location)) }
    }

    override val reminderHoursBeforeExpiry: Int get() = preferences.get(OmnipodIntPreferenceKey.ExpirationReminderHours)
    override val lowReservoirUnits: Int get() = preferences.get(OmnipodIntPreferenceKey.LowReservoirAlertUnits)
    override fun setLowReservoirUnits(units: Int) = preferences.put(OmnipodIntPreferenceKey.LowReservoirAlertUnits, units.coerceIn(OmnipodIntPreferenceKey.LowReservoirAlertUnits.min, OmnipodIntPreferenceKey.LowReservoirAlertUnits.max))

    override fun setSilentUntil(until: Long) = preferences.put(OmnipodLongNonPreferenceKey.PodSilentUntil, until)
    override val silentUntil: Long get() = preferences.get(OmnipodLongNonPreferenceKey.PodSilentUntil)

    override fun beeps(): Map<PodBeep, Boolean> = PodBeep.entries.associateWith { preferences.get(key(it)) }
    override fun setBeep(beep: PodBeep, on: Boolean) = preferences.put(key(beep), on)

    private fun key(beep: PodBeep): OmnipodBooleanPreferenceKey = when (beep) {
        PodBeep.BOLUS           -> OmnipodBooleanPreferenceKey.BolusBeepsEnabled
        PodBeep.SMB             -> OmnipodBooleanPreferenceKey.SmbBeepsEnabled
        PodBeep.BASAL           -> OmnipodBooleanPreferenceKey.BasalBeepsEnabled
        PodBeep.TEMP_BASAL      -> OmnipodBooleanPreferenceKey.TbrBeepsEnabled
        PodBeep.EXPIRY_REMINDER -> OmnipodBooleanPreferenceKey.ExpirationReminder
        PodBeep.EXPIRY          -> OmnipodBooleanPreferenceKey.ExpirationAlarm
        PodBeep.LOW_RESERVOIR   -> OmnipodBooleanPreferenceKey.LowReservoirAlert
    }

    private companion object {

        const val POD_LIFE_MS = 72 * 3_600_000L
        const val SITE_RECORD_WINDOW_MS = 10 * 60_000L
        const val UNCERTAIN_AFTER_MS = 30_000L
    }
}
