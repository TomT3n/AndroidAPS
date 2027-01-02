package app.aaps.webui

import app.aaps.core.data.model.BS
import app.aaps.core.data.model.GV
import app.aaps.core.data.model.ICfg
import app.aaps.core.data.model.IDs
import app.aaps.core.interfaces.maintenance.ImportExportPrefs
import app.aaps.core.interfaces.maintenance.ExportResult
import app.aaps.core.interfaces.maintenance.ExportPreparation
import app.aaps.core.interfaces.maintenance.ExportDestination
import app.aaps.core.interfaces.maintenance.PrefsFile
import app.aaps.core.interfaces.maintenance.PrefsFileInfo
import app.aaps.core.interfaces.bolus.BatchAction
import app.aaps.core.interfaces.bolus.MasterActionExecutor
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.profile.EffectiveProfile
import app.aaps.core.interfaces.profile.ProfileFunction
import app.aaps.core.interfaces.pump.BolusProgressData
import app.aaps.core.interfaces.pump.BolusProgressState
import app.aaps.core.interfaces.queue.CommandQueue
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.keys.BooleanNonKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.shared.tests.TestBase
import app.aaps.core.interfaces.plugin.PluginBaseWithPreferences
import app.aaps.plugins.dexcomg7.DexcomG7CalibrationFacts
import app.aaps.plugins.dexcomg7.DexcomG7Home
import org.mockito.kotlin.argThat
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** The path of a dose from the page to the executor. */
class WebUiControllerTest : TestBase() {

    private val executor: MasterActionExecutor = mock()
    private val persistence: PersistenceLayer = mock()
    private val prefs: WebUiPrefs = mock()
    private val profiles: ProfileFunction = mock()
    private val dateUtil: DateUtil = mock()
    private val progress: BolusProgressData = mock()
    private val host: WebUiController.Host = mock()
    private val files: PrefsFileInfo = mock()
    private val sources: WebUiSources = mock()
    private val queue: CommandQueue = mock()
    private val insulin = ICfg("Test", 75, 5.0, 1.0)
    private val plan = MutableStateFlow<SplitDose.Plan?>(null)
    private val split: SplitDose = mock()
    private lateinit var sut: WebUiController

    @BeforeEach
    fun setUp() = runBlocking {
        whenever(dateUtil.now()).thenReturn(NOW)
        whenever(prefs.doseLock).thenReturn(DoseLock.OFF)
        whenever(prefs.askedDoses).thenReturn(emptyList())
        whenever(profiles.getRunningOrRequestedICfg()).thenReturn(insulin)
        whenever(executor.confirm(any(), any(), any(), any(), any(), anyOrNull(), any())).thenReturn(MasterActionExecutor.ConfirmResult.Delivered)
        whenever(split.plan).thenReturn(plan)
        sut = controller(emptySet())
    }

    private val reminder: PodReminder = mock()
    private val settings: Preferences = mock()
    private val backups: ImportExportPrefs = mock()

    private fun controller(pods: Set<PodControl>) = WebUiController(
        state = mock(), executor = executor, bolusWizard = { mock() }, persistenceLayer = persistence, iobCobCalculator = mock(), profileFunction = profiles, profileRepository = mock(), profileUtil = mock(),
        loop = mock(), commandQueue = queue, bolusProgressData = progress, splitDose = split, activePlugin = mock(), notificationManager = mock(), alerts = mock(), alertSettings = mock(),
        sources = sources, alarmReach = mock(), foodTable = mock(), reports = mock(), insulinManager = mock(), importExportPrefs = backups, iconSwitcher = mock(), homePrefs = prefs, uel = mock(),
        panel = mock(), podGuard = mock(), podReminder = reminder, ownSounds = mock(), objectiveProgress = mock(), forecast = mock(), carTile = mock(), backupFiles = files, preferences = settings, rxBus = mock(), dateUtil = dateUtil, aapsLogger = aapsLogger, appScope = CoroutineScope(Dispatchers.Default), podControls = pods
    )

    private fun call(method: String, arguments: String): JsonObject = runBlocking { Json.parseToJsonElement(sut.call(method, arguments, host)).jsonObject }
    private fun JsonObject.isOk() = getValue("ok").jsonPrimitive.boolean

