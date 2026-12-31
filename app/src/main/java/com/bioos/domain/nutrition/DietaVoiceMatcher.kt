package com.bioos.domain.nutrition

import com.bioos.domain.dishes.QuantityParser
import com.bioos.domain.ingredients.PieceUnit
import com.bioos.domain.kitchen.AssumedCulinaryMeasures
import com.bioos.domain.kitchen.DictatedIngredient
import com.bioos.domain.kitchen.ExclusionFilter
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.products.DietProductConflict
import com.bioos.domain.products.checkedDietRecord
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
import com.bioos.domain.products.Qualifiers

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
        """(?i)^\s*(?:dodaj[ęe]?|zjad[łl](?:em|am)|wypi[łl](?:em|am)|dorzu[ćc]|wlej|we[źz]|poprosz[ęe])\s+(?:(?:do\s+)?diety\s+)?(?:jeszcze\s+)?"""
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
    private const val scopeConflict = "Podaj osobno ilość każdego produktu do dodania. Zamianę potwierdź oddzielnie."
    private const val nameConflict = "Rozpoznano tylko ilość. Podaj nazwę produktu albo wybierz go z bazy."
    private const val amountConflict = "Sprawdź polecenie i podaj jedną dodatnią ilość dla składnika."
    private const val percentConflict = "Podaj jeden wariant procentowy. Część dziesiętną oddziel przecinkiem."
    private val itemSeparator = IngredientDictation.listSeparator
    /** „…, nie, jednak 150 g” / „a nie, jednak” — jedna zbitka korekty (przecinek w środku nie może jej rozerwać). */
    private val correctionWithComma = Regex("""(?i)(?:,\s*)?(?<![\p{L}\d])(?:a\s+)?nie\s*,\s*jednak(?![\p{L}\d])""")
    /** Ilość z jednostką („200 g”, „15 ml”, „dwieście gramów”) — element łańcucha z ilością na końcu pozycji. */
    private val unitAmount = Regex("""(?i)(?<![\p{L}\d])$inlineNum\s*$inlineUnit(?![\p{L}\d])""")
    /** Słowo-jednostka na początku zapytania („ząbki czosnku” → „czosnku”, „puszka pomidorów” → „pomidorów”). */
    private val leadingUnitWord = Regex("""(?i)^$inlineUnit(?![\p{L}\d])\s*""")

    private sealed class MatchOutcome {
        data class Matched(val product: ProductData) : MatchOutcome()
        data class Candidates(val options: List<ProductData>, val warning: String? = null) : MatchOutcome()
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
            if (IngredientDictation.linksPercentages(left, right)) continue
            if (IngredientDictation.continuesExclusion(left, right) || isInstrumentalPairAfterPreposition(left, right)) continue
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
        val trimmed = IngredientDictation.normalizeFractions(segment).trim()
        if (trimmed.isEmpty()) return emptyList()
        if (IngredientDictation.singleTrailingMeasure(trimmed)) return listOf(trimmed)
        val matches = inlineAmountSplit.findAll(trimmed).toList()
        if (matches.isEmpty()) return listOf(trimmed)

        val out = mutableListOf<String>()
        var start = 0
        for (m in matches) {
            if (com.bioos.domain.kitchen.SpokenAmounts.inBlend(trimmed.substring(m.range.last + 1))) continue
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
    private fun voiceRow(id: Int, entry: DictatedIngredient): EditableMenuIngredient {
        val name = entry.name
        val amount = entry.amount
        val q = amount.quantity
        val correction = when {
            amount.missingUnitFor != null -> AmountCorrection.NEEDS_UNIT
            amount.corrected -> AmountCorrection.APPLIED
            else -> AmountCorrection.NONE
        }
        val rawText = when {
            amount.missingUnitFor != null -> "${amount.missingUnitFor} $name"
            q.grams != null -> "${AiMenuIngredients.formatGrams(q.grams)} g $name"
            !q.measure.isNullOrBlank() -> "${q.measure.trim()} $name"
            q.pieces != null -> "${q.pieces.toBigDecimal().stripTrailingZeros().toPlainString()} $name"
            else -> name
        }
        val grams = q.grams?.let(AiMenuIngredients::formatGrams)
            ?: when {
                amount.corrected || amount.missingUnitFor != null -> ""
                q.pieces == null && q.measure.isNullOrBlank() &&
                    com.bioos.domain.kitchen.Seasonings.isSeasoning(name) -> ""
                else -> AiMenuIngredients.extractGramsHint(rawText)
            }
        return EditableMenuIngredient(id, rawText, grams, correction = correction)
    }

    /** Granice zachowujemy podczas dzielenia, zanim znikną przecinki, spójniki i nowe wiersze.
     * Indeks wskazuje wiersz z miarą dołączony bez separatora do poprzedniego wiersza.
     */
    internal data class SpeechLayout(
        val rows: List<EditableMenuIngredient>,
        val attached: Set<Int>
    )

    internal fun speechLayout(spoken: String): SpeechLayout {
        val attached = mutableSetOf<Int>()
        val rows = parseVoiceItems(IngredientDictation.speechInput(spoken), attached)
        return SpeechLayout(rows, attached)
    }

    fun parseSpeechResult(spoken: String): List<EditableMenuIngredient> = speechLayout(spoken).rows

    suspend fun matchSpeechResult(
        spoken: String,
        catalog: ProductCatalog,
        exclusions: List<FoodExclusion> = emptyList(),
        items: List<EditableMenuIngredient>? = null
    ): List<EditableMenuIngredient> {
        val layout = speechLayout(spoken)
        val rows = matchAll(items ?: layout.rows, catalog, exclusions)
        if (layout.attached.isEmpty()) return rows
        val reviewed = rows.toMutableList()
        val position = rows.indices.associateBy { rows[it].id }
        for (boundary in layout.attached) {
            val prefix = layout.rows[boundary - 1]
            val target = layout.rows.getOrNull(boundary) ?: continue
            val index = position[target.id] ?: continue
            val next = rows[index]
            // Identyfikator nie zmienia się po usunięciu poprzedniego wiersza lub zmianie opisu.
            val left = position[prefix.id]
            val lead = left?.let(rows::get)?.takeIf { it.rawText == prefix.rawText }
            val query = queryFor(prefix.rawText, QuantityParser.parse(prefix.rawText).pieceUnit)
            val known = lead?.product
            if (known != null && isIndependentIngredient(query, known)) continue
            // Brak pewności dotyczy tylko sąsiadujących części tej samej wypowiedzi.
            // Nie odtwarzamy utraconego słowa ani nie przyjmujemy negacji.
            if (left != null && known != null) reviewed[left] = rows[left].requireScopeChoice()
            reviewed[index] = next.requireScopeChoice()
        }
        return reviewed
    }

    private fun isIndependentIngredient(query: String, product: ProductData): Boolean {
        val words = PolishText.originalTokens(query)
        val brand = PolishText.originalTokens(product.brand.orEmpty())
        if (words.isEmpty() || words.all { word -> brand.any { ProductSearch.sameWord(word, it) } }) return false
        // Samo trafienie fragmentu nazwy lub marki nie wyznacza granicy składnika.
        return (listOfNotNull(product.name, product.polishLabel) + product.aliases).any { label ->
            val full = PolishText.originalTokens(label)
            val plain = full.filterNot { it in brand }
            listOf(full, plain).any { name ->
                name.size == words.size && words.indices.all { ProductSearch.sameWord(words[it], name[it]) }
            }
        }
    }

    fun parseVoiceItems(spoken: String): List<EditableMenuIngredient> = parseVoiceItems(spoken, null)

    private fun parseVoiceItems(spoken: String, attached: MutableSet<Int>?): List<EditableMenuIngredient> {
        // poprawka bez przecinków („200 g ryżu nie jednak 150 g”, „… jednak 150 g”) → „…, a nie jednak 150 g”: ta sama reguła co w Kuchni
        val cleaned = normalizeMixedHalf(IngredientDictation.canonicalCorrections(spoken.trim().replaceFirst(leadingVoiceVerb, "").trim()))
            .replace(correctionWithComma, ", nie jednak").trim().trimStart(',').trim()
        if (cleaned.isEmpty()) return emptyList()
        if (IngredientDictation.unclearScope(cleaned)) {
            return listOf(EditableMenuIngredient(1, spoken.trim(), conflict = scopeConflict))
        }

        val rawSegments = cleaned
            .split(itemSeparator)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { IngredientDictation.withoutCookingInstructions(it) }
            .flatMap { if (IngredientDictation.invalidExpression(it)) listOf(it) else splitConjunctions(it) }
            .map { it.replaceFirst(leadingVoiceVerb, "").trim() }
            .filter { it.isNotEmpty() }
            .flatMap { clause ->
                val segments = if (IngredientDictation.isAmountCorrection(clause) ||
                    IngredientDictation.hasPercentChoice(clause) || IngredientDictation.invalidExpression(clause))
                    listOf(clause)
                else splitTrailingAmountChain(clause) ?: splitInlineQuantities(clause)
                segments.mapIndexedNotNull { index, text ->
                    val part = text.replaceFirst(leadingVoiceVerb, "").trim()
                    if (part.isEmpty()) null else part to (index > 0 && unitAmount.matchesAt(part, 0))
                }
            }

        val out = mutableListOf<EditableMenuIngredient>()
        var last: DictatedIngredient? = null
        var nextId = 1

        for ((seg, joined) in rawSegments) {
            if (joined && out.isNotEmpty()) attached?.add(out.size)
            if (IngredientDictation.isAmountOnly(seg)) {
                out += EditableMenuIngredient(nextId++, seg, conflict = nameConflict)
                last = null
                continue
            }
            if (IngredientDictation.invalidExpression(seg) || IngredientDictation.conflictingAmounts(seg)) {
                out += EditableMenuIngredient(nextId++, seg, conflict = amountConflict)
                last = null
                continue
            }
            if (IngredientDictation.hasPercentChoice(seg)) {
                out += EditableMenuIngredient(nextId++, seg, conflict = percentConflict)
                last = null
                continue
            }
            if (AiMenuIngredients.servingFactor(seg) != null) {
                out += EditableMenuIngredient(nextId++, seg, gramsText = "", correction = AmountCorrection.NEEDS_UNIT)
                last = null
                continue
            }
            val dictated = IngredientDictation.parse(seg, allowBareNames = true)
            // „nie jednak 150 g” / „jednak 150 g” / „poprawka 150 g” jako osobny fragment: poprawia ilość POPRZEDNIEJ pozycji
            dictated.leadingFix?.let { fix ->
                val old = last
                if (old == null) {
                    out += EditableMenuIngredient(nextId++, seg, correction = AmountCorrection.NEEDS_UNIT)
                } else {
                    val updated = old.copy(amount = IngredientDictation.correct(old.amount.spokenUnit, fix))
                    out[out.lastIndex] = voiceRow(out.last().id, updated)
                    last = updated
                }
            }
            for (entry in dictated.entries) {
                if (entry.name.isBlank()) continue
                out += voiceRow(nextId++, entry)
                last = entry
            }

            for (frag in dictated.unrecognized) {
                for (fallback in AiMenuIngredients.splitIngredients(frag)) {
                    out += fallback.copy(id = nextId++)
                    last = null
                }
            }
        }

        if (out.isEmpty() && rawSegments.isEmpty()) return emptyList()
        if (out.isEmpty()) {
            return AiMenuIngredients.splitIngredients(cleaned)
        }
        return out
    }

    internal fun needsLabelCheck(description: String, product: ProductData): Boolean =
        Qualifiers.exclusionEvidence(description, product) != Qualifiers.Evidence.CONFIRMED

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
            if (IngredientDictation.unclearScope(row.rawText))
                return@map row.copy(gramsText = "", localCandidates = emptyList(), conflict = scopeConflict)
            if (IngredientDictation.isAmountOnly(row.rawText))
                return@map row.copy(gramsText = "", localCandidates = emptyList(), conflict = nameConflict)
            if (IngredientDictation.invalidExpression(row.rawText) || IngredientDictation.conflictingAmounts(row.rawText))
                return@map row.copy(gramsText = "", conflict = amountConflict)
            if (IngredientDictation.hasPercentChoice(row.rawText)) return@map row.copy(conflict = percentConflict)
            val unit = QuantityParser.parse(row.rawText).pieceUnit
            val query = queryFor(row.rawText, unit)
            if (query.isBlank()) return@map row
            val extras = conjunctionRegex.findAll(query).any { link ->
                val base = query.substring(0, link.range.first)
                PolishText.tokens(base).any { it == "z" || it == "ze" } &&
                    isInstrumentalPairAfterPreposition(base, query.substring(link.range.last + 1))
            }
            if (extras && unit != null) {
                return@map row.copy(product = null, localCandidates = emptyList(),
                    conflict = "Podaj ilość każdego dodatku osobno albo wybierz gotowy produkt z bazy.")
            }
            ExclusionFilter.matchName(query, exclusions)?.let {
                return@map row.copy(product = null, localCandidates = emptyList(), conflict = ExclusionFilter.warning(it))
            }
            val outcome = if (unit == PieceUnit.CAN) matchCanned(query, localProducts, catalog, exclusions)
                else matchOne(query, localProducts, catalog, exclusions)
            val missing = "Sprawdź wykluczenia na etykiecie. Jeśli chodzi o osobny składnik, podaj jego ilość."
            val hasExclusions = PolishText.tokens(query).any { it == "bez" || it == "without" }
            when (outcome) {
                is MatchOutcome.Matched -> {
                    val existing = try {
                        outcome.product.checkedDietRecord(catalog.existingForDiet(outcome.product))
                    } catch (conflict: DietProductConflict) {
                        return@map row.copy(product = null, localCandidates = emptyList(), conflict = conflict.message)
                    }
                    // Zachowaj referencję słownikową, i odrębne ID rekordu użytego do obliczeń.
                    val product = existing?.copy(id = outcome.product.id) ?: outcome.product
                    if (needsLabelCheck(query, product))
                        row.copy(conflict = missing)
                    else if (ExclusionFilter.matchProduct(product, exclusions) != null)
                        row.copy(conflict = ExclusionFilter.warning(requireNotNull(ExclusionFilter.matchProduct(product, exclusions))))
                    else row.copy(product = product, gramsText = resolveGramsText(row, product, query),
                        localCandidates = emptyList(), conflict = null, previewCatalogId = existing?.id?.takeIf { product.id == 0L })
                        .let { if (it.needsScopeConfirmation) it.requireScopeChoice() else it }
                }
                is MatchOutcome.Candidates -> row.copy(
                    product = null,
                    localCandidates = outcome.options.take(MAX_CANDIDATES),
                    conflict = outcome.warning ?: if (hasExclusions && outcome.options.any {
                            Qualifiers.exclusionEvidence(query, it) == Qualifiers.Evidence.UNVERIFIED
                        }) missing else row.conflict
                )
                MatchOutcome.None -> row.copy(localCandidates = emptyList(), conflict = if (hasExclusions) missing else row.conflict)
            }
        }
    }

    /**
     * Zapytanie do wyszukiwania dla wiersza: bez liczby i słowa-jednostki („3 ząbki czosnku” → „czosnku”); przy puszce z dopiskiem stanu
     * „z puszki” (rozpoznawacz traktuje go jako stan produktu, więc konserwa wygrywa z surowym warzywem).
     */
    private fun queryFor(rawText: String, unit: PieceUnit?): String {
        val base = AiMenuIngredients.searchQueryFor(rawText)
        if (unit == null || unit == PieceUnit.PIECE) {
            val parsed = com.bioos.domain.kitchen.ProductPhrase.split(base)
            return if (parsed.eggSize != null) parsed.name else base
        }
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
        row: EditableMenuIngredient, product: ProductData,
        query: String = AiMenuIngredients.searchQueryFor(row.rawText)
    ): String {
        if (row.manualGrams) return row.gramsText
        if (row.needsUnitConfirmation || IngredientDictation.unclearScope(row.rawText)) return ""
        // W starszych wierszach różnica względem jawnych gramów też wskazuje na edycję.
        val explicit = QuantityParser.parse(row.rawText).grams
        if (explicit != null && row.parsedGrams != null && row.parsedGrams != explicit) return row.gramsText
        return resolveGramsText(row.rawText, row.gramsText, product, query,
            allowHint = row.correction == AmountCorrection.NONE, allowPieceEstimate = false)
    }

    fun resolveGramsText(
        rawText: String,
        currentGramsText: String,
        product: ProductData,
        query: String = AiMenuIngredients.searchQueryFor(rawText),
        allowHint: Boolean = true,
        // Pomocnicza podpowiedź nie jest potwierdzeniem wagi w wierszu wybranym do zapisu.
        allowPieceEstimate: Boolean = true
    ): String {
        if (AiMenuIngredients.servingFactor(rawText) != null ||
            IngredientDictation.unclearScope(rawText) || IngredientDictation.invalidExpression(rawText) ||
            IngredientDictation.conflictingAmounts(rawText)) return ""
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
                val size = com.bioos.domain.kitchen.ProductPhrase.split(rawText).eggSize
                val perPiece = size?.grams?.takeIf { product.name.contains("egg", true) || product.name.contains("jaj", true) }
                    ?: product.pieceWeightG?.takeIf { !AssumedCulinaryMeasures.isImplausibleStoredPieceWeight(product) }
                    ?: AssumedCulinaryMeasures.pieceWeight(product)?.takeIf { allowPieceEstimate || it.standardSize }?.grams
                if (perPiece != null && perPiece > 0.0) {
                    return AiMenuIngredients.formatGrams(count * perPiece)
                }
            }
        }
        if (com.bioos.domain.kitchen.Seasonings.isSeasoning(query) ||
            com.bioos.domain.kitchen.Seasonings.isSeasoning(product.name) ||
            com.bioos.domain.kitchen.Seasonings.isSeasoning(product.displayName)) return ""
        // Zmiana produktu nie przenosi poprzedniej masy. Wartość ręczną
        // zachowuje przeciążenie przyjmujące cały wiersz.
        return if (allowHint && parsed.pieces == null && parsed.ml == null && parsed.house == null &&
            currentGramsText.isNotBlank() && currentGramsText == AiMenuIngredients.extractGramsHint(rawText))
            currentGramsText else ""
    }

    /** Zwięzła polska etykieta źródła produktu widoczna na karcie w edytorze Diety. */
    fun sourceLabel(product: ProductData): String =
        if (product.id == 0L && product.source == ProductSource.OFF) "polska baza OFF"
        else ProductSource.label(product.source)

    /** Wynik wyszukiwania z literówką może być podpowiedzią, ale nie dowodem tożsamości. */
    internal fun isStrongLocalMatch(query: String, product: ProductData): Boolean =
        product.source != ProductSource.AI_ESTIMATE && ProductSearch.identifies(query, product)

    private suspend fun matchOne(
        rawQuery: String,
        localProducts: List<ProductData>,
        catalog: ProductCatalog,
        exclusions: List<FoodExclusion>
    ): MatchOutcome {
        val query = IngredientDictation.lookupName(rawQuery).trim()
        if (query.isEmpty()) return MatchOutcome.None
        if (ExclusionFilter.matchName(query, exclusions) != null) return MatchOutcome.None

        val qualifiers = Qualifiers.parse(query)
        val requestedFat = qualifiers.copy(state = null)
        val words = PolishText.tokens(query)
        var excluded: FoodExclusion? = null
        fun allowed(p: ProductData): Boolean {
            if (p.source == ProductSource.AI_ESTIMATE || p.portionBased || !Qualifiers.satisfies(requestedFat, p) ||
                Qualifiers.exclusionEvidence(query, p) == Qualifiers.Evidence.CONTRADICTED) return false
            val rule = ExclusionFilter.matchProduct(p, exclusions) ?: return true
            if (excluded == null && words.isNotEmpty() && (listOf(p.name) + p.aliases).any { name ->
                    val tokens = PolishText.tokens(name)
                    words.all { w -> tokens.any { ProductSearch.sameWord(w, it) } }
                }) excluded = rule
            return false
        }
        fun candidates(options: List<ProductData>) =
            MatchOutcome.Candidates(dedupe(options), excluded?.let(ExclusionFilter::warning))
        val local = localProducts.filter(::allowed)
        fun variantSpecified(p: ProductData) =
            Qualifiers.exclusionEvidence(query, p) == Qualifiers.Evidence.CONFIRMED &&
                (qualifiers.fatPercents.isNotEmpty() || Qualifiers.parse(p.name).fatPercents.isEmpty())
        // Odfiltrowanie niepodanego procentu nie jest dowodem na inny, niewypowiedziany rodzaj.
        val requested = PolishText.tokens(query)
        fun hasHiddenVariant(products: List<ProductData>) = products.any { p ->
            !variantSpecified(p) && isStrongLocalMatch(query, p)
        }
        val hiddenLocal = hasHiddenVariant(local)
        fun statedKind(p: ProductData): Boolean {
            val brand = PolishText.tokens(p.brand.orEmpty())
            return PolishText.tokens(p.name).all { word ->
                word in brand || requested.any { ProductSearch.sameWord(it, word) }
            }
        }
        val suggestions = mutableListOf<ProductData>()
        var communityCache: List<ProductData>? = null
        suspend fun community(): List<ProductData> {
            communityCache?.let { return it }
            val result = runCatching { catalog.searchCommunity(query) }.getOrDefault(emptyList()).filter(::allowed)
            communityCache = result
            return result
        }

        // Jedna ścieżka dla OFF, marki i bazy referencyjnej. Pick.None nie jest zgodą na wybór
        // nawet wtedy, gdy lista wejściowa zawierała dokładnie jeden wynik.
        suspend fun pick(products: List<ProductData>): MatchOutcome? {
            val hidden = hiddenLocal || hasHiddenVariant(products)
            val strong = products.filter { variantSpecified(it) && (!hidden || statedKind(it)) && isStrongLocalMatch(query, it) }
            if (strong.isEmpty()) return null
            val ordered = runCatching { catalog.orderByUsage(strong, query) }.getOrDefault(strong)
            return when (val choice = AutoPick.best(query, ordered)) {
                is Pick.One -> MatchOutcome.Matched(choice.product)
                is Pick.Ambiguous -> candidates(choice.candidates)
                Pick.None -> null
            }
        }

        suspend fun brandedOverride(explainedBy: List<ProductData>): MatchOutcome? {
            if (explainedBy.isEmpty() || explainedBy.any { !it.brand.isNullOrBlank() }) return null
            return pick(community().filter { BrandMatch.matchesBeyond(query, it, explainedBy) })
        }

        // Bufor typowych OFF nie jest preferencją użytkownika. Przy braku procentu
        // nie przesądzamy wariantu na podstawie pojedynczego zapisanego stężenia.
        val automatic = local.filter { it.source != ProductSource.OFF_TYPICAL && variantSpecified(it) && (!hiddenLocal || statedKind(it)) }
        val room = ProductResolver.resolve(query, automatic, exclusions)
        if (room is Resolution.Excluded) return MatchOutcome.None
        if (room is Resolution.Resolved) {
            brandedOverride(listOf(room.product))?.let { return it }
            return MatchOutcome.Matched(room.product)
        }

        val shared = runCatching { catalog.previewShared(query) }.getOrDefault(SharedResolution.Unknown)
        when (shared) {
            is SharedResolution.Excluded -> return MatchOutcome.Candidates(emptyList(), shared.reason)
            is SharedResolution.Sure -> {
                val p = shared.product
                if (allowed(p)) {
                    val accepted = !shared.isDefault && Qualifiers.exclusionEvidence(query, p) == Qualifiers.Evidence.CONFIRMED &&
                        ((shared.note == null && variantSpecified(p) && (!hiddenLocal || statedKind(p))) || shared.note == "twoje domyślne")
                    // Rozpoznawacz potwierdza też lematy i tłumaczenia ze słownika (np. stan jajka).
                    val dictionary = shared.verifiedByIndex && (ProductSource.isReference(p.source) || p.source == ProductSource.OFF_TYPICAL) &&
                        ProductSearch.compatible(query, p)
                    if (accepted && (dictionary || isStrongLocalMatch(query, p))) {
                        brandedOverride(listOf(p))?.let { return it }
                        return MatchOutcome.Matched(p)
                    }
                    suggestions += p
                }
            }
            is SharedResolution.Choose -> {
                val options = shared.options.filter(::allowed)
                brandedOverride(options)?.let { return it }
                if (options.isNotEmpty() && room !is Resolution.Ambiguous && (shared.verifiedByIndex || options.any { isStrongLocalMatch(query, it) })) {
                    return candidates(options)
                }
                suggestions += options
            }
            SharedResolution.Unknown -> Unit
        }
        if (room is Resolution.Ambiguous) return candidates(room.candidates)

        val reference = runCatching { catalog.searchReference(query, limit = 8) }
            .getOrDefault(emptyList()).filter(::allowed)
        when (val ref = pick(reference)) {
            is MatchOutcome.Matched -> return brandedOverride(listOf(ref.product)) ?: ref
            is MatchOutcome.Candidates -> return brandedOverride(ref.options) ?: ref
            else -> Unit
        }
        val off = community()
        pick(off)?.let { return it }

        // Słabsze dopasowania dopiero po sprawdzeniu wszystkich źródeł, wyłącznie do wyboru.
        val near = ProductSearch.search(query, local + reference + off, limit = MAX_CANDIDATES)
        // Zachowaj zgodne produkty procentowe wśród propozycji, nawet gdy zablokowano ich automatyczny wybór.
        val nearProducts = near.map { it.product }
        val unique = dedupe((suggestions + nearProducts).sortedByDescending { isStrongLocalMatch(query, it) })
        return if (unique.isEmpty() && excluded == null) MatchOutcome.None else candidates(unique)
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
