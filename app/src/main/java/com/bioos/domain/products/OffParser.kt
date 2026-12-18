package com.bioos.domain.products

import org.json.JSONObject
import kotlin.math.roundToInt

/** Wynik odczytu odpowiedzi Open Food Facts. */
sealed class OffResult {
    data class Found(val product: ProductData) : OffResult()
    /** Produktu nie ma w bazie (status 0). */
    object NotFound : OffResult()
    /** Produkt jest, ale brakuje kcal/makro na 100 g — nie zgadujemy, prosimy o dane z etykiety. */
    data class Incomplete(val name: String, val barcode: String) : OffResult()
    data class Invalid(val message: String) : OffResult()
}

/** Czysty parser JSON z `api/v2/product/{kod}` (bez sieci). */
object OffParser {
    fun parse(barcode: String, json: String): OffResult {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return OffResult.Invalid("Odpowiedź Open Food Facts nie jest poprawnym JSON-em.")
        if (root.optInt("status", 0) != 1) return OffResult.NotFound
        val p = root.optJSONObject("product") ?: return OffResult.NotFound
        return fromProduct(barcode, p)
    }

    /** Jeden obiekt `product` (z wyszukiwania po kodzie albo po nazwie). */
    fun fromProduct(barcode: String, p: JSONObject): OffResult {
        val name = (p.optString("product_name_pl").ifBlank { p.optString("product_name") }).trim()
        val brand = p.optString("brands").split(',').firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        val n = p.optJSONObject("nutriments") ?: return OffResult.Incomplete(name.ifBlank { "produkt $barcode" }, barcode)

        fun num(key: String): Double? = if (n.has(key) && !n.isNull(key)) n.optDouble(key, Double.NaN).takeUnless { it.isNaN() } else null
        val kcal = num("energy-kcal_100g") ?: num("energy_100g")?.let { (it / 4.184).roundToInt().toDouble() } // energy_100g jest w kJ
        val protein = num("proteins_100g"); val fat = num("fat_100g"); val carbs = num("carbohydrates_100g")
        val display = name.ifBlank { "Produkt $barcode" }
        if (kcal == null || protein == null || fat == null || carbs == null) return OffResult.Incomplete(display, barcode)

        val nutrients = Nutrients100(
            kcal = kcal, proteinG = protein, fatG = fat, carbsG = carbs,
            fiberG = num("fiber_100g"),
            sodiumMg = num("sodium_100g")?.let { it * 1000 }, // OFF podaje gramy
            potassiumMg = num("potassium_100g")?.let { it * 1000 },
            magnesiumMg = num("magnesium_100g")?.let { it * 1000 },
            zincMg = num("zinc_100g")?.let { it * 1000 },
            seleniumMcg = num("selenium_100g")?.let { it * 1_000_000 },
            omega3Mg = num("omega-3-fat_100g")?.let { it * 1000 }
        )
        if (!ProductValidation.check(display, nutrients).ok) return OffResult.Incomplete(display, barcode) // dane wewnętrznie sprzeczne
        val qualityNote = DataQuality.onlineOffQualityNote(nutrients)
        val categories = p.optJSONArray("categories_tags")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotEmpty() } } }.orEmpty()
        return OffResult.Found(ProductData(name = display, brand = brand, barcode = barcode, nutrients = nutrients, source = ProductSource.OFF, confirmed = false, qualityNote = qualityNote, categories = categories))
    }

    /** Wynik wyszukiwania po nazwie: tylko produkty z KOMPLETNYMI wartościami (reszta jest policzona w [skipped], nie zgadujemy braków). */
    data class SearchParse(val hits: List<OffHit>, val skipped: Int)
    data class OffHit(val product: ProductData, val polish: Boolean)

    fun parseSearch(json: String): SearchParse? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val arr = root.optJSONArray("products") ?: return null
        val hits = ArrayList<OffHit>()
        var skipped = 0
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            val code = p.optString("code").trim()
            if (code.isEmpty() || Ean.error(code) != null) { skipped++; continue }
            when (val r = fromProduct(Ean.clean(code), p)) {
                is OffResult.Found -> {
                    val polish = p.optJSONArray("countries_tags")?.let { t -> (0 until t.length()).any { t.optString(it) == "en:poland" } } ?: false
                    hits += OffHit(r.product, polish)
                }
                else -> skipped++
            }
        }
        return SearchParse(hits, skipped)
    }
}
