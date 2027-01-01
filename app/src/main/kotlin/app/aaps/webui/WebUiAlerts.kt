package app.aaps.webui

import app.aaps.core.data.configuration.Constants
import app.aaps.core.interfaces.alerts.ALL_KINDS
import app.aaps.core.interfaces.alerts.AlertChoice
import app.aaps.core.interfaces.alerts.AlertKind
import app.aaps.core.interfaces.alerts.AlertKindCatalogue
import app.aaps.core.interfaces.alerts.AlertNight
import app.aaps.core.interfaces.alerts.AlertOrigin
import app.aaps.core.interfaces.alerts.AlertSection
import app.aaps.core.interfaces.alerts.AlertSeverity
import app.aaps.core.interfaces.alerts.AlertSignal
import app.aaps.core.interfaces.alerts.AlertSound
import app.aaps.core.interfaces.alerts.AlertVibration
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.alerts.BgAlarmRule
import app.aaps.core.interfaces.alerts.BgAlarmRules
import app.aaps.core.interfaces.alerts.BgAlert
import app.aaps.core.interfaces.alerts.BgDirection
import app.aaps.core.interfaces.alerts.BgRuleType
import app.aaps.core.interfaces.alerts.CoreAlert
import app.aaps.core.interfaces.alerts.chosenFor
import app.aaps.core.interfaces.resources.TextResolver
import app.aaps.core.keys.IntKey
import app.aaps.core.keys.UnitDoubleKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.pump.omnipod.common.alerts.OmnipodAlertKind
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.put

/**
 * The alerts as the home page shows them: one row for each kind. The user decides over every kind here, also over the
 * ones that AAPS protects.
 */
