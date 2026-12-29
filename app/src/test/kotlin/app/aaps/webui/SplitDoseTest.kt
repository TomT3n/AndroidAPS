package app.aaps.webui

import app.aaps.core.data.model.BS
import app.aaps.core.data.model.GV
import app.aaps.core.data.model.IDs
import app.aaps.core.data.model.RM
import app.aaps.core.interfaces.alerts.Alert
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.aps.Loop
import app.aaps.core.interfaces.bolus.BatchAction
import app.aaps.core.interfaces.bolus.MasterActionExecutor
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.pump.BolusProgressData
import app.aaps.core.interfaces.queue.CommandQueue
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.keys.UnitDoubleKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.shared.tests.TestBase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.stub
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** A dose in parts: every part once, never more than asked for, and never in silence when something is missing. */
class SplitDoseTest : TestBase() {

    private val executor: MasterActionExecutor = mock()
    private val queue: CommandQueue = mock()
    private val progress: BolusProgressData = mock()
    private val persistence: PersistenceLayer = mock()
    private val loop: Loop = mock()
    private val prefs: WebUiPrefs = mock()
    private val preferences: Preferences = mock()
    private val alerts: Alerts = mock()
    private val dateUtil: DateUtil = mock()
    private val pod: PodControl = mock()
    private val mode: RM = mock()
    private val glucose: GV = mock()
    private val start = 1_800_000_000_000L

    /** What the pod wrote down. A test can change it later, as the driver does. */
    private val records = mutableListOf<BS>()
    private var asked = 0.0
    private var delivered: (Double) -> Double = { it }

    private val first = BatchAction.Bolus(insulin = 12.0, carbs = 60, carbsTimeOffsetMinutes = 0, carbsDurationHours = 0, recordOnly = false, notes = "", timestamp = start, iCfg = null)

    @BeforeEach
    fun setUp() {
        whenever(progress.state).thenReturn(MutableStateFlow(null))
        whenever(prefs.askedDoses).thenReturn(emptyList())
        whenever(prefs.splitPlan).thenReturn("")
        whenever(mode.mode).thenReturn(RM.Mode.OPEN_LOOP)
        whenever(preferences.getRaw(UnitDoubleKey.OverviewLowMark)).thenReturn(72.0)
        loop.stub { onBlocking { runningModeRecord() }.thenReturn(mode) }
        glucoseIs(120.0)
    }

    private fun glucoseIs(mgdl: Double) = whenever(glucose.value).thenReturn(mgdl)

    private fun TestScope.sut(): SplitDose {
        val now = { start + currentTime }
        whenever(dateUtil.now()).thenAnswer { now() }
        whenever(glucose.timestamp).thenAnswer { now() }
        whenever(pod.info()).thenAnswer { PodInfo(true, start, 100.0, now(), null, false, PodStep.COMPLETE, null, true, true, false) }
        persistence.stub {
            onBlocking { getLastGlucoseValue() }.thenReturn(glucose)
            onBlocking { getBolusesFromTime(any(), any()) }.doAnswer { call -> records.filter { it.timestamp >= call.getArgument<Long>(0) } }
        }
        executor.stub {
            onBlocking { prepareBatch(any(), anyOrNull()) }.doSuspendableAnswer { call ->
                asked = (call.getArgument<List<BatchAction>>(0).single() as BatchAction.Bolus).insulin
                MasterActionExecutor.PrepareResult.Preview(insulin = asked, carbs = 0, bolusId = 1L)
            }
            onBlocking { confirm(any(), any(), any(), any(), any(), anyOrNull(), any()) }.doSuspendableAnswer {
                records += BS(timestamp = now(), amount = delivered(asked), type = BS.Type.NORMAL, iCfg = mock(), ids = IDs(pumpSerial = "pod"))
                MasterActionExecutor.ConfirmResult.Delivered
            }
        }
        return SplitDose(mock(), executor, queue, progress, persistence, loop, prefs, preferences, alerts, dateUtil, aapsLogger, backgroundScope, setOf(pod))
    }

    private fun told(): String = argumentCaptor<Alert>().run { verify(alerts).raise(capture()); firstValue.text.toString() }

