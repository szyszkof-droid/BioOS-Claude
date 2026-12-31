package com.bioos.domain.kitchen

import com.bioos.domain.products.ProductData

/** Wynik wspólnego rozstrzygacza składników (słownik + rozpoznawacz + pamięć wyborów + wykluczenia). Produkty w [Sure] i [Choose] mają id (zapisane w bazie produktów) albo 0 dla kandydatów z katalogu. */
sealed class SharedResolution {
    /** [isDefault] = jawny wpis domyślny słownika (przyprawa): oznaczamy „!”. */
    data class Sure(val product: ProductData, val isDefault: Boolean = false, val note: String? = null,
                    val verifiedByIndex: Boolean = false) : SharedResolution()
    /** [note] = wyjaśnienie (np. „brak danych” dla wariantów bez typowego rekordu): przy niepustej nocie wybór jest pokazywany ZAWSZE, także gdy jest jedna opcja. */
    data class Choose(val options: List<ProductData>, val note: String? = null,
                      val verifiedByIndex: Boolean = false) : SharedResolution()
    data class Excluded(val reason: String) : SharedResolution()
    object Unknown : SharedResolution()
}

/** Implementacje katalogowe rozdzielają odczyt od adopcji i sprawdzają bieżący profil. */
interface CatalogResolver : SharedResolver {
    override suspend fun preview(phrase: String): SharedResolution
    fun conflict(product: ProductData): FoodExclusion?
}

/** JEDEN rozstrzygacz nazw składników dla czatu Kuchni i importu przepisu (implementacja: StrictIngredientMatcher). Słownik jest nadrzędny w obu ścieżkach. */
fun interface SharedResolver {
    suspend fun resolve(phrase: String): SharedResolution
    /** Osobna ścieżka tylko do odczytu. Brak implementacji nie upoważnia do zapisu. */
    suspend fun preview(phrase: String): SharedResolution = SharedResolution.Unknown
}
