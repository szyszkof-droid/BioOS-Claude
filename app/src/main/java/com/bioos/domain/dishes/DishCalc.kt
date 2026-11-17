package com.bioos.domain.dishes

/** Liczenie dania ze składników w gramach. Czysta funkcja — bez Androida, bez bazy; niczego nie zgaduje. */
object DishCalc {

    fun compute(draft: DishDraft): DishCalculation {
        val errors = mutableListOf<String>()
        if (draft.ingredients.isEmpty()) errors += "Danie nie ma składników."
        draft.ingredients.forEach {
            if (!it.grams.isFinite() || it.grams <= 0.0) errors += "Składnik „${it.name}”: waga musi być większa od 0 g."
        }
        draft.cookedWeightG?.let { if (!it.isFinite() || it <= 0.0) errors += "Waga gotowego dania musi być większa od 0 g." }
        draft.portions?.let { if (it <= 0) errors += "Liczba porcji musi być większa od 0." }
        if (errors.isNotEmpty()) return DishCalculation.Invalid(errors)

        val unknown = draft.ingredients.filter { it.nutrients == null }.map { it.name }
        if (unknown.isNotEmpty()) return DishCalculation.Unknown(unknown)

        var kcal = 0.0; var protein = 0.0; var fat = 0.0; var carbs = 0.0
        val acc = MicroAccumulator()
        for (i in draft.ingredients) {
            val n = i.nutrients!!
            val f = i.grams / 100.0
            kcal += n.kcal * f; protein += n.proteinG * f; fat += n.fatG * f; carbs += n.carbsG * f
            acc.fiber.add(n.fiberG, f); acc.sodium.add(n.sodiumMg, f); acc.potassium.add(n.potassiumMg, f)
            acc.magnesium.add(n.magnesiumMg, f); acc.zinc.add(n.zincMg, f); acc.selenium.add(n.seleniumMcg, f)
            acc.vitD.add(n.vitaminDIu, f); acc.omega3.add(n.omega3Mg, f)
        }
        val raw = draft.ingredients.sumOf { it.grams }
        val cooked = draft.cookedWeightG
        return DishCalculation.Ok(
            draft = draft,
            totals = DishTotals(Macros(kcal, protein, fat, carbs), acc.toMicros()),
            rawWeightG = raw,
            weightG = cooked ?: raw,
            weightApproximate = cooked == null || draft.cookedWeightEstimated,
            allProductsConfirmed = draft.ingredients.all { it.productConfirmed }
        )
    }

    private class Sum {
        var value = 0.0
        var complete = true
        fun add(per100: Double?, factor: Double) { if (per100 == null) complete = false else value += per100 * factor }
        fun get() = NutrientSum(value, complete)
    }

    private class MicroAccumulator {
        val fiber = Sum(); val sodium = Sum(); val potassium = Sum(); val magnesium = Sum()
        val zinc = Sum(); val selenium = Sum(); val vitD = Sum(); val omega3 = Sum()
        fun toMicros() = Micros(fiber.get(), sodium.get(), potassium.get(), magnesium.get(), zinc.get(), selenium.get(), vitD.get(), omega3.get())
    }
}
