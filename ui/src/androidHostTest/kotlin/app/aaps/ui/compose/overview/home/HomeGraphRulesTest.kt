package app.aaps.ui.compose.overview.home

import app.aaps.core.interfaces.overview.graph.BgDataPoint
import app.aaps.core.interfaces.overview.graph.BgRange
import app.aaps.core.interfaces.overview.graph.BgType
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class HomeGraphRulesTest {

    private val now = 1_800_000_000_000L
    private val min = 60_000L
    private fun point(minutes: Int, type: BgType = BgType.REGULAR) = BgDataPoint(now + minutes * min, 6.0, BgRange.IN_RANGE, type)

    @Test
    fun `the finger marks the nearest reading`() {
        val readings = listOf(point(-10), point(-5), point(0))
        assertThat(nearestReading(readings, now - 6 * min)).isEqualTo(point(-5))
        assertThat(nearestReading(readings, now + 60 * min)).isEqualTo(point(0))
        assertThat(nearestReading(emptyList(), now)).isNull()
    }

    @Test
    fun `one line of the prediction is shown, for one hour`() {
        val all = listOf(
            point(5, BgType.IOB_PREDICTION), point(5, BgType.COB_PREDICTION), point(65, BgType.COB_PREDICTION), point(-5, BgType.COB_PREDICTION), point(10, BgType.ZT_PREDICTION)
        )
        assertThat(homePrediction(all, now)).containsExactly(point(5, BgType.COB_PREDICTION))
        assertThat(homePrediction(all.filter { it.type != BgType.COB_PREDICTION }, now)).containsExactly(point(5, BgType.IOB_PREDICTION))
        assertThat(homePrediction(emptyList(), now)).isEmpty()
    }
}
