package app.aaps.plugins.constraints.objectives

import app.aaps.annotations.OpenForTesting
import app.aaps.core.interfaces.local.LocaleDependentSetting
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.utils.DateUtil
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.security.SecureRandom

/**
 * {@hide}
 *
 *
 * Simple SNTP client class for retrieving network time.
 *
 *
 * Sample usage:
 * <pre>SntpClient client = new SntpClient();
 * if (client.requestTime("time.foo.com")) {
 * long now = client.getNtpTime() + elapsedRealtime() - client.getNtpTimeReference();
 * }
</pre> *
 */
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
@OpenForTesting
@Inject
class JvmSntpClient(
    private val aapsLogger: AAPSLogger,
    private val dateUtil: DateUtil,
    private val localeDependentSetting: LocaleDependentSetting
) : SntpClient {

    /**
     * Returns the time computed from the NTP transaction.
     *
     * @return time value computed from NTP server response.
     */
    // system time computed from NTP server response
    protected var ntpTime: Long = 0

    /**
     * Returns the reference clock value (value of elapsedRealtime())
     * corresponding to the NTP time.
     *
     * @return reference clock corresponding to the NTP time.
     */
    // value of elapsedRealtime() corresponding to mNtpTime
    protected var ntpTimeReference: Long = 0

    /**
     * Returns the round trip time of the NTP transaction
     *
     * @return round trip time in milliseconds.
     */
    // round trip time in milliseconds
    private var roundTripTime: Long = 0


    /**
     * Suspend version of ntpTime for use in coroutines.
     */
    /**
     * Milliseconds from a monotonic source, which is what the NTP arithmetic needs.
     *
     * Android said `SystemClock.elapsedRealtime()`. `System.nanoTime()` is the portable equivalent
     * and has the property that matters here: it cannot jump when the wall clock is corrected,
     * which would otherwise corrupt the very measurement this class exists to make.
     */
    protected fun elapsedRealtime(): Long = System.nanoTime() / 1_000_000

    override suspend fun ntpTime(isConnected: Boolean): SntpClient.NtpResult = withContext(Dispatchers.IO) {
        if (!isConnected) {
            SntpClient.NtpResult(success = false, networkConnected = false, time = 0)
        } else {
            aapsLogger.debug("Time detection started")
            // One server that does not answer says nothing about the clock. Some networks let no time request through at all,
            // so the last way is the date of an answer over HTTPS
            val success = (listOf(localeDependentSetting.ntpServer) + MORE_SERVERS).any { requestTime(it, TIMEOUT_MS) } || PAGES.any { requestPageTime(it) }
            val time = ntpTime + elapsedRealtime() - ntpTimeReference
            aapsLogger.debug("Time detection ended: $success ${dateUtil.dateAndTimeString(ntpTime)}")
            SntpClient.NtpResult(success = success, networkConnected = true, time = time)
        }
    }

    /**
     * Sends an SNTP request to the given host and processes the response.
     *
     * @param host    host name of the server.
     * @param timeout network timeout in milliseconds.
     * @return true if the transaction was successful.
     */
    @Synchronized protected fun requestTime(host: String, timeout: Int): Boolean {
        try {
            // Closed also when no answer comes
            DatagramSocket().use { socket ->
                socket.soTimeout = timeout
                val address = InetAddress.getByName(host)

                // Read both clocks together: the wall clock goes into the packet, the monotonic one is
                // what the latency correction is measured against.
                val requestTime = System.currentTimeMillis()
                val requestTicks = elapsedRealtime()
                val buffer = SntpPacket.buildRequest(requestTime, SecureRandom().nextInt(256))
                socket.send(DatagramPacket(buffer, buffer.size, address, SntpPacket.NTP_PORT))

                // The response is read back into the same array the request was sent from, as before.
                socket.receive(DatagramPacket(buffer, buffer.size))
                val responseTicks = elapsedRealtime()

                val timing = SntpPacket.parseResponse(buffer, requestTime, requestTicks, responseTicks)
                ntpTime = timing.ntpTime
                ntpTimeReference = timing.ntpTimeReference
                this.roundTripTime = timing.roundTripTime
            }
        } catch (e: Exception) {
            aapsLogger.debug("request time failed: $e")
            return false
        }
        return true
    }

    /** The date in the answer of [address], exact to the second. False when it did not answer. */
    @Synchronized protected fun requestPageTime(address: String): Boolean = try {
        val page = URL(address).openConnection() as HttpURLConnection
        try {
            page.requestMethod = "HEAD"
            page.connectTimeout = TIMEOUT_MS
            page.readTimeout = TIMEOUT_MS
            page.useCaches = false
            val date = page.date
            if (date > 0L) {
                ntpTime = date
                ntpTimeReference = elapsedRealtime()
            }
            date > 0L
        } finally {
            page.disconnect()
        }
    } catch (e: Exception) {
        aapsLogger.debug("request time from a page failed: $e")
        false
    }

    private companion object {

        const val TIMEOUT_MS = 3000
        val MORE_SERVERS = listOf("time.cloudflare.com", "pool.ntp.org", "time.apple.com")
        val PAGES = listOf("https://www.google.com", "https://www.cloudflare.com")
    }
}
