package com.bioos.domain.products

/**
 * Złożone danie z bazy społeczności (OFF) nie jest odpowiedzią na frazę z JEDNYM składnikiem (błąd z telefonu: „2 jajka pieczone” → „Pieczony bekon, sałata, jajko” 430 g).
 * Produkt jest „złożony” względem zapytania, gdy jego nazwa ma co najmniej TRZY części (przecinki, spójniki) i zawiera DODATKOWE SKŁADNIKI ŻYWNOŚCIOWE spoza zapytania (decyzja 101/102):
 * jeden wystarcza dla zwykłego produktu („kurczak z ryżem”, „lody z sosem”, „fussili z pesto”), dwa dla produktu POCHODNEGO, którego „z X” wskazuje źródło („olej z awokado”, „szynka z indyka”, „sok z …”).
 * Składnikiem NIE jest: słowo spoza słownika żywności (przymiotniki, forma, proces, chów, pochodzenie, nazwy własne i miejsca), słowo po „w/we” (ośrodek: „w sosie własnym”, „w liściach”, „w galarecie”),
 * po „bez”, po „dodatkiem” (np. „z dodatkiem oleju” w zalewie) i kwalifikatory z listy; smak („o smaku jabłka”) NIE jest kwalifikatorem. Dotyczy tylko krótkich zapytań (≤ 3 słowa treści) i produktów z internetu/bazy PL (nie własnych, nie z etykiety).
 */
object CompositeGuard {
    private val CONNECTORS = Regex("(?i)(\\s(z|ze|i|w|with|and|oraz|\\+)\\s)")
    private val NOISE = setOf("z", "ze", "i", "w", "we", "na", "do", "oraz", "lub", "albo", "po", "bez", "dla", "od", "u", "o", "a", "with", "and", "the", "of", "in")

    /** Słowa żywności (przedrostki form bez ogonków): składniki, które zmieniają produkt w danie, gdy występują obok frazy. KLASA słownikowa, nie wzorce pod konkretne produkty. */
    private val FOOD = listOf(
        "ryz", "makaron", "kasz", "platk", "maka", "chleb", "bulk", "ziemniak", "batat", "kukurydz",
        "kurczak", "kura", "kury", "indyk", "wieprzow", "wolow", "cielec", "jagnie", "kacz", "szynk", "boczek", "bekon", "kielbas", "parowk", "salami", "wedlin", "pasztet", "filet",
        "losos", "tunczyk", "dorsz", "sledz", "makrel", "pstrag", "sardyn", "krewetk", "kalmar", "sepi",
        "jajk", "jajo", "jaja", "twarog", "jogurt", "kefir", "smietan", "mlek", "maslo", "serek", "mozzarell", "parmezan", "feta", "ricott", "mascarpone", "ser",
        "warzyw", "marchew", "cebul", "czosnek", "seler", "pietruszk", "pomidor", "ogork", "papryk", "cukini", "bakla", "brokul", "kalafior", "kapust", "burak", "jarmuz", "szpinak", "salata", "rukol", "dyni", "grzyb", "pieczark",
        "fasol", "groch", "soczewic", "ciecierzyc", "tofu", "surowk",
        "owoc", "jablk", "gruszk", "banan", "pomarancz", "cytryn", "malin", "truskaw", "borowk", "zurawin", "wisni", "sliwk", "mango", "ananas", "winogron", "awokado", "kokos", "figi", "daktyl", "rodzynk",
        "orzech", "migdal", "pistacj", "nasion", "siemie", "sezam", "slonecznik",
        "sos", "pesto", "ketchup", "majonez", "musztard", "ocet", "oliw", "olej", "miod", "cukier", "sol", "pieprz", "chili", "ziol", "bazyli", "oregano", "rozmaryn", "tymianek", "cynamon", "wanili", "czekolad", "kakao", "dzem", "konfitur", "syrop", "krem",
        "pszenic", "zyt", "semolin", "dropsy", "dropsami", "pomidor",
        // angielskie słowa żywności (dodatkowy sygnał obok struktury nazwy; produkty z Matvaretabellen/CIQUAL/OFF mają nazwy angielskie)
        "rosemary", "salt", "pepper", "chicken", "rice", "pasta", "cheese", "onion", "garlic", "tomato", "butter", "cream", "milk", "egg", "bacon", "beef", "pork", "potato", "mushroom",
        "sauce", "spinach", "lettuce", "carrot", "bean", "pea", "corn", "bread", "flour", "sugar", "honey", "lemon", "apple", "banana", "nut", "almond", "olive", "basil", "thyme", "parsley", "herb", "turkey", "salmon", "tuna", "shrimp"
    )

