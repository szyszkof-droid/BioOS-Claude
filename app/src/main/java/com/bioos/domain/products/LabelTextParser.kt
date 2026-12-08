package com.bioos.domain.products

import kotlin.math.roundToInt

/**
 * Wynik czytania tekstu z etykiety (podyktowanego klawiaturą głosową albo wklejonego). Pola, których nie znaleziono, zostają null —
 * kod niczego nie zgaduje, a użytkownik i tak potwierdza wszystkie liczby w formularzu.
 */
data class LabelParse(
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val fatG: Double? = null,
    val carbsG: Double? = null,
    val fiberG: Double? = null,
    val sodiumMg: Double? = null,
    val warnings: List<String> = emptyList(),
    /** Rozszerzenia (odczyt AI ze zdjęcia): nasycone, cukry, waga porcji i opakowania — null = nie odczytano. */
    val saturatedFatG: Double? = null,
    val sugarsG: Double? = null,
    val portionG: Double? = null,
    val packageG: Double? = null
) {
    val missingRequired: List<String>
        get() = buildList {
            if (kcal == null) add("kalorie")
            if (proteinG == null) add("białko")
            if (fatG == null) add("tłuszcz")
            if (carbsG == null) add("węglowodany")
        }
}

object LabelTextParser {
    private const val NUM = """(\d+(?:[.,]\d+)?)"""
    private val KCAL = Regex("""$NUM\s*kcal""")
    private val KJ = Regex("""$NUM\s*kj""")
    private val PORTION = Regex("porcj")
    private val PER_100 = Regex("""100\s*(g|ml)""")

    /** Pierwsza liczba po słowie kluczowym (do 25 znaków bez cyfr między nimi) + opcjonalna jednostka. */
    private fun find(text: String, keyword: String): Pair<Double, String>? {
        val m = Regex("""$keyword[^0-9]{0,25}$NUM\s*(kcal|kj|mg|mcg|g)?""").find(text) ?: return null
        val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        return v to m.groupValues[2]
    }

    private fun first(re: Regex, text: String): Double? = re.find(text)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()

    fun parse(raw: String): LabelParse {
        val t = PolishText.fold(raw)
        val warnings = mutableListOf<String>()

        // energia: kcal ma pierwszeństwo; sam kJ przeliczamy (1 kcal = 4,184 kJ)
        var kcal = first(KCAL, t)
        if (kcal == null) {
            val kj = first(KJ, t)
            if (kj != null) {
                kcal = (kj / 4.184).roundToInt().toDouble()
                warnings += "Podano tylko kJ — przeliczono na kcal (÷ 4,184). Sprawdź z opakowaniem."
            }
        }
        if (kcal == null) kcal = find(t, """(?:kalori\w*|energia|wartosc energetyczna)""")?.first

        val protein = find(t, """bialk\w*""")?.first
        val fat = find(t, """tluszcz(?!owe)\w*""")?.first
        val carbs = find(t, """weglowodan\w*""")?.first
        val fiber = find(t, """blonnik\w*""")?.first

        // sód: wprost w mg albo z soli (sód = sól ÷ 2,5)
        var sodium: Double? = null
        find(t, """\bsod\w*""")?.let { (v, unit) -> sodium = if (unit == "g") v * 1000 else v }
        if (sodium == null) {
            find(t, """\bsol\w*""")?.let { (v, unit) ->
                if (unit == "g" || unit == "") {
                    sodium = (v / 2.5) * 1000
                    warnings += "Sód policzony z soli (sól ÷ 2,5) — to przybliżenie."
                }
            }
        }

        if (PORTION.containsMatchIn(t) && !PER_100.containsMatchIn(t)) {
            warnings += "Wygląda na wartości na porcję, a nie na 100 g — przelicz na 100 g przed zapisem."
        }
        return LabelParse(kcal, protein, fat, carbs, fiber, sodium, warnings)
    }
}
