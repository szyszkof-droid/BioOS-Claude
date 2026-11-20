package com.bioos.domain.ingredients

import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource

/**
 * Rozpoznawanie składnika z przepisu: fraza (bez ilości) → [Decision] z pewnością. ZASADA NADRZĘDNA: przy niepewności „do wyboru” albo „nieznany”, NIGDY po cichu produkt o niskiej pewności.
 *
 * Bez rozmytego i fonetycznego dopasowania (literówki zostają tylko w wyszukiwarce Produktów): słowa są równe, gdy mają ten sam lemat ([PolishMorphology]) albo tę samą formę angielską w liczbie pojedynczej.
 * Reguły:
 *  1. FRAZA MUSI BYĆ POKRYTA: każde istotne słowo frazy (po usunięciu słów funkcyjnych i przymiotników temperatury, rozmiaru, krojenia) występuje w nazwie kandydata. Inaczej kandydat odpada.
 *  2. RZECZOWNIK GŁÓWNY: pierwszy znany rzeczownik polski nazwy kandydata musi należeć do frazy („olej” nie trafia w „Szprot w oleju”: głową jest „szprot”).
 *  3. KARA ZA DODATKOWE SŁOWA: słowa nazwy kandydata nieobecne we frazie (poza ogólnymi: surowy, raw, typ…) — im więcej, tym mniejsza pewność.
 *  4. PEWNY (auto) tylko, gdy najlepszy kandydat ma najwyżej [MatchParams.maxExtrasSure] dodatkowych słów ORAZ żaden inny RODZAJ produktu nie jest od niego gorszy o więcej niż [MatchParams.ambiguityDelta] słów.
 *     W pozostałych przypadkach „do wyboru” (do [MatchParams.maxChoices] różnych rodzajów); bez kandydata — „nieznany”.
 */
data class MatchParams(
    val maxExtrasSure: Int = 0,
    val ambiguityDelta: Int = 0,
    val maxExtrasChoose: Int = 4,
    val maxChoices: Int = 3
)

sealed class Decision {
    data class Sure(val product: ProductData, val extras: Int) : Decision()
    data class Choose(val options: List<ProductData>) : Decision()
    object Unknown : Decision()
}

class IngredientRecognizer(private val morph: PolishMorphology, val params: MatchParams = MatchParams(), private val enNames: (ProductData) -> List<String> = { emptyList() }) {

    private val functionWords = setOf("z", "ze", "w", "we", "do", "na", "po", "bez", "i", "oraz", "a", "o", "od", "dla", "the", "of", "and", "or", "with", "for", "in", "to", "an", "as", "at", "your", "any", "np", "ok")
    /** Przymiotniki i przysłówki bez wpływu na wybór produktu (temperatura, rozmiar, krojenie, dojrzałość). Stany istotne dla produktu (surowy, ugotowany, mrożony, suszony, mielony…) ZOSTAJĄ. */
    private val descriptors = setOf(
        "cieply", "zimny", "goracy", "letni", "wrzacy", "maly", "duzy", "sredni", "wielki", "dojrzaly", "czerstwy", "swiezy", "drobno", "grubo", "cienko", "posiekany", "pokrojony", "starty", "zblendowac",
        "roztopiony", "miekki", "twardy", "ostudzony", "zaparzony", "pokojowy", "wysoki", "niski", "zwykly", "dobry", "jakosc", "prawdziwy", "cala", "caly", "niecaly", "ulubiony", "taki", "kilka",
        "large", "small", "medium", "fresh", "chopped", "minced", "diced", "sliced", "grated", "shredded", "melted", "softened", "room", "temperature", "cold", "warm", "hot", "finely", "roughly", "thinly",
        "optional", "plus", "more", "needed", "drained", "rinsed", "packed", "heaping", "level", "big"
    )
    private val synonymsToDrop = setOf("krysztal", "granulated")                       // „cukier kryształ”, „granulated sugar” = zwykły cukier
    /** Dodatkowe słowa nazwy kandydata, które nie obniżają pewności (opis, nie rodzaj produktu). */
    private val allowedExtras = setOf("surowy", "raw", "typ", "kg", "sr", "mature", "seed", "all", "purpose", "type", "style", "uht")
    /** Stan przetworzenia w nazwie kandydata (ugotowany, smażony…) liczy się za dwa dodatkowe słowa: fraza bez stanu oznacza produkt surowy/zwykły, nie ugotowany. */
    private val stateWords = setOf("ugotowany", "gotowany", "smazony", "pieczony", "cooked", "boiled", "fried", "baked", "scrambled", "roasted", "grilled", "canned", "dried", "suszony", "mrozony", "frozen", "konserwowy")

    /** Samo słowo wieloznaczne (np. „białko”: jajko albo białko jako składnik odżywczy) nigdy nie jest pewne — wymaga dopowiedzenia albo wyboru. */
    private val homonyms = setOf("bialko")

    private fun enSingular(w: String): String = when {
        w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
        w.length > 4 && (w.endsWith("ches") || w.endsWith("shes") || w.endsWith("oes") || w.endsWith("sses")) -> w.dropLast(2)
        w.length > 3 && w.endsWith("ves") -> w.dropLast(3) + "f"
        w.length > 3 && w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") -> w.dropLast(1)
        else -> w
    }

    private fun canon(w: String): String {
        val f = PolishText.fold(w)
        if (f.any { it.isDigit() }) return f
        morph.lemmas(w).firstOrNull()?.let { return PolishText.fold(it) }
        return enSingular(f)
    }

