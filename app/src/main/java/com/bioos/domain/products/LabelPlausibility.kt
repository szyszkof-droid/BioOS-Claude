package com.bioos.domain.products

import java.util.Locale

/** Niemożliwa wartość przy polu etykiety. [suggestion] = wartość po przesunięciu przecinka (÷10 albo ÷100), która spełnia ograniczenia — tylko PODPOWIEDŹ, nigdy poprawka automatyczna. */
data class FieldIssue(val field: LabelField, val message: String, val suggestion: Double? = null) {
    /** Tekst podpowiedzi na przycisku („Czy chodziło o 53,0?”) i wartość wpisywana po stuknięciu. */
    val suggestionText: String? get() = suggestion?.let { LabelPlausibility.one(it) }
}

/**
 * Kontrola wiarygodności odczytu etykiety (czysta funkcja, bez OCR i AI): odczyt może zgubić przecinek (76,3 → 763, 53,0 → 530). Reguły fizyczne dla wartości NA 100 g:
 * nasycone ≤ tłuszcz; cukry ≤ węglowodany; każda wartość w gramach ≤ 100 g; białko + tłuszcz + węglowodany (+ błonnik, jeśli podany) ≤ 100 g (z luzem na zaokrąglenia etykiet);
 * sól wyliczona z sodu (sód × 2,5) ≤ 100 g. Dla produktu liczonego w PORCJACH sprawdzamy tylko relacje (nasycone ≤ tłuszcz, cukry ≤ węglowodany), bo wartości na porcję nie mają stałego limitu 100 g.
 * Naruszenie blokuje zapis do poprawy ([com.bioos.domain.products.LabelEdit.build]); podpowiedź ÷10/÷100 pokazuje UI jako przycisk.
 */
object LabelPlausibility {
    /** Luz na zaokrąglenia etykiet (jak przy kontroli energii: producenci zaokrąglają makro do 0,1–1 g). */
    const val SUM_SLACK_G = 2.0
    const val SALT_PER_SODIUM = 2.5
    private val PL = Locale("pl", "PL")
    private val GRAM_FIELDS = listOf(LabelField.PROTEIN, LabelField.FAT, LabelField.SATURATED, LabelField.CARBS, LabelField.SUGARS, LabelField.FIBER)

    fun one(v: Double): String = String.format(PL, "%.1f", v)
    private fun n(v: Double): String = if (v == Math.floor(v) && v < 1e9) v.toLong().toString() else one(v)

    /** Pierwsza z wartości ÷10, ÷100 (w tej kolejności), dla której [ok] jest spełnione. */
    private fun shifted(v: Double, ok: (Double) -> Boolean): Double? = listOf(v / 10.0, v / 100.0).firstOrNull { it >= 0.0 && ok(it) }

    fun check(values: Map<LabelField, Double?>, portionMode: Boolean = false): List<FieldIssue> {
        val out = ArrayList<FieldIssue>()
        fun v(f: LabelField) = values[f]?.takeIf { it.isFinite() && it >= 0.0 }
        val fat = v(LabelField.FAT); val sat = v(LabelField.SATURATED); val carbs = v(LabelField.CARBS); val sug = v(LabelField.SUGARS)

        if (sat != null && fat != null && sat > fat + LabelParams.SUBFIELD_SLACK_G)
            out += FieldIssue(LabelField.SATURATED, "niemożliwa wartość: nasycone ${n(sat)} g > tłuszcz ${n(fat)} g — sprawdź przecinek", shifted(sat) { it <= fat + LabelParams.SUBFIELD_SLACK_G })
        if (sug != null && carbs != null && sug > carbs + LabelParams.SUBFIELD_SLACK_G)
            out += FieldIssue(LabelField.SUGARS, "niemożliwa wartość: cukry ${n(sug)} g > węglowodany ${n(carbs)} g — sprawdź przecinek", shifted(sug) { it <= carbs + LabelParams.SUBFIELD_SLACK_G })
        if (portionMode) return out

        val over100 = LinkedHashSet<LabelField>()
        for (f in GRAM_FIELDS) {
            val x = v(f) ?: continue
            if (x > 100.0) { over100 += f; if (out.none { it.field == f }) out += FieldIssue(f, "niemożliwa wartość: ${f.label.lowercase()} ${n(x)} g > 100 g na 100 g produktu — sprawdź przecinek", shifted(x) { it <= 100.0 }) }
        }
        v(LabelField.SODIUM)?.let { na ->
            val salt = na * SALT_PER_SODIUM / 1000.0
            if (salt > 100.0) out += FieldIssue(LabelField.SODIUM, "niemożliwa wartość: sód ${n(na)} mg to ok. ${n(salt)} g soli > 100 g — sprawdź przecinek", shifted(na) { it * SALT_PER_SODIUM / 1000.0 <= 100.0 })
        }
        // suma makro: tylko gdy żadna pojedyncza wartość nie jest już ponad 100 g (żeby nie dublować komunikatów)
        val parts = listOf(LabelField.PROTEIN, LabelField.FAT, LabelField.CARBS, LabelField.FIBER).mapNotNull { f -> v(f)?.let { f to it } }
        val hasCore = v(LabelField.PROTEIN) != null && fat != null && carbs != null
        if (hasCore && over100.none { it in parts.map { p -> p.first } }) {
            val sum = parts.sumOf { it.second }
            if (sum > 100.0 + SUM_SLACK_G) {
                val (f, big) = parts.maxByOrNull { it.second }!!
                val withFiber = parts.any { it.first == LabelField.FIBER }
                out += FieldIssue(
                    f, "niemożliwa wartość: białko + tłuszcz + węglowodany${if (withFiber) " + błonnik" else ""} = ${n(sum)} g > 100 g — sprawdź przecinek (największa wartość: ${f.label.lowercase()} ${n(big)} g)",
                    shifted(big) { sum - big + it <= 100.0 + SUM_SLACK_G }
                )
            }
        }
        return out
    }

    /** Komunikaty starej kontroli ([LabelChecks]), które ta kontrola pokazuje przy polu — nowy układ nie dubluje ich na dole listy. */
    fun coveredByFieldIssues(message: String): Boolean =
        message.startsWith("Nasycone (") || message.startsWith("Cukry (") || message.startsWith("Białko + tłuszcz + węglowodany przekraczają")
}
