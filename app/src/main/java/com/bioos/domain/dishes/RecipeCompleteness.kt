package com.bioos.domain.dishes

/**
 * Kontrola kompletności odpowiedzi modelu względem TEKSTU: ile pozycji składników i kroków widać w źródle, a ile zwrócił model.
 * To heurystyka (zlicza linie z ilością i zdania kroków), więc służy do ostrzeżenia i ponowienia, nie do twardego odrzucenia.
 */
object RecipeCompleteness {
    /** Linia zaczyna się od ilości (cyfra, ułamek, „pół”, „szczypta”, „garść”…), jak pozycja listy składników. */
    private val START = Regex("""^[-•*–]?\s*(?:\d|½|¼|¾|pół\s|szczypt|garś|odrobin)""", RegexOption.IGNORE_CASE)
    private const val MAX_LINE = 130

    /** Linie wyglądające na pozycje składników: krótkie, z ilością rozpoznaną przez kod, bez kropki na końcu (zdanie kroku). */
    fun ingredientLines(text: String): List<String> = text.lines().map { it.trim() }.filter { l ->
        l.length in 5..MAX_LINE && !l.endsWith('.') && START.containsMatchIn(l) && QuantityParser.parse(l).hasAmount && l.any { it.isLetter() }
    }

    /** Zdania kroków: dłuższe linie po pierwszej pozycji składników, które nie są pozycjami składników. */
    fun stepLines(text: String): List<String> {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val ing = ingredientLines(text).toSet()
        val first = lines.indexOfFirst { it in ing }
        if (first < 0) return emptyList()
        return lines.drop(first).filter { it !in ing && it.length >= 30 && (it.endsWith('.') || it.endsWith(':') || it.contains(". ")) }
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