    private suspend fun prepared(insulin: Double) =
        whenever(executor.prepareBatch(any(), anyOrNull())).thenReturn(MasterActionExecutor.PrepareResult.Preview(insulin = insulin, carbs = 40, bolusId = 7L))

    private suspend fun confirmed(times: Int) = verify(executor, times(times)).confirm(any(), any(), any(), any(), any(), anyOrNull(), any())

    private val g7: PluginBaseWithPreferences = org.mockito.Mockito.mock(PluginBaseWithPreferences::class.java, org.mockito.Mockito.withSettings().extraInterfaces(DexcomG7Home::class.java))

    private fun sensor(refusal: String? = null, answer: String? = null, source: WebUiSource = WebUiSource.DIRECT) {
        whenever(sources.current()).thenReturn(source)
        whenever(sources.plugin(WebUiSource.DIRECT)).thenReturn(g7)
        whenever((g7 as DexcomG7Home).calibrationFacts()).thenReturn(DexcomG7CalibrationFacts(refusal, answer, null, null))
    }

    @Test
    fun `a calibration goes to the sensor alone, so the finger prick is stored once`() = runBlocking<Unit> {
        sensor()
        prepared(0.0)
        assertThat(call("kalibrer", """{"a":6.5}""").isOk()).isTrue()
        verify(executor).prepareBatch(argThat { size == 1 && (single() as BatchAction.Calibration).glucoseMgdl in 117.0..117.3 }, anyOrNull())
    }

    @Test
    fun `nothing is sent when the sensor cannot take it`() = runBlocking<Unit> {
        prepared(0.0)
        sensor(refusal = "CHANGING_TOO_FAST")
        assertThat(call("kalibrer", """{"a":6.5}""").isOk()).isFalse()
        sensor(answer = "WAITING")
        assertThat(call("kalibrer", """{"a":6.5}""").isOk()).isFalse()
        sensor(source = WebUiSource.ACCOUNT)
        assertThat(call("kalibrer", """{"a":6.5}""").isOk()).isFalse()
        sensor()
        assertThat(call("kalibrer", """{"a":0}""").isOk()).isFalse()
        assertThat(call("kalibrer", """{"a":25}""").isOk()).isFalse()
        verify(executor, never()).prepareBatch(any(), anyOrNull())
    }

    @Test
    fun `the newest backup goes out of the phone and nothing else`() = runBlocking<Unit> {
        whenever(files.listPreferenceFiles()).thenReturn(mutableListOf(PrefsFile("new.json", "locked", emptyMap()), PrefsFile("old.json", "older", emptyMap())))
        assertThat(call("kopiut", "{}").isOk()).isTrue()
        verify(host).share("new.json", "locked")
    }

    @Test
    fun `a backup is made without asking for a password`() = runBlocking<Unit> {
        whenever(backups.prepareExport()).thenReturn(ExportPreparation("new.json", null, ExportDestination.LOCAL, null))
        whenever(backups.executeExport(ImportExportPrefs.NO_PASSWORD)).thenReturn(ExportResult(localSuccess = true, cloudSuccess = null))
        assertThat(call("kopi", "{}").isOk()).isTrue()
        whenever(backups.executeExport(ImportExportPrefs.NO_PASSWORD)).thenReturn(ExportResult(localSuccess = false, cloudSuccess = null))
        assertThat(call("kopi", "{}").isOk()).isFalse()
    }

    @Test
    fun `without a backup there is nothing to send`() = runBlocking<Unit> {
        whenever(files.listPreferenceFiles()).thenReturn(mutableListOf())
        assertThat(call("kopiut", "{}").isOk()).isFalse()
        verify(host, never()).share(any(), any())
    }

    @Test
    fun `the page shows and gives the dose that is left after the limits`() = runBlocking {
        prepared(3.0)

        val shown = call("prepare", dose(units = 4.2))
        assertThat(shown.getValue("e").jsonPrimitive.double).isEqualTo(3.0)

        assertThat(call("commit", """{"id":7}""").isOk()).isTrue()
        verify(executor).confirm(eq(7L), any(), any(), any(), any(), anyOrNull(), any())
        Unit
    }

