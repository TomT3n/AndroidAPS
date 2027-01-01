package app.aaps.webui

import app.aaps.car.CarTile
import app.aaps.core.data.configuration.Constants
import app.aaps.core.data.model.GlucoseUnit
import app.aaps.core.data.model.HasIDs
import app.aaps.core.data.model.RM
import app.aaps.core.data.model.TE
import app.aaps.core.data.model.TT
import app.aaps.core.data.time.T
import app.aaps.core.data.ue.Action
import app.aaps.core.data.ue.Sources
import app.aaps.core.interfaces.alerts.AlertChoice
import app.aaps.core.interfaces.alerts.AlertSignal
import app.aaps.core.interfaces.alerts.AlertSound
import app.aaps.core.interfaces.alerts.AlertVibration
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.aps.Loop
import app.aaps.core.interfaces.bolus.BatchAction
import app.aaps.core.interfaces.bolus.MasterActionExecutor
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.di.ApplicationScope
import app.aaps.core.interfaces.insulin.InsulinManager
import app.aaps.core.interfaces.iob.IobCobCalculator
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.logging.UserEntryLogger
import app.aaps.core.interfaces.maintenance.ImportExportPrefs
import app.aaps.core.interfaces.maintenance.PrefsFileInfo
import app.aaps.core.interfaces.notifications.AlarmSound
import app.aaps.core.interfaces.notifications.NotificationHandle
import app.aaps.core.interfaces.notifications.NotificationId
import app.aaps.core.interfaces.notifications.NotificationManager
import app.aaps.core.interfaces.plugin.ActivePlugin
import app.aaps.core.interfaces.profile.ProfileFunction
import app.aaps.core.interfaces.profile.ProfileRepository
import app.aaps.core.interfaces.profile.ProfileUtil
import app.aaps.core.interfaces.pump.BolusProgressData
import app.aaps.core.interfaces.queue.CommandQueue
import app.aaps.core.interfaces.rx.bus.RxBus
import app.aaps.core.interfaces.rx.events.EventAPSCalculationFinished
import app.aaps.core.interfaces.rx.events.EventAutosensCalculationFinished
import app.aaps.core.interfaces.rx.events.EventLoopUpdateGui
import app.aaps.core.interfaces.rx.events.EventPumpStatusChanged
import app.aaps.core.interfaces.rx.events.EventQueueChanged
import app.aaps.core.interfaces.rx.events.EventRefreshOverview
import app.aaps.core.interfaces.source.CgmDriver
import app.aaps.core.interfaces.source.CgmSecondSensor
import app.aaps.core.interfaces.source.CgmSecondSensorSwitch
import app.aaps.core.interfaces.source.PromotionResult
import app.aaps.core.interfaces.ui.AppIcon
import app.aaps.core.interfaces.ui.AppIconSwitcher
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.keys.BooleanKey
import app.aaps.core.keys.BooleanNonKey
import app.aaps.core.keys.DoubleKey
import app.aaps.core.keys.IntKey
import app.aaps.core.keys.StringKey
import app.aaps.core.keys.UnitDoubleKey
import app.aaps.core.keys.interfaces.BooleanPreferenceKey
import app.aaps.core.keys.interfaces.DoublePreferenceKey
import app.aaps.core.keys.interfaces.IntPreferenceKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.core.keys.interfaces.StringPreferenceKey
import app.aaps.core.keys.interfaces.UnitDoublePreferenceKey
import app.aaps.core.objects.wizard.BolusWizard
import app.aaps.persistentNotification.PersistentNotificationPlugin
import app.aaps.plugins.source.DexcomSharePlugin
import app.aaps.plugins.source.dexcomshare.ShareRegion
import app.aaps.plugins.dexcomg7.DexcomG7Home
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * What the home page asks the app to do. Each dose, target, pause and profile change goes through
 * [MasterActionExecutor]: it limits the amount, checks the mode and the pump, and gives an entry only once. This class adds
 * no way around it.
 */
