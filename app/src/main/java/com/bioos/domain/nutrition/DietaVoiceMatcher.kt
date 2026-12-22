package com.bioos.domain.nutrition

import com.bioos.domain.dishes.QuantityParser
import com.bioos.domain.ingredients.PieceUnit
import com.bioos.domain.kitchen.AssumedCulinaryMeasures
import com.bioos.domain.kitchen.ExclusionFilter
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.kitchen.MeasureOutcome
import com.bioos.domain.kitchen.MeasureResolver
import com.bioos.domain.kitchen.PolishNumberWords
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.kitchen.ProductResolver
import com.bioos.domain.kitchen.Resolution
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.products.AutoPick
import com.bioos.domain.products.BrandMatch
import com.bioos.domain.products.Pick
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSearch
import com.bioos.domain.products.ProductSource

/**
 * Lokalne, wyłącznie offline dopasowanie składników podyktowanych głosem w module Dieta oraz w wyszukiwarce produktów:
 * szuka w bazie użytkownika (Room) → wspólnym rozstrzygaczu słownikowym (`strictMatcher` + „Moje domyślne”)
 * → bazie referencyjnej (USDA/Matvaretabellen/CIQUAL) → polskiej bazie społeczności OFF (SQLite),
 * z pierwszeństwem OFF PL dla produktów z podaną marką.
 * NIGDY nie wywołuje internetu ani AI (`searchOnline` / `estimateAi`).
 */
object DietaVoiceMatcher {
    const val MAX_CANDIDATES = 3

    private val leadingVoiceVerb = Regex(
        """(?i)^\s*(?:dodaj[ęe]?|zjad[łl](?:em|am)|wypi[łl](?:em|am)|dorzu[ćc]|wlej|we[źz]|poprosz[ęe])\s+(?:(?:do\s+)?diety\s+)?"""
    )

    private val mixedHalfRegex = Regex(
        """(?i)(?<![\p{L}\d])(\d+|${IngredientDictation.ONES})\s+i\s+(?:pół|pol|1/2)(?![\p{L}\d])"""
    )

    private val conjunctionRegex = Regex("""(?i)\s+(?:i|oraz)\s+""")

    private val prepBeforeInstrumentalRegex = Regex("""(?i)(?:^|\s)(?:z|ze|o\s+smaku)\s+[^\s]+$""")

    // Liczebniki, jednostki i miary — te same co w dyktowaniu w Kuchni ([IngredientDictation]): liczebniki złożone („dwieście pięćdziesiąt”),
    // „dwa i pół”, dkg/deko, ząbek, garść, kostka, opakowanie, puszka, kromka, plaster, pęczek, słoik, kubek, szczypta.
    private const val inlineNumWord = IngredientDictation.WORD_NUMBER
    private const val inlineNum = """(?:\d+(?:[.,]\d+)?(?:/\d+)?(?:\s+i\s+(?:pół|pol)(?![\p{L}\d]))?|$inlineNumWord)"""   // = IngredientDictation.NUMBER
    private const val inlineUnit = IngredientDictation.UNIT
    private const val inlineSingular = IngredientDictation.SINGULAR
    private const val inlineAmount =
        """(?:$inlineNum\s*$inlineUnit(?![\p{L}\d])|$inlineSingular(?![\p{L}\d])|$inlineNum(?![\p{L}\d%.,/])(?!\s*$inlineUnit(?![\p{L}\d])))"""
    /** Podział przed kolejną ilością; nie przed procentem („mleko 2 procent”), „razy”, czasem ani temperaturą („20 minut”, „180 stopniach”). */
    private val inlineAmountSplit = Regex(
        """(?i)\s+(?=$inlineAmount\s+(?!procent(?![\p{L}\d])|%|raz(?![\p{L}\d])|razy(?![\p{L}\d])|stopn|minut|godz|sekund|min(?![\p{L}\d])|sek(?![\p{L}\d]))\p{L})"""
    )
    /** Tekst przed miejscem podziału kończy się liczebnikiem, który ciągnie się dalej („dwieście | pięćdziesiąt gramów”, „dwadzieścia | pięć”). */
    private val trailingNumWord = Regex("""(?i)(?:^|\s)(?:${IngredientDictation.HUNDREDS}|${IngredientDictation.TENS})$""")
    /** Tekst po miejscu podziału zaczyna się od jednostki albo miary („| puszka pomidorów”, „| ząbek czosnku”, „| gramów”). */
    private val leadingMeasure = Regex("""(?i)^(?:$inlineSingular|$inlineUnit)(?![\p{L}\d])""")
    /** Tekst przed miejscem podziału kończy się spójnikiem („dwa i | pół jajka”) — to nie jest pełna pozycja. */
    private val danglingConnector = Regex("""(?i)(?:^|\s)(?:i|oraz)$""")
    /** Separator pozycji: średnik, nowa linia, „·”, „+” i przecinek — ale NIE przecinek dziesiętny między cyframi („2,5 kg”, „mleko 3,2%”). */
    private val itemSeparator = Regex("""[;\n·]+|\s+\+\s+|(?<!\d),|,(?!\d)""")
    /** „…, nie, jednak 150 g” / „a nie, jednak” — jedna zbitka korekty (przecinek w środku nie może jej rozerwać). */
    private val correctionWithComma = Regex("""(?i)(?:,\s*)?(?<![\p{L}\d])(?:a\s+)?nie\s*,\s*jednak(?![\p{L}\d])""")
    /** Ilość z jednostką („200 g”, „15 ml”, „dwieście gramów”) — element łańcucha z ilością na końcu pozycji. */
    private val unitAmount = Regex("""(?i)(?<![\p{L}\d])$inlineNum\s*$inlineUnit(?![\p{L}\d])""")
    /** Słowo-jednostka na początku zapytania („ząbki czosnku” → „czosnku”, „puszka pomidorów” → „pomidorów”). */
    private val leadingUnitWord = Regex("""(?i)^$inlineUnit(?![\p{L}\d])\s*""")

