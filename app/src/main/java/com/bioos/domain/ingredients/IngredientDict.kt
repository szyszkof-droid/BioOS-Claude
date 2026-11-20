package com.bioos.domain.ingredients

import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.UsdaFood
import com.bioos.domain.products.UsdaNameMap

/**
 * Słownik składników PL/EN → pozycja USDA (asset `ingredient_dict.tsv`, budowany `tools/build_ingredient_dict.py`, kontrolowany kodem: kategoria, kcal vs makro). Działa offline, bez modelu.
 * Słownik NIE zawiera liczb odżywczych: tylko wskazanie pozycji (fdc_id). Nazwy polskie i angielskie stają się aliasami produktu USDA.
 */
data class DictEntry(val fdcId: Long, val pl: List<String>, val en: List<String>, val relaxed: Boolean, val choose: Boolean = false)

object IngredientDict {
    fun parse(lines: Sequence<String>): List<DictEntry> = lines.filter { it.isNotBlank() && !it.startsWith("#") }.mapNotNull { l ->
        val c = l.split('\t'); if (c.size < 6) return@mapNotNull null
        DictEntry(c[0].toLongOrNull() ?: return@mapNotNull null, c[1].split('|').filter { it.isNotBlank() }, c[2].split('|').filter { it.isNotBlank() }, c[5] == "1", c.getOrNull(6) == "1")
    }.toList()

    /** Grupy „do wyboru”: nazwa (PL/EN) → lista pozycji USDA bez domyślnej (rozpoznawacz zwraca Choose). Te nazwy NIE są aliasami żadnej pojedynczej pozycji. */
    fun chooseGroups(dict: List<DictEntry>): Map<String, List<Long>> = buildMap<String, MutableList<Long>> {
        dict.filter { it.choose }.forEach { e -> (e.pl + e.en).forEach { n -> getOrPut(n) { ArrayList() } += e.fdcId } }
    }

    /**
     * Produkty USDA jako kandydaci rozpoznawacza. Aliasy: nazwy potoczne USDA (Common Name), nazwy ze słownika (PL i EN) oraz polskie nazwy ze słownika startowego ([UsdaNameMap]) dla tej samej pozycji.
     * [includeNonGeneric] = false ukrywa kategorie nieogólne (dania sieciowe, żywność dla niemowląt…): są w bazie, ale nie w wynikach domyślnie.
     */
    fun catalog(foods: List<UsdaFood>, dict: List<DictEntry>, includeNonGeneric: Boolean = false): List<ProductData> {
        val byId = dict.filter { !it.choose }.groupBy { it.fdcId }
        val rules = UsdaNameMap.rules.associateBy { it.description }
        return foods.filter { includeNonGeneric || it.generic }.map { f ->
            val names = ArrayList<String>(f.commonNames)
            byId[f.fdcId]?.forEach { names += it.pl; names += it.en }
            rules[f.description]?.let { names += it.name; names += it.aliases }
            ProductData(f.fdcId, f.description, null, null, names.distinct(), Nutrients100(f.kcal, f.proteinG, f.fatG, f.carbsG), ProductSource.USDA, confirmed = true)
        }
    }
}
