package app.aaps.plugins.sync.tidepool.comm

import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.receivers.ReceiverStatusStore
import app.aaps.core.interfaces.resources.TextResolver
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.plugins.sync.tidepool.keys.TidepoolBooleanKey
import app.aaps.plugins.sync.tidepool.keys.TidepoolStringKey
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Tests for [TidepoolConnectivitySettings]: the user can let Tidepool wait for WiFi and a charger.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TidepoolConnectivitySettingsTest {

    private val preferences: Preferences = mock()
    private val tidepoolCellular = MutableStateFlow(true)

    @BeforeEach
    fun setUp() {
        // Every key is observed when the settings are built
        listOf(
            TidepoolBooleanKey.UseRoaming, TidepoolBooleanKey.UseWifi,
            TidepoolBooleanKey.UseOnBattery, TidepoolBooleanKey.UseOnCharging
        ).forEach { whenever(preferences.observe(it)).thenReturn(MutableStateFlow(true)) }
        whenever(preferences.observe(TidepoolBooleanKey.UseCellular)).thenReturn(tidepoolCellular)
        whenever(preferences.observe(TidepoolStringKey.WifiSsids)).thenReturn(MutableStateFlow(""))

        // Only WiFi while charging, at "home".
        whenever(preferences.get(TidepoolBooleanKey.UseCellular)).thenReturn(false)
        whenever(preferences.get(TidepoolBooleanKey.UseRoaming)).thenReturn(false)
        whenever(preferences.get(TidepoolBooleanKey.UseWifi)).thenReturn(true)
        whenever(preferences.get(TidepoolStringKey.WifiSsids)).thenReturn("home")
        whenever(preferences.get(TidepoolBooleanKey.UseOnBattery)).thenReturn(false)
        whenever(preferences.get(TidepoolBooleanKey.UseOnCharging)).thenReturn(true)
    }

    @Test
    fun `reads its own settings`() {
        val sut = TidepoolConnectivitySettings(preferences)

        assertThat(sut.useCellular).isFalse()
        assertThat(sut.useRoaming).isFalse()
        assertThat(sut.useWifi).isTrue()
        assertThat(sut.wifiSsids).isEqualTo("home")
        assertThat(sut.useOnBattery).isFalse()
        assertThat(sut.useOnCharging).isTrue()
    }

    @Test
    fun `waits for WiFi and a charger`() {
        val receiverStatusStore: ReceiverStatusStore = mock()
        whenever(receiverStatusStore.networkStatusFlow).thenReturn(MutableStateFlow(null))
        whenever(receiverStatusStore.chargingStatusFlow).thenReturn(MutableStateFlow(null))
        val logger: AAPSLogger = mock()
        val rh: TextResolver = mock()
        val tidepool = TidepoolReceiverDelegate(logger, rh, preferences, receiverStatusStore)

        val cellular = ReceiverStatusStore.NetworkStatus(mobileConnected = true)
        assertThat(tidepool.calculateStatus(cellular)).isFalse()
        assertThat(tidepool.calculateStatus(ReceiverStatusStore.NetworkStatus(wifiConnected = true, ssid = "home"))).isTrue()
        assertThat(tidepool.calculateStatus(ReceiverStatusStore.NetworkStatus(wifiConnected = true, ssid = "cafe"))).isFalse()
        assertThat(tidepool.calculateStatus(ReceiverStatusStore.ChargingStatus(isCharging = false, batteryLevel = 50))).isFalse()
        assertThat(tidepool.calculateStatus(ReceiverStatusStore.ChargingStatus(isCharging = true, batteryLevel = 50))).isTrue()
    }

    @Test
    fun `a change of a Tidepool setting is reported`() = runTest(UnconfinedTestDispatcher()) {
        val sut = TidepoolConnectivitySettings(preferences)
        val change = async { sut.networkSettingChanges.first() }

        tidepoolCellular.value = false

        change.await() // only returns when the change was reported
        assertThat(change.isCompleted).isTrue()
    }
}
