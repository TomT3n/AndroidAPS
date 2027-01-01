package app.aaps.webui

import app.aaps.core.interfaces.aps.APSResult
import app.aaps.core.interfaces.aps.CurrentTemp
import app.aaps.core.interfaces.aps.Loop
import app.aaps.core.interfaces.aps.RT
import app.aaps.webui.SuggestionText.Facts
import app.aaps.webui.SuggestionText.reason
import app.aaps.webui.SuggestionText.title
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class SuggestionTextTest {

    private val facts = Facts(
        rate = 0.4, minutes = 30, normal = 0.85, running = null, active = 2.1, carbs = 0.0, now = 7.0, change = 0.0, expected = 5.1, target = 6.7
    )

    @Test
    fun `a stop says how long, and that active insulin is the reason`() {
        val stop = facts.copy(rate = 0.0, minutes = 120, active = 6.2, now = 13.5, limit = 4.5)
        assertThat(title(stop)).isEqualTo("Stopp basalen i 2 timer")
        assertThat(reason(stop)).isEqualTo("Du har 6,2 E aktivt insulin og ingen aktive karbohydrater. Blodsukkeret kan falle under 4,5.")
        assertThat(reason(stop.copy(active = 4.8, carbs = 12.3))).isEqualTo("Du har 4,8 E aktivt insulin og 12 g aktive karbohydrater. Blodsukkeret kan falle under 4,5.")
        assertThat(title(stop.copy(minutes = 60))).isEqualTo("Stopp basalen i 1 time")
        assertThat(title(stop.copy(minutes = 90))).isEqualTo("Stopp basalen i 1 time og 30 min")
        assertThat(title(stop.copy(running = 0.0))).isEqualTo("Hold basalen stoppet i 2 timer")
    }

    @Test
    fun `little active insulin is not given as the reason for a low`() {
        val stop = facts.copy(rate = 0.0, active = 0.1, limit = 4.5)
        assertThat(reason(stop.copy(change = -0.4))).isEqualTo("Blodsukkeret faller og kan komme under 4,5.")
        assertThat(reason(stop)).isEqualTo("Blodsukkeret kan falle under 4,5.")
        assertThat(reason(stop.copy(now = 4.1, active = 3.0))).isEqualTo("Blodsukkeret er under 4,5.")
    }

    @Test
    fun `less and more basal say what the glucose is expected to be`() {
        assertThat(title(facts)).isEqualTo("Senk basalen til 0,40 E/t i 30 min")
        assertThat(reason(facts)).isEqualTo("Du har 2,1 E aktivt insulin og ingen aktive karbohydrater. Forventet blodsukker er 5,1, under målet på 6,7.")

        val more = facts.copy(rate = 1.6, active = 1.0, carbs = 25.0, expected = 11.4)
        assertThat(title(more)).isEqualTo("Øk basalen til 1,60 E/t i 30 min")
        assertThat(reason(more)).isEqualTo("Du har 1,0 E aktivt insulin og 25 g aktive karbohydrater. Forventet blodsukker er 11,4, over målet på 6,7.")
        assertThat(reason(more.copy(active = -0.4))).startsWith("Du har 25 g aktive karbohydrater og ikke noe aktivt insulin.")
        assertThat(reason(more.copy(active = -0.4, carbs = 0.0))).startsWith("Du har verken aktivt insulin eller aktive karbohydrater.")
    }

    /** From a stopped basal to a low one is an increase, but it is still less than normal. Neither word would be right. */
    @Test
    fun `a change that is more than now but less than normal is not called an increase`() {
        assertThat(title(facts.copy(running = 0.0))).isEqualTo("Sett basalen til 0,40 E/t i 30 min")
        assertThat(title(facts.copy(rate = 1.2, running = 2.0))).isEqualTo("Sett basalen til 1,20 E/t i 30 min")
        assertThat(title(facts.copy(normal = null))).isEqualTo("Sett basalen til 0,40 E/t i 30 min")
    }

    @Test
    fun `back to the normal basal`() {
        assertThat(title(facts.copy(rate = 0.0, minutes = 0, running = 0.0))).isEqualTo("Tilbake til vanlig basal, 0,85 E/t")
        assertThat(title(facts.copy(rate = 0.85, running = 0.0))).isEqualTo("Tilbake til vanlig basal, 0,85 E/t")
        assertThat(reason(facts.copy(expected = 6.8))).isEqualTo("Forventet blodsukker er nær målet på 6,7.")
        assertThat(reason(facts.copy(active = 7.1, expected = 9.0, mostActive = 7.0))).isEqualTo("Aktivt insulin er 7,1 E, over grensen på 7,0 E.")
        assertThat(reason(facts.copy(sensorUnusable = true))).isEqualTo("Sensorverdien er for gammel eller usikker til å regne med.")
    }

    @Test
    fun `a number no glucose can have is not shown as one`() {
        assertThat(reason(facts.copy(expected = -3.0))).contains("Forventet blodsukker er under 2,2, under målet")
        assertThat(reason(facts.copy(expected = 30.0))).contains("Forventet blodsukker er over 22,2, over målet")
    }

    /** The text of the suggestion the user could not read, 2027-01-01. */
    @Test
    fun `the limit is read from the reason of the algorithm, and the rest from its figures`() {
        fun run(text: String, early: Boolean = false): Loop.LastRun {
            val result: APSResult = mock()
            whenever(result.rate).thenReturn(0.0)
            whenever(result.duration).thenReturn(120)
            whenever(result.reason).thenReturn(text)
            whenever(result.targetBG).thenReturn(120.0)
            whenever(result.stoppedEarly).thenReturn(early)
            whenever(result.rawData()).thenReturn(RT(runningDynamicIsf = false, eventualBG = -140.0, IOB = 12.4, COB = 0.0))
            val request: APSResult = mock()
            whenever(request.currentTemp).thenReturn(CurrentTemp(duration = 0, rate = 0.0, minutesrunning = null))
            return Loop.LastRun().also { it.request = request; it.constraintsProcessed = result }
        }

        val read = checkNotNull(SuggestionText.facts(run("COB: 0, Dev: 1,6, BGI: −0,4, ISF: 1,7, CR: 5, Target: 6,7, minPredBG −7,3, minGuardBG −7,8, IOBpredBG 2,2, UAMpredBG 2,2; minGuardBG −7,8 < 4,5")))
        assertThat(read.limit).isEqualTo(4.5)
        assertThat(read.running).isNull()
        assertThat(title(read)).isEqualTo("Stopp basalen i 2 timer")
        assertThat(reason(read)).isEqualTo("Du har 12,4 E aktivt insulin og ingen aktive karbohydrater. Blodsukkeret kan falle under 4,5.")

        assertThat(checkNotNull(SuggestionText.facts(run("minGuardBG 60 < 81"))).limit).isWithin(0.05).of(4.5)
        assertThat(checkNotNull(SuggestionText.facts(run("IOB 7.1 > max_iob 7.0, temp"))).mostActive).isEqualTo(7.0)
        assertThat(checkNotNull(SuggestionText.facts(run("Eventual BG 9,0 >= 6,7, "))).limit).isNull()
        assertThat(reason(checkNotNull(SuggestionText.facts(run("BG data is too old", early = true))))).startsWith("Sensorverdien")

        // The notification of the phone says the same as the page, but these words do not cover a dose
        val stop = run("minGuardBG −7,8 < 4,5")
        assertThat(SuggestionText.sentence(stop)).isEqualTo("Stopp basalen i 2 timer. Du har 12,4 E aktivt insulin og ingen aktive karbohydrater. Blodsukkeret kan falle under 4,5.")
        whenever(checkNotNull(stop.constraintsProcessed).isBolusRequested).thenReturn(true)
        assertThat(SuggestionText.sentence(stop)).isNull()
        assertThat(SuggestionText.sentence(Loop.LastRun())).isNull()
    }
}