@SingleIn(AppScope::class)
@Inject
class WebUiAlerts(
    private val alerts: Alerts,
    private val rules: BgAlarmRules,
    private val preferences: Preferences,
    private val homePrefs: WebUiPrefs,
    private val rh: TextResolver,
    podControls: Set<PodControl>,
    private val catalogues: () -> Set<AlertKindCatalogue>
) {

    private val pod = podControls.firstOrNull()

    /**
     * [value] is the limit in mmol/L or units, or null for a kind without one. [delay]: a high has to last this long, in
     * minutes. [alarm]: it rings with the alarm window, so the user can say how long.
     */
    class Row(
        val kind: AlertKind, val name: String, val part: String, val choice: AlertChoice, val value: Double?, val delay: Int?, val alarm: Boolean,
        val signal: AlertSignal, val sound: AlertSound?, val night: AlertChoice?
    ) {

        fun write(json: JsonObjectBuilder) = with(json) {
            put("id", kind.id)
            put("n", name)
            put("s", part)
            put("c", choice.name)
            put("p", kind.isProtected)
            put("v", value)
            put("d", delay)
            put("a", alarm)
            put("rs", signal.ringSeconds)
            put("rg", signal.repeatMinutes)
            put("rp", signal.reminderMinutes)
            put("rv", signal.vibration.name)
            put("rf", signal.vibrateFirstMinutes)
            put("nt", night?.name)
            when (sound) {
                is AlertSound.Bundled  -> { put("l", sound.sound.name); put("ln", null as String?) }
                is AlertSound.Ringtone -> { put("l", sound.uri); put("ln", sound.title) }
                null                   -> put("l", null as String?)
            }
        }
    }

    private fun kinds(): List<AlertKind> =
        (BG_ORDER + catalogues().flatMap { it.kindsInUse() }.sortedBy { it.origin == AlertOrigin.APP }).distinctBy { it.id }
            .filter { it.origin != AlertOrigin.NIGHTSCOUT && it !in NOT_SHOWN && (it !is BgAlert || it in BG_ORDER) }

    private fun part(kind: AlertKind): String = when {
        kind is BgAlert                                     -> "bg"
        kind in LOOP_KINDS                                  -> "loop"
        kind.section == AlertSection.PUMP                   -> "pod"
        kind.section == AlertSection.CGM                    -> "cgm"
        else                                                -> "app"
    }

    fun rows(): List<Row> = kinds().map { kind ->
        val chosen = chosenFor(kind, alerts.choices.value)
        // A kind with a rule that is missing or off does not ring, whatever its choice is
        val silentRule = kind is BgAlert && RULES[kind]?.let { rule(it)?.enabled != true } == true
        Row(
            kind = kind,
            name = rh.gs(kind.title),
            part = part(kind),
            choice = if (silentRule) AlertChoice.OFF else chosen,
            value = value(kind),
            delay = if (kind == BgAlert.HIGH) rule(RULES.getValue(BgAlert.HIGH))?.durationMinutes ?: 0 else null,
            alarm = isAlarm(kind),
            signal = alerts.signals.value[kind.id] ?: asBefore(kind),
            sound = alerts.sounds.value.let { sounds -> sounds[kind.id] ?: kind.group?.let { sounds[it.id] } },
            night = alerts.night.value.choices[kind.id]
        )
    }

    private fun isAlarm(kind: AlertKind): Boolean =
        ((kind as? BgAlert)?.let { bg -> RULES[bg]?.let { (rule(it) ?: it).severity } } ?: kind.levels.firstOrNull()) == AlertSeverity.CRITICAL

    /** What a kind without a rule of its own does: an alarm rings until it is answered, a warning one time, and both come back. */
    private fun asBefore(kind: AlertKind) =
        AlertSignal(AlertSignal.UNTIL_ANSWERED, repeatMinutes = 0, reminderMinutes = (kind as? BgAlert)?.silenceMinutes ?: Alerts.SILENCE_MINUTES)

    private fun value(kind: AlertKind): Double? = when {
        kind == BgAlert.URGENT_LOW      -> mmol(preferences.getRaw(UnitDoubleKey.AlertUrgentLow))
        kind == BgAlert.STALE           -> preferences.get(IntKey.AlertsStaleDataThreshold).toDouble()
        kind == CoreAlert.PUMP_UNREACHABLE -> preferences.get(IntKey.AlertsPumpUnreachableThreshold).toDouble()
        kind == CoreAlert.CHECK_BG      -> homePrefs.checkAfterDose
        kind is BgAlert                 -> RULES[kind]?.let { template -> mmol(if (template.type == BgRuleType.RATE) (rule(template) ?: template).thresholdMgdl * RATE_MINUTES else (rule(template) ?: template).thresholdMgdl) }
        kind.id.endsWith(LOW_RESERVOIR) -> pod?.lowReservoirUnits?.toDouble()
        else                            -> null
    }

    private fun rule(template: BgAlarmRule): BgAlarmRule? = rules.rules.value.firstOrNull { it.type == template.type && it.direction == template.direction }

    /**
     * Stores the choice, the limit, the wait of a high and how it rings, for one kind. A [signal] that is what the kind does
     * anyway makes no rule of its own. Returns false for a kind that is not there.
     */
    fun save(id: String, choice: AlertChoice?, value: Double?, delay: Int? = null, signal: AlertSignal? = null): Boolean {
        val kind = kinds().firstOrNull { it.id == id } ?: return false
        if (value != null) when {
            kind == BgAlert.URGENT_LOW      -> preferences.put(UnitDoubleKey.AlertUrgentLow, (value * Constants.MMOLL_TO_MGDL).coerceIn(UnitDoubleKey.AlertUrgentLow.minMgdl.toDouble(), UnitDoubleKey.AlertUrgentLow.maxMgdl.toDouble()))
            kind == BgAlert.STALE           -> useOwnThreshold(value.roundToInt())
            kind == CoreAlert.PUMP_UNREACHABLE -> preferences.put(IntKey.AlertsPumpUnreachableThreshold, value.roundToInt().coerceIn(IntKey.AlertsPumpUnreachableThreshold.min, IntKey.AlertsPumpUnreachableThreshold.max))
            kind == CoreAlert.CHECK_BG      -> homePrefs.checkAfterDose = value.coerceIn(CHECK_MINUTES)
            kind.id.endsWith(LOW_RESERVOIR) -> pod?.setLowReservoirUnits(value.toInt())
        }
        if (kind is BgAlert) RULES[kind]?.let { template -> saveRule(template, value, delay, on = choice != AlertChoice.OFF) }
        if (signal != null && signal != (alerts.signals.value[kind.id] ?: asBefore(kind))) alerts.setSignal(kind, signal.takeIf { it != asBefore(kind) })
        if (choice != null) JOINED[kind]?.forEach { alerts.setOwnChoice(it, choice) }
        if (choice != null && choice != chosenFor(kind, alerts.choices.value)) {
            alerts.setOwnChoice(kind, choice)
            homePrefs.vibrating -= kind.id
        }
        return true
    }

    /** The same for kinds that belong together: the choice, and what is given of how they ring. */
    fun saveAll(ids: List<String>, choice: AlertChoice, signal: AlertSignal?) = kinds().filter { it.id in ids }.forEach { save(it.id, choice, value = null, signal = signal) }

    fun kind(id: String): AlertKind? = kinds().firstOrNull { it.id == id }

    /** Uses [sound] for the kinds with [ids]. Null: the sound that each has without a choice. */
    fun setSound(ids: List<String>, sound: AlertSound?) = kinds().filter { it.id in ids }.forEach { alerts.setSound(it, sound) }

    /** Lets [id] ring as it will, for some seconds. False while a real alarm rings. */
    fun tryOut(id: String): Boolean {
        val kind = kind(id) ?: return false
        return alerts.test(kind, if (isAlarm(kind)) AlertSeverity.CRITICAL else AlertSeverity.WARNING, vibrate = chosenFor(kind, alerts.choices.value) == AlertChoice.VIBRATE)
    }

    /** [choice] for the kind [id] at night, or null: as in the day. */
    fun setNightChoice(id: String, choice: AlertChoice?) {
        val kind = kind(id) ?: return
        val night = alerts.night.value
        val ids = (JOINED[kind].orEmpty() + kind).map { it.id }
        alerts.setNight(night.copy(choices = if (choice == null) night.choices - ids.toSet() else night.choices + ids.associateWith { choice }))
    }

    fun setNight(on: Boolean, from: Int, to: Int) = alerts.setNight(alerts.night.value.copy(enabled = on, fromMinute = from.coerceIn(0, 1439), toMinute = to.coerceIn(0, 1439)))

    /** A file that the app knows by its name is the sound of its alert at once. */
    fun use(known: OwnSounds.Known) = known.kind?.let { alerts.setSound(it, known.sound) }

    /** The kinds that play the file [uri] play their standard sound again. */
    fun forget(uri: String) = kinds().filter { (alerts.sounds.value[it.id] as? AlertSound.Ringtone)?.uri == uri }.forEach { kind ->
        alerts.setSound(kind, AlertDefaults.all[kind]?.sound?.let { AlertSound.Bundled(it) })
    }

    /** Every alert that is in [AlertDefaults] does what stands there again. The alerts of the pod stay as the user has them. */
    fun reset(own: List<OwnSounds.Known>) {
        rules.save(BgAlarmRules.DEFAULT)
        preferences.put(UnitDoubleKey.AlertUrgentLow, URGENT_LOW_MGDL)
        useOwnThreshold(IntKey.AlertsStaleDataThreshold.defaultValue)
        alerts.setNight(AlertNight())
        AlertDefaults.all.forEach { (kind, default) ->
            alerts.setOwnChoice(kind, default.choice)
            alerts.setSignal(kind, default.signal)
            alerts.setSound(kind, own.lastOrNull { it.kind == kind }?.sound ?: default.sound?.let { AlertSound.Bundled(it) })
        }
        homePrefs.vibrating = emptySet()
    }

    private fun useOwnThreshold(minutes: Int) = preferences.put(IntKey.AlertsStaleDataThreshold, minutes.coerceIn(IntKey.AlertsStaleDataThreshold.min, MAX_STALE_MINUTES))

    private fun saveRule(template: BgAlarmRule, value: Double?, delay: Int?, on: Boolean) {
        val before = rule(template)
        val mgdl = value?.let { it * Constants.MMOLL_TO_MGDL / if (template.type == BgRuleType.RATE) RATE_MINUTES else 1.0 }
        // A value that was only shown, rounded to one decimal, does not change the stored one
        val threshold = mgdl?.takeIf { it > 0.0 && (before == null || mmol(it) != mmol(before.thresholdMgdl)) } ?: (before ?: template).thresholdMgdl
        val after = (before ?: template).copy(thresholdMgdl = threshold, enabled = on, durationMinutes = delay?.coerceIn(0, MOST_DELAY) ?: (before ?: template).durationMinutes)
        if (after == before || before == null && !on) return
        rules.save(if (before == null) rules.rules.value + after else rules.rules.value.map { if (it.id == before.id) after else it })
    }

    /** The end of the time without any sound of the phone, or 0. */
    fun phoneSilentUntil(now: Long): Long = (alerts.pauses.value[ALL_KINDS] ?: 0L).takeIf { it > now } ?: 0L

    /** The end of the time without the sounds of the pod that can be left out, or 0. */
    fun podSilentUntil(now: Long): Long = pod?.silentUntil?.takeIf { it > now } ?: 0L

    /** Every sound of the [phone], of the [ofPod], or of both, for [hours]. 0 turns them on again, less than 0 is until the user does. */
    fun silenceEverything(hours: Int, now: Long, phone: Boolean, ofPod: Boolean) {
        val until = when {
            hours < 0  -> Alerts.NO_END
            hours == 0 -> 0L
            else       -> now + hours * 3_600_000L
        }
        if (phone) alerts.silenceEverything(until)
        if (ofPod) pod?.setSilentUntil(until)
    }

    /** What the button on the home page shows. */
    fun quickChoice(now: Long): String {
        if (phoneSilentUntil(now) > 0) return SILENT
        val ringing = kinds().filter { it.makesSound }.map { chosenFor(it, alerts.choices.value) }.filter { it.rings }
        return when {
            ringing.isEmpty()                         -> SILENT
            ringing.all { it == AlertChoice.VIBRATE } -> VIBRATE
            ringing.none { it == AlertChoice.VIBRATE } -> SOUND
            else                                      -> MIXED
        }
    }

    private val AlertKind.makesSound: Boolean get() = group?.makesSound != false

    /** Sound or vibration for every kind that is not silent or off. */
    fun setQuickChoice(choice: String) {
        val all = kinds().filter { it.makesSound }
        alerts.silenceEverything(0L)
        alerts.resume(all)
        val chosen = all.associateWith { chosenFor(it, alerts.choices.value) }
        if (choice == VIBRATE) {
            val changed = chosen.filterValues { it == AlertChoice.RING }.keys
            changed.forEach { alerts.setOwnChoice(it, AlertChoice.VIBRATE) }
            homePrefs.vibrating += changed.map { it.id }
        } else {
            val back = homePrefs.vibrating
            // Without a list, for example after a new installation, "sound" means sound for all that vibrate
            chosen.filter { (kind, now) -> now == AlertChoice.VIBRATE && (back.isEmpty() || kind.id in back) }.keys.forEach { alerts.setOwnChoice(it, AlertChoice.RING) }
            homePrefs.vibrating = emptySet()
        }
    }

    /** Once on each phone. Version 13: every alert that has a standard takes it. Version 15: the vibration follows the sound. */
    fun takeNewDefaults(own: List<OwnSounds.Known>) {
        if (homePrefs.alertStandard >= STANDARD) return
        if (homePrefs.alertStandard < 1) reset(own)
        else AlertDefaults.all.keys.forEach { kind ->
            alerts.signals.value[kind.id]?.takeIf { it.vibration == AlertDefaults.oldVibration(kind) }?.let { alerts.setSignal(kind, it.copy(vibration = AlertVibration.FOLLOW)) }
        }
        // Version 23: the pod beeps itself, and the phone shows a card for the answer. A choice of the user stays
        POD_REMINDERS.filter { chosenFor(it, alerts.choices.value) == AlertChoice.RING }.forEach { alerts.setOwnChoice(it, AlertChoice.SILENT) }
        // Version 28: a pod that is missing comes back every hour, unless the user changed how it rings
        if (homePrefs.alertStandard < 4) CoreAlert.NO_ACTIVE_POD.let { kind ->
            val standard = AlertDefaults.all[kind]?.signal
            if (alerts.signals.value[kind.id].let { it == null || it == standard?.copy(reminderMinutes = 0) }) alerts.setSignal(kind, standard)
        }
        homePrefs.alertStandard = STANDARD
    }

    private fun mmol(mgdl: Double): Double = WebUiRules.round1(mgdl * Constants.MGDL_TO_MMOLL)

    private companion object {

        /** One more when the standard changes, so every phone takes it one time. */
        const val STANDARD = 4

        /** The pod beeps for them while the insulin goes on. The last hour is not here: the phone rings for that too. */
        val POD_REMINDERS = listOf(OmnipodAlertKind.LOW_RESERVOIR, OmnipodAlertKind.POD_EXPIRES, OmnipodAlertKind.EXPIRY_REMINDER)
        const val SOUND = "Lyd"
        const val VIBRATE = "Vibrer"
        const val SILENT = "Stille"
        const val MIXED = "Tilpasset"
        const val MAX_STALE_MINUTES = 120
        const val MOST_DELAY = 240

        /** 3.1 mmol/L, and a reading of 3.1 counts. */
        const val URGENT_LOW_MGDL = 55.9
        val CHECK_MINUTES = 15.0..360.0

        /** Kinds that nothing in this app can raise, or that follow another one ([JOINED]). */
        val NOT_SHOWN: Set<AlertKind> = setOf(CoreAlert.PUMP_DRIVER_ALARM, CoreAlert.EAT_REMINDER, CoreAlert.BOLUS_CANCELLED)

        /** The alarm of a pump driver without a kind is a fault of the pod for the user. */
        val JOINED: Map<AlertKind, List<AlertKind>> = mapOf(OmnipodAlertKind.POD_ERROR to listOf(CoreAlert.PUMP_DRIVER_ALARM))
        val LOOP_KINDS: Set<AlertKind> = setOf(CoreAlert.CARBS_REQUIRED, CoreAlert.LOOP_SUGGESTION)
        const val LOW_RESERVOIR = "low_reservoir"

        /** The rule holds mg/dL a minute. The page shows the change in 5 minutes, as the arrow and the graph do. */
        const val RATE_MINUTES = 5.0

        val BG_ORDER: List<AlertKind> = listOf(
            BgAlert.URGENT_LOW, BgAlert.LOW, BgAlert.PREDICTED_LOW, BgAlert.FALLING_FAST, BgAlert.HIGH, BgAlert.RISING_FAST, BgAlert.STALE
        )

        /** The rule that each kind has when the user turns it on for the first time. */
        val RULES: Map<BgAlert, BgAlarmRule> = mapOf(
            BgAlert.LOW to BgAlarmRules.DEFAULT.first { it.id == "default.low" },
            BgAlert.HIGH to BgAlarmRules.DEFAULT.first { it.id == "default.high" },
            BgAlert.PREDICTED_LOW to BgAlarmRules.DEFAULT.first { it.id == "default.predicted_low" },
            BgAlert.FALLING_FAST to BgAlarmRule(id = "home.falling_fast", direction = BgDirection.LOW, thresholdMgdl = 3.0, severity = AlertSeverity.WARNING, type = BgRuleType.RATE),
            BgAlert.RISING_FAST to BgAlarmRule(id = "home.rising_fast", direction = BgDirection.HIGH, thresholdMgdl = 3.0, severity = AlertSeverity.WARNING, type = BgRuleType.RATE)
        )
    }
}
