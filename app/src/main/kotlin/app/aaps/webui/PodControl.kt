package app.aaps.webui

import app.aaps.core.data.model.TE

/** What the home page shows of the pod. Times are epoch milliseconds, amounts are units. */
data class PodInfo(
    /** The pod is active: its activation is complete and it has not ended. */
    val active: Boolean,
    val activatedAt: Long?,
    /** Null while the pod reports only "more than 50 U". */
    val reservoir: Double?,
    val lastContact: Long,
    val alarm: String?,
    val suspended: Boolean,
    val step: PodStep,
    /** A dose the pod may have got, but did not confirm. */
    val uncertainDose: UncertainDose?,
    /** False when the phone has no Omnipod 5 certificate, so no pod can be paired. */
    val hasCertificate: Boolean,
    /** The app can still talk to this pod, so it can stop it. */
    val canBeStopped: Boolean,
    val hasActiveAlerts: Boolean
)

data class UncertainDose(val units: Double?, val at: Long)

/** How far a pod change has come. */
enum class PodStep {

    NONE,

    /** Paired, but the prime is not finished. The same command goes on from there. */
    PRIMING,

    /** Primed. The cannula is not in yet. */
    PRIMED,
    COMPLETE
}

data class PodResult(val success: Boolean, val message: String)

/** The beeps of the pod that can be turned off one by one. The last three are also shown on the phone. */
enum class PodBeep { BOLUS, SMB, BASAL, TEMP_BASAL, EXPIRY_REMINDER, EXPIRY, LOW_RESERVOIR }

/**
 * The pod steps the home page can start. Each one is a command of the pump driver, sent through the command queue. The
 * driver keeps the rules: it does not repeat a command the pod already took.
 */
interface PodControl {

    /** The Omnipod 5 driver is the pump in use. */
    fun inUse(): Boolean
    fun info(): PodInfo

    /** Units per hour of the basal profile now. */
    fun basalRate(): Double

    /** The Bluetooth id that this pod sends only when it has a fault. Null with no paired pod. Not for the log. */
    fun faultSignal(): String?
    suspend fun prepare(): PodResult
    suspend fun insertCannula(): PodResult
    suspend fun deactivate(): PodResult
    suspend fun beep(): PodResult
    suspend fun silenceAlerts(): PodResult
    suspend fun resume(): PodResult

    /** Forgets the pod without a word to it. The pod can go on giving insulin. */
    fun discard()

    /** Stores where the pod sits on the record of the pod change that the driver made. */
    suspend fun saveSite(location: TE.Location)
    val reminderHoursBeforeExpiry: Int
    val lowReservoirUnits: Int
    fun setLowReservoirUnits(units: Int)

    /** The reminders and beeps of the pod make no sound until [until] (epoch ms). 0 gives the sound back. The pod gets it at the next contact. */
    fun setSilentUntil(until: Long)
    val silentUntil: Long

    /** Which beeps of the pod are on. */
    fun beeps(): Map<PodBeep, Boolean>
    fun setBeep(beep: PodBeep, on: Boolean)
}
