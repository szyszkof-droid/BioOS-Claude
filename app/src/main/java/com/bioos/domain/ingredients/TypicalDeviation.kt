package com.bioos.domain.ingredients

import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource

/** Referencyjne rekordy „typowy produkt z OFF” dla kontroli odchylenia (ustawiane przy starcie aplikacji; testy ustawiają własne). */
object TypicalReference { @Volatile var set: TypicalSet = TypicalSet.EMPTY }

/**
 * Kontrola odchylenia produktu OFF „do potwierdzenia” od typowej wartości dla jego nazwy/kategorii (decyzja 108): gdy kcal/100 g różni się od mediany
 * pasujących rekordów typowych (N ≥ [TypicalSet.MIN_N]) o więcej niż [FACTOR]× (w górę albo w dół), pozycja dostaje ostrzeżenie i NIE wchodzi do sum,
 * dopóki użytkownik jej nie potwierdzi (ten sam „Potwierdź” co dla każdego produktu z OFF). Dopasowanie po NAZWIE produktu (wyrażenia `name_re` / `name_not`
 * rekordu), bo kategorie OFF nie są zapisywane w bazie telefonu. Niczego nie zgadujemy: brak pasującego rekordu = brak kontroli.
 */
object TypicalDeviation {
    /** Próg: kcal/100 g powyżej FACTOR × mediana albo poniżej mediana / FACTOR. */
    const val FACTOR = 3.0

    data class Result(val kcal: Double, val typicalKcal: Double, val n: Int) {
        val message: String get() = "odbiega od typowej: ${Math.round(kcal)} vs ok. ${Math.round(typicalKcal)} kcal/100 g"
    }

    private val cache = java.util.concurrent.ConcurrentHashMap<String, Regex>()
    private fun rx(s: String) = cache.getOrPut(s) { Regex(s) }

    /** Produkty podlegające kontroli: dane z OFF (także polska baza społeczności) jeszcze niepotwierdzone przez użytkownika. */
    fun applies(p: ProductData) = p.source == ProductSource.OFF && !p.confirmed && !p.portionBased

    fun check(p: ProductData, set: TypicalSet = TypicalReference.set): Result? {
        if (!applies(p)) return null
        val name = PolishText.fold(p.name)
        val refs = set.records.filter { r ->
            r.kcal != null && r.n >= TypicalSet.MIN_N && r.nameRe.isNotBlank() &&
                runCatching { rx(r.nameRe).containsMatchIn(name) && (r.nameNot.isBlank() || !rx(r.nameNot).containsMatchIn(name)) }.getOrDefault(false)
        }
        if (refs.isEmpty()) return null
        val sorted = refs.mapNotNull { it.kcal }.sorted()
        val typical = if (sorted.size % 2 == 1) sorted[sorted.size / 2] else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
        if (typical <= 0.0) return null
        val k = p.nutrients.kcal
        return if (k > typical * FACTOR || k < typical / FACTOR) Result(k, typical, refs.sumOf { it.n }) else null
    }
}
