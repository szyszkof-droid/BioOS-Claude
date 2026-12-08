package com.bioos.data.products

import com.bioos.domain.products.ProductData

/**
 * Wynik skanu/wpisanego EAN w postaci gotowej do pokazania na planszy skanera (2f1). Mapowanie 1:1 z [LookupResult] — droga zapisu (zapis niepotwierdzonego produktu w „Moich produktach”)
 * zostaje w [ProductRepository.lookupBarcode]; tu nic się nie zapisuje.
 */
sealed class ScanView {
    enum class Kind { LOCAL, FETCHED }

    /** Produkt znaleziony (własny/zbuforowany albo świeżo pobrany i zapisany jako „do potwierdzenia”). */
    data class Found(val product: ProductData, val kind: Kind, val note: String) : ScanView()

    /** Kodu nie ma w bazach albo dane są niekompletne: plansza przełącza na zakładkę „Etykieta” z przeniesionym [code]. */
    data class Unknown(val code: String, val note: String) : ScanView()

    data class Failed(val message: String) : ScanView()

    companion object {
        fun from(r: LookupResult, code: String): ScanView = when (r) {
            is LookupResult.Local -> Found(r.product, Kind.LOCAL, "Masz już ten produkt w Moich produktach.")
            is LookupResult.Fetched -> Found(r.product, Kind.FETCHED, "Znaleziono w bazie — zapisano w Moich produktach jako „do potwierdzenia”. Sprawdź liczby z opakowaniem.")
            is LookupResult.NotFound -> Unknown(r.barcode.ifBlank { code }, "Kodu ${r.barcode.ifBlank { code }} nie ma w żadnej bazie — dodaj produkt ze zdjęć etykiety.")
            is LookupResult.Incomplete -> Unknown(r.barcode.ifBlank { code }, "„${r.name}” jest w Open Food Facts bez kompletnych wartości — uzupełnij je ze zdjęć etykiety.")
            is LookupResult.Failed -> Failed(r.message)
        }
    }
}
