package app.aaps.webui

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId

class StatisticsTest {

    private val minute = 60_000L
    private val zone = ZoneId.of("UTC")

    /** Midnight */
    private val now = 1_800_000_000_000L / 86_400_000L * 86_400_000L
    private val sut = Statistics(3.9, 10.0, zone)

    private fun every5(days: Int, value: (Long) -> Double) = (days * 288 - 1 downTo 0).map { back -> (now - back * 5 * minute).let { Statistics.Reading(it, value(it)) } }
    private fun hour(time: Long) = time / (60 * minute) % 24
    private fun of(days: Int, list: List<Statistics.Reading>, before: List<Statistics.Reading> = emptyList()) = sut.of(days, now, list, before, emptyList(), null)
    private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.double

    @Test
    fun `the shares are one together and the lines belong to the target`() {
        val values = listOf(2.9, 3.0, 3.8, 3.9, 10.0, 10.1, 13.9, 14.0)
        val shares = of(1, values.mapIndexed { i, v -> Statistics.Reading(now - i * 5 * minute, v) }).getValue("z").jsonObject.mapValues { it.value.jsonPrimitive.double * 8 }
        assertThat(shares).isEqualTo(mapOf("vl" to 1.0, "l" to 2.0, "ok" to 2.0, "h" to 2.0, "vh" to 1.0))
    }

    @Test
    fun `the weakest part of the day is found`() {
        val parts = of(14, every5(14) { if (hour(it) >= 18) 12.0 else 6.0 }).getValue("b").jsonArray.map { it.jsonPrimitive.double }
        assertThat(parts).isEqualTo(listOf(1.0, 1.0, 1.0, 0.0))
    }

    @Test
    fun `a single low reading is no low, and a gap ends one`() {
        fun lows(vararg values: Pair<Int, Double>) = sut.lows(values.map { (at, value) -> Statistics.Reading(now + at * minute, value) })
        assertThat(lows(0 to 5.0, 5 to 3.5, 10 to 5.0)).isEmpty()
        assertThat(lows(0 to 5.0, 5 to 3.5, 10 to 3.4, 15 to 3.6, 20 to 5.0)).containsExactly(now + 5 * minute..now + 15 * minute)
        assertThat(lows(0 to 3.5, 5 to 3.5, 10 to 3.5, 40 to 3.5, 45 to 3.5, 50 to 3.5)).hasSize(2)
    }

    @Test
    fun `it is compared with the time before only when there is enough of it`() {
        val good = every5(7) { 6.0 }
        assertThat(of(7, good, good).number("f")).isEqualTo(1.0)
        assertThat(of(7, good, good.take(1399)).getValue("f")).isEqualTo(JsonNull)
    }

    @Test
    fun `the GMI needs ten days, and the page is told how many days there are`() {
        val week = of(14, every5(7) { 8.0 })
        assertThat(week.getValue("gmi")).isEqualTo(JsonNull)
        assertThat(week.getValue("n").jsonPrimitive.int).isAtMost(8)
        assertThat(of(14, every5(14) { 8.0 }).number("gmi")).isWithin(0.01).of(6.76)
    }

    @Test
    fun `without a reading there are no numbers, only the insulin`() {
        val empty = sut.of(7, now, emptyList(), emptyList(), listOf(Statistics.Day(LocalDate.of(2026, 12, 1), 20.0, 10.0)), 100.0)
        assertThat(empty.keys).containsExactly("ok", "d", "ins", "kh")
    }
}
