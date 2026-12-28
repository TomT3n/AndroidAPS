package app.aaps.webui

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class CommonFoodsTest {

    @Test
    fun `every everyday food has carbs, and each name is there once`() {
        assertThat(CommonFoods.LIST.map { it.id }).containsNoDuplicates()
        CommonFoods.LIST.forEach { food ->
            assertThat(food.carbsPer100).isGreaterThan(2.0)
            assertThat(food.carbsPer100).isLessThan(100.0)
            food.portions.forEach { assertThat(it.grams * food.carbsPer100 / 100).isAtLeast(0.5) }
        }
    }

    @Test
    fun `a food without carbs and a portion without carbs are left out`() {
        val foods = """{"foods":[
            {"foodId":"1","foodName":"Torsk, kokt","foodGroupId":"4","constituents":[{"nutrientId":"Karbo","quantity":0,"unit":"g"}],"portions":[]},
            {"foodId":"2","foodName":"Agurk","foodGroupId":"6","constituents":[{"nutrientId":"Karbo","quantity":2.1,"unit":"g"}],"portions":[{"portionName":"skive","quantity":6,"unit":"g"},{"portionName":"stk","quantity":300,"unit":"g"}]}]}"""
        val table = FoodTable.parse(foods, """{"foodGroups":[{"foodGroupId":"4","name":"Fisk"},{"foodGroupId":"6","name":"Grønt"}]}""")

        assertThat(table.foods.map { it.name }).containsExactly("Agurk")
        assertThat(table.foods.single().portions.map { it.name }).containsExactly("Stk")
        assertThat(table.groups.map { it.second }).containsExactly("Grønt")
    }
}
