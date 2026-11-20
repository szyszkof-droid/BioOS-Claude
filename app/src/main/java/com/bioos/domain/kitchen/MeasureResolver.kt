package com.bioos.domain.kitchen

import com.bioos.domain.dishes.HouseUnit
import com.bioos.domain.dishes.QuantityParser
import com.bioos.domain.dishes.QuantityResolver
import com.bioos.domain.dishes.RecipeQtyParams
import com.bioos.domain.dishes.UnitConv
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData

/** Znane gęstości płynów (g/ml) używane TYLKO gdy produkt nie ma gęstości w danych; zawsze z oznaczeniem założenia. Wartości podane przez użytkownika (zgłoszenie z czatu Kuchni). */
object LiquidDensity {
    data class Hit(val gPerMl: Double, val what: String)

    fun of(vararg names: String): Hit? {
        val t = " " + names.joinToString(" ") { PolishText.fold(it) } + " "
        fun has(vararg w: String) = w.any { t.contains(it) }
        return when {
            has("cola", "coli", "napoj gazowan", "napoje gazowane", "napoju gazowan", "lemoniad", "sprite", "fanta", "pepsi", "carbonated") -> Hit(1.04, "napój gazowany")
            has("mlek", "milk") && !has("kokos", "coconut", "migdal", "almond", "skondensowan", "condensed", "w proszku") -> Hit(1.03, "mleko")
            has(" sok ", " soku ", " soki ", "juice") -> Hit(1.05, "sok")
            has("oliw", "olej", " oil", "oil,") -> Hit(0.92, "olej")
            has("miod", "honey") -> Hit(1.4, "miód")
            has(" woda ", " wody ", " woda,", " wode ", " woda.", " water ", "water,") && !has("coconut", "kokos") -> Hit(1.0, "woda")
            else -> null
        }
    }
}

sealed class MeasureOutcome {
    data class Grams(val grams: Double, val note: String, val warn: Boolean) : MeasureOutcome()
    data class Unresolved(val question: String) : MeasureOutcome()
}

/** Miara „jak powiedziano” (np. „1 szklanka”, „2 łyżki”, „250 ml”) → gramy: dane produktu (porcje USDA, gęstość) → znane gęstości płynów (z założeniem) → pytanie. */
object MeasureResolver {
    private fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v)

    /** Gramy z miary płynu BEZ produktu (składnik jeszcze nie wybrany/nieznany): tylko gdy nazwa z wypowiedzi ma znaną gęstość; inaczej null. */
    fun gramsWithoutProduct(measure: String, spokenName: String): Double? {
        val lq = QuantityParser.parse(measure)
        lq.grams?.let { return it }
        val ml = lq.ml ?: lq.house?.let { h ->
            val each = when (h) { HouseUnit.GLASS -> RecipeQtyParams.ML_GLASS; HouseUnit.TBSP -> RecipeQtyParams.ML_TBSP; HouseUnit.TSP -> RecipeQtyParams.ML_TSP; HouseUnit.CUP -> UnitConv.CUP_ML }
            each * (lq.houseCount ?: 1.0)
        } ?: return null
        return LiquidDensity.of(spokenName)?.let { ml * it.gPerMl }
    }

    fun resolve(measure: String, product: ProductData, spokenName: String): MeasureOutcome {
        val lq = QuantityParser.parse(measure)
        lq.grams?.let { return MeasureOutcome.Grams(it, "z tekstu", false) }
        QuantityResolver.grams(lq, product)?.let { return MeasureOutcome.Grams(it.grams, it.note, it.warn) }
        val ml = lq.ml ?: lq.house?.let { h ->
            val each = when (h) { HouseUnit.GLASS -> RecipeQtyParams.ML_GLASS; HouseUnit.TBSP -> RecipeQtyParams.ML_TBSP; HouseUnit.TSP -> RecipeQtyParams.ML_TSP; HouseUnit.CUP -> UnitConv.CUP_ML }
            each * (lq.houseCount ?: 1.0)
        }
        if (ml != null) {
            LiquidDensity.of(product.name, spokenName)?.let { d ->
                return MeasureOutcome.Grams(ml * d.gPerMl, "${fmt(ml)} ml × ${"%.2f".format(java.util.Locale.US, d.gPerMl)} g/ml (założenie: ${d.what}) !", true)
            }
        }
        return MeasureOutcome.Unresolved("„$measure ${spokenName.trim()}”: nie znam gęstości ani wagi tej miary — podaj gramy albo ml.")
    }
}
