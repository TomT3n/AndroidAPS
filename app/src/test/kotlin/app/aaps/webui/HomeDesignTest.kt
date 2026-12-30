package app.aaps.webui

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import java.io.File

class HomeDesignTest {

    private val folder = File("src/main/assets/ui")

    @Test
    fun `each design has its page, and each page has all its files`() {
        HomeDesign.entries.forEach { design ->
            val page = File(folder, design.page).readText()
            val files = Regex("(?:src|href)=\"([^\"]+\\.(?:js|css))\"").findAll(page).map { it.groupValues[1] }.toList()
            assertThat(files.size).isAtLeast(16)
            files.forEach { assertThat(File(folder, it).isFile).isTrue() }
        }
    }

    @Test
    fun `both designs use the same files for doses, the pod, the sensor and the alerts`() {
        val shared = listOf("felles.js", "ark-felles.js", "dose.js", "sensor.js", "pod.js", "ark.js", "trykk.js", "varsel.js", "sloyfe.js", "start.js", "logg.js", "mat.js", "mer.js")
        HomeDesign.entries.forEach { design ->
            val page = File(folder, design.page).readText()
            shared.forEach { assertThat(page).contains("src=\"$it\"") }
        }
    }

    @Test
    fun `only small pictures with a known name are kept`() {
        val given = """{"pod":"data:image/webp;base64,AAAA","podE":"https://example.com/a.png","g7":"","other":"data:image/webp;base64,AAAA","g7E":"data:image/webp;base64,${"A".repeat(90_000)}"}"""
        assertThat(HomePictures.clean(Json.parseToJsonElement(given).jsonObject).keys).containsExactly("pod")
    }
}
