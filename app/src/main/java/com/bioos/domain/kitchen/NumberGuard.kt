package com.bioos.domain.kitchen

import com.bioos.domain.products.PolishText

data class GuardedText(val text: String, val removedClauses: Int)

/**
 * Liczby odżywcze (kcal, białko, tłuszcz, węglowodany, błonnik, mikro) mogą pochodzić WYŁĄCZNIE z narzędzi (kod + baza produktów).
 * Jeśli model mimo to poda taką liczbę w tekście, ta CZĘŚĆ zdania (do przecinka/średnika/kropki) jest zastępowana znacznikiem.
 * NIE ruszamy ilości składników („200 g serka”), czasów („15 minut”), temperatur („180°C”) ani liczby porcji.
 * Ograniczenie: „30 g białka jajka” (białko jako składnik) jest traktowane jak liczba odżywcza i ukrywane — wolimy za dużo niż za mało.
 */
object NumberGuard {
    const val MARKER = "(wartości odżywcze podaje szkic — liczy je aplikacja z bazy produktów)"

    private const val NUM = """\d+(?:[.,]\d+)?"""
    private const val NUTRIENT = """(?:kcal|kalori\w*|bialk\w*|tluszcz\w*|weglowodan\w*|blonnik\w*|sod|sodu|sodem|potas\w*|magnez\w*|cynk\w*|selen\w*|witamin\w*|omega\w*|makro\w*|wapn\w*|zelaz\w*|kj)"""
    private const val UNIT = """(?:kcal|kj|g|gr|mg|mcg|ug|iu|j\.m\.|%|proc\w*)"""

    // „420 kcal”, „1700 kJ”
    private val ENERGY = Regex("""\b$NUM\s*(?:kcal|kj|kalori\w*)(?![a-z])""")
    // „białko: 30 g”, „białka ok. 30 g”, „kalorie 420” — liczba tuż po słowie kluczowym
    private val KEYWORD_THEN_NUMBER = Regex("""\b$NUTRIENT\b[\s:=~-]{0,3}(?:[a-z]\d{0,2}\s+)?(?:okolo\s+|ok\.\s*|ca\s+|srednio\s+)?$NUM""")
    // „30 g białka”, „2 mg cynku”, „10 g z białka”
    private val NUMBER_THEN_KEYWORD = Regex("""\b$NUM\s*$UNIT\s+(?:z\s+|ma\s+)?$NUTRIENT\b""")
    // Granice części zdania: koniec zdania, średnik, przecinek ze spacją (przecinek dziesiętny „3,5” nie ma spacji), nowa linia.
    private val CLAUSE = Regex("""[\s\S]+?(?:[.!?;]+(?=\s|$)|,(?=\s)|\n|$)\s*""")

    fun mentionsNutrition(clause: String): Boolean {
        val f = PolishText.fold(clause)
        return ENERGY.containsMatchIn(f) || NUMBER_THEN_KEYWORD.containsMatchIn(f) || KEYWORD_THEN_NUMBER.containsMatchIn(f)
    }

    fun sanitize(text: String): GuardedText {
        var removed = 0
        val out = StringBuilder()
        for (m in CLAUSE.findAll(text)) {
            val seg = m.value
            val body = seg.trimEnd()
            val trailing = seg.substring(body.length)
            if (body.isNotBlank() && mentionsNutrition(body)) {
                removed++
                // zachowujemy końcową interpunkcję części zdania, żeby tekst nadal się czytał
                val punct = body.takeLastWhile { it in ".!?;," }
                out.append(MARKER).append(punct).append(trailing)
            } else out.append(seg)
        }
        return GuardedText(out.toString().trim(), removed)
    }
}
