package com.bioos.domain.ingredients

import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroConfidence
import com.bioos.domain.micro.MicroEntry
import com.bioos.domain.micro.MicroSource
import com.bioos.domain.products.FastNumber
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource

/**
 * Europejskie źródła referencyjne w jednym formacie assetu (budują je `tools/build_matvare_asset.py` i `tools/build_ciqual_asset.py`; każdy rekord zwalidowany kodem):
 *  • Matvaretabellen (Mattilsynet, norweska tabela składu żywności; CC BY 4.0) — `matvare_foods.tsv`, wartości na 100 g części jadalnej,
 *  • CIQUAL 2020 (ANSES; Zenodo 4770202) — `ciqual_foods.tsv`, wartości na 100 g.
 * Nazwa angielska jest nazwą pozycji (używaną do dopasowania i wyświetlania); nazwa norweska to alias TECHNICZNY — nie bierze udziału w dopasowaniu, żeby nie dawać „pewnych” trafień z obcego języka.
 */
data class RefFood(
    val source: String, val id: String, val group: String, val nameEn: String, val nameNb: String, val state: String, val kcal: Double,
    val proteinG: Double, val fatG: Double, val carbsG: Double, val fiberG: Double?, val alcoholG: Double?,
    val sodiumMg: Double?, val potassiumMg: Double?, val calciumMg: Double?, val ironMg: Double?, val magnesiumMg: Double?, val zincMg: Double?, val seleniumUg: Double?,
    val vitDUg: Double?, val phosphorusMg: Double?, val vitCMg: Double?, val vitEMg: Double?, val folateUg: Double?, val b12Ug: Double?, val dlG: Double?
) {
    /** Numeryczny identyfikator w ProductData.id (rozłączny z USDA fdc_id ≈ 1,6–1,8 mln): Matvaretabellen „01.263” → 10 000 001 263; CIQUAL 9530 → 20 000 009 530. */
    val productId: Long get() = RefFoodAsset.productId(source, id)
    val ref: String get() = (if (source == ProductSource.MATVARE) "M:" else "C:") + id
}

object RefFoodAsset {
    private const val MV_BASE = 10_000_000_000L
    private const val CQ_BASE = 20_000_000_000L

    fun productId(source: String, id: String): Long = (if (source == ProductSource.MATVARE) MV_BASE else CQ_BASE) + id.filter { it.isDigit() }.toLong()

    /** Czy to odwołanie do pozycji referencyjnej w słowniku („M:01.263”, „C:9530”); USDA to sam numer. */
    fun productIdOfRef(ref: String): Long? = when {
        ref.startsWith("M:") -> productId(ProductSource.MATVARE, ref.substring(2))
        ref.startsWith("C:") -> productId(ProductSource.CIQUAL, ref.substring(2))
        else -> null
    }

    fun parse(lines: Sequence<String>, source: String): List<RefFood> {
        val out = ArrayList<RefFood>()
        for (line in lines) {
            if (line.isBlank() || line.startsWith("#")) continue
            val c = line.split('\t')
            if (c.size < 26) continue
            fun d(i: Int) = FastNumber.double(c.getOrNull(i))
            val kcal = d(5) ?: continue; val p = d(6) ?: continue; val f = d(7) ?: continue; val ch = d(8) ?: continue
            val name = c[2].trim(); if (name.isEmpty() || c[0].none { it.isDigit() }) continue          // pozycja bez nazwy angielskiej nie wchodzi do dopasowania
            out += RefFood(
                source, c[0], c[1], name, c[3], c[4], kcal, p, f, ch, d(9), d(10), d(11), d(12), d(13), d(14), d(15), d(16), d(17), d(18), d(19), d(20), d(21), d(22), d(23), d(24)
            )
        }
        return out
    }

    /** Pozycja → pełny produkt (wartości z pliku; brak = NULL). Witamina D µg → IU (×40). Gęstość z miary „dl” (g/dl ÷ 100); bez miar sztuk (nie zgadujemy wagi). */
    fun toProduct(f: RefFood, aliases: List<String> = emptyList(), note: String? = null): ProductData {
        val ms = if (f.source == ProductSource.MATVARE) MicroSource.MATVARE else MicroSource.CIQUAL
        val extras = mapOf(
            Micro.CALCIUM to f.calciumMg, Micro.IRON to f.ironMg, Micro.PHOSPHORUS to f.phosphorusMg, Micro.VITAMIN_C to f.vitCMg,
            Micro.VITAMIN_E to f.vitEMg, Micro.FOLATE to f.folateUg, Micro.VITAMIN_B12 to f.b12Ug
        ).mapNotNull { (m, v) -> v?.takeIf { it >= 0.0 && it <= m.maxPer100g }?.let { m to MicroEntry(it, ms, MicroConfidence.HIGH) } }.toMap()
        return ProductData(
            id = f.productId, name = f.nameEn, brand = null, barcode = null, aliases = aliases.distinct(),
            nutrients = Nutrients100(
                kcal = f.kcal, proteinG = f.proteinG, fatG = f.fatG, carbsG = f.carbsG, fiberG = f.fiberG, sodiumMg = f.sodiumMg, potassiumMg = f.potassiumMg,
                magnesiumMg = f.magnesiumMg, zincMg = f.zincMg, seleniumMcg = f.seleniumUg, vitaminDIu = f.vitDUg?.let { it * 40.0 }
            ),
            source = f.source, confirmed = true, micro = extras, densityGPerMl = f.dlG?.takeIf { it > 0 }?.let { it / 100.0 }, qualityNote = note
        )
    }
}
