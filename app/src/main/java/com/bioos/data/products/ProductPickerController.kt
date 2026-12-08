package com.bioos.data.products

import com.bioos.domain.kitchen.AiEstimateOutcome
import com.bioos.domain.kitchen.ExclusionFilter
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.OnlineLookup
import com.bioos.domain.kitchen.ProductCatalog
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
data class PickerHit(val product: ProductData, val sourceLabel: String, /** ★ „Moje domyślne” dla wpisanej frazy (tylko oznaczenie, nic nie jest wybrane). */ val isDefault: Boolean = false) {
    val flags: List<String> get() = buildList {
        if (product.source == ProductSource.AI_ESTIMATE) add("szacunek AI !") else if (!product.confirmed) add("do potwierdzenia !")
        product.qualityNote?.let { add("⚠ $it") }
    }
}

data class PickerState(
    val open: Boolean = false,
    /** Składnik, któremu zmieniamy produkt („Edytujesz: …”). */
    val targetLabel: String = "",
    val query: String = "",
    val hits: List<PickerHit> = emptyList(),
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

    fun open(targetLabel: String, initialQuery: String = "") {
        _state.value = PickerState(open = true, targetLabel = targetLabel)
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
    fun close() { searchJob?.cancel(); _state.value = PickerState() }

    fun setQuery(q: String) {
        _state.update { it.copy(query = q, message = null) }
        searchJob?.cancel()
        if (q.trim().length < 2) { _state.update { it.copy(hits = emptyList(), noResults = false, offerOnline = false, busy = false) }; return }
        searchJob = scope.launch { kotlinx.coroutines.delay(300); runSearch(q) }
    }

    /** Wyszukiwanie lokalne + baza PL (+ internet, gdy włączony i nic nie ma). Wołane też z testów (bez debounce). */
    suspend fun runSearch(q: String) {
        _state.update { it.copy(busy = true) }
        val excl = exclusions()
        fun ok(p: ProductData) = ExclusionFilter.matchProduct(p, excl) == null
        // kolejność wg użycia (Moje domyślne → ostatnio użyte → najczęstsze) — tylko kolejność, wybiera użytkownik; ★ przy „Moim domyślnym”
        val ranked = ProductSearch.search(q, catalog.all().filter(::ok), 20)
        val ordered = catalog.orderByUsage(ranked.map { it.product }, q)
        val defRef = catalog.defaultRefFor(q)
        val own = ordered.map { p -> PickerHit(p, SearchTier.of(p).label, isDefault = defRef != null && com.bioos.domain.ingredients.ProductRefs.of(p) == defRef) }
        val seen = own.mapNotNull { it.product.barcode }.toMutableSet()
        val community = catalog.searchCommunityAll(q, 20).filter(::ok).filter { it.barcode == null || seen.add(it.barcode!!) }
            .map { PickerHit(it, "polska baza (Open Food Facts)") }
        var hits = own + community
        var message: String? = null
        val enabled = catalog.onlineEnabled()
        if (hits.isEmpty() && enabled == true) {
            when (val on = catalog.searchOnline(q)) {
                is OnlineLookup.Hits -> hits = on.products.filter(::ok).map { PickerHit(it, "internet (Open Food Facts)") }
                is OnlineLookup.RateLimited -> message = "Limit zapytań do internetu — spróbuj za ${on.retryAfterSec} s."
                is OnlineLookup.Failed -> message = on.message
                else -> Unit
            }
        }
        // odpowiedź na stare zapytanie nie nadpisuje nowszego
        _state.update {
            if (it.query != q) it else it.copy(hits = hits, busy = false, message = message, noResults = hits.isEmpty(), offerOnline = hits.isEmpty() && enabled != true)
        }
    }

    /** „Szukaj w internecie”: przy wyłączonym przełączniku najpierw pytanie o zgodę ([confirmOnline]). */
    suspend fun searchOnline() {
        val initial = _state.value
        val q = initial.query
        if (catalog.onlineEnabled() != true) { _state.update { if (it.query == q && it.open) it.copy(askOnlineConsent = true) else it }; return }
        _state.update { it.copy(busy = true, offerOnline = false) }
        when (val on = catalog.searchOnline(q)) {
            is OnlineLookup.Hits -> {
                val hits = on.products.filter { ExclusionFilter.matchProduct(it, exclusions()) == null }.map { PickerHit(it, "internet (Open Food Facts)") }
                _state.update { if (!it.open || it.query != q) it else it.copy(hits = hits, busy = false, noResults = hits.isEmpty()) }
            }
            is OnlineLookup.RateLimited -> _state.update { if (!it.open || it.query != q) it else it.copy(busy = false, message = "Limit zapytań do internetu — spróbuj za ${on.retryAfterSec} s.") }
            is OnlineLookup.Failed -> _state.update { if (!it.open || it.query != q) it else it.copy(busy = false, message = on.message) }
            else -> _state.update { if (!it.open || it.query != q) it else it.copy(busy = false, noResults = true, message = "Brak produktów w Open Food Facts dla „$q”.") }
        }
    }

    suspend fun confirmOnline(allow: Boolean) {
        _state.update { it.copy(askOnlineConsent = false) }
        if (allow) { catalog.setOnlineEnabled(true); searchOnline() }
        else if (_state.value.hits.isEmpty()) setQuery(_state.value.query)
    }

    /** Wybór wyniku: zapis w bazie (z bazy PL / internetu jako „do potwierdzenia”) i zwrot produktu; null = nie udało się (komunikat w stanie). */
    suspend fun pick(hit: PickerHit): ProductData? {
        val p = hit.product
        ExclusionFilter.matchProduct(p, exclusions())?.let { _state.update { s -> s.copy(message = ExclusionFilter.message(p.displayName, it)) }; return null }
        val saved = if (p.id != 0L) p else catalog.adopt(p)
        if (saved == null) { _state.update { it.copy(message = "Nie udało się zapisać produktu „${p.name}” — dane są niespójne.") }; return null }
        close()
        return saved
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
}