    private sealed class MatchOutcome {
        data class Matched(val product: ProductData) : MatchOutcome()
        data class Candidates(val options: List<ProductData>) : MatchOutcome()
        object None : MatchOutcome()
    }

    /** Usuwa początkowe słowo dyktowania (np. „dodaj ”, „zjadłem ”) dla wyszukiwania pojedynczej frazy. */
    fun cleanVoiceQuery(spoken: String): String =
        spoken.trim().replaceFirst(leadingVoiceVerb, "").trim()

    /**
     * Rozbija frazę wieloproduktową po „i” / „oraz” również bez ilości (np. „serek wiejski piątnica i banan”),
     * zachowując nazwy z dwoma dodatkami w narzędniku po „z/ze” (np. „serek ze szczypiorkiem i rzodkiewką”,
     * „owsianka z bananem i miodem”) oraz ułamki mieszane („2 i pół jajka”).
     */
    internal fun splitConjunctions(text: String): List<String> {
        val normalized = normalizeMixedHalf(text).trim()
        if (normalized.isEmpty()) return emptyList()

        val matches = conjunctionRegex.findAll(normalized).toList()
        if (matches.isEmpty()) return listOf(normalized)

        val parts = mutableListOf<String>()
        var segmentStart = 0
        for (m in matches) {
            val left = normalized.substring(segmentStart, m.range.first).trim()
            val right = normalized.substring(m.range.last + 1).trim()
            if (left.isEmpty() || right.isEmpty()) continue
            if (isInstrumentalPairAfterPreposition(left, right)) continue
            parts += left
            segmentStart = m.range.last + 1
        }
        val tail = normalized.substring(segmentStart).trim()
        if (tail.isNotEmpty()) parts += tail
        return parts
    }

    /**
     * Rozbija frazy podyktowane bez przecinków (Android SpeechRecognizer nie wstawia przecinków),
     * np. „banan dwa jajka” → ["banan", "dwa jajka"], „banan 2 jajka 100 ml mleka” → 3 pozycje.
     * Nie rozrywa ilości na końcu („zupa babci krysi 300 g”) ani zawartości procentowej („mleko 3,2% łaciate”, „mleko 2 procent”).
     */
    internal fun splitInlineQuantities(segment: String): List<String> {
        val trimmed = segment.trim()
        if (trimmed.isEmpty()) return emptyList()
        val matches = inlineAmountSplit.findAll(trimmed).toList()
        if (matches.isEmpty()) return listOf(trimmed)

        val out = mutableListOf<String>()
        var start = 0
        for (m in matches) {
            val before = trimmed.substring(start, m.range.first).trim()
            // trailingNumWord: nigdy nie rozcinamy liczebnika złożonego („dwieście pięćdziesiąt gramów kurczaka”);
            // numberBeforeMeasure: liczebnik słowny tuż przed miarą należy do niej („jedna | puszka pomidorów”, „jeden | ząbek czosnku”) — nigdy osobna pozycja
            val numberBeforeMeasure = PolishText.fold(before.substringAfterLast(' ')) in PolishNumberWords.ALL &&
                leadingMeasure.containsMatchIn(trimmed.substring(m.range.last + 1))
            if (before.any(Char::isLetter) && !trailingNumWord.containsMatchIn(before) && !numberBeforeMeasure && !danglingConnector.containsMatchIn(before)) {
                out += before
                start = m.range.last + 1
            }
        }
        val tail = trimmed.substring(start).trim()
        if (tail.isNotEmpty()) out += tail
        return out
    }

