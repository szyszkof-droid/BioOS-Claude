package com.bioos.domain.ingredients

import com.bioos.domain.products.DataQuality
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductCategories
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
    /** [isDefault] = jawny wpis domyślny słownika (tylko przyprawy/zioła): UI oznacza „!”. */
    data class Sure(val product: ProductData, val extras: Int, val isDefault: Boolean = false) : Decision()
    /** [note] = wyjaśnienie dla użytkownika (np. „brak danych” dla kategorii bez rekordu typowego); null = brak. */
    data class Choose(val options: List<ProductData>, val note: String? = null) : Decision()
    object Unknown : Decision()
}

class IngredientRecognizer(private val morph: PolishMorphology, val params: MatchParams = MatchParams(), private val enNames: (ProductData) -> List<String> = { emptyList() }) {

    companion object {
        /** Zmieniać przy KAŻDEJ zmianie logiki normalizacji/lematyzacji nazw — unieważnia cache indeksu na dysku. */
        const val ALGORITHM_VERSION = 9
    }

    private val functionWords = setOf("z", "ze", "w", "we", "do", "na", "po", "bez", "i", "oraz", "a", "o", "od", "dla", "the", "of", "and", "or", "with", "for", "in", "to", "an", "as", "at", "your", "any", "np", "ok")
    /**
     * KLASY przymiotników i przysłówków bez wpływu na wybór produktu (reguła ogólna, nie pod konkretne frazy): rozmiar, jakość/dojrzałość, temperatura, krojenie/przygotowanie, dopowiedzenia.
     * Stany istotne dla produktu (surowy, ugotowany, mrożony, suszony, mielony, kiszony, wędzony, zielony, czarny…) NIE należą do żadnej klasy i ZOSTAJĄ. Lematy w postaci złożonej (bez ogonków).
     */
    object Adjectives {
        val SIZE = setOf("maly", "duzy", "sredni", "wielki", "ogromny", "drobny", "nieduzy", "niewielki", "large", "small", "medium", "big", "huge", "tiny", "extra-large", "jumbo")
        val QUALITY = setOf("swiezy", "dojrzaly", "mlody", "uniwersalny", "dobry", "jakosc", "prawdziwy", "zwykly", "ulubiony", "czerstwy", "fresh", "ripe", "good", "quality", "real", "young", "very", "overripe")
        val TEMPERATURE = setOf("cieply", "zimny", "goracy", "letni", "wrzacy", "wrzec", "ostudzony", "pokojowy", "room", "temperature", "cold", "warm", "hot", "chilled", "lukewarm")
        val PREPARATION = setOf("drobno", "grubo", "cienko", "posiekany", "pokrojony", "starty", "zblendowac", "roztopiony", "miekki", "twardy", "zaparzony", "obrany", "umyty", "posiekac", "pokroic", "zetrzec", "obrac", "umyc", "rozpuscic", "roztopic", "ostudzic", "zaparzyc", "odsaczyc", "oplukac", "sparzyc", "rozdrobnic", "pokruszyc", "roztrzepac", "odmierzyc", "przesiac", "przesiany", "przetarty", "przetrzec",
            "chopped", "minced", "diced", "sliced", "grated", "shredded", "melted", "softened", "finely", "roughly", "thinly", "drained", "rinsed", "packed", "peeled", "washed", "crushed", "mashed")
        val FILLER = setOf("wysoki", "niski", "cala", "caly", "niecaly", "taki", "kilka", "optional", "plus", "more", "needed", "heaping", "level", "approximately", "about")
        val ALL: Set<String> = SIZE + QUALITY + TEMPERATURE + PREPARATION + FILLER
    }
    private val descriptors = Adjectives.ALL
    /** Słowo jest opisowe, jeśli KTÓRYKOLWIEK jego lemat należy do klasy (np. „średnie” → „średnia” (rzeczownik) i „średni” (przymiotnik)). */
    private fun isDescriptor(w: String, canonForm: String): Boolean =
        canonForm in descriptors || PolishText.fold(w) in descriptors || morph.lemmas(w).any { PolishText.fold(it) in descriptors }
    private val synonymsToDrop = setOf("krysztal", "granulated")                       // „cukier kryształ”, „granulated sugar” = zwykły cukier
    /** Dodatkowe słowa nazwy kandydata, które nie obniżają pewności (opis, nie rodzaj produktu). */
    private val allowedExtras = setOf("surowy", "raw", "typ", "kg", "sr", "mature", "seed", "all", "purpose", "type", "style", "uht")
    /** Stan przetworzenia w nazwie kandydata (ugotowany, smażony…) liczy się za dwa dodatkowe słowa: fraza bez stanu oznacza produkt surowy/zwykły, nie ugotowany. */
    private val stateWords = setOf("ugotowany", "gotowany", "smazony", "pieczony", "cooked", "boiled", "fried", "baked", "scrambled", "roasted", "grilled", "canned", "dried", "suszony", "mrozony", "frozen", "konserwowy")

