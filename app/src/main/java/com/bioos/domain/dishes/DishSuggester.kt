package com.bioos.domain.dishes

import com.bioos.domain.kitchen.ExclusionFilter
import com.bioos.domain.kitchen.FoodExclusion
import kotlin.math.abs

/** Podpowiedź z Twoich dań: [card] i [portions] (1 porcja albo całe danie, gdy nie ma podziału); liczby to ZAPISANE sumy dania (z bazy produktów), nic wymyślonego. */
data class DishSuggestion(val card: DishCard, val kcal: Int, val proteinG: Int, val portionLabel: String) {
    val text: String get() = "${card.name} — $portionLabel: $kcal kcal, B $proteinG g"
}

data class SuggestParams(
    /** Posiłek może przekroczyć pozostałe kcal najwyżej o ten ułamek. */
    val kcalOverTolerance: Double = 0.10,
    /** Pomijamy bardzo małe porcje (poniżej tej liczby kcal) — to nie jest posiłek. */
    val minKcal: Int = 150,
    val maxResults: Int = 2
)

/**
 * Podpowiedź posiłku bez AI: dobór z Twoich dań i przepisów po tym, ile kcal i białka zostało na dziś. Tylko dania z KOMPLETNYMI danymi (składniki z bazy produktów, wartości
 * potwierdzone), bez składników z wykluczeń. Liczy kod — żadnych liczb z pamięci ani z modelu. Mikroelementy nie biorą udziału (zasada: mikro tylko informacja).
 */
object DishSuggester {
    fun eligible(c: DishCard): Boolean = c.hasIngredients && c.estimateConfirmed && c.kcal > 0 && c.weightG > 0

    private fun portionOf(c: DishCard): DishSuggestion {
        val n = c.portions?.takeIf { it > 0 }
        return if (n != null) DishSuggestion(c, (c.kcal.toDouble() / n).toInt(), (c.proteinG.toDouble() / n).toInt(), "1 z $n porcji")
        else DishSuggestion(c, c.kcal, c.proteinG, "całe danie (${c.weightG} g)")
    }

    fun suggest(cards: List<DishCard>, remKcal: Int, remProteinG: Int, exclusions: List<FoodExclusion>, params: SuggestParams = SuggestParams()): List<DishSuggestion> {
        if (remKcal < params.minKcal) return emptyList()
        val limit = remKcal * (1.0 + params.kcalOverTolerance)
        return cards.asSequence()
            .filter(::eligible)
            .filter { ExclusionFilter.match(listOf(it.name, it.ingredientsSummary), exclusions) == null }
            .map(::portionOf)
            .filter { it.kcal >= params.minKcal && it.kcal <= limit }
            .sortedWith(
                compareByDescending<DishSuggestion> { score(it, remKcal, remProteinG) }.thenBy { it.card.name }
            )
            .take(params.maxResults).toList()
    }

    /** Im więcej białka (do pozostałej potrzeby) i im bliżej pozostałych kcal, tym lepiej; białko ponad potrzebę nie podnosi wyniku. */
    internal fun score(s: DishSuggestion, remKcal: Int, remProteinG: Int): Double {
        val protein = if (remProteinG <= 0) 1.0 else minOf(s.proteinG, remProteinG).toDouble() / remProteinG
        val kcalFit = 1.0 - abs(s.kcal - remKcal).toDouble() / remKcal
        return protein + 0.5 * kcalFit
    }

    const val NONE_FIT = "Żadne z Twoich dań z kompletnymi danymi nie mieści się w tym, co zostało na dziś — dodaj posiłek w Kuchni (czat, z bazą produktów)."
    const val NO_DISHES = "Nie masz jeszcze dań ani przepisów z kompletnymi danymi — zapisz je w Kuchni (czat) albo dodaj w Produkty → Moje dania."

    /** Gotowy tekst do wyświetlenia (bez AI). */
    fun message(cards: List<DishCard>, remKcal: Int, remProteinG: Int, exclusions: List<FoodExclusion>): String {
        if (cards.none(::eligible)) return NO_DISHES
        val s = suggest(cards, remKcal, remProteinG, exclusions)
        if (s.isEmpty()) return NONE_FIT
        return "Z Twoich dań (zostało dziś ok. $remKcal kcal i $remProteinG g białka):\n" + s.joinToString("\n") { "• ${it.text}" } +
            "\nLiczby to zapisane wartości dań, nie szacunek."
    }
}