    /**
     * Szyk z ilością NA KOŃCU każdej pozycji: „kurczak 200 g ryż 100 g oliwa 15 ml” → ["kurczak 200 g", "ryż 100 g", "oliwa 15 ml"]
     * (podział po jednostce, jak w Kuchni). Null, gdy fraza nie jest takim łańcuchem (np. „banan 2 jajka 100 ml mleka”) — wtedy [splitInlineQuantities].
     * Warunki: co najmniej 2 ilości z jednostką, fraza kończy się ilością, a przed każdą ilością stoi nazwa (zaczyna się literą).
     */
    internal fun splitTrailingAmountChain(segment: String): List<String>? {
        val t = segment.trim()
        val amounts = unitAmount.findAll(t).toList()
        if (amounts.size < 2 || amounts.last().range.last != t.lastIndex) return null
        val out = mutableListOf<String>()
        var start = 0
        for (m in amounts) {
            val name = t.substring(start, m.range.first).trim()
            if (name.isEmpty() || !name.first().isLetter()) return null
            out += t.substring(start, m.range.last + 1).trim()
            start = m.range.last + 1
        }
        return out
    }

    private fun normalizeMixedHalf(text: String): String =
        mixedHalfRegex.replace(text) { m ->
            val raw = m.groupValues[1].lowercase()
            val whole = raw.toIntOrNull() ?: PolishNumberWords.ONES[PolishText.fold(raw)]
            if (whole != null) "${whole}.5" else m.value
        }

    private fun isInstrumentalWord(word: String): Boolean {
        val w = word.lowercase().trim(',', '.', ';', ':', ')', '(')
        if (w.length < 3) return false
        return w.endsWith("ą") ||
            (w.endsWith("ami") && w.length >= 5) ||
            (w.endsWith("ymi") && w.length >= 5) ||
            (w.endsWith("imi") && w.length >= 5) ||
            (w.endsWith("em") && w.length >= 5)
    }

    private fun isInstrumentalPairAfterPreposition(left: String, right: String): Boolean {
        val leftWords = left.split(Regex("""\s+""")).filter { it.isNotBlank() }
        val rightFirst = right.split(Regex("""\s+""")).firstOrNull { it.isNotBlank() } ?: return false
        if (!isInstrumentalWord(rightFirst)) return false
        val leftLast = leftWords.lastOrNull() ?: return false
        if (!isInstrumentalWord(leftLast)) return false
        val hasPrep = leftWords.any { it.equals("z", ignoreCase = true) || it.equals("ze", ignoreCase = true) } ||
            prepBeforeInstrumentalRegex.containsMatchIn(left)
        return hasPrep
    }

    /**
     * Dzieli wypowiedź głosową na pozycje do edytora składników w Diecie, zachowując podane ilości (g, ml, sztuki, miary)
     * oraz rozbijając wiele produktów podanych po przecinku, po „i” / „oraz” albo bezpośrednio przed kolejną ilością
     * (np. „banan dwa jajka i 100 ml mleka”).
     */
    /** Wiersz edytora z nazwy i ilości z dyktowania (ilość w tekście, gramy wprost albo podpowiedź do edycji). */
    private fun voiceRow(id: Int, name: String, q: com.bioos.domain.kitchen.Quantity): EditableMenuIngredient {
        val rawText = when {
            q.grams != null -> "${AiMenuIngredients.formatGrams(q.grams)} g $name"
            !q.measure.isNullOrBlank() -> "${q.measure.trim()} $name"
            q.pieces != null -> "${AiMenuIngredients.formatGrams(q.pieces)} $name"
            else -> name
        }
        val grams = q.grams?.let(AiMenuIngredients::formatGrams) ?: AiMenuIngredients.extractGramsHint(rawText)
        return EditableMenuIngredient(id = id, rawText = rawText, gramsText = grams)
    }