    /** Angielskie spójniki w nazwie („with”, „and”): struktura „A with B and C” to danie, niezależnie od słownika żywności (decyzja 2026-11-25). */
    private val EN_CONNECTOR = Regex("(?i)\\s(with|and)\\s")

    /** Produkty POCHODNE: „z X” wskazuje źródło, nie dodatkowy składnik (olej z awokado, szynka z indyka). Dla nich próg to dwa dodatkowe składniki. */
    private val DERIVED = listOf("olej", "oliwa", "ocet", "syrop", "maka", "napoj", "mleko", "woda", "skrobia", "szynk", "kielbas", "wedlin", "parowk", "pasztet", "maslo", "smietan", "jogurt", "kefir", "twarog", "ser", "margaryn", "cukier", "sol", "miod")

    /** Kwalifikatory, które nie dodają składnika nawet gdyby wyglądały jak żywność (forma, proces). */
    private val QUALIFIERS = setOf("liscie", "liscia", "lisciach", "plastry", "plasterki", "kawalki", "kostki", "kostka", "tloczenia", "dodatkiem", "dodatek", "smaku", "smakiem", "aromacie", "naturalny", "naturalne")

    private fun content(tokens: List<String>): List<String> = tokens.filter { it.length >= 3 && it !in NOISE && it.none { c -> c.isDigit() } }
    private fun isFood(foldedToken: String) = FOOD.any { foldedToken.startsWith(it) }
    private fun isDerivedHead(query: List<String>) = query.any { q -> DERIVED.any { PolishText.fold(q).startsWith(it) } }

    fun isComposite(query: String, product: ProductData): Boolean = explain(query, product) != null

    // Nazwa surowca w opisie pochodzenia, smaku lub wykluczenia nie oznacza, że to ten surowiec.
    private val boundary = setOf("bez", "z", "ze", "o", "w", "we", "na", "do", "dla", "od",
        "zawiera", "zawierajacy", "sklad", "skladniki", "with", "without", "from", "of", "flavoured")
    private val cuts = setOf("filet", "filety", "piers", "piersi", "mieso", "udko", "udziec", "poledwica", "plaster", "kawalek")

    internal fun descriptionOnly(query: String, label: String): Boolean {
        val requested = PolishText.tokens(query).takeWhile { it !in boundary }
        val title = label.substringBefore('(').substringBefore(';').substringBefore(':')
        if (title != label) {
            val main = PolishText.tokens(title)
            val detail = PolishText.tokens(label.substring(title.length))
            if (requested.none { q -> main.any { ProductSearch.sameWord(q, it) } } &&
                requested.any { q -> detail.any { ProductSearch.sameWord(q, it) } }) return true
        }
        val tokens = PolishText.tokens(label)
        val queryTokens = PolishText.tokens(query)
        val conjunctions = setOf("i", "oraz", "and")
        val links = setOf("z", "ze", "with")
        // W „pierś z indyka z makaronem” pierwszy przyimek określa mięso, drugi dodatek.
        val first = tokens.indexOfFirst { it in boundary || it in conjunctions }
        if (first <= 0) return false
        val cut = tokens[first] in links && tokens.take(first).any { it in cuts }
        val split = if (cut) tokens.indices.firstOrNull { i ->
            i > first && (tokens[i] in boundary || tokens[i] in conjunctions)
        } ?: return false else first
        val head = tokens.take(split)
        val connector = tokens[split]
        val tail = tokens.drop(split + 1)
        // „Flesh and skin” lub „dehydrated and reconstituted” opisują ten sam produkt.
        if (connector in conjunctions && queryTokens.none { it in conjunctions } &&
            (connector != "and" || tail.any(::isFood))) return true
        val askedForAddition = queryTokens.any { it in links } && tail.firstOrNull()?.let { added ->
            queryTokens.any { ProductSearch.sameWord(it, added) }
        } == true
        if (connector in links && !askedForAddition && (cut || !isDerivedHead(head)) && tail.any { word ->
                (isFood(word) || word.endsWith("ami")) && queryTokens.none { ProductSearch.sameWord(it, word) }
            } && tail.firstOrNull() != "dodatkiem") return true
        return requested.any { q -> tokens.drop(split + 1).any { ProductSearch.sameWord(q, it) } } &&
            requested.none { q -> head.any { ProductSearch.sameWord(q, it) } }
    }

