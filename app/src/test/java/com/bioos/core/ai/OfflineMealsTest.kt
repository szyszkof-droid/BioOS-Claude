package com.bioos.core.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Brak wymyślonych liczb odżywczych: niepełny wpis jest odrzucany, offline zostało tylko to, co nie ma liczb. */
class OfflineMealsTest {
    private val full = "{\"mealName\":\"Jajecznica\",\"calories\":450,\"proteinG\":30,\"fatG\":30,\"carbsG\":5}"

    @Test fun `wpis z AI bez kalorii lub dowolnego makro jest odrzucany - zadnych wartosci domyslnych`() {
        assertNotNull(AiParsers.parseNutritionJsonOrNull("d", "x", full))
        for (key in listOf("calories", "proteinG", "fatG", "carbsG")) {
            val j = JSONObject(full); j.remove(key)
            assertNull("brak $key", AiParsers.parseNutritionJsonOrNull("d", "x", j.toString()))
        }
        assertNull(AiParsers.parseNutritionJsonOrNull("d", "x", "{\"mealName\":\"x\",\"calories\":450,\"proteinG\":\"brak\",\"fatG\":3,\"carbsG\":4}"))   // nieczytelna liczba = brak
        assertNotNull(AiParsers.parseNutritionJsonOrNull("d", "x", "{\"mealName\":\"x\",\"calories\":450,\"proteinG\":0,\"fatG\":0,\"carbsG\":100}"))     // zero PODANE to dane
    }

    @Test fun `tablica posilkow - niepelne pozycje pomijane, kompletne zostaja, same niepelne to pusta lista`() {
        val raw = "{\"meals\":[{\"mealName\":\"A\",\"calories\":300,\"proteinG\":10,\"fatG\":10},{\"mealName\":\"B\",\"calories\":200,\"proteinG\":5,\"fatG\":5,\"carbsG\":20}]}"
        val list = AiParsers.parseMealsArray("d", raw)!!
        assertEquals(listOf("B"), list.map { it.mealDescription })
        assertTrue(AiParsers.parseMealsArray("d", "{\"meals\":[{\"mealName\":\"A\",\"calories\":300}]}")!!.isEmpty())
    }

    @Test fun `sesja kuchenna i danie z AI - brak makro lub wagi to odrzucenie, a nie 400 kcal i 350 g`() {
        val noWeight = "{\"suggestedDishName\":\"Zupa\",\"cleanedIngredients\":\"x\",\"calories\":300,\"proteinG\":10,\"fatG\":10,\"carbsG\":30}"
        assertNull(AiParsers.parseKitchenExtraction(noWeight, "x"))
        assertNull(AiParsers.parseKitchenExtraction("{\"totalWeightGrams\":300,\"calories\":300,\"proteinG\":10}", "x"))
        assertNotNull(AiParsers.parseKitchenExtraction(noWeight.dropLast(1) + ",\"totalWeightGrams\":300}", "x"))
        assertNull(AiParsers.parseSavedDish(noWeight, "Zupa", "x", null))                                   // bez wagi dania i bez wagi od użytkownika
        assertEquals(250, AiParsers.parseSavedDish(noWeight, "Zupa", "x", 250)!!.totalWeightGrams)         // waga od użytkownika wystarcza
        assertNull(AiParsers.parseSavedDish("{\"totalWeightGrams\":300,\"calories\":300}", "Zupa", "x", 250))
    }

    @Test fun `jadlospis dnia - pozycje bez kcal i makro pomijane, brak kompletnych to null`() {
        val ok = "{\"slot\":\"Obiad\",\"title\":\"A\",\"ingredients\":\"x\",\"calories\":700,\"proteinG\":50,\"fatG\":20,\"carbsG\":70}"
        val bad = "{\"slot\":\"Kolacja\",\"title\":\"B\",\"ingredients\":\"x\",\"calories\":500}"
        assertEquals(listOf("A"), AiParsers.parseFullDayMenu("{\"meals\":[$ok,$bad]}", false)!!.meals.map { it.title })
        assertNull(AiParsers.parseFullDayMenu("{\"meals\":[$bad]}", false))
    }

    @Test fun `offline zostal tylko podzial przepisu na kroki - bez katalogu produktow, porcji, jadlospisow i tekstow z kcal`() {
        assertEquals(listOf("Przygotuj wszystkie składniki: 200 g mąki.", "Wymieszaj.", "Piecz."), OfflineMeals.splitRecipeTextIntoStepsOffline("• 200 g mąki\n1. Wymieszaj.\n2. Piecz."))
        val methods = OfflineMeals::class.java.declaredMethods.map { it.name }.filter { !it.contains('$') }
        assertEquals(listOf("splitRecipeTextIntoStepsOffline"), methods)
        val src = File("src/main/java/com/bioos/core/ai/OfflineMeals.kt").readText()
        assertFalse(Regex("FoodPer100g|polishFoodCatalog|GeneratedDayMeal|kcal \\||\\bkcal\\b.*[0-9]|120\\.0|300 \\* ratio").containsMatchIn(src.substringAfter("object OfflineMeals")))
    }

    @Test fun `w kodzie produkcyjnym AI nie ma stalych domyslnych kalorii, makro ani wag`() {
        val parsers = File("src/main/java/com/bioos/core/ai/AiParsers.kt").readText()
        val consts = Regex("extractNum\\((?:j|m), \"(?:calories|kcal|proteinG|fatG|carbsG|totalWeightGrams)\"(?:, ([-0-9.]+))?\\)").findAll(parsers).map { it.groupValues[1] }.toList()
        assertTrue(consts.isNotEmpty()); assertTrue(consts.all { it.isEmpty() || it == "0.0" })
        val bridge = File("src/main/java/com/bioos/core/ai/AiBridge.kt").readText()
        assertFalse(bridge.contains("OfflineMeals.parseMeal") || bridge.contains("OfflineMeals.buildOffline") || bridge.contains("OfflineMeals.suggest") || bridge.contains("OfflineMeals.createPortion"))
        assertTrue(AiMessages.INCOMPLETE.contains("nic nie zapisano") && AiMessages.NO_AI_SUGGESTION.contains("Moich dań i przepisów"))
    }
}
