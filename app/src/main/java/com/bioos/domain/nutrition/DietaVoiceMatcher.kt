package com.bioos.domain.nutrition

import com.bioos.domain.dishes.QuantityParser
import com.bioos.domain.ingredients.PieceUnit
import com.bioos.domain.kitchen.AssumedCulinaryMeasures
import com.bioos.domain.kitchen.ExclusionFilter
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.kitchen.MeasureOutcome
import com.bioos.domain.kitchen.MeasureResolver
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
 * Lokalne, wyłącznie offline dopasowanie składników podyktowanych głosem w module Dieta:
 * szuka w bazie użytkownika (Room) → polskiej bazie społeczności OFF (SQLite) → bazie referencyjnej (USDA/Matvaretabellen/CIQUAL).
 * NIGDY nie wywołuje internetu ani AI (`searchOnline` / `estimateAi`).
 */
object DietaVoiceMatcher {
    const val MAX_CANDIDATES = 3

    private val leadingVoiceVerb = Regex(
        """(?i)^\s*(?:dodaj[ęe]?|zjad[łl](?:em|am)|wypi[łl](?:em|am)|dorzu[ćc]|wlej|we[źz]|poprosz[ęe])\s+(?:(?:do\s+)?diety\s+)?"""
    )

    private sealed class MatchOutcome {
        data class Matched(val product: ProductData) : MatchOutcome()
        data class Candidates(val options: List<ProductData>) : MatchOutcome()
        object None : MatchOutcome()
    }

    /**
     * Dzieli wypowiedź głosową na pozycje do edytora składników w Diecie, zachowując podane ilości (g, ml, sztuki, miary).
     */
    fun parseVoiceItems(spoken: String): List<EditableMenuIngredient> {
        val cleaned = spoken.trim().replaceFirst(leadingVoiceVerb, "").trim()
        if (cleaned.isEmpty()) return emptyList()

        val dictated = IngredientDictation.parse(cleaned, allowBareNames = true)
        val out = mutableListOf<EditableMenuIngredient>()
        var nextId = 1

        for (add in dictated.ingredients) {
            val name = add.product.trim()
            if (name.isEmpty()) continue
            val q = add.quantity
            val rawText = when {
                q.grams != null -> "${AiMenuIngredients.formatGrams(q.grams)} g $name"
                !q.measure.isNullOrBlank() -> "${q.measure.trim()} $name"
                q.pieces != null -> "${AiMenuIngredients.formatGrams(q.pieces)} $name"
                else -> name
            }
            val initialGrams = when {
                q.grams != null -> AiMenuIngredients.formatGrams(q.grams)
                else -> AiMenuIngredients.extractGramsHint(rawText)
            }
            out += EditableMenuIngredient(
                id = nextId++,
                rawText = rawText,
                gramsText = initialGrams
            )
        }

        for (frag in dictated.unrecognized) {
            for (fallback in AiMenuIngredients.splitIngredients(frag)) {
                out += fallback.copy(id = nextId++)
            }
        }

        if (out.isEmpty()) {
            return AiMenuIngredients.splitIngredients(cleaned)
        }
        return out
    }

