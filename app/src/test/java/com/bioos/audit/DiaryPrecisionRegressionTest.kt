package com.bioos.audit

import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.nutrition.LogEdit
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.IngredientsJson
import org.junit.Assert.*
import org.junit.Test

class DiaryPrecisionRegressionTest {
    private fun row(name: String) = NutritionLogEntity(
        id = 14, dayKey = "2026-02-02", timestampMs = 20, mealDescription = name,
        calories = 80, proteinG = 3, fatG = 2, carbsG = 12
    )
    private fun checkLabel(label: String, numeric: String) {
        val x = requireNotNull(LogEdit.parse(label))
        assertEquals(numeric, LogEdit.fmt(x.amount))
        assertEquals(label, LogEdit.describe(x))
    }

    @Test fun eighth() = checkLabel("Danie (0,125 z 4 porcji)", "0,125")
    @Test fun verySmallServing() = checkLabel("Pasta (0,025 z 2 porcji ~)", "0,025")
    @Test fun eighthInGrams() = checkLabel("Krem: 68,125 g", "68,125")
    @Test fun exactQuarter() = checkLabel("Sałatka (0,25 z 3 porcji)", "0,25")
    @Test fun oneDecimal() = checkLabel("Sałatka (1,5 z 3 porcji)", "1,5")
    @Test fun wholeAmount() = checkLabel("Deser (105 g z 410 g ~)", "105")

    @Test fun renameOnly() {
        val before = row("Mieszanka (0,015 z 2 porcji)")
        val expected = before.copy(mealDescription = "Śniadanie (0,015 z 2 porcji)")
        assertEquals(expected, LogEdit.rename(before, "Śniadanie"))
    }
    @Test fun twoEditsPreserveProportionalEnergy() {
        val start = row("Leczo (0,5 z 2 porcji)")
        val first = (LogEdit.rescale(start, .25) as LogEdit.Result.Ok).log
        val second = (LogEdit.rescale(first, 1.0) as LogEdit.Result.Ok).log
        assertEquals(40, first.calories)
        assertEquals(160, second.calories)
    }
    @Test fun cancelledRename() {
        val start = row("Pesto (0,375 z 2 porcji)")
        assertEquals(start, LogEdit.rename(start, "  "))
    }
    @Test fun avoidZeroIngredientFromPositiveAmount() {
        val json = IngredientsJson.encode(listOf(IngredientRef(5, "Pieprz", .3)))
        val result = IngredientsJson.decode(LogEdit.scaleIngredients(json, .12))
        assertEquals(.036, requireNotNull(result).single().grams, 0.000001)
    }
    @Test fun zeroScaleRejected() {
        assertTrue(LogEdit.rescale(row("Kasza: 30 g"), 0.0) is LogEdit.Result.Error)
    }
}
