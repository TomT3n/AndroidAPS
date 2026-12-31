package app.aaps.webui

import android.app.NotificationManager
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class AlarmReachTest {

    private fun block(notificationsOn: Boolean = true, filter: Int = NotificationManager.INTERRUPTION_FILTER_ALL, alarmsAllowed: Boolean = true, volume: Int = 5) =
        AlarmReach.block(notificationsOn, filter, { alarmsAllowed }, volume)

    @Test
    fun `an ordinary phone lets the alarms through`() {
        assertThat(block()).isNull()
    }

    @Test
    fun `Do Not Disturb that lets alarms through is no problem`() {
        assertThat(block(filter = NotificationManager.INTERRUPTION_FILTER_PRIORITY)).isNull()
        assertThat(block(filter = NotificationManager.INTERRUPTION_FILTER_ALARMS)).isNull()
    }

    @Test
    fun `Do Not Disturb that stops alarms is told, and not as the volume`() {
        assertThat(block(filter = NotificationManager.INTERRUPTION_FILTER_NONE, volume = 0)).isEqualTo(AlarmBlock.DO_NOT_DISTURB)
        assertThat(block(filter = NotificationManager.INTERRUPTION_FILTER_PRIORITY, alarmsAllowed = false, volume = 0)).isEqualTo(AlarmBlock.DO_NOT_DISTURB)
    }

    @Test
    fun `the rule for alarms counts only while Do Not Disturb is on`() {
        assertThat(block(alarmsAllowed = false)).isNull()
    }

    @Test
    fun `no volume and no notifications are told`() {
        assertThat(block(volume = 0)).isEqualTo(AlarmBlock.VOLUME)
        assertThat(block(notificationsOn = false, volume = 0)).isEqualTo(AlarmBlock.NOTIFICATIONS)
    }
}
