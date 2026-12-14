package com.bioos.domain.ingredients

import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroConfidence
import com.bioos.domain.micro.MicroEntry
import com.bioos.domain.micro.MicroSource
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.UsdaFood

/**
 * Pozycja USDA SR Legacy → pełny produkt (wartości na 100 g wyłącznie z pliku; brak wartości = NULL, nie zero), z mikro, miarami domowymi i wagą jednej sztuki z porcji USDA
 * (np. białko jaja „large” = 33 g, żółtko = 17 g, ząbek czosnku = 3 g). Zapis do bazy produktów dopiero przy użyciu produktu w przepisie (adopcja), nie przy imporcie katalogu.
 */
object UsdaProductBuilder {
    /** Kolejność słów opisujących JEDNĄ sztukę w porcjach USDA; etykieta porcji musi zaczynać się od słowa (np. „large”, „medium (2-1/4" dia)”, „clove”). */
    private val PIECE_WORDS = listOf("large", "medium", "each", "whole", "clove", "slice", "stalk", "small")
    private val PIECE_EXTRA = listOf("potato medium", "cucumber (", "fruit (2-3/8", "fruit (")
    /** Standardowe wagi jednej średniej sztuki z USDA SR Legacy dla produktów, których plik assetu uciął listę porcji do 3 wpisów. */
    private val USDA_MEDIUM_PIECE_G = mapOf(
        173944L to 118.0, // Bananas, raw (medium 7" to 7-7/8")
        170000L to 110.0, // Onions, raw (medium 2-1/2" dia)
        170108L to 119.0, // Peppers, sweet, red, raw (medium)
        170393L to 61.0,  // Carrots, raw (medium)
        170457L to 123.0, // Tomatoes, red, ripe, raw (medium whole)
        171705L to 150.0, // Avocados, raw, all commercial varieties (1 fruit without skin and seed)
        171688L to 182.0  // Apples, raw, with skin (medium)
    )
    private const val ML_CUP = 236.588; private const val ML_TBSP = 14.7868; private const val ML_TSP = 4.92892

    fun pieceWeight(f: UsdaFood): Double? {
        for (w in PIECE_WORDS) f.portions.firstOrNull { (label, g) -> label.lowercase().startsWith(w) && g > 0 }?.let { return it.second }
        for (w in PIECE_EXTRA) f.portions.firstOrNull { (label, g) -> label.lowercase().startsWith(w) && g > 0 }?.let { return it.second }
        return USDA_MEDIUM_PIECE_G[f.fdcId]
    }

    fun toProduct(f: UsdaFood, aliases: List<String> = emptyList()): ProductData {
        val extras = mapOf(
            Micro.CALCIUM to f.calciumMg, Micro.IRON to f.ironMg, Micro.PHOSPHORUS to f.phosphorusMg, Micro.VITAMIN_C to f.vitaminCMg,
            Micro.VITAMIN_E to f.vitaminEMg, Micro.FOLATE to f.folateDfeMcg, Micro.VITAMIN_B12 to f.b12Mcg
        ).mapNotNull { (m, v) -> v?.takeIf { it >= 0.0 && it <= m.maxPer100g }?.let { m to MicroEntry(it, MicroSource.USDA, MicroConfidence.HIGH) } }.toMap()
        val piece = pieceWeight(f)
        return ProductData(
            id = f.fdcId, name = f.description, brand = null, barcode = null, aliases = aliases.distinct(),
            nutrients = Nutrients100(
                kcal = f.kcal, proteinG = f.proteinG, fatG = f.fatG, carbsG = f.carbsG, fiberG = f.fiberG, sodiumMg = f.sodiumMg, potassiumMg = f.potassiumMg,
                magnesiumMg = f.magnesiumMg, zincMg = f.zincMg, seleniumMcg = f.seleniumMcg, vitaminDIu = f.vitaminDIu
            ),
            source = ProductSource.USDA, confirmed = true, pieceWeightG = piece, pieceWeightDefault = piece != null, micro = extras,
            cupG = f.cupG, tbspG = f.tbspG, tspG = f.tspG,
            densityGPerMl = f.cupG?.let { it / ML_CUP } ?: f.tbspG?.let { it / ML_TBSP } ?: f.tspG?.let { it / ML_TSP }
        )
    }
}
