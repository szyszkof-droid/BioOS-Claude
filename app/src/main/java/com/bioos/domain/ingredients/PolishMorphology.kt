package com.bioos.domain.ingredients

import com.bioos.domain.products.PolishText
import java.io.InputStream

/**
 * Polska fleksja składników: zamknięty leksykon forma → lemat (rzeczowniki, przymiotniki, imiesłowy) zbudowany OFFLINE z PoliMorf/Morfologik (BSD 2-clause, patrz LEXICON_NOTICE.txt)
 * dla słów z nazw produktów, słownika USDA i własnej listy kulinarnej (`tools/build_lexicon.py`). Obejmuje wszystkie przypadki obu liczb:
 * puder/pudru, masło/masła/maśle, mąka/mąki/mące, ogórek/ogórka, drożdże/drożdży, jajko/jajka/jajek, białko/białek.
 * Wyszukiwanie ignoruje ogonki i wielkość liter. Słowa spoza leksykonu: [lemmaKey] zwraca ich formę znormalizowaną (bez zgadywania rdzenia) — rozpoznanie poniżej progu pewności.
 */
class PolishMorphology(private val byForm: Map<String, List<String>>, knownWords: Collection<String> = emptyList(), nounLemmas: Collection<String> = emptyList()) {
    private val byFold: Map<String, List<String>> = byForm.mapKeys { PolishText.fold(it.key) }
    private val formsOf: Map<String, Set<String>> by lazy {
        val m = HashMap<String, MutableSet<String>>()
        for ((form, lemmas) in byForm) for (l in lemmas) m.getOrPut(PolishText.fold(l)) { HashSet() } += PolishText.fold(form)
        m
    }

    /** Znane słowa (znormalizowane): formy i lematy leksykonu + słowa z nazw produktów baz i list kulinarnych. Kandydat na lemat musi należeć do tego zbioru. */
    private val known: Set<String> by lazy { HashSet<String>(knownWords.size + byFold.size * 2).also { s -> knownWords.forEach { s += PolishText.fold(it) }; s += byFold.keys; byFold.values.forEach { l -> l.forEach { s += PolishText.fold(it) } } } }
    private val lemmaSet: Set<String> by lazy { HashSet<String>().also { s -> byFold.values.forEach { l -> l.forEach { s += PolishText.fold(it) } } } }

    /** Lematy rzeczownikowe (znormalizowane): do wskazania rzeczownika głównego frazy składnika. */
    private val nouns: Set<String> = nounLemmas.mapTo(HashSet()) { PolishText.fold(it) }

    /** Słownictwo kulinarne (znormalizowane): przy wielu lematach tej samej klasy wygrywa lemat z tej listy („puszki” = puszka, nie puszek; „ryż” = ryż, nie ryża). */
    private val culinary: Set<String> = knownWords.mapTo(HashSet()) { PolishText.fold(it) }

    /** Czy lemat (znormalizowany) jest rzeczownikiem w leksykonie; null = nieznane. */
    fun isNoun(lemmaKey: String): Boolean? = when { lemmaKey in nouns -> true; lemmaKey in lemmaSet -> false; else -> null }

    /** Wszystkie lematy formy (najlepszy pierwszy); pusta lista = słowa nie ma w leksykonie. */
    /** Forma dosłownie obecna w leksykonie ma pierwszeństwo przed złożoną: „mąki” = mąka (nie mak), a „mak” = mak (nie „mąk”, dopełniacz l.mn. od mąka). Wpis bez ogonków, którego nie ma dosłownie — po formie złożonej. */
    fun lemmas(word: String): List<String> {
        val w = word.trim().lowercase()
        byForm[w]?.let { l -> return if (l.size > 1) l.sortedWith(compareByDescending<String> { PolishText.fold(it) in nouns }.thenByDescending { PolishText.fold(it) in culinary }) else l }       // rzeczownik przed czasownikiem („mąki”: mąka, nie mącić)
        return byFold[PolishText.fold(w)].orEmpty()
    }

    /**
     * Kolizja po zdjęciu polskich znaków: słowo BEZ ogonków, które jest dosłowną formą jednego lematu, a po złożeniu ogonków mogłoby też być formą INNEGO lematu
     * („maki” = liczba mnoga od mak, ale też „mąki”; „mak” = mak, ale też „mąk”). Takie słowo nie może dać automatycznego wyboru produktu.
     */
    fun foldCollision(word: String): Boolean {
        val w = word.trim().lowercase()
        if (w.isEmpty() || w != PolishText.fold(w)) return false
        val exact = byForm[w].orEmpty().toSet(); val folded = byFold[w].orEmpty().toSet()
        return (exact + folded).size >= 2 && folded.any { it !in exact }
    }

    fun known(word: String): Boolean = lemmas(word).isNotEmpty()

    /** Lemat w postaci porównawczej (bez ogonków, małe litery): najlepszy lemat albo, gdy słowa nie ma w leksykonie, samo słowo. */
    fun lemmaKey(word: String): String {
        val w = PolishText.fold(word.trim())
        lemmas(word).firstOrNull()?.let { return PolishText.fold(it) }                    // oryginalna pisownia (ogonki rozstrzygają: mąki ≠ maki)
        return guess(w) ?: w
    }

