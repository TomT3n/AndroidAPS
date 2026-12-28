package app.aaps.webui

import android.content.Context
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * The Norwegian food table (Matvaretabellen from Mattilsynet, CC BY 4.0). It is read once, kept on the phone, and read
 * again after some weeks. Before it come the everyday foods of [CommonFoods], which are there without the internet too. A food
 * without carbs is not shown: it does not change a dose.
 */
@SingleIn(AppScope::class)
@Inject
class FoodTable(private val context: Context, private val aapsLogger: AAPSLogger) {

    data class Portion(val name: String, val grams: Double)
    data class Food(val id: String, val name: String, val group: String, val carbsPer100: Double, val portions: List<Portion>, val search: String)
    data class Table(val foods: List<Food>, val groups: List<Pair<String, String>>)

    private val mutex = Mutex()
    @Volatile var table: Table? = null
        private set
    @Volatile var failed: Boolean = false
        private set

    private val foodsFile get() = File(context.filesDir, "matvaretabellen-foods.json")
    private val groupsFile get() = File(context.filesDir, "matvaretabellen-groups.json")

    /** Reads the table from the phone, or from the internet when it is missing or old. */
    suspend fun load() = withContext(Dispatchers.IO) {
        mutex.withLock {
            failed = false
            if (table == null && foodsFile.exists() && groupsFile.exists()) table = runCatching { parse(foodsFile.readText(), groupsFile.readText()) }.getOrNull()
            val old = System.currentTimeMillis() - foodsFile.lastModified() > MAX_AGE_MS
            if (table != null && !old) return@withLock
            try {
                val foods = download(FOODS)
                val groups = download(GROUPS)
                val read = parse(foods, groups)
                require(read.foods.size > MIN_FOODS) { "Only ${read.foods.size} foods" }
                foodsFile.writeText(foods)
                groupsFile.writeText(groups)
                table = read
            } catch (e: Exception) {
                aapsLogger.warn(LTag.CORE, "The food table was not read: $e")
                failed = table == null
            }
        }
    }

    /** The words can stand in any order. A name that starts with the text comes first. */
    fun find(text: String, group: String, limit: Int): List<Food> {
        val words = text.lowercase().split(' ').filter { it.isNotBlank() }
        fun fits(food: Food) = words.all { food.search.contains(it) }
        val common = if (group.isEmpty() || group == CommonFoods.GROUP) CommonFoods.LIST.filter(::fits) else emptyList()
        if (group == CommonFoods.GROUP) return common
        return (common + table?.foods.orEmpty()
            .filter { food -> (group.isEmpty() || food.group == group) && fits(food) }
            .sortedWith(compareBy({ words.isNotEmpty() && !it.name.lowercase().startsWith(words.first()) }, { it.name.length.takeIf { words.isNotEmpty() } ?: 0 }, { it.name })))
            .take(limit)
    }

    private fun download(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        return try {
            check(connection.responseCode == HttpURLConnection.HTTP_OK) { "HTTP ${connection.responseCode}" }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {

        private const val FOODS = "https://www.matvaretabellen.no/api/nb/foods.json"
        private const val GROUPS = "https://www.matvaretabellen.no/api/nb/food-groups.json"
        private const val MAX_AGE_MS = 60L * 24 * 3_600_000
        private const val TIMEOUT_MS = 30_000
        private const val MIN_FOODS = 500

        private fun JsonObject.text(key: String) = get(key)?.jsonPrimitive?.contentOrNull
        private fun JsonObject.number(key: String) = get(key)?.jsonPrimitive?.doubleOrNull
        private fun list(text: String, key: String): JsonArray = Json.parseToJsonElement(text).let { it as? JsonArray ?: it.jsonObject.getValue(key).jsonArray }

        /** A food without a carbs value is left out. "No value" must not be shown as 0 g. */
        fun parse(foods: String, groups: String): Table {
            val all = list(groups, "foodGroups").map { it.jsonObject }
            val parents = all.mapNotNull { group -> group.text("foodGroupId")?.let { it to group.text("parentId") } }.toMap()
            fun top(id: String): String {
                var at = id
                repeat(MAX_DEPTH) { at = parents[at] ?: return at }
                return at
            }

            val read = list(foods, "foods").mapNotNull { element ->
                val food = element.jsonObject
                val name = food.text("foodName") ?: return@mapNotNull null
                val carbs = food["constituents"]?.jsonArray?.map { it.jsonObject }?.firstOrNull { it.text("nutrientId") == "Karbo" }
                    ?.takeIf { it.text("unit") == null || it.text("unit") == "g" }?.number("quantity") ?: return@mapNotNull null
                if (carbs !in LEAST_CARBS..100.0) return@mapNotNull null
                val portions = food["portions"]?.jsonArray.orEmpty().map { it.jsonObject }.mapNotNull { portion ->
                    val grams = portion.number("quantity")?.takeIf { it > 0.0 && (portion.text("unit") ?: "g") == "g" } ?: return@mapNotNull null
                    portion.text("portionName")?.let { Portion(it.replaceFirstChar { c -> c.uppercase() }, grams) }
                }
                // A portion that is shown first must say something: a slice of cucumber is 0 g
                    .let { all -> all.filter { it.grams * carbs / 100 >= LEAST_IN_PORTION } }
                val keywords = food["searchKeywords"]?.jsonArray.orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull }
                Food(food.text("foodId") ?: name, name, top(food.text("foodGroupId").orEmpty()), carbs, portions, (listOf(name) + keywords).joinToString(" ").lowercase())
            }
            val used = read.map { it.group }.toSet()
            return Table(read, all.filter { it.text("parentId") == null }.mapNotNull { group -> group.text("foodGroupId")?.let { id -> id to group.text("name").orEmpty() } }.filter { it.first in used })
        }

        private const val MAX_DEPTH = 8

        /** Grams of carbs in 100 g. Under this a food is meat, fish, fat or a leaf. */
        private const val LEAST_CARBS = 2.0
        private const val LEAST_IN_PORTION = 0.5
    }
}
