package com.bioos.data.products

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.bioos.core.log.BioLog
import com.bioos.domain.products.FormResult
import com.bioos.domain.products.LabelPhotoResult
import com.bioos.domain.products.LabelTextParser
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductForm
import com.bioos.domain.products.ProductSearch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Czytnik etykiety ze zdjęcia (AI) — wstrzykiwany, bo klucz i model pochodzą z ustawień użytkownika. */
fun interface LabelPhotoReader {
    suspend fun read(bitmap: Bitmap): Result<LabelPhotoResult>
}

data class ProductEditor(
    val form: ProductForm,
    val labelText: String = "",
    /** Użytkownik zaznaczył „liczby sprawdzone z opakowaniem” — bez tego zapis jest zablokowany (także w repozytorium). */
    val confirmed: Boolean = false,
    val errors: List<String> = emptyList(),
    /** Ostrzeżenia z odczytu etykiety i walidacji (nie blokują). */
    val warnings: List<String> = emptyList()
)

data class ProductsUiState(
    val all: List<ProductData> = emptyList(),
    val query: String = "",
    val shown: List<ProductData> = emptyList(),
    val barcodeInput: String = "",
    val editor: ProductEditor? = null,
    /** Skaner kodów kreskowych jest otwarty. */
    val scanning: Boolean = false,
    /** Opis trwającej operacji (sieć/AI); null = nic się nie dzieje. */
    val busy: String? = null,
    val message: String? = null,
    /** Przełącznik wyszukiwania w internecie: null = jeszcze nie pytaliśmy. */
    val onlineEnabled: Boolean? = null,
    /** Wynik wyszukiwania w internecie dla bieżącego zapytania (sekcja „Z internetu”). */
    val online: OnlineResult? = null,
    val onlineBusy: Boolean = false,
    /** Pierwsze użycie: pytamy, czy wolno szukać w internecie (wysyłana jest tylko nazwa). */
    val askOnline: Boolean = false,
    /** Trafienia z polskiej bazy społeczności (po imporcie) dla bieżącego zapytania; pokazywane obok wyników lokalnych. */
    val communityHits: List<ProductData> = emptyList()
)

