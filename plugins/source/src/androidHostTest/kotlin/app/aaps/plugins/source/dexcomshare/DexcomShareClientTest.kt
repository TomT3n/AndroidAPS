package app.aaps.plugins.source.dexcomshare

import app.aaps.core.data.model.TrendArrow
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.io.IOException

class DexcomShareClientTest {

    private val account = ShareAccount("me", "secret\"word", ShareRegion.OUTSIDE_US)
    private val id = "\"11111111-2222-3333-4444-555555555555\""
    private val readings = """[{"WT":"Date(1600000300000)","ST":"Date(1)","DT":"Date(1+0100)","Value":120,"Trend":"FortyFiveDown"},{"WT":"Date(1600000000000)","Value":126,"Trend":"Flat"}]"""
    private val calls = mutableListOf<String>()

    /** Answers in the given order and keeps the addresses. */
    private fun client(vararg answers: ShareResponse): DexcomShareClient {
        val queue = answers.toMutableList()
        return DexcomShareClient { url, _ ->
            calls.add(url)
            queue.removeAt(0)
        }
    }

    private fun ok(body: String) = ShareResponse(200, body)
    private fun error(code: String) = ShareResponse(500, """{"Code":"$code","Message":"x"}""")

    @Test
    fun `signs in once and gives the readings with the time of the sensor, oldest first`() = runTest {
        val sut = client(ok(id), ok(id), ok(readings), ok("[]"))
        assertThat(sut.read(account, 10)).isEqualTo(
            ShareResult.Readings(
                listOf(
                    ShareReading(1600000000000, 126.0, TrendArrow.FLAT),
                    ShareReading(1600000300000, 120.0, TrendArrow.FORTY_FIVE_DOWN)
                )
            )
        )
        assertThat(sut.read(account, 10)).isEqualTo(ShareResult.Readings(emptyList()))
        assertThat(calls).hasSize(4)
        assertThat(calls.all { it.startsWith("https://shareous1.dexcom.com/") }).isTrue()
    }

    @Test
    fun `a session that ran out is renewed`() = runTest {
        val sut = client(ok(id), ok(id), ok("[]"), error("SessionIdNotFound"), ok(id), ok(id), ok(readings))
        sut.read(account, 10)
        assertThat((sut.read(account, 10) as ShareResult.Readings).readings).hasSize(2)
    }

    @Test
    fun `a wrong password is asked only once`() = runTest {
        assertThat(client(error("AccountPasswordInvalid")).read(account, 10)).isEqualTo(ShareResult.LoginRefused)
        assertThat(calls).hasSize(1)
    }

    @Test
    fun `an unknown user is a refused login`() = runTest {
        assertThat(client(ok("\"00000000-0000-0000-0000-000000000000\"")).read(account, 10)).isEqualTo(ShareResult.LoginRefused)
    }

    @Test
    fun `no network is a failure that can be tried again`() = runTest {
        assertThat(DexcomShareClient { _, _ -> throw IOException("no address with a secret") }.read(account, 10)).isEqualTo(ShareResult.Failed("IOException"))
    }

    @Test
    fun `a page that is no answer of the server is a failure`() = runTest {
        assertThat(client(ok("<html>")).read(account, 10)).isInstanceOf(ShareResult.Failed::class.java)
    }

    @Test
    fun `an entry that cannot be read never becomes a value`() {
        val body = """[{"WT":"Date(5)","Value":5,"Trend":"Flat"},{"Value":100},{"WT":"/Date(1638392742000)/","Trend":4,"Value":193},{"WT":"Date(1638392743000)","Value":100,"Trend":"NotComputable"}]"""
        assertThat(DexcomShareClient.parseReadings(body)).containsExactly(
            ShareReading(1638392742000, 193.0, TrendArrow.FLAT),
            ShareReading(1638392743000, 100.0, TrendArrow.NONE)
        ).inOrder()
    }
}
