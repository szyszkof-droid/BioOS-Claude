package com.bioos.core.ai

import com.bioos.core.config.AiProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AiParsersTest {

    // ---------- obiekt JSON z tekstu modelu ----------
    @Test fun `JSON w bloku markdown i z tekstem dookola jest wyciagany`() {
        val raw = "Oto wynik:\n```json\n{\"calories\": 350, \"mealName\": \"Jajecznica\"}\n```\nSmacznego!"
        assertEquals(350, AiParsers.extractJsonObject(raw).getInt("calories"))
    }

    @Test fun `tekst bez nawiasow klamrowych to wyjatek, a nie ciche puste dane`() {
        assertThrows(Exception::class.java) { AiParsers.extractJsonObject("brak json") }
    }

    // ---------- liczby ----------
    @Test fun `liczba - z liczby, z tekstu z przecinkiem i jednostka, domyslna przy braku lub smieciach`() {
        val j = JSONObject("""{"a": 12.5, "b": "ok. 350 kcal", "c": "2,5 g", "d": "brak", "e": null}""")
        assertEquals(12.5, AiParsers.extractNum(j, "a"), 1e-9)
        assertEquals(350.0, AiParsers.extractNum(j, "b"), 1e-9)
        assertEquals(2.5, AiParsers.extractNum(j, "c"), 1e-9)
        assertEquals(7.0, AiParsers.extractNum(j, "d", 7.0), 1e-9)
        assertEquals(9.0, AiParsers.extractNum(j, "nie_ma", 9.0), 1e-9)
        assertEquals(0.0, AiParsers.extractNum(j, "e"), 1e-9)
    }

    // ---------- pojedynczy posiłek ----------
    @Test fun `posilek - pelne pola, tytul z modelu wygrywa z zapasowym`() {
        val raw = """{"mealName":"Owsianka z bananem","calories":420,"proteinG":18,"fatG":9,"carbsG":65,"fiberG":8,"potassiumMg":700,"magnesiumMg":120,"sodiumMg":90,"zincMg":2.5,"seleniumMcg":15,"vitaminDIu":0,"omega3Mg":30}"""
        val e = AiParsers.parseNutritionJsonOrNull("2026-03-22", "tekst uzytkownika", raw, nowMs = 1234)!!
        assertEquals("Owsianka z bananem", e.mealDescription)
        assertEquals(420, e.calories); assertEquals(18, e.proteinG); assertEquals(9, e.fatG); assertEquals(65, e.carbsG)
        assertEquals(2.5f, e.zincMg, 1e-6f); assertEquals(1234, e.timestampMs); assertEquals("2026-03-22", e.dayKey)
        assertFalse(e.needsAiSync)
    }

    @Test fun `posilek - brak tytulu bierze tekst uzytkownika, a bez niego Posilek`() {
        assertEquals("jabłko", AiParsers.parseNutritionJsonOrNull("d", "  jabłko ", """{"calories":95,"proteinG":0,"fatG":0,"carbsG":23}""")!!.mealDescription)
        assertEquals("Posilek", AiParsers.parseNutritionJsonOrNull("d", "", """{"calories":95,"proteinG":0,"fatG":0,"carbsG":23}""")!!.mealDescription)
    }

    @Test fun `posilek - alias kcal i kcal jako tekst`() {
        val e = AiParsers.parseNutritionJsonOrNull("d", "x", """{"kcal":"ok. 210","proteinG":10,"fatG":5,"carbsG":30}""")!!
        assertEquals(210, e.calories); assertEquals(10, e.proteinG); assertEquals(30, e.carbsG)
    }

    @Test fun `posilek - kalorie ujemne lub brak pola calories i kcal to null, zero podane przez model jest dozwolone`() {
        assertNull(AiParsers.parseNutritionJsonOrNull("d", "x", """{"calories": -5,"proteinG":1,"fatG":1,"carbsG":1}"""))
        assertNull(AiParsers.parseNutritionJsonOrNull("d", "x", """{"proteinG": 10,"fatG":1,"carbsG":1}"""))
        assertEquals(0, AiParsers.parseNutritionJsonOrNull("d", "x", """{"mealName":"Woda","calories":0,"proteinG":0,"fatG":0,"carbsG":0}""")!!.calories)
    }

    @Test fun `posilek - smieci, pusty tekst i uszkodzony JSON to null`() {
        assertNull(AiParsers.parseNutritionJsonOrNull("d", "x", "Przepraszam, nie mogę tego policzyć."))
        assertNull(AiParsers.parseNutritionJsonOrNull("d", "x", ""))
        assertNull(AiParsers.parseNutritionJsonOrNull("d", "x", "{\"calories\": 300, "))
    }

    @Test fun `posilek - JSON otoczony tekstem i zagniezdzony obiekt`() {
        val raw = "Wynik: {\"mealName\":\"Kanapka\",\"calories\":310,\"proteinG\":14,\"fatG\":9,\"carbsG\":30} koniec"
        assertEquals(310, AiParsers.parseNutritionJsonOrNull("d", "x", raw)!!.calories)
    }

    // ---------- posiłki z całego dnia ----------
    @Test fun `tablica posilkow - kolejne znaczniki czasu, nazwa zapasowa, niepelne pozycje pominiete`() {
        val raw = """{"meals":[{"mealName":"Śniadanie","calories":500,"proteinG":30,"fatG":12,"carbsG":50},{"calories":700,"proteinG":40,"fatG":20,"carbsG":80},{"mealName":"Niepełne","calories":100}]}"""
        val l = AiParsers.parseMealsArray("d", raw, nowMs = 1000)!!
        assertEquals(2, l.size)
        assertEquals(1000, l[0].timestampMs); assertEquals(1001, l[1].timestampMs)
        assertEquals("Śniadanie", l[0].mealDescription); assertEquals(30, l[0].proteinG); assertEquals(12, l[0].fatG)
        assertEquals("Posiłek z czatu #2", l[1].mealDescription); assertEquals(700, l[1].calories)
    }

    @Test fun `tablica posilkow - pusta tablica to pusta lista, zly format to null`() {
        assertEquals(emptyList<Any>(), AiParsers.parseMealsArray("d", """{"meals":[]}"""))
        assertNull(AiParsers.parseMealsArray("d", """{"inne":1}"""))
        assertNull(AiParsers.parseMealsArray("d", "nie json"))
    }

    // ---------- sesja kuchenna ----------
    @Test fun `sesja kuchenna - wynik z modelu, minimalna waga 30 g`() {
        val raw = """{"suggestedDishName":"Naleśniki","cleanedIngredients":"mąka 100 g, mleko 200 ml","totalWeightGrams":5,"calories":640,"proteinG":22,"fatG":20,"carbsG":80}"""
        val r = AiParsers.parseKitchenExtraction(raw, "surowy")!!
        assertEquals("Naleśniki", r.suggestedDishName); assertEquals("mąka 100 g, mleko 200 ml", r.cleanedIngredients)
        assertEquals(30, r.totalWeightGrams); assertEquals(640, r.calories); assertEquals(22, r.proteinG)
        assertEquals(0, r.seleniumMcg) // brak mikro w odpowiedzi = brak danych (0 bez zmyślonej wartości domyślnej)
    }

    @Test fun `sesja kuchenna - brak nazw uzywa zapasowych, uszkodzony JSON to null`() {
        val r = AiParsers.parseKitchenExtraction("""{"mealName":"jajko","calories":80,"proteinG":6,"fatG":5,"carbsG":1,"totalWeightGrams":60}""", "surowy zapis")!!
        assertEquals("Danie z kuchni", r.suggestedDishName); assertEquals("jajko", r.cleanedIngredients); assertEquals(60, r.totalWeightGrams)
        assertEquals("surowy zapis", AiParsers.parseKitchenExtraction("""{"calories":80,"proteinG":6,"fatG":5,"carbsG":1,"totalWeightGrams":60}""", "surowy zapis")!!.cleanedIngredients)
        assertNull(AiParsers.parseKitchenExtraction("brak json", "x"))
    }

    // ---------- kroki przepisu ----------
    @Test fun `kroki przepisu - puste teksty pomijane, kolejnosc zachowana`() {
        assertEquals(listOf("Przygotuj składniki", "Wymieszaj"), AiParsers.parseRecipeSteps("""{"steps":["Przygotuj składniki","  ","Wymieszaj",""]}"""))
    }

    @Test fun `kroki przepisu - pusta tablica to pusta lista (wywolujacy przechodzi na podzial offline), blad to null`() {
        assertEquals(emptyList<String>(), AiParsers.parseRecipeSteps("""{"steps":[]}"""))
        assertNull(AiParsers.parseRecipeSteps("""{"kroki":[]}"""))
        assertNull(AiParsers.parseRecipeSteps("nic"))
    }

    // ---------- jadłospis ----------
    @Test fun `jadlospis - nazwa zapasowa slotu i lista zakupow, pozycje bez makro pominiete`() {
        val raw = """{"shoppingList":"jajka, ryż","meals":[{"slot":"Śniadanie","title":"Jajecznica","ingredients":"3 jajka","calories":520,"proteinG":30,"fatG":30,"carbsG":4},{"title":"Obiad","calories":600,"proteinG":35,"fatG":18,"carbsG":65},{"title":"Pusta"}]}"""
        val m = AiParsers.parseFullDayMenu(raw, isVegetarian = true)!!
        assertTrue(m.isVegetarian); assertEquals("jajka, ryż", m.shoppingList); assertEquals(2, m.meals.size)
        assertEquals(520, m.meals[0].calories); assertEquals("Posilek 2", m.meals[1].slot); assertEquals(600, m.meals[1].calories)
    }

    @Test fun `jadlospis - pusta lista posilkow i zly JSON to null`() {
        assertNull(AiParsers.parseFullDayMenu("""{"meals":[]}""", false))
        assertNull(AiParsers.parseFullDayMenu("""{"shoppingList":"x"}""", false))
        assertNull(AiParsers.parseFullDayMenu("nic", false))
    }

    // ---------- własne danie ----------
    @Test fun `danie - waga podana przez uzytkownika ma pierwszenstwo, zerowa jest ignorowana`() {
        val raw = """{"cleanIngredients":"kurczak 300 g, ryż 100 g","totalWeightGrams":420,"calories":800,"proteinG":70,"fatG":20,"carbsG":60}"""
        val d = AiParsers.parseSavedDish(raw, " Kurczak z ryżem ", "tekst", explicitTotalGrams = 500)!!
        assertEquals("Kurczak z ryżem", d.dishName); assertEquals(500, d.totalWeightGrams); assertEquals(800, d.totalCalories)
        assertEquals(420, AiParsers.parseSavedDish(raw, "x", "tekst", explicitTotalGrams = 0)!!.totalWeightGrams)
        assertEquals(420, AiParsers.parseSavedDish(raw, "x", "tekst", explicitTotalGrams = null)!!.totalWeightGrams)
    }

    @Test fun `danie - pusta nazwa to Moje Danie, brak skladnikow bierze tekst uzytkownika, zly JSON to null`() {
        val d = AiParsers.parseSavedDish("""{"calories":300,"proteinG":20,"fatG":10,"carbsG":30,"totalWeightGrams":400}""", "  ", " jajka, ser ", null)!!
        assertEquals("Moje Danie", d.dishName); assertEquals("jajka, ser", d.ingredientsSummary); assertEquals(400, d.totalWeightGrams)
        assertNull(AiParsers.parseSavedDish("nic", "x", "y", null))
    }

    // ---------- odpowiedzi dostawców ----------
    @Test fun `OpenAI - tekst z output_text, z wielu czesci, a awaryjnie z pola output_text lub komunikat`() {
        val body = """{"output":[{"type":"reasoning"},{"type":"message","content":[{"type":"output_text","text":"Czesc "},{"type":"output_text","text":"swiecie"}]}]}"""
        assertEquals("Czesc swiecie", AiParsers.extractOpenAiText(body))
        assertEquals("zapas", AiParsers.extractOpenAiText("""{"output_text":"zapas"}"""))
        assertEquals("Brak odpowiedzi.", AiParsers.extractOpenAiText("""{"output":[]}"""))
    }

    @Test fun `Groq i Gemini - tekst z odpowiedzi, uszkodzona odpowiedz to wyjatek`() {
        assertEquals("ok", AiParsers.extractChatCompletionText("""{"choices":[{"message":{"content":"ok"}}]}"""))
        assertEquals("tak", AiParsers.extractGeminiText("""{"candidates":[{"content":{"parts":[{"text":"tak"}]}}]}"""))
        assertThrows(Exception::class.java) { AiParsers.extractChatCompletionText("""{"error":"x"}""") }
        assertThrows(Exception::class.java) { AiParsers.extractGeminiText("""{"candidates":[]}""") }
    }

    // ---------- dostawcy: żadnych założeń o nazwach modeli ----------
    @Test fun `pusta nazwa modelu to jawny blad z podpowiedzia, bez wywolania sieci`() {
        val p = AiProviders { "" }
        for (provider in AiProvider.entries) {
            val r = p.callProviderText(provider, "  ", "klucz", "i", "p", false)
            assertTrue("$provider: $r", r.isFailure && r.exceptionOrNull()!!.message!!.contains("Nie wpisano nazwy modelu"))
        }
    }

    @Test fun `zapasowy klucz Groq bez nazwy modelu w ustawieniach to jawny blad, a bez zadnego klucza komunikat o kluczu`() {
        val p = AiProviders { "" }
        val r = p.callWithGroqBackup(AiProvider.GEMINI, "model", "", "gsk_klucz", "i", "p", false)
        assertTrue(r.exceptionOrNull()!!.message!!.contains("Nie wpisano nazwy modelu"))
        val none = p.callWithGroqBackup(AiProvider.GEMINI, "model", "", "", "i", "p", false)
        assertEquals("Brak klucza API — wpisz go w Ustawieniach.", none.exceptionOrNull()!!.message)
        assertTrue(p.callVision(AiProvider.OPENAI, "", "k", "p", "b64").isFailure)
        assertTrue(p.callGroqBackupVision("k", "p", "b64").exceptionOrNull()!!.message!!.contains("Groq"))
    }

    // ---------- prompty: liczby celu pochodzą z kodu ----------
    @Test fun `prompt czatu zawiera cel z aplikacji i zakaz liczenia makro przez model`() {
        val s = AiPrompts.chatSystem("masa", 2900, 160)
        assertTrue(s, "2900 kcal" in s && "160g" in s && "nie licz kalorii ani makro samodzielnie" in s)
        assertNotNull(AiPrompts.kitchenFilterRule)
    }

    // ---------- oznaczanie szacunków ----------
    @Test fun `wszystko co zwraca model jest szacunkiem AI do potwierdzenia`() {
        val e = AiParsers.parseNutritionJsonOrNull("d", "x", """{"calories":300,"proteinG":20,"fatG":10,"carbsG":30}""")!!
        assertEquals("AI", e.estimateSource); assertFalse(e.estimateConfirmed)
        val day = AiParsers.parseMealsArray("d", """{"meals":[{"calories":300,"proteinG":20,"fatG":10,"carbsG":30}]}""")!!.single()
        assertEquals("AI", day.estimateSource); assertFalse(day.estimateConfirmed)
        val dish = AiParsers.parseSavedDish("""{"calories":300,"proteinG":20,"fatG":10,"carbsG":30,"totalWeightGrams":400}""", "x", "y", null)!!
        assertEquals("AI", dish.estimateSource); assertFalse(dish.estimateConfirmed)
        assertEquals("AI", AiParsers.parseKitchenExtraction("""{"calories":300,"proteinG":20,"fatG":10,"carbsG":30,"totalWeightGrams":300}""", "x")!!.estimateSource)
        assertEquals("AI", AiParsers.parseFullDayMenu("""{"meals":[{"title":"a","calories":300,"proteinG":20,"fatG":10,"carbsG":30}]}""", false)!!.estimateSource)
    }
}