@SingleIn(AppScope::class)
@Inject
class WebUiController(
    private val state: WebUiState,
    private val executor: MasterActionExecutor,
    private val bolusWizard: () -> BolusWizard,
    private val persistenceLayer: PersistenceLayer,
    private val iobCobCalculator: IobCobCalculator,
    private val profileFunction: ProfileFunction,
    private val profileRepository: ProfileRepository,
    private val profileUtil: ProfileUtil,
    private val loop: Loop,
    private val commandQueue: CommandQueue,
    private val bolusProgressData: BolusProgressData,
    private val splitDose: SplitDose,
    private val activePlugin: ActivePlugin,
    private val notificationManager: NotificationManager,
    private val alerts: Alerts,
    private val alertSettings: WebUiAlerts,
    private val sources: WebUiSources,
    private val alarmReach: AlarmReach,
    private val foodTable: FoodTable,
    private val reports: Reports,
    private val insulinManager: InsulinManager,
    private val importExportPrefs: ImportExportPrefs,
    private val iconSwitcher: AppIconSwitcher,
    private val homePrefs: WebUiPrefs,
    private val uel: UserEntryLogger,
    private val panel: PersistentNotificationPlugin,
    private val podGuard: PodGuard,
    private val podReminder: PodReminder,
    private val ownSounds: OwnSounds,
    private val objectiveProgress: ObjectiveProgress,
    private val forecast: HomeForecast,
    private val carTile: CarTile,
    private val backupFiles: PrefsFileInfo,
    private val preferences: Preferences,
    private val rxBus: RxBus,
    private val dateUtil: DateUtil,
    private val aapsLogger: AAPSLogger,
    @ApplicationScope private val appScope: CoroutineScope,
    podControls: Set<PodControl>
) {

    /** What only the screen can do. */
    interface Host {

        /** Asks for the finger or the password. False when the user did not confirm. */
        suspend fun confirmIdentity(): Boolean
        fun open(screen: String)
        fun requestPermission(index: Int)
        fun requestNotificationAccess()
        fun turnBluetoothOn()

        /** A sound of the phone, or null when the user chose none. */
        suspend fun pickSound(): AlertSound?
        fun setTheme()

        /** Loads the page again, in the look that was just chosen. */
        fun showDesign()

        /** A picture of the phone, made small, as a `data:` address. Null when the user chose none, or it cannot be read. */
        suspend fun pickPicture(): String?

        /** The files the user chose, with their names. */
        suspend fun pickFiles(): List<PickedFile>

        /** Gives a file to another app that the user picks. */
        suspend fun share(name: String, content: String)

        /** Shows the report, with a button that makes a PDF of it. */
        fun showReport(report: String)

        /** The button of a message whose answer is another screen. */
        fun followMessage(id: NotificationId)
    }

    /** [pages]: the text of a PDF, page by page. Null for another file. */
    class PickedFile(val name: String, val content: ByteArray, val pages: List<String>?)

    /** What the calculator said last, to keep it with the dose that comes of it. */
    private class Calculated(val at: Long, val carbs: Int, val byPod: Boolean, val total: Double, val meal: Double, val correction: Double, val active: Double)

    @Volatile private var calculated: Calculated? = null
    private val pod = podControls.firstOrNull()
    private val job = MutableStateFlow<PodJob?>(null)
    private val refresh = MutableStateFlow(0)

    /** A dose that waits for the user. The dose that is given is this one, never a number from the page. */
    private class Prepared(val id: Long, val at: Long, val insulin: Double, val byPod: Boolean, val action: BatchAction.Bolus, val parts: List<Double>)

    @Volatile private var prepared: Prepared? = null
    @Volatile private var monthsKept = 0L

    /** The page as text, now and after each change. */
    @OptIn(FlowPreview::class)
    fun states(): Flow<String> = merge(
        flow { while (true) { emit(Unit); delay(TICK_MS) } },
        persistenceLayer.observeAnyChange().map { },
        rxBus.toFlow(EventAutosensCalculationFinished::class).map { },
        rxBus.toFlow(EventRefreshOverview::class).map { },
        rxBus.toFlow(EventAPSCalculationFinished::class).map { },
        rxBus.toFlow(EventPumpStatusChanged::class).map { },
        rxBus.toFlow(EventQueueChanged::class).map { },
        rxBus.toFlow(EventLoopUpdateGui::class).map { },
        bolusProgressData.state.map { }, splitDose.plan.map { }, notificationManager.notifications.map { }, alerts.choices.map { }, alerts.pauses.map { }, alerts.sounds.map { }, alerts.signals.map { }, alerts.night.map { },
        profileRepository.revision.map { }, job.map { }, refresh.map { }, sources.bluetoothChanges(), alarmReach.changes()
    ).onStart { aapsLogger.quietly("first values") { takeControllerLimits(); alertSettings.takeNewDefaults(ownSounds.all()) }; keepMonths() }.sample(PACE_MS.milliseconds).conflate().mapNotNull { aapsLogger.quietly("state") { WebUiRules.validJson(state.build(job.value).toString()) } }

    private fun changed() { refresh.value++ }

    /** The database forgets after six months, and the report shows a year. Once a day is enough. */
    private fun keepMonths() {
        val now = dateUtil.now()
        if (now - monthsKept < T.days(1).msecs()) return
        monthsKept = now
        appScope.launch(Dispatchers.Default) {
            delay(MONTHS_WAIT_MS)
            aapsLogger.quietly("months of the report") { reports.keepMonths() }
        }
    }

    suspend fun call(method: String, arguments: String, host: Host): String = withContext(Dispatchers.Default) {
        try {
            val a = Json.parseToJsonElement(arguments).jsonObject
            aapsLogger.debug(LTag.UI, "Home page: $method")
            run(method, a, host).toString()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            aapsLogger.error(LTag.UI, "Home page: $method failed", e)
            no("Noe gikk galt i appen. Prøv igjen.").toString()
        } finally {
            changed()
            // It may have been the last task of a goal
            if (method in GOAL_TASKS) appScope.launch { objectiveProgress.look() }
        }
    }

    private suspend fun run(method: String, a: JsonObject, host: Host): JsonObject = when (method) {
        "calc"     -> calculate(a)
        "prepare"  -> prepare(a)
        "commit"   -> commit(a.getValue("id").jsonPrimitive.long, host)
        "discard"  -> { executor.discard(a.getValue("id").jsonPrimitive.long); prepared = null; ok() }
        "stopp"    -> stopDose()
        "fortsett" -> { splitDose.resume(); ok() }
        "oppdater" -> readPump()
        "modus"    -> mode(a)
        "behov"    -> apply(BatchAction.ProfileSwitch(percentage = a.int("p"), timeShiftHours = 0, durationMinutes = a.int("t")), Sources.ProfileSwitchDialog)
            .counts(BooleanNonKey.ObjectivesProfileSwitchUsed) { a.int("p") == 90 && a.int("t") == 10 }

        "maal"     -> target(a)
        "basal"    -> temporaryBasal(a, host)
        "aktivt"   -> active()
        "smb"      -> { useOwnSettings(); preferences.put(BooleanKey.ApsUseSmb, a.getValue("v").jsonPrimitive.boolean); ok() }
        "godta"    -> acceptSuggestion(host)
        // The page shows the last calculation and the reason for it, as the Loop screen of AAPS does
        "beregning" -> { preferences.put(BooleanNonKey.ObjectivesLoopUsed, true); ok() }
        "autosens" -> { useOwnSettings(); preferences.put(BooleanKey.ApsUseAutosens, a.getValue("v").jsonPrimitive.boolean); ok() }
        "profil"   -> saveProfile(a, host)
        "grense"   -> saveLimit(a, host)
        "insulin"  -> insulin(a.text("n"), host)
        "add"      -> add(a)
        "edit"     -> edit(a)
        "del"      -> delete(a.text("i"))
        "slettdata" -> forgetTestData()
        "sensor"   -> apply(BatchAction.TherapyEvent(TE.Type.SENSOR_CHANGE, dateUtil.now() - T.mins(a.int("m").toLong()).msecs(), source = Sources.SensorInsert), Sources.SensorInsert)
        "pod"      -> pod(a)
        "foods"    -> foods(a)
        "mattlag"  -> saveFood(a)
        "rapport"  -> report(a, host)
        "stats"    -> stats(a.int("d"))
        "monster"  -> if (a.int("d") in STATISTICS) reports.patterns(a.int("d"), homePrefs.shownLow, homePrefs.shownHigh) else no("Ukjent periode.")
        "endringer" -> reports.changes(homePrefs.shownLow, homePrefs.shownHigh)
        "treff"    -> forecastHits()
        "kilde"    -> chooseSource(a.text("v"))
        "byttsensor" -> switchToSecondSensor()
        "share"    -> share(a)
        "lyd"      -> { alertSettings.setQuickChoice(a.text("v")); ok() }
        "dnd"      -> { useOwnSettings(); preferences.put(BooleanKey.AlertOverrideDoNotDisturb, a.getValue("v").jsonPrimitive.boolean); ok() }
        "altstille" -> silenceEverything(a.int("t"), a.text("d"))
        "podvakt"  -> {
            val on = a.getValue("v").jsonPrimitive.boolean
            if (a.text("k") == "for") homePrefs.stopBeforeAlarm = on else homePrefs.stopTone = on
            podGuard.checkSoon()
            ok()
        }

        "pip"      -> PodBeep.entries.firstOrNull { it.name == a.text("k") }?.let { pod?.setBeep(it, a.getValue("v").jsonPrimitive.boolean); ok() } ?: no("Ukjent lyd.")
        "delvalg"  -> {
            homePrefs.splitDoses = a.getValue("on").jsonPrimitive.boolean
            homePrefs.splitPart = a.getValue("e").jsonPrimitive.double.coerceIn(SPLIT_PART)
            homePrefs.splitPause = a.getValue("m").jsonPrimitive.double.coerceIn(SPLIT_PAUSE.first.toDouble(), SPLIT_PAUSE.last.toDouble())
            ok()
        }

        "revers"   -> { homePrefs.reverseCorrection = a.getValue("v").jsonPrimitive.boolean; ok() }
        "varsel"   -> saveAlert(a)
        "tone"     -> {
            val chosen = if (a.text("v") == "telefon") host.pickSound() else soundOf(a.text("v"))
            chosen?.let { alertSettings.setSound(a.ids(), it) }
            ok()
        }

        "hor"      -> hear(a.text("v"))

        "lydfiler" -> takeSounds(host)
        "lydbort"  -> { alertSettings.forget(a.text("v")); ownSounds.remove(a.text("v")); ok() }
        "prov"     -> { ownSounds.endPreview(); if (alertSettings.tryOut(a.text("id"))) ok() else no("Et varsel ringer nå. Prøv igjen etterpå.") }
        "natt"     -> { alertSettings.setNight(a.getValue("on").jsonPrimitive.boolean, a.int("f"), a.int("t")); ok() }
        "nattvalg" -> { alertSettings.setNightChoice(a.text("id"), AlertChoice.entries.firstOrNull { it.name == a.text("c") }); ok() }
        "nullvarsel" -> { alertSettings.reset(ownSounds.all()); ok() }
        "varslene" -> { alertSettings.saveAll(a.ids(), AlertChoice.valueOf(a.text("c")), signalOf(a)); ok() }
        "melding"  -> message(a.text("i"), a.int("j"), host)
        "tema"     -> { useOwnSettings(); preferences.put(StringKey.GeneralDarkMode, a.text("v")); host.setTheme(); ok() }
        "design"   -> HomeDesign.of(a.text("v"))?.let { design -> (homePrefs.design.page != design.page).also { homePrefs.design = design }.let { if (it) host.showDesign() }; ok() } ?: no("Ukjent design.")
        "prognose" -> { homePrefs.forecast = a.getValue("v").jsonPrimitive.boolean; appScope.launch { forecast.calculate(); changed() }; ok() }
        "omraade"  -> {
            val low = a.getValue("lo").jsonPrimitive.double
            val high = a.getValue("hi").jsonPrimitive.double
            if (low !in WebUiPrefs.SHOWN_LOW) no("Nedre grense må være mellom 3,9 og 6,0.")
            else if (high !in WebUiPrefs.SHOWN_HIGH) no("Øvre grense må være mellom 7,0 og 15,0.")
            else { homePrefs.showRange(low, high); panel.updateSoon(); ok() }
        }

        "bilde"    -> host.pickPicture().let { picture -> buildJsonObject { put("ok", picture != null); put("v", picture.orEmpty()) } }
        "bilder"   -> pictures(a["b"] as? JsonObject)
        "ikon"     -> AppIcon.entries.firstOrNull { it.name == a.text("v") }?.let { iconSwitcher.choose(it); ok() } ?: no("Ukjent ikon.")
        "panel"    -> togglePanel(a.text("k"))
        "laas"     -> lock(a.text("v"), host)
        "kopi"     -> backup(a.text("p"))
        "kopiut"   -> shareBackup(host)
        "kalibrer" -> calibrate(a.getValue("a").jsonPrimitive.double)
        "bil"      -> {
            val on = a.getValue("v").jsonPrimitive.boolean
            if (a.text("k") == "hold") homePrefs.carHold = on else homePrefs.carTile = on
            carTile.choicesChanged()
            ok()
        }

        "apne"     -> { withContext(Dispatchers.Main) { host.open(a.text("v")) }; ok() }
        "tillat"   -> { withContext(Dispatchers.Main) { if (a["v"]?.jsonPrimitive?.contentOrNull == "bt") host.turnBluetoothOn() else a["v"]?.jsonPrimitive?.intOrNull?.let { host.requestPermission(it) } ?: host.requestNotificationAccess() }; ok() }
        else       -> no("Ukjent valg: $method")
    }

    // region dose

    private suspend fun calculate(a: JsonObject): JsonObject {
        val profile = profileFunction.getProfile() ?: return no("Ingen aktiv dosering. Velg en profil først.")
        val now = dateUtil.now()
        partsToCome()?.let { return no(it) }
        if (usesOldReading(a, now)) return no(OLD_READING)
        val bg = a["bg"]?.jsonPrimitive?.doubleOrNull
        val bySyringe = a.text("way") != POD
        if (bg != null && bg < homePrefs.lowestForDose - ROUNDING) return no("Blodsukkeret er under ${WebUiText.number(homePrefs.lowestForDose, 1)} mmol/L. Behandle det før du beregner en dose.")
        val target = persistenceLayer.getTemporaryTargetActiveAt(now)
        // A higher target for exercise makes the dose smaller. A lower one never makes it bigger here.
        val useTarget = target != null && target.lowTarget > profile.getTargetLowMgdl()
        val targetInForce = if (useTarget) target.lowTarget else profile.getTargetLowMgdl()
        val percent = a.int("pst")
        // Without the reverse correction a glucose under the target leaves the dose for the meal as it is
        val correct = bg != null && (homePrefs.reverseCorrection || bg * Constants.MMOLL_TO_MGDL >= targetInForce)
        val wizard = bolusWizard().doCalc(
            profile = profile, profileName = profileFunction.getProfileName(), tempTarget = target, carbs = a.int("g"), cob = 0.0,
            bg = bg?.let { if (profileUtil.units == GlucoseUnit.MGDL) it * Constants.MMOLL_TO_MGDL else it } ?: 0.0,
            correction = 0.0, percentageCorrection = percent, useBg = correct, useCob = false, includeBolusIOB = true,
            includeBasalIOB = a.getValue("basalIob").jsonPrimitive.boolean, useSuperBolus = false,
            useTT = useTarget, useTrend = false, useAlarm = false
        )
        val dose = if (bySyringe) WebUiRules.downToStep(wizard.calculatedTotalInsulin, homePrefs.penStep) else wizard.insulinAfterConstraints
        calculated = Calculated(
            now, a.int("g"), !bySyringe, WebUiRules.round2(dose), WebUiRules.round2(wizard.insulinFromCarbs * percent / 100), WebUiRules.round2(wizard.insulinFromBG * percent / 100),
            WebUiRules.round2(wizard.insulinFromBolusIOB + wizard.insulinFromBasalIOB)
        )
        return buildJsonObject {
            put("ok", true)
            put("sum", WebUiRules.round2(dose))
            // The dose without the limits, so the page can say that a limit made it smaller
            put("before", WebUiRules.round2(wizard.calculatedTotalInsulin))
            putJsonArray("lines") {
                fun line(text: String, units: Double) = addJsonArray { add(text); add(WebUiRules.round2(units)) }
                // The three parts add up to the dose, so the share the user chose is in them. It does not change the active insulin
                line("Måltid, ${a.int("g")} g", wizard.insulinFromCarbs * percent / 100)
                line(if (bg == null) "Korreksjon, uten blodsukker" else "Korreksjon for ${WebUiText.number(bg, 1)} mmol/L", wizard.insulinFromBG * percent / 100)
                line("Korreksjon for aktivt insulin", -wizard.insulinFromBolusIOB - wizard.insulinFromBasalIOB)
            }
        }
    }

    private suspend fun prepare(a: JsonObject): JsonObject {
        val byPod = a.text("way") == POD
        val insulin = WebUiRules.round2(a.getValue("e").jsonPrimitive.double)
        val now = dateUtil.now()
        partsToCome()?.let { return no(it) }
        if (usesOldReading(a, now)) return no(OLD_READING)
        // The pod is stopped with a little left in it, so a dose must not take that
        val left = pod?.info()?.reservoir?.takeIf { byPod && homePrefs.stopBeforeAlarm }?.let { WebUiRules.round2(it - WebUiRules.POD_LAST_UNITS) }
        if (left != null && insulin > left) return no("Podden kan gi høyst ${WebUiText.number(maxOf(0.0, left), 2)} E før den stoppes. Bytt pod eller velg sprøyte.")
        val eatIn = a.int("spis")
        val carbs = a.int("g")
        val later = a.int("sen")
        val recordOnly = !byPod && insulin > 0.0
        val action = BatchAction.Bolus(
            insulin = insulin, carbs = carbs, carbsTimeOffsetMinutes = eatIn, carbsDurationHours = 0, recordOnly = recordOnly, notes = a.text("note"),
            timestamp = now - T.mins(if (recordOnly) a.int("tid").toLong() else 0L).msecs(),
            iCfg = if (recordOnly) profileFunction.getRunningOrRequestedICfg() ?: return no("Insulintypen er ukjent. Velg insulin under Innstillinger.") else null,
            eCarbsGrams = later, eCarbsDelayMinutes = if (later > 0) eatIn else 0, eCarbsDurationHours = if (later > 0) a.int("ov") else 0,
            alarm = eatIn > 0 && carbs > 0
        )
        return when (val result = executor.prepareBatch(listOf(action))) {
            is MasterActionExecutor.PrepareResult.Preview -> {
                // A record is stored as the user gave it. A dose for the pod is what is left after all limits.
                val units = if (recordOnly) insulin else result.insulin
                // Never more than the user saw
                if (units > insulin + ROUNDING) {
                    executor.discard(result.bolusId)
                    return no("Dosen kunne ikke kontrolleres. Prøv igjen.")
                }
                val parts = if (byPod && a["del"]?.jsonPrimitive?.booleanOrNull == true) WebUiRules.split(units, homePrefs.splitPart) else listOf(units)
                if (parts.size > 1) {
                    val problem = when {
                        !splitDose.isAllowed()                                -> "En dose kan ikke deles når appen styrer insulinet selv."
                        parts.size > MOST_PARTS                               -> "Dosen blir i ${parts.size} deler. Velg større deler, høyst $MOST_PARTS."
                        pod?.info()?.reservoir?.let { units > it } == true    -> "Det er ikke nok insulin i podden til hele dosen."
                        else                                                  -> null
                    }
                    if (problem != null) {
                        executor.discard(result.bolusId)
                        return no(problem)
                    }
                }
                prepared = Prepared(result.bolusId, now, units, byPod, action, parts)
                buildJsonObject { put("ok", true); put("id", result.bolusId); put("e", WebUiRules.round2(units)); putJsonArray("d") { if (parts.size > 1) parts.forEach { add(it) } } }
            }

            is MasterActionExecutor.PrepareResult.Error   -> no(result.message)
            MasterActionExecutor.PrepareResult.NoAction   -> no("Det er ingenting å gi eller logge.")
        }
    }

    /** The page checks the age too. This is the check that counts. */
    private suspend fun usesOldReading(a: JsonObject, now: Long): Boolean {
        if (a["sensor"]?.jsonPrimitive?.booleanOrNull != true) return false
        val newest = persistenceLayer.getLastGlucoseValue() ?: return true
        return WebUiRules.age(newest.timestamp, now) == WebUiRules.Age.OLD
    }

    /** The insulin still to come is not in the active insulin, so no other dose is worked out or given before that is over. */
    private fun partsToCome(): String? =
        splitDose.plan.value?.let { "En delt dose er i gang. ${WebUiText.number(it.total - it.given, 2)} E gjenstår. Vent til den er ferdig, eller stopp den." }

    private fun stopDose(): JsonObject {
        splitDose.stop()
        commandQueue.cancelAllBoluses(null)
        val asked = homePrefs.askedDoses
        asked.lastOrNull()?.takeIf { dateUtil.now() - it.at < STOP_BELONGS_MS }?.let { homePrefs.askedDoses = asked.dropLast(1) + it.copy(stopped = true) }
        return ok()
    }

    private suspend fun commit(id: Long, host: Host): JsonObject {
        val dose = prepared?.takeIf { it.id == id } ?: return gone()
        if (dose.byPod && dose.insulin > 0.0 && homePrefs.doseLock.applies(dose.insulin) && !host.confirmIdentity())
            return buildJsonObject { put("ok", false); put("retry", true); put("msg", "Dosen ble ikke bekreftet.") }
        prepared = null
        // The glucose and the active insulin behind the dose are not those of now any more
        if (dateUtil.now() - dose.at > PREPARED_MS) {
            executor.discard(id)
            return gone()
        }
        if (dose.parts.size > 1) {
            // The whole dose was prepared only to check it against the limits. Each part is prepared when it is given
            executor.discard(id)
            return onAppScope { splitDose.start(dose.action, dose.parts, homePrefs.splitPause.roundToInt().coerceIn(SPLIT_PAUSE))?.let { no(it) } ?: ok() }
        }
        keepSuggestion(dose)
        if (dose.byPod && dose.insulin > 0.0) homePrefs.askedDoses += WebUiRules.Asked(dateUtil.now(), dose.insulin)
        // Its own scope: a page that closes must not cut the dose in two
        return onAppScope {
            var failure: String? = null
            when (executor.confirm(id, Sources.WizardDialog, onError = { failure = it.comment })) {
                MasterActionExecutor.ConfirmResult.NoPending  -> gone()
                MasterActionExecutor.ConfirmResult.Delivered  -> failure?.let { no(it) } ?: ok().also { if (dose.byPod && dose.insulin > 0.0) podReminder.dosed() }
                MasterActionExecutor.ConfirmResult.NotAllowed -> no("Dosen er ikke tillatt nå.")
                MasterActionExecutor.ConfirmResult.Cancelled  -> no(failure ?: "Dosen ble avbrutt. Ingenting er gitt.")
            }
        }
    }

    /** For the report only. In its own coroutine, so the dose never waits for it and no fault of it reaches the dose. */
    private fun keepSuggestion(dose: Prepared) {
        val from = calculated?.takeIf { it.byPod == dose.byPod && it.carbs == dose.action.carbs && dateUtil.now() - it.at < SUGGESTION_MS } ?: return
        if (dose.insulin <= 0.0) return
        val at = if (dose.byPod) dateUtil.now() else dose.action.timestamp
        appScope.launch { aapsLogger.quietly("suggestion") { reports.keep(GlookoExport.Suggestion(at, dose.insulin, from.total, from.meal, from.correction, from.active)) } }
    }

    private fun gone() = buildJsonObject { put("ok", false); put("gone", true); put("msg", "Dosen er for gammel. Se over den på nytt.") }

    /** Prepares and confirms [actions] in one step, for everything that is not a dose. */
    private suspend fun apply(action: BatchAction, source: Sources, more: List<BatchAction> = emptyList()): JsonObject =
        when (val result = executor.prepareBatch(listOf(action) + more)) {
            is MasterActionExecutor.PrepareResult.Error   -> no(result.message)
            MasterActionExecutor.PrepareResult.NoAction   -> no("Det var ingenting å endre.")
            is MasterActionExecutor.PrepareResult.Preview -> onAppScope {
                var failure: String? = null
                when (executor.confirm(result.bolusId, source, onError = { failure = it.comment })) {
                    MasterActionExecutor.ConfirmResult.Delivered -> failure?.let { no(it) } ?: ok()
                    else                                         -> no(failure ?: "Det gikk ikke. Prøv igjen.")
                }
            }
        }

    private suspend fun onAppScope(block: suspend () -> JsonObject): JsonObject {
        val done = CompletableDeferred<JsonObject>()
        appScope.launch {
            try {
                done.complete(block())
            } catch (e: Exception) {
                done.completeExceptionally(e)
            }
        }
        return done.await()
    }

    // endregion

    // region control of the insulin

    private suspend fun readPump(): JsonObject {
        rxBus.send(EventRefreshOverview("home page", now = true))
        if (pod?.info()?.active != true) return buildJsonObject { put("ok", true); put("msg", "Ingen aktiv pod") }
        // The status waits in the queue behind the dose, which can take 20 minutes. The dose tells the page how far it is
        if (bolusProgressData.state.value != null) return buildJsonObject { put("ok", true); put("msg", "Podden gir en dose. Den oppdateres etterpå.") }
        val result = withTimeoutOrNull(READ_LIMIT_MS.milliseconds) { commandQueue.readStatus("home page") } ?: return no("Podden har ikke svart ennå. Appen prøver videre.")
        return buildJsonObject { put("ok", result.success); put("msg", if (result.success) "Alt er oppdatert" else "Fikk ikke kontakt med podden") }
    }

    private suspend fun mode(a: JsonObject): JsonObject {
        val mode = RM.Mode.entries.firstOrNull { it.name == a.text("m") } ?: return no("Ukjent valg.")
        if (mode == RM.Mode.DISCONNECTED_PUMP && (bolusProgressData.state.value != null || splitDose.plan.value != null)) return no("Vent til dosen er gitt.")
        // The same terms as the screens of AAPS have
        return apply(BatchAction.RunningMode(mode, a.int("t")), Sources.LoopDialog)
            .counts(BooleanNonKey.ObjectivesDisconnectUsed) { mode == RM.Mode.DISCONNECTED_PUMP && a.int("t") >= 60 }
            .counts(BooleanNonKey.ObjectivesReconnectUsed) { mode == RM.Mode.RESUME }
    }

    private suspend fun target(a: JsonObject): JsonObject {
        if (a.containsKey("av")) return apply(BatchAction.TempTarget("Custom", 0.0, 0.0, 0, 0), Sources.TTDialog)
        val mgdl = a.getValue("v").jsonPrimitive.double * Constants.MMOLL_TO_MGDL
        val reason = TT.Reason.entries.firstOrNull { it.name == a.text("r") } ?: TT.Reason.CUSTOM
        return apply(BatchAction.TempTarget(reason.text, mgdl, mgdl, a.int("t"), 0), Sources.TTDialog)
            .counts(BooleanNonKey.ObjectivesTempTargetUsed) { a.int("t") == 10 }
    }

    /** An action that was really done counts for the learning goals of AAPS, as it does on its own screens. */
    private fun JsonObject.counts(key: BooleanNonKey, asAsked: () -> Boolean): JsonObject = also {
        if (it.getValue("ok").jsonPrimitive.boolean && asAsked()) preferences.put(key, true)
    }

    /** Another basal for some time, also none at all. The pod goes back to the program by itself. */
    private suspend fun temporaryBasal(a: JsonObject, host: Host): JsonObject {
        if (bolusProgressData.state.value != null) return no("Vent til dosen er gitt.")
        if (a.containsKey("av")) return apply(BatchAction.CancelTempBasal, Sources.TempBasalDialog)
        val rate = a.getValue("r").jsonPrimitive.double
        if (rate < 0.0) return no("Ukjent basal.")
        val normal = profileFunction.getProfile()?.getBasal() ?: return no("Ingen aktiv dosering. Velg en profil først.")
        if (rate > normal && homePrefs.doseLock != DoseLock.OFF && !host.confirmIdentity()) return no("Endringen ble ikke bekreftet.")
        return apply(BatchAction.TempBasal(WebUiRules.round2(rate), isPercent = false, durationMinutes = a.int("t").coerceIn(TEMP_BASAL_MINUTES)), Sources.TempBasalDialog)
    }

    /**
     * What is active now and when it is gone, if nothing more is given. The insulin follows the curve that the calculation
     * uses. The basal is the difference from the usual one, so it can be under zero.
     */
    private suspend fun active(): JsonObject {
        val profile = profileFunction.getProfile() ?: return no("Ingen aktiv dosering. Velg en profil først.")
        val now = dateUtil.now()
        val ahead = (0..(profile.iCfg.dia * 60 / ACTIVE_STEP_MINUTES).toInt() + 1).map { iobCobCalculator.calculateFromTreatmentsAndTemps(now + it * ACTIVE_STEP_MINUTES * 60_000L, profile) }
        fun JsonObjectBuilder.curve(key: String, values: List<Double>) = putJsonObject(key) {
            val gone = WebUiRules.stepsUntilGone(values, SHOWN_AS_ZERO)
            put("v", values.first())
            put("slutt", when (gone) { null -> now + values.size * ACTIVE_STEP_MINUTES * 60_000L; 0 -> 0L; else -> now + gone * ACTIVE_STEP_MINUTES * 60_000L })
            putJsonArray("p") { values.take((gone ?: values.size) + 1).forEach { add(WebUiRules.round2(it)) } }
        }
        val carbs = iobCobCalculator.getCobInfo("home page").displayCob
        val sensitivity = activePlugin.activeSensitivity
        val impact = preferences.get(if (sensitivity.isOref1) DoubleKey.ApsSmbMin5MinCarbsImpact else DoubleKey.ApsAmaMin5MinCarbsImpact)
        val slowest = impact * profile.getIc() / profile.getIsfMgdl("home page")
        return buildJsonObject {
            put("ok", true)
            put("t", now)
            curve("bolus", ahead.map { it.iob - it.basaliob })
            curve("basal", ahead.map { it.basaliob })
            // The slowest the calculation lets carbs go, so they are gone at the latest then
            put("karboSlutt", if (carbs == null || carbs < 0.5 || slowest <= 0.0) 0L else now + minOf(carbs / slowest * 5 * 60_000, sensitivity.maxAbsorptionHours() * 3_600_000).toLong())
        }
    }

    private suspend fun acceptSuggestion(host: Host): JsonObject {
        val shown = loop.lastRun?.lastAPSRun ?: return no("Forslaget er borte.")
        if (loop.lastRun?.constraintsProcessed?.isChangeRequested() != true) return no("Forslaget er borte.")
        if (homePrefs.doseLock == DoseLock.ALWAYS && !host.confirmIdentity()) return no("Forslaget ble ikke bekreftet.")
        // A new calculation came while the user confirmed: the user has not seen that one
        if (loop.lastRun?.lastAPSRun != shown) return no("Det kom et nytt forslag. Se over det først.")
        uel.log(Action.ACCEPTS_TEMP_BASAL, Sources.Overview)
        return onAppScope { loop.acceptChangeRequest()?.let { no(it) } ?: ok() }
    }

    private suspend fun saveProfile(a: JsonObject, host: Host): JsonObject {
        val stored = state.storedProfile() ?: return no("Fant ikke profilen som er i bruk.")
        val segments = a.getValue("s").jsonArray.map { WebUiRules.Segment(it.jsonArray[0].jsonPrimitive.int, it.jsonArray[1].jsonPrimitive.double) }
        val toProfile = if (stored.mgdl) Constants.MMOLL_TO_MGDL else 1.0
        val glucose = segments.map { it.copy(value = it.value * toProfile) }
        val after = when (a.text("k")) {
            "karbo" -> WebUiRules.blocks(segments)?.let { stored.copy(ic = it) }
            "korr"  -> WebUiRules.blocks(glucose)?.let { stored.copy(isf = it) }
            "mal"   -> WebUiRules.targetBlocks(glucose)?.let { stored.copy(target = it) }
            "basal" -> WebUiRules.blocks(segments)?.let { stored.copy(basal = it) }
            else    -> null
        } ?: return no("Verdiene er ikke gyldige.")
        if (profileRepository.validateStructured(after).isNotEmpty() || profileRepository.validatePumpCompatibility(after).isNotEmpty())
            return no("Verdien er utenfor det appen eller podden tillater.")
        if (homePrefs.doseLock != DoseLock.OFF && !host.confirmIdentity()) return no("Endringen ble ikke bekreftet.")
        val index = profileRepository.profiles.value.indexOfFirst { it.name == stored.name }
        profileRepository.replace(index, after).exceptionOrNull()?.let { return no(it.message ?: "Profilen ble ikke lagret.") }
        // The change of the insulin need that runs now goes on
        val now = dateUtil.now()
        val running = persistenceLayer.getProfileSwitchActiveAt(now)
        val left = running?.takeIf { it.duration > 0 }?.let { ((it.timestamp + it.duration - now) / 60_000L).toInt().coerceAtLeast(1) } ?: 0
        val result = apply(BatchAction.ProfileSwitch(running?.percentage ?: 100, 0, left, profileName = stored.name), Sources.ProfileSwitchDialog)
        return if (result.getValue("ok").jsonPrimitive.boolean) result else no("Lagret, men ikke tatt i bruk: ${result["msg"]?.jsonPrimitive?.contentOrNull}")
    }

    private suspend fun saveLimit(a: JsonObject, host: Host): JsonObject {
        val value = a.getValue("v").jsonPrimitive.double
        if (homePrefs.doseLock != DoseLock.OFF && !host.confirmIdentity()) return no("Endringen ble ikke bekreftet.")
        useOwnSettings()
        when (a.text("k")) {
            "maxbolus" -> preferences.put(DoubleKey.SafetyMaxBolus, value.coerceIn(DoubleKey.SafetyMaxBolus.min, DoubleKey.SafetyMaxBolus.max))
            "maxiob"   -> preferences.put(DoubleKey.ApsSmbMaxIob, value.coerceIn(DoubleKey.ApsSmbMaxIob.min, DoubleKey.ApsSmbMaxIob.max))
            "maxbasal" -> preferences.put(DoubleKey.ApsMaxBasal, value.coerceIn(DoubleKey.ApsMaxBasal.min, DoubleKey.ApsMaxBasal.max))
            "maxkarbo" -> preferences.put(IntKey.SafetyMaxCarbs, value.roundToInt().coerceIn(IntKey.SafetyMaxCarbs.min, IntKey.SafetyMaxCarbs.max))
            "stopp"    -> preferences.put(UnitDoubleKey.ApsLgsThreshold, (value * Constants.MMOLL_TO_MGDL).coerceIn(UnitDoubleKey.ApsLgsThreshold.minMgdl.toDouble(), UnitDoubleKey.ApsLgsThreshold.maxMgdl.toDouble()))
            "lavest"   -> homePrefs.lowestForDose = value.coerceIn(WebUiState.LOWEST_FOR_DOSE)
            "penn"     -> homePrefs.penStep = if (value >= 1.0) 1.0 else 0.5
            else       -> return no("Ukjent grense.")
        }
        return ok()
    }

    /**
     * In simple mode AAPS works out some settings itself and does not look at the stored ones. A value the user sets here
     * would then do nothing. So simple mode ends, and each setting keeps the value that was in force.
     */
    private fun useOwnSettings() {
        if (!preferences.simpleMode) return
        val inForce = preferences.getAllPreferenceKeys().filter { it.defaultedBySM }.mapNotNull { key ->
            when (key) {
                is BooleanPreferenceKey    -> preferences.get(key).let { value -> { preferences.put(key, value) } }
                is DoublePreferenceKey     -> preferences.get(key).let { value -> { preferences.put(key, value) } }
                is IntPreferenceKey        -> preferences.get(key).let { value -> { preferences.put(key, value) } }
                is UnitDoublePreferenceKey -> preferences.getRaw(key).let { value -> { preferences.put(key, value) } }
                is StringPreferenceKey     -> preferences.get(key).let { value -> { preferences.put(key, value) } }
                else                       -> null
            }
        }
        preferences.put(BooleanKey.GeneralSimpleMode, false)
        inForce.forEach { it() }
        aapsLogger.info(LTag.UI, "Simple mode is off. ${inForce.size} settings keep the value they had")
    }

    private suspend fun insulin(name: String, host: Host): JsonObject {
        val insulin = insulinManager.insulins.firstOrNull { it.insulinLabel == name } ?: return no("Insulinet finnes ikke lenger.")
        if (homePrefs.doseLock != DoseLock.OFF && !host.confirmIdentity()) return no("Endringen ble ikke bekreftet.")
        return apply(BatchAction.InsulinActivate(insulin.deepClone()), Sources.Insulin)
    }

    // endregion

    // region log

    private suspend fun add(a: JsonObject): JsonObject {
        val minutes = a.int("m")
        val time = dateUtil.now() - T.mins(minutes.toLong()).msecs()
        val amount = a.getValue("a").jsonPrimitive.double
        val note = a.text("x")
        return when (a.text("k")) {
            "sprøyte" -> {
                if (amount <= 0.0 || amount > MAX_RECORD_UNITS) return no("Skriv en dose mellom 0 og ${MAX_RECORD_UNITS.toInt()} E.")
                val insulin = profileFunction.getRunningOrRequestedICfg() ?: return no("Insulintypen er ukjent. Velg insulin under Innstillinger.")
                apply(BatchAction.Bolus(WebUiRules.round2(amount), 0, 0, 0, recordOnly = true, notes = note, timestamp = time, iCfg = insulin), Sources.InsulinDialog)
            }

            "mat"     -> apply(BatchAction.Bolus(0.0, amount.roundToInt(), -minutes, 0, recordOnly = false, notes = note, timestamp = dateUtil.now(), iCfg = null), Sources.CarbDialog)
            "måling"  -> {
                if (amount !in 1.0..33.3) return no("Skriv en måling mellom 1 og 33 mmol/L.")
                val mgdl = amount * Constants.MMOLL_TO_MGDL
                apply(BatchAction.TherapyEvent(TE.Type.FINGER_STICK_BG_VALUE, time, glucoseMgdl = mgdl, glucoseType = TE.MeterType.FINGER, source = Sources.BgCheck), Sources.BgCheck)
            }

            "trening" -> apply(BatchAction.TherapyEvent(TE.Type.EXERCISE, time, durationMinutes = amount.roundToInt(), note = note.ifEmpty { null }, source = Sources.Exercise), Sources.Exercise)
            "notat"   -> apply(BatchAction.TherapyEvent(TE.Type.NOTE, time, note = note, source = Sources.Note), Sources.Note)
            else      -> no("Ukjent type.")
        }
    }

    /** To the sensor in use, which keeps it. The driver checks the sensor again, and stores the finger prick itself. */
    private suspend fun calibrate(value: Double): JsonObject {
        val sensor = sources.plugin(WebUiSource.DIRECT)?.takeIf { sources.current() == WebUiSource.DIRECT } as? DexcomG7Home ?: return no("Velg «Direkte fra sensoren» som kilde først.")
        if (value !in SensorCalibration.RANGE) return no("Sensoren tar bare imot verdier mellom 2,3 og 22,2.")
        val facts = sensor.calibrationFacts()
        SensorCalibration.refusal(facts.refusal)?.let { return no(it) }
        if (facts.answer == "WAITING") return no("En verdi venter allerede på å bli sendt.")
        return apply(BatchAction.Calibration(value * Constants.MMOLL_TO_MGDL), Sources.BgCheck)
    }

    private suspend fun edit(a: JsonObject): JsonObject {
        val (type, id) = a.text("i").let { it.take(2) to (it.drop(2).toLongOrNull() ?: return no("Ukjent post.")) }
        val time = dateUtil.now() - T.mins(a.int("m").toLong()).msecs()
        val amount = a.getValue("a").jsonPrimitive.double
        when (type) {
            "bs" -> {
                val bolus = persistenceLayer.getBolusById(id) ?: return no("Posten finnes ikke lenger.")
                if (bolus.ids.pumpSerial != null) return no("En dose fra podden kan ikke endres.")
                if (amount <= 0.0 || amount > MAX_RECORD_UNITS) return no("Skriv en dose mellom 0 og ${MAX_RECORD_UNITS.toInt()} E.")
                persistenceLayer.insertOrUpdateBolus(bolus.copy(amount = WebUiRules.round2(amount), timestamp = sameMinute(bolus.timestamp, time)), Action.BOLUS, Sources.Treatments)
            }

            "ca" -> {
                val carbs = persistenceLayer.getCarbsById(id) ?: return no("Posten finnes ikke lenger.")
                if (amount !in 1.0..400.0) return no("Skriv mellom 1 og 400 g.")
                persistenceLayer.insertOrUpdateCarbs(carbs.copy(amount = amount.roundToInt().toDouble(), timestamp = sameMinute(carbs.timestamp, time), notes = if ("x" in a) a.text("x").ifEmpty { null } else carbs.notes), Action.CARBS, Sources.Treatments)
            }

            "te" -> {
                val event = persistenceLayer.getTherapyEventById(id) ?: return no("Posten finnes ikke lenger.")
                val moved = event.copy(timestamp = sameMinute(event.timestamp, time))
                persistenceLayer.insertOrUpdateTherapyEvent(
                    when (event.type) {
                        TE.Type.FINGER_STICK_BG_VALUE -> {
                            if (amount !in 1.0..33.3) return no("Skriv en måling mellom 1 og 33 mmol/L.")
                            moved.copy(glucose = if (event.glucoseUnit == GlucoseUnit.MGDL) amount * Constants.MMOLL_TO_MGDL else amount)
                        }

                        TE.Type.EXERCISE              -> moved.copy(duration = T.mins(amount.roundToInt().toLong()).msecs())
                        else                          -> moved
                    }
                )
            }

            else -> return no("Ukjent post.")
        }
        return ok()
    }

    /** The page knows whole minutes only. An unchanged time keeps its seconds. */
    private fun sameMinute(before: Long, after: Long): Long = if (abs(before - after) < 60_000L) before else after

    private suspend fun delete(id: String): JsonObject {
        val key = id.drop(2).toLongOrNull() ?: return no("Ukjent post.")
        val (kind, record) = when (id.take(2)) {
            "bs" -> BatchAction.Remove.Kind.BOLUS to persistenceLayer.getBolusById(key)?.also { if (it.ids.pumpSerial != null) return no("En dose fra podden kan ikke slettes.") }
            "ca" -> BatchAction.Remove.Kind.CARBS to persistenceLayer.getCarbsById(key)
            "te" -> BatchAction.Remove.Kind.THERAPY_EVENT to persistenceLayer.getTherapyEventById(key)
            "fd" -> BatchAction.Remove.Kind.FOOD to persistenceLayer.getFoods().firstOrNull { it.id == key }
            else -> return no("Ukjent post.")
        }
        val removal = BatchAction.Remove.of(kind, listOfNotNull<HasIDs>(record)) ?: return no("Posten finnes ikke lenger.")
        return apply(removal, Sources.Treatments)
    }

    // endregion

    /**
     * Takes the doses, carbs and temporary basals of a test out of the calculation. They stay in the database, marked as not
     * valid. Not while a pod is active: that pod may have given real insulin, and its driver still writes records.
     */
    private suspend fun forgetTestData(): JsonObject {
        if (pod?.info()?.let { it.active || it.step == PodStep.PRIMING || it.step == PodStep.PRIMED } == true) return no("Stopp podden først.")
        if (bolusProgressData.state.value != null || splitDose.plan.value != null || commandQueue.performing() != null) return no("Vent til podden er ferdig.")
        return onAppScope {
            val source = Sources.Treatments
            persistenceLayer.getBolusesFromTime(0, ascending = true).filter { it.isValid }.forEach { persistenceLayer.invalidateBolus(it.id, Action.BOLUS_REMOVED, source, listValues = emptyList()) }
            persistenceLayer.getCarbsFromTimeNotExpanded(0, ascending = true).filter { it.isValid }.forEach { persistenceLayer.invalidateCarbs(it.id, Action.CARBS_REMOVED, source, listValues = emptyList()) }
            persistenceLayer.getTemporaryBasalsStartingFromTime(0, ascending = true).filter { it.isValid }.forEach { persistenceLayer.invalidateTemporaryBasal(it.id, Action.TEMP_BASAL_REMOVED, source, listValues = emptyList()) }
            persistenceLayer.getExtendedBolusesStartingFromTime(0, ascending = true).filter { it.isValid }.forEach { persistenceLayer.invalidateExtendedBolus(it.id, Action.EXTENDED_BOLUS_REMOVED, source, listValues = emptyList()) }
            homePrefs.askedDoses = emptyList()
            state.forgetOldBasal()
            forecast.forget()
            ok()
        }
    }

    // region pod

    private suspend fun pod(a: JsonObject): JsonObject {
        val control = pod?.takeIf { it.inUse() } ?: return no("Omnipod 5 er ikke valgt som pumpe.")
        a["site"]?.jsonPrimitive?.contentOrNull?.let { homePrefs.podSite = it }
        when (a.text("do")) {
            "sted"       -> Unit
            "sett"       -> if (job.value?.state != RUNNING) job.value = null
            "discard"    -> {
                if (job.value?.state == RUNNING) return no("Vent til podden har svart.")
                control.discard()
                job.value = null
            }

            "init"       -> {
                if (!control.info().hasCertificate) return no("Pod-sertifikatet mangler. Legg det inn under Pod.")
                homePrefs.podSite = null
                return start("init") { control.prepare() }
            }

            "cannula"    -> return start("cannula") {
                control.insertCannula().also { result ->
                    if (result.success) TE.Location.entries.firstOrNull { it.name == homePrefs.podSite }?.let { control.saveSite(it) }
                }
            }

            "deactivate" -> return start("deactivate") { control.deactivate() }
            "beep", "silence", "resume" -> return podAnswer(a.text("do"), control)
            else         -> return no("Ukjent valg.")
        }
        return ok()
    }

    private suspend fun podAnswer(what: String, control: PodControl): JsonObject = onAppScope {
        val result = when (what) {
            "beep"    -> control.beep()
            "silence" -> control.silenceAlerts()
            else      -> control.resume()
        }
        if (result.success) ok() else no("Fikk ikke kontakt med podden.")
    }

    /** One step at a time, in the scope of the app: the screen can close while the pod works. */
    @Synchronized
    private fun start(kind: String, step: suspend () -> PodResult): JsonObject {
        if (job.value?.state == RUNNING) return no("Podden jobber fortsatt med forrige steg.")
        val started = dateUtil.now()
        job.value = PodJob(kind, RUNNING, started)
        appScope.launch {
            job.value = try {
                val result = step()
                PodJob(kind, if (result.success) "ok" else "err", started, WebUiRules.podError(result.message))
            } catch (e: Exception) {
                aapsLogger.error(LTag.PUMP, "Pod step $kind failed", e)
                PodJob(kind, "err", started, WebUiRules.podError(e.message.orEmpty()))
            }
        }
        return ok()
    }

    // endregion

    // region the report for the clinic

    private suspend fun report(a: JsonObject, host: Host): JsonObject = when (a.text("do")) {
        "status" -> reportStatus()
        "hent"   -> importGlooko(host)
        "slett"  -> { reports.forgetImported(); reportStatus() }
        "lag"    -> {
            val days = a.int("dager").toLong().takeIf { it in Reports.PERIODS } ?: Reports.DAYS
            val target = state.storedProfile()?.let { stored -> WebUiRules.targetSegments(stored.target).firstOrNull()?.value?.let { if (stored.mgdl) it * Constants.MGDL_TO_MMOLL else it } } ?: DEFAULT_TARGET
            val report = reports.build(homePrefs.reportName, homePrefs.reportBorn, reportSettings(), WebUiRules.round1(target), days)
            if (report.getValue("cgm").jsonArray.isEmpty()) no("Det finnes ingen blodsukkerverdier for denne perioden.")
            else { withContext(Dispatchers.Main) { host.showReport(WebUiRules.validJson(report.toString())) }; ok() }
        }

        else     -> no("Ukjent valg.")
    }

    private suspend fun reportStatus(): JsonObject {
        val glooko = reports.imported()
        return ok {
            put("person", homePrefs.reportName.isNotBlank() && homePrefs.reportBorn.isNotBlank())
            putJsonArray("glooko") { glooko.periods.forEach { addJsonObject { put("fra", it.from); put("til", it.to - 1) } } }
            put("forslag", glooko.suggestions.size)
        }
    }

    private suspend fun importGlooko(host: Host): JsonObject {
        val files = host.pickFiles().ifEmpty { return reportStatus() }
        val zone = ZoneId.systemDefault()
        return try {
            val (printed, exported) = files.partition { it.pages != null }
            val texts = exported.flatMap { GlookoExport.unpack(it.name, it.content) }
            val suggestions = printed.flatMap { GlookoExport.readPdf(it.pages.orEmpty(), zone) }
            GlookoExport.nameIn(texts)?.let { homePrefs.reportName = it }
            printed.firstNotNullOfOrNull { GlookoExport.bornIn(it.pages.orEmpty()) }?.let { homePrefs.reportBorn = it }
            if (texts.isEmpty() && suggestions.isEmpty()) return no("Fant ingen data fra Glooko i filen. Velg zip-filen fra «Eksporter», og gjerne PDF-rapporten i tillegg.")
            var data = GlookoExport.Data(suggestions = suggestions)
            if (texts.isNotEmpty()) data += GlookoExport.readCsv(texts, zone)
            reports.add(data)
            forecast.learnSoon()
            reportStatus()
        } catch (e: GlookoExport.NotReadable) {
            no(e.message.orEmpty())
        }
    }

    private suspend fun reportSettings(): List<Pair<String, List<Pair<String, String>>>> {
        val stored = state.storedProfile() ?: return emptyList()
        val factor = if (stored.mgdl) Constants.MGDL_TO_MMOLL else 1.0
        fun rows(list: List<WebUiRules.Segment>, unit: String, scale: Double = 1.0, decimals: Int = 1) =
            list.map { "%02d:%02d".format(Locale.ENGLISH, it.fromMinute / 60, it.fromMinute % 60) to "%.${decimals}f %s".format(Locale.ENGLISH, it.value * scale, unit) }

        val basal = WebUiRules.segments(stored.basal)
        val total = basal.mapIndexed { i, part -> part.value * ((basal.getOrNull(i + 1)?.fromMinute ?: (24 * 60)) - part.fromMinute) / 60 }.sum()
        val insulin = profileFunction.getProfile()?.iCfg ?: insulinManager.insulins.firstOrNull()
        return listOf(
            "General" to listOfNotNull("Pump" to "Omnipod 5", "CGM" to "Dexcom G7", "Controlled by" to "AndroidAPS", insulin?.let { "Insulin" to it.insulinLabel }, insulin?.let { "Duration of insulin action" to "%.1f h".format(Locale.ENGLISH, it.dia) }),
            "Bolus" to listOf(
                "Max Bolus" to "%.1f U".format(Locale.ENGLISH, preferences.get(DoubleKey.SafetyMaxBolus)), "Min BG for Bolus Calc" to "%.1f mmol/L".format(Locale.ENGLISH, homePrefs.lowestForDose),
                "Reverse Correction" to if (homePrefs.reverseCorrection) "ON" else "OFF"
            ),
            "Basal" to rows(basal, "U/h", decimals = 2) + listOf("Total" to "%.2f U".format(Locale.ENGLISH, total), "Max Basal Rate" to "%.1f U/h".format(Locale.ENGLISH, preferences.get(DoubleKey.ApsMaxBasal))),
            "Insulin to Carb Ratio" to rows(WebUiRules.segments(stored.ic), "g/U"),
            "Sensitivity (ISF, correction)" to rows(WebUiRules.segments(stored.isf), "mmol/L", factor),
            "BG Target" to rows(WebUiRules.targetSegments(stored.target), "mmol/L", factor)
        )
    }

    // endregion

    // region food and numbers

    private suspend fun saveFood(a: JsonObject): JsonObject {
        fun number(key: String) = a[key]?.jsonPrimitive?.doubleOrNull
        val food = OwnFood(a.text("n"), a.text("u"), number("per"), number("k"), number("w"), number("pk"), number("pn"))
        food.problem()?.let { return no(it) }
        val id = a.text("i").toLongOrNull()
        val changed = id?.let { key -> persistenceLayer.getFoods().firstOrNull { it.id == key && it.isValid } ?: return no("Matvaren finnes ikke lenger.") }
        return apply(food.toAction(changed), Sources.Food)
    }

    private fun foods(a: JsonObject): JsonObject {
        val table = foodTable.table
        if (table == null && !foodTable.failed || a["igjen"] != null) appScope.launch { aapsLogger.quietly("food table") { foodTable.load() }; changed() }
        val text = a.text("q")
        return buildJsonObject {
            put("ok", true)
            put("q", text)
            put("loading", table == null && !foodTable.failed)
            put("err", table == null && foodTable.failed)
            putJsonArray("groups") {
                addJsonArray { add(CommonFoods.GROUP); add("Vanlig mat") }
                table?.groups.orEmpty().forEach { (id, name) -> addJsonArray { add(id); add(name) } }
            }
            putJsonArray("list") {
                foodTable.find(text, a.text("cat"), FOODS_SHOWN).forEach { food ->
                    addJsonObject {
                        put("id", food.id)
                        put("n", food.name)
                        put("k", food.carbsPer100)
                        putJsonArray("p") { food.portions.forEach { portion -> addJsonArray { add(portion.name); add(portion.grams) } } }
                    }
                }
            }
        }
    }

    /** How far off the forecast was, for 30 and 60 minutes ahead. */
    private fun forecastHits(): JsonObject = buildJsonObject {
        put("ok", true)
        putJsonArray("r") {
            listOf(6, 12).forEach { step ->
                addJsonObject {
                    put("m", step * 5)
                    forecast.hits(step)?.let { put("b", it.width); put("s", it.lean) }
                    forecast.hitsOfStill(step)?.let { put("u", it.width) }
                }
            }
        }
    }

    private suspend fun stats(days: Int): JsonObject =
        if (days in STATISTICS) reports.statistics(days, homePrefs.shownLow, homePrefs.shownHigh) else no("Ukjent periode.")

    // endregion

    // region app

    /** The pre-soak sensor takes over. The plugin checks again if it may, and its answer is what the user reads. */
    private suspend fun switchToSecondSensor(): JsonObject {
        val source = sources.plugin(WebUiSource.DIRECT)
        val plugin = source as? CgmSecondSensorSwitch ?: return no("Kilden er ikke med i denne utgaven.")
        val early = (source as? CgmDriver)?.sensorState?.value?.secondSensor?.switchOffer == CgmSecondSensor.SwitchOffer.EARLY
        return onAppScope {
            val result = plugin.promoteStagingToProduction(allowEarly = early)
            val text = plugin.switchResultText(result)
            if (result == PromotionResult.Ok) buildJsonObject { put("ok", true); put("msg", text) } else no(text)
        }
    }

    private suspend fun chooseSource(key: String): JsonObject {
        val source = WebUiSource.entries.firstOrNull { it.key == key } ?: return no("Ukjent kilde.")
        return if (withContext(Dispatchers.Main) { sources.choose(source) }) ok() else no("Kilden er ikke med i denne utgaven.")
    }

    private fun share(a: JsonObject): JsonObject {
        val plugin = sources.plugin(WebUiSource.ACCOUNT) as? DexcomSharePlugin ?: return no("Kilden er ikke med i denne utgaven.")
        return if (plugin.signIn(a.text("u"), a.text("p"), ShareRegion.fromName(a.text("r")))) ok() else no("Telefonen kunne ikke lagre passordet kryptert.")
    }

    private fun silenceEverything(hours: Int, what: String): JsonObject {
        val ofPod = what != "tlf"
        alertSettings.silenceEverything(hours, dateUtil.now(), phone = what != POD, ofPod = ofPod)
        // A pod that beeps now goes on until it is told to stop
        val beeping = pod?.takeIf { ofPod && hours != 0 && it.inUse() }?.takeIf { it.info().let { info -> info.active && info.hasActiveAlerts } }
        if (beeping != null) appScope.launch { aapsLogger.quietly("silence the pod") { beeping.silenceAlerts() } }
        return ok()
    }

    /**
     * Once: the largest bolus and basal the Omnipod 5 controller allows, in place of the low first values of AAPS. The user
     * asked for the same range in both. The limit of the loop, the most active insulin, stays.
     */
    private fun takeControllerLimits() {
        if (homePrefs.controllerLimitsTaken) return
        useOwnSettings()
        preferences.put(DoubleKey.SafetyMaxBolus, CONTROLLER_MAX_BOLUS)
        preferences.put(DoubleKey.ApsMaxBasal, CONTROLLER_MAX_BASAL)
        homePrefs.controllerLimitsTaken = true
        aapsLogger.info(LTag.UI, "The limits are now $CONTROLLER_MAX_BOLUS U for a bolus and $CONTROLLER_MAX_BASAL U/h for the basal")
    }

    private fun saveAlert(a: JsonObject): JsonObject {
        useOwnSettings()
        val choice = AlertChoice.entries.firstOrNull { it.name == a.text("c") }
        val saved = alertSettings.save(a.text("id"), choice, a["v"]?.jsonPrimitive?.doubleOrNull, a["d"]?.jsonPrimitive?.intOrNull, signalOf(a))
        return if (saved) ok() else no("Varselet finnes ikke lenger.")
    }

    /** How an alert rings, as the page sends it, or null when it did not send it. */
    private fun signalOf(a: JsonObject): AlertSignal? {
        val vibration = AlertVibration.entries.firstOrNull { it.name == a["rv"]?.jsonPrimitive?.contentOrNull } ?: return null
        return AlertSignal(a.int("rs").coerceIn(0, 120), a.int("rg").coerceIn(0, 120), a.int("rp").coerceIn(0, 240), vibration, a["rf"]?.jsonPrimitive?.intOrNull?.coerceIn(0, 30) ?: 0)
    }

    private fun JsonObject.ids(): List<String> = getValue("ids").jsonArray.map { it.jsonPrimitive.content }

    /** A sound by its name in the app, or by the address of a file of the user or of the phone. */
    private fun soundOf(name: String): AlertSound? =
        AlarmSound.entries.firstOrNull { it.name == name }?.let { AlertSound.Bundled(it) }
            ?: ownSounds.all().firstOrNull { it.sound.uri == name }?.sound
            ?: alerts.sounds.value.values.filterIsInstance<AlertSound.Ringtone>().firstOrNull { it.uri == name }

    /** Plays a sound of the list, without choosing it. Empty: ends the one that plays. */
    private fun hear(name: String): JsonObject {
        if (name.isEmpty()) ownSounds.endPreview()
        else {
            if (alerts.sounding != null) return no("Et varsel ringer nå.")
            ownSounds.preview(soundOf(name) ?: return no("Lyden finnes ikke lenger."))
        }
        return ok()
    }

    /** Keeps the pictures of the page when it gives some, and answers with the ones that are kept. */
    private fun pictures(new: JsonObject?): JsonObject {
        if (new != null) homePrefs.pictures = HomePictures.clean(new).toString()
        val kept = homePrefs.pictures.takeIf { it.isNotEmpty() }?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() } ?: JsonObject(emptyMap())
        return buildJsonObject { put("ok", true); put("b", kept) }
    }

    val design: HomeDesign get() = homePrefs.design

    /** For the message that the page did not come up: the older look is the one that is known to work. */
    fun useOriginalDesign() {
        homePrefs.design = HomeDesign.ORIGINAL
    }

    private suspend fun takeSounds(host: Host): JsonObject {
        val files = host.pickFiles()
        if (files.isEmpty()) return ok()
        val taken = files.mapNotNull { ownSounds.take(it.name, it.content) }
        taken.forEach { alertSettings.use(it) }
        val left = files.size - taken.size
        val known = taken.count { it.kind != null }
        return buildJsonObject {
            put("ok", taken.isNotEmpty())
            put("msg", when {
                taken.isEmpty()  -> "Ingen av filene kan brukes. Velg wav eller mp3 på under 30 sekunder."
                left > 0         -> "${taken.size} lyder er hentet. $left filer kan ikke brukes."
                known == taken.size -> "${taken.size} lyder er hentet og tatt i bruk"
                else             -> "${taken.size} lyder er hentet. $known er tatt i bruk."
            })
        }
    }

    private suspend fun message(id: String, button: Int, host: Host): JsonObject {
        val (name, key) = id.split('/').let { it[0] to it.getOrNull(1)?.toIntOrNull() }
        val message = notificationManager.notifications.value.firstOrNull { it.id.name == name && it.instanceKey == key } ?: return ok()
        if (button >= 0) withContext(Dispatchers.Main) {
            message.actions.getOrNull(button)?.takeIf { it.enabled }?.let { it.action.invoke(); host.followMessage(message.id) }
        }
        else message.alertCard?.let { alerts.dismiss(it.source, it.key) } ?: notificationManager.dismiss(NotificationHandle(message.instanceKey))
        return ok()
    }

    private fun togglePanel(key: String): JsonObject {
        when (key) {
            "enkel" -> homePrefs.panelSimple = !homePrefs.panelSimple
            "endring" -> homePrefs.panelChange = !homePrefs.panelChange
            "aktivt" -> homePrefs.panelActive = !homePrefs.panelActive
            "basal" -> homePrefs.panelBasal = !homePrefs.panelBasal
            "graf" -> homePrefs.panelGraph = !homePrefs.panelGraph
            "tall" -> homePrefs.panelNumber = !homePrefs.panelNumber
            "laas" -> homePrefs.panelOnLockScreen = !homePrefs.panelOnLockScreen
        }
        panel.updateSoon()
        return ok()
    }

    private suspend fun lock(label: String, host: Host): JsonObject {
        val choice = DoseLock.of(label) ?: return no("Ukjent valg.")
        // Also when the lock goes on: that shows that the finger works on this phone
        if (!host.confirmIdentity()) return no("Låsen ble ikke endret. Telefonen må ha fingeravtrykk eller appen et hovedpassord.")
        homePrefs.doseLock = choice
        return ok()
    }

    private suspend fun backup(password: String): JsonObject {
        if (!importExportPrefs.isMasterPasswordCorrect(password)) return no("Passordet er feil.")
        importExportPrefs.prepareExport() ?: return no("Velg mappe for kopier under Systemsjekk først.")
        val result = importExportPrefs.executeExport(password)
        if (result.localSuccess != true && result.cloudSuccess != true) return no("Kopien ble ikke lagret.")
        homePrefs.backupDue = false
        return ok()
    }

    /** The newest backup, to a place outside the phone that the user picks. It is locked with the master password. */
    private suspend fun shareBackup(host: Host): JsonObject {
        val newest = withContext(Dispatchers.IO) { backupFiles.listPreferenceFiles().firstOrNull() } ?: return no("Lag en kopi først.")
        host.share(newest.name, newest.content)
        return ok()
    }

    // endregion

    private fun ok(more: JsonObjectBuilder.() -> Unit = {}) = buildJsonObject { put("ok", true); more() }
    private fun no(message: String) = buildJsonObject { put("ok", false); put("msg", message) }

    private fun JsonObject.text(key: String): String = get(key)?.let { it: JsonElement -> it.jsonPrimitive.contentOrNull }.orEmpty()
    private fun JsonObject.int(key: String): Int = getValue(key).jsonPrimitive.double.roundToInt()

    private companion object {

        /** The calls that a goal of AAPS asks the user to make. */
        val GOAL_TASKS = setOf("behov", "modus", "maal", "beregning")

        const val POD = "pod"

        /** The days the page with statistics can show. */
        val STATISTICS = setOf(1, 7, 14, 30, 90)
        const val RUNNING = "run"
        const val TICK_MS = 30_000L
        const val PACE_MS = 200L

        /** The start of the app has enough to do. */
        const val MONTHS_WAIT_MS = 120_000L

        /** A dose the user looked at longer than this is worked out again. */
        const val PREPARED_MS = 5 * 60_000L
        const val SUGGESTION_MS = 10 * 60_000L
        const val DEFAULT_TARGET = 6.0

        /** The wheel of "pull to refresh" ends then. The status is still read. */
        const val READ_LIMIT_MS = 25_000L

        val SPLIT_PART = 2.0..10.0
        val SPLIT_PAUSE = 3..30
        const val MOST_PARTS = 6

        /** What the pod can do. */
        val TEMP_BASAL_MINUTES = 30..720
        const val ACTIVE_STEP_MINUTES = 10

        /** Insulin that is shown as 0,00 is gone. */
        const val SHOWN_AS_ZERO = 0.005
        const val ROUNDING = 1e-6
        const val CONTROLLER_MAX_BOLUS = 30.0
        const val CONTROLLER_MAX_BASAL = 10.0
        const val FOODS_SHOWN = 90
        const val MAX_RECORD_UNITS = 40.0

        /** "Stop" belongs to a dose that was asked for this short time ago. The largest dose takes less. */
        const val STOP_BELONGS_MS = 30 * 60_000L
        const val OLD_READING = "Sensorverdien er for gammel. Ta et fingerstikk, eller regn ut dosen uten blodsukker."
    }
}

/**
 * A fault in what the page shows must never end the app: the pod and the sensor run in the same process. The fault is logged,
 * the page keeps what it has and marks it as old by itself, and the next change tries again.
 */
internal suspend fun <T> AAPSLogger.quietly(what: String, block: suspend () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    error(LTag.UI, "Home page: $what failed", e)
    null
}
