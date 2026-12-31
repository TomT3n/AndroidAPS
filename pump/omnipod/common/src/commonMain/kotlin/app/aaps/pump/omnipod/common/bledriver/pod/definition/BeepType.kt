package app.aaps.pump.omnipod.common.bledriver.pod.definition

enum class BeepType(val value: Byte) {

    /** No sound for a stop of delivery, and for a reminder that is off. A pod refuses it for a reminder that is on: see [SILENT_ALERT]. */
    SILENT(0x00.toByte()),
    FOUR_TIMES_BIP_BEEP(0x02.toByte()), // Used in low reservoir alert, user expiration alert, expiration alert, imminent expiration alert, lump of coal alert
    XXX(0x04.toByte()), // Used during suspend
    LONG_SINGLE_BEEP(0x06.toByte()), // Used in stop delivery command

    /**
     * No sound for a reminder that is on. Some newer pods still make a short beep. Never for a stop of delivery: other
     * projects report that the pod then stops with a fault.
     */
    SILENT_ALERT(0x0f.toByte());
}