    /** Samo słowo wieloznaczne (np. „białko”: jajko albo białko jako składnik odżywczy) nigdy nie jest pewne — wymaga dopowiedzenia albo wyboru. */
    private val homonyms = setOf("bialko", "smietana")

    /** Zdrobnienia kulinarne → forma podstawowa (klasa reguł; formy złożone bez ogonków). „papryczka” celowo NIE jest zdrobnieniem papryki (papryczka chili to osobny produkt). */
    private val diminutives = mapOf(
        "pomidorek" to "pomidor", "pomidorki" to "pomidor", "ogoreczek" to "ogorek", "ogoreczki" to "ogorek", "ziemniaczek" to "ziemniak", "ziemniaczki" to "ziemniak",
        "buraczek" to "burak", "buraczki" to "burak", "cebulka" to "cebula", "jajeczko" to "jajko", "jajeczka" to "jajko", "maselko" to "maslo", "mleczko" to "mleko",
        "chlebek" to "chleb", "truskaweczka" to "truskawka", "truskaweczki" to "truskawka", "marcheweczka" to "marchewka", "marcheweczki" to "marchewka", "kapustka" to "kapusta", "pietruszeczka" to "pietruszka"
    )

    /** Stany i formy, które NIE mogą być przypisane po cichu: mapa słowo (PL/EN, lematy złożone) → kanoniczna nazwa stanu. „surowy” jest stanem domyślnym i nie wchodzi do mapy. */
    private val STATES = mapOf(
        "canned" to "canned", "puszka" to "canned", "puszkowy" to "canned", "konserwowy" to "canned",
        "cooked" to "cooked", "boiled" to "cooked", "gotowany" to "cooked", "ugotowany" to "cooked", "gotowac" to "cooked", "ugotowac" to "cooked",
        "dried" to "dried", "dry" to "dried", "suszony" to "dried", "suchy" to "dried", "suszyc" to "dried",
        "frozen" to "frozen", "mrozony" to "frozen", "mrozic" to "frozen", "smoked" to "smoked", "wedzony" to "smoked", "wedzic" to "smoked",
        "drained" to "drained", "odsaczony" to "drained", "odsaczyc" to "drained", "sweetened" to "sweetened", "slodzony" to "sweetened", "slodzic" to "sweetened", "unsweetened" to "unsweetened", "nieslodzony" to "unsweetened", "nieslodzic" to "unsweetened",
        "pickled" to "pickled", "kiszony" to "pickled", "marynowany" to "pickled", "kiszyc" to "pickled", "marynowac" to "pickled",
        "salted" to "salted", "solony" to "salted", "solic" to "salted", "unsalted" to "unsalted", "niesolony" to "unsalted", "niesolic" to "unsalted",
        "green" to "green", "zielony" to "green", "black" to "black", "czarny" to "black",
        // kolor WINA (decyzja 90): „dry white wine” nie może dać „wine, table, red”; kolor liczy się jako cecha TYLKO dla pozycji wina (czerwona cebula, białe fasole — bez zmian)
        "red" to "wcolor:red", "czerwony" to "wcolor:red", "white" to "wcolor:white", "bialy" to "wcolor:white", "rose" to "wcolor:rose", "rozowy" to "wcolor:rose"
    )

