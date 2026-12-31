package app.aaps.webui

import app.aaps.core.data.model.data.Block
import app.aaps.webui.WebUiRules.Segment
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class WebUiRulesTest {

    private val hour = 3_600_000L

    @Test
    fun `a missing reading leaves its slot empty`() {
        val newest = 100 * WebUiRules.SLOT_MS
        val times = listOf(newest, newest - 5 * 60_000L, newest - 15 * 60_000L)

        assertThat(WebUiRules.slots(times, newest, 5) { it }).containsExactly(newest, newest - 5 * 60_000L, null, newest - 15 * 60_000L, null).inOrder()
    }

    @Test
    fun `the reading nearest to the middle of the slot counts`() {
        val newest = 100 * WebUiRules.SLOT_MS
        val near = newest - WebUiRules.SLOT_MS + 10_000L
        val far = newest - WebUiRules.SLOT_MS - 60_000L

        assertThat(WebUiRules.slots(listOf(far, near), newest, 2) { it }[1]).isEqualTo(near)
    }

    @Test
    fun `blocks and segments are the same day both ways`() {
        val blocks = listOf(Block(6 * hour, 12.0), Block(5 * hour, 8.0), Block(13 * hour, 10.0))
        val segments = WebUiRules.segments(blocks)

        assertThat(segments).containsExactly(Segment(0, 12.0), Segment(360, 8.0), Segment(660, 10.0)).inOrder()
        assertThat(WebUiRules.blocks(segments)).isEqualTo(blocks)
    }

    @Test
    fun `equal neighbours are one segment`() {
        assertThat(WebUiRules.segments(listOf(Block(6 * hour, 1.0), Block(18 * hour, 1.0)))).containsExactly(Segment(0, 1.0))
    }

    @Test
    fun `segments that do not make a day are refused`() {
        assertThat(WebUiRules.blocks(emptyList())).isNull()
        assertThat(WebUiRules.blocks(listOf(Segment(60, 1.0)))).isNull()
        assertThat(WebUiRules.blocks(listOf(Segment(0, 1.0), Segment(0, 2.0)))).isNull()
        assertThat(WebUiRules.blocks(listOf(Segment(0, 1.0), Segment(1440, 2.0)))).isNull()
        assertThat(WebUiRules.blocks(listOf(Segment(0, 0.0)))).isNull()
        assertThat(WebUiRules.blocks(listOf(Segment(0, Double.NaN)))).isNull()
    }

    @Test
    fun `a syringe dose is never rounded up`() {
        assertThat(WebUiRules.downToStep(3.99, 0.5)).isEqualTo(3.5)
        assertThat(WebUiRules.downToStep(4.0, 0.5)).isEqualTo(4.0)
        assertThat(WebUiRules.downToStep(0.9, 1.0)).isEqualTo(0.0)
        assertThat(WebUiRules.downToStep(-2.0, 0.5)).isEqualTo(0.0)
    }

    @Test
    fun `the lock counts from the amount`() {
        assertThat(DoseLock.LARGE.applies(5.0)).isFalse()
        assertThat(DoseLock.LARGE.applies(5.05)).isTrue()
        assertThat(DoseLock.ALWAYS.applies(0.05)).isTrue()
        assertThat(DoseLock.OFF.applies(20.0)).isFalse()
    }

    @Test
    fun `a food without carbs is left out and not shown as zero`() {
        val foods = """{"foods":[
            {"foodId":"1","foodName":"Grovbrød","foodGroupId":"5.1","searchKeywords":["loff"],"portions":[{"portionName":"skive","portionUnit":"stk","quantity":40.0,"unit":"g"}],
             "constituents":[{"nutrientId":"Karbo","quantity":42.0,"unit":"g"}]},
            {"foodId":"2","foodName":"Ukjent","foodGroupId":"5","constituents":[{"nutrientId":"Karbo","sourceId":"50"}]}]}"""
        val groups = """{"foodGroups":[{"foodGroupId":"5","name":"Korn- og bakevarer"},{"foodGroupId":"5.1","name":"Brød","parentId":"5"},{"foodGroupId":"9","name":"Drikke"}]}"""

        val table = FoodTable.parse(foods, groups)

        assertThat(table.foods.map { it.name }).containsExactly("Grovbrød")
        assertThat(table.foods.single().group).isEqualTo("5")
        assertThat(table.foods.single().portions).containsExactly(FoodTable.Portion("Skive", 40.0))
        assertThat(table.groups).containsExactly("5" to "Korn- og bakevarer")
    }

    @Test
    fun `text for the page cannot end its own string`() {
        assertThat(asText("""{"a":"b\"c"}""" + "\u2028")).isEqualTo("\"{\\\"a\\\":\\\"b\\\\\\\"c\\\"}\\u2028\"")
    }

    @Test
    fun `a reading is late after one missing reading and old after two`() {
        val minute = 60_000L
        assertThat(WebUiRules.age(0L, 5 * minute)).isEqualTo(WebUiRules.Age.FRESH)
        assertThat(WebUiRules.age(0L, 6 * minute)).isEqualTo(WebUiRules.Age.LATE)
        assertThat(WebUiRules.age(0L, 12 * minute)).isEqualTo(WebUiRules.Age.OLD)
        assertThat(WebUiRules.nextAgeChange(0L, 2 * minute)).isEqualTo(6 * minute)
        assertThat(WebUiRules.nextAgeChange(0L, 6 * minute)).isEqualTo(12 * minute)
        assertThat(WebUiRules.nextAgeChange(0L, 12 * minute)).isNull()
    }

    @Test
    fun `the log knows what was asked for when the pod gave less`() {
        val asked = WebUiRules.readAsked(WebUiRules.writeAsked(listOf(WebUiRules.Asked(1_000_000L, 3.0, stopped = true), WebUiRules.Asked(9_000_000L, 1.0))))

        assertThat(WebUiRules.askedFor(0.55, 1_005_000L, asked)).isEqualTo(WebUiRules.Asked(1_000_000L, 3.0, stopped = true))
        assertThat(WebUiRules.askedFor(3.0, 1_005_000L, asked)).isNull()
        // Another dose, for example from the controller
        assertThat(WebUiRules.askedFor(0.55, 5_000_000L, asked)).isNull()
        assertThat(WebUiRules.readAsked("")).isEmpty()
        assertThat(WebUiRules.readAsked("x,y;5")).isEmpty()
    }

    @Test
    fun `the time until insulin is gone`() {
        assertThat(WebUiRules.stepsUntilGone(listOf(1.0, 0.2, 0.004, 0.0), 0.005)).isEqualTo(2)
        assertThat(WebUiRules.stepsUntilGone(listOf(-0.3, -0.1, 0.0), 0.005)).isEqualTo(2)
        assertThat(WebUiRules.stepsUntilGone(listOf(0.0, 0.0), 0.005)).isEqualTo(0)
        assertThat(WebUiRules.stepsUntilGone(listOf(1.0, 0.5), 0.005)).isNull()
    }

    @Test
    fun `a large dose is split in the fewest equal parts, and nothing is lost`() {
        assertThat(WebUiRules.split(12.0, 5.0)).containsExactly(4.0, 4.0, 4.0)
        assertThat(WebUiRules.split(5.0, 5.0)).containsExactly(5.0)
        for (pulses in 1..600) for (largest in listOf(2.0, 3.0, 5.0, 7.0, 10.0)) {
            val total = pulses * 0.05
            val parts = WebUiRules.split(total, largest)
            assertThat(parts.sum()).isWithin(1e-6).of(total)
            assertThat(parts.max()).isAtMost(largest + 1e-9)
            assertThat(parts.max() - parts.min()).isLessThan(0.051)
        }
    }

    @Test
    fun `doses whose labels would meet share one with the sum`() {
        assertThat(WebUiRules.together(listOf(10f to 0.5, 20f to 0.75, 300f to 4.25, 340f to 4.25, 380f to 0.65), 120f)).containsExactly(15f to 1.25, 340f to 9.15).inOrder()
        assertThat(WebUiRules.together(emptyList(), 120f)).isEmpty()
    }

    @Test
    fun `a number that is none does not make the text unreadable`() {
        assertThat(WebUiRules.validJson("""{"a":NaN,"b":[1.0,-Infinity,NaN],"c":"NaN og 3"}""")).isEqualTo("""{"a":null,"b":[1.0,null,null],"c":"NaN og 3"}""")
    }

    @Test
    fun `the spread is the lowest and the highest line at each time`() {
        assertThat(WebUiRules.spread(listOf(listOf(120, 130, 140), listOf(120, 110, 100)), 10)).containsExactly(110..130, 100..140).inOrder()
    }

    @Test
    fun `a line that ends early keeps its last value, and one line has no spread`() {
        assertThat(WebUiRules.spread(listOf(listOf(120, 130, 140), listOf(120, 110)), 10)).containsExactly(110..130, 110..140).inOrder()
        assertThat(WebUiRules.spread(listOf(listOf(120, 130, 140)), 10)).isEmpty()
        assertThat(WebUiRules.spread(emptyList(), 10)).isEmpty()
    }

    @Test
    fun `a refusal of the pod is told in a few words, and other errors lose the names of the code`() {
        assertThat(WebUiRules.podError("Feil: app.aaps.pump.omnipod.common.bledriver.comm.exceptions.MessageIOException: Could not read response: CommandReceiveError(msg=Pod rejected command or reported a fault: NakResponse{messageType=6, messageLength=3, nakErrorType=ILLEGAL_PARAM, alarmType=NONE})"))
            .isEqualTo("Podden avviste en innstilling (ILLEGAL_PARAM). Prøv igjen.")
        assertThat(WebUiRules.podError("Feil: app.aaps.pump.ScanException: No pod found")).isEqualTo("Feil: No pod found")
        assertThat(WebUiRules.podError("Podden er tilstoppet.")).isEqualTo("Podden er tilstoppet.")
        assertThat(WebUiRules.podError("")).isEmpty()
    }
}
