package com.bioos.domain.products

import com.bioos.domain.micro.MicroEntry

/**
 * Przeliczenie produktu liczonego w porcjach na zwykły produkt „na 100 g” — możliwe TYLKO, gdy użytkownik poda wagę porcji (bez niej nie ma czego przeliczać i niczego nie zgadujemy).
 * Skalujemy wszystkie wartości ×100/waga (kolumny produktu i mikro z tabeli); porcja zostaje jako waga sztuki.
 */
object PortionConversion {
    const val MAX_PORTION_WEIGHT_G = 2000.0

    fun toPer100(p: ProductData, portionWeightG: Double?): ProductData? {
        if (!p.portionBased) return null
        val w = portionWeightG?.takeIf { it.isFinite() && it > 0.0 && it <= MAX_PORTION_WEIGHT_G } ?: return null
        val k = 100.0 / w
        val n = p.nutrients
        fun s(v: Double?) = v?.let { it * k }
        val scaled = Nutrients100(
            kcal = n.kcal * k, proteinG = n.proteinG * k, fatG = n.fatG * k, carbsG = n.carbsG * k, fiberG = s(n.fiberG), sodiumMg = s(n.sodiumMg),
            potassiumMg = s(n.potassiumMg), magnesiumMg = s(n.magnesiumMg), zincMg = s(n.zincMg), seleniumMcg = s(n.seleniumMcg), vitaminDIu = s(n.vitaminDIu), omega3Mg = s(n.omega3Mg)
        )
        val micro: Map<com.bioos.domain.micro.Micro, MicroEntry> = p.micro.mapValues { (_, e) -> e.copy(value = e.value?.let { it * k }) }
        return p.copy(nutrients = scaled, micro = micro, portionBased = false, portionLabel = null, pieceWeightG = w, pieceWeightDefault = false, pieceWeightAi = false)
    }
}
