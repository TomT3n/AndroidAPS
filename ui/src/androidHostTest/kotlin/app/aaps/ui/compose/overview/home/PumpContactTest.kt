package app.aaps.ui.compose.overview.home

import app.aaps.ui.compose.overview.graphs.ChartConfig
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** The home screen must not say "connected" about a pod that has not answered lately. */
class PumpContactTest {

    private val now = 1_800_000_000_000L
    private fun minutesAgo(minutes: Int) = now - minutes * 60_000L

    @Test
    fun `an answer within the normal reading time is fresh`() {
        assertThat(pumpContact(true, minutesAgo(0), now)).isEqualTo(PumpContact.FRESH)
        assertThat(pumpContact(true, minutesAgo(20), now)).isEqualTo(PumpContact.FRESH)
    }

    @Test
    fun `missing readings are late and then lost`() {
        assertThat(pumpContact(true, minutesAgo(25), now)).isEqualTo(PumpContact.LATE)
        assertThat(pumpContact(true, minutesAgo(46), now)).isEqualTo(PumpContact.LOST)
        assertThat(pumpContact(true, minutesAgo(600), now)).isEqualTo(PumpContact.LOST)
    }

    @Test
    fun `no pod or no answer yet is no contact`() {
        assertThat(pumpContact(false, minutesAgo(1), now)).isEqualTo(PumpContact.NONE)
        assertThat(pumpContact(true, 0L, now)).isEqualTo(PumpContact.NONE)
    }

    @Test
    fun `a time in the future is not contact, but a small clock step is`() {
        assertThat(pumpContact(true, now + 30_000L, now)).isEqualTo(PumpContact.FRESH)
        assertThat(pumpContact(true, now + 3_600_000L, now)).isEqualTo(PumpContact.LOST)
    }

    @Test
    fun `the graph always holds the limits and each reading`() {
        val limits = ChartConfig(highMark = 10.0, lowMark = 3.9)
        val (bottom, top) = verticalRange(listOf(2.2, 19.4), limits)
        assertThat(bottom).isLessThan(2.2)
        assertThat(top).isGreaterThan(19.4)
        val (emptyBottom, emptyTop) = verticalRange(emptyList(), limits)
        assertThat(emptyBottom).isLessThan(3.9)
        assertThat(emptyTop).isGreaterThan(10.0)
    }
}
