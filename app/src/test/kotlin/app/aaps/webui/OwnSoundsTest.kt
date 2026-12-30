package app.aaps.webui

import app.aaps.core.interfaces.alerts.BgAlert
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class OwnSoundsTest {

    @Test
    fun `a file is known by its name, whatever a download added to it`() {
        val names = mapOf(
            "urgent_low_soon.mp3" to BgAlert.PREDICTED_LOW, "48bdea5f-urgent_low_soon.mp3" to BgAlert.PREDICTED_LOW, "urgent_low.wav" to BgAlert.URGENT_LOW, "Urgent Low (1).wav" to BgAlert.URGENT_LOW,
            "low_alert.wav" to BgAlert.LOW, "high_alert (2).wav" to BgAlert.HIGH, "rise_rate.wav" to BgAlert.RISING_FAST, "fall_rate.wav" to BgAlert.FALLING_FAST, "signal_loss_alert.wav" to BgAlert.STALE
        )
        names.forEach { (name, kind) -> assertThat(OwnSounds.kindOf(OwnSounds.plainName(name))).isEqualTo(kind) }
        assertThat(OwnSounds.kindOf(OwnSounds.plainName("sang.mp3"))).isNull()
        assertThat(OwnSounds.titleOf(OwnSounds.plainName("Min sang.mp3"))).isEqualTo("Min sang")
    }

    @Test
    fun `a name cannot lead out of the folder`() {
        assertThat(OwnSounds.plainName("../../databases/x.wav")).isEqualTo("databases_x")
    }
}