    private val WORD = Regex("""\d+(?:[.,]\d+)?\s*%|\p{L}+(?:['’]\p{L}+)?|\d+""")

    /** Normalizacja nazwy/frazy: małe litery, bez ogonków i nawiasów, lematy; dla FRAZY także bez przymiotników opisowych („czosnek, posiekany”). */
    fun normalize(text: String, query: Boolean): List<String> {
        val noParens = text.replace(Regex("""\([^)]*\)"""), " ")
        val segment = noParens                                                            // człony po przecinku ZOSTAJĄ: niosą stan („…, pieczony”), opisowe odpadają jako przymiotniki
        val toks = ArrayList<String>()
        for (m in WORD.findAll(segment.lowercase())) {                                    // oryginalne ogonki do lematyzacji; porównania na formach złożonych
            val w = m.value.replace(Regex("\\s+"), "").replace(',', '.')
            val fw = PolishText.fold(w)
            if (fw in functionWords) continue
            val c = canon(w)
            if (query && (c in descriptors || fw in descriptors || c in synonymsToDrop)) continue
            toks += c
        }
        return toks
    }

    /** Postać frazy do porównań „ten sam rodzaj produktu” (nazwa produktu zredukowana jak fraza). */
    fun typeKey(name: String): String = normalize(name, query = true).filter { it !in allowedExtras }.sorted().joinToString(" ")

    /** [heads] równoległa do [norms]: dla opisów USDA (odwrócona konwencja „Beans, black, mature seeds, raw”) zbiór słów dwóch pierwszych członów; null = brak reguły. */
    private class Entry(val product: ProductData, val norms: List<List<String>>, val heads: List<Set<String>?>)
    private class Cand(val product: ProductData, val extras: Int, val type: String)

    /** Indeks produktów: nazwy znormalizowane raz, wyszukiwanie kandydatów po tokenie. */
    inner class Index(products: List<ProductData>) {
        private val entries = products.map { p ->
            val texts = (listOf(p.name) + p.aliases + enNames(p)).filter { normalize(it, query = false).isNotEmpty() }
            Entry(p, texts.map { normalize(it, query = false) }, texts.map { headOf(p, it) })
        }
        private val byToken = HashMap<String, MutableList<Int>>()
        init { entries.forEachIndexed { i, e -> e.norms.flatten().toSet().forEach { byToken.getOrPut(it) { ArrayList() } += i } } }

        fun decide(phrase: String): Decision {
            val q = normalize(phrase, query = true)
            if (q.isEmpty()) return Decision.Unknown
            val rarest = q.minByOrNull { byToken[it]?.size ?: 0 } ?: return Decision.Unknown
            val pool = byToken[rarest] ?: return Decision.Unknown
            val scored = pool.mapNotNull { score(q, entries[it]) }.filter { it.extras <= params.maxExtrasChoose }
            if (scored.isEmpty()) return Decision.Unknown
            val sorted = scored.sortedWith(compareBy<Cand> { it.extras }.thenBy { sourceRank(it.product) }.thenBy { it.product.name.length })
            val best = sorted.first()
            if (q.size == 1 && q[0] in homonyms) return Decision.Choose(sorted.distinctBy { it.type }.take(params.maxChoices).map { it.product })
            val ambiguous = sorted.any { it.type != best.type && it.extras <= best.extras + params.ambiguityDelta }
            if (best.extras <= params.maxExtrasSure && !ambiguous) return Decision.Sure(best.product, best.extras)
            return Decision.Choose(sorted.distinctBy { it.type }.take(params.maxChoices).map { it.product })
        }
    }

    /** Rzeczownik główny opisu USDA stoi na początku (pierwszy człon przed przecinkiem), modyfikatory po przecinkach; fraza „black beans” ma głowę „beans” (ostatnie słowo). */
    private fun headOf(p: ProductData, text: String): Set<String>? {
        if (p.source != ProductSource.USDA || ',' !in text) return null
        val segs = text.split(',').take(2).joinToString(" ")
        return normalize(segs, query = false).toSet()
    }

    fun index(products: List<ProductData>) = Index(products)

    /** Wygodny wariant bez indeksu (małe listy). */
    fun decide(phrase: String, candidates: List<ProductData>): Decision = Index(candidates).decide(phrase)

    private fun score(q: List<String>, e: Entry): Cand? {
        var best: Cand? = null
        for ((ni, n) in e.norms.withIndex()) {
            val have = n.toHashSet()
            val headSet = e.heads[ni]
            if (headSet != null && q.last() !in headSet) continue                          // głowa frazy (ostatnie słowo) musi stać w pierwszych dwóch członach opisu USDA
            if (!q.all { it in have }) continue                                           // 1. pełne pokrycie frazy
            val head = n.firstOrNull { morph.isNoun(it) == true }                           // 2. rzeczownik główny nazwy kandydata musi być we frazie
            if (head != null && head !in q) continue
            val extra = n.filter { it !in q && it !in allowedExtras }.distinct()
            val c = Cand(e.product, extra.size + extra.count { it in stateWords }, (q + extra).sorted().joinToString(" "))
            if (best == null || c.extras < best.extras) best = c
        }
        return best
    }

    private fun sourceRank(p: ProductData): Int = when {
        p.confirmed && p.source == "OWN" -> 0
        p.source == "USDA" || p.source == "LABEL" -> 1
        p.source == "OFF" && p.confirmed -> 2
        p.source == "OFF" -> 3
        else -> 4
    }
}
