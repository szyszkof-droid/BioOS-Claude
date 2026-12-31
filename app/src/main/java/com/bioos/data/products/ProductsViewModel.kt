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
import kotlinx.coroutines.flow.first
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
    val warnings: List<String> = emptyList(),
    /** Podgląd „Przelicz na 100 g”: pola formularza pokazują wartości na 100 g, NIC nie jest zapisane do „Zapisz”. Null = brak podglądu. */
    val preview: ConversionPreview? = null,
    val original: ProductForm? = null,
    /** Ostrzeżenia o niespójności kcal względem makro wymagające potwierdzenia użytkownika przed zapisem. */
    val pendingMismatchWarnings: List<String> = emptyList()
) {
    val nameOnly: Boolean get() = original != null && form.name.trim() != original.name && form.copy(name = original.name) == original && preview == null
}

/** Stan sprzed podglądu przeliczenia (do cofnięcia) i waga porcji, z której policzono wartości. */
data class ConversionPreview(val originalForm: ProductForm, val portionWeightG: Double)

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
    val communityHits: List<ProductData> = emptyList(),
    val communityBusy: Boolean = false,
    /** Okno „Uzupełnij mikro”: szacunek kosztu i limit dzienny przed startem; null = zamknięte. */
    val microEstimate: com.bioos.data.micro.BatchEstimate? = null,
    /** Trwa uzupełnianie (przetworzone / razem); null = nie trwa. */
    val microProgress: Pair<Int, Int>? = null,
    /** Import zaszyfrowanego pliku czeka na hasło. */
    val askImportPassword: Boolean = false,
    /** Kod kreskowy, którego nie ma w żadnej bazie (albo ma niekompletne dane): proponujemy „Zrób zdjęcia etykiety”. */
    val labelOffer: String? = null,
    /** Wynik przeglądu bazy (nazwy z „lub/albo”, szacunki AI przesłaniające lepsze dane); null = przegląd nie był uruchomiony. */
    val audit: List<com.bioos.domain.products.ProductAudit.Finding>? = null
)

