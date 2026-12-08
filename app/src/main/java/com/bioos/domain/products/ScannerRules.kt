package com.bioos.domain.products

import com.bioos.domain.format.PolishNumbers
import com.bioos.domain.ingredients.TypicalDeviation
import com.bioos.domain.ingredients.TypicalReference
import com.bioos.domain.ingredients.TypicalSet
import com.bioos.domain.kitchen.AmountInput
import com.bioos.domain.kitchen.AmountResult

/** Chip „1 porcja (55 g)” na karcie wyniku skanu: produkt ma dane o wadze porcji/sztuki; stuknięcie wpisuje [grams] w pole ilości. */
data class PortionChip(val label: String, val grams: Double)

/** Stan przycisku „Użyj w Kuchni” na karcie wyniku. */
sealed class KitchenUse {
    /** Można użyć; [grams] = null → produkt trafi do szkicu „bez ilości” (pole ilości w Kuchni). */
    data class Ready(val grams: Double?) : KitchenUse()
    /** Pole ilości wypełnione, ale niepoprawne (brak gęstości/wagi sztuki, zero, > limitu) — [message] mówi, co poprawić. */
    data class BadAmount(val message: String) : KitchenUse()
    /** Produkt liczony w PORCJACH (wartości na porcję): nie trafia do szkicu dania (decyzja 46d) — dodajesz porcję w Produktach. */
    object PortionProduct : KitchenUse()
}

/**
 * Reguły karty wyniku skanera (2f1): tylko PREZENTACJA gotowych danych. Droga zapisu (`ProductRepository.lookupBarcode`, produkt z OFF = „do potwierdzenia”) i ostrzeżenie o odchyleniu
 * (decyzja 108, [TypicalDeviation], te same progi) bez zmian — skaner pokazuje je informacyjnie.
 */
object ScannerRules {
    /** Znaczniki karty: dla niepotwierdzonego OFF pierwszy znacznik to „OFF !” (dane społeczności), reszta jak w [ProductCardModel]. */
    fun tags(p: ProductData): List<CardTag> {
        val base = ProductCardModel.tags(p)
        return if (p.source == ProductSource.OFF && !p.confirmed) listOf(CardTag("OFF !", TagTone.WARN)) + base.drop(1) else base
    }

    /** Ostrzeżenie o odchyleniu od typowej wartości („odbiega od typowej: 499 vs ok. 50 kcal/100 g”) albo null. Informacyjnie — nie blokuje niczego na karcie. */
    fun deviationNote(p: ProductData, set: TypicalSet = TypicalReference.set): String? = TypicalDeviation.check(p, set)?.message

    /** „1 porcja (55 g)” dla produktów z danymi o wadze porcji/sztuki (nie dla liczonych w porcjach — ich wartości nie są na 100 g). */
    fun portionChip(p: ProductData): PortionChip? {
        val g = p.pieceWeightG?.takeIf { it > 0.0 } ?: return null
        if (p.portionBased) return null
        return PortionChip("1 porcja (${PolishNumbers.trimmed(g)} g)", g)
    }

    /** Ilość z pola (g, ml, łyżka, szklanka, szt.) z danymi WYBRANEGO produktu; puste pole = null. Brak gęstości/wagi sztuki = prośba o gramy. */
    fun amount(p: ProductData, text: String): AmountResult? = text.takeIf { it.isNotBlank() }?.let { AmountInput.parse(it, p, p.name) }

    fun kitchenUse(p: ProductData, text: String): KitchenUse {
        if (p.portionBased) return KitchenUse.PortionProduct
        return when (val r = amount(p, text)) {
            null -> KitchenUse.Ready(null)
            is AmountResult.Ok -> KitchenUse.Ready(r.grams)
            is AmountResult.Bad -> KitchenUse.BadAmount(r.message)
        }
    }
}
