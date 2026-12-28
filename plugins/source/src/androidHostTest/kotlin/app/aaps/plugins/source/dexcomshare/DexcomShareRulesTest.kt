package app.aaps.plugins.source.dexcomshare

import app.aaps.core.data.model.TrendArrow
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class DexcomShareRulesTest {

    private val now = 1_800_000_000_000L
    private val min = 60_000L
    private val ok = ShareResult.Readings(emptyList())
    private val failed = ShareResult.Failed("x")

    @Test
    fun `asks shortly after the next reading is due`() {
        assertThat(DexcomShareRules.nextWait(now, now - 1 * min, ok)).isEqualTo(4 * min + 20_000)
    }

    @Test
    fun `asks often when a reading is late, and less often after some time`() {
        assertThat(DexcomShareRules.nextWait(now, now - 6 * min, ok)).isEqualTo(30_000)
        assertThat(DexcomShareRules.nextWait(now, now - 60 * min, failed)).isEqualTo(2 * min)
        assertThat(DexcomShareRules.nextWait(now, null, ok)).isEqualTo(2 * min)
    }

    @Test
    fun `does not ask again after a refused login`() {
        assertThat(DexcomShareRules.nextWait(now, now, ShareResult.LoginRefused)).isNull()
    }

    @Test
    fun `a reading in the future does not stop the reading for long`() {
        assertThat(DexcomShareRules.nextWait(now, now + 600 * min, ok)).isEqualTo(5 * min)
    }

    @Test
    fun `asks back to the last stored reading`() {
        assertThat(DexcomShareRules.minutesToRead(now, now - 5 * min)).isEqualTo(15)
        assertThat(DexcomShareRules.minutesToRead(now, now - 3000 * min)).isEqualTo(1440)
        assertThat(DexcomShareRules.minutesToRead(now, null)).isEqualTo(1440)
    }

    @Test
    fun `the same measurement is not stored twice`() {
        val readings = listOf(now - 10 * min, now - 5 * min, now, now + 10 * min).map { ShareReading(it, 100.0, TrendArrow.FLAT) }
        val stored = listOf(now - 10 * min, now - 5 * min + 40_000)
        assertThat(DexcomShareRules.notStored(readings, stored, now).map { it.timestamp }).containsExactly(now)
    }

    @Test
    fun `the notification is used only when the server has no reading`() {
        assertThat(DexcomShareRules.useNotification(now, now, now - 5 * min, failed)).isTrue()
        assertThat(DexcomShareRules.useNotification(now, now, now - 20_000, failed)).isFalse()
        assertThat(DexcomShareRules.useNotification(now + 10_000, now, now - 5 * min, ok)).isFalse()
        assertThat(DexcomShareRules.useNotification(now + 70_000, now, now - 5 * min, ok)).isTrue()
    }
}