    @Test
    fun `what is done on the page counts for the learning goals, on the terms of AAPS`() = runBlocking {
        prepared(0.0)
        whenever(progress.state).thenReturn(MutableStateFlow(null))
        call("behov", """{"p":90,"t":60}""")
        call("modus", """{"m":"DISCONNECTED_PUMP","t":30}""")
        call("maal", """{"v":6.0,"t":30,"r":"CUSTOM"}""")
        verify(settings, never()).put(any<BooleanNonKey>(), any<Boolean>())

        call("behov", """{"p":90,"t":10}""")
        verify(settings).put(BooleanNonKey.ObjectivesProfileSwitchUsed, true)
        call("modus", """{"m":"DISCONNECTED_PUMP","t":60}""")
        verify(settings).put(BooleanNonKey.ObjectivesDisconnectUsed, true)
        call("modus", """{"m":"RESUME","t":0}""")
        verify(settings).put(BooleanNonKey.ObjectivesReconnectUsed, true)
        call("maal", """{"v":6.0,"t":10,"r":"CUSTOM"}""")
        verify(settings).put(BooleanNonKey.ObjectivesTempTargetUsed, true)
    }

    @Test
    fun `an action that failed does not count`() = runBlocking {
        whenever(executor.prepareBatch(any(), anyOrNull())).thenReturn(MasterActionExecutor.PrepareResult.Error("nei"))
        call("behov", """{"p":90,"t":10}""")
        call("modus", """{"m":"DISCONNECTED_PUMP","t":60}""")
        verify(settings, never()).put(any<BooleanNonKey>(), any<Boolean>())
    }

    @Test
    fun `a dose is given once`() = runBlocking {
        prepared(3.0)
        call("prepare", dose(units = 3.0))

        assertThat(call("commit", """{"id":7}""").isOk()).isTrue()
        assertThat(call("commit", """{"id":7}""").isOk()).isFalse()
        confirmed(times = 1)
        Unit
    }

    @Test
    fun `a dose the user looked at for too long is not given, also not in parts`() = runBlocking {
        whenever(prefs.splitPart).thenReturn(5.0)
        whenever(prefs.splitPause).thenReturn(5.0)
        whenever(split.isAllowed()).thenReturn(true)
        prepared(12.0)
        for (extra in listOf("", ""","del":true""")) {
            whenever(dateUtil.now()).thenReturn(NOW)
            assertThat(call("prepare", dose(units = 12.0).dropLast(1) + "$extra}").isOk()).isTrue()
            whenever(dateUtil.now()).thenReturn(NOW + 5 * 60_000L + 1)
            assertThat(call("commit", """{"id":7}""").isOk()).isFalse()
        }
        verify(executor, times(2)).discard(7L)
        verify(split, never()).start(any(), any(), any())
        confirmed(times = 0)
        Unit
    }

    @Test
    fun `a fault in what the page shows does not end the app`() = runBlocking {
        assertThat(aapsLogger.quietly<Int>("test") { error("broken") }).isNull()
        assertThat(aapsLogger.quietly("test") { 3 }).isEqualTo(3)
    }

    @Test
    fun `a dose in parts is handed over as parts and not given at once`() = runBlocking {
        whenever(prefs.splitPart).thenReturn(5.0)
        whenever(prefs.splitPause).thenReturn(5.0)
        whenever(split.isAllowed()).thenReturn(true)
        prepared(12.0)
        val asked = dose(units = 12.0).dropLast(1) + ""","del":true}"""

        assertThat(call("prepare", asked).getValue("d").jsonArray.map { it.jsonPrimitive.double }).containsExactly(4.0, 4.0, 4.0)
        assertThat(call("commit", """{"id":7}""").isOk()).isTrue()
        verify(split).start(any(), eq(listOf(4.0, 4.0, 4.0)), eq(5))
        verify(executor).discard(7L)
        confirmed(times = 0)
        Unit
    }

    @Test
    fun `no other dose is prepared while parts are still to come`() = runBlocking {
        plan.value = SplitDose.Plan(listOf(4.0, 4.0), 5, 1L, 1, 4.0, SplitDose.State.WAITING, 2L)
        prepared(1.0)

        assertThat(call("prepare", dose(units = 1.0)).isOk()).isFalse()
        verify(executor, never()).prepareBatch(any(), anyOrNull())
        Unit
    }