    private val COLOR_STATES = setOf("green", "black")
    private val WINE_COLORS = setOf("wcolor:red", "wcolor:white", "wcolor:rose")
    private val WINE_WORD = Regex("""(?i)(?<![a-z])(wine|wino|wina|winie)(?![a-z])""")
    private fun isWine(p: ProductData) = WINE_WORD.containsMatchIn(PolishText.fold(p.name))
    /** Stany do porównania: kolory tylko dla wina; w winie „dry” = wytrawne, nie „suszone”. */
    private fun statesFor(tokens: Collection<String>, wine: Boolean): Set<String> =
        statesOf(tokens).let { st -> if (wine) st - "dried" else st - WINE_COLORS }

    private fun statesOf(tokens: Collection<String>): Set<String> {
        val out = HashSet<String>()
        for (t in tokens) { STATES[t]?.let { out += it }; if (t.endsWith("%")) out += "pct:$t" }
        if ("without" in tokens && "salt" in tokens) out += "unsalted"
        return out
    }

    /** Rodzina pozycji USDA = pierwszy człon opisu (dla ogólnych nagłówków — dwa pierwsze): „Olives”, „Cocoa”, „Butter”, „Spices, pepper”. */
    private val GENERIC_HEADS = setOf("spices", "beverages", "nuts", "seeds", "fish", "cereals", "soup", "sauce", "candies", "snacks", "leavening agents", "crustaceans", "mollusks", "puddings", "syrups", "sugars", "oil", "cheese", "pork", "beef", "chicken", "lamb", "veal", "turkey")
    private fun familyOf(p: ProductData): String? {
        if (p.source != ProductSource.USDA || ',' !in p.name) return null
        val segs = p.name.split(',').map { it.trim() }
        val first = normalize(segs[0], query = false).joinToString(" ")
        return if (first in GENERIC_HEADS || segs[0].lowercase() in GENERIC_HEADS) first + " " + normalize(segs.getOrElse(1) { "" }, query = false).joinToString(" ") else first
    }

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
        // słowo spoza leksykonu: dopełniacz przymiotnika „-ego” → mianownik „-y” („szklarniowego” → „szklarniowy”); reszta bez zgadywania rdzenia
        var base = morph.lemmas(w).firstOrNull()?.let { PolishText.fold(it) } ?: if (f.length > 8 && f.endsWith("ego") && f.all { it in 'a'..'z' }) f.dropLast(3) + "y" else enSingular(f)
        // negacja „nie-” nie może zginąć w lemacie imiesłowu: „niesolone” → „niesolić” (nie „solić”), inaczej „masło niesolone” = „masło solone”
        if (f.startsWith("nie") && !base.startsWith("nie") && f.length > base.length && base.length >= 3 && f.drop(3).startsWith(base.take(3))) base = "nie$base"
        return diminutives[base] ?: diminutives[f] ?: base
    }

    private val WORD = Regex("""\d+(?:[.,]\d+)?\s*%|\p{L}+(?:['’]\p{L}+)?|\d+""")

    /** Normalizacja nazwy/frazy: małe litery, bez ogonków i nawiasów, lematy; dla FRAZY także bez przymiotników opisowych („czosnek, posiekany”). */
    private val PARENS = Regex("""\([^)]*\)""")
    private val SPACES = Regex("\\s+")

    fun normalize(text: String, query: Boolean): List<String> {
        val noParens = PARENS.replace(text, " ")
        val segment = noParens                                                            // człony po przecinku ZOSTAJĄ: niosą stan („…, pieczony”), opisowe odpadają jako przymiotniki
        val toks = ArrayList<String>()
        for (m in WORD.findAll(segment.lowercase())) {                                    // oryginalne ogonki do lematyzacji; porównania na formach złożonych
            val w = m.value.let { v -> if (v.any { it == ' ' || it == ',' || it.isWhitespace() }) SPACES.replace(v, "").replace(',', '.') else v }
            val fw = PolishText.fold(w)
            if (fw in functionWords) continue
            val c = canon(w)
            if (query && (isDescriptor(w, c) || c in synonymsToDrop)) continue
            toks += c
        }
        return toks
    }

    /** Klucz frazy do pamięci wyborów: te same lematy i klasy przymiotników co przy rozpoznawaniu, kolejność słów nieistotna. */
    fun phraseKey(phrase: String): String = normalize(phrase, query = true).sorted().joinToString(" ")

    /** Postać frazy do porównań „ten sam rodzaj produktu” (nazwa produktu zredukowana jak fraza). */
    fun typeKey(name: String): String = normalize(name, query = true).filter { it !in allowedExtras }.sorted().joinToString(" ")

    /** [heads] równoległa do [norms]: dla opisów USDA (odwrócona konwencja „Beans, black, mature seeds, raw”) zbiór słów dwóch pierwszych członów; null = brak reguły. */
    private class Entry(val product: ProductData, val norms: List<List<String>>, val heads: List<Set<String>?>, val brandIdx: Int = -1)
    private class Cand(val product: ProductData, val extras: Int, val type: String, val viaBrand: Boolean = false)

    /** Indeks produktów: nazwy znormalizowane raz, wyszukiwanie kandydatów po tokenie. */
    inner class Index(products: List<ProductData>, chooseGroups: Map<String, List<Long>> = emptyMap(), cached: Map<String, CachedNorms>? = null, defaults: Map<String, Long> = emptyMap(), private val spiceIds: Set<Long> = emptySet(), private val typical: TypicalSet = TypicalSet.EMPTY) {
        private val entries = products.map { p ->
            cached?.get(IndexCacheFormat.key(p))?.let { return@map Entry(p, it.norms, it.heads, if (p.source == ProductSource.OFF && !p.brand.isNullOrBlank()) it.norms.size - 1 else -1) }                 // z cache: bez lematyzacji (najdroższa część)
            // produkt OFF z marką: dodatkowy wariant „nazwa + marka”, żeby fraza z marką („mleko łaciate”) pokryła produkt, którego nazwa marki nie zawiera; fraza bez marki nadal dopasowuje się samą nazwą
            val brandVariant = if (p.source == ProductSource.OFF && !p.brand.isNullOrBlank()) listOf("${p.name} ${p.brand}") else emptyList()
            val texts = (listOf(p.name) + p.aliases + enNames(p) + brandVariant).filter { normalize(it, query = false).isNotEmpty() }
            Entry(p, texts.map { normalize(it, query = false) }, texts.map { headOf(p, it) }, if (brandVariant.isNotEmpty()) texts.size - 1 else -1)
        }

        private val byProductKey: Map<String, ProductData> by lazy { entries.associate { IndexCacheFormat.key(it.product) to it.product } }

        private val byProductRef: Map<String, ProductData> by lazy { entries.associate { ProductRefs.of(it.product) to it.product } + typical.records.mapNotNull { r -> typical.product(r)?.let { ProductRefs.of(it) to it } } }

        /** Produkt po odwołaniu z pamięci wyborów ([ProductRefs]); null = nie ma w indeksie (np. produkt własny — wtedy szuka go zapisana baza). */
        fun byRef(ref: String): ProductData? = byProductRef[ref]

        /** Produkt po kluczu (`U<fdcId>` / `P<kod>`), np. z pamięci wyborów; null = nie ma w indeksie. */
        fun byKey(key: String): ProductData? = byProductKey[key]

        /** Postaci znormalizowane do zapisu w cache na dysku ([IndexCacheFormat]). */
        fun exportNorms(): Map<String, CachedNorms> = LinkedHashMap<String, CachedNorms>(entries.size * 2).also { m -> entries.forEach { m[IndexCacheFormat.key(it.product)] = CachedNorms(it.norms, it.heads) } }
        private val byToken = HashMap<String, MutableList<Int>>()
        init { entries.forEachIndexed { i, e -> e.norms.flatten().toSet().forEach { byToken.getOrPut(it) { ArrayList() } += i } } }

        /** Grupy „do wyboru” ze słownika (np. „budyń”, „kurczak”, „grzyby”): fraza = klucz → ZAWSZE Choose z listą kandydatów USDA, bez domyślnego. */
        private val chooseByKey: Map<String, List<ProductData>> = run {
            val byId = entries.filter { ProductSource.isReference(it.product.source) }.associate { it.product.id to it.product }          // identyfikatory źródeł są rozłączne (USDA / M: / C:)
            chooseGroups.mapNotNull { (name, ids) ->
                val opts = ids.distinct().mapNotNull { byId[it] }
                if (opts.isEmpty()) null else normalize(name, query = true).sorted().joinToString(" ") to opts
            }.toMap()
        }

        /** Jawne wpisy domyślne słownika (kolumna „domyślny”; tylko przyprawy/zioła): fraza → pozycja, zawsze z „!”. */
        private val defaultByKey: Map<String, ProductData> = run {
            val byId = entries.filter { ProductSource.isReference(it.product.source) }.associate { it.product.id to it.product }
            defaults.mapNotNull { (alias, id) -> byId[id]?.let { normalize(alias, query = true).sorted().joinToString(" ") to it } }.toMap()
        }

        private fun keyOf(phrase: String): String = normalize(phrase, query = true).sorted().joinToString(" ")
        /** Fraza w pełni określona (np. „śmietana 18%”) → rekord typowy; klucze = znormalizowane frazy z asset `typical_off.tsv`. */
        private val typicalByKey: Map<String, TypicalRecord> = buildMap { typical.records.forEach { r -> r.phrases.forEach { ph -> keyOf(ph).takeIf { it.isNotEmpty() }?.let { put(it, r) } } } }
        /** Fraza ogólna (np. „mleko”, „śmietana”, „twaróg”) → warianty tej grupy. */
        private val typicalGroups: Map<String, List<TypicalRecord>> = typical.records.filter { it.group.isNotEmpty() }.groupBy { keyOf(it.group) }.filterKeys { it.isNotEmpty() }

        private fun missingNote(r: TypicalRecord) = "Brak danych: nie ma typowej wartości dla „${r.name}” (w Open Food Facts tylko ${r.n} produktów, wymagane ${TypicalSet.MIN_N}). Wybierz produkt z listy albo wyszukaj — żaden inny produkt nie jest podstawiany."

        /**
         * KOLEJNOŚĆ: (1) rekordy „typowy produkt z OFF” dla fraz w pełni określonych (pewne z „!”) i ogólnych (do wyboru z wariantami, które mają rekord); kategorie bez rekordu i o szerokim rozrzucie
         * NIGDY nie są „pewne” ([decideCore] z wymuszonym wyborem; kategoria bez rekordu dostaje komunikat „brak danych”); (2) reszta jak dotąd.
         */
        fun decide(phrase0: String): Decision {
            val phrase = Doneness.rewrite(phrase0)    // „na twardo / na miękko / w koszulce” to STAN (nie przymiotnik krojenia: twardy, miękki są odrzucane jako opis)
            val key = keyOf(phrase)
            if (key.isEmpty()) return Decision.Unknown
            typicalByKey[key]?.let { r ->
                return when {
                    r.isEstimate -> Decision.Sure(typical.product(r)!!, 0)
                    r.mode == TypicalRecord.MODE_CHOOSE -> decideCore(phrase, forceChoose = true, note = null)
                    else -> decideCore(phrase, forceChoose = true, note = missingNote(r))
                }
            }
            typicalGroups[key]?.let { rs ->
                val est = rs.filter { it.isEstimate }; val missing = rs.filter { it.mode == TypicalRecord.MODE_MISSING }
                val note = "Wybierz wariant: dostępne ${est.joinToString { it.name }}" + (if (missing.isNotEmpty()) "; brak danych dla: ${missing.joinToString { it.name }} (za mało produktów w Open Food Facts)" else "") + "."
                if (est.isNotEmpty()) return Decision.Choose(est.mapNotNull { typical.product(it) }, note)
                return decideCore(phrase, forceChoose = true, note = note)
            }
            return decideCore(phrase, forceChoose = false, note = null)
        }

        private fun decideCore(phrase: String, forceChoose: Boolean, note: String?): Decision {
            val q = normalize(phrase, query = true)
            if (q.isEmpty()) return Decision.Unknown
            chooseByKey[q.sorted().joinToString(" ")]?.let { return Decision.Choose(it) }
            defaultByKey[q.sorted().joinToString(" ")]?.let { return Decision.Sure(it, 0, isDefault = true) }
            val rarest = q.minByOrNull { byToken[it]?.size ?: 0 } ?: return Decision.Unknown
            val pool = byToken[rarest] ?: return Decision.Unknown
            // kategoria po tagach OFF, nie po tekście nazwy: fraza „cola” (napój) nie trafia w żelki cola; produkty bez tagów nie są wykluczane
            val scored = pool.mapNotNull { score(q, entries[it]) }.filter { it.extras <= params.maxExtrasChoose }.filter { ProductCategories.compatible(q, it.product.categories) }
            if (scored.isEmpty()) return Decision.Unknown
            val sorted = scored.sortedWith(compareBy<Cand> { it.extras }.thenBy { if (it.viaBrand) 1 else 0 }.thenBy { if (it.product.qualityNote == DataQuality.NOTE_OFF_FLAGGED) 1 else 0 }.thenBy { if (refUnqualified(it.product, q)) 1 else 0 }.thenBy { if (refNameOnly(it.product, q)) 1 else 0 }.thenBy { sourceRank(it.product) }.thenBy { it.product.name.length })
            val best = sorted.first()
            if (q.size == 1 && q[0] in homonyms) return Decision.Choose(sorted.distinctBy { it.type }.take(params.maxChoices).map { it.product })
            val ambiguous = sorted.any { it.type != best.type && it.extras <= best.extras + params.ambiguityDelta }
            if (!forceChoose && best.extras <= params.maxExtrasSure && !ambiguous && !refUnqualified(best.product, q) && !offNeedsChoice(best.product, q, scored)) {
                // TWARDY WARUNEK STANU/FORMY: kandydat ze stanem niewymienionym we frazie nie jest „pewny”, gdy w bazie jest inny wariant tej samej pozycji z innym stanem
                val wine = isWine(best.product)
                val qStates = statesFor(q, wine)
                // kolor w nazwie PRZYPRAWY/ZIOŁA (black/white/czarny/biały) to odmiana, nie stan
                val ownStates = statesFor(entriesByProduct(best.product), wine).let { st -> if (best.product.id in spiceIds) st - COLOR_STATES else st }
                // wino: kolor z frazy, którego pozycja nie ma („white wine” → „wine, table, all”), też liczy się jako brak zgodności
                val colorGap = if (wine) (qStates intersect WINE_COLORS) - ownStates else emptySet()
                val missing = ((ownStates - qStates) + colorGap).let { m -> if ("canned" in qStates) m - "drained" else m }          // odsączenie wynika z puszki
                if (missing.isNotEmpty()) {
                    val fam = familyOf(best.product)
                    fun comparable(st: Set<String>) = if ("canned" in st) st - "drained" else st
                    val own = comparable(statesFor(entriesByProduct(best.product), wine))
                    // alternatywą są tylko warianty ZGODNE z tym, co fraza już mówi (np. „zielone”), a różniące się stanem od wybranego
                    val siblings = fam?.let { familyMap[it] }.orEmpty().filter { it.name != best.product.name && statesFor(entriesByProduct(it), wine).containsAll(qStates) && comparable(statesFor(entriesByProduct(it), wine)) != own }
                    if (siblings.isNotEmpty()) return Decision.Choose((listOf(best.product) + siblings.sortedBy { it.name.length }).distinctBy { it.name }.take(params.maxChoices))
                }
                // słowo bez ogonków, które po złożeniu znaków mogłoby być innym słowem: nigdy auto
                if (WORD.findAll(phrase.lowercase()).any { morph.foldCollision(it.value) })
                    return Decision.Choose((listOf(best.product) + sorted.map { it.product }).distinctBy { it.name }.take(params.maxChoices))
                return Decision.Sure(best.product, best.extras)
            }
            return Decision.Choose(sorted.distinctBy { it.type }.take(params.maxChoices).map { it.product }, note)
        }

        /**
         * Pozycja Matvaretabellen/CIQUAL jest „pewna” TYLKO gdy fraza = jej alias ze słownika albo dokładna angielska nazwa pozycji (po normalizacji, bez żadnych dodatkowych słów);
         * inaczej najwyżej „do wyboru” i w kolejności kandydatów ustępuje innym źródłom. USDA/OFF/PL: bez zmian.
         */
        /** SŁOWNIK NADRZĘDNY: pozycja referencyjna dopasowana TYLKO dokładną nazwą (bez aliasu słownika) ustępuje kandydatom dopasowanym aliasem, także z USDA. */
        private fun refNameOnly(p: ProductData, q: List<String>): Boolean {
            if (p.source != ProductSource.MATVARE && p.source != ProductSource.CIQUAL) return false
            val key = q.sorted()
            return p.aliases.none { normalize(it, query = true).sorted() == key }
        }

        private fun refUnqualified(p: ProductData, q: List<String>): Boolean {
            if (p.source != ProductSource.MATVARE && p.source != ProductSource.CIQUAL) return false
            val key = q.sorted()
            return (listOf(p.name) + p.aliases).none { normalize(it, query = true).sorted() == key }
        }

        /**
         * Produkt z Open Food Facts NIGDY nie jest „pewny”, gdy: (1) rekord ma ostrzeżenie jakości („dane niespójne w OFF”); (2) fraza nie wymienia jego marki, a któraś baza referencyjna
         * (USDA/Matvaretabellen/CIQUAL) też ma kandydata — to fraza ogólna, OFF jest tylko jedną z opcji „do wyboru”. Popularność (liczba skanów) nie zmienia tej reguły.
         * Fraza z marką produktu (wszystkie słowa marki we frazie) albo specjalność bez żadnego kandydata referencyjnego: bez zmian.
         */
        private fun offNeedsChoice(p: ProductData, q: List<String>, scored: List<Cand>): Boolean {
            if (p.source != ProductSource.OFF) return false
            if (p.qualityNote == DataQuality.NOTE_OFF_FLAGGED) return true
            val brandTokens = p.brand?.let { normalize(it, query = false) }.orEmpty()
            if (brandTokens.isNotEmpty() && brandTokens.all { it in q }) return false
            return scored.any { ProductSource.isReference(it.product.source) }
        }

        private val familyMap: Map<String, List<ProductData>> by lazy { entries.mapNotNull { e -> familyOf(e.product)?.let { it to e.product } }.groupBy({ it.first }, { it.second }) }
        private fun entriesByProduct(p: ProductData): List<String> = normalize(p.name, query = false)
    }

    /** Rzeczownik główny opisu USDA stoi na początku (pierwszy człon przed przecinkiem), modyfikatory po przecinkach; fraza „black beans” ma głowę „beans” (ostatnie słowo). */
    private fun headOf(p: ProductData, text: String): Set<String>? {
        if (p.source != ProductSource.USDA || ',' !in text) return null
        val segs = text.split(',').take(2).joinToString(" ")
        return normalize(segs, query = false).toSet()
    }

    fun index(products: List<ProductData>, chooseGroups: Map<String, List<Long>> = emptyMap(), cached: Map<String, CachedNorms>? = null, defaults: Map<String, Long> = emptyMap(), spiceIds: Set<Long> = emptySet(), typical: TypicalSet = TypicalSet.EMPTY) = Index(products, chooseGroups, cached, defaults, spiceIds, typical)

    /** Wygodny wariant bez indeksu (małe listy). */
    fun decide(phrase: String, candidates: List<ProductData>): Decision = Index(candidates).decide(phrase)

    /**
     * Stopień ugotowania jajek zapisany po polsku („na twardo”, „na miękko”, „w koszulce”): „twardo/miękko” należą do klasy opisów krojenia i były gubione,
     * przez co „2 jajka na twardo” dawało SUROWE jajko (błąd z użycia, 2026-11-25). Reguła przepisuje je na angielskie słowa stanu z opisów produktów.
     */
    object Doneness {
        private val egg = Regex("jaj(?:o|a|u|em|om|ami|ach|ek|k(?:o|a|u|iem|om|ami|ach))?")
        private const val ENDING = "(?:e|ego|emu|ym|ych|ymi)"
        private val descriptor = Regex("(?:kurz|mal|duz|swiez|cal)$ENDING|sredni(?:e|ego|emu|m|ch|mi)|s|m|l|xl")
        private val boiled = Regex("u?gotowan$ENDING")
        private val preparation = Regex("""\b(?:na (?:twardo|miekko)|w koszulce|surow$ENDING)\b""")
        private val whitespace = Regex("\\s+")
        private val count = Regex("""^\d+(?:[,.]\d+)? +""")

        fun rewrite(phrase: String): String {
            if (!phrase.contains("jaj", ignoreCase = true)) return phrase
            val folded = PolishText.fold(phrase).trim().replace(whitespace, " ").replaceFirst(count, "")
            val state = preparation.find(folded) ?: return phrase
            // Tłumaczymy cały opis tylko wtedy, gdy wszystkie słowa dotyczą tego samego jajka.
            // Druga nazwa, marka, negacja lub kolejny stan muszą trafić do zwykłego dopasowania.
            val remaining = folded.replaceRange(state.range, " ")
                .split(' ', ',').filter { it.isNotEmpty() }
            val raw = state.value.startsWith("surow")
            val identity = remaining.filterNot { descriptor.matches(it) || (!raw && boiled.matches(it)) }
            if (identity.size != 1 || !egg.matches(identity.single())) return phrase
            return when (state.value) {
                "na twardo" -> "hard boiled egg"
                "na miekko" -> "soft boiled egg"
                "w koszulce" -> "poached egg"
                else -> "jajka" // surowe
            }
        }
    }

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
            val c = Cand(e.product, extra.size + extra.count { it in stateWords }, (q + extra).sorted().joinToString(" "), viaBrand = ni == e.brandIdx)
            if (best == null || c.extras < best.extras) best = c
        }
        return best
    }

    private fun sourceRank(p: ProductData): Int = when {
        p.confirmed && p.source == "OWN" -> 0
        // priorytet przy RÓWNYCH kandydatach: własne > Matvaretabellen/CIQUAL > USDA/etykieta > OFF potwierdzone > OFF > reszta (słownik jest nadrzędny: o wyborze pozycji dla frazy decyduje jego alias, nie ta kolejność)
        p.source == "MATVARE" || p.source == "CIQUAL" -> 1
        p.source == "USDA" || p.source == "LABEL" -> 2
        p.source == "OFF" && p.confirmed -> 3
        p.source == "OFF" -> 4
        else -> 5
    }
}
