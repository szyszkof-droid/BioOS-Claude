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
    /** Użytkownik zaznaczył „sprawdziłem liczby z opakowaniem” — bez tego zapis jest zablokowany (także w repozytorium). */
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
    val message: String? = null
)

/** Cała logika ekranu produktów poza Composable. Każdy zapis kończy się widocznym komunikatem. */
class ProductsViewModel(private val repo: ProductRepository) : ViewModel() {

    private val _state = MutableStateFlow(ProductsUiState())
    val state: StateFlow<ProductsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repo.observeAll().collect { list -> _state.update { it.copy(all = list, shown = filter(it.query, list)) } }
        }
    }

    private fun filter(query: String, list: List<ProductData>): List<ProductData> =
        if (query.isBlank()) list else ProductSearch.search(query, list).map { it.product }

    fun setQuery(q: String) = _state.update { it.copy(query = q, shown = filter(q, it.all)) }
    fun setBarcodeInput(v: String) = _state.update { it.copy(barcodeInput = v) }
    fun dismissMessage() = _state.update { it.copy(message = null) }

    fun newProduct(barcode: String = "") = _state.update { it.copy(editor = ProductEditor(ProductForm(barcode = barcode))) }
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
        if (!found) ed.copy(errors = listOf("Nie znalazłem w tekście żadnych liczb (np. „kalorie 250, białko 12, tłuszcz 5, węglowodany 30”)."))
        else {
            val notes = parse.warnings.toMutableList()
            if (parse.missingRequired.isNotEmpty()) notes += "Nie znalazłem: ${parse.missingRequired.joinToString()} — uzupełnij ręcznie."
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
                        if (r.parse.missingRequired.isNotEmpty()) notes += "Nie odczytałem: ${r.parse.missingRequired.joinToString()} — uzupełnij ręcznie."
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

    class Factory(private val repo: ProductRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ProductsViewModel(repo) as T
    }
}
