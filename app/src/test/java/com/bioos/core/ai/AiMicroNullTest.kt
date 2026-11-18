package com.bioos.core.ai

import com.bioos.data.micro.LogMicroMapper
import com.bioos.domain.micro.DayMicros
import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mikro, którego AI nie podało = BRAK DANYCH (nie wymyślona liczba, nie „zero kompletne”); podane — także 0 z odpowiedzi — to dane. */
class AiMicroNullTest {
    private val macrosOnly = "{\"mealName\":\"Jajecznica\",\"calories\":450,\"proteinG\":30,\"fatG\":30,\"carbsG\":5}"
    private val withSome = "{\"mealName\":\"Jajecznica\",\"calories\":450,\"proteinG\":30,\"fatG\":30,\"carbsG\":5,\"potassiumMg\":300,\"zincMg\":0,\"seleniumMcg\":\"ok. 25 ug\"}"
    private val allMicro = "{\"mealName\":\"X\",\"calories\":450,\"proteinG\":30,\"fatG\":30,\"carbsG\":5,\"fiberG\":3,\"potassiumMg\":300,\"magnesiumMg\":40,\"sodiumMg\":200,\"zincMg\":2.5,\"seleniumMcg\":20,\"vitaminDIu\":10,\"omega3Mg\":50}"

    @Test fun `wpis z AI bez mikro - zero i oznaczenie braku, nie wymyslone liczby`() {
        val e = AiParsers.parseNutritionJsonOrNull("2026-11-18", "Jajecznica", macrosOnly)!!
        assertEquals(0, e.potassiumMg); assertEquals(0, e.magnesiumMg); assertEquals(0, e.fiberG)
        assertTrue(e.microIncomplete)
        val missing = MicroCodec.decodeSet(e.microMissing)
        assertTrue(missing.containsAll(listOf(Micro.POTASSIUM, Micro.MAGNESIUM, Micro.ZINC, Micro.SELENIUM, Micro.FIBER, Micro.SODIUM, Micro.VITAMIN_D, Micro.OMEGA3)))
        assertTrue(missing.containsAll(Micro.ALL.filter { !it.legacy }))                    // nowe 7 nigdy nie pochodzą z tego parsera
        val total = DayMicros.total(listOf(LogMicroMapper.toLogged(e))).associateBy { it.micro }
        assertTrue(total.getValue(Micro.POTASSIUM).incomplete)                               // suma dnia: niekompletne, a nie „0 mg potasu”
    }

    @Test fun `podane mikro to dane - rowniez zero z odpowiedzi i liczba w tekscie, a brakujace sa oznaczone`() {
        val e = AiParsers.parseNutritionJsonOrNull("2026-11-18", "Jajecznica", withSome)!!
        assertEquals(300, e.potassiumMg); assertEquals(25, e.seleniumMcg); assertEquals(0f, e.zincMg, 0f)
        val missing = MicroCodec.decodeSet(e.microMissing)
        assertFalse(Micro.POTASSIUM in missing); assertFalse(Micro.SELENIUM in missing)
        assertFalse(Micro.ZINC in missing)                                                   // zero PODANE przez model to dane
        assertTrue(Micro.MAGNESIUM in missing && Micro.FIBER in missing)
    }

    @Test fun `komplet dawnych mikro - bez oznaczenia dawnej niekompletnosci`() {
        val e = AiParsers.parseNutritionJsonOrNull("2026-11-18", "X", allMicro)!!
        assertFalse(e.microIncomplete)
        assertEquals(setOf(Micro.IRON, Micro.CALCIUM, Micro.PHOSPHORUS, Micro.VITAMIN_B12, Micro.VITAMIN_C, Micro.VITAMIN_E, Micro.FOLATE), MicroCodec.decodeSet(e.microMissing))   // tylko nowe 7
    }

    @Test fun `tablica posilkow - braki oznaczone osobno dla kazdego posilku`() {
        val raw = "{\"meals\":[{\"mealName\":\"A\",\"calories\":300,\"proteinG\":10,\"fatG\":10,\"carbsG\":30},{\"mealName\":\"B\",\"calories\":200,\"proteinG\":5,\"fatG\":5,\"carbsG\":20,\"potassiumMg\":400}]}"
        val list = AiParsers.parseMealsArray("2026-11-18", raw)!!
        assertEquals(0, list[0].potassiumMg); assertTrue(Micro.POTASSIUM in MicroCodec.decodeSet(list[0].microMissing))
        assertEquals(400, list[1].potassiumMg); assertFalse(Micro.POTASSIUM in MicroCodec.decodeSet(list[1].microMissing)); assertTrue(list[1].microIncomplete)
    }

    @Test fun `danie z AI i jadlospis dnia - brak mikro to zero z oznaczeniem, a nie 600 mg potasu`() {
        val dish = AiParsers.parseSavedDish("{\"calories\":500,\"proteinG\":30,\"fatG\":10,\"carbsG\":50,\"totalWeightGrams\":400}", "Zupa", "x", null)!!
        assertEquals(0, dish.totalPotassiumMg); assertEquals(0, dish.totalMagnesiumMg); assertEquals(0f, dish.totalZincMg, 0f)
        assertTrue(dish.microIncomplete); assertTrue(Micro.POTASSIUM in MicroCodec.decodeSet(dish.microMissing))
        val menu = AiParsers.parseFullDayMenu("{\"meals\":[{\"slot\":\"Obiad\",\"title\":\"Kurczak\",\"ingredients\":\"x\",\"calories\":700,\"proteinG\":50,\"fatG\":20,\"carbsG\":70,\"magnesiumMg\":90}],\"shoppingList\":\"x\"}", false)!!
        val m = menu.meals[0]
        assertEquals(0, m.potassiumMg); assertEquals(90, m.magnesiumMg); assertEquals(0f, m.zincMg, 0f); assertEquals(0, m.seleniumMcg)
        assertEquals(setOf(Micro.POTASSIUM, Micro.ZINC, Micro.SELENIUM, Micro.FIBER, Micro.SODIUM, Micro.VITAMIN_D, Micro.OMEGA3), m.missingMicro)
    }

    @Test fun `w parserach AI nie ma zmyslonych domyslnych wartosci mikro, a dodanie z menu nie wpisuje stalych`() {
        val src = java.io.File("src/main/java/com/bioos/core/ai/AiParsers.kt").readText()
        val micro = Regex("extractNum\\((?:j|m), \"(?:fiberG|potassiumMg|magnesiumMg|sodiumMg|zincMg|seleniumMcg|vitaminDIu|omega3Mg)\"(?:, ([0-9.]+))?\\)").findAll(src).map { it.groupValues[1] }.toList()
        assertTrue(micro.isNotEmpty()); assertTrue(micro.all { it.isEmpty() || it == "0.0" })
        val ui = java.io.File("src/main/java/com/bioos/modules/nutrition/NutritionModule.kt").readText()
        assertFalse(ui.contains("fiberG = 6") || ui.contains("sodiumMg = 350") || ui.contains("vitaminDIu = 40") || ui.contains("omega3Mg = 150"))
    }
}