/** Cała logika ekranu produktów poza Composable. Każdy zapis kończy się widocznym komunikatem. */
class ProductsViewModel(
    private val repo: ProductRepository,
    private val search: ProductSearchService? = null,
    private val starter: StarterImportService? = null,
    private val community: CommunityImportService? = null,
    private val micro: com.bioos.data.micro.MicroFillService? = null,
    private val backup: com.bioos.data.micro.ProductsBackupService? = null
) : ViewModel() {
    val microAvailable: Boolean get() = micro != null
    val backupAvailable: Boolean get() = backup != null
    private var microJob: Job? = null
    private var pendingImport: ByteArray? = null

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

    private val plCollator: java.text.Collator = java.text.Collator.getInstance(java.util.Locale.forLanguageTag("pl-PL")).apply {
        strength = java.text.Collator.SECONDARY
    }

    private fun filter(query: String, list: List<ProductData>): List<ProductData> =
        if (query.isBlank()) list.sortedWith { a, b -> plCollator.compare(a.displayName, b.displayName) }
        else ProductSearch.searchMulti(query, list).map { it.product }

    private var communityJob: Job? = null

    private fun searchCommunity(q: String) {
        val svc = community ?: return
        communityJob?.cancel()
        val terms = ProductSearch.splitCommaQueries(q).filter { it.length >= 2 }
        if (terms.isEmpty() && q.trim().length < 2) { _state.update { it.copy(communityHits = emptyList()) }; return }
        communityJob = viewModelScope.launch {
            val activeTerms = if (terms.isNotEmpty()) terms else listOf(q.trim())
            val perTerm = if (activeTerms.size > 1) 6 else 10
            val hits = runCatching {
                activeTerms.flatMap { term -> com.bioos.domain.products.CommunitySearch.search(svc.store0, term, perTerm) }
                    .distinctBy { "${it.barcode.orEmpty()}|${it.name.lowercase()}|${it.brand?.lowercase().orEmpty()}" }
            }.getOrDefault(emptyList())
            _state.update { if (it.query == q) it.copy(communityHits = hits, communityBusy = false) else it }
        }
    }

    /** „Dodaj do moich produktów” przy trafieniu z bazy PL: zapis jako „do potwierdzenia”; istniejącego produktu o tym kodzie nie ruszamy. */
    fun addCommunity(p: ProductData) = addOnline(p)

    fun setQuery(q: String) {
        _state.update { it.copy(query = q, shown = filter(q, it.all), online = null, onlineBusy = false, communityHits = emptyList(), communityBusy = community != null && q.trim().length >= 2) }
        searchCommunity(q)
        onlineJob?.cancel()
        // przy włączonym przełączniku i braku lokalnych trafień szukamy w internecie sami (z opóźnieniem — żeby nie spalać limitu zapytań przy pisaniu)
        val s = _state.value
        if (search != null && s.onlineEnabled == true && q.trim().length >= 3 && s.shown.isEmpty()) {
            onlineJob = viewModelScope.launch {
                delay(900)
                communityJob?.join()
                if (_state.value.query == q && _state.value.communityHits.isEmpty()) runOnline(q)
            }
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
            is AdoptResult.Added -> "Dodano „${r.product.displayName}” z Open Food Facts jako DO POTWIERDZENIA — sprawdź liczby z opakowaniem i dotknij „Potwierdź”."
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

    internal fun restoreNewProduct(draft: ProductEditor) {
        if (draft.form.id != 0L || draft.original != null || draft.preview != null) return
        _state.update { current ->
            if (current.editor != null || current.busy != null || current.scanning) current
            else current.copy(editor = draft.copy(confirmed = false), message = "Przywrócono pola nowego produktu. Sprawdź wartości przed zapisem.")
        }
    }

    fun newProduct(barcode: String = "") = _state.update { it.copy(editor = ProductEditor(ProductForm(barcode = barcode))) }
    /** Edycja produktu po id (np. „Popraw” przy szacunku AI w szkicu Kuchni). */
    fun editById(id: Long) { viewModelScope.launch { repo.get(id)?.let { p -> edit(p) } } }
    fun newProductNamed(name: String) = _state.update { it.copy(editor = ProductEditor(ProductForm(name = name))) }
    fun edit(p: ProductData) {
        val form = ProductForm.from(p)
        _state.update { it.copy(editor = ProductEditor(form, original = form)) }
    }
    fun closeEditor() = _state.update { it.copy(editor = null) }

    private fun editor(change: (ProductEditor) -> ProductEditor) = _state.update { s -> s.editor?.let { s.copy(editor = change(it)) } ?: s }

    fun updateForm(f: ProductForm) = editor { it.copy(form = f, errors = emptyList(), pendingMismatchWarnings = emptyList()) }
    fun dismissMismatchWarning() = editor { it.copy(pendingMismatchWarnings = emptyList()) }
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
    private var photoRequest = 0L

    fun readLabelPhoto(bitmap: Bitmap, reader: LabelPhotoReader) {
        val requested = _state.value.editor ?: return
        val request = ++photoRequest
        _state.update { it.copy(busy = "Czytam etykietę ze zdjęcia…") }
        viewModelScope.launch {
            val res = runCatching { reader.read(bitmap) }.getOrElse { Result.failure(it) }
            _state.update { s ->
                if (photoRequest != request) return@update s
                if (s.editor !== requested) return@update s.copy(busy = null)
                val ed = requested
                res.fold(
                    onSuccess = { r ->
                        val notes = r.parse.warnings.toMutableList()
                        if (r.parse.missingRequired.isNotEmpty()) notes += "Nie odczytano: ${r.parse.missingRequired.joinToString()} — uzupełnij ręcznie."
                        s.copy(busy = null, editor = ed.copy(form = ed.form.withLabel(r.parse, r.name, r.brand), confirmed = false, errors = emptyList(), warnings = notes))
                    },
                    onFailure = { e ->
                        BioLog.e("Odczyt etykiety ze zdjęcia nie powiódł się", e)
                        s.copy(busy = null, editor = ed.copy(errors = listOf(e.message ?: "Odczyt etykiety nie powiódł się.")))
                    }
                )
            }
        }
    }

    fun saveName() {
        val ed = _state.value.editor ?: return
        if (!ed.nameOnly) return
        viewModelScope.launch {
            when (val result = repo.rename(ed.form.id, ed.form.name)) {
                is SaveResult.Saved -> _state.update { it.copy(editor = null, message = "Zapisano nazwę produktu.") }
                is SaveResult.Rejected -> editor { it.copy(errors = result.messages) }
            }
        }
    }

    fun photoFailed() = editor { it.copy(errors = listOf("Nie udało się wczytać zdjęcia etykiety — spróbuj ponownie.")) }

    fun save(allowWarnings: Boolean = false) {
        val ed = _state.value.editor ?: return
        // podgląd przeliczenia na 100 g: zapis dopiero tutaj, tym samym mechanizmem co dotychczas (waga porcji + potwierdzenie z opakowaniem)
        ed.preview?.let { pv ->
            if (!ed.confirmed) { editor { it.copy(errors = listOf("Zaznacz, że wartości na porcję są sprawdzone z opakowaniem — zapis przeliczenia wymaga potwierdzenia.")) }; return }
            viewModelScope.launch {
                when (val r = repo.convertPortionTo100g(ed.form.id, pv.portionWeightG)) {
                    is SaveResult.Rejected -> editor { it.copy(errors = r.messages) }
                    is SaveResult.Saved -> _state.update { it.copy(editor = null, message = "Zapisano przeliczenie na 100 g (porcja ${fmtG(pv.portionWeightG)} g): ${ed.form.name}.") }
                }
            }
            return
        }
        when (val built = ed.form.build()) {
            is FormResult.Errors -> editor { it.copy(errors = built.messages, pendingMismatchWarnings = emptyList()) }
            is FormResult.Ok -> {
                val p = built.product
                val check = if (p.portionBased) {
                    com.bioos.domain.products.ProductValidation.checkPortion(p.name, p.portionLabel, p.nutrients)
                } else {
                    com.bioos.domain.products.ProductValidation.check(p.name, p.nutrients)
                }
                val pieceErr = if (p.portionBased) null else com.bioos.domain.products.ProductValidation.pieceWeightError(p.pieceWeightG)
                val allErrors = check.errors + listOfNotNull(pieceErr)
                if (allErrors.isNotEmpty()) {
                    editor { it.copy(errors = allErrors, pendingMismatchWarnings = emptyList()) }
                    return
                }
                if (!allowWarnings && check.warnings.isNotEmpty()) {
                    editor {
                        it.copy(
                            errors = emptyList(),
                            warnings = (it.warnings + check.warnings).distinct(),
                            pendingMismatchWarnings = check.warnings
                        )
                    }
                    return
                }
                viewModelScope.launch {
                    when (val r = repo.save(p, ed.confirmed)) {
                        is SaveResult.Rejected -> editor { it.copy(errors = r.messages, pendingMismatchWarnings = emptyList()) }
                        is SaveResult.Saved -> _state.update {
                            it.copy(editor = null, message = "Zapisano: ${p.name}." + r.warnings.joinToString("") { w -> "\n⚠ $w" })
                        }
                    }
                }
            }
        }
    }

    private fun fmtG(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v)

    /**
     * „Przelicz na 100 g” (tylko produkt liczony w porcjach, tylko z podaną wagą porcji): PODGLĄD — pola formularza pokazują wartości na 100 g, nic nie jest zapisane.
     * Zapis dopiero po „Zapisz” (z potwierdzeniem z opakowaniem); [cancelConversionPreview] przywraca wartości na porcję.
     */
    fun convertToPer100() {
        val ed = _state.value.editor ?: return
        if (ed.form.id == 0L) { editor { it.copy(errors = listOf("Najpierw zapisz produkt, potem możesz przeliczyć go na 100 g.")) }; return }
        val weight = ed.form.portionWeight.trim().replace(',', '.').toDoubleOrNull()
        viewModelScope.launch {
            val stored = repo.get(ed.form.id) ?: run { editor { it.copy(errors = listOf("Nie ma już takiego produktu.")) }; return@launch }
            val converted = com.bioos.domain.products.PortionConversion.toPer100(stored, weight)
                ?: run { editor { it.copy(errors = listOf("Podaj wagę porcji w gramach (do ${com.bioos.domain.products.PortionConversion.MAX_PORTION_WEIGHT_G.toInt()} g) — bez niej nie ma przeliczenia.")) }; return@launch }
            editor { it.copy(form = ProductForm.from(converted).copy(portionWeight = ed.form.portionWeight), preview = ConversionPreview(ed.form, weight!!), errors = emptyList(), confirmed = false) }
        }
    }

    fun cancelConversionPreview() = editor { ed -> ed.preview?.let { ed.copy(form = it.originalForm, preview = null, errors = emptyList()) } ?: ed }

    fun delete(p: ProductData) = viewModelScope.launch {
        repo.delete(p.id)
        _state.update { it.copy(message = "Usunięto produkt: ${p.name}. Wpisy w dzienniku zostają bez zmian.") }
    }

    fun confirmOff(p: ProductData) = viewModelScope.launch {
        val ok = repo.confirmOff(p.id)
        _state.update { it.copy(message = if (ok) "Oznaczono jako sprawdzone: ${p.name}." else "Nie ma już takiego produktu.") }
    }

    // ---------- przegląd bazy (jednorazowe narzędzie): nic nie jest usuwane bez kliknięcia przy konkretnej pozycji ----------
    fun runAudit() {
        viewModelScope.launch {
            val all = repo.observeAll().first()
            // lepsze źródło z polskiej bazy: sprawdzamy tylko nazwy niepotwierdzonych szacunków AI
            val communityByName = HashMap<String, ProductData>()
            community?.let { svc ->
                for (p in all.filter { it.isUnconfirmedAiEstimate }) {
                    runCatching { com.bioos.domain.products.CommunitySearch.search(svc.store0, p.name, 3) }.getOrDefault(emptyList())
                        // tylko pełne dopasowanie nazwy (bez luźnych podobieństw): „mieszanka nasion do pieczywa” ≠ „pieczywo mieszane”
                        .firstOrNull { c -> com.bioos.domain.products.ProductSearch.search(p.name, listOf(c), limit = 1, strict = true).isNotEmpty() }
                        ?.let { communityByName[p.name] = it }
                }
            }
            val found = com.bioos.domain.products.ProductAudit.audit(all) { communityByName[it] }
            _state.update { it.copy(audit = found, message = if (found.isEmpty()) "Przegląd bazy: nic do poprawy." else "Przegląd bazy: ${found.size} pozycji do sprawdzenia.") }
        }
    }

    fun closeAudit() = _state.update { it.copy(audit = null) }

    fun deleteAudited(p: ProductData) = viewModelScope.launch {
        repo.delete(p.id)
        _state.update { s -> s.copy(audit = s.audit?.filter { it.product.id != p.id }, message = "Usunięto produkt: ${p.name}. Wpisy w dzienniku i zapisane dania zostają bez zmian.") }
    }

    fun startScan() = _state.update { it.copy(scanning = true, message = null) }
    fun stopScan() = _state.update { it.copy(scanning = false) }
    fun dismissLabelOffer() = _state.update { it.copy(labelOffer = null) }
    fun showMessage(m: String) = _state.update { it.copy(message = m) }

    // ---------- uzupełnianie mikroelementów (OFF → USDA z kategorii → szacunek AI) ----------
    fun openMicroDialog() {
        val svc = micro ?: return
        viewModelScope.launch {
            val e = runCatching { svc.estimateBatch() }.getOrNull()
            _state.update { it.copy(microEstimate = e, message = if (e == null) "Nie udało się policzyć, ile produktów wymaga uzupełnienia." else it.message) }
        }
    }
    fun closeMicroDialog() = _state.update { it.copy(microEstimate = null) }

    fun startMicroFill() {
        val svc = micro ?: return
        if (microJob?.isActive == true) return
        _state.update { it.copy(microEstimate = null, microProgress = 0 to 0) }
        microJob = viewModelScope.launch {
            val result = runCatching {
                svc.fillAll(onProgress = { d, t -> _state.update { it.copy(microProgress = d to t) } }, shouldContinue = { microJob?.isActive == true })
            }
            val msg = result.fold({ r ->
                buildString {
                    append("Uzupełniono ${r.filled} wartości mikro w ${r.processed} z ${r.total} produktów")
                    if (r.byAi > 0) append(" (w tym ${r.byAi} szacunków AI — oznaczone „!”)")
                    append(".")
                    if (r.limitReached) append(" Osiągnięto dzienny limit zapytań AI — reszta jutro.")
                    if (r.cancelled) append(" Przerwano na Twoją prośbę.")
                }
            }, { if (it is kotlinx.coroutines.CancellationException) "Przerwano uzupełnianie mikro." else "Uzupełnianie mikro nie powiodło się: ${it.message ?: "błąd"}." })
            _state.update { it.copy(microProgress = null, message = msg) }
        }
    }
    fun cancelMicroFill() { microJob?.cancel() }

    // ---------- eksport / import „Baza produktów” ----------
    fun exportProducts(password: String?, write: suspend (ByteArray) -> Result<Unit>) {
        val svc = backup ?: return
        _state.update { it.copy(busy = "Eksportuję bazę produktów…", message = null) }
        viewModelScope.launch {
            val msg = runCatching {
                val bytes = svc.export(password?.takeIf { it.isNotEmpty() }?.toCharArray())
                write(bytes).fold(
                    { "Zapisano bazę produktów (${bytes.size / 1024} KB)" + if (!password.isNullOrEmpty()) ", zaszyfrowaną za pomocą hasła. Hasła nie da się odzyskać." else "." },
                    { "Nie udało się zapisać pliku: ${it.message ?: "błąd"}." }
                )
            }.getOrElse { "Eksport nie powiódł się: ${it.message ?: "błąd"}." }
            _state.update { it.copy(busy = null, message = msg) }
        }
    }

    fun importProducts(read: suspend () -> Result<ByteArray>, password: String?) {
        val svc = backup ?: return
        _state.update { it.copy(busy = "Importuję bazę produktów…", message = null, askImportPassword = false) }
        viewModelScope.launch {
            val bytes = pendingImport ?: read().getOrElse { e ->
                _state.update { it.copy(busy = null, message = "Nie udało się odczytać pliku: ${e.message ?: "błąd"}.") }; return@launch
            }
            val report = runCatching { svc.import(bytes, password?.takeIf { it.isNotEmpty() }?.toCharArray()) }
                .getOrElse { com.bioos.data.micro.ImportReport.Failed("Import nie powiódł się: ${it.message ?: "błąd"}.") }
            when (report) {
                com.bioos.data.micro.ImportReport.NeedsPassword -> { pendingImport = bytes; _state.update { it.copy(busy = null, askImportPassword = true) } }
                is com.bioos.data.micro.ImportReport.Failed -> {
                    val wrongPassword = report.message.startsWith("Błędne hasło")
                    pendingImport = if (wrongPassword) bytes else null
                    _state.update { it.copy(busy = null, askImportPassword = wrongPassword, message = report.message) }
                }
                is com.bioos.data.micro.ImportReport.Done -> {
                    pendingImport = null
                    val m = "Import: dodano ${report.added} produktów, uzupełniono ${report.merged} istniejących (${report.microFilled} wartości mikro), bez zmian ${report.unchanged}" +
                        (if (report.skipped > 0) ", odrzucono ${report.skipped} niepoprawnych" else "") +
                        ". Dania i przepisy: dodano ${report.dishesAdded}" + (if (report.dishesSkipped > 0) ", pominięto ${report.dishesSkipped} (już istnieją albo brakuje składnika)." else ".")
                    _state.update { it.copy(busy = null, message = m) }
                }
            }
        }
    }
    fun cancelImportPassword() { pendingImport = null; _state.update { it.copy(askImportPassword = false) } }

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
                is LookupResult.NotFound -> { msg = "Tego kodu nie ma w Twojej bazie, polskiej bazie ani w Open Food Facts. Zrób zdjęcia etykiety — kod zapiszę przy produkcie."; _state.update { it.copy(labelOffer = r.barcode) } }
                is LookupResult.Incomplete -> { msg = "„${r.name}” jest w Open Food Facts bez kompletnych wartości odżywczych. Zrób zdjęcia etykiety — kod zapiszę przy produkcie."; _state.update { it.copy(labelOffer = r.barcode) } }
                is LookupResult.Failed -> msg = r.message
            }
            _state.update { it.copy(busy = null, message = msg) }
        }
    }

    class Factory(
        private val repo: ProductRepository,
        private val search: ProductSearchService? = null,
        private val starter: StarterImportService? = null,
        private val community: CommunityImportService? = null,
        private val micro: com.bioos.data.micro.MicroFillService? = null,
        private val backup: com.bioos.data.micro.ProductsBackupService? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ProductsViewModel(repo, search, starter, community, micro, backup) as T
    }
}
