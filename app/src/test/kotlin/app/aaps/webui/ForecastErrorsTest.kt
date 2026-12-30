package app.aaps.webui

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ForecastErrorsTest {

    @Test
    fun `with nothing measured the forecast gets wider with the time`() {
        val none = ForecastErrors.read("")
        val widths = (1..ForecastErrors.STEPS).map { none.width(it, false) }
        assertThat(widths).isInStrictOrder()
        assertThat(widths.last()).isEqualTo(3.0)
    }

    @Test
    fun `a few good hours do not make it look sure`() {
        var errors = ForecastErrors.read("")
        repeat(ForecastErrors.ENOUGH - 1) { errors = errors.with(12, false, 0.1) }
        assertThat(errors.width(12, false)).isEqualTo(3.0)
        errors = errors.with(12, false, 0.1)
        assertThat(errors.width(12, false)).isEqualTo(0.2)
    }

    @Test
    fun `it is wider at once when the errors are large`() {
        var errors = ForecastErrors.read("")
        repeat(20) { errors = errors.with(6, false, 4.0) }
        assertThat(errors.width(6, false)).isWithin(0.01).of(5.12)
        assertThat(errors.width(5, false)).isEqualTo(1.4)
    }

    @Test
    fun `it is the same after it was written and read`() {
        val errors = ForecastErrors.read("").with(1, false, 2.0).with(12, false, 6.0).with(13, false, 9.0).with(0, false, 9.0)
        val again = ForecastErrors.read(errors.write())
        assertThat(again.write()).isEqualTo(errors.write())
        assertThat(again.width(12, false)).isEqualTo(errors.width(12, false))
    }

    @Test
    fun `what cannot be read starts from nothing`() =
        listOf("x", "1,2;3", "NaN,4", "-1,0,2;".repeat(24), "1.0,600;".repeat(12)).forEach { assertThat(ForecastErrors.read(it).width(1, false)).isEqualTo(0.3) }

    @Test
    fun `the hours with food or a dose do not make the quiet ones wider`() {
        var errors = ForecastErrors.read("")
        repeat(ForecastErrors.ENOUGH) { errors = errors.with(12, false, 0.5).with(12, true, 4.0) }
        assertThat(errors.width(12, false)).isWithin(0.01).of(0.64)
        assertThat(errors.width(12, true)).isWithin(0.01).of(5.12)
    }

    @Test
    fun `it tells if the values were higher or lower, but not from a few`() {
        var errors = ForecastErrors.read("")
        repeat(ForecastErrors.ENOUGH_TO_TELL - 1) { errors = errors.with(6, it % 2 == 0, if (it % 4 < 2) 2.0 else -1.0) }
        assertThat(errors.hits(6)).isNull()
        errors = errors.with(6, true, -1.0)
        assertThat(errors.hits(6)!!.lean).isWithin(0.01).of(0.5)
        assertThat(errors.hits(6)!!.width).isWithin(0.01).of(2.02)
        assertThat(errors.hits(12)).isNull()
    }
}