    @Test
    fun `every part is given once, with the pause between, and then it is over`() = runTest {
        val sut = sut()

        assertThat(sut.start(first, listOf(4.0, 4.0, 4.0), 5)).isNull()
        advanceTimeBy(4 * MINUTE)
        assertThat(records).hasSize(1)
        assertThat(sut.plan.value?.state).isEqualTo(SplitDose.State.WAITING)
        advanceTimeBy(60 * MINUTE)

        assertThat(records.map { it.amount }).containsExactly(4.0, 4.0, 4.0)
        assertThat(records[1].timestamp - records[0].timestamp).isAtLeast(5 * MINUTE)
        assertThat(sut.plan.value).isNull()
        verify(alerts, never()).raise(any())
    }

    @Test
    fun `the carbs go with the first part only`() = runTest {
        sut().start(first, listOf(4.0, 4.0), 5)
        advanceTimeBy(30 * MINUTE)

        val given = argumentCaptor<List<BatchAction>>()
        verify(executor, times(2)).prepareBatch(given.capture(), anyOrNull())
        assertThat(given.allValues.map { (it.single() as BatchAction.Bolus).carbs }).containsExactly(60, 0).inOrder()
    }

    @Test
    fun `stop in the pause means no more parts`() = runTest {
        val sut = sut()
        sut.start(first, listOf(4.0, 4.0, 4.0), 5)
        advanceTimeBy(2 * MINUTE)
        sut.stop()
        advanceTimeBy(60 * MINUTE)

        assertThat(records).hasSize(1)
        assertThat(sut.plan.value).isNull()
    }

    @Test
    fun `a part that was not given in full ends the plan, and the phone tells it`() = runTest {
        delivered = { 2.5 }
        val sut = sut()
        sut.start(first, listOf(4.0, 4.0), 5)
        advanceTimeBy(60 * MINUTE)

        assertThat(records).hasSize(1)
        assertThat(told()).contains("2,5")
        assertThat(sut.plan.value).isNull()
    }

    @Test
    fun `a record that the driver corrects in the pause ends the plan too`() = runTest {
        val sut = sut()
        sut.start(first, listOf(4.0, 4.0), 5)
        advanceTimeBy(2 * MINUTE)
        records[0] = records[0].copy(amount = 1.0)
        advanceTimeBy(60 * MINUTE)

        assertThat(records).hasSize(1)
        assertThat(told()).contains("del 1")
    }

    @Test
    fun `low glucose holds the next part until the user says yes`() = runTest {
        val sut = sut()
        sut.start(first, listOf(4.0, 4.0), 5)
        glucoseIs(60.0)
        advanceTimeBy(10 * MINUTE)
        assertThat(sut.plan.value?.state).isEqualTo(SplitDose.State.HELD)
        assertThat(records).hasSize(1)

        sut.resume()
        advanceTimeBy(MINUTE)
        assertThat(records).hasSize(2)
    }

    @Test
    fun `without an answer the held part is not given`() = runTest {
        val sut = sut()
        sut.start(first, listOf(4.0, 4.0), 5)
        glucoseIs(60.0)
        advanceTimeBy(60 * MINUTE)

        assertThat(records).hasSize(1)
        assertThat(sut.plan.value).isNull()
    }

    @Test
    fun `a limit that changes a part ends the plan`() = runTest {
        val sut = sut()
        sut.start(first, listOf(4.0, 4.0), 5)
        executor.stub { onBlocking { prepareBatch(any(), anyOrNull()) }.thenReturn(MasterActionExecutor.PrepareResult.Preview(insulin = 2.0, carbs = 0, bolusId = 9L)) }
        advanceTimeBy(60 * MINUTE)

        assertThat(records).hasSize(1)
        verify(executor).discard(eq(9L))
        assertThat(told()).contains("grense")
    }

    @Test
    fun `nothing starts when the app doses by itself`() = runTest {
        whenever(mode.mode).thenReturn(RM.Mode.CLOSED_LOOP)

        assertThat(sut().start(first, listOf(4.0, 4.0), 5)).isNotNull()
        assertThat(records).isEmpty()
    }

    @Test
    fun `after a restart the rest is told, not given`() = runTest {
        val sut = sut()
        whenever(prefs.splitPlan).thenReturn("$start,12.0")
        records += BS(timestamp = start, amount = 4.0, type = BS.Type.NORMAL, iCfg = mock(), ids = IDs(pumpSerial = "pod"))
        sut.tellInterrupted()
        advanceTimeBy(60 * MINUTE)

        assertThat(records).hasSize(1)
        assertThat(told()).contains("4")
    }

    private companion object {

        const val MINUTE = 60_000L
    }
}
