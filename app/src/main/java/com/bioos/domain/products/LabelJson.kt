package com.bioos.domain.products

import org.json.JSONObject

/** Odczyt etykiety ze zdjęcia: nazwa/marka widoczne na opakowaniu + liczby z tabeli (na 100 g). */
data class LabelPhotoResult(val name: String?, val brand: String?, val parse: LabelParse)

/**
 * Parser odpowiedzi modelu, który TYLKO przepisuje tabelę wartości odżywczych ze zdjęcia. Model nie podaje liczb z wiedzy —
 * nieczytelne pola mają być `null`, a użytkownik i tak potwierdza wszystko w formularzu przed zapisem.
 */
object LabelJson {
    fun parse(raw: String): LabelPhotoResult? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val j = runCatching { JSONObject(raw.substring(start, end + 1)) }.getOrNull() ?: return null
        fun num(key: String): Double? =
            if (j.has(key) && !j.isNull(key)) j.optDouble(key, Double.NaN).takeUnless { it.isNaN() } else null
        fun text(key: String): String? = if (j.has(key) && !j.isNull(key)) j.optString(key).trim().takeIf { it.isNotEmpty() && it != "null" } else null

        val parse = LabelParse(
            kcal = num("kcal"), proteinG = num("proteinG"), fatG = num("fatG"), carbsG = num("carbsG"),
            fiberG = num("fiberG"), sodiumMg = num("sodiumMg"),
            warnings = listOf("Liczby odczytał model ze zdjęcia — porównaj każdą z opakowaniem, zanim zapiszesz."),
            saturatedFatG = num("saturatedFatG"), sugarsG = num("sugarsG"), portionG = num("portionG"), packageG = num("packageG")
        )
        val anyNumber = listOf(parse.kcal, parse.proteinG, parse.fatG, parse.carbsG, parse.fiberG, parse.sodiumMg).any { it != null }
        if (!anyNumber && text("name") == null) return null
        return LabelPhotoResult(text("name"), text("brand"), parse)
    }
}

/** Odczyt AI jako [LabelReading] (kolumna „na 100 g”, bo o to prosimy model); używany tylko dla pól, których nie ustalił OCR na telefonie. */
fun LabelPhotoResult.toReading(): LabelReading {
    val m = LinkedHashMap<LabelField, Double>()
    parse.kcal?.let { m[LabelField.KCAL] = it }; parse.proteinG?.let { m[LabelField.PROTEIN] = it }; parse.fatG?.let { m[LabelField.FAT] = it }
    parse.carbsG?.let { m[LabelField.CARBS] = it }; parse.fiberG?.let { m[LabelField.FIBER] = it }; parse.sodiumMg?.let { m[LabelField.SODIUM] = it }
    parse.saturatedFatG?.let { m[LabelField.SATURATED] = it }; parse.sugarsG?.let { m[LabelField.SUGARS] = it }
    return LabelReading(per100 = m, portionG = parse.portionG, packageG = parse.packageG, name = name, brand = brand, warnings = parse.warnings)
}
