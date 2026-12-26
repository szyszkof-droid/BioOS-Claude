package com.bioos.data.products

import com.bioos.domain.kitchen.AiEstimateOutcome
import com.bioos.domain.kitchen.ExclusionFilter
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.OnlineLookup
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.products.PolishProductDisplay
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSearch
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.SearchTier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Wynik wyszukiwania na pasku wyboru: produkt, skąd pochodzi i ostrzeżenia („do potwierdzenia !”, „szacunek AI !”). */
data class PickerHit(
    val product: ProductData,
    val sourceLabel: String,
    /** ★ „Moje domyślne” dla wpisanej frazy (tylko oznaczenie, nic nie jest wybrane). */
    val isDefault: Boolean = false,
    /** Fraza z zapytania wieloskładnikowego po przecinku (do grupowania wyników na liście); null dla pojedynczego zapytania. */
    val termGroup: String? = null
) {
    val flags: List<String> get() = buildList {
        if (product.source == ProductSource.AI_ESTIMATE) add("szacunek AI !") else if (!product.confirmed) add("do potwierdzenia !")
        com.bioos.domain.products.DataQuality.effectiveQualityNote(product)?.let { add("⚠ $it") }
    }
}

/** Wynik lokalnego rozpoznania dyktowania wielu produktów na pasku wyszukiwania (bez internetu i AI). */
data class DictatedPickerResult(
    val matched: List<ProductData>,
    val remainingQueries: List<String>
)

data class PickerState(
    val open: Boolean = false,
    /** Składnik, któremu zmieniamy produkt („Edytujesz: …”). */
    val targetLabel: String = "",
    val query: String = "",
    val hits: List<PickerHit> = emptyList(),
    /** Ostatnio używane produkty z dziennika/wyborów — pokazywane, dopóki pole wyszukiwania jest puste. */
    val recentHits: List<PickerHit> = emptyList(),
    /** Surowe angielskie pozycje z baz źródłowych (USDA/Matvaretabellen/CIQUAL), ukryte za przyciskiem „Pokaż pozycje angielskie” gdy są polskie wyniki. */
    val extraEnglishHits: List<PickerHit> = emptyList(),
    val showExtraEnglish: Boolean = false,
    val busy: Boolean = false,
    val aiBusy: Boolean = false,
    val message: String? = null,
    /** Zapytanie ma ≥ 2 znaki, a nic nie znaleziono. */
    val noResults: Boolean = false,
    /** Brak wyników i internet wyłączony: pokaż „Szukaj w internecie”. */
    val offerOnline: Boolean = false,
    /** Pytanie o zgodę na szukanie w internecie (przełącznik jeszcze nie włączony). */
    val askOnlineConsent: Boolean = false
)

/**
 * Wspólny pasek wyboru produktu (Zmień produkt w przepisie, daniu, imporcie i szkicu Kuchni). Szuka TAK SAMO jak ekran Produkty i czat: własne, startowe i zapisane
 * produkty ([ProductSearch]), polska baza społeczności, a przy włączonym internecie także Open Food Facts. Nic nie jest podmieniane bez wyboru użytkownika:
 * [pick] zwraca zapisany w bazie produkt (id ≠ 0), a CALLER podstawia go zachowując ilość składnika. Szacunek AI idzie przez istniejące walidowane zapytanie (źródło AI_ESTIMATE, „!”).
 */
