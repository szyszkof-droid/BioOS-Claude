package com.bioos.domain.voice

import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductSearch

/**
 * Słowa użytkownika i bazy używane do rozpoznawania mowy: [myWords] („moje słowa” z Ustawień: marki, dania), [brands] i [names] (własne produkty, polska baza).
 * Służą (a) jako podpowiedź słownikowa dla rozpoznawania i (b) jako cele dopasowania fonetycznego po rozpoznaniu.
 */
data class VoiceTerms(val myWords: List<String> = emptyList(), val brands: List<String> = emptyList(), val names: List<String> = emptyList()) {
    /** Podpowiedź dla rozpoznawania mowy: najpierw „moje słowa”, potem marki, na końcu nazwy (limity w [SttVocabulary]). */
    fun sttHints(): List<String> = SttVocabulary.build(myWords + brands + names)

    /** Cele dopasowania fonetycznego: marki i nazwy bez duplikatów, „moje słowa” pierwsze (wygrywają remisy). */
    fun phoneticTargets(): List<String> = (myWords + brands + names).map { it.trim() }.filter { it.length >= Phonetic.MIN_LENGTH }.distinctBy { PolishText.fold(it) }

    /** Wszystkie słowa (zwinięte do małych liter bez ogonków), które uznajemy za znane. */
    fun knownTokens(): Set<String> = (myWords + brands + names).flatMap { PolishText.tokens(it) }.toSet()
}

/** Słowo transkryptu: [text], czy jest niepewne (nie pasuje do żadnego znanego słowa) i ewentualna podpowiedź fonetyczna. */
data class ReviewToken(val text: String, val uncertain: Boolean, val suggestion: PhoneticSuggestion? = null)

/** Transkrypt do sprawdzenia przed dalszą obróbką: słowa z oznaczeniem niepewnych i lista podpowiedzi „Czy chodziło o: …?”. */
data class TranscriptReview(val original: String, val tokens: List<ReviewToken>) {
    val uncertainWords: List<String> get() = tokens.filter { it.uncertain }.map { it.text }
    val suggestions: List<PhoneticSuggestion> get() = tokens.mapNotNull { it.suggestion }.distinctBy { it.start to it.endExclusive }
    /** Czy trzeba pokazać transkrypt do sprawdzenia: są niepewne słowa. */
    val needsReview: Boolean get() = tokens.any { it.uncertain }
}

object TranscriptChecker {
    /** Słowa pomocnicze, które nie są markami ani produktami (polecenia, jednostki, spójniki, liczebniki) — nie bywają „niepewne”. */
    private val STOP = setOf(
        "dodaj", "dodac", "dorzuc", "wrzuc", "usun", "zmien", "zamien", "podmien", "zapisz", "pokaz", "daj", "ustaw", "jeszcze", "oraz", "albo", "razem", "kolejne", "nastepne", "potem", "teraz",
        "gram", "gramow", "gramy", "grama", "kilogram", "kilogramow", "dekagram", "dekagramow", "mililitrow", "mililitry", "litr", "litra", "litrow", "sztuk", "sztuki", "sztuka", "lyzka", "lyzki", "lyzek", "lyzeczka", "lyzeczki", "szklanka", "szklanki", "szklanek", "porcja", "porcje", "porcji",
        "jeden", "jedna", "jedno", "dwa", "dwie", "trzy", "cztery", "piec", "szesc", "siedem", "osiem", "dziewiec", "dziesiec", "dwadziescia", "trzydziesci", "czterdziesci", "piecdziesiat", "sto", "dwiescie", "trzysta", "czterysta", "piecset", "pol", "polowa",
        "tego", "tych", "taki", "takie", "oraz", "ktory", "ktora", "ktore", "ktorego", "dziennika", "dzienniku", "posilek", "sniadanie", "obiad", "kolacja", "przekaska", "danie", "dania", "szkic", "szkicu", "szkica"
    )

    /**
     * Analiza transkryptu: słowo jest NIEPEWNE, gdy ma ≥ [Phonetic.MIN_LENGTH] liter, nie jest liczbą, słowem pomocniczym ani nie pasuje (z tolerancją odmian i literówek) do żadnego znanego słowa.
     * Dla niepewnych liczymy podpowiedź fonetyczną (pojedyncze słowo albo dwa sklejone, np. „deko moreno”). Nic nie jest zmieniane — wynik służy do pytania użytkownika.
     */
    fun analyze(text: String, terms: VoiceTerms): TranscriptReview {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val known = terms.knownTokens()
        val targets = terms.phoneticTargets()
        val clean = words.map { it.trim(',', '.', '!', '?', ';', ':', '"', '„', '”') }
        fun isKnown(w: String): Boolean {
            val f = PolishText.fold(w)
            return f in STOP || known.any { k -> k == f || ProductSearch.tokenScore(f, k) >= 0.8 }
        }
        val uncertain = BooleanArray(clean.size) { i ->
            val w = clean[i]
            w.length >= Phonetic.MIN_LENGTH && w.any { it.isLetter() } && !w.any { it.isDigit() } && !isKnown(w)
        }
        val suggestions = arrayOfNulls<PhoneticSuggestion>(clean.size)
        var i = 0
        while (i < clean.size) {
            if (!uncertain[i]) { i++; continue }
            // para sąsiednich słów (oba niepewne albo drugie krótkie) ma pierwszeństwo, jeśli pasuje lepiej niż pojedyncze słowo
            val single = Phonetic.suggest(clean, i, i + 1, targets)
            val pair = if (i + 1 < clean.size && !isKnown(clean[i + 1])) Phonetic.suggest(clean, i, i + 2, targets) else null
            // para z poprzednim, krótkim nieznanym słowem („deko” + „moreno”): zaczyna się od niego
            val prevOk = i > 0 && suggestions[i - 1] == null && !isKnown(clean[i - 1]) && clean[i - 1].none { it.isDigit() } && clean[i - 1].any { it.isLetter() }
            val back = if (prevOk) Phonetic.suggest(clean, i - 1, i + 1, targets) else null
            val pick = listOfNotNull(single, pair, back).maxByOrNull { it.similarity }
            if (pick != null) {
                for (k in pick.start until pick.endExclusive) { suggestions[k] = pick; uncertain[k] = true }
                i = pick.endExclusive
            } else i++
        }
        return TranscriptReview(text, words.indices.map { ReviewToken(words[it], uncertain[it], suggestions[it]?.takeIf { s -> s.start == it }) })
    }

    /** Zastosowanie podpowiedzi przez UŻYTKOWNIKA (jedno stuknięcie): słowa od [PhoneticSuggestion.start] do końca zamienione na [PhoneticSuggestion.to]; reszta tekstu bez zmian. */
    fun apply(text: String, s: PhoneticSuggestion): String {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
        if (s.start !in words.indices || s.endExclusive > words.size) return text
        val tail = words[s.endExclusive - 1].takeLastWhile { !it.isLetterOrDigit() }   // znak interpunkcyjny po ostatnim słowie zostaje
        val head = words[s.start].takeWhile { !it.isLetterOrDigit() }
        for (k in s.endExclusive - 1 downTo s.start + 1) words.removeAt(k)
        words[s.start] = head + s.to + tail
        return words.joinToString(" ")
    }
}
