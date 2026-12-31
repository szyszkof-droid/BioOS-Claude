package com.bioos.data.dishes

import com.bioos.domain.dishes.ParsedIngredient
import com.bioos.domain.ingredients.PieceUnit
import com.bioos.domain.dishes.QuantityResolver
import com.bioos.domain.ingredients.ChoiceMemory
import com.bioos.domain.ingredients.Decision
import com.bioos.domain.ingredients.IngredientRecognizer
import com.bioos.domain.ingredients.ProductRefs
import com.bioos.domain.kitchen.ExclusionFilter
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.kitchen.SharedResolver
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource

/**
 * Dopasowanie składników importu przepisu w TRYBIE ŚCISŁYM (część B): [IngredientRecognizer] zamiast drabiny czatu. Zasady:
 *  1. pamięć wyborów użytkownika (ta sama fraza → ten sam produkt, z oznaczeniem „zapamiętany wybór”),
 *  2. rozpoznawacz: PEWNE → produkt przypisany (widoczny, zmiana jednym stuknięciem); DO WYBORU → do 3 kandydatów, BEZ domyślnego; NIEZNANE → bez produktu (szukaj albo pomiń),
 *  3. alternatywy „A lub B” = JEDNA pozycja z obowiązkowym wyborem między kandydatami wszystkich grup (bez domyślnej),
 *  4. stan „z puszki” wynika z ilości w tekście („1 puszka”, „1 (14-oz) can”), gdy fraza go nie podaje,
 *  5. wykluczenia z Profilu egzekwowane w kodzie; żadnego szacunku AI i żadnego szukania w internecie bez kliknięcia użytkownika.
 * Pozycje z katalogu USDA są zapisywane do bazy produktów dopiero przy użyciu ([adopt]); kandydaci mają id = 0, więc formularz adoptuje je po wybraniu.
 */
