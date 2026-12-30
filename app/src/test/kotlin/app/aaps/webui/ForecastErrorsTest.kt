package app.aaps.webui

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ForecastErrorsTest {

    @Test
    fun `with nothing measured the forecast gets wider with the time`() {
        val none = ForecastErrors.read("")
        val widths = (1..ForecastErrors.STEPS).map { none.width(it) }
        assertThat(widths).isInStrictOrder()
        assertThat(widths.last()).isEqualTo(3.0)
    }

    @Test
    fun `a few good hours do not make it look sure`() {
        var errors = ForecastErrors.read("")
        repeat(ForecastErrors.ENOUGH - 1) { errors = errors.with(12, 0.1) }
        assertThat(errors.width(12)).isEqualTo(3.0)
        errors = errors.with(12, 0.1)
        assertThat(errors.width(12)).isEqualTo(0.2)
    }

    @Test
    fun `it is wider at once when the errors are large`() {
        var errors = ForecastErrors.read("")
        repeat(20) { errors = errors.with(6, 4.0) }
        assertThat(errors.width(6)).isWithin(0.01).of(5.12)
        assertThat(errors.width(5)).isEqualTo(1.4)
    }

    @Test
    fun `it is the same after it was written and read`() {
        val errors = ForecastErrors.read("").with(1, 2.0).with(12, 6.0).with(13, 9.0).with(0, 9.0)
        val again = ForecastErrors.read(errors.write())
        assertThat(again.write()).isEqualTo(errors.write())
        assertThat(again.width(12)).isEqualTo(errors.width(12))
    }

    @Test
    fun `what cannot be read starts from nothing`() =
        listOf("x", "1,2;3", "NaN,4", "-1,2;".repeat(12)).forEach { assertThat(ForecastErrors.read(it).width(1)).isEqualTo(0.3) }
}
