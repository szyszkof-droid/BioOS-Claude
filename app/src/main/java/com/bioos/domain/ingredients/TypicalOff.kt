package com.bioos.domain.ingredients

import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource

/**
 * Rekord „typowy produkt z OFF” (decyzja użytkownika 2026-11-23): MEDIANA z co najmniej [TypicalSet.MIN_N] zwalidowanych produktów Open Food Facts z jednej kategorii (tagi OFF + ZMIERZONY tłuszcz,
 * nie procent w nazwie), z rozrzutem p25–p75. Generuje go skrypt `tools/build_off_typical.py` (asset `typical_off.tsv`); aplikacja niczego tu nie liczy ani nie zgaduje.
 *
 * [mode]: `estimate` = rekord z wartościami (fraza w pełni określona daje „pewne” z „!”), `choose` = rozrzut > 25% kcal (tylko „do wyboru”, brak produktu typowego),
 * `missing` = za mało produktów (rekordu NIE ma: „brak danych”, nigdy obcy produkt).
 */
data class TypicalRecord(
    val id: String, val name: String, val mode: String, val n: Int,
    val kcal: Double?, val protein: Double?, val fat: Double?, val carbs: Double?, val fiber: Double?, val sugars: Double?, val salt: Double?, val saturated: Double?,
    val kcalP25: Int?, val kcalP75: Int?, val provenance: String, val phrases: List<String>, val group: String,
    /** Wyrażenia nazwy (po usunięciu ogonków) z `typical_products.tsv`: nazwa musi pasować do [nameRe] i nie pasować do [nameNot] — dla kontroli odchylenia ([TypicalDeviation]). */
    val nameRe: String = "", val nameNot: String = ""
) {
    val isEstimate: Boolean get() = mode == MODE_ESTIMATE && kcal != null && protein != null && fat != null && carbs != null

    companion object {
        const val MODE_ESTIMATE = "estimate"
        const val MODE_CHOOSE = "choose"
        const val MODE_MISSING = "missing"
    }
}

class TypicalSet(val records: List<TypicalRecord>, val snapshotDate: String = "") {
    companion object {
        const val MIN_N = 15
        val EMPTY = TypicalSet(emptyList())
        /** Znacznik w nazwie produktu: widoczny wszędzie, gdzie widać nazwę (lista składników, sumy, dziennik). */
        const val MARK = "typowa wartość OFF !"
    }

    /** Opis do pokazania użytkownikowi: „typowa wartość z N produktów OFF, rozrzut X–Y kcal/100 g”. */
    fun description(r: TypicalRecord): String =
        "typowa wartość z ${r.n} produktów OFF, rozrzut ${r.kcalP25}–${r.kcalP75} kcal/100 g" + (if (snapshotDate.isNotBlank()) " (zrzut z $snapshotDate)" else "") + " !"

    /** Produkt do użycia w przepisie: źródło OFF_TYPICAL, „do potwierdzenia”, nazwa z „!”, proweniencja w [ProductData.qualityNote]. null dla rekordu bez wartości. */
    fun product(r: TypicalRecord): ProductData? {
        if (!r.isEstimate) return null
        return ProductData(
            name = r.name.replaceFirstChar { it.uppercase() } + " — " + MARK, barcode = "typical:${r.id}", aliases = r.phrases,   // aliasy = frazy, na które rekord odpowiada
            nutrients = Nutrients100(r.kcal!!, r.protein!!, r.fat!!, r.carbs!!, fiberG = r.fiber, sodiumMg = r.salt?.let { it * 400.0 }),   // sód = sól / 2,5
            source = ProductSource.OFF_TYPICAL, confirmed = false, qualityNote = description(r)
        )
    }
}

object TypicalOffAsset {
    private fun d(s: String?) = s?.trim()?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()

    fun parse(lines: Sequence<String>): TypicalSet {
        var header: List<String>? = null; var snapshot = ""
        val recs = ArrayList<TypicalRecord>()
        for (line in lines) {
            if (line.isBlank()) continue
            if (line.startsWith("#")) { line.split('\t').drop(1).firstOrNull { it.startsWith("snapshot_date=") }?.let { snapshot = it.substringAfter('=') }; continue }
            val f = line.split('\t')
            val h = header
            if (h == null) { header = f; continue }
            fun col(n: String) = h.indexOf(n).let { if (it < 0) null else f.getOrNull(it) }
            val id = col("id")?.trim().orEmpty(); if (id.isEmpty()) continue
            recs += TypicalRecord(
                id, col("name").orEmpty().trim(), col("mode").orEmpty().trim(), col("n")?.trim()?.toIntOrNull() ?: 0,
                d(col("kcal")), d(col("protein")), d(col("fat")), d(col("carbs")), d(col("fiber")), d(col("sugars")), d(col("salt")), d(col("saturated")),
                d(col("kcal_p25"))?.toInt(), d(col("kcal_p75"))?.toInt(), col("provenance").orEmpty().trim(),
                col("phrases").orEmpty().split('|').map { it.trim() }.filter { it.isNotEmpty() }, col("group").orEmpty().trim(), col("name_re").orEmpty().trim(), col("name_not").orEmpty().trim()
            )
        }
        return TypicalSet(recs, snapshot)
    }
}
