package com.bioos.domain.dishes

/** Różnica „po zmianie − oryginał”. Ujemna = mniej. [fiberComparable] = false, gdy błonnik nie jest kompletny w którejś wersji. */
data class DishDiff(
    val total: Macros,
    val per100g: Macros,
    val perPortion: Macros?,
    val fiberG: Double,
    val fiberComparable: Boolean,
    val weightG: Double
)

/** Wynik symulacji. [original] i dane zapisanego dania pozostają nietknięte (wszystko jest niemutowalne). */
data class Simulation(val original: DishCalculation.Ok, val modified: DishCalculation) {
    val diff: DishDiff?
        get() {
            val m = modified as? DishCalculation.Ok ?: return null
            val o = original
            return DishDiff(
                total = m.totals.macros - o.totals.macros,
                per100g = m.per100g.macros - o.per100g.macros,
                perPortion = if (m.perPortion != null && o.perPortion != null) m.perPortion!!.macros - o.perPortion!!.macros else null,
                fiberG = m.totals.micros.fiberG.value - o.totals.micros.fiberG.value,
                fiberComparable = m.totals.micros.fiberG.complete && o.totals.micros.fiberG.complete,
                weightG = m.weightG - o.weightG
            )
        }
}

/**
 * „Co jeśli”: podmiana składnika, zmiana ilości, usunięcie i dodanie — bez zapisu. Liczby liczy [DishCalc] z bazy produktów;
 * model językowy niczego tu nie podaje. Waga gotowego dania, jeśli była zważona, jest przeliczana proporcjonalnie do zmiany wag
 * surowych i oznaczana jako przybliżenie.
 */
object DishSimulator {

    fun changeAmount(original: DishCalculation.Ok, index: Int, grams: Double): Simulation =
        withIngredients(original, index) { list -> list.toMutableList().also { it[index] = it[index].copy(grams = grams) } }

    fun replace(original: DishCalculation.Ok, index: Int, with: Ingredient): Simulation =
        withIngredients(original, index) { list -> list.toMutableList().also { it[index] = with } }

    fun remove(original: DishCalculation.Ok, index: Int): Simulation =
        withIngredients(original, index) { list -> list.toMutableList().also { it.removeAt(index) } }

    fun add(original: DishCalculation.Ok, ingredient: Ingredient): Simulation =
        build(original, original.draft.ingredients + ingredient)

    private fun withIngredients(original: DishCalculation.Ok, index: Int, change: (List<Ingredient>) -> List<Ingredient>): Simulation {
        val list = original.draft.ingredients
        if (index !in list.indices) return Simulation(original, DishCalculation.Invalid(listOf("Nie ma składnika nr ${index + 1}.")))
        return build(original, change(list))
    }

    private fun build(original: DishCalculation.Ok, ingredients: List<Ingredient>): Simulation {
        val d = original.draft
        val newRaw = ingredients.filter { it.grams.isFinite() && it.grams > 0 }.sumOf { it.grams }
        val cooked = d.cookedWeightG?.let { if (original.rawWeightG > 0 && newRaw > 0) it * newRaw / original.rawWeightG else it }
        val modified = DishCalc.compute(d.copy(ingredients = ingredients, cookedWeightG = cooked, cookedWeightEstimated = d.cookedWeightEstimated || d.cookedWeightG != null))
        return Simulation(original, modified)
    }
}
