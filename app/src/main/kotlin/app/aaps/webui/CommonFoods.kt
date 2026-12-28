package app.aaps.webui

/**
 * The foods that are eaten most, first in the list. The carbs are grams in 100 g.
 *
 * From Matvaretabellen 2026 (Mattilsynet, CC BY 4.0), except: tortilla and nachochips (Santa Maria), Pizza Grandiosa (Orkla)
 * and Peppes frossenpizza (Brooklyn Steak), which have the numbers of the package. The weights are from "Mål, vekt og
 * porsjonsstørrelser for matvarer" (Helsedirektoratet, 2015) or from the package. A recipe can change, so for a product with a
 * brand the page asks the user to look at the package.
 */
object CommonFoods {

    const val GROUP = "vanlig"

    val LIST: List<FoodTable.Food> = listOf(
        food("Kneippbrød", 45.6, "brødskive", "Skive" to 40.0, "Tynn skive" to 30.0, "Tykk skive" to 50.0),
        food("Loff", 45.7, "brødskive hvitt brød fint brød", "Skive" to 40.0, "Tynn skive" to 30.0, "Tykk skive" to 50.0),
        food("Grovbrød", 40.6, "brødskive grovt brød", "Skive" to 40.0, "Tynn skive" to 30.0, "Tykk skive" to 50.0),
        food("Ekstra grovt brød", 33.7, "brødskive grovbrød fullkorn", "Skive" to 40.0, "Tynn skive" to 30.0, "Tykk skive" to 50.0),
        food("Rundstykke, fint", 50.8, "", "Stykke" to 85.0),
        food("Rundstykke, grovt", 42.1, "", "Middels" to 100.0, "Lite" to 70.0, "Stort" to 145.0),
        food("Knekkebrød, lyst", 58.2, "", "Stykke" to 14.0),
        food("Baguette, grov", 42.4, "", "Liten" to 75.0, "Stor" to 150.0),
        food("Pitabrød", 45.3, "kebab", "Stykke" to 75.0),
        food("Hamburgerbrød", 48.0, "burgerbrød", "Stykke" to 80.0),
        food("Pølsebrød", 48.7, "", "Lite" to 30.0, "Stort" to 60.0),
        food("Lompe", 33.9, "potetlompe pølse", "Liten" to 25.0, "Stor" to 35.0),
        food("Lefse, smurt", 52.1, "", "Liten" to 55.0, "Stor" to 120.0),
        food("Tortilla, hvete", 55.0, "wrap taco lefse tortillalefse santa maria", "Medium" to 40.0, "Liten" to 25.0, "Stor" to 62.0),
        food("Nachochips", 65.0, "tortillachips nacho taco chips santa maria", "Håndfull, 10 chips" to 30.0, "Pose" to 185.0),
        food("Pommes frites", 36.5, "french fries fritter pommfri", "Medium" to 114.0, "Liten" to 80.0, "Stor" to 150.0),
        food("Potetgull", 50.5, "chips potetchips", "Liten skål" to 30.0, "Stor skål" to 60.0),
        food("Popkorn", 51.4, "popcorn", "Stor skål, 1 liter" to 30.0, "Liten skål, 5 dl" to 15.0),
        food("Popkorn, mikro", 66.0, "popcorn mikropop", "Stor skål, 1 liter" to 30.0, "Liten skål, 5 dl" to 15.0),
        food("Pizza Grandiosa", 26.0, "frossenpizza grandiosa", "Kvart pizza" to 144.0, "Halv pizza" to 288.0, "Hel pizza" to 575.0),
        food("Peppes frossenpizza", 28.3, "pizza", "Kvart pizza" to 140.0, "Halv pizza" to 280.0, "Hel pizza" to 560.0),
        food("Pizza, vanlig", 24.3, "pizzastykke pizza stykke", "Stykke, ca." to 100.0, "Porsjon" to 300.0),
        food("Potet, kokt", 19.9, "poteter", "Middels" to 55.0, "Liten" to 30.0, "Stor" to 100.0, "Porsjon" to 170.0),
        food("Potet, bakt", 22.5, "bakt potet ovnsbakt", "Stor" to 170.0),
        food("Potetmos", 15.7, "potetstappe"),
        food("Ris, jasmin, kokt", 25.7, "", "Porsjon" to 160.0),
        food("Ris, basmati, kokt", 25.0, "", "Porsjon" to 160.0),
        food("Ris, langkornet, kokt", 24.5, "hvit ris", "Porsjon" to 160.0),
        food("Pasta, kokt", 23.6, "spagetti makaroni", "Porsjon" to 195.0),
        food("Nudler, kokt", 30.0, "", "Porsjon" to 180.0),
        food("Havregrøt, med melk", 10.3, "grøt", "Porsjon" to 350.0),
        food("Havregrøt, med vann", 6.1, "grøt", "Porsjon" to 350.0),
        food("Risgrøt", 13.1, "grøt", "Porsjon" to 350.0),
        food("Pannekake", 23.9, "", "Stykke" to 65.0),
        food("Vaffel", 26.0, "vafler", "Hjerte" to 17.0, "Hel plate" to 85.0),
        food("Hvetebolle", 52.8, "bolle boller", "Middels" to 80.0, "Liten" to 50.0, "Stor" to 115.0),
        food("Banan", 19.8, "frukt", "Stykke, uten skall" to 120.0),
        food("Eple", 11.0, "frukt", "Middels" to 125.0, "Lite" to 90.0, "Stort" to 165.0),
        food("Melkesjokolade", 53.1, "sjokolade", "Porsjon" to 25.0),
        food("Cola, med sukker", 10.6, "brus coca pepsi", "Glass, 2 dl" to 200.0, "Boks" to 330.0, "Flaske" to 500.0),
        food("Appelsinjuice", 9.7, "juice", "Glass, 2 dl" to 200.0),
        food("Melk", 4.5, "lettmelk helmelk", "Glass, 2 dl" to 200.0)
    )

    private fun food(name: String, carbs: Double, words: String, vararg portions: Pair<String, Double>) =
        FoodTable.Food(id = "v-$name", name = name, group = GROUP, carbsPer100 = carbs, portions = portions.map { (portion, grams) -> FoodTable.Portion(portion, grams) }, search = "$name $words".lowercase())
}
