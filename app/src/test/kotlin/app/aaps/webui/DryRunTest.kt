package app.aaps.webui

import app.aaps.core.data.model.ICfg
import app.aaps.core.interfaces.profile.ProfileUtil
import app.aaps.plugins.aps.openAPSSMB.DetermineBasalSMB
import app.aaps.shared.tests.TestBase
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.mockito.kotlin.mock
import org.mockito.stubbing.Answer

/** The real calculation of the loop on a made-up person. */
class DryRunTest : TestBase() {

    /** The text of the reasons is not looked at here. */
    private val units: ProfileUtil = mock(defaultAnswer = Answer { if (it.method.returnType == String::class.java) "x" else Mockito.RETURNS_DEFAULTS.answer(it) })
    private lateinit var sut: DryRun
    private val now = 1_800_000_000_000L
    private val person = DryRun.Person(
        basal = 1.0, isf = 45.0, ic = 10.0, target = 108.0, iCfg = ICfg("Fiasp", 55, 6.0, 1.0), maxIob = 6.0, maxBasal = 3.0, maxDailyBasal = 1.0, stopUnder = 72.0
    )

    @BeforeEach
    fun setUp() {
        sut = DryRun(DetermineBasalSMB(units, mock()))
    }

    private fun run(style: DryRun.Style, start: Double = 108.0, drift: Double = 0.0, carbs: Int = 0, bolus: Double = 0.0) = sut.run(person, DryRun.Scene(start, drift, carbs, bolus), style, now)

    @Test
    fun `in balance nothing happens`() {
        val steps = run(DryRun.Style.BASAL)
        assertThat(steps).hasSize(73)
        assertThat(steps.maxOf { it.glucose } - steps.minOf { it.glucose }).isLessThan(20.0)
        assertThat(steps.map { it.without }.distinct()).containsExactly(108.0)
    }

    @Test
    fun `a meal without a bolus goes less high with the app, and least with small doses`() {
        val basal = run(DryRun.Style.BASAL, carbs = 45)
        val smb = run(DryRun.Style.WITH_SMB, carbs = 45)
        assertThat(basal.maxOf { it.glucose }).isLessThan(basal.maxOf { it.without })
        assertThat(smb.maxOf { it.glucose }).isLessThan(basal.maxOf { it.glucose })
        assertThat(basal.sumOf { it.smb }).isEqualTo(0.0)
        assertThat(basal.maxOf { it.basal }).isAtMost(person.maxBasal)
        assertThat(smb.maxOf { it.iob }).isAtMost(person.maxIob + 0.5)
    }

    @Test
    fun `reduce only never gives more than the usual basal`() {
        val steps = run(DryRun.Style.REDUCE_ONLY, start = 250.0, carbs = 30)
        assertThat(steps.maxOf { it.basal }).isAtMost(person.basal)
        assertThat(steps.sumOf { it.smb }).isEqualTo(0.0)
    }

    @Test
    fun `too large a bolus makes the app stop the basal, and the low is less deep`() {
        val steps = run(DryRun.Style.BASAL, start = 126.0, carbs = 20, bolus = 4.0)
        assertThat(steps.minOf { it.basal }).isEqualTo(0.0)
        assertThat(steps.minOf { it.glucose }).isGreaterThan(steps.minOf { it.without })
    }
}