    fun parseVoiceItems(spoken: String): List<EditableMenuIngredient> {
        // poprawka bez przecinków („200 g ryżu nie jednak 150 g”, „… jednak 150 g”) → „…, a nie jednak 150 g”: ta sama reguła co w Kuchni
        val cleaned = IngredientDictation.canonicalCorrections(normalizeMixedHalf(spoken.trim()).replaceFirst(leadingVoiceVerb, "").trim())
            .replace(correctionWithComma, ", nie jednak").trim().trimStart(',').trim()
        if (cleaned.isEmpty()) return emptyList()

        val rawSegments = cleaned
            .split(itemSeparator)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .flatMap { splitConjunctions(it) }
            .map { it.replaceFirst(leadingVoiceVerb, "").trim() }
            .filter { it.isNotEmpty() }
            .flatMap { splitTrailingAmountChain(it) ?: splitInlineQuantities(it) }
            .map { it.replaceFirst(leadingVoiceVerb, "").trim() }
            .filter { it.isNotEmpty() }

        val out = mutableListOf<EditableMenuIngredient>()
        /** Nazwa z dyktowania dla każdego wiersza [out] (null = wiersz z zapasowego podziału tekstu) — do korekty „nie jednak 150 g”. */
        val names = mutableListOf<String?>()
        var nextId = 1

        for (seg in rawSegments) {
            val dictated = IngredientDictation.parse(seg, allowBareNames = true)
            // „nie jednak 150 g” / „jednak 150 g” / „poprawka 150 g” jako osobny fragment: poprawia ilość POPRZEDNIEJ pozycji
            dictated.previousCorrection?.let { fix ->
                val lastName = names.lastOrNull()
                if (lastName != null) out[out.lastIndex] = voiceRow(out.last().id, lastName, fix)
            }
            for (add in dictated.ingredients) {
                val name = add.product.trim()
                if (name.isEmpty()) continue
                out += voiceRow(nextId++, name, add.quantity)
                names += name
            }

            for (frag in dictated.unrecognized) {
                for (fallback in AiMenuIngredients.splitIngredients(frag)) {
                    out += fallback.copy(id = nextId++)
                    names += null
                }
            }
        }

        if (out.isEmpty()) {
            return AiMenuIngredients.splitIngredients(cleaned)
        }
        return out
    }

    /**
     * Próbuje dopasować każdą pozycję wyłącznie z lokalnych baz (Room, słownik `strictMatcher`, polska baza OFF, baza referencyjna).
     * Jednoznaczne mocne dopasowanie od razu podpina produkt i przelicza gramaturę; przy remisie zostawia kandydatów do wyboru 1 kliknięciem.
     */
    suspend fun matchAll(
        items: List<EditableMenuIngredient>,
        catalog: ProductCatalog,
        exclusions: List<FoodExclusion> = emptyList()
    ): List<EditableMenuIngredient> {
        if (items.isEmpty()) return items
        val localProducts = runCatching { catalog.all() }.getOrDefault(emptyList())
        return items.map { row ->
            if (row.product != null || row.rawText.isBlank()) return@map row
            val unit = QuantityParser.parse(row.rawText).pieceUnit
            val query = queryFor(row.rawText, unit)
            if (query.isBlank()) return@map row
            val outcome = if (unit == PieceUnit.CAN) matchCanned(query, localProducts, catalog, exclusions)
                else matchOne(query, localProducts, catalog, exclusions)
            when (outcome) {
                is MatchOutcome.Matched -> row.copy(
                    product = outcome.product,
                    gramsText = resolveGramsText(row.rawText, row.gramsText, outcome.product, query),
                    localCandidates = emptyList()
                )
                is MatchOutcome.Candidates -> row.copy(
                    product = null,
                    localCandidates = outcome.options.take(MAX_CANDIDATES)
                )
                MatchOutcome.None -> row.copy(localCandidates = emptyList())
            }
        }
    }

