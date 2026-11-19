package com.bioos.domain.dishes

import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData

/**
 * Ten sam produkt generyczny w wielu wariantach marek („Twaróg” Polmlek, Włoszczowa, KSM…): w przepisie nie pytamy o markę —
 * wybieramy wariant ze ŚRODKOWĄ kalorycznością (mediana z danych), oznaczamy „do sprawdzenia”, a pozostałe warianty zostają do zamiany jednym stuknięciem.
 */
object GenericVariants {
    fun key(name: String): String = PolishText.fold(name).replace(Regex("[0-9.,%]+"), " ").replace(Regex("\\s+"), " ").trim()

    /** Wszystkie kandydaci mają tę samą nazwę (z dokładnością do procentów, wielkości liter i polskich znaków). */
    fun sameProduct(c: List<ProductData>): Boolean = c.size >= 2 && c.map { key(it.name) }.distinct().size == 1 && key(c.first().name).isNotEmpty()

    /** Wariant ze środkową kalorycznością (dla parzystej liczby — niższy ze środkowych, ostrożniej przy odstających danych). */
    fun middle(c: List<ProductData>): ProductData = c.sortedBy { it.nutrients.kcal }[(c.size - 1) / 2]

    fun note(c: List<ProductData>): String {
        val lo = c.minOf { it.nutrients.kcal }; val hi = c.maxOf { it.nutrients.kcal }
        return "${c.size} warianty różnych marek (${"%.0f".format(lo)}–${"%.0f".format(hi)} kcal/100 g) — wybrano środkowy, sprawdź albo zmień"
    }
}