    @Test
    fun `the choice for doses in parts is stored, and is not a deletion in the log`() = runBlocking {
        assertThat(call("delvalg", """{"on":true,"e":4,"m":10}""").isOk()).isTrue()
        verify(prefs).splitDoses = true
        verify(prefs).splitPart = 4.0
        verify(prefs).splitPause = 10.0
    }

    @Test
    fun `a dose that was never prepared is not given`() = runBlocking {
        assertThat(call("commit", """{"id":99}""").isOk()).isFalse()
        confirmed(times = 0)
        Unit
    }

    @Test
    fun `a dose bigger than the user saw is thrown away`() = runBlocking {
        prepared(5.0)

        assertThat(call("prepare", dose(units = 3.0)).isOk()).isFalse()
        verify(executor).discard(7L)
        assertThat(call("commit", """{"id":7}""").isOk()).isFalse()
        confirmed(times = 0)
        Unit
    }

    @Test
    fun `without the fingerprint nothing is given, and the user can try again`() = runBlocking {
        whenever(prefs.doseLock).thenReturn(DoseLock.ALWAYS)
        whenever(host.confirmIdentity()).thenReturn(false, true)
        prepared(1.0)
        call("prepare", dose(units = 1.0))

        assertThat(call("commit", """{"id":7}""").isOk()).isFalse()
        confirmed(times = 0)
        assertThat(call("commit", """{"id":7}""").isOk()).isTrue()
        confirmed(times = 1)
        Unit
    }

    @Test
    fun `a syringe dose is only recorded, at the time it was taken`() = runBlocking {
        prepared(0.0)
        call("prepare", dose(units = 4.0, way = "sproyte", minutesAgo = 30))

        val actions = argumentCaptor<List<BatchAction>>()
        verify(executor).prepareBatch(actions.capture(), anyOrNull())
        val bolus = actions.firstValue.single() as BatchAction.Bolus
        assertThat(bolus.recordOnly).isTrue()
        assertThat(bolus.timestamp).isEqualTo(NOW - 30 * 60_000L)
        assertThat(bolus.iCfg).isEqualTo(insulin)
    }

    @Test
    fun `a dose from a reading that is too old is refused, whatever the page thinks`() = runBlocking {
        prepared(3.0)
        val reading: GV = mock()
        whenever(persistence.getLastGlucoseValue()).thenReturn(reading)
        val withSensor = dose(units = 3.0).replaceFirst("{", """{"sensor":true,""")

        whenever(reading.timestamp).thenReturn(NOW - 12 * 60_000L)
        assertThat(call("prepare", withSensor).isOk()).isFalse()
        verify(executor, never()).prepareBatch(any(), anyOrNull())

        whenever(reading.timestamp).thenReturn(NOW - 5 * 60_000L)
        assertThat(call("prepare", withSensor).isOk()).isTrue()
    }

    @Test
    fun `test data is taken out of the calculation when no pod is active`() = runBlocking {
        whenever(persistence.getBolusesFromTime(any(), any())).thenReturn(listOf(BS(id = 4, timestamp = NOW, amount = 1.0, type = BS.Type.NORMAL, iCfg = insulin)))
        whenever(persistence.getCarbsFromTimeNotExpanded(any(), any())).thenReturn(emptyList())
        whenever(persistence.getTemporaryBasalsStartingFromTime(any(), any())).thenReturn(emptyList())
        whenever(persistence.getExtendedBolusesStartingFromTime(any(), any())).thenReturn(emptyList())
        whenever(progress.state).thenReturn(MutableStateFlow(null))

        assertThat(call("slettdata", "{}").isOk()).isTrue()
        verify(persistence).invalidateBolus(eq(4L), any(), any(), anyOrNull(), any())
        Unit
    }

    @Test
    fun `under the lowest glucose no dose is worked out`() = runBlocking {
        whenever(profiles.getProfile()).thenReturn(mock())
        whenever(prefs.lowestForDose).thenReturn(2.8)

        assertThat(call("calc", """{"g":50,"bg":2.7,"pst":100,"basalIob":true,"way":"pod"}""").isOk()).isFalse()
        Unit
    }