    /**
     * Zapytanie do wyszukiwania dla wiersza: bez liczby i słowa-jednostki („3 ząbki czosnku” → „czosnku”); przy puszce z dopiskiem stanu
     * „z puszki” (rozpoznawacz traktuje go jako stan produktu, więc konserwa wygrywa z surowym warzywem).
     */
    private fun queryFor(rawText: String, unit: PieceUnit?): String {
        val base = AiMenuIngredients.searchQueryFor(rawText)
        if (unit == null || unit == PieceUnit.PIECE) return base
        val name = base.replaceFirst(leadingUnitWord, "").trim().ifEmpty { base }
        return if (unit == PieceUnit.CAN && !Regex("""(?i)pusz|konserw""").containsMatchIn(name)) "$name z puszki" else name
    }

    /**
     * Dopasowanie dla „N puszek X”: najpierw produkt konserwowy („X z puszki”); gdy go nie ma, zwykłe dopasowanie, ale produkt
     * niekonserwowy (np. surowy pomidor) jest tylko kandydatem do wyboru, nigdy dopasowaniem automatycznym.
     */
    private suspend fun matchCanned(
        cannedQuery: String,
        localProducts: List<ProductData>,
        catalog: ProductCatalog,
        exclusions: List<FoodExclusion>
    ): MatchOutcome {
        val canned = matchOne(cannedQuery, localProducts, catalog, exclusions)
        if (canned != MatchOutcome.None) return canned
        val plainQuery = cannedQuery.removeSuffix(" z puszki").trim()
        return when (val plain = matchOne(plainQuery, localProducts, catalog, exclusions)) {
            is MatchOutcome.Matched ->
                if (AssumedCulinaryMeasures.isCanned(plain.product)) plain else MatchOutcome.Candidates(listOf(plain.product))
            else -> plain
        }
    }

    /**
     * Przelicza wypowiedzianą ilość (g, ml, miary domowe, sztuki, kromki/plastry, ząbki, puszki…) na gramy dla wybranego produktu.
     * Jednostki inne niż zwykła sztuka liczy [MeasureResolver]; gdy nie zna ich wagi, pole zostaje PUSTE (zapis wymaga wpisania gramów) —
     * nigdy waga sztuki w zastępstwie (ząbek ≠ główka czosnku, puszka ≠ świeży pomidor).
     */
    fun resolveGramsText(
        rawText: String,
        currentGramsText: String,
        product: ProductData,
        query: String = AiMenuIngredients.searchQueryFor(rawText)
    ): String {
        val parsed = QuantityParser.parse(rawText)
        parsed.grams?.let { g ->
            if (g > 0.0) return AiMenuIngredients.formatGrams(g)
        }
        if (parsed.ml != null || parsed.house != null) {
            val resolved = MeasureResolver.resolve(rawText, product, query)
            if (resolved is MeasureOutcome.Grams && resolved.grams > 0.0) {
                return AiMenuIngredients.formatGrams(resolved.grams)
            }
        }
        val unit = parsed.pieceUnit
        if (parsed.pieces != null && unit != null && unit != PieceUnit.PIECE) {
            val resolved = MeasureResolver.resolve(rawText, product, query)
            return if (resolved is MeasureOutcome.Grams && resolved.grams > 0.0) AiMenuIngredients.formatGrams(resolved.grams) else ""
        }
        parsed.pieces?.let { count ->
            if (count > 0.0) {
                val perPiece = product.pieceWeightG?.takeIf { !AssumedCulinaryMeasures.isImplausibleStoredPieceWeight(product) }
                    ?: AssumedCulinaryMeasures.pieceWeight(product)?.grams
                if (perPiece != null && perPiece > 0.0) {
                    return AiMenuIngredients.formatGrams(count * perPiece)
                }
            }
        }
        return currentGramsText.ifBlank { AiMenuIngredients.extractGramsHint(rawText) }
    }

    /** Zwięzła polska etykieta źródła produktu widoczna na karcie w edytorze Diety. */
    fun sourceLabel(product: ProductData): String =
        if (product.id == 0L && product.source == ProductSource.OFF) "polska baza OFF"
        else ProductSource.label(product.source)

    /** Sprawdza, czy produkt dopasowuje WSZYSTKIE słowa kluczowe zapytania (bez tolerowania brakujących słów). */
    internal fun isStrongLocalMatch(query: String, product: ProductData): Boolean {
        if (product.source == ProductSource.AI_ESTIMATE) return false
        return ProductSearch.search(query, listOf(product), limit = 1, strict = true).isNotEmpty()
    }

