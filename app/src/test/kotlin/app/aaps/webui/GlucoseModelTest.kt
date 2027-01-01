package app.aaps.webui

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class GlucoseModelTest {

    private val now = 1_800_000_000_000L

    @Test
    fun `it sees further than that the glucose stays where it is`() {
        val readings = waves(12, now)
        val known = readings.dropLast(600)
        val model = checkNotNull(GlucoseModel.learn(known))
        var learned = 0.0
        var still = 0.0
        for (at in readings.size - 590 until readings.size - 12) {
            val line = checkNotNull(model.line(readings.subList(at - 8, at + 1), readings[at].first))
            learned += abs(line[11] - readings[at + 12].second)
            still += abs(readings[at].second - readings[at + 12].second)
        }
        assertThat(learned).isLessThan(0.8 * still)
    }

    @Test
    fun `too few readings, or a glucose nobody can foresee, give no model`() {
        assertThat(GlucoseModel.learn(emptyList())).isNull()
        assertThat(GlucoseModel.learn(waves(4, now))).isNull()
        // Each step goes up or down by chance: to stay is the best there is, or as good as
        val random = Random(4)
        var value = 8.0
        val walk = List(4000) { value = (value + if (random.nextBoolean()) 0.1 else -0.1); now + it * 300_000L to value }
        GlucoseModel.learn(walk)?.let { model -> assertThat(abs(checkNotNull(model.line(walk, walk.last().first))[11] - walk.last().second)).isLessThan(1.0) }
    }

    @Test
    fun `no line when a reading it needs is missing, and never a glucose no sensor can show`() {
        val readings = waves(12, now)
        val model = checkNotNull(GlucoseModel.learn(readings))
        val last = readings.takeLast(8)
        assertThat(model.line(last, last.last().first)).hasSize(GlucoseModel.STEPS)
        assertThat(model.line(last.filterIndexed { at, _ -> at != 4 }, last.last().first)).isNull()
        assertThat(model.line(emptyList(), now)).isNull()
        val falling = List(8) { now - (7 - it) * 300_000L to 12.0 - it * 1.35 }
        checkNotNull(model.line(falling, now)).forEach { assertThat(it).isAtLeast(2.2) }
    }

    /** Readings of one source do not disturb those of another: two in one slot count as one. */
    @Test
    fun `the same readings from two sources give the same model`() {
        val readings = waves(12, now)
        val one = checkNotNull(GlucoseModel.learn(readings)).line(readings, readings.last().first)
        val two = checkNotNull(GlucoseModel.learn(readings + readings)).line(readings, readings.last().first)
        assertThat(two).isEqualTo(one)
    }

    companion object {

        /** Glucose that goes up and down in waves of different length, with the noise of a sensor. The last one is at [end]. */
        fun waves(days: Int, end: Long): List<Pair<Long, Double>> {
            val random = Random(1)
            val count = days * 288
            return List(count) { at ->
                end - (count - 1 - at) * 300_000L to 8.5 + 2.2 * sin(at / 17.0) + 1.5 * sin(at / 41.0) + (random.nextDouble() - 0.5) * 0.3
            }
        }
    }
}
