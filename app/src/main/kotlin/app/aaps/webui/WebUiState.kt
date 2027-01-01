package app.aaps.webui

import app.aaps.core.data.configuration.Constants
import app.aaps.core.data.model.GV
import app.aaps.core.data.model.BS
import app.aaps.core.data.model.GlucoseUnit
import app.aaps.core.data.model.RM
import app.aaps.core.data.model.TE
import app.aaps.core.data.time.T
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.aps.Loop
import app.aaps.core.interfaces.configuration.Config
import app.aaps.core.interfaces.constraints.Objectives
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.insulin.InsulinManager
import app.aaps.core.interfaces.iob.GlucoseStatusProvider
import app.aaps.core.interfaces.iob.IobCobCalculator
import app.aaps.core.interfaces.maintenance.ImportExportPrefs
import app.aaps.core.interfaces.notifications.NotificationId
import app.aaps.core.interfaces.notifications.NotificationLevel
import app.aaps.core.interfaces.notifications.NotificationManager
import app.aaps.core.interfaces.plugin.ActivePlugin
import app.aaps.core.interfaces.plugin.PermissionGroup
import app.aaps.core.interfaces.plugin.PluginPermissions
import app.aaps.core.interfaces.profile.Profile
import app.aaps.core.interfaces.profile.ProfileFunction
import app.aaps.core.interfaces.profile.ProfileRepository
import app.aaps.core.interfaces.profile.SingleProfile
import app.aaps.core.interfaces.pump.BolusProgressData
import app.aaps.core.interfaces.queue.CommandQueue
import app.aaps.core.interfaces.resources.TextResolver
import app.aaps.core.interfaces.source.CgmDriver
import app.aaps.core.interfaces.ui.AppIconSwitcher
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.interfaces.utils.HardLimits
import app.aaps.core.interfaces.utils.TrendCalculator
import app.aaps.core.keys.BooleanKey
import app.aaps.core.keys.DoubleKey
import app.aaps.core.keys.IntKey
import app.aaps.core.keys.StringKey
import app.aaps.core.keys.UnitDoubleKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.plugins.constraints.objectives.ObjectivesPlugin
import app.aaps.plugins.dexcomg7.DexcomG7Home
import app.aaps.plugins.source.DexcomSharePlugin
import app.aaps.plugins.sync.tidepool.TidepoolPlugin
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Everything the home page shows, read from the app and sent as one JSON text. It only reads. */
@SingleIn(AppScope::class)
@Inject
class WebUiState(
    private val persistenceLayer: PersistenceLayer,
    private val iobCobCalculator: IobCobCalculator,
    private val glucoseStatusProvider: GlucoseStatusProvider,
    private val trendCalculator: TrendCalculator,
    private val profileFunction: ProfileFunction,
    private val profileRepository: ProfileRepository,
    private val loop: Loop,
    private val activePlugin: ActivePlugin,
    private val commandQueue: CommandQueue,
    private val bolusProgressData: BolusProgressData,
    private val splitDose: SplitDose,
    private val notificationManager: NotificationManager,
    private val alertSettings: WebUiAlerts,
    private val alerts: Alerts,
    private val ownSounds: OwnSounds,
    private val insulinManager: InsulinManager,
    private val importExportPrefs: ImportExportPrefs,
    private val pluginPermissions: PluginPermissions,
    private val objectives: Objectives,
    private val objectiveProgress: ObjectiveProgress,
    private val forecast: HomeForecast,
    private val iconSwitcher: AppIconSwitcher,
    private val homePrefs: WebUiPrefs,
    private val sources: WebUiSources,
    private val alarmReach: AlarmReach,
    private val hardLimits: HardLimits,
    private val preferences: Preferences,
    private val config: Config,
    private val dateUtil: DateUtil,
    private val rh: TextResolver,
    podControls: Set<PodControl>
) {

    private val pod: PodControl? = podControls.firstOrNull()

    /** The basal of a slot does not change any more once it is some time old. The key is the time of the slot. */
    private val oldBasal = ConcurrentHashMap<Long, Double>()

    suspend fun build(job: PodJob?): JsonObject {
        val now = dateUtil.now()
        val from = now - T.hours(25).msecs()
        val readings = persistenceLayer.getBgReadingsDataFromTimeToTime(from, now, ascending = false).filter { it.isValid && it.value > MIN_BG }
        val newest = readings.firstOrNull()
        val t0 = newest?.timestamp?.takeIf { WebUiRules.age(it, now) == WebUiRules.Age.FRESH } ?: now
        val slots = WebUiRules.slots(readings, t0, SLOTS) { it.timestamp }
        val profile = profileFunction.getProfile()
        val boluses = persistenceLayer.getBolusesFromTime(from, ascending = false).filter { it.isValid && it.type != BS.Type.PRIMING }
        val mode = loop.runningModeRecord()
        val bolusIob = iobCobCalculator.calculateIobFromBolus()
        val basalIob = iobCobCalculator.calculateIobFromTempBasalsIncludingConvertedExtended()
        return buildJsonObject {
            put("t0", t0)
            put("bt", sources.bluetoothOn())
            put("sein", WebUiRules.LATE_MS)
            put("gammel", WebUiRules.OLD_MS)
            put("ver", config.VERSION_NAME)
            put("dev", !config.isEngineeringModeOrRelease())
            put("lo", WebUiRules.round1(homePrefs.shownLow))
            put("hi", WebUiRules.round1(homePrefs.shownHigh))
            put("prog", homePrefs.forecast)
            if (newest == null) put("bg", JsonNull) else putJsonObject("bg") {
                put("v", mmol(newest.value))
                put("t", newest.timestamp)
                val status = glucoseStatusProvider.getGlucoseStatusData()
                put("d", status?.let { JsonPrimitive(it.delta * Constants.MGDL_TO_MMOLL) } ?: JsonNull)
                put("a", WebUiRules.degrees(trendCalculator.getTrendArrow(iobCobCalculator.ads))?.let { JsonPrimitive(it) } ?: JsonNull)
            }
            putJsonArray("pts") { slots.forEach { add(it?.let { reading -> JsonPrimitive(mmol(reading.value)) } ?: JsonNull) } }
            putJsonArray("ins") {
                val smbs = boluses.filter { it.type == BS.Type.SMB }.groupBy { WebUiRules.slotOf(it.timestamp, t0) }.mapValues { (_, list) -> list.sumOf { it.amount } }
                repeat(SLOTS) { slot ->
                    val basal = profile?.let { basalIn(it, t0 - slot * WebUiRules.SLOT_MS, now) }
                    add(basal?.let { JsonPrimitive(WebUiRules.round2(it * 10) / 10 + (smbs[slot] ?: 0.0)) } ?: JsonNull)
                }
            }
            val carbs = iobCobCalculator.getCobInfo("home page").displayCob
            putPredictions(readings, now, forecast.isBusy(carbs, bolusIob.iob))
            put("iobB", bolusIob.iob)
            put("iobBasal", basalIob.basaliob)
            // Unknown is not zero: without new readings the app cannot tell what is left
            put("cob", carbs?.let { JsonPrimitive(it) } ?: JsonNull)
            put("mode", mode.mode.name)
            put("modeUntil", if (mode.duration > 0) mode.timestamp + mode.duration else 0L)
            putJsonArray("next") { loop.allowedNextModes().forEach { add(it.name) } }
            put("smb", preferences.get(BooleanKey.ApsUseSmb))
            putProfile(profile, now)
            putLimits()
            putOrNull("tt", persistenceLayer.getTemporaryTargetActiveAt(now)) { target ->
                put("n", TARGET_NAMES[target.reason.name] ?: "Eget mål")
                put("v", mmol(target.lowTarget))
                put("u", target.end)
            }
            putOrNull("tb", persistenceLayer.getTemporaryBasalActiveAt(now)) { basal -> put("f", basal.timestamp); put("u", basal.end) }
            putJsonObject("ttp") { TARGETS.forEach { (reason, value) -> putJsonArray(reason) { add(value.first); add(value.second) } } }
            putPod(job)
            putSensor()
            putOrNull("bolus", bolusProgressData.state.value?.takeIf { !it.isPriming }) { progress ->
                val done = progress.percent >= 100
                put("a", progress.insulin)
                put("g", if (done && !progress.stopPressed) progress.insulin else progress.delivered.cU.coerceAtMost(progress.insulin))
                put("stop", progress.stopPressed)
                put("ferdig", done)
            }
            putJsonObject("del") { put("on", homePrefs.splitDoses); put("e", homePrefs.splitPart); put("m", homePrefs.splitPause) }
            putOrNull("plan", splitDose.plan.value) { plan ->
                putJsonArray("d") { plan.parts.forEach { add(it) } }
                put("a", plan.total)
                put("i", plan.index)
                put("g", plan.given)
                put("s", plan.state.name)
                put("n", plan.nextAt)
                put("w", plan.why)
                put("m", plan.pauseMinutes)
            }
            putJsonArray("msgs") {
                // The page has its own line for Bluetooth, with a button that turns it on
                val waiting = alerts.active.value.filter { it.answeredByAction && alerts.silencedUntil(it.source, it.key) == 0L }
                notificationManager.notifications.value.filter { it.id != NotificationId.BLUETOOTH_NOT_ENABLED }.sortedBy { it.level.priority }.forEach { message ->
                    addJsonObject {
                        put("i", "${message.id.name}/${message.instanceKey}")
                        put("t", message.text)
                        put("u", message.level == NotificationLevel.URGENT)
                        message.alertCard?.let { card -> put("s", card.source); put("k", card.key) }
                        put("q", message.alertCard?.let { card -> waiting.any { it.source == card.source && it.key == card.key } } == true)
                        putJsonArray("b") { message.actions.forEach { add(rh.gs(it.buttonText)) } }
                    }
                }
            }
            putSuggestion(mode.mode, now)
            put("snd", alertSettings.quickChoice(now))
            put("dnd", preferences.get(BooleanKey.AlertOverrideDoNotDisturb))
            put("ring", alarmReach.blocked()?.name)
            put("svak", alarmReach.isQuiet())
            put("altstille", alertSettings.phoneSilentUntil(now))
            put("podstille", alertSettings.podSilentUntil(now))
            putJsonObject("podvakt") { put("tone", homePrefs.stopTone); put("for", homePrefs.stopBeforeAlarm) }
            putJsonObject("pip") { pod?.takeIf { it.inUse() }?.beeps()?.forEach { (beep, on) -> put(beep.name, on) } }
            put("rev", homePrefs.reverseCorrection)
            putJsonArray("filer") { ownSounds.all().forEach { file -> addJsonArray { add(file.sound.uri); add(file.title) } } }
            putJsonObject("natt") { alerts.night.value.let { put("on", it.enabled); put("f", it.fromMinute); put("t", it.toMinute) } }
            putJsonArray("al") { alertSettings.rows().forEach { row -> addJsonObject { row.write(this) } } }
            putJsonArray("ev") { addEvents(boluses, from, givingNow = bolusProgressData.state.value != null) }
            putJsonArray("own") {
                persistenceLayer.getFoods().filter { it.isValid }.sortedByDescending { it.id }.forEach { food ->
                    val own = OwnFood.of(food)
                    addJsonObject {
                        put("i", food.id); put("n", food.name); put("per", own.carbsInOne); put("u", food.unit)
                        own.per100?.let { put("k", it); put("w", own.oneWeighs); put("vekt", own.weight); put("pk", own.pack); put("pn", own.count) }
                    }
                }
            }
            putJsonObject("insn") {
                put("act", (profile?.iCfg ?: insulinManager.insulins.firstOrNull())?.insulinLabel.orEmpty())
                putJsonArray("list") { insulinManager.insulins.toList().forEach { insulin -> addJsonObject { put("n", insulin.insulinLabel); put("d", insulin.dia); put("p", insulin.peak) } } }
            }
            putJsonObject("sites") {
                persistenceLayer.getTherapyEventDataFromTime(now - T.days(60).msecs(), TE.Type.CANNULA_CHANGE, ascending = true).forEach { event ->
                    event.location?.takeIf { event.isValid && it != TE.Location.NONE }?.let { put(it.name, event.timestamp) }
                }
            }
            put("laas", homePrefs.doseLock.label)
            put("tema", preferences.get(StringKey.GeneralDarkMode).takeIf { it in THEMES } ?: "system")
            put("design", homePrefs.design.name)
            put("ikon", iconSwitcher.current().name)
            putJsonObject("pan") {
                put("enkel", homePrefs.panelSimple); put("graf", homePrefs.panelGraph); put("endring", homePrefs.panelChange); put("aktivt", homePrefs.panelActive)
                put("basal", homePrefs.panelBasal); put("tall", homePrefs.panelNumber); put("laas", homePrefs.panelOnLockScreen)
            }
            putJsonObject("kopi") { put("mp", importExportPrefs.isMasterPasswordSet()); put("ny", homePrefs.backupDue) }
            putJsonObject("bil") { put("vis", homePrefs.carTile); put("hold", homePrefs.carHold) }
            putJsonArray("sys") {
                val missing = pluginPermissions.collectMissingPermissions().map { it.permissions.toSet() }.toSet()
                pluginPermissions.collectAllPermissions().forEach { group -> addJsonObject { put("n", rh.gs(group.rationaleTitle)); put("ok", group.permissions.toSet() !in missing); put("v", needed(group)) } }
            }
            put("autosens", preferences.get(BooleanKey.ApsUseAutosens))
            putOrNull("run", loop.lastRun) { run ->
                put("t", run.lastAPSRun)
                put("w", run.constraintsProcessed?.reason.orEmpty())
            }
            activePlugin.getPluginsList().filterIsInstance<TidepoolPlugin>().firstOrNull().let { tidepool ->
                put("tide", if (tidepool?.isEnabled() != true) "AV" else if (tidepool.hasWritePermission) "PAA" else "INGEN")
            }
            // What is left to do in the learning goal the user is at
            putJsonArray("oppg") {
                activePlugin.getPluginsList().filterIsInstance<ObjectivesPlugin>().firstOrNull()?.objectives?.firstOrNull { !it.isAccomplished }?.tasks?.forEach { task ->
                    addJsonObject { put("n", rh.gs(task.task)); put("d", task.isCompleted()); put("p", task.progress()) }
                }
            }
            put("kravtid", objectiveProgress.waitsForClock)
            putJsonArray("obj") { repeat(objectives.size) { addJsonObject { put("d", objectives.isAccomplished(it)); put("s", objectives.isStarted(it)) } } }
        }
    }

    /**
     * [value] as an object, or null in the text. Not `value?.let { putJsonObject(..) } ?: put(key, JsonNull)`: a put returns
     * what was there before, which is nothing, so the null came after it each time and the page never saw a running dose.
     */
    private fun <T : Any> JsonObjectBuilder.putOrNull(key: String, value: T?, write: JsonObjectBuilder.(T) -> Unit) {
        if (value == null) put(key, JsonNull) else putJsonObject(key) { write(value) }
    }

    /** The insulin the pump gave as basal in the 5 minutes up to [end]. */
    private suspend fun basalIn(profile: Profile, end: Long, now: Long): Double {
        val key = end / WebUiRules.SLOT_MS
        val settled = now - end > SETTLED_MS
        if (settled) oldBasal[key]?.let { return it }
        val data = iobCobCalculator.getBasalData(profileFunction.getProfile(end) ?: profile, end)
        val rate = if (data.isTempBasalRunning) data.tempBasalAbsolute else data.basal
        return (rate / 12).also {
            if (settled) {
                if (oldBasal.size > 2 * SLOTS) oldBasal.clear()
                oldBasal[key] = it
            }
        }
    }

    /** After a change of the past, for example a record that was removed. */
    fun forgetOldBasal() = oldBasal.clear()

    private fun JsonObjectBuilder.putPredictions(readings: List<GV>, now: Long, busy: Boolean) {
        val newest = readings.firstOrNull()?.timestamp
        val learned = if (newest != null && WebUiRules.age(newest, now) == WebUiRules.Age.FRESH) forecast.learned(readings) else null
        val lines = if (newest == null || learned != null) emptyList() else forecast.predictions(now)?.lines().orEmpty()
        // The first value of a line is the reading itself
        val line = learned ?: lines.firstOrNull()?.map { it * Constants.MGDL_TO_MMOLL }
        putJsonArray("pred") { line?.drop(1)?.take(PREDICTED).orEmpty().forEach { add(WebUiRules.round1(it)) } }
        // As wide as the forecast usually is wrong, and never less than the lines of the algorithm are apart
        val spread = if (lines.isEmpty()) emptyList() else WebUiRules.spread(lines, PREDICTED)
        val steps = 1..minOf(PREDICTED, line?.lastIndex ?: 0)
        putJsonArray("predL") { steps.forEach { add(WebUiRules.round1((line!![it] - forecast.width(it, busy)).coerceAtMost(spread.getOrNull(it - 1)?.let { apart -> mmol(apart.first.toDouble()) } ?: 99.0).coerceAtLeast(LOWEST))) } }
        putJsonArray("predH") { steps.forEach { add(WebUiRules.round1((line!![it] + forecast.width(it, busy)).coerceAtLeast(spread.getOrNull(it - 1)?.let { apart -> mmol(apart.last.toDouble()) } ?: 0.0))) } }
        // Red only when a low is likely. The line of the algorithm has no such limit, so there it is as it was
        put("fare", learned == null || learned[GlucoseModel.DANGER_STEP] < GlucoseModel.DANGER)
    }

    private suspend fun JsonObjectBuilder.putProfile(running: Profile?, now: Long) {
        put("basalNaa", running?.let { profile -> iobCobCalculator.getBasalData(profile, now).let { if (it.isTempBasalRunning) it.tempBasalAbsolute else it.basal } } ?: 0.0)
        val switch = persistenceLayer.getEffectiveProfileSwitchActiveAt(now)
        put("pct", switch?.originalPercentage ?: 100)
        val stored = storedProfile()
        if (stored == null) put("R", JsonNull) else putJsonObject("R") {
            val factor = if (stored.mgdl) Constants.MGDL_TO_MMOLL else 1.0
            fun segments(key: String, list: List<WebUiRules.Segment>, scale: Double, range: ClosedFloatingPointRange<Double>) = putJsonObject(key) {
                putJsonArray("s") { list.forEach { segment -> addJsonArray { add(segment.fromMinute); add(WebUiRules.round2(segment.value * scale)) } } }
                put("a", range.start)
                put("b", range.endInclusive)
            }
            segments("karbo", WebUiRules.segments(stored.ic), 1.0, hardLimits.icRange())
            segments("korr", WebUiRules.segments(stored.isf), factor, 0.2..30.0)
            segments("mal", WebUiRules.targetSegments(stored.target), factor, 4.5..11.0)
            segments("basal", WebUiRules.segments(stored.basal), 1.0, 0.05..hardLimits.maxBasal())
        }
    }

    suspend fun storedProfile(): SingleProfile? {
        val name = profileFunction.getOriginalProfileName()
        return profileRepository.profiles.value.firstOrNull { it.name == name } ?: profileRepository.profiles.value.singleOrNull()
    }

    private fun JsonObjectBuilder.putLimits() = putJsonObject("L") {
        fun limit(key: String, value: Double, min: Double, max: Double) = putJsonObject(key) { put("v", value); put("a", min); put("b", max) }
        limit("maxbolus", preferences.get(DoubleKey.SafetyMaxBolus), DoubleKey.SafetyMaxBolus.min, hardLimits.maxBolus())
        limit("maxiob", preferences.get(DoubleKey.ApsSmbMaxIob), DoubleKey.ApsSmbMaxIob.min, hardLimits.maxIobSMB())
        limit("maxbasal", preferences.get(DoubleKey.ApsMaxBasal), DoubleKey.ApsMaxBasal.min, hardLimits.maxBasal())
        limit("maxkarbo", preferences.get(IntKey.SafetyMaxCarbs).toDouble(), IntKey.SafetyMaxCarbs.min.toDouble(), IntKey.SafetyMaxCarbs.max.toDouble())
        limit("stopp", mmol(preferences.getRaw(UnitDoubleKey.ApsLgsThreshold)), 3.4, 5.5)
        limit("penn", homePrefs.penStep, 0.5, 1.0)
        limit("lavest", homePrefs.lowestForDose, LOWEST_FOR_DOSE.start, LOWEST_FOR_DOSE.endInclusive)
    }

    private fun JsonObjectBuilder.putPod(job: PodJob?) {
        val info = pod?.takeIf { it.inUse() }?.info()
        putJsonObject("pod") {
            put("on", info?.active == true)
            put("start", info?.activatedAt ?: 0L)
            put("res", info?.reservoir?.let { JsonPrimitive(it) } ?: JsonNull)
            put("last", info?.lastContact ?: 0L)
            put("alarm", info?.alarm?.let { JsonPrimitive(it) } ?: JsonNull)
            put("susp", info?.suspended == true)
            put("half", when (info?.step) { PodStep.PRIMING -> 1; PodStep.PRIMED -> 2; else -> 0 })
            putOrNull("unsure", info?.uncertainDose) { dose -> put("u", dose.units); put("t", dose.at) }
            put("cert", info?.hasCertificate != false)
            put("stoppbar", info?.canBeStopped == true)
            put("alerts", info?.hasActiveAlerts == true)
            put("site", homePrefs.podSite?.let { JsonPrimitive(it) } ?: JsonNull)
        }
        putJsonObject("podp") { put("rem", pod?.reminderHoursBeforeExpiry ?: 4); put("low", pod?.lowReservoirUnits ?: 20) }
        if (job == null) put("job", JsonNull) else putJsonObject("job") { put("k", job.kind); put("s", job.state); put("t", job.startedAt); put("msg", job.message) }
        put("busy", activePlugin.activePump.isConnecting() || commandQueue.performing() != null)
    }

    private suspend fun JsonObjectBuilder.putSensor() = putJsonObject("sen") {
        val change = persistenceLayer.getLastTherapyRecordUpToNow(TE.Type.SENSOR_CHANGE)
        put("start", change?.timestamp?.let { JsonPrimitive(it) } ?: JsonNull)
        put("src", sources.current()?.key.orEmpty())
        val share = sources.plugin(WebUiSource.ACCOUNT) as? DexcomSharePlugin
        put("share", share?.status?.value?.name.orEmpty())
        put("user", share?.user.orEmpty())
        put("reg", share?.region?.name.orEmpty())
        put("lytter", sources.mayReadNotifications())
        val direct = sources.plugin(WebUiSource.DIRECT)?.takeIf { sources.current() == WebUiSource.DIRECT }
        val facts = (direct as? DexcomG7Home)?.sensorFacts() ?: return@putJsonObject
        put("id", facts.deviceName.orEmpty())
        put("kode", facts.pairingCode.orEmpty())
        put("kont", facts.lastConnectAtMs)
        (direct as? DexcomG7Home)?.calibrationFacts()?.let { calibration ->
            putJsonObject("kal") {
                put("nei", SensorCalibration.refusal(calibration.refusal))
                put("svar", SensorCalibration.answer(calibration.answer))
                put("v", calibration.sentMgdl?.let { WebUiRules.round1(it * Constants.MGDL_TO_MMOLL) })
                put("t", calibration.sentAtMs)
                put("venter", calibration.answer == "WAITING")
            }
        }
        (direct as? CgmDriver)?.sensorState?.value?.secondSensor?.let { second ->
            putJsonObject("pre") {
                put("p", second.phase.name)
                put("r", second.readyAtMs)
                put("o", second.switchOffer?.takeIf { second.switchedByUser }?.name)
                put("t", second.lastValueAtMs)
                put("v", second.lastValueMgdl?.let { WebUiRules.round1(it * Constants.MGDL_TO_MMOLL) })
            }
        }
    }

    private suspend fun JsonObjectBuilder.putSuggestion(mode: RM.Mode, now: Long) {
        val run = loop.lastRun
        val result = run?.constraintsProcessed
        if (mode != RM.Mode.OPEN_LOOP || run == null || result == null || !result.isChangeRequested() || now - run.lastAPSRun > T.mins(Constants.OLD_BG_MINUTES).msecs() || run.lastOpenModeAccept >= run.lastAPSRun) {
            put("sug", JsonNull)
            return
        }
        putJsonObject("sug") {
            put("i", run.lastAPSRun)
            val facts = SuggestionText.facts(run)
            put("t", facts?.let(SuggestionText::title).orEmpty())
            put("w", facts?.let(SuggestionText::reason).orEmpty())
        }
    }

    private suspend fun JsonArrayBuilder.addEvents(boluses: List<BS>, from: Long, givingNow: Boolean) {
        class Row(val id: String, val kind: String, val time: Long, val amount: Double, val text: String?, val asked: WebUiRules.Asked? = null)

        val asked = homePrefs.askedDoses
        // The newest dose is not cut short while the pod still gives it
        val running = boluses.filter { it.type == BS.Type.NORMAL && it.ids.pumpSerial != null }.maxOfOrNull { it.timestamp }?.takeIf { givingNow }

        val rows = boluses.filter { it.type == BS.Type.NORMAL }.map { Row("bs${it.id}", if (it.ids.pumpSerial == null) "sprøyte" else "bolus", it.timestamp, it.amount, it.notes, if (it.ids.pumpSerial == null || it.timestamp == running) null else WebUiRules.askedFor(it.amount, it.timestamp, asked)) } +
            persistenceLayer.getCarbsFromTimeNotExpanded(from, ascending = false).filter { it.isValid }.map { Row("ca${it.id}", "mat", it.timestamp, it.amount, it.notes) } +
            persistenceLayer.getTherapyEventDataFromTime(from, ascending = false).filter { it.isValid }.mapNotNull { event ->
                val kind = EVENTS[event.type] ?: return@mapNotNull null
                val amount = when (event.type) {
                    TE.Type.FINGER_STICK_BG_VALUE -> event.glucose?.let { if (event.glucoseUnit == GlucoseUnit.MGDL) it * Constants.MGDL_TO_MMOLL else it } ?: return@mapNotNull null
                    TE.Type.EXERCISE              -> (event.duration / 60_000L).toDouble()
                    else                          -> 0.0
                }
                Row("te${event.id}", kind, event.timestamp, amount, event.note)
            }
        rows.sortedByDescending { it.time }.forEach { row ->
            addJsonObject { put("i", row.id); put("k", row.kind); put("t", row.time); put("a", WebUiRules.round2(row.amount)); put("x", row.text.orEmpty()); row.asked?.let { asked -> put("bedt", WebUiRules.round2(asked.units)); put("stopp", asked.stopped) } }
        }
    }

    /** Without it an alarm can fail to come, or the pod and the sensor cannot be reached. The folder has its own reminder. */
    private fun needed(group: PermissionGroup): Boolean = !group.optional && !group.alwaysShowAction

    private fun mmol(mgdl: Double): Double = inMmol(mgdl)

    companion object {

        const val SLOTS = 289

        /** What the user can choose, in mmol/L. The Omnipod controller has the same range. */
        val LOWEST_FOR_DOSE = 2.8..3.9
        private const val PREDICTED = 12
        private const val LOWEST = 1.5
        private const val MIN_BG = 39.0 - 1
        private const val SETTLED_MS = 20 * 60_000L
        private val THEMES = setOf("system", "light", "dark")
        private val TARGET_NAMES = mapOf("ACTIVITY" to "Trening", "EATING_SOON" to "Snart mat", "HYPOGLYCEMIA" to "Lavt blodsukker")

        /** The target in mmol/L and the minutes, as AAPS suggests them. */
        val TARGETS = mapOf(
            "ACTIVITY" to (inMmol(Constants.DEFAULT_TT_ACTIVITY_TARGET) to Constants.DEFAULT_TT_ACTIVITY_DURATION),
            "EATING_SOON" to (inMmol(Constants.DEFAULT_TT_EATING_SOON_TARGET) to Constants.DEFAULT_TT_EATING_SOON_DURATION),
            "HYPOGLYCEMIA" to (inMmol(Constants.DEFAULT_TT_HYPO_TARGET) to Constants.DEFAULT_TT_HYPO_DURATION)
        )

        private fun inMmol(mgdl: Double): Double = WebUiRules.round1(mgdl * Constants.MGDL_TO_MMOLL)

        private val EVENTS = mapOf(
            TE.Type.CANNULA_CHANGE to "pod", TE.Type.SENSOR_CHANGE to "sensor", TE.Type.FINGER_STICK_BG_VALUE to "måling",
            TE.Type.EXERCISE to "trening", TE.Type.NOTE to "notat"
        )
    }
}

/** A step of the pod change that runs, or how the last one ended. */
data class PodJob(val kind: String, val state: String, val startedAt: Long, val message: String = "")

object WebUiText {

    fun number(value: Double, decimals: Int): String = String.format(java.util.Locale.US, "%.${decimals}f", value).replace('.', ',')
}
