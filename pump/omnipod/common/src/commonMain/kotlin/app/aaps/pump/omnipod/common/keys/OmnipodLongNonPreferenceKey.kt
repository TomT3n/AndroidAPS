package app.aaps.pump.omnipod.common.keys

import app.aaps.core.keys.interfaces.LongNonPreferenceKey

enum class OmnipodLongNonPreferenceKey(override val key: String, override val defaultValue: Long, override val exportable: Boolean = true) : LongNonPreferenceKey {

    /**
     * The pod makes no sound that it can be told to leave out until this time (epoch ms): its reminders and the beeps after
     * a command. The tone of a pod that has failed, is empty or has ended is not one of these: the pod gives it by itself.
     */
    PodSilentUntil("AAPS.Omnipod.pod_silent_until", 0L, exportable = false)
}
