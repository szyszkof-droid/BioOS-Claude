package com.bioos.domain.dishes

/**
 * Kontrola kompletności odpowiedzi modelu względem TEKSTU: ile pozycji składników i kroków widać w źródle, a ile zwrócił model.
 * To heurystyka (zlicza linie z ilością i zdania kroków), więc służy do ostrzeżenia i ponowienia, nie do twardego odrzucenia.
 */
object RecipeCompleteness {
    /** Linia zaczyna się od ilości (cyfra, ułamek, „pół”, „szczypta”, „garść”…), jak pozycja listy składników. */
    private val START = Regex("""^[-•*–]?\s*(?:\d|½|¼|¾|pół\s|szczypt|garś|odrobin)""", RegexOption.IGNORE_CASE)
    private const val MAX_LINE = 130

    /** Jednostki i miary (pełne i skrócone) używane po ilości. */
    private const val UNIT = """(?:g|gr|kg|dag|dkg|ml|l|szt|sztuk\p{L}*|łyż\p{L}*|lyz\p{L}*|szklan\p{L}*|szkl|ząb\p{L}*|zab\p{L}*|opak\p{L}*|op|puszk\p{L}*|puszek|plastr\p{L}*|plaster\p{L}*|garś\p{L}*|garsc\p{L}*|szczypt\p{L}*|pęcz\p{L}*|pecz\p{L}*|kostk\p{L}*|tbsp|tsp|cups?|oz|lbs?)"""
    private const val QTY = """(?:\d+(?:[.,]\d+)?|\d+/\d+|½|¼|¾)(?:\s*[-–]\s*\d+(?:[.,]\d+)?)?"""

    /**
     * „Nazwa przed ilością”: „Jajka 2 szt.”, „Czosnek 2 ząbki”, „Oliwa 1 łyż.”, „Mąka pszenna 200 g”, „Mleko 3,2% 500 ml” — nazwa (od litery), potem ilość
     * i jednostka na końcu linii, ewentualnie z kropką skrótu. Granica słowa przed kropką jako `(?!\p{L})` (nie `\b`): po „ż” w „łyż.” `\b` na JVM nie działa (ASCII).
     */
    private val NAME_FIRST_QTY = Regex("""^[-•*–]?\s*\p{L}[\p{L}\d\s,%-]{0,40}?\s$QTY\s*$UNIT(?!\p{L})\.?\s*$""", RegexOption.IGNORE_CASE)
    /** Linia kończy się skrótem jednostki z kropką („2 jajka – 2 szt.”, „1 cebula, 1 szt.”, „Oliwa 1 łyż.”) — kropka to skrót, a nie koniec zdania kroku. */
    private val ABBR_END = Regex("""\s(?:$QTY)?\s*(?:szt|łyżecz|lyzecz|łyż|lyz|szkl|opak|op|gr)(?!\p{L})\.\s*$""", RegexOption.IGNORE_CASE)
    /** Linie nazwa-przed-ilością są krótkie (dłuższe to zdania kroków z liczbą na końcu). */
    private const val MAX_NAME_FIRST_LINE = 60

    /** Linie wyglądające na pozycje składników: krótkie, z ilością rozpoznaną przez kod, bez kropki na końcu (zdanie kroku) — albo w zapisie „nazwa przed ilością”. */
    fun ingredientLines(text: String): List<String> = text.lines().map { it.trim() }.filter { l ->
        if (l.length !in 5..MAX_LINE || l.none { it.isLetter() }) return@filter false
        val sentenceEnd = l.endsWith('.') && !ABBR_END.containsMatchIn(l)
        val quantityFirst = !sentenceEnd && START.containsMatchIn(l) && QuantityParser.parse(l).hasAmount
        val nameFirst = l.length <= MAX_NAME_FIRST_LINE && NAME_FIRST_QTY.matches(l)
        quantityFirst || nameFirst
    }

    /** Końcowe sekcje strony po krokach (wskazówki, porady, uwagi, wartości odżywcze, kalorie, makro) — od nich nie ma już kroków przygotowania. */
    private val STOP_SECTION = Regex(
        """^(?:wskaz[oó]wk\p{L}*|porad\p{L}*|uwagi|wartości odżywcze|wartosci odzywcze|warto[śs][ćc] od[żz]ywcz\p{L}*|kalori\p{L}*|kaloryczno[śs][ćc]\p{L}*|makrosk[łl]adnik\p{L}*|notes?|tips?|nutrition(?:\s+(?:facts|info\p{L}*))?)(?:\s*\([^)]{0,60}\))?\s*(?::.*)?$""",
        RegexOption.IGNORE_CASE
    )

    /** Zdania kroków: dłuższe linie po pierwszej pozycji składników, które nie są pozycjami składników — do pierwszej końcowej sekcji ([STOP_SECTION]). */
    fun stepLines(text: String): List<String> {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val ing = ingredientLines(text).toSet()
        val first = lines.indexOfFirst { it in ing }
        if (first < 0) return emptyList()
        val tail = lines.drop(first)
        val stop = tail.indexOfFirst { STOP_SECTION.matches(it) }.takeIf { it >= 0 } ?: tail.size
        return tail.take(stop).filter { it !in ing && it.length >= 30 && (it.endsWith('.') || it.endsWith(':') || it.contains(". ")) }
    }

    data class Report(val ingredientsExpected: Int, val ingredientsGot: Int, val stepsExpected: Int, val stepsGot: Int) {
        /** Składniki: zwrócono wyraźnie mniej niż widać w tekście (od 3 pozycji wzwyż, próg 70%). */
        val ingredientsIncomplete: Boolean get() = ingredientsExpected >= 3 && ingredientsGot < ingredientsExpected * 0.7
        /** Kroki: mniej niż połowa zdań kroków z tekstu (od 4 wzwyż) — kroki bywają łączone, stąd luźniejszy próg. */
        val stepsIncomplete: Boolean get() = stepsExpected >= 4 && stepsGot < stepsExpected * 0.5
        val incomplete: Boolean get() = ingredientsIncomplete || stepsIncomplete
        fun warnings(): List<String> = buildList {
            if (ingredientsIncomplete) add("odpowiedź niepełna: $ingredientsGot z $ingredientsExpected pozycji składników — ponów import (albo wybierz inny „Model do przepisów”)")
            if (stepsIncomplete) add("kroki: $stepsGot z ok. $stepsExpected zdań w tekście — sprawdź, czy niczego nie brakuje, albo ponów import")
        }
    }

    /** [ingredients] = liczba głównych pozycji (bez dodatkowych „do podsypania”, które są rozbiciem jednej linii). */
    fun check(sourceText: String, ingredients: Int, steps: Int): Report = Report(ingredientLines(sourceText).size, ingredients, stepLines(sourceText).size, steps)
}