class StrictIngredientMatcher(
    private val index: suspend () -> IngredientRecognizer.Index,
    private val memory: ChoiceMemory?,
    private val adopt: suspend (ProductData) -> ProductData?,
    private val savedLookup: suspend (source: String, name: String) -> ProductData?,
    private val exclusions: () -> List<FoodExclusion>
) : IngredientMatcher, com.bioos.domain.kitchen.CatalogResolver {
    override fun conflict(product: ProductData) = ExclusionFilter.matchProduct(product, exclusions())
    companion object {
        const val MAX_OPTIONS = 3
        const val COMPOSITE_NOTE = "Uwaga ! — to gotowe danie złożone z kilku składników, nie pojedynczy produkt:"
    }

    override suspend fun match(p: ParsedIngredient): MatchedLine {
        val idx = index()
        val m = if (p.alternatives.isEmpty()) single(idx, p) else withAlternatives(idx, p)
        return withMeta(m, p)
    }

    private fun withMeta(m: MatchedLine, p: ParsedIngredient) = m.copy(
        source = p.sourceFragment, role = p.role, qty = p.qty, phrase = m.phrase ?: p.name,
        measure = p.text?.trim()?.takeIf { it.isNotEmpty() }?.let { if (it.length > RecipeImportService.MAX_MEASURE) it.take(RecipeImportService.MAX_MEASURE).trimEnd() + "…" else it }
    )

    private fun asCandidate(p: ProductData) = if (ProductSource.isReference(p.source)) p.copy(id = 0L) else p

    private fun decide(idx: IngredientRecognizer.Index, p: ParsedIngredient?, phrase: String, en: String?): Decision {
        // stan „z puszki” z ilości (np. „1 puszka”, „1 (14-oz) can”), gdy fraza go nie zawiera
        val canned = p?.qty?.pieceUnit == PieceUnit.CAN && !Regex("puszk|canned|\\bcan\\b", RegexOption.IGNORE_CASE).containsMatchIn(phrase)
        if (canned) for (variant in listOf("$phrase w puszce", "canned $phrase")) idx.decide(variant).let { if (it !is Decision.Unknown) return it }
        val d = idx.decide(phrase)
        if (d is Decision.Unknown && en != null) {
            if (p?.qty?.pieceUnit == PieceUnit.CAN && !Regex("canned", RegexOption.IGNORE_CASE).containsMatchIn(en)) idx.decide("canned $en").let { if (it !is Decision.Unknown) return it }
            return idx.decide(en)
        }
        return d
    }

    private suspend fun rememberedProduct(idx: IngredientRecognizer.Index, phrase: String): ProductData? {
        val ref = memory?.lookup(phrase)?.productRef ?: return null
        return idx.byRef(ref) ?: savedLookup(ProductRefs.source(ref), ProductRefs.key(ref))
    }

    /** Wynik wspólnego rdzenia (import i czat): jedno miejsce na pamięć wyborów, rozpoznawacz, wykluczenia i zapis produktu z katalogu. */
    private sealed class Core {
        data class Remembered(val product: ProductData) : Core()
        /** [typicalNote] = proweniencja rekordu „typowy produkt z OFF” (N produktów, rozrzut) — do pokazania przy składniku; null dla zwykłych produktów. */
        data class Sure(val product: ProductData, val isDefault: Boolean, val typicalNote: String?, val indexedReference: Boolean) : Core()
        data class Choose(val options: List<ProductData>, val note: String? = null) : Core()
        data class Excluded(val reason: String) : Core()
        data class Rejected(val name: String) : Core()
        object Unknown : Core()
    }

    /** Czy fraza prosi o stan przetworzony (nie surowy), a produkt nie ma żadnego stanu albo jest surowy. */
    private fun cookedStateConflict(phrase: String, product: ProductData): Boolean {
        val want = com.bioos.domain.products.Qualifiers.stateIn(com.bioos.domain.ingredients.IngredientRecognizer.Doneness.rewrite(phrase)) ?: return false
        if (want == com.bioos.domain.products.CookState.RAW) return false
        val have = com.bioos.domain.products.Qualifiers.stateOf(product)
        return have == null || have == com.bioos.domain.products.CookState.RAW
    }

    private suspend fun core(
        idx: IngredientRecognizer.Index, phrase: String, p: ParsedIngredient?, en: String?,
        materialize: suspend (ProductData) -> ProductData? = adopt
    ): Core {
        val ex = exclusions()
        ExclusionFilter.matchName(phrase, ex)?.let { return Core.Excluded("${it.kind} · ${it.term}") }
        rememberedProduct(idx, phrase)?.takeIf { p != null || com.bioos.domain.products.ProductSearch.identifies(phrase, it) }?.let { prod ->
            ExclusionFilter.matchProduct(prod, ex)?.let { return Core.Excluded("wykluczenie: ${it.term}") }
            materialize(prod)?.let { return Core.Remembered(it) }
        }
        return when (val d = decide(idx, p, phrase, en)) {
            is Decision.Sure -> {
                ExclusionFilter.matchProduct(d.product, ex)?.let { return Core.Excluded("wykluczenie: ${it.term}") }
                // STAN Z FRAZY JAKO TWARDY WARUNEK: fraza z jawnym stanem przetworzenia (ugotowane, smażone, na twardo…) nie może dać produktu SUROWEGO/bez stanu po cichu
                if (cookedStateConflict(phrase, d.product)) return Core.Unknown
                // złożone danie nie jest dopasowaniem automatycznym ani JEDYNĄ opcją: gdy to jedyny kandydat, wynik to „nieznane” (drabina: internet, szacunek AI z „!”, stan zachowany w nazwie)
                if (com.bioos.domain.products.CompositeGuard.isComposite(phrase, d.product)) return Core.Unknown
                val indexedReference = ProductSource.isReference(d.product.source) || d.product.source == ProductSource.OFF_TYPICAL
                if (p == null && !indexedReference && !com.bioos.domain.products.ProductSearch.identifies(phrase, d.product)) return Core.Unknown
                materialize(d.product)?.let {
                    Core.Sure(it, d.isDefault, d.product.qualityNote.takeIf { d.product.source == ProductSource.OFF_TYPICAL }, indexedReference)
                } ?: Core.Rejected(d.product.name)
            }
            is Decision.Choose -> {
                // złożone danie z bazy społeczności nie jest opcją dla frazy z jednym składnikiem (CompositeGuard); gdy zostały same takie — „nieznane”
                // złożone dania wolno pokazać jako DODATKOWE opcje (z oznaczeniem, na końcu) tylko obok co najmniej jednego zwykłego kandydata; same złożone = „nieznane”
                val noComposite = com.bioos.domain.products.CompositeGuard.filter(phrase, d.options)
                if (noComposite.isEmpty() && d.options.isNotEmpty()) return Core.Unknown
                val composites = d.options.filter { it !in noComposite }
                val pool = noComposite + composites
                val options = pool.filter { ExclusionFilter.matchProduct(it, ex) == null }.take(MAX_OPTIONS).map(::asCandidate)
                val compositeNote = composites.filter { c -> options.any { it.name == c.name } }.takeIf { it.isNotEmpty() }?.let { COMPOSITE_NOTE + " " + it.joinToString { c -> "„${c.name}”" } + "." }
                val note = listOfNotNull(d.note, compositeNote).joinToString(" ").ifBlank { null }
                if (options.isEmpty()) (if (d.options.isNotEmpty() && pool.isEmpty()) Core.Unknown else Core.Excluded("wszystkie pasujące produkty są wykluczone w profilu")) else Core.Choose(options, note)
            }
            Decision.Unknown -> Core.Unknown
        }
    }

    /** Ten sam rozstrzygacz dla czatu Kuchni ([SharedResolver]): fraza → produkt (zapisany w bazie), wybór z kandydatów, wykluczenie albo „nieznane”. */
    override suspend fun resolve(phrase: String) = sharedResult(core(index(), phrase, null, null))

    // Identyfikatory źródeł referencyjnych nie są kluczami Room. Nie adoptujemy nawet zapamiętanego
    // wyboru, bo adopcja istniejącego rekordu potrafi zmienić jego nazwę lub miary.
    override suspend fun preview(phrase: String) =
        sharedResult(core(index(), phrase, null, null) { asCandidate(it) }, preview = true)

    private fun sharedResult(c: Core, preview: Boolean = false): SharedResolution = when (c) {
        is Core.Remembered -> SharedResolution.Sure(c.product, note = "twoje domyślne")
        is Core.Sure -> SharedResolution.Sure(c.product, c.isDefault, c.typicalNote, verifiedByIndex = c.indexedReference)
        is Core.Choose -> SharedResolution.Choose(c.options, c.note, verifiedByIndex = preview)
        is Core.Excluded -> SharedResolution.Excluded(c.reason)
        is Core.Rejected -> SharedResolution.Unknown
        Core.Unknown -> SharedResolution.Unknown
    }

    private suspend fun single(idx: IngredientRecognizer.Index, p: ParsedIngredient): MatchedLine = when (val c = core(idx, p.name, p, p.originalName)) {
        is Core.Remembered -> matched(p, c.product, remembered = true)
        is Core.Sure -> matched(p, c.product, remembered = false, isDefault = c.isDefault, typicalNote = c.typicalNote)
        is Core.Excluded -> MatchedLine(p.name, p.grams, null, LineStatus.EXCLUDED, c.reason, optional = p.optional)
        is Core.Rejected -> MatchedLine(p.name, p.grams, null, LineStatus.UNKNOWN, "dane produktu „${c.name}” są niespójne — wybierz inny", optional = p.optional)
        is Core.Choose -> MatchedLine(p.name, p.grams, null, LineStatus.AMBIGUOUS, listOfNotNull("do wyboru — bez domyślnego produktu", c.note).joinToString(" "), c.options, p.optional)
        Core.Unknown -> rescue(idx, p) ?: MatchedLine(p.name, p.grams, null, LineStatus.UNKNOWN, "nieznany — wyszukaj produkt albo pomiń składnik", optional = p.optional)
    }

    /** Fraza ze słowami spoza produktu: znane rzeczowniki z frazy (ten sam rozpoznawacz) jako „do wyboru” bez domyślnego (nigdy „pewne”); brak trafień = null → „nieznany”. */
    private suspend fun rescue(idx: IngredientRecognizer.Index, p: ParsedIngredient): MatchedLine? {
        if (!com.bioos.domain.kitchen.NoisePhrase.worthRescuing(p.name)) return null
        val ex = exclusions(); val found = LinkedHashMap<String, ProductData>()
        for (term in com.bioos.domain.kitchen.NoisePhrase.candidates(p.name)) {
            val cands = when (val d = idx.decide(term)) { is Decision.Sure -> listOf(d.product); is Decision.Choose -> d.options.take(2); Decision.Unknown -> emptyList() }
            for (c in cands) if (ExclusionFilter.matchProduct(c, ex) == null) found.putIfAbsent(c.name.lowercase(), asCandidate(c))
        }
        if (found.isEmpty()) return null
        return MatchedLine(p.name, p.grams, null, LineStatus.AMBIGUOUS, "w frazie rozpoznano znane produkty — wybierz właściwy (reszta słów to szum)", found.values.take(MAX_OPTIONS), p.optional)
    }

    /** „A lub B”: jedna pozycja, kandydaci ze wszystkich opcji, żaden nie jest domyślny. Opcja bez kandydata nie znika (zostaje jako „brak w bazie”). */
    private suspend fun withAlternatives(idx: IngredientRecognizer.Index, p: ParsedIngredient): MatchedLine {
        val ex = exclusions()
        val phrases = listOf(p.name) + p.alternatives
        val options = ArrayList<ProductData>(); val without = ArrayList<MatchedLine>()
        for ((i, phrase) in phrases.withIndex()) {
            val cands = when (val d = decide(idx, p, phrase, if (i == 0) p.originalName else null)) {
                is Decision.Sure -> listOf(d.product); is Decision.Choose -> d.options; Decision.Unknown -> emptyList()
            }.filter { ExclusionFilter.matchProduct(it, ex) == null }
            if (cands.isEmpty()) { if (i > 0) without += MatchedLine(phrase, p.grams, null, LineStatus.UNKNOWN); continue }
            options += cands.take(MAX_OPTIONS).map(::asCandidate)
        }
        val distinct = options.distinctBy { it.name }.take(MAX_OPTIONS * 2)
        val label = phrases.joinToString(" lub ")
        return if (distinct.isEmpty()) MatchedLine(label, p.grams, null, LineStatus.UNKNOWN, "alternatywy bez produktu w bazie — wyszukaj produkt albo pomiń", optional = p.optional, alternatives = without, phrase = p.name, altGroup = true)
        else MatchedLine(label, p.grams, null, LineStatus.AMBIGUOUS, "wybierz JEDNĄ opcję: $label — bez domyślnej; ilość wspólna dla opcji", distinct, p.optional, alternatives = without, phrase = p.name, altGroup = true)
    }

    private fun matched(p: ParsedIngredient, prod: ProductData, remembered: Boolean, isDefault: Boolean = false, typicalNote: String? = null): MatchedLine {
        val q = p.qty
        val hasMeasure = p.grams == null && p.pieces == null && q.needsProduct
        val noAmount = p.grams == null && p.pieces == null && !hasMeasure
        val status = if (prod.source == ProductSource.AI_ESTIMATE) LineStatus.AI_ESTIMATE else if (!prod.confirmed) LineStatus.UNCONFIRMED else LineStatus.MATCHED
        val tag = if (remembered) "twoje domyślne (zmień w razie potrzeby)" else if (isDefault) "domyślny wybór przyprawy (zwykle czarny/zwykły) !" else typicalNote
        fun line(grams: Double?, st: LineStatus, note: String?) = MatchedLine(p.name, grams, prod, st, listOfNotNull(tag, note).joinToString("; ").ifEmpty { null }, optional = p.optional, remembered = remembered)
        return when {
            noAmount -> line(null, LineStatus.NO_AMOUNT, "brak ilości w tekście — uzupełnij gramy (produkt: ${prod.displayName})")
            p.grams != null -> line(p.grams, status, null)
            // plaster, kromka, ząbek, puszka, garść…: waga TEJ jednostki (MeasureResolver), nigdy waga całej sztuki/opakowania (2 plastry szynki ≠ 2 × 300 g)
            p.pieces != null && q.pieceUnit != null && q.pieceUnit != com.bioos.domain.ingredients.PieceUnit.PIECE ->
                when (val r = com.bioos.domain.kitchen.MeasureResolver.resolveParsed(q, p.text ?: p.sourceFragment ?: p.name, prod, p.name)) {
                    is com.bioos.domain.kitchen.MeasureOutcome.Grams -> line(r.grams, if (r.warn && status == LineStatus.MATCHED) LineStatus.APPROX else status, r.note)
                    is com.bioos.domain.kitchen.MeasureOutcome.Unresolved -> line(null, LineStatus.NO_AMOUNT, r.question)
                }
            p.pieces != null -> prod.pieceWeightG?.takeIf { !com.bioos.domain.kitchen.AssumedCulinaryMeasures.isImplausibleStoredPieceWeight(prod) }?.let { w -> line(w * p.pieces!!, if (status == LineStatus.MATCHED) LineStatus.APPROX else status, "waga sztuki ${"%.0f".format(w)} g z danych produktu") }
                ?: com.bioos.domain.kitchen.AssumedCulinaryMeasures.pieceWeight(prod)?.let { hit ->
                    line(hit.grams * p.pieces!!, if (status == LineStatus.MATCHED) LineStatus.APPROX else status, "przyjęto: ${hit.what} (${"%.0f".format(hit.grams)} g/szt.) !")
                }
                ?: line(null, LineStatus.NO_AMOUNT, "podano sztuki, a nie znam wagi sztuki — wpisz gramy")
            else -> QuantityResolver.gramsWithAssumed(q, prod, p.text ?: p.sourceFragment ?: p.name)?.let { r -> line(r.grams, if (r.warn && status == LineStatus.MATCHED) LineStatus.APPROX else status, r.note) }
                ?: line(null, LineStatus.NO_AMOUNT, "nie znam gęstości produktu — wpisz gramy")
        }
    }
}
