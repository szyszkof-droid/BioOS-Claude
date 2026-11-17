package com.bioos.domain.dishes

import com.bioos.domain.products.Nutrients100

/** Typ posiłku zapisywany w dzienniku (`nutrition_logs.mealType`). */
enum class MealType(val id: String, val label: String) {
    BREAKFAST("BREAKFAST", "śniadanie"),
    LUNCH("LUNCH", "obiad"),
    DINNER("DINNER", "kolacja"),
    SNACK("SNACK", "przekąska");

    companion object {
        fun fromId(id: String?): MealType? = entries.firstOrNull { it.id == id }
    }
}

/** Odwołanie do produktu z bazy produktów (zapisywane w daniu). [productId] = null: składnik bez produktu w bazie. */
data class IngredientRef(val productId: Long?, val name: String, val grams: Double)

/**
 * Składnik w gramach. [nutrients] = wartości na 100 g z bazy produktów; null = produkt nieznany (silnik NIE zgaduje).
 * [productConfirmed] = false, gdy produkt pochodzi z bufora Open Food Facts i nie został jeszcze sprawdzony.
 */
data class Ingredient(
    val productId: Long?,
    val name: String,
    val grams: Double,
    val nutrients: Nutrients100?,
    val productConfirmed: Boolean = true
) {
    fun ref() = IngredientRef(productId, name, grams)
}

/**
 * Szkic dania. [cookedWeightG] = waga gotowego dania (opcjonalna); bez niej porcje liczymy z sumy wag surowych i oznaczamy jako przybliżenie.
 * [cookedWeightEstimated] = waga gotowego dania została przeliczona po symulacji, a nie zważona.
 * [portions] = na ile równych porcji dzielimy danie (opcjonalnie).
 */
data class DishDraft(
    val name: String,
    val ingredients: List<Ingredient>,
    val cookedWeightG: Double? = null,
    val cookedWeightEstimated: Boolean = false,
    val portions: Int? = null
)

/**
 * Suma wartości odżywczej. [complete] = false, gdy choć jeden składnik nie ma tej wartości (NULL ≠ 0):
 * [value] to wtedy tylko suma ze składników, które dane mają, i NIE wolno jej pokazywać jako pełnej.
 */
data class NutrientSum(val value: Double, val complete: Boolean) {
    fun scaled(f: Double) = NutrientSum(value * f, complete)
}

data class Macros(val kcal: Double, val proteinG: Double, val fatG: Double, val carbsG: Double) {
    fun scaled(f: Double) = Macros(kcal * f, proteinG * f, fatG * f, carbsG * f)
    operator fun minus(o: Macros) = Macros(kcal - o.kcal, proteinG - o.proteinG, fatG - o.fatG, carbsG - o.carbsG)
}

/** Błonnik i mikro razem. */
data class Micros(
    val fiberG: NutrientSum,
    val sodiumMg: NutrientSum,
    val potassiumMg: NutrientSum,
    val magnesiumMg: NutrientSum,
    val zincMg: NutrientSum,
    val seleniumMcg: NutrientSum,
    val vitaminDIu: NutrientSum,
    val omega3Mg: NutrientSum
) {
    fun all(): List<NutrientSum> = listOf(fiberG, sodiumMg, potassiumMg, magnesiumMg, zincMg, seleniumMcg, vitaminDIu, omega3Mg)

    /** true, gdy którakolwiek wartość jest niekompletna. */
    val incomplete: Boolean get() = all().any { !it.complete }

    fun scaled(f: Double) = Micros(
        fiberG.scaled(f), sodiumMg.scaled(f), potassiumMg.scaled(f), magnesiumMg.scaled(f),
        zincMg.scaled(f), seleniumMcg.scaled(f), vitaminDIu.scaled(f), omega3Mg.scaled(f)
    )
}

data class DishTotals(val macros: Macros, val micros: Micros) {
    fun scaled(f: Double) = DishTotals(macros.scaled(f), micros.scaled(f))
}

/** Wynik liczenia dania. */
sealed class DishCalculation {
    /**
     * @property totals sumy z surowych składników (całe danie).
     * @property weightG waga używana do porcji i „na 100 g”: waga gotowego dania, a bez niej suma surowych.
     * @property weightApproximate true, gdy waga gotowego dania nie została zważona (suma surowych albo przeliczenie).
     * @property allProductsConfirmed false, gdy któryś produkt to niesprawdzony wpis z Open Food Facts.
     */
    data class Ok(
        val draft: DishDraft,
        val totals: DishTotals,
        val rawWeightG: Double,
        val weightG: Double,
        val weightApproximate: Boolean,
        val allProductsConfirmed: Boolean
    ) : DishCalculation() {
        val per100g: DishTotals get() = totals.scaled(100.0 / weightG)
        val portionWeightG: Double? get() = draft.portions?.let { weightG / it }
        val perPortion: DishTotals? get() = draft.portions?.let { totals.scaled(1.0 / it) }
    }

    /** Składniki bez produktu w bazie albo bez wartości odżywczych — „nieznany”, nic nie jest zgadywane. */
    data class Unknown(val ingredients: List<String>) : DishCalculation()

    data class Invalid(val messages: List<String>) : DishCalculation()
}
