package app.aaps.webui

import app.aaps.core.data.aps.BasalData
import app.aaps.core.data.configuration.Constants
import app.aaps.core.data.iob.CobInfo
import app.aaps.core.data.model.BS
import app.aaps.core.data.model.CA
import app.aaps.core.data.model.GV
import app.aaps.core.data.model.ICfg
import app.aaps.core.data.model.IDs
import app.aaps.core.data.model.RM
import app.aaps.core.data.model.SourceSensor
import app.aaps.core.data.model.TB
import app.aaps.core.data.model.TE
import app.aaps.core.data.model.TT
import app.aaps.core.data.model.TrendArrow
import app.aaps.core.data.model.data.Block
import app.aaps.core.data.model.data.TargetBlock
import app.aaps.core.interfaces.alerts.AlertNight
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.aps.IobTotal
import app.aaps.core.interfaces.aps.Loop
import app.aaps.core.interfaces.configuration.Config
import app.aaps.core.interfaces.constraints.Objectives
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.insulin.InsulinManager
import app.aaps.core.interfaces.iob.IobCobCalculator
import app.aaps.core.interfaces.notifications.NotificationManager
import app.aaps.core.interfaces.plugin.ActivePlugin
import app.aaps.core.interfaces.plugin.PermissionGroup
import app.aaps.core.interfaces.plugin.PluginPermissions
import app.aaps.core.interfaces.profile.EffectiveProfile
import app.aaps.core.interfaces.profile.ProfileFunction
import app.aaps.core.interfaces.profile.ProfileRepository
import app.aaps.core.interfaces.profile.SingleProfile
import app.aaps.core.interfaces.pump.BolusProgressData
import app.aaps.core.interfaces.pump.BolusProgressState
import app.aaps.core.interfaces.pump.PumpInsulin
import app.aaps.core.interfaces.pump.PumpWithConcentration
import app.aaps.core.interfaces.ui.AppIcon
import app.aaps.core.interfaces.ui.AppIconSwitcher
import app.aaps.core.interfaces.resources.TextResolver
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.interfaces.utils.HardLimits
import app.aaps.core.keys.DoubleKey
import app.aaps.core.keys.IntKey
import app.aaps.core.keys.StringKey
import app.aaps.core.keys.UnitDoubleKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.core.keys.interfaces.TextRef
import app.aaps.shared.tests.TestBase
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/** The text for the page. It is also written to `build/home-page-state.json`, so the page can be opened with it. */
class WebUiStateTest : TestBase() {

    private val now = System.currentTimeMillis()
    private val minute = 60_000L
    private val hour = 60 * minute
    private val insulin = ICfg("NovoRapid", 75, 5.0, 1.0)

    private val forecast: HomeForecast = mock()