    @Test
    fun `the basal can be stopped for some time, but not while a dose runs`() = runBlocking {
        val profile: EffectiveProfile = mock()
        whenever(profile.getBasal()).thenReturn(0.8)
        whenever(profiles.getProfile()).thenReturn(profile)
        prepared(0.0)
        val dose: BolusProgressState = mock()
        whenever(progress.state).thenReturn(MutableStateFlow(dose))
        assertThat(call("basal", """{"r":0,"t":60}""").isOk()).isFalse()
        verify(executor, never()).prepareBatch(any(), anyOrNull())

        whenever(progress.state).thenReturn(MutableStateFlow(null))
        assertThat(call("basal", """{"r":0,"t":60}""").isOk()).isTrue()
        verify(executor).prepareBatch(eq(listOf(BatchAction.TempBasal(0.0, false, 60))), anyOrNull())
        Unit
    }

    @Test
    fun `a pod that is stopped before its alarm does not give its last units`() = runBlocking {
        val pod: PodControl = mock()
        whenever(pod.info()).thenReturn(PodInfo(true, NOW, 3.0, NOW, null, false, PodStep.COMPLETE, null, true, true, false))
        whenever(prefs.stopBeforeAlarm).thenReturn(true)
        sut = controller(setOf(pod))
        prepared(2.5)

        assertThat(call("prepare", dose(units = 2.55)).isOk()).isFalse()
        assertThat(call("prepare", dose(units = 2.5)).isOk()).isTrue()
    }

    @Test
    fun `pull to refresh does not wait for a dose that runs`() = runBlocking {
        val pod: PodControl = mock()
        whenever(pod.info()).thenReturn(PodInfo(true, NOW, null, NOW, null, false, PodStep.COMPLETE, null, true, true, false))
        val dose: BolusProgressState = mock()
        whenever(progress.state).thenReturn(MutableStateFlow(dose))
        sut = controller(setOf(pod))

        assertThat(call("oppdater", "{}").isOk()).isTrue()
        verify(queue, never()).readStatus(any())
        Unit
    }

    @Test
    fun `test data stays while a pod is active`() = runBlocking {
        val pod: PodControl = mock()
        whenever(pod.info()).thenReturn(PodInfo(true, NOW, null, NOW, null, false, PodStep.COMPLETE, null, true, true, false))
        sut = controller(setOf(pod))

        assertThat(call("slettdata", "{}").isOk()).isFalse()
        verify(persistence, never()).invalidateBolus(any(), any(), any(), anyOrNull(), any())
        Unit
    }

    @Test
    fun `a dose for the pod is not a record`() = runBlocking {
        prepared(4.0)
        call("prepare", dose(units = 4.0, minutesAgo = 30))

        val actions = argumentCaptor<List<BatchAction>>()
        verify(executor).prepareBatch(actions.capture(), anyOrNull())
        val bolus = actions.firstValue.single() as BatchAction.Bolus
        assertThat(bolus.recordOnly).isFalse()
        assertThat(bolus.timestamp).isEqualTo(NOW)
    }

    @Test
    fun `a dose the pod gave cannot be changed or removed`() = runBlocking {
        whenever(persistence.getBolusById(5L)).thenReturn(BS(id = 5L, timestamp = NOW, amount = 2.0, type = BS.Type.NORMAL, iCfg = insulin, ids = IDs(pumpSerial = "pod")))

        assertThat(call("edit", """{"i":"bs5","a":1.0,"m":0}""").isOk()).isFalse()
        assertThat(call("del", """{"i":"bs5"}""").isOk()).isFalse()
        verify(persistence, never()).insertOrUpdateBolus(any(), any(), any(), anyOrNull())
        verify(executor, never()).prepareBatch(any(), anyOrNull())
        Unit
    }

    private fun dose(units: Double, way: String = "pod", minutesAgo: Int = 0) = """{"e":$units,"g":40,"sen":0,"ov":3,"spis":0,"tid":$minutesAgo,"way":"$way","note":""}"""

    private companion object {

        const val NOW = 1_800_000_000_000L
    }
}
