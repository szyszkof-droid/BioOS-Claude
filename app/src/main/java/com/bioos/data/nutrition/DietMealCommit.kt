package com.bioos.data.nutrition

import androidx.room.withTransaction
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.products.checkedDietRecord
import com.bioos.domain.products.DietProductConflict
import com.bioos.domain.nutrition.AiMenuIngredients
import com.bioos.domain.nutrition.EditableMenuIngredient
import com.bioos.domain.nutrition.EstimateSource

internal class DietPreviewChanged : IllegalStateException(
    "Dane produktu zmieniły się. Sprawdź ponownie składniki i wartości przed zatwierdzeniem."
)

internal data class SavedDietMeal(val calories: Int, val description: String)

/**
 * Wyłącznie po zatwierdzeniu posiłku. Ewentualna wycena tekstu kończy się przed transakcją.
 * Katalog i dziennik używają tej samej bazy. Błąd adopcji wycofuje także wcześniejsze produkty.
 */
internal suspend fun BioDatabase.commitDietMeal(
    catalog: ProductCatalog,
    matched: List<EditableMenuIngredient>,
    estimate: NutritionLogEntity?,
    dayKey: String,
    now: Long,
    title: String,
    mealType: String?,
    original: NutritionLogEntity?
): SavedDietMeal = withTransaction {
    val dao = bioDao()
    if (original != null && dao.getNutritionLog(original.id) != original) {
        error("Wpis zmienił się lub został usunięty. Otwórz go ponownie i sprawdź wartości.")
    }
    val entries = mutableListOf<NutritionLogEntity>()
    val refs = mutableListOf<IngredientRef>()
    val stored = matched.map { row ->
        val p = checkNotNull(row.product)
        // Sprawdzenie i zapis muszą widzieć ten sam stan Room. Wyjątek wycofuje również wcześniejsze adopcje.
        if (!row.isDbMatched) throw DietPreviewChanged()
        val current = try {
            p.checkedDietRecord(catalog.existingForDiet(p))
        } catch (_: DietProductConflict) {
            throw DietPreviewChanged()
        }
        val expectedId = p.id.takeIf { it > 0 } ?: row.previewCatalogId
        if (expectedId != null && current != p.copy(id = expectedId)) throw DietPreviewChanged()
        val saved = current ?: catalog.adopt(p)
        check(saved != null && saved.id > 0) { "Nie udało się zapisać produktu „${p.displayName}”." }
        try {
            p.checkedDietRecord(saved)
        } catch (_: DietProductConflict) {
            throw DietPreviewChanged()
        }
        if (saved.nutrients != p.nutrients || saved.micro != p.micro ||
            (current != null && (saved.name != p.name || saved.brand != p.brand))) throw DietPreviewChanged()
        refs += IngredientRef(saved.id, saved.displayName, checkNotNull(row.parsedGrams))
        row.copy(product = saved)
    }
    val description = refs.joinToString(", ") { "${it.name} ${AiMenuIngredients.formatGrams(it.grams)} g" }
    if (stored.isNotEmpty()) {
        val exact = AiMenuIngredients.sumExactDbItems(stored)
        entries += NutritionLogEntity(
            dayKey = dayKey, timestampMs = now,
            mealDescription = if (estimate == null && title.isNotBlank()) "$title ($description)" else description,
            calories = exact.kcal, proteinG = exact.proteinG, fatG = exact.fatG, carbsG = exact.carbsG,
            fiberG = exact.fiberG, potassiumMg = exact.potassiumMg, magnesiumMg = exact.magnesiumMg,
            sodiumMg = exact.sodiumMg, zincMg = exact.zincMg, seleniumMcg = exact.seleniumMcg,
            vitaminDIu = exact.vitaminDIu, omega3Mg = exact.omega3Mg,
            estimateSource = EstimateSource.DATABASE, estimateConfirmed = true,
            ingredientsJson = IngredientsJson.encode(refs), mealType = mealType
        )
    }
    estimate?.let { entries += it.copy(id = 0, timestampMs = now + 1, mealType = mealType) }
    check(entries.isNotEmpty()) { "Brak składników do zapisania." }
    entries.forEachIndexed { index, entry ->
        if (original == null) dao.insertNutritionLog(entry)
        else {
            val updated = entry.copy(dayKey = original.dayKey, timestampMs = original.timestampMs + index)
            if (index == 0) dao.updateNutritionLog(updated.copy(id = original.id))
            else dao.insertNutritionLog(updated)
        }
    }
    SavedDietMeal(entries.sumOf { it.calories }, description)
}