    @Test
    fun `the page gets the readings, the insulin and the pod as they are`() = runBlocking {
        val persistence: PersistenceLayer = mock()
        whenever(forecast.learned(any())).thenReturn(null)
        val readings = (0..287).filter { it !in 40..42 }.map { GV(timestamp = now - 2 * minute - it * 5 * minute, value = 120.0 + it % 30, raw = null, trendArrow = TrendArrow.FLAT, noise = null, sourceSensor = SourceSensor.DEXCOM_UNKNOWN) }
        whenever(persistence.getBgReadingsDataFromTimeToTime(any(), any(), any())).thenReturn(readings)
        whenever(persistence.getBolusesFromTime(any(), any())).thenReturn(
            listOf(
                BS(id = 1, timestamp = now - hour, amount = 3.8, type = BS.Type.NORMAL, iCfg = insulin, ids = IDs(pumpSerial = "pod")),
                BS(id = 2, timestamp = now - 5 * hour, amount = 6.0, type = BS.Type.NORMAL, iCfg = insulin, notes = "Taco"),
                BS(id = 3, timestamp = now - 2 * minute, amount = 0.3, type = BS.Type.SMB, iCfg = insulin, ids = IDs(pumpSerial = "pod")),
                BS(id = 4, timestamp = now - 3 * hour, amount = 1.0, type = BS.Type.PRIMING, iCfg = insulin)
            )
        )
        whenever(persistence.getCarbsFromTimeNotExpanded(any(), any())).thenReturn(listOf(CA(id = 1, timestamp = now - hour, duration = 0, amount = 45.0)))
        whenever(persistence.getTherapyEventDataFromTime(any(), any<Boolean>())).thenReturn(emptyList())
        whenever(persistence.getTherapyEventDataFromTime(any(), eq(TE.Type.CANNULA_CHANGE), any())).thenReturn(emptyList())
        whenever(persistence.getFoods()).thenReturn(emptyList())
        val profile: EffectiveProfile = mock()
        whenever(profile.iCfg).thenReturn(insulin)
        val profiles: ProfileFunction = mock()
        whenever(profiles.getProfile()).thenReturn(profile)
        whenever(profiles.getProfile(any())).thenReturn(profile)
        whenever(profiles.getOriginalProfileName()).thenReturn("Min")
        val repository: ProfileRepository = mock()
        val day = 24 * hour
        whenever(repository.profiles).thenReturn(MutableStateFlow(listOf(SingleProfile("Min", false, listOf(Block(6 * hour, 12.0), Block(18 * hour, 10.0)), listOf(Block(day, 2.5)), listOf(Block(day, 0.85)), listOf(TargetBlock(day, 6.0, 6.0))))))
        val iob: IobCobCalculator = mock()
        whenever(iob.calculateIobFromBolus()).thenReturn(IobTotal(now, iob = 0.5))
        whenever(iob.calculateIobFromTempBasalsIncludingConvertedExtended()).thenReturn(IobTotal(now, basaliob = -0.1))
        whenever(iob.getCobInfo(any())).thenReturn(CobInfo(now, 12.0, 0.0))
        whenever(iob.getBasalData(any(), any())).thenReturn(BasalData().apply { basal = 0.6 })
        val loop: Loop = mock()
        whenever(loop.runningModeRecord()).thenReturn(RM(timestamp = now, mode = RM.Mode.DISABLED_LOOP, duration = 0))
        whenever(loop.allowedNextModes()).thenReturn(listOf(RM.Mode.OPEN_LOOP, RM.Mode.DISCONNECTED_PUMP))
        val preferences: Preferences = mock()
        whenever(preferences.getRaw(UnitDoubleKey.OverviewLowMark)).thenReturn(3.9 * Constants.MMOLL_TO_MGDL)
        whenever(preferences.getRaw(UnitDoubleKey.OverviewHighMark)).thenReturn(10 * Constants.MMOLL_TO_MGDL)
        whenever(preferences.getRaw(UnitDoubleKey.ApsLgsThreshold)).thenReturn(65.0)
        whenever(preferences.get(DoubleKey.SafetyMaxBolus)).thenReturn(10.0)
        whenever(preferences.get(IntKey.SafetyMaxCarbs)).thenReturn(120)
        whenever(preferences.get(StringKey.GeneralDarkMode)).thenReturn("system")
        val limits: HardLimits = mock()
        whenever(limits.icRange()).thenReturn(2.0..100.0)
        whenever(limits.maxBolus()).thenReturn(25.0)
        val active: ActivePlugin = mock()
        val pump: PumpWithConcentration = mock()
        whenever(active.activePump).thenReturn(pump)
        val config: Config = mock()
        whenever(config.VERSION_NAME).thenReturn("test")
        val progress: BolusProgressData = mock()
        val dose = MutableStateFlow<BolusProgressState?>(null)
        whenever(progress.state).thenReturn(dose)
        val messages: NotificationManager = mock()
        whenever(messages.notifications).thenReturn(MutableStateFlow(emptyList()))
        val insulins: InsulinManager = mock()
        whenever(insulins.insulins).thenReturn(arrayListOf(insulin))
        val icons: AppIconSwitcher = mock()
        whenever(icons.current()).thenReturn(AppIcon.NIGHT_CURVE)
        val permissions: PluginPermissions = mock()
        val objectives: Objectives = mock()
        whenever(objectives.size).thenReturn(10)
        val home: WebUiPrefs = mock()
        whenever(home.doseLock).thenReturn(DoseLock.OFF)
        whenever(home.design).thenReturn(HomeDesign.HIMMEL)
        whenever(home.penStep).thenReturn(0.5)
        whenever(home.lowestForDose).thenReturn(2.8)
        whenever(home.askedDoses).thenReturn(listOf(WebUiRules.Asked(now - hour, 5.0)))
        val alertRows: WebUiAlerts = mock()
        val alerts: Alerts = mock()
        whenever(alerts.active).thenReturn(MutableStateFlow(emptyList()))
        whenever(alerts.night).thenReturn(MutableStateFlow(AlertNight()))
        whenever(alertRows.quickChoice(any())).thenReturn("Lyd")
        val sources: WebUiSources = mock()
        whenever(sources.current()).thenReturn(WebUiSource.NOTIFICATION)
        val pod: PodControl = mock()
        whenever(pod.inUse()).thenReturn(true)
        whenever(pod.reminderHoursBeforeExpiry).thenReturn(4)
        whenever(pod.lowReservoirUnits).thenReturn(20)
        whenever(pod.info()).thenReturn(PodInfo(true, now - 38 * hour, null, now - minute, null, false, PodStep.COMPLETE, null, true, true, false))
        val dateUtil: DateUtil = mock()
        whenever(dateUtil.now()).thenReturn(now)
        val split: SplitDose = mock()
        whenever(split.plan).thenReturn(MutableStateFlow(null))
        val reach: AlarmReach = mock()
        val battery = PermissionGroup(listOf("battery"), TextRef.Literal("Batteri"), TextRef.Literal(""), special = true)
        val overlay = PermissionGroup(listOf("overlay"), TextRef.Literal("Over andre"), TextRef.Literal(""), optional = true)
        whenever(permissions.collectAllPermissions()).thenReturn(listOf(battery, overlay))
        whenever(permissions.collectMissingPermissions()).thenReturn(listOf(battery, overlay))
        val names: TextResolver = mock()
        whenever(names.gs(any<TextRef>())).thenReturn("Tillatelse")
        val sut = WebUiState(
            persistenceLayer = persistence, iobCobCalculator = iob, glucoseStatusProvider = mock(), trendCalculator = mock(), profileFunction = profiles, profileRepository = repository, loop = loop,
            activePlugin = active, commandQueue = mock(), bolusProgressData = progress, splitDose = split, notificationManager = messages, alertSettings = alertRows, alerts = alerts, ownSounds = mock(), insulinManager = insulins, importExportPrefs = mock(),
            pluginPermissions = permissions, objectives = objectives, objectiveProgress = mock(), forecast = forecast, iconSwitcher = icons, homePrefs = home, sources = sources, alarmReach = reach, hardLimits = limits, preferences = preferences, config = config,
            dateUtil = dateUtil, rh = names, podControls = setOf(pod)
        )

        val state = sut.build(null)

        File("build/home-page-state.json").apply { parentFile?.mkdirs() }.writeText(state.toString())
        val points = state.getValue("pts").jsonArray
        assertThat(points).hasSize(WebUiState.SLOTS)
        assertThat(points[0].jsonPrimitive.double).isEqualTo(6.7)
        assertThat(points[41]).isEqualTo(JsonNull)
        // 0.6 U/h is 0.05 U in five minutes, and the automatic dose of 0.3 U comes on top
        val given = state.getValue("ins").jsonArray
        assertThat(given[0].jsonPrimitive.double).isWithin(1e-9).of(0.35)
        assertThat(given[10].jsonPrimitive.double).isWithin(1e-9).of(0.05)
        val events = state.getValue("ev").jsonArray.map { it.jsonObject.getValue("k").jsonPrimitive.content }
        assertThat(events).containsExactly("bolus", "mat", "sprøyte")
        val bolus = state.getValue("ev").jsonArray.map { it.jsonObject }.single { it.getValue("k").jsonPrimitive.content == "bolus" }
        assertThat(bolus.getValue("bedt").jsonPrimitive.double).isEqualTo(5.0)
        assertThat(state.getValue("cob").jsonPrimitive.double).isEqualTo(12.0)
        val ratios = state.getValue("R").jsonObject.getValue("karbo").jsonObject.getValue("s").jsonArray
        assertThat(ratios.map { it.jsonArray[0].jsonPrimitive.int }).containsExactly(0, 360).inOrder()
        assertThat(state.getValue("pod").jsonObject.getValue("res")).isEqualTo(JsonNull)
        assertThat(state.getValue("pct").jsonPrimitive.int).isEqualTo(100)
        assertThat(state.getValue("ring")).isEqualTo(JsonNull)
        // Only a permission that an alarm or the connection needs is told on the home page
        assertThat(state.getValue("sys").jsonArray.map { it.jsonObject.getValue("v").jsonPrimitive.boolean }).containsExactly(true, false).inOrder()
        listOf("bolus", "tt", "tb", "plan").forEach { assertThat(state.getValue(it)).isEqualTo(JsonNull) }

        // What runs now has to reach the page. In v6 it did not: a null was written over each of these
        dose.value = BolusProgressState(
            insulin = 3.0, isSMB = false, isPriming = false, percent = 40, status = TextRef.Literal(""), wearStatus = TextRef.Literal(""), delivered = PumpInsulin(1.25), stopPressed = false,
            stopDeliveryEnabled = true
        )
        whenever(persistence.getTemporaryTargetActiveAt(any())).thenReturn(TT(timestamp = now, reason = TT.Reason.ACTIVITY, highTarget = 144.0, lowTarget = 144.0, duration = hour))
        whenever(persistence.getTemporaryBasalActiveAt(any())).thenReturn(TB(timestamp = now, type = TB.Type.NORMAL, isAbsolute = true, rate = 0.0, duration = hour))
        whenever(pod.info()).thenReturn(PodInfo(true, now - 38 * hour, null, now - minute, null, false, PodStep.COMPLETE, UncertainDose(2.0, now), true, true, false))
        whenever(reach.blocked()).thenReturn(AlarmBlock.DO_NOT_DISTURB)
        val running = sut.build(null)
        assertThat(running.getValue("ring").jsonPrimitive.content).isEqualTo("DO_NOT_DISTURB")
        assertThat(running.getValue("tb").jsonObject.getValue("f").jsonPrimitive.long).isEqualTo(now)
        assertThat(running.getValue("bolus").jsonObject.getValue("g").jsonPrimitive.double).isEqualTo(1.25)
        assertThat(running.getValue("bolus").jsonObject.getValue("a").jsonPrimitive.double).isEqualTo(3.0)
        assertThat(running.getValue("tt").jsonObject.getValue("v").jsonPrimitive.double).isEqualTo(8.0)
        assertThat(running.getValue("tb").jsonObject.getValue("u").jsonPrimitive.long).isEqualTo(now + hour)
        assertThat(running.getValue("pod").jsonObject.getValue("unsure").jsonObject.getValue("u").jsonPrimitive.double).isEqualTo(2.0)
    }
}
