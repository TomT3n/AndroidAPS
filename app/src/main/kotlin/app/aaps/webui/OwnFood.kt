package app.aaps.webui

import app.aaps.core.data.model.FD
import app.aaps.core.interfaces.bolus.BatchAction
import kotlin.math.roundToInt

/**
 * A food of the user. Either [carbs] is what one [unit] holds, or the user copied [per100] from the pack: the carbs in 100 g.
 * With the weight of one, or of the whole pack and the number in it, the app knows one too.
 */
data class OwnFood(val name: String, val unit: String, val carbs: Double?, val per100: Double? = null, val weight: Double? = null, val pack: Double? = null, val count: Double? = null) {

    /** The grams that one weighs, or null when the user gave no weight: then the food is only measured in grams. */
    val oneWeighs: Double? get() = weight ?: if (pack != null && count != null && count > 0) pack / count else null

    /** The carbs in one, not rounded. For a food that is only measured in grams: in 100 g. */
    val carbsInOne: Double get() = per100?.let { it * (oneWeighs ?: 100.0) / 100 } ?: carbs ?: 0.0

    /** What is wrong with it, or null. */
    fun problem(): String? = when {
        name.isBlank()                                        -> "Skriv inn et navn."
        per100 == null                                        -> if (carbs != null && carbs in 0.0..MAX_CARBS) null else "Karbohydratene må være mellom 0 og 400 g."
        per100 !in 0.0..100.0                                 -> "Det kan ikke være mer enn 100 g karbohydrater i 100 g."
        pack != null && (count == null || count !in COUNT)     -> "Skriv inn hvor mange det er i pakken."
        oneWeighs?.let { it !in WEIGHT } == true              -> "Kontroller vekten."
        carbsInOne > MAX_CARBS                                -> "Det blir over 400 g karbohydrater i én. Kontroller vekten."
        else                                                  -> null
    }

    /** [changed] is the food it replaces, or null for a new one. */
    fun toAction(changed: FD?): BatchAction.FoodSave = BatchAction.FoodSave(
        food = changed?.let { BatchAction.Remove.Ref(nsId = it.ids.nightscoutId, localId = it.id) },
        name = name.trim(), category = null, subCategory = per100?.let { listOf(MARK, it, weight ?: "", pack ?: "", count ?: "").joinToString(SEPARATOR) },
        portion = if (per100 == null) 1.0 else oneWeighs ?: 100.0, unit = unit, carbs = carbsInOne.roundToInt(), fat = null, protein = null, energy = null
    )

    companion object {

        private const val MARK = "per100"
        private const val SEPARATOR = ";"
        private const val MAX_CARBS = 400.0
        private val WEIGHT = 0.1..5_000.0
        private val COUNT = 1.0..1_000.0

        /** The table of the database has no field for what the pack says, so it is written in [FD.subCategory]. */
        fun of(food: FD): OwnFood {
            val parts = food.subCategory.orEmpty().split(SEPARATOR)
            val per100 = parts.takeIf { it.size == 5 && it[0] == MARK }?.get(1)?.toDoubleOrNull() ?: return OwnFood(food.name, food.unit, food.carbs.toDouble())
            return OwnFood(food.name, food.unit, null, per100, parts[2].toDoubleOrNull(), parts[3].toDoubleOrNull(), parts[4].toDoubleOrNull())
        }
    }
}