/** Cała logika ekranu produktów poza Composable. Każdy zapis kończy się widocznym komunikatem. */
class ProductsViewModel(
    private val repo: ProductRepository,
    private val search: ProductSearchService? = null,
    private val starter: StarterImportService? = null,
    private val community: CommunityImportService? = null
) : ViewModel() {
    val communityService: CommunityImportService? get() = community

    private val _state = MutableStateFlow(ProductsUiState())
    val state: StateFlow<ProductsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repo.observeAll().collect { list -> _state.update { it.copy(all = list, shown = filter(it.query, list)) } }
        }
        search?.let { svc -> viewModelScope.launch { svc.enabled.collect { e -> _state.update { it.copy(onlineEnabled = e) } } } }
    }

    private var onlineJob: Job? = null
    val onlineAvailable: Boolean get() = search != null
    val starterAvailable: Boolean get() = starter != null

    private fun filter(query: String, list: List<ProductData>): List<ProductData> =
        if (query.isBlank()) list else ProductSearch.search(query, list).map { it.product }

    private var communityJob: Job? = null

    private fun searchCommunity(q: String) {
        val svc = community ?: return
        communityJob?.cancel()
        if (q.trim().length < 2) { _state.update { it.copy(communityHits = emptyList()) }; return }
        communityJob = viewModelScope.launch {
            val hits = runCatching { com.bioos.domain.products.CommunitySearch.search(svc.store0, q, 10) }.getOrDefault(emptyList())
            _state.update { if (it.query == q) it.copy(communityHits = hits) else it }
        }
    }

    /** „Dodaj do moich produktów” przy trafieniu z bazy PL: zapis jako „do potwierdzenia”; istniejącego produktu o tym kodzie nie ruszamy. */
    fun addCommunity(p: ProductData) = addOnline(p)

    fun setQuery(q: String) {
        _state.update { it.copy(query = q, shown = filter(q, it.all), online = null) }
        searchCommunity(q)
        onlineJob?.cancel()
        // przy włączonym przełączniku i braku lokalnych trafień szukamy w internecie sami (z opóźnieniem — żeby nie spalać limitu zapytań przy pisaniu)
        val s = _state.value
        if (search != null && s.onlineEnabled == true && q.trim().length >= 3 && s.shown.isEmpty()) {
            onlineJob = viewModelScope.launch { delay(900); runOnline(q) }
        }
    }

    /** Przycisk „Szukaj w internecie”: przy pierwszym użyciu najpierw pytamy o zgodę. */
    fun searchOnline() {
        if (search == null) { BioLog.i("Produkty/online: etap=brak-serwisu"); return }
        val enabled = _state.value.onlineEnabled
        // BŁĄD z zrzutu: przy przełączniku jawnie WYŁĄCZONYM (false) przycisk uruchamiał szukanie, które po cichu zwracało „wyłączone” i nic nie pokazywało.
        // Teraz zawsze, gdy szukanie nie jest włączone (nie zdecydowano LUB wyłączone), pytamy o zgodę.
        if (enabled != true) { BioLog.i("Produkty/online: etap=zgoda przelacznik=$enabled"); _state.update { it.copy(askOnline = true) }; return }
        onlineJob?.cancel()
        onlineJob = viewModelScope.launch { runOnline(_state.value.query) }
    }

    fun answerOnline(enable: Boolean) {
        search?.setEnabled(enable)
        // stan ustawiamy od razu (obserwator przełącznika dochodzi chwilę później) — inaczej kolejny krok widziałby stare „niezdecydowano” i znów pytał
        _state.update { it.copy(onlineEnabled = enable, askOnline = false, online = if (enable) it.online else null) }
        if (enable && _state.value.query.isNotBlank()) searchOnline()
    }

    fun dismissAskOnline() = _state.update { it.copy(askOnline = false) }

    private suspend fun runOnline(q: String) {
        val svc = search ?: return
        BioLog.i("Produkty/online: etap=szukam dlugosc=${q.trim().length}")
        _state.update { it.copy(onlineBusy = true, online = null) }
        val r = svc.search(q)
        BioLog.i("Produkty/online: etap=wynik ${stageOf(r)}")
        // wyścig: przełącznik wyłączony w trakcie → pytamy o zgodę zamiast pokazywać pustkę
        val ask = r == OnlineResult.Disabled || r == OnlineResult.NotAsked
        _state.update { if (it.query == q) it.copy(onlineBusy = false, online = r.takeUnless { ask }, askOnline = ask || it.askOnline) else it.copy(onlineBusy = false) }
    }

    private fun stageOf(r: OnlineResult) = when (r) {
        is OnlineResult.Hits -> "trafienia=${r.products.size} bufor=${r.fromCache}"
        is OnlineResult.NoHits -> "brak-wynikow"
        is OnlineResult.RateLimited -> "limit=${r.retryAfterSec}s"
        is OnlineResult.Failed -> "blad"
        OnlineResult.Disabled -> "wylaczone"
        OnlineResult.NotAsked -> "niezapytane"
    }

    /** „Dodaj” przy wyniku z internetu: zapis jako niepotwierdzony (OFF); istniejącego produktu o tym kodzie nie ruszamy. */
    fun addOnline(p: ProductData) = viewModelScope.launch {
        val msg = when (val r = repo.adoptOnline(p)) {
            is AdoptResult.Added -> "Dodano „${r.product.displayName}” z Open Food Facts jako DO POTWIERDZENIA — sprawdź liczby z opakowaniem i dotknij „Sprawdzone”."
            is AdoptResult.Existing -> "Masz już ten produkt: ${r.product.displayName} (bez zmian)."
            is AdoptResult.Rejected -> r.message
        }
        _state.update { it.copy(message = msg) }
    }

    /** Import bazy startowej z USDA FoodData Central (pobranie pliku, bez wysyłania danych). Wynik zawsze w komunikacie. */
    fun importStarter() {
        val svc = starter ?: return
        _state.update { it.copy(busy = "Pobieram i importuję dane USDA…", message = null) }
        viewModelScope.launch {
            val msg = when (val r = svc.import()) {
                is ImportResult.Done -> "Baza startowa USDA: dodano ${r.outcome.added}, odświeżono ${r.outcome.updated}." +
                    (if (r.outcome.unmatched.isNotEmpty()) " Nie znaleziono w pliku: ${r.outcome.unmatched.joinToString { it.name }}." else "") +
                    (if (r.outcome.incomplete.isNotEmpty()) " Pominięto (niekompletne dane): ${r.outcome.incomplete.joinToString { it.name }}." else "")
                is ImportResult.Failed -> r.message
            }
            _state.update { it.copy(busy = null, message = msg) }
        }
    }
    fun setBarcodeInput(v: String) = _state.update { it.copy(barcodeInput = v) }
    fun dismissMessage() = _state.update { it.copy(message = null) }

    fun newProduct(barcode: String = "") = _state.update { it.copy(editor = ProductEditor(ProductForm(barcode = barcode))) }
    /** Edycja produktu po id (np. „Popraw” przy szacunku AI w szkicu Kuchni). */
    fun editById(id: Long) { viewModelScope.launch { repo.get(id)?.let { p -> _state.update { it.copy(editor = ProductEditor(ProductForm.from(p))) } } } }
    fun newProductNamed(name: String) = _state.update { it.copy(editor = ProductEditor(ProductForm(name = name))) }
    fun edit(p: ProductData) = _state.update { it.copy(editor = ProductEditor(ProductForm.from(p))) }
    fun closeEditor() = _state.update { it.copy(editor = null) }

    private fun editor(change: (ProductEditor) -> ProductEditor) = _state.update { s -> s.editor?.let { s.copy(editor = change(it)) } ?: s }

    fun updateForm(f: ProductForm) = editor { it.copy(form = f, errors = emptyList()) }
    fun setLabelText(t: String) = editor { it.copy(labelText = t) }
    fun setConfirmed(c: Boolean) = editor { it.copy(confirmed = c) }

    /** Wypełnia pola z tekstu etykiety (kod, bez AI). Po odczycie potwierdzenie trzeba zaznaczyć od nowa. */
    fun parseLabelText() = editor { ed ->
        val parse = LabelTextParser.parse(ed.labelText)
        val found = listOf(parse.kcal, parse.proteinG, parse.fatG, parse.carbsG, parse.fiberG, parse.sodiumMg).any { it != null }
        if (!found) ed.copy(errors = listOf("Nie znaleziono w tekście żadnych liczb (np. „kalorie 250, białko 12, tłuszcz 5, węglowodany 30”)."))
        else {
            val notes = parse.warnings.toMutableList()
            if (parse.missingRequired.isNotEmpty()) notes += "Nie znaleziono: ${parse.missingRequired.joinToString()} — uzupełnij ręcznie."
            ed.copy(form = ed.form.withLabel(parse), confirmed = false, errors = emptyList(), warnings = notes)
        }
    }

    /** Wypełnia pola ze zdjęcia etykiety (AI tylko przepisuje tabelę). Wynik to propozycja — potwierdzenie liczb od nowa. */
    fun readLabelPhoto(bitmap: Bitmap, reader: LabelPhotoReader) {
        _state.update { it.copy(busy = "Czytam etykietę ze zdjęcia…") }
        viewModelScope.launch {
            val res = runCatching { reader.read(bitmap) }.getOrElse { Result.failure(it) }
            _state.update { s ->
                val ed = s.editor
                res.fold(
                    onSuccess = { r ->
                        val notes = r.parse.warnings.toMutableList()
                        if (r.parse.missingRequired.isNotEmpty()) notes += "Nie odczytano: ${r.parse.missingRequired.joinToString()} — uzupełnij ręcznie."
                        s.copy(busy = null, editor = ed?.copy(form = ed.form.withLabel(r.parse, r.name, r.brand), confirmed = false, errors = emptyList(), warnings = notes))
                    },
                    onFailure = { e ->
                        BioLog.e("Odczyt etykiety ze zdjęcia nie powiódł się", e)
                        s.copy(busy = null, editor = ed?.copy(errors = listOf(e.message ?: "Odczyt etykiety nie powiódł się.")))
                    }
                )
            }
        }
    }

    fun photoFailed() = editor { it.copy(errors = listOf("Nie udało się wczytać zdjęcia etykiety — spróbuj ponownie.")) }

    fun save() {
        val ed = _state.value.editor ?: return
        when (val built = ed.form.build()) {
            is FormResult.Errors -> editor { it.copy(errors = built.messages) }
            is FormResult.Ok -> viewModelScope.launch {
                when (val r = repo.save(built.product, ed.confirmed)) {
                    is SaveResult.Rejected -> editor { it.copy(errors = r.messages) }
                    is SaveResult.Saved -> _state.update {
                        it.copy(editor = null, message = "Zapisano: ${built.product.name}." + r.warnings.joinToString("") { w -> "\n⚠ $w" })
                    }
                }
            }
        }
    }

    fun delete(p: ProductData) = viewModelScope.launch {
        repo.delete(p.id)
        _state.update { it.copy(message = "Usunięto produkt: ${p.name}. Wpisy w dzienniku zostają bez zmian.") }
    }

    fun confirmOff(p: ProductData) = viewModelScope.launch {
        val ok = repo.confirmOff(p.id)
        _state.update { it.copy(message = if (ok) "Oznaczono jako sprawdzone: ${p.name}." else "Nie ma już takiego produktu.") }
    }

    fun startScan() = _state.update { it.copy(scanning = true, message = null) }
    fun stopScan() = _state.update { it.copy(scanning = false) }
    fun showMessage(m: String) = _state.update { it.copy(message = m) }

    /** Kod ze skanera (już zweryfikowany filtrem): zamyka skaner i szuka przez [ProductRepository] — lokalnie, potem Open Food Facts. */
    fun onScanned(code: String) {
        if (!_state.value.scanning) return // ignoruj spóźnione odczyty po zamknięciu
        _state.update { it.copy(scanning = false, barcodeInput = code) }
        lookupBarcode()
    }

    fun lookupBarcode() {
        val code = _state.value.barcodeInput
        _state.update { it.copy(busy = "Szukam kodu…", message = null) }
        viewModelScope.launch {
            val msg: String
            when (val r = repo.lookupBarcode(code)) {
                is LookupResult.Local -> { msg = "Masz już ten produkt: ${r.product.displayName}."; _state.update { it.copy(query = r.product.name, shown = filter(r.product.name, it.all)) } }
                is LookupResult.Fetched -> { msg = "Znaleziono w Open Food Facts: ${r.product.displayName}. Dane społeczności — sprawdź z opakowaniem i potwierdź."; _state.update { it.copy(query = r.product.name, shown = filter(r.product.name, it.all)) } }
                is LookupResult.NotFound -> { msg = "Tego kodu nie ma w Open Food Facts. Dodaj produkt z etykiety."; newProduct(r.barcode) }
                is LookupResult.Incomplete -> { msg = "„${r.name}” jest w Open Food Facts bez kompletnych wartości odżywczych. Wpisz je z etykiety."; newProduct(r.barcode) }
                is LookupResult.Failed -> msg = r.message
            }
            _state.update { it.copy(busy = null, message = msg) }
        }
    }

    class Factory(
        private val repo: ProductRepository,
        private val search: ProductSearchService? = null,
        private val starter: StarterImportService? = null,
        private val community: CommunityImportService? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ProductsViewModel(repo, search, starter, community) as T
    }
}
