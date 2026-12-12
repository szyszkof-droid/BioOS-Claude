package com.bioos.ui.newui

import com.bioos.domain.dishes.MealType
import com.bioos.domain.format.PolishNumbers
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

/**
 * Stan tymczasowego wyboru wielu produktów do dziennika — przechowywany poza kompozycją ekranu Produkty,
 * aby przypadkowe przełączenie dolnej zakładki nie kasowało wybranych produktów ani wpisanych ilości.
 */
data class BatchLogDraft(
    val meal: MealType? = null,
    val selected: List<ProductData> = emptyList(),
    val amounts: Map<String, String> = emptyMap(),
    val portions: Map<String, String> = emptyMap(),
    val inBatchMode: Boolean = false,
    val query: String = ""
)

object BatchLogDraftStore {
    private val _state = MutableStateFlow(BatchLogDraft())
    val state: StateFlow<BatchLogDraft> = _state.asStateFlow()

    fun update(block: (BatchLogDraft) -> BatchLogDraft) {
        _state.update(block)
    }

    fun clear() {
        _state.value = BatchLogDraft()
    }

    fun hasUnsavedItems(): Boolean = _state.value.selected.isNotEmpty()
}

/** Stabilny klucz produktu na liście zbiorczej (obsługuje również produkty jeszcze niezapisane w bazie z id == 0L). */
fun batchProductKey(p: ProductData): String =
    if (p.id != 0L) "id:${p.id}"
    else "tmp:${p.source}|${p.barcode.orEmpty()}|${p.name.lowercase()}|${p.brand?.lowercase().orEmpty()}"

fun isSameBatchProduct(a: ProductData, b: ProductData): Boolean =
    (a.id != 0L && b.id != 0L && a.id == b.id) ||
        (!a.barcode.isNullOrBlank() && a.barcode == b.barcode) ||
        (a.name.equals(b.name, ignoreCase = true) && a.brand.orEmpty().equals(b.brand.orEmpty(), ignoreCase = true))

private val DRY_GRAIN_STEMS = listOf("ryz", "makaron", "kasz", "platki", "owsian", "quinoa", "komosa", "kuskus", "bulgur", "pęczak", "peczak")

/**
 * Ostrzeżenie o podejrzanie wysokiej porcji suchego produktu sypkiego (ryż/makaron/kasza przed ugotowaniem)
 * albo wyjątkowo kalorycznej pojedynczej pozycji (> 700 kcal). Nie blokuje zapisu.
 */
fun portionSanityWarning(product: ProductData, grams: Double): String? {
    if (!grams.isFinite() || grams <= 0.0) return null
    val kcal = product.nutrients.kcal * grams / 100.0
    val norm = PolishText.normalize("${product.displayName} ${product.name}")
    val isDryGrain = product.nutrients.kcal >= 280.0 &&
        !norm.contains("gotowan") && !norm.contains("cooked") &&
        DRY_GRAIN_STEMS.any { norm.contains(it) }
    val gTxt = PolishNumbers.trimmed(Math.round(grams * 10.0) / 10.0)
    if (isDryGrain && grams >= 120.0) {
        return "Uwaga: $gTxt g suchego produktu to ${kcal.roundToInt()} kcal — sprawdź, czy nie chodziło o wagę po ugotowaniu."
    }
    if (kcal > 700.0) {
        return "Uwaga: ta porcja ma ${kcal.roundToInt()} kcal — sprawdź, czy gramatura ($gTxt g) jest właściwa."
    }
    return null
}
