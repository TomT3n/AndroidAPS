package app.aaps.webui

import app.aaps.core.data.model.GlucoseUnit
import app.aaps.core.data.model.ICfg
import app.aaps.core.data.model.PS
import app.aaps.core.data.model.data.Block
import app.aaps.core.data.model.data.TargetBlock
import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import java.time.ZoneId

class PatternsTest {

    private val minute = 60_000L
    private val hour = 60 * minute
    private val day = 24 * hour

    /** Midnight */
    private val start = 1_800_000_000_000L / day * day
    private val sut = Patterns(3.9, 10.0, ZoneId.of("UTC"))

    /** [days] days with a reading every five minutes. [value] gets the ms since [start]. */
    private fun every5(days: Int, value: (Long) -> Double) = (0 until days * 288).map { Statistics.Reading(start + it * 5 * minute, value(it * 5 * minute)) }

    private fun again(readings: List<Statistics.Reading>, meals: List<Pair<Long, Double>> = emptyList(), doses: List<Pair<Long, Double>> = emptyList()) =
        sut.again(readings, meals, doses).getValue("r").jsonArray.map { it.jsonObject }.associate { it.text("k") to Triple(it.getValue("n").jsonPrimitive.int, it.getValue("av").jsonPrimitive.int, it.text("del")) }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.contentOrNull

    @Test
    fun `a low belongs to one dose, and parts of a dose are one dose`() {
        // Low from 14:00 to 14:30 each day
        val readings = every5(4) { if (it % day in 14 * hour..14 * hour + 30 * minute) 3.2 else 6.0 }
        val doses = (0 until 4).flatMap { listOf(9 * hour, 12 * hour, 12 * hour + 5 * minute, 18 * hour).map { at -> start + it * day + at to 3.0 } }
        // The last dose of the last day has the whole time after it too
        assertThat(again(readings, doses = doses)["dose"]).isEqualTo(Triple(4, 12, "2"))
    }

    @Test
    fun `a small dose, and a low long after one, do not count`() {
        val readings = every5(1) { if (it in 14 * hour..15 * hour) 3.2 else 6.0 }
        assertThat(again(readings, doses = listOf(start + 9 * hour to 3.0, start + 13 * hour to 0.2))["dose"]).isEqualTo(Triple(0, 1, null))
    }

    @Test
    fun `the nights with a low are counted once each`() {
        val readings = every5(3) { if (it < day && it % hour < 20 * minute) 3.0 else 6.0 }
        assertThat(again(readings)["natt"]).isEqualTo(Triple(1, 3, null))
    }

    @Test
    fun `a rise soon after a meal and a late one are two things`() {
        // Two meals at noon: day 1 rises at once, day 2 after three hours, day 3 not at all
        val readings = every5(3) {
            val at = it % day
            when {
                it / day == 0L && at in 13 * hour..14 * hour -> 12.0
                it / day == 1L && at in 15 * hour..16 * hour -> 12.0
                else                                         -> 6.0
            }
        }
        val meals = (0 until 3).map { start + it * day + 12 * hour to 50.0 }
        val found = again(readings, meals)
        assertThat(found["mat"]).isEqualTo(Triple(1, 3, null))
        assertThat(found["sen"]).isEqualTo(Triple(1, 3, null))
        // Another meal in between: nobody can tell which one it was
        assertThat(again(readings, meals + (start + 13 * hour to 30.0))["mat"]).isEqualTo(Triple(0, 3, null))
    }

    @Test
    fun `a high counts once when it lasts for three hours, and a gap ends it`() {
        val readings = every5(2) { if (it % day in 18 * hour..22 * hour) 13.0 else 7.0 }
        assertThat(again(readings)["hoyt"]!!.first).isEqualTo(2)
        assertThat(again(readings.filterNot { (it.time - start) % day in 20 * hour..20 * hour + 30 * minute })["hoyt"]!!.first).isEqualTo(0)
    }

    @Test
    fun `without readings nothing is said`() {
        assertThat(again(emptyList(), listOf(start to 40.0), listOf(start to 4.0)).values.map { it.first to it.second }.toSet()).containsExactly(0 to 0)
    }

    private fun switch(at: Long, basal: Double = 1.0, ratio: Double = 10.0, percentage: Int = 100, duration: Long = 0) = PS(
        timestamp = at, basalBlocks = listOf(Block(day, basal)), isfBlocks = listOf(Block(day, 2.0)), icBlocks = listOf(Block(day, ratio)), targetBlocks = listOf(TargetBlock(day, 6.0, 6.0)),
        glucoseUnit = GlucoseUnit.MMOL, profileName = "Test", timeshift = 0, percentage = percentage, duration = duration, iCfg = ICfg("Test", 75, 5.0, 1.0)
    )

    @Test
    fun `only a change that was meant to last counts, and two on one day are one`() {
        val changes = Patterns.changesOf(
            listOf(switch(start), switch(start + day), switch(start + 2 * day, percentage = 80, duration = hour), switch(start + 10 * day, basal = 1.2), switch(start + 10 * day + hour, basal = 1.2, ratio = 9.0))
        )
        assertThat(changes).hasSize(1)
        assertThat(changes[0].what).containsExactly("basal", "karbo")
        assertThat(changes[0].from to changes[0].to).isEqualTo(start + 10 * day to start + 10 * day + hour)
    }

    @Test
    fun `the time before and after ends at the next change, and needs three days`() {
        val changes = listOf(Patterns.Change(start + 10 * day, start + 10 * day, setOf("basal")), Patterns.Change(start + 15 * day, start + 15 * day, setOf("korr")))
        val now = start + 17 * day
        val shown = sut.changes(changes, every5(17) { if (it < 10 * day) 12.0 else 6.0 }, now).getValue("e").jsonArray.map { it.jsonObject }
        fun JsonObject.number(part: String, key: String) = getValue(part).jsonObject.getValue(key).jsonPrimitive.double
        // The newest first. It has only two days after it
        assertThat(shown[0].containsKey("a")).isFalse()
        assertThat(shown[0].number("f", "d")).isEqualTo(5.0)
        assertThat(listOf(shown[1].number("f", "ok"), shown[1].number("a", "ok"), shown[1].number("a", "d"))).containsExactly(0.0, 1.0, 5.0).inOrder()
    }
}
