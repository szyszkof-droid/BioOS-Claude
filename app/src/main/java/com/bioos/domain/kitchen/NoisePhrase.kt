package com.bioos.domain.kitchen

import com.bioos.domain.products.PolishText

/**
 * Odporność na zakłócenia w nazwie składnika („Coca-cola test jajka być może tak być może nie”): przerywniki, słowa testowe i powtórzenia są SZUMEM, a w frazie może być kilka składników.
 * Moduł tylko dzieli frazę na kandydatów do rozstrzygnięcia (pojedyncze słowa i pary sąsiednich słów bez szumu); rozstrzyga je ten sam rozstrzygacz co zawsze.
 * Wynik takiego ratunku to ZAWSZE „do wyboru” (nigdy „pewne”) z pytaniem o ilość; „nieznane” zostaje tylko wtedy, gdy żaden kandydat nie pasuje.
 */
object NoisePhrase {
    private val NOISE = setOf(
        // PL
        "no", "noo", "yyy", "yy", "eee", "ee", "hmm", "hm", "chyba", "moze", "byc", "tak", "nie", "test", "testowy", "ten", "ta", "to", "te", "i", "oraz", "albo", "lub", "jeszcze", "dodaj", "dodac",
        "prosze", "sprawdz", "znaczy", "wiec", "jakby", "wlasnie", "taki", "taka", "takie", "tam", "tutaj", "tu", "no", "juz", "wiesz", "sluchaj", "ok", "okej",
        // EN
        "um", "uh", "er", "maybe", "perhaps", "yes", "yeah", "please", "add", "and", "or", "the", "a", "an", "some", "also", "well", "like", "so", "then", "just", "okay"
    )

    /** Słowa frazy po wycięciu szumu i powtórzeń (kolejność z wypowiedzi), z rozdzieleniem „Coca-cola” → coca, cola. */
    fun words(phrase: String): List<String> {
        val seen = HashSet<String>(); val out = ArrayList<String>()
        for (raw in phrase.split(Regex("""[\s,;:!?.()\-–—/]+"""))) {
            val w = raw.trim(); if (w.length < 3) continue
            val f = PolishText.fold(w)
            if (f in NOISE || f.all { it.isDigit() }) continue
            if (seen.add(f)) out += w
        }
        return out
    }

    /** Kandydaci do rozstrzygnięcia: pary sąsiednich słów (dłuższe nazwy: „masło orzechowe”), potem pojedyncze słowa; kolejność z wypowiedzi, bez powtórzeń, maks. 8. */
    fun candidates(phrase: String): List<String> {
        val w = words(phrase); if (w.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        for (i in 0 until w.size - 1) out += "${w[i]} ${w[i + 1]}"
        out += w
        return out.take(8)
    }

    /** Fraza ma wyraźny szum (przerywniki, słowa testowe, powtórzenia) albo ≥ 3 słowa treści: ratunek przed drabiną (internet, szacunek AI), żeby nie szukać/szacować śmieci. */
    fun hasNoise(phrase: String): Boolean {
        val raw = phrase.split(Regex("""[\s,;:!?.()\-–—/]+""")).filter { it.length >= 3 }
        return words(phrase).size < raw.size || words(phrase).size >= 3
    }

    /** Czy fraza w ogóle zawiera szum albo kilka słów (tylko wtedy ratunek ma sens): sama jedna nieznana nazwa zostaje „nieznana”. */
    fun worthRescuing(phrase: String): Boolean = phrase.trim().split(Regex("""\s+""")).size >= 2
}
