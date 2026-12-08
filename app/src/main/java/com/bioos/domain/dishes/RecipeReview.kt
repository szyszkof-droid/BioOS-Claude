package com.bioos.domain.dishes

import com.bioos.domain.nutrition.HistoryView

/**
 * Stan listy przepisów w nowym interfejsie (2d): „2 składniki do sprawdzenia / Przejrzyj składniki”. Do sprawdzenia = aktywny składnik BEZ produktu z bazy albo z gramaturą z szacunku („!”).
 * Tylko opis stanu gotowych danych — nic nie jest zmieniane ani rozstrzygane (tryb ścisły importu zostaje w formularzu).
 */
object RecipeReview {
    fun pending(c: RecipeCard): Int = c.ingredients.count { it.active && (it.productId == null || it.grams <= 0.0 || it.estimated) }

    /** „1 składnik do sprawdzenia”, „2 składniki do sprawdzenia”, „5 składników do sprawdzenia”; null, gdy nic nie czeka. */
    fun stateText(c: RecipeCard): String? {
        val n = pending(c)
        if (n == 0) return null
        return "$n ${HistoryView.plural(n, "składnik", "składniki", "składników")} do sprawdzenia"
    }

    /** Etykieta przycisku stanu listy. */
    const val REVIEW_ACTION = "Przejrzyj składniki"
}
