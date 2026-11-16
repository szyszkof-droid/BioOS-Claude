package com.bioos.core.ai

import com.bioos.data.db.SavedDishEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineMealsTest {

    @Test fun `szacunek offline z katalogu jest oznaczony jako niepotwierdzony i czeka na AI`() {
        val e = OfflineMeals.parseMealOfflineFallback("2026-03-22", "200g piersi z kurczaka")
        assertEquals("OFFLINE", e.estimateSource); assertFalse(e.estimateConfirmed); assertTrue(e.needsAiSync)
    }

    @Test fun `jadlospis offline ma zrodlo OFFLINE`() {
        assertEquals("OFFLINE", OfflineMeals.buildOfflineFullDayMenu(2800, true).estimateSource)
        assertEquals("OFFLINE", OfflineMeals.buildOfflineFullDayMenu(2800, false).estimateSource)
    }

    @Test fun `porcja z dania dziedziczy status dania - szacunek pozostaje szacunkiem, potwierdzone zostaje potwierdzone`() {
        fun dish(src: String, ok: Boolean) = SavedDishEntity(
            dishName = "Kurczak", ingredientsSummary = "x", totalWeightGrams = 400, totalCalories = 800, totalProteinG = 70,
            totalFatG = 20, totalCarbsG = 60, estimateSource = src, estimateConfirmed = ok
        )
        val pending = OfflineMeals.createPortionLogFromSavedDish("d", dish("AI", false), 200)
        assertEquals("AI", pending.estimateSource); assertFalse(pending.estimateConfirmed); assertEquals(400, pending.calories)
        val done = OfflineMeals.createPortionLogFromSavedDish("d", dish("USER", true), 100)
        assertEquals("USER", done.estimateSource); assertTrue(done.estimateConfirmed); assertEquals(200, done.calories)
    }
}
