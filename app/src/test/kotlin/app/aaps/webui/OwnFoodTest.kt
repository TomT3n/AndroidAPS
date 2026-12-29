package app.aaps.webui

import app.aaps.core.data.model.FD
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class OwnFoodTest {

    private fun stored(food: OwnFood): FD = food.toAction(changed = null).let {
        FD(id = 5, name = it.name, category = it.category, subCategory = it.subCategory, portion = it.portion, carbs = it.carbs, unit = it.unit)
    }

    /** The user's own example: 200 g, 8 biscuits, 67 g in 100 g. */
    @Test
    fun `one biscuit follows from the weight of the pack and the number in it`() {
        val biscuits = OwnFood("Kjeks", "Stykke", carbs = null, per100 = 67.0, pack = 200.0, count = 8.0)

        assertThat(biscuits.problem()).isNull()
        assertThat(biscuits.oneWeighs).isEqualTo(25.0)
        assertThat(biscuits.carbsInOne).isWithin(0.001).of(16.75)
        assertThat(biscuits.toAction(null).carbs).isEqualTo(17)
    }

    @Test
    fun `what the user wrote comes back from the database, with its decimals`() {
        listOf(
            OwnFood("Kjeks", "Stykke", null, 67.5, pack = 200.0, count = 8.0),
            OwnFood("Bar", "Stykke", null, 55.0, weight = 12.5),
            OwnFood("Saus", "Gram", null, 12.0),
            OwnFood("Pizza", "Porsjon", carbs = 80.0)
        ).forEach { assertThat(OwnFood.of(stored(it))).isEqualTo(it) }
    }

    /** A food from another screen can have any text there. */
    @Test
    fun `another text in the field makes it a fixed amount`() {
        val food = FD(name = "Brød", subCategory = "Grovt; med frø", portion = 1.0, carbs = 17, unit = "Skive")
        assertThat(OwnFood.of(food)).isEqualTo(OwnFood("Brød", "Skive", carbs = 17.0))
    }

    @Test
    fun `numbers that cannot be right are refused`() {
        assertThat(OwnFood("A", "Stykke", null, 101.0).problem()).isNotNull()
        assertThat(OwnFood("A", "Stykke", null, 60.0, pack = 200.0).problem()).isNotNull()
        assertThat(OwnFood("A", "Stykke", null, 60.0, pack = 200.0, count = 0.0).problem()).isNotNull()
        assertThat(OwnFood("A", "Stykke", null, 60.0, weight = 0.0).problem()).isNotNull()
        assertThat(OwnFood("A", "Stykke", carbs = 401.0).problem()).isNotNull()
        assertThat(OwnFood(" ", "Stykke", carbs = 10.0).problem()).isNotNull()
    }

    @Test
    fun `a change names the food that it replaces`() {
        val before = FD(id = 5, name = "Kjeks", portion = 1.0, carbs = 10, unit = "Stykke")
        assertThat(OwnFood("Kjeks", "Stykke", carbs = 12.0).toAction(before).food?.localId).isEqualTo(5)
    }
}
