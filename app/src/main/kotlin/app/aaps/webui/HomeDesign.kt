package app.aaps.webui

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The looks of the home page. They share every file that has to do with doses, the pod, the sensor and the alerts. */
enum class HomeDesign(val page: String) {

    HIMMEL("himmel.html"),

    /** As [HIMMEL], with a landscape under the sky. The page changes between the two by itself. */
    FJELL("himmel.html"),
    ORIGINAL("index.html");

    companion object {

        fun of(name: String): HomeDesign? = entries.firstOrNull { it.name == name }
    }
}

/** The pictures of the pod and the sensor on the home page. The page makes them small before it gives them to the app. */
object HomePictures {

    private val names = setOf("pod", "podE", "g7", "g7E")
    private val picture = Regex("data:image/(webp|png);base64,[A-Za-z0-9+/=]+")
    private const val LONGEST = 80_000

    /** Only small pictures with a known name are kept. */
    fun clean(pictures: JsonObject): JsonObject = JsonObject(
        pictures.filter { (name, value) -> name in names && (value as? JsonPrimitive)?.content.orEmpty().let { it.length <= LONGEST && picture.matches(it) } }
    )
}