    private suspend fun matchOne(
        rawQuery: String,
        localProducts: List<ProductData>,
        catalog: ProductCatalog,
        exclusions: List<FoodExclusion>
    ): MatchOutcome {
        val query = IngredientDictation.lookupName(rawQuery).trim()
        if (query.isEmpty()) return MatchOutcome.None
        if (ExclusionFilter.matchName(query, exclusions) != null) return MatchOutcome.None

        val localAllowed = localProducts.filter {
            it.source != ProductSource.AI_ESTIMATE && ExclusionFilter.matchProduct(it, exclusions) == null
        }
        val roomAmbiguous = mutableListOf<ProductData>()
        val sharedOptions = mutableListOf<ProductData>()
        val communityAmbiguous = mutableListOf<ProductData>()
        val referenceAmbiguous = mutableListOf<ProductData>()
        val fallbackCandidates = mutableListOf<ProductData>()
        var communityCache: List<ProductData>? = null

        suspend fun loadCommunity(): List<ProductData> {
            communityCache?.let { return it }
            val loaded = runCatching { catalog.searchCommunity(query) }
                .getOrDefault(emptyList())
                .filter { it.source != ProductSource.AI_ESTIMATE && ExclusionFilter.matchProduct(it, exclusions) == null }
            communityCache = loaded
            return loaded
        }

        suspend fun pickBrandedCommunityOverride(explainedBy: List<ProductData>): MatchOutcome? {
            if (explainedBy.isEmpty() || explainedBy.any { !it.brand.isNullOrBlank() }) return null
            val community = loadCommunity()
            val branded = community.filter { cand ->
                isStrongLocalMatch(query, cand) && BrandMatch.matchesBeyond(query, cand, explainedBy)
            }
            if (branded.isEmpty()) return null
            val ordered = runCatching { catalog.orderByUsage(branded, query) }.getOrDefault(branded)
            return when (val pick = AutoPick.best(query, ordered)) {
                is Pick.One -> MatchOutcome.Matched(pick.product)
                is Pick.Ambiguous -> MatchOutcome.Candidates(dedupe(pick.candidates))
                Pick.None -> if (ordered.size == 1) MatchOutcome.Matched(ordered.first()) else MatchOutcome.Candidates(dedupe(ordered))
            }
        }

        // 1. Lokalna baza użytkownika (Room: własne, etykiety, zapisane OFF, lokalne USDA)
        when (val res = ProductResolver.resolve(query, localAllowed, exclusions)) {
            is Resolution.Excluded -> return MatchOutcome.None
            is Resolution.Resolved -> {
                val p = res.product
                if (isStrongLocalMatch(query, p)) {
                    pickBrandedCommunityOverride(listOf(p))?.let { return it }
                    return MatchOutcome.Matched(p)
                } else {
                    fallbackCandidates += p
                }
            }
            is Resolution.Ambiguous -> {
                val strong = res.candidates.filter { isStrongLocalMatch(query, it) }
                when {
                    strong.size == 1 -> {
                        pickBrandedCommunityOverride(listOf(strong.first()))?.let { return it }
                        return MatchOutcome.Matched(strong.first())
                    }
                    strong.size > 1 -> roomAmbiguous += strong
                    else -> fallbackCandidates += res.candidates
                }
            }
            Resolution.Unknown -> Unit
        }

        // 2. Wspólny lokalny rozstrzygacz (słownik `ingredient_dict.tsv` + rozpoznawacz + „Moje domyślne”)
        // Sprawdzany PRZED szumem z OFF PL dla niebrandowanych produktów świeżych („banan”, „jajka”, „mleka”);
        // jeśli zapytanie podaje dodatkową markę (np. „serek wiejski piątnica”), `pickBrandedCommunityOverride` oddaje pierwszeństwo OFF PL.
        when (val shared = runCatching { catalog.resolveShared(query) }.getOrDefault(SharedResolution.Unknown)) {
            is SharedResolution.Excluded -> return MatchOutcome.None
            is SharedResolution.Sure -> {
                val p = shared.product
                val acceptedNote = shared.note == null || shared.note == "twoje domyślne"
                if (!shared.isDefault && acceptedNote && p.source != ProductSource.AI_ESTIMATE &&
                    ExclusionFilter.matchProduct(p, exclusions) == null
                ) {
                    pickBrandedCommunityOverride(listOf(p))?.let { return it }
                    return MatchOutcome.Matched(p)
                } else if (p.source != ProductSource.AI_ESTIMATE && ExclusionFilter.matchProduct(p, exclusions) == null) {
                    fallbackCandidates += p
                }
            }
            is SharedResolution.Choose -> {
                val allowed = shared.options.filter {
                    it.source != ProductSource.AI_ESTIMATE && ExclusionFilter.matchProduct(it, exclusions) == null
                }
                if (allowed.isNotEmpty()) {
                    pickBrandedCommunityOverride(allowed)?.let { return it }
                    sharedOptions += allowed
                }
            }
            SharedResolution.Unknown -> Unit
        }

        // Jeśli Room ma konkretne rozbieżne produkty użytkownika (np. „Grzyby suszone Mun” vs „Shiitake”), nie nadpisujemy ich szumem z OFF
        if (roomAmbiguous.isNotEmpty()) return MatchOutcome.Candidates(dedupe(roomAmbiguous))
        // Jeśli słownik wskazał czyste warianty produktu (np. „mleka” → 3,2% / 2% / 0,5%), zwracamy je jako kandydatów bez mieszania z OFF
        if (sharedOptions.isNotEmpty()) return MatchOutcome.Candidates(dedupe(sharedOptions))

        // 3. Lokalna baza referencyjna (USDA / Matvaretabellen / CIQUAL) — dla niebrandowanych produktów świeżych spoza słownika;
        // jeśli zapytanie podaje markę (np. „serek wiejski piątnica”), `pickBrandedCommunityOverride` oddaje pierwszeństwo OFF PL.
        val reference = runCatching { catalog.searchReference(query, limit = 8) }
            .getOrDefault(emptyList())
            .filter { it.source != ProductSource.AI_ESTIMATE && ExclusionFilter.matchProduct(it, exclusions) == null }
        val strongReference = reference.filter { isStrongLocalMatch(query, it) }
        if (strongReference.isNotEmpty()) {
            val ordered = runCatching { catalog.orderByUsage(strongReference, query) }.getOrDefault(strongReference)
            when (val pick = AutoPick.best(query, ordered)) {
                is Pick.One -> {
                    pickBrandedCommunityOverride(listOf(pick.product))?.let { return it }
                    return MatchOutcome.Matched(pick.product)
                }
                is Pick.Ambiguous -> {
                    pickBrandedCommunityOverride(pick.candidates)?.let { return it }
                    referenceAmbiguous += pick.candidates
                }
                Pick.None -> {
                    if (ordered.size == 1) {
                        pickBrandedCommunityOverride(ordered)?.let { return it }
                        return MatchOutcome.Matched(ordered.first())
                    }
                    pickBrandedCommunityOverride(ordered)?.let { return it }
                    referenceAmbiguous += ordered
                }
            }
        }
        if (referenceAmbiguous.isNotEmpty()) return MatchOutcome.Candidates(dedupe(referenceAmbiguous))

        // 4. Lokalna polska baza społeczności OFF (SQLite offline) — dla produktów markowych i polskich produktów paczkowanych
        val community = loadCommunity()
        val strongCommunity = community.filter { isStrongLocalMatch(query, it) }
        if (strongCommunity.isNotEmpty()) {
            val ordered = runCatching { catalog.orderByUsage(strongCommunity, query) }.getOrDefault(strongCommunity)
            when (val pick = AutoPick.best(query, ordered)) {
                is Pick.One -> return MatchOutcome.Matched(pick.product)
                is Pick.Ambiguous -> communityAmbiguous += pick.candidates
                Pick.None -> {
                    if (ordered.size == 1) return MatchOutcome.Matched(ordered.first())
                    communityAmbiguous += ordered
                }
            }
        }

        // 5. Najlepsza lista kandydatów do wyboru 1 stuknięciem (bez zgadywania)
        val bestCandidates = when {
            referenceAmbiguous.isNotEmpty() -> referenceAmbiguous
            communityAmbiguous.isNotEmpty() -> communityAmbiguous
            else -> fallbackCandidates
        }
        val unique = dedupe(bestCandidates)
        return if (unique.isNotEmpty()) MatchOutcome.Candidates(unique) else MatchOutcome.None
    }

    private fun dedupe(products: List<ProductData>): List<ProductData> {
        val seen = HashSet<String>()
        val out = mutableListOf<ProductData>()
        for (p in products) {
            val key = "${p.barcode.orEmpty()}|${p.id}|${p.name.lowercase()}|${p.brand?.lowercase().orEmpty()}"
            if (seen.add(key)) out += p
            if (out.size >= MAX_CANDIDATES) break
        }
        return out
    }
}
