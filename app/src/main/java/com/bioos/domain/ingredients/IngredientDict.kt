package com.bioos.domain.ingredients

import com.bioos.domain.products.ProductData
import com.bioos.domain.products.UsdaFood
import com.bioos.domain.products.UsdaNameMap

/**
 * Słownik składników PL/EN → pozycja źródła referencyjnego (asset `ingredient_dict.tsv`, budowany `tools/build_ingredient_dict.py`, kontrolowany kodem: kategoria, kcal vs makro, kwalifikatory aliasów). Działa offline, bez modelu.
 * Pierwsza kolumna: numer USDA (fdc_id), „M:01.263” (Matvaretabellen) albo „C:9530” (CIQUAL). Słownik NIE zawiera liczb odżywczych: tylko wskazanie pozycji. Nazwy polskie i angielskie stają się aliasami produktu.
 * SŁOWNIK JEST NADRZĘDNY: pozycja z Matvaretabellen/CIQUAL może być „pewna” tylko przez alias ze słownika albo przez dokładną angielską nazwę pozycji; bez wpisu najwyżej „do wyboru”.
 */
data class DictEntry(val fdcId: Long, val pl: List<String>, val en: List<String>, val relaxed: Boolean, val choose: Boolean = false, val note: String? = null, val ref: String = fdcId.toString(), val isDefault: Boolean = false, val category: String = "")

object IngredientDict {
    fun parse(lines: Sequence<String>): List<DictEntry> = lines.filter { it.isNotBlank() && !it.startsWith("#") }.mapNotNull { l ->
        val c = l.split('\t'); if (c.size < 6) return@mapNotNull null
        val id = RefFoodAsset.productIdOfRef(c[0]) ?: c[0].toLongOrNull() ?: return@mapNotNull null
        DictEntry(id, c[1].split('|').filter { it.isNotBlank() }, c[2].split('|').filter { it.isNotBlank() }, c[5] == "1", c.getOrNull(6) == "1", c.getOrNull(7)?.takeIf { it.isNotBlank() }, c[0], c.getOrNull(8) == "1", c.getOrNull(4).orEmpty())
    }.toList()

    /** Grupy „do wyboru”: nazwa (PL/EN) → lista pozycji bez domyślnej (rozpoznawacz zwraca Choose). Te nazwy NIE są aliasami żadnej pojedynczej pozycji. */
    fun chooseGroups(dict: List<DictEntry>): Map<String, List<Long>> = buildMap<String, MutableList<Long>> {
        dict.filter { it.choose }.forEach { e -> (e.pl + e.en).forEach { n -> getOrPut(n) { ArrayList() } += e.fdcId } }
    }

    /** Jawne wpisy domyślne (alias → id pozycji); skrypt buduje je wyłącznie dla kategorii „Spices and Herbs”. */
    fun defaults(dict: List<DictEntry>): Map<String, Long> = buildMap { dict.filter { it.isDefault }.forEach { e -> (e.pl + e.en).forEach { put(it, e.fdcId) } } }

    /** Pozycje kategorii przypraw/ziół (kolor w nazwie nie jest stanem). */
    fun spiceIds(dict: List<DictEntry>): Set<Long> = dict.filter { it.category == "Spices and Herbs" }.mapTo(HashSet()) { it.fdcId }

    /**
     * Produkty referencyjne jako kandydaci rozpoznawacza (USDA + Matvaretabellen + CIQUAL). Aliasy: nazwy potoczne USDA (Common Name), nazwy ze słownika (PL i EN) i polskie nazwy ze słownika startowego ([UsdaNameMap]);
     * nazwa norweska NIE jest aliasem. Notatka opcji „do wyboru” (np. „inny produkt: kvarg 1%”) trafia do [ProductData.qualityNote] i jest pokazywana przy kandydacie.
     * [includeNonGeneric] = false ukrywa kategorie nieogólne USDA (dania sieciowe, żywność dla niemowląt…).
     */
    fun catalog(foods: List<UsdaFood>, dict: List<DictEntry>, includeNonGeneric: Boolean = false, refs: List<RefFood> = emptyList()): List<ProductData> {
        val byId = dict.filter { !it.choose }.groupBy { it.fdcId }
        val notes = dict.filter { it.choose && it.note != null }.associate { it.fdcId to it.note!! }
        val rules = UsdaNameMap.rules.associateBy { it.description }
        val usda = foods.filter { includeNonGeneric || it.generic }.map { f ->
            val names = ArrayList<String>(f.commonNames)
            val plFromDict = ArrayList<String>()
            byId[f.fdcId]?.forEach { names += it.pl; names += it.en; plFromDict += it.pl }
            rules[f.description]?.let { names += it.name; names += it.aliases }
            val plLabel = com.bioos.domain.products.PolishProductDisplay.labelFromDict(f.description, plFromDict)
            UsdaProductBuilder.toProduct(f, names).let { p ->
                val withNote = notes[f.fdcId]?.let { n -> p.copy(qualityNote = n) } ?: p
                if (plLabel != null) withNote.copy(polishLabel = plLabel) else withNote
            }
        }
        val ref = refs.map { f ->
            val names = ArrayList<String>()
            val plFromDict = ArrayList<String>()
            byId[f.productId]?.forEach { names += it.pl; names += it.en; plFromDict += it.pl }
            val plLabel = com.bioos.domain.products.PolishProductDisplay.labelFromDict(f.nameEn, plFromDict)
            RefFoodAsset.toProduct(f, names, notes[f.productId]).let { p ->
                if (plLabel != null) p.copy(polishLabel = plLabel) else p
            }
        }
        return usda + ref
    }
}