    /**
     * Słowo spoza leksykonu: kandydaci na formę podstawową przez odwrócone końcówki polskie (-ów, -ami, -ach, -om, -ie, -u, -ę, -ą, -y, -i, -ych, -ymi, -ej, -ego…) z typowymi przemianami
     * (ruchome e: ogórk→ogórek, c/k: mące→mąka, ść/st: kapuście→kapusta; ó/o, ł/l, ń/n, ą/a, ę/e znikają przy normalizacji). Akceptowany jest WYŁĄCZNIE kandydat będący znanym słowem
     * (preferowany: znany lemat); gdy żaden nie istnieje — null (słowo zostaje jak jest, bez zgadywania rdzenia).
     */
    fun guess(wordFolded: String): String? {
        val w = PolishText.fold(wordFolded)
        if (w.length < 4) return null
        val cands = ArrayList<String>()
        for ((e, bases) in ENDINGS) {
            if (!w.endsWith(e) || w.length - e.length < 3) continue     // rdzeń min. 3 znaki: krótkie rdzenie dają fałszywe trafienia (alej→alka)
            val stem = w.dropLast(e.length)
            for (st in stemVariants(stem)) for (b in bases) { val c = st + b; if (c != w && c.length >= 3) cands += c }
        }
        return cands.firstOrNull { it in lemmaSet } ?: cands.firstOrNull { it in known }
    }

    private fun stemVariants(stem: String): List<String> {
        val out = ArrayList<String>(); out += stem
        // ruchome e: „ogork” → „ogorek”, „zoltk” → „zoltek”
        if (stem.length >= 3 && stem.last() !in VOWELS && stem[stem.length - 2] !in VOWELS) out += stem.dropLast(1) + "e" + stem.last()
        for ((from, to) in ALTERNATIONS) if (stem.endsWith(from)) out += stem.dropLast(from.length) + to
        return out
    }

    /** Wszystkie formy (znormalizowane) danego lematu — „generowanie form” dla leksykonu. */
    fun forms(lemma: String): Set<String> = formsOf[PolishText.fold(lemma)].orEmpty()

    companion object {
        private const val VOWELS = "aeiouy"
        private val ADJ = listOf("y", "i")
        private val NOUN = listOf("a", "o", "", "ek", "ka", "ko", "e", "y", "i", "ec", "ak", "ik", "yk", "ia", "ie")
        /** Końcówki (od najdłuższych) z kolejnością podstaw: przymiotnikowe → -y/-i, rzeczownikowe → -a/-o/spółgłoska… */
        private val ENDINGS = listOf(
            "ymi" to ADJ, "imi" to ADJ, "ych" to ADJ, "ich" to ADJ, "ego" to ADJ, "emu" to ADJ, "ami" to NOUN, "ach" to NOUN, "owi" to listOf("", "ek", "a", "o"), "ow" to listOf("", "ek", "a", "o"),
            "om" to NOUN, "ie" to NOUN, "ej" to listOf("y", "a", "i"), "ym" to ADJ, "im" to ADJ, "em" to listOf("", "o", "ek", "a", "e"), "iu" to listOf("", "a", "o"),
            "u" to listOf("", "o", "ek", "a", "e"), "y" to NOUN, "i" to NOUN, "a" to listOf("", "ek", "ec", "o", "e"), "e" to NOUN, "o" to NOUN
        )
        private val ALTERNATIONS = listOf("c" to "k", "dz" to "d", "dz" to "g", "z" to "g", "z" to "r", "sc" to "st", "ci" to "t", "dzi" to "d", "si" to "s", "zi" to "z", "ni" to "n", "ce" to "k", "sz" to "ch", "rz" to "r")

        /** Lematy tylko w liczbie mnogiej, które w kuchni znaczą jedną rzecz: „białka” (jaja) → „białko”. */
        private val REWRITE = mapOf("białka" to "białko", "białek" to "białko", "żółtek" to "żółtko", "żółtka" to "żółtko", "sol" to "sól", "sola" to "sól")

        fun fromLines(lines: Sequence<String>, knownWords: Collection<String> = emptyList()): PolishMorphology {
            val tmp = HashMap<String, LinkedHashSet<String>>()
            val nounSet = HashSet<String>()
            for (line in lines) {
                val t = line.indexOf('\t'); if (t <= 0) continue
                val cols = line.substring(t + 1).split('\t')
                val form = line.substring(0, t); val lemma = REWRITE[cols[0].trim()] ?: cols[0].trim()
                tmp.getOrPut(form) { LinkedHashSet() } += lemma
                if (cols.getOrNull(1)?.trim() == "s") nounSet += lemma
            }
            // kolejność lematów: ten o największej liczbie form (pełna odmiana, nie „ogórki” jako osobne hasło), potem ten sam co forma, potem alfabetycznie — deterministycznie
            val count = HashMap<String, Int>()
            for (set in tmp.values) for (l in set) count.merge(l, 1, Int::plus)
            val ranked = tmp.mapValues { (form, set) -> set.sortedWith(compareByDescending<String> { count[it] ?: 0 }.thenByDescending { it == form }.thenBy { it }) }
            return PolishMorphology(ranked, knownWords, nounSet)
        }

        /** Leksykon jako zwykły tekst (forma<TAB>lemat) i opcjonalnie lista znanych słów (po jednym w linii). */
        fun fromStreams(stream: InputStream, words: InputStream? = null): PolishMorphology {
            val known = words?.let { it.bufferedReader(Charsets.UTF_8).use { r -> r.readLines() } }.orEmpty()
            return stream.bufferedReader(Charsets.UTF_8).use { fromLines(it.lineSequence(), known) }
        }
    }
}
