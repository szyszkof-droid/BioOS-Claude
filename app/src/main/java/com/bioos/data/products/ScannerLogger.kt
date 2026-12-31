package com.bioos.data.products

import com.bioos.domain.products.matchesScanSelection
import com.bioos.data.dishes.DishService
import com.bioos.data.dishes.LogMealResult
import com.bioos.domain.dishes.MealType
import com.bioos.domain.products.DiaryDecision
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ScannerDiary

sealed class ScanLogResult {
    /** [todayKcal] = suma dnia po zapisie (null = nie udało się odczytać; wtedy UI nie pokazuje sumy). */
    data class Added(val logId: Long, val description: String, val kcal: Int, val todayKcal: Int?, val estimate: Boolean) : ScanLogResult()
    data class Rejected(val message: String) : ScanLogResult()
}

/**
 * „Dodaj do dziennika” ze skanera/wyszukiwania (2f3): jedna droga zapisu = silnik dań ([DishService.logProductGrams] → `logDraft`, produkt porcjowy → `logProductPortions`),
 * czas wpisu = teraz (tylko dziś), cofnięcie = [DishService.undoLog]. Niczego nie liczy sam.
 */
class ScannerLogger(
    private val dishes: DishService,
    private val adopt: (suspend (ProductData) -> ProductData?)? = null,
    private val todayKcal: suspend () -> Int?
) {
    suspend fun add(p: ProductData, ready: DiaryDecision.Ready, meal: MealType): ScanLogResult =
        when (val result = addEntry(p, ready, meal)) {
            is ScanLogResult.Added -> result.copy(todayKcal = todayAfterSave())
            is ScanLogResult.Rejected -> result
        }

    internal suspend fun todayAfterSave(): Int? = runCatching { todayKcal() }.getOrNull()

    internal suspend fun addEntry(p: ProductData, ready: DiaryDecision.Ready, meal: MealType): ScanLogResult {
        if ((ready.grams == null) == (ready.portions == null) || p.portionBased != (ready.portions != null))
            return ScanLogResult.Rejected("Sprawdź jednostkę produktu i podaj ilość ponownie.")
        val persisted = if (p.id != 0L) p else adopt?.invoke(p)
            ?: return ScanLogResult.Rejected("Nie udało się zapisać produktu „${p.displayName}” — dane są niespójne.")
        if (!p.matchesScanSelection(persisted, ready))
            return ScanLogResult.Rejected("Karta produktu różni się od podglądu. Sprawdź wariant i potwierdź ponownie.")
        val r = when {
            ready.portions != null -> dishes.logProductPortions(persisted.id, ready.portions, meal, expected = persisted)
            ready.grams != null -> dishes.logProductGrams(persisted.id, ready.grams, meal, expected = persisted)
            else -> return ScanLogResult.Rejected("Podaj ilość.")
        }
        return when (r) {
            is LogMealResult.Rejected -> ScanLogResult.Rejected(r.message)
            is LogMealResult.Logged -> ScanLogResult.Added(r.logId, r.entry.description, r.entry.kcal, null, !ScannerDiary.confirmedEntry(persisted))
        }
    }

    /** Cofnięcie dopiero co dodanego wpisu (okno 8 s pilnuje UI); false = wpisu już nie ma. */
    suspend fun undo(logId: Long): Boolean = dishes.undoLog(logId)
}
