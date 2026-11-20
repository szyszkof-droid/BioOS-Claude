package com.bioos.domain.ingredients

import com.bioos.domain.products.PolishText
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Polska fleksja składników: zamknięty leksykon forma → lemat (rzeczowniki, przymiotniki, imiesłowy) zbudowany OFFLINE z PoliMorf/Morfologik (BSD 2-clause, patrz LEXICON_NOTICE.txt)
 * dla słów z nazw produktów, słownika USDA i własnej listy kulinarnej (`tools/build_lexicon.py`). Obejmuje wszystkie przypadki obu liczb:
 * puder/pudru, masło/masła/maśle, mąka/mąki/mące, ogórek/ogórka, drożdże/drożdży, jajko/jajka/jajek, białko/białek.
 * Wyszukiwanie ignoruje ogonki i wielkość liter. Słowa spoza leksykonu: [lemmaKey] zwraca ich formę znormalizowaną (bez zgadywania rdzenia) — rozpoznanie poniżej progu pewności.
 */
class PolishMorphology(byForm: Map<String, List<String>>) {
    private val byFold: Map<String, List<String>> = byForm.mapKeys { PolishText.fold(it.key) }
    private val formsOf: Map<String, Set<String>> by lazy {
        val m = HashMap<String, MutableSet<String>>()
        for ((form, lemmas) in byForm) for (l in lemmas) m.getOrPut(PolishText.fold(l)) { HashSet() } += PolishText.fold(form)
        m
    }

    /** Wszystkie lematy formy (najlepszy pierwszy); pusta lista = słowa nie ma w leksykonie. */
    fun lemmas(word: String): List<String> = byFold[PolishText.fold(word.trim())].orEmpty()

    fun known(word: String): Boolean = lemmas(word).isNotEmpty()

    /** Lemat w postaci porównawczej (bez ogonków, małe litery): najlepszy lemat albo, gdy słowa nie ma w leksykonie, samo słowo. */
    fun lemmaKey(word: String): String = PolishText.fold(lemmas(word).firstOrNull() ?: word.trim())

    /** Wszystkie formy (znormalizowane) danego lematu — „generowanie form” dla leksykonu. */
    fun forms(lemma: String): Set<String> = formsOf[PolishText.fold(lemma)].orEmpty()

    companion object {
        /** Lematy tylko w liczbie mnogiej, które w kuchni znaczą jedną rzecz: „białka” (jaja) → „białko”. */
        private val REWRITE = mapOf("białka" to "białko", "białek" to "białko", "żółtek" to "żółtko", "żółtka" to "żółtko", "sol" to "sól", "sola" to "sól")

        fun fromLines(lines: Sequence<String>): PolishMorphology {
            val tmp = HashMap<String, LinkedHashSet<String>>()
            for (line in lines) {
                val t = line.indexOf('\t'); if (t <= 0) continue
                val form = line.substring(0, t); val lemma = REWRITE[line.substring(t + 1).trim()] ?: line.substring(t + 1).trim()
                tmp.getOrPut(form) { LinkedHashSet() } += lemma
            }
            // kolejność lematów: ten o największej liczbie form (pełna odmiana, nie „ogórki” jako osobne hasło), potem ten sam co forma, potem alfabetycznie — deterministycznie
            val count = HashMap<String, Int>()
            for (set in tmp.values) for (l in set) count.merge(l, 1, Int::plus)
            val ranked = tmp.mapValues { (form, set) -> set.sortedWith(compareByDescending<String> { count[it] ?: 0 }.thenByDescending { it == form }.thenBy { it }) }
            return PolishMorphology(ranked)
        }

        fun fromGzip(stream: InputStream): PolishMorphology = GZIPInputStream(stream).bufferedReader(Charsets.UTF_8).use { fromLines(it.lineSequence()) }
    }
}