    /**
     * Próbuje dopasować każdą pozycję wyłącznie z lokalnych baz (Room, polska baza OFF, baza referencyjna).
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
            val query = AiMenuIngredients.searchQueryFor(row.rawText)
            if (query.isBlank()) return@map row
            when (val outcome = matchOne(query, localProducts, catalog, exclusions)) {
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
     * Przelicza wypowiedzianą ilość (g, ml, miary domowe, sztuki, kromki/plastry) na gramy dla wybranego produktu.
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
        parsed.pieces?.let { count ->
            if (count > 0.0) {
                val perPiece = when (parsed.pieceUnit) {
                    PieceUnit.SLICE -> {
                        val unitWord = if (PolishText.fold(rawText).contains("plastr") || PolishText.fold(rawText).contains("plaster")) "plaster" else "kromka"
                        AssumedCulinaryMeasures.sliceWeight(product, unitWord)?.grams ?: product.pieceWeightG
                    }
                    else -> product.pieceWeightG ?: AssumedCulinaryMeasures.pieceWeight(product)?.grams
                }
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

        suspend fun pickBrandedCommunityOverride(localMatch: ProductData): MatchOutcome? {
            if (!localMatch.brand.isNullOrBlank()) return null
            val community = loadCommunity()
            val branded = community.filter { cand ->
                isStrongLocalMatch(query, cand) && BrandMatch.matchesBeyond(query, cand, listOf(localMatch))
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
                    pickBrandedCommunityOverride(p)?.let { return it }
                    return MatchOutcome.Matched(p)
                } else {
                    fallbackCandidates += p
                }
            }
            is Resolution.Ambiguous -> {
                val strong = res.candidates.filter { isStrongLocalMatch(query, it) }
                when {
                    strong.size == 1 -> {
                        pickBrandedCommunityOverride(strong.first())?.let { return it }
                        return MatchOutcome.Matched(strong.first())
                    }
                    strong.size > 1 -> return MatchOutcome.Candidates(dedupe(strong))
                    else -> fallbackCandidates += res.candidates
                }
            }
            Resolution.Unknown -> Unit
        }

        // 2. Lokalna polska baza społeczności OFF (SQLite offline)
        val community = loadCommunity()
        val strongCommunity = community.filter { isStrongLocalMatch(query, it) }
        if (strongCommunity.isNotEmpty()) {
            val ordered = runCatching { catalog.orderByUsage(strongCommunity, query) }.getOrDefault(strongCommunity)
            when (val pick = AutoPick.best(query, ordered)) {
                is Pick.One -> return MatchOutcome.Matched(pick.product)
                is Pick.Ambiguous -> return MatchOutcome.Candidates(dedupe(pick.candidates))
                Pick.None -> {
                    return if (ordered.size == 1) MatchOutcome.Matched(ordered.first())
                    else MatchOutcome.Candidates(dedupe(ordered))
                }
            }
        }

        // 3. Wspólny lokalny rozstrzygacz (słownik + Moje domyślne) i lokalna baza referencyjna (USDA/Matvaretabellen/CIQUAL)
        when (val shared = runCatching { catalog.resolveShared(query) }.getOrDefault(SharedResolution.Unknown)) {
            is SharedResolution.Excluded -> return MatchOutcome.None
            is SharedResolution.Sure -> {
                val p = shared.product
                if (!shared.isDefault && shared.note == null && p.source != ProductSource.AI_ESTIMATE &&
                    ExclusionFilter.matchProduct(p, exclusions) == null
                ) {
                    return MatchOutcome.Matched(p)
                } else if (p.source != ProductSource.AI_ESTIMATE && ExclusionFilter.matchProduct(p, exclusions) == null) {
                    fallbackCandidates += p
                }
            }
            is SharedResolution.Choose -> {
                fallbackCandidates += shared.options.filter {
                    it.source != ProductSource.AI_ESTIMATE && ExclusionFilter.matchProduct(it, exclusions) == null
                }
            }
            SharedResolution.Unknown -> Unit
        }

        val reference = runCatching { catalog.searchReference(query, limit = 8) }
            .getOrDefault(emptyList())
            .filter { it.source != ProductSource.AI_ESTIMATE && ExclusionFilter.matchProduct(it, exclusions) == null }
        val strongReference = reference.filter { isStrongLocalMatch(query, it) }
        if (strongReference.isNotEmpty()) {
            val ordered = runCatching { catalog.orderByUsage(strongReference, query) }.getOrDefault(strongReference)
            when (val pick = AutoPick.best(query, ordered)) {
                is Pick.One -> return MatchOutcome.Matched(pick.product)
                is Pick.Ambiguous -> return MatchOutcome.Candidates(dedupe(pick.candidates))
                Pick.None -> {
                    return if (ordered.size == 1) MatchOutcome.Matched(ordered.first())
                    else MatchOutcome.Candidates(dedupe(ordered))
                }
            }
        }

        val uniqueFallback = dedupe(fallbackCandidates)
        return if (uniqueFallback.isNotEmpty()) MatchOutcome.Candidates(uniqueFallback) else MatchOutcome.None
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
