package com.bioos.domain.kitchen

import com.bioos.domain.dishes.DishCalc
import com.bioos.domain.dishes.DishCalculation
import com.bioos.domain.dishes.DishDraft
import com.bioos.domain.dishes.Ingredient
import com.bioos.domain.products.ProductData

/** Linia szkicu do pokazania na ekranie. [product] = null → „nieznany produkt” (nie ma w bazie albo został usunięty). */
data class DraftLine(val index: Int, val name: String, val grams: Double, val product: ProductData?, val excludedBy: FoodExclusion?) {
    val known: Boolean get() = product != null
    /** Brak ilości (0 g): składnik czeka w szkicu na ilość — nie wchodzi do sum i blokuje zapis. */
    val needsAmount: Boolean get() = grams <= 0.0
}

/**
 * Ocena szkicu dla UI i narzędzi. Sumy liczy [DishCalc] ze SKŁADNIKÓW ZNANYCH (reszta jest wymieniona w [unknownNames]) —
 * dopóki są nieznane składniki, sumy są częściowe ([partial]) i szkic nie może zostać zapisany.
 */
data class DraftEvaluation(
    val lines: List<DraftLine>,
    /** Wynik dla znanych składników; null, gdy nie ma żadnego znanego albo wagi są błędne. */
    val calculation: DishCalculation.Ok?,
    val errors: List<String>
) {
    val unknownNames: List<String> get() = lines.filter { !it.known }.map { it.name }
    val missingAmount: List<DraftLine> get() = lines.filter { it.needsAmount }
    val partial: Boolean get() = unknownNames.isNotEmpty() || missingAmount.isNotEmpty()
    val microIncomplete: Boolean get() = calculation?.totals?.micros?.incomplete ?: false
    val excluded: List<DraftLine> get() = lines.filter { it.excludedBy != null }
    /** Składniki ze szacunku AI jeszcze niepotwierdzone („!”) — sumy szkicu dostają adnotację „zawiera szacunki AI”. */
    val aiEstimateNames: List<String> get() = lines.filter { it.product?.isUnconfirmedAiEstimate == true }.map { it.name }
    /** Można zapisać: są składniki, wszystkie znane, bez błędów i bez wykluczonych produktów. */
    val savable: Boolean get() = lines.isNotEmpty() && !partial && errors.isEmpty() && excluded.isEmpty() && calculation != null
}

object DraftEvaluator {
    fun evaluate(draft: KitchenDraft, catalog: Map<Long, ProductData>, exclusions: List<FoodExclusion>): DraftEvaluation {
        val lines = draft.ingredients.mapIndexed { i, ref ->
            val p = ref.productId?.let { catalog[it] }
            DraftLine(i + 1, p?.name ?: ref.name, ref.grams, p, p?.let { ExclusionFilter.matchProduct(it, exclusions) } ?: ExclusionFilter.matchName(ref.name, exclusions))
        }
        val known = lines.filter { it.known && !it.needsAmount }.map { Ingredient(it.product!!.id, it.product.name, it.grams, it.product.nutrients, it.product.confirmed, it.product.micro, it.product.source) }
        if (known.isEmpty()) return DraftEvaluation(lines, null, emptyList())
        val calc = DishCalc.compute(DishDraft(draft.name, known, if (known.size == lines.size) draft.cookedWeightG else null, portions = draft.portions))
        return when (calc) {
            is DishCalculation.Ok -> DraftEvaluation(lines, calc, emptyList())
            is DishCalculation.Invalid -> DraftEvaluation(lines, null, calc.messages)
            is DishCalculation.Unknown -> DraftEvaluation(lines, null, listOf("Składniki bez wartości odżywczych: ${calc.ingredients.joinToString()}."))
        }
    }
}
