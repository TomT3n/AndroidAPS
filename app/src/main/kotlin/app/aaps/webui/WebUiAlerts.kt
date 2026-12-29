package app.aaps.webui

import app.aaps.core.data.configuration.Constants
import app.aaps.core.interfaces.alerts.ALL_KINDS
import app.aaps.core.interfaces.alerts.AlertChoice
import app.aaps.core.interfaces.alerts.AlertGroup
import app.aaps.core.interfaces.alerts.AlertKind
import app.aaps.core.interfaces.alerts.AlertKindCatalogue
import app.aaps.core.interfaces.alerts.AlertOrigin
import app.aaps.core.interfaces.alerts.AlertSection
import app.aaps.core.interfaces.alerts.AlertSetting
import app.aaps.core.interfaces.alerts.AlertSeverity
import app.aaps.core.interfaces.alerts.AlertSound
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.alerts.BgAlarmRule
import app.aaps.core.interfaces.alerts.BgAlarmRules
import app.aaps.core.interfaces.alerts.BgAlert
import app.aaps.core.interfaces.alerts.BgDirection
import app.aaps.core.interfaces.alerts.BgRuleType
import app.aaps.core.interfaces.alerts.CoreAlert
import app.aaps.core.interfaces.alerts.chosenFor
import app.aaps.core.interfaces.notifications.AlarmSound
import app.aaps.core.interfaces.resources.TextResolver
import app.aaps.core.keys.IntKey
import app.aaps.core.keys.UnitDoubleKey
import app.aaps.core.keys.interfaces.Preferences
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.math.roundToInt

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

    /** [value] is the limit in mmol/L or units, or null for a kind without one. */
    class Row(val kind: AlertKind, val name: String, val part: String, val choice: AlertChoice, val choices: List<AlertChoice>, val value: Double?) {

        fun write(json: JsonObjectBuilder) = with(json) {
            put("id", kind.id)
            put("n", name)
            put("s", part)
            put("c", choice.name)
            put("p", kind.isProtected)
            put("v", value)
            putJsonArray("o") { choices.forEach { add(it.name) } }
        }
    }

    private fun kinds(): List<AlertKind> =
        (BG_ORDER + catalogues().flatMap { it.kindsInUse() }.sortedBy { it.origin == AlertOrigin.APP }).distinctBy { it.id }
            .filter { it.origin != AlertOrigin.NIGHTSCOUT && it != CoreAlert.PUMP_DRIVER_ALARM && (it !is BgAlert || it in BG_ORDER) }

    private fun part(kind: AlertKind): String = when {
        kind is BgAlert || kind == CoreAlert.CARBS_REQUIRED -> "bg"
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
            choices = kind.group?.choices ?: AlertChoice.entries,
            value = value(kind)
        )
    }

    private fun value(kind: AlertKind): Double? = when {
        kind == BgAlert.URGENT_LOW      -> mmol(preferences.getRaw(UnitDoubleKey.AlertUrgentLow))
        kind == BgAlert.STALE           -> preferences.get(IntKey.AlertsStaleDataThreshold).toDouble()
        kind is BgAlert                 -> RULES[kind]?.let { template -> mmol(if (template.type == BgRuleType.RATE) (rule(template) ?: template).thresholdMgdl * RATE_MINUTES else (rule(template) ?: template).thresholdMgdl) }
        kind.id.endsWith(LOW_RESERVOIR) -> pod?.lowReservoirUnits?.toDouble()
        else                            -> null
    }

    private fun rule(template: BgAlarmRule): BgAlarmRule? = rules.rules.value.firstOrNull { it.type == template.type && it.direction == template.direction }

    /** Stores the choice and the limit of one kind. Returns false for a kind that is not there. */
    fun save(id: String, choice: AlertChoice?, value: Double?): Boolean {
        val kind = kinds().firstOrNull { it.id == id } ?: return false
        if (value != null) when {
            kind == BgAlert.URGENT_LOW      -> preferences.put(UnitDoubleKey.AlertUrgentLow, (value * Constants.MMOLL_TO_MGDL).coerceIn(UnitDoubleKey.AlertUrgentLow.minMgdl.toDouble(), UnitDoubleKey.AlertUrgentLow.maxMgdl.toDouble()))
            kind == BgAlert.STALE           -> useOwnThreshold(value.roundToInt())
            kind.id.endsWith(LOW_RESERVOIR) -> pod?.setLowReservoirUnits(value.toInt())
        }
        if (kind is BgAlert) RULES[kind]?.let { template -> saveRule(template, value, on = choice != AlertChoice.OFF) }
        if (choice != null && choice != chosenFor(kind, alerts.choices.value)) {
            alerts.setOwnChoice(kind, choice)
            homePrefs.vibrating -= kind.id
        }
        return true
    }

    /** One choice for kinds that belong together. A kind that only shows a card is shown or off. */
    fun saveAll(ids: List<String>, choice: AlertChoice) = kinds().filter { it.id in ids }.forEach { kind ->
        save(kind.id, if (kind.makesSound || choice == AlertChoice.OFF) choice else AlertChoice.RING, null)
    }

    private fun useOwnThreshold(minutes: Int) = preferences.put(IntKey.AlertsStaleDataThreshold, minutes.coerceIn(IntKey.AlertsStaleDataThreshold.min, MAX_STALE_MINUTES))

    private fun saveRule(template: BgAlarmRule, value: Double?, on: Boolean) {
        val before = rule(template)
        val mgdl = value?.let { it * Constants.MMOLL_TO_MGDL / if (template.type == BgRuleType.RATE) RATE_MINUTES else 1.0 }
        // A value that was only shown, rounded to one decimal, does not change the stored one
        val threshold = mgdl?.takeIf { it > 0.0 && (before == null || mmol(it) != mmol(before.thresholdMgdl)) } ?: (before ?: template).thresholdMgdl
        val after = (before ?: template).copy(thresholdMgdl = threshold, enabled = on)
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

    /** The settings that have a sound: the lows by themselves, or all the others. */
    private fun soundSettings(lows: Boolean): List<AlertSetting> =
        kinds().filter { it.makesSound }.map { it.group ?: it }.distinctBy { it.id }.filter { (it.id == AlertGroup.BG_LOWS.id || it.id == BgAlert.URGENT_LOW.id) == lows }

    /** The name of the bundled sound, or the title of a sound of the phone. Null: each alert has its own. */
    fun sound(lows: Boolean): Pair<String, String>? = soundSettings(lows).firstNotNullOfOrNull { alerts.sounds.value[it.id] }?.let { sound ->
        when (sound) {
            is AlertSound.Bundled  -> sound.sound.name to rh.gs(sound.sound.title)
            is AlertSound.Ringtone -> sound.uri to sound.title
        }
    }

    /** Uses [sound] for the lows or for all others, and plays it once. */
    fun setSound(lows: Boolean, sound: AlertSound, play: Boolean = true) {
        soundSettings(lows).forEach { alerts.setSound(it, sound) }
        if (play) alerts.test(if (lows) BgAlert.LOW else BgAlert.STALE, AlertSeverity.WARNING)
    }

    /** Once: the signal loss rings after two missed readings, and not after 20 minutes, and the alerts get softer sounds. */
    fun takeNewDefaults() {
        if (homePrefs.alertDefaultsTaken) return
        if (preferences.get(IntKey.AlertsStaleDataThreshold) == OLD_STALE_MINUTES) useOwnThreshold(IntKey.AlertsStaleDataThreshold.defaultValue)
        if (sound(lows = true) == null) setSound(lows = true, AlertSound.Bundled(AlarmSound.PULSE), play = false)
        if (sound(lows = false) == null) setSound(lows = false, AlertSound.Bundled(AlarmSound.MARIMBA), play = false)
        homePrefs.alertDefaultsTaken = true
    }

    private fun mmol(mgdl: Double): Double = WebUiRules.round1(mgdl * Constants.MGDL_TO_MMOLL)

    private companion object {

        const val SOUND = "Lyd"
        const val VIBRATE = "Vibrer"
        const val SILENT = "Stille"
        const val MIXED = "Tilpasset"
        const val MAX_STALE_MINUTES = 120
        const val OLD_STALE_MINUTES = 20
        const val LOW_RESERVOIR = "low_reservoir"

        /** The rule holds mg/dL a minute. The page shows the change in 5 minutes, as the arrow and the graph do. */
        const val RATE_MINUTES = 5.0

        val BG_ORDER: List<AlertKind> = listOf(
            BgAlert.URGENT_LOW, BgAlert.LOW, BgAlert.PREDICTED_LOW, BgAlert.FALLING_FAST, BgAlert.HIGH, BgAlert.PERSISTENT_HIGH, BgAlert.RISING_FAST,
            BgAlert.STALE, CoreAlert.CARBS_REQUIRED
        )

        /** The rule that each kind has when the user turns it on for the first time. */
        val RULES: Map<BgAlert, BgAlarmRule> = mapOf(
            BgAlert.LOW to BgAlarmRules.DEFAULT.first { it.id == "default.low" },
            BgAlert.HIGH to BgAlarmRules.DEFAULT.first { it.id == "default.high" },
            BgAlert.PREDICTED_LOW to BgAlarmRules.DEFAULT.first { it.id == "default.predicted_low" },
            BgAlert.PERSISTENT_HIGH to BgAlarmRule(
                id = "home.persistent_high", direction = BgDirection.HIGH, thresholdMgdl = 234.0, severity = AlertSeverity.WARNING, durationMinutes = 90, type = BgRuleType.PERSISTENT_HIGH
            ),
            BgAlert.FALLING_FAST to BgAlarmRule(id = "home.falling_fast", direction = BgDirection.LOW, thresholdMgdl = 3.0, severity = AlertSeverity.WARNING, type = BgRuleType.RATE),
            BgAlert.RISING_FAST to BgAlarmRule(id = "home.rising_fast", direction = BgDirection.HIGH, thresholdMgdl = 3.0, severity = AlertSeverity.WARNING, type = BgRuleType.RATE)
        )
    }
}