class ProductPickerController(
    private val catalog: ProductCatalog,
    private val scope: CoroutineScope,
    private val exclusions: () -> List<FoodExclusion> = { emptyList() }
) {
    private val _state = MutableStateFlow(PickerState())
    val state: StateFlow<PickerState> = _state
    private var searchJob: Job? = null
    private var recentJob: Job? = null

    fun open(targetLabel: String, initialQuery: String = "") {
        _state.value = PickerState(open = true, targetLabel = targetLabel)
        recentJob?.cancel()
        recentJob = scope.launch { loadRecent() }
        setQuery(initialQuery)
    }

    fun openOnline(targetLabel: String, query: String) {
        searchJob?.cancel()
        _state.value = PickerState(open = true, targetLabel = targetLabel, query = query)
        requestOnline()
    }

    fun requestOnline() {
        searchJob?.cancel()
        searchJob = scope.launch { searchOnline() }
    }

    /** Zamknięcie (X albo wstecz): wraca zwykły widok, nic się nie zmienia. */
    fun close() { searchJob?.cancel(); recentJob?.cancel(); _state.value = PickerState() }

    /** Wczytuje ostatnio używane produkty z lokalnego dziennika/wyborów (posortowane od najnowszego, z filtrem wykluczeń). */
    suspend fun loadRecent(limit: Int = RECENT_LIMIT) {
        val usage = runCatching { catalog.usageForDictation() }.getOrDefault(emptyMap())
        if (usage.isEmpty()) {
            _state.update { if (it.open) it.copy(recentHits = emptyList()) else it }
            return
        }
        val excl = exclusions()
        val allOk = runCatching { catalog.all() }.getOrDefault(emptyList())
            .filter { ExclusionFilter.matchProduct(it, excl) == null }
        val recent = allOk
            .mapNotNull { p -> usage[p.id]?.let { stat -> p to stat } }
            .sortedWith(
                compareByDescending<Pair<ProductData, com.bioos.domain.products.UsageStat>> { it.second.lastMs }
                    .thenByDescending { it.second.count }
                    .thenBy { it.first.displayName.lowercase() }
            )
            .take(limit)
            .map { (p, _) -> PickerHit(p, SearchTier.of(p).label) }
        _state.update { if (it.open) it.copy(recentHits = recent) else it }
    }

    /** Rozwija lub zwija opcjonalną sekcję surowych pozycji angielskich z baz źródłowych. */
    fun toggleExtraEnglish() = _state.update { it.copy(showExtraEnglish = !it.showExtraEnglish) }

    fun setQuery(q: String) {
        _state.update { it.copy(query = q, message = null) }
        searchJob?.cancel()
        val hasTerm = ProductSearch.splitCommaQueries(q).any { it.length >= 2 } || q.trim().length >= 2
        if (!hasTerm) {
            _state.update { it.copy(hits = emptyList(), extraEnglishHits = emptyList(), showExtraEnglish = false, noResults = false, offerOnline = false, busy = false) }
            return
        }
        searchJob = scope.launch { kotlinx.coroutines.delay(300); runSearch(q) }
    }

    /** Wyszukiwanie lokalne + baza PL (+ internet, gdy włączony i nic nie ma). Obsługuje też wiele fraz po przecinku (np. „twaróg, masło, jajko”). Wołane też z testów (bez debounce). */
    suspend fun runSearch(q: String) {
        _state.update { it.copy(busy = true) }
        val excl = exclusions()
        fun ok(p: ProductData) = ExclusionFilter.matchProduct(p, excl) == null
        val allOk = catalog.all().filter(::ok)
        val enabled = catalog.onlineEnabled()
        val rawTerms = ProductSearch.splitCommaQueries(q).filter { it.length >= 2 }
        val terms = if (rawTerms.isNotEmpty()) rawTerms else listOf(q.trim())
        val perTermLimit = if (terms.size > 1) 8 else 20

        val combinedHits = ArrayList<PickerHit>()
        val combinedExtraEnglish = ArrayList<PickerHit>()
        val globalSeenKeys = HashSet<String>()
        val indexBySignature = HashMap<String, Int>()
        val extraSeenKeys = HashSet<String>()
        val extraSeenSignatures = HashSet<String>()
        var message: String? = null

        val groupTerms = terms.size > 1
        fun refSourceLabel(src: String): String = when (src) {
            ProductSource.USDA -> "baza referencyjna (USDA)"
            ProductSource.MATVARE -> "baza referencyjna (Matvaretabellen)"
            ProductSource.CIQUAL -> "baza referencyjna (CIQUAL)"
            else -> "baza referencyjna"
        }

        for (term in terms) {
            if (term.length < 2) continue
            val groupTag = if (groupTerms) term else null
            // kolejność wg użycia (Moje domyślne → ostatnio użyte → najczęstsze) — tylko kolejność, wybiera użytkownik; ★ przy „Moim domyślnym”
            val ranked = ProductSearch.search(term, allOk, perTermLimit)
            val ordered = catalog.orderByUsage(ranked.map { it.product }, term)
            val defRef = catalog.defaultRefFor(term)
            val own = ordered.map { p ->
                PickerHit(p, SearchTier.of(p).label, isDefault = defRef != null && com.bioos.domain.ingredients.ProductRefs.of(p) == defRef, termGroup = groupTag)
            }
            val seenBarcodes = own.mapNotNull { it.product.barcode }.toMutableSet()
            // Tylko potwierdzone własne produkty tłumią dokładne trafienia referencyjne (niepotwierdzony wpis OFF nie blokuje potwierdzonego USDA — N1).
            val confirmedOwnNames = own
                .filter { it.product.confirmed }
                .flatMap { listOf(it.product.name.lowercase(), it.product.displayName.lowercase()) }
                .toMutableSet()

            val referenceAll = catalog.searchReference(term, perTermLimit)
                .filter(::ok)
                .filter { p -> p.name.lowercase() !in confirmedOwnNames && p.displayName.lowercase() !in confirmedOwnNames }
            val (polishRef, rawEnglishRef) = referenceAll.partition { PolishProductDisplay.hasPolishName(it) }
            val community = catalog.searchCommunityAll(term, perTermLimit)
                .filter(::ok)
                .filter { it.barcode == null || seenBarcodes.add(it.barcode!!) }

            val extCombined: List<PickerHit> = if (polishRef.isEmpty()) {
                community.map { PickerHit(it, "polska baza (Open Food Facts)", termGroup = groupTag) }
            } else if (community.isEmpty()) {
                polishRef.map { PickerHit(it, refSourceLabel(it.source), termGroup = groupTag) }
            } else {
                val labelByProduct = java.util.IdentityHashMap<ProductData, String>()
                polishRef.forEach { labelByProduct[it] = refSourceLabel(it.source) }
                community.forEach { labelByProduct[it] = "polska baza (Open Food Facts)" }
                val merged = ProductSearch.search(term, polishRef + community, perTermLimit)
                val mergedSet = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<ProductData, Boolean>())
                val out = ArrayList<PickerHit>(merged.size + 4)
                for (m in merged) {
                    mergedSet.add(m.product)
                    out += PickerHit(m.product, labelByProduct[m.product] ?: "polska baza (Open Food Facts)", termGroup = groupTag)
                }
                for (c in community) {
                    if (out.size >= perTermLimit) break
                    if (mergedSet.add(c)) out += PickerHit(c, "polska baza (Open Food Facts)", termGroup = groupTag)
                }
                out
            }

            var termHits = own + extCombined
            var termExtraEnglish = rawEnglishRef.map { PickerHit(it, refSourceLabel(it.source), termGroup = groupTag) }
            // Gdy nie ma żadnego polskiego wyniku ani z bazy OFF PL, promujemy pozycje angielskie bezpośrednio do wyników.
            if (termHits.isEmpty() && termExtraEnglish.isNotEmpty()) {
                termHits = termExtraEnglish
                termExtraEnglish = emptyList()
            }
            if (termHits.isEmpty() && enabled == true) {
                when (val on = catalog.searchOnline(term)) {
                    is OnlineLookup.Hits -> termHits = on.products.filter(::ok).map { PickerHit(it, "internet (Open Food Facts)", termGroup = groupTag) }
                    is OnlineLookup.RateLimited -> if (message == null) message = "Limit zapytań do internetu — spróbuj za ${on.retryAfterSec} s."
                    is OnlineLookup.Failed -> if (message == null) message = on.message
                    else -> Unit
                }
            }
            for (hit in termHits) {
                val p = hit.product
                val key = "${p.barcode.orEmpty()}|${p.id}|${p.name.lowercase()}|${p.brand?.lowercase().orEmpty()}"
                if (!globalSeenKeys.add(key)) continue
                val sig = dedupSignature(p)
                val existingIdx = indexBySignature[sig]
                if (existingIdx == null) {
                    indexBySignature[sig] = combinedHits.size
                    combinedHits += hit
                } else {
                    val existing = combinedHits[existingIdx]
                    if (hitTrustRank(p) > hitTrustRank(existing.product)) {
                        combinedHits[existingIdx] = hit.copy(isDefault = existing.isDefault || hit.isDefault)
                    }
                }
            }
            for (hit in termExtraEnglish) {
                val p = hit.product
                val key = "${p.barcode.orEmpty()}|${p.id}|${p.name.lowercase()}|${p.brand?.lowercase().orEmpty()}"
                val sig = dedupSignature(p)
                if (key !in globalSeenKeys && sig !in indexBySignature && extraSeenKeys.add(key) && extraSeenSignatures.add(sig)) {
                    combinedExtraEnglish += hit
                }
            }
        }

        // odpowiedź na stare zapytanie nie nadpisuje nowszego
        _state.update {
            if (it.query != q) it else it.copy(
                hits = combinedHits,
                extraEnglishHits = combinedExtraEnglish,
                showExtraEnglish = false,
                busy = false,
                message = message,
                noResults = combinedHits.isEmpty(),
                offerOnline = combinedHits.isEmpty() && enabled != true
            )
        }
    }

    /** „Szukaj w internecie”: przy wyłączonym przełączniku najpierw pytanie o zgodę ([confirmOnline]). */
    suspend fun searchOnline() {
        val initial = _state.value
        val q = initial.query
        if (catalog.onlineEnabled() != true) { _state.update { if (it.query == q && it.open) it.copy(askOnlineConsent = true) else it }; return }
        _state.update { it.copy(busy = true, offerOnline = false) }
        val terms = ProductSearch.splitCommaQueries(q).filter { it.length >= 2 }.ifEmpty { listOf(q) }
        val allHits = ArrayList<PickerHit>()
        var errMsg: String? = null
        val groupTerms = terms.size > 1
        for (term in terms) {
            val groupTag = if (groupTerms) term else null
            when (val on = catalog.searchOnline(term)) {
                is OnlineLookup.Hits -> {
                    allHits += on.products.filter { ExclusionFilter.matchProduct(it, exclusions()) == null }.map { PickerHit(it, "internet (Open Food Facts)", termGroup = groupTag) }
                }
                is OnlineLookup.RateLimited -> if (errMsg == null) errMsg = "Limit zapytań do internetu — spróbuj za ${on.retryAfterSec} s."
                is OnlineLookup.Failed -> if (errMsg == null) errMsg = on.message
                else -> Unit
            }
        }
        val dedupedOnline = ArrayList<PickerHit>(allHits.size)
        val onlineBySig = HashMap<String, Int>()
        for (hit in allHits) {
            val sig = dedupSignature(hit.product)
            val idx = onlineBySig[sig]
            if (idx == null) {
                onlineBySig[sig] = dedupedOnline.size
                dedupedOnline += hit
            } else if (hitTrustRank(hit.product) > hitTrustRank(dedupedOnline[idx].product)) {
                dedupedOnline[idx] = hit
            }
        }
        val sortedOnline = dedupedOnline.sortedBy { com.bioos.domain.products.DataQuality.effectiveQualityNote(it.product) != null }
        fun hitKey(p: ProductData) = "${p.barcode.orEmpty()}|${p.id}|${p.name.lowercase()}|${p.brand?.lowercase().orEmpty()}"
        if (sortedOnline.isNotEmpty()) {
            _state.update { cur ->
                if (!cur.open || cur.query != q) cur else {
                    val seenKeys = cur.hits.map { hitKey(it.product) }.toHashSet()
                    val seenSigs = cur.hits.map { dedupSignature(it.product) }.toHashSet()
                    val added = sortedOnline.filter { h -> seenKeys.add(hitKey(h.product)) && seenSigs.add(dedupSignature(h.product)) }
                    val combined = cur.hits + added
                    val note = if (added.isEmpty() && cur.hits.isNotEmpty()) "Brak dodatkowych produktów w Open Food Facts dla „$q”." else null
                    cur.copy(hits = combined, busy = false, noResults = combined.isEmpty(), message = note)
                }
            }
        } else if (errMsg != null) {
            _state.update { if (!it.open || it.query != q) it else it.copy(busy = false, message = errMsg) }
        } else {
            _state.update { cur ->
                if (!cur.open || cur.query != q) cur else cur.copy(
                    busy = false,
                    noResults = cur.hits.isEmpty(),
                    message = if (cur.hits.isNotEmpty()) "Brak dodatkowych produktów w Open Food Facts dla „$q”." else "Brak produktów w Open Food Facts dla „$q”."
                )
            }
        }
    }

    suspend fun confirmOnline(allow: Boolean) {
        _state.update { it.copy(askOnlineConsent = false) }
        if (allow) { catalog.setOnlineEnabled(true); searchOnline() }
        else if (_state.value.hits.isEmpty()) setQuery(_state.value.query)
    }

    /** Wybór wyniku: zapis w bazie (z bazy PL / internetu jako „do potwierdzenia”) i zwrot produktu; null = nie udało się (komunikat w stanie). */
    suspend fun pick(hit: PickerHit): ProductData? {
        val saved = pickWithoutClosing(hit) ?: return null
        close()
        return saved
    }

    /** Szybki „+” na liście wyników: zapisuje/adoptuje produkt w bazie (id ≠ 0) i zwraca go BEZ zamykania wyszukiwarki, aby można było dobrać kolejne produkty. */
    suspend fun pickWithoutClosing(hit: PickerHit): ProductData? {
        val p = hit.product
        ExclusionFilter.matchProduct(p, exclusions())?.let { _state.update { s -> s.copy(message = ExclusionFilter.message(p.displayName, it)) }; return null }
        val saved = if (p.id != 0L) p else catalog.adopt(p)
        if (saved == null) { _state.update { it.copy(message = "Nie udało się zapisać produktu „${p.name}” — dane są niespójne.") }; return null }
        return saved
    }

    /**
     * Wybór bez natychmiastowego zapisu do „Twoich produktów” (id może pozostać 0 dla baz referencyjnych/OFF PL):
     * sprawdza tylko wykluczenia z Profilu; produkt trafia do bazy dopiero przy faktycznym zapisie wpisu do dziennika.
     */
    fun pickTransient(hit: PickerHit): ProductData? {
        val p = hit.product
        ExclusionFilter.matchProduct(p, exclusions())?.let { _state.update { s -> s.copy(message = ExclusionFilter.message(p.displayName, it)) }; return null }
        return p
    }

    /** Ikona AI: szacunek dla wpisanej nazwy (osobne walidowane zapytanie, zapis ze źródłem AI_ESTIMATE i „!”). Zwraca produkt albo null z komunikatem. */
    suspend fun estimateAi(): ProductData? {
        val name = _state.value.query.trim()
        if (name.length < 2) { _state.update { it.copy(message = "Wpisz nazwę produktu, dla którego mam oszacować wartości.") }; return null }
        _state.update { it.copy(aiBusy = true, message = null) }
        val r = catalog.estimateAi(name)
        _state.update { it.copy(aiBusy = false) }
        return when (r) {
            is AiEstimateOutcome.Estimated -> {
                if (ExclusionFilter.matchProduct(r.product, exclusions()) != null) { _state.update { it.copy(message = "Ten produkt jest na liście wykluczeń z Profilu.") }; null }
                else { close(); r.product }
            }
            is AiEstimateOutcome.Inconsistent -> { _state.update { it.copy(message = "Szacunek AI odrzucony: ${r.reason}.") }; null }
            is AiEstimateOutcome.Failed -> { _state.update { it.copy(message = "Szacunek AI: ${r.message}") }; null }
            AiEstimateOutcome.Unknown -> { _state.update { it.copy(message = "AI nie rozpoznaje tego produktu — dodaj go ręcznie (plus).") }; null }
            AiEstimateOutcome.Off -> { _state.update { it.copy(message = "Szacunek AI jest niedostępny — skonfiguruj dostawcę i model w Ustawieniach.") }; null }
        }
    }

    /** Nowy własny produkt zapisany w „Dodaj jako nowy produkt”: podstawiamy go od razu. */
    fun pickCreated(product: ProductData): ProductData { close(); return product }

    fun showMessage(text: String) = _state.update { it.copy(message = text) }

    /**
     * Rozpoznaje wieloproduktowe dyktowanie głosowe wyłącznie w lokalnych bazach (Room, polska baza OFF, referencyjna — bez internetu i AI).
     * Zwraca jednoznacznie dopasowane produkty (do szybkiego dodania do wybranych) oraz pozostałe frazy do ręcznego wyboru.
     */
    suspend fun matchDictatedProducts(spoken: String): DictatedPickerResult {
        val items = com.bioos.domain.nutrition.DietaVoiceMatcher.parseSpeechResult(spoken)
        if (items.isEmpty()) return DictatedPickerResult(emptyList(), emptyList())
        val resolved = com.bioos.domain.nutrition.DietaVoiceMatcher.matchAll(items, catalog, exclusions())
        val matched = mutableListOf<ProductData>()
        val remaining = mutableListOf<String>()
        for (row in resolved) {
            val p = row.product
            if (p != null) {
                matched += p
            } else {
                val q = com.bioos.domain.nutrition.AiMenuIngredients.searchQueryFor(row.rawText).trim()
                if (q.isNotEmpty()) remaining += q
            }
        }
        return DictatedPickerResult(matched, remaining)
    }

    companion object {
        const val RECENT_LIMIT = 15

        /**
         * Sygnatura deduplikacji niemal identycznych wyników (P3-8):
         * usuwa duplikaty typu „Jogurt naturalny (Zott)” ×2 oraz „Banan” + „Banan, surowy” z tym samym kcal/100 g,
         * zachowując pierwszy (wyżej oceniony) wpis i nie łącząc produktów różnych marek ani o wyraźnie różnej kaloryczności.
         */
        internal fun dedupSignature(p: ProductData): String {
            val brandFold = com.bioos.domain.products.PolishText.fold(p.brand.orEmpty()).trim()
            var nameFold = com.bioos.domain.products.PolishText.fold(p.displayName).trim()
            if (brandFold.isNotEmpty() && nameFold.endsWith(" ($brandFold)")) {
                nameFold = nameFold.removeSuffix(" ($brandFold)").trim()
            }
            if (brandFold.isEmpty()) {
                nameFold = nameFold
                    .removeSuffix(", surowy")
                    .removeSuffix(", surowa")
                    .removeSuffix(", surowe")
                    .trim()
            } else {
                // Drobne 9: dla tej samej marki i tych samych kcal scalamy warianty typu „Ser złoty mazur (Mlekpol)” i „Złoty mazur (Mlekpol)”.
                for (prefix in BRANDED_CATEGORY_PREFIXES) {
                    if (nameFold.startsWith(prefix) && nameFold.length > prefix.length + 2) {
                        nameFold = nameFold.removePrefix(prefix).trim()
                        break
                    }
                }
            }
            val kcalBucket = kotlin.math.round(p.nutrients.kcal / 3.0).toInt()
            return "$nameFold|$brandFold|$kcalBucket"
        }

        private val BRANDED_CATEGORY_PREFIXES = listOf(
            "ser ", "serek ", "jogurt ", "mleko ", "maslo ", "chleb ", "sok ", "napoj ", "woda ", "makaron ", "ryz ", "kasza "
        )

        /**
         * Priorytet wiarygodności przy deduplikacji identycznych pozycji (N1 + Ważne 3):
         * 4 = potwierdzony własny / z etykiety, 3 = potwierdzony referencyjny z polską nazwą (USDA/Matvaretabellen/CIQUAL),
         * 2 = inny potwierdzony, 1 = niepotwierdzony spójny (np. kopia OFF „do potwierdzenia !”), 0 = szacunek AI lub niespójny OFF.
         */
        internal fun hitTrustRank(p: ProductData): Int = when {
            p.confirmed && (p.source == ProductSource.OWN || p.source == ProductSource.LABEL || p.source == ProductSource.LABEL_PHOTO) -> 4
            p.confirmed && ProductSource.isReference(p.source) && PolishProductDisplay.hasPolishName(p) -> 3
            p.confirmed -> 2
            p.source != ProductSource.AI_ESTIMATE && com.bioos.domain.products.DataQuality.effectiveQualityNote(p) == null -> 1
            else -> 0
        }
    }
}
