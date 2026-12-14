package com.bioos.domain.dishes

import com.bioos.domain.micro.Micro
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData

/** Typ posiłku zapisywany w dzienniku (`nutrition_logs.mealType`). */
enum class MealType(val id: String, val label: String) {
    BREAKFAST("BREAKFAST", "śniadanie"),
    SECOND_BREAKFAST("SECOND_BREAKFAST", "drugie śniadanie"),
    LUNCH("LUNCH", "obiad"),
    DINNER("DINNER", "kolacja"),
    SNACK("SNACK", "przekąska");

    companion object {
        fun fromId(id: String?): MealType? = entries.firstOrNull { it.id == id }

        /** Domyślny typ posiłku: najpierw z tagów dania/przepisu, potem z pory dnia. */
        fun defaultFor(hour: Int = java.time.LocalTime.now().hour, tags: List<String> = emptyList()): MealType {
            val joined = tags.joinToString(" ") { com.bioos.domain.products.PolishText.fold(it) }
            return when {
                joined.contains("drugie sniadani") -> SECOND_BREAKFAST
                joined.contains("sniadani") -> BREAKFAST
                joined.contains("obiad") -> LUNCH
                joined.contains("kolacj") -> DINNER
                joined.contains("przekask") || joined.contains("deser") -> SNACK
                hour in 5..10 -> BREAKFAST
                hour in 11..16 -> LUNCH
                else -> DINNER
            }
        }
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
    val productConfirmed: Boolean = true,
    /** Pochodzenie i wartości mikro spoza kolumn produktu (Fe, Ca, P, B12, C, E, foliany) oraz źródło produktu — do sum z oznaczeniem „niekompletne” i „!”. */
    val micro: Map<com.bioos.domain.micro.Micro, com.bioos.domain.micro.MicroEntry> = emptyMap(),
    val productSource: String? = null
) {
    fun ref() = IngredientRef(productId, name, grams)

    /** Widok składnika jako produkt (tylko do odczytu slotów mikro). */
    fun asProduct(): ProductData? = nutrients?.let { ProductData(name = name, nutrients = it, source = productSource ?: com.bioos.domain.products.ProductSource.OWN, micro = micro) }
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
data class NutrientSum(val value: Double, val complete: Boolean, val ai: Boolean = false) {
    fun scaled(f: Double) = NutrientSum(value * f, complete, ai)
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
    val omega3Mg: NutrientSum,
    /** Siedem dodatkowych mikro (Fe, Ca, P, B12, C, E, foliany); puste, gdy sumy pochodzą ze starszych danych. */
    val extra: Map<com.bioos.domain.micro.Micro, NutrientSum> = emptyMap()
) {
    /** Wszystkie 15 sum po składnikach. */
    fun byMicro(): Map<com.bioos.domain.micro.Micro, NutrientSum> {
        return mapOf(Micro.FIBER to fiberG, Micro.SODIUM to sodiumMg, Micro.POTASSIUM to potassiumMg, Micro.MAGNESIUM to magnesiumMg, Micro.ZINC to zincMg,
            Micro.SELENIUM to seleniumMcg, Micro.VITAMIN_D to vitaminDIu, Micro.OMEGA3 to omega3Mg) + extra
    }
    /** Składniki bez pełnych danych (spośród wszystkich 15). */
    fun missingKeys(): Set<com.bioos.domain.micro.Micro> = byMicro().filterValues { !it.complete }.keys
    /** Składniki, w których sumie są szacunki AI. */
    fun aiKeys(): Set<com.bioos.domain.micro.Micro> = byMicro().filterValues { it.ai }.keys

    fun all(): List<NutrientSum> = listOf(fiberG, sodiumMg, potassiumMg, magnesiumMg, zincMg, seleniumMcg, vitaminDIu, omega3Mg)

    /** true, gdy którakolwiek wartość jest niekompletna. */
    val incomplete: Boolean get() = all().any { !it.complete }

    fun scaled(f: Double) = Micros(
        fiberG.scaled(f), sodiumMg.scaled(f), potassiumMg.scaled(f), magnesiumMg.scaled(f),
        zincMg.scaled(f), seleniumMcg.scaled(f), vitaminDIu.scaled(f), omega3Mg.scaled(f), extra.mapValues { it.value.scaled(f) }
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