    /** Słowa nazwy będące SKŁADNIKAMI żywnościowymi (po pominięciu ośrodka po „w”, słów po „bez/dodatkiem”, reszty części po „smaku” i kwalifikatorów). */
    private fun foodTokens(name: String): List<String> {
        val raw = name.split(Regex("[\\s;]+")).filter { it.isNotBlank() }
        val out = ArrayList<String>()
        var skipNext = false
        var skipPart = false
        for ((i, w) in raw.withIndex()) {
            val endsPart = w.endsWith(",")
            val clean = w.trim(',', '.', ':', '!', '"', '(', ')')
            if (clean.isNotEmpty()) {
                val folded = PolishText.fold(clean)
                val prev = if (i > 0) PolishText.fold(raw[i - 1].trim(',', '.', ':', '!', '"', '(', ')')) else ""
                val skipThis = skipNext || skipPart || prev == "w" || prev == "we"                          // „w sosie własnym”, „w liściach”, „w galarecie”: ośrodek, nie składnik
                skipNext = false
                when (folded) {
                    "bez" -> skipPart = true                                                                  // „bez antybiotyków”, „bez dodatku cukru”: reszta części to nie składnik
                    "dodatkiem", "dodatek", "dodatku" -> skipNext = true                                      // „z dodatkiem oleju”
                }
                if (!skipThis && folded !in QUALIFIERS) for (t in content(PolishText.tokens(clean))) { if (isFood(PolishText.fold(t))) out += t }
            }
            if (endsPart) skipPart = false
        }
        return out
    }

    internal fun extrasOf(q: List<String>, name: String, brand: List<String>): List<String> =
        foodTokens(name).filter { t ->
            q.none { ProductSearch.tokenScore(it, t) >= 0.8 } &&
                brand.none { ProductSearch.tokenScore(it, t) >= 0.8 }      // liczą się wyłącznie słowa ze słownika żywności (stany jak „pieczony” nim nie są; „pieczarki” tak)
        }.distinct()

    /** Diagnostyka testów: dodatkowe składniki względem zapytania. */
    internal fun debugExtras(query: String, name: String): List<String> = extrasOf(content(PolishText.tokens(query)), name, emptyList())

    /** Powód odrzucenia (części nazwy i dodatkowe składniki względem zapytania) albo null, gdy produkt NIE jest złożony względem zapytania. */
    fun explain(query: String, product: ProductData): String? {
        if (product.source != ProductSource.OFF) return null
        val q = content(PolishText.tokens(query))
        if (q.isEmpty() || q.size > 3) return null
        val name = product.name
        // co najmniej TRZY części połączone przecinkami lub spójnikami („bekon, sałata, jajko”, „z szynką i serem”); dwie części („chleb pszenny z ziarnami”, „pierś, świeża”) to wariant produktu
        val parts = name.split(Regex("[,;]")).flatMap { it.split(CONNECTORS) }.filter { it.isNotBlank() }
        if (parts.size < 3) return null
        val brand = product.brand?.let { PolishText.tokens(it) }.orEmpty()
        // STRUKTURA (EN): ≥ 3 części i angielski spójnik („Base pizza with rosemary and salt flakes”) = danie, także gdy słownik nie zna słów; PL („z/i/w”) rozstrzyga słownik (szpinak w liściach, olej z awokado)
        if (EN_CONNECTOR.containsMatchIn(name)) return "struktura nazwy: części ${parts.map { it.trim() }}"
        val extras = extrasOf(q, name, brand)
        val threshold = if (isDerivedHead(q)) 2 else 1
        return if (extras.size >= threshold) "części: ${parts.map { it.trim() }}; dodatkowe składniki względem „$query”: $extras (próg $threshold)" else null
    }

    fun filter(query: String, candidates: List<ProductData>): List<ProductData> = candidates.filterNot { isComposite(query, it) }
}
