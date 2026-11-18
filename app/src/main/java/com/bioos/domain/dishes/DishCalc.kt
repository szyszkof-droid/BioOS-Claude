package com.bioos.domain.dishes

import com.bioos.domain.micro.Micro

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
        val sums = com.bioos.domain.micro.Micro.ALL.associateWith { Sum() }
        for (i in draft.ingredients) {
            val n = i.nutrients!!
            val f = i.grams / 100.0
            kcal += n.kcal * f; protein += n.proteinG * f; fat += n.fatG * f; carbs += n.carbsG * f
            val product = i.asProduct()!!
            for (m in com.bioos.domain.micro.Micro.ALL) {
                val slot = com.bioos.domain.micro.MicroProfile.slot(product, m)
                sums.getValue(m).add(slot.value, f, ai = slot.source == com.bioos.domain.micro.MicroSource.AI_ESTIMATE)
            }
        }
        val raw = draft.ingredients.sumOf { it.grams }
        val cooked = draft.cookedWeightG
        return DishCalculation.Ok(
            draft = draft,
            totals = DishTotals(Macros(kcal, protein, fat, carbs), toMicros(sums)),
            rawWeightG = raw,
            weightG = cooked ?: raw,
            weightApproximate = cooked == null || draft.cookedWeightEstimated,
            allProductsConfirmed = draft.ingredients.all { it.productConfirmed }
        )
    }

    private class Sum {
        var value = 0.0
        var complete = true
        var ai = false
        fun add(per100: Double?, factor: Double, ai: Boolean = false) { if (per100 == null) complete = false else { value += per100 * factor; if (ai) this.ai = true } }
        fun get() = NutrientSum(value, complete, ai)
    }

    private fun toMicros(s: Map<com.bioos.domain.micro.Micro, Sum>): Micros {
        fun g(m: Micro) = s.getValue(m).get()
        return Micros(g(Micro.FIBER), g(Micro.SODIUM), g(Micro.POTASSIUM), g(Micro.MAGNESIUM), g(Micro.ZINC), g(Micro.SELENIUM), g(Micro.VITAMIN_D), g(Micro.OMEGA3),
            Micro.ALL.filter { !it.legacy }.associateWith { g(it) })
    }
}
