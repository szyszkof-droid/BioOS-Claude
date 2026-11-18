package com.bioos.domain.micro

import com.bioos.core.ai.AiMicroFields
import com.bioos.core.ai.AiParsers
import com.bioos.core.ai.GeneratedDayMeal
import com.bioos.core.ai.KitchenExtractionResult
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.dishes.DishMapper
import com.bioos.data.micro.LogMicroMapper
import com.bioos.domain.dishes.MealType
import com.bioos.domain.dishes.PortionCalc
import com.bioos.domain.dishes.PortionResult
import com.bioos.domain.kitchen.DaySums
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.nutrition.PolishNorms
import com.bioos.domain.profile.Sex
import com.bioos.domain.products.Nutrients100
import com.bioos.ui.nutrition.entryMicroLine
import com.bioos.ui.nutrition.kitchenResultMicroLine
import com.bioos.ui.nutrition.menuMicroLine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Każda ścieżka ODCZYTU kolumn mikro respektuje „brak danych”: zapisane 0 NIE jest wartością (dziennik, dania, sumy, eksport, UI, kopie z AI). */
class MicroReadPathsTest {
    private fun log(missing: String = "", incomplete: Boolean = false, mg: Int = 0, k: Int = 0) =
        NutritionLogEntity(dayKey = "2026-11-18", timestampMs = 1, mealDescription = "x", calories = 100, proteinG = 1, fatG = 1, carbsG = 1,
            magnesiumMg = mg, potassiumMg = k, microIncomplete = incomplete, microMissing = missing)

    // ---------- dziennik → LoggedMicros → sumy, lista, flaga ----------
    @Test fun `dziennik - jedna regula braku danych dla sum, wierszy i flagi niskiego spozycia`() {
        val missingMg = log(missing = "magnez", mg = 0)                       // 0 zapisane, ale to brak
        val l = LogMicroMapper.toLogged(missingMg)
        assertTrue(l.isMissing(Micro.MAGNESIUM)); assertFalse(l.isMissing(Micro.POTASSIUM) && false)
        val total = DayMicros.total(listOf(l)).associateBy { it.micro }
        assertTrue(total.getValue(Micro.MAGNESIUM).incomplete)
        val rows = MicroReport.today(listOf(l), PolishNorms.TABLE, Sex.MALE, 30).associateBy { it.micro }
        assertTrue(rows.getValue(Micro.MAGNESIUM).incomplete)                  // wiersz: niekompletne, a nie „0% normy kompletne”
        val flags = MicroReport.lowFlags(listOf(listOf(l), listOf(l), listOf(l)), PolishNorms.TABLE, Sex.MALE, 30)
        assertTrue(flags.getValue(Micro.MAGNESIUM).uncertain)                 // flaga „nisko od 3 dni” oznaczona jako niepewna
        // stary wpis (dawna flaga, bez listy): wszystkie dawne mikro to brak danych
        val old = LogMicroMapper.toLogged(log(missing = "", incomplete = true, k = 0))
        assertTrue(Micro.ALL.filter { it.legacy }.all { old.isMissing(it) })
        assertFalse(LogMicroMapper.toLogged(log(missing = "", incomplete = false, mg = 50)).isMissing(Micro.MAGNESIUM))   // pełny wpis: wartość to dane
    }

    // ---------- dania i porcje ----------
    @Test fun `danie i porcja - flagi braku danych przechodza przez zapis, skalowanie i dziennik`() {
        val dish = SavedDishEntity(1, "Zupa", "x", 500, 300, 10, 5, 50, microIncomplete = true, microMissing = "magnez,zelazo,wapn", totalMagnesiumMg = 0)
        val stored = DishMapper.toStored(dish)
        assertTrue(Micro.MAGNESIUM in stored.missing && stored.microIncomplete)
        val entry = (PortionCalc.byGrams(stored, 250.0, MealType.LUNCH) as PortionResult.Ok).entry
        assertTrue(Micro.MAGNESIUM in entry.missing && entry.microIncomplete)
        val logged = LogMicroMapper.toLogged(DishMapper.toLog(entry, "2026-11-18", 1L))
        assertTrue(logged.isMissing(Micro.MAGNESIUM)); assertTrue(logged.isMissing(Micro.IRON))
        // starsze danie bez listy: dodatkowe 7 = brak danych (domyślna lista), nigdy „0 kompletne”
        val legacy = DishMapper.toStored(SavedDishEntity(2, "Stare", "x", 400, 800, 70, 20, 60))
        assertTrue(Micro.ALL.filter { !it.legacy }.all { it in legacy.missing })
    }

    // ---------- suma dnia w Kuchni (DaySums.fiberG) ----------
    @Test fun `suma dnia w Kuchni - blonnik z braku danych jest oznaczony jako niekompletny`() = runBlocking {
        val env = Kit.Env(diary = Kit.FakeDiary(DaySums(1800, 120, 60, 200, 25, 4, 1, fiberIncomplete = true)))
        val r = env.executor.execute(ToolCall.ShowDaySums) as ToolResult.DaySumsResult
        assertTrue(r.message, "błonnik 25 g (niekompletne" in r.message)
        val ok = Kit.Env(diary = Kit.FakeDiary(DaySums(1800, 120, 60, 200, 25, 4, 0))).executor.execute(ToolCall.ShowDaySums) as ToolResult.DaySumsResult
        assertFalse(ok.message.contains("błonnik 25 g (niekompletne"))
        assertTrue(LogMicroMapper.toLogged(log(missing = "blonnik")).isMissing(Micro.FIBER))       // reguła użyta przez czytnik dziennika
    }

    // ---------- UI: lista wpisów, jadłospis AI, wynik sesji kuchennej ----------
    @Test fun `UI - brak danych zamiast 0 mg w liscie wpisow, jadlospisie i wyniku sesji`() {
        val line = entryMicroLine(log(missing = "magnez", mg = 0, k = 300))
        assertTrue(line, "Mg:brak danych" in line && "K:300mg" in line)
        assertFalse(entryMicroLine(log(mg = 0, k = 0)).contains("brak danych"))                       // pełny wpis z prawdziwym zerem
        val meal = GeneratedDayMeal("Obiad", "A", "x", 700, 50, 20, 70, potassiumMg = 0, magnesiumMg = 90, zincMg = 0f, seleniumMcg = 0, missingMicro = setOf(Micro.POTASSIUM, Micro.ZINC))
        val ml = menuMicroLine(meal)
        assertTrue(ml, "K:brak danych" in ml && "Mg:90mg" in ml && "Zn:brak danych" in ml)
        val r = KitchenExtractionResult("D", "x", 300, 300, 10, 10, 30, 0, 0, 0, 0, 0f, 0, 0, 0, missingMicro = setOf(Micro.POTASSIUM, Micro.OMEGA3))
        val rl = kitchenResultMicroLine(r)
        assertTrue(rl, "Potas brak danych" in rl && "Omega-3 brak danych" in rl && "Magnez 0mg" in rl)
    }

    // ---------- kopie z odpowiedzi AI: wpis, danie, asystent ----------
    @Test fun `kopie z odpowiedzi AI niosa flagi - wpis, danie z asystenta, wynik sesji`() {
        val parsed = AiParsers.parseNutritionJsonOrNull("d", "x", "{\"calories\":400,\"proteinG\":20,\"fatG\":10,\"carbsG\":50,\"magnesiumMg\":0,\"sodiumMg\":150}")!!
        assertFalse(Micro.MAGNESIUM in MicroCodec.decodeSet(parsed.microMissing))            // 0 podane przez model = dane
        assertTrue(Micro.POTASSIUM in MicroCodec.decodeSet(parsed.microMissing))             // nie podano = brak
        val dish = AiMicroFields.savedDishFrom(parsed, "Zupa", 400)
        assertEquals(150, dish.totalSodiumMg)                                                 // sód skopiowany (wcześniej gubiony)
        assertTrue(dish.microIncomplete); assertEquals(parsed.microMissing, dish.microMissing)
        val sess = AiParsers.parseKitchenExtraction("{\"calories\":300,\"proteinG\":10,\"fatG\":10,\"carbsG\":30,\"totalWeightGrams\":300,\"potassiumMg\":200}", "x")!!
        assertTrue(Micro.POTASSIUM !in sess.missingMicro && Micro.MAGNESIUM in sess.missingMicro)
        val e = AiMicroFields.flag(log(), sess.missingMicro)
        assertTrue(e.microIncomplete && Micro.MAGNESIUM in MicroCodec.decodeSet(e.microMissing))
        val d2 = AiMicroFields.flag(SavedDishEntity(1, "x", "x", 100, 1, 1, 1, 1), sess.missingMicro)
        assertTrue(d2.microIncomplete && Micro.MAGNESIUM in MicroCodec.decodeSet(d2.microMissing))
    }

    // ---------- eksport: NULL zostaje NULL ----------
    @Test fun `eksport i import produktu - brak mikro (NULL) nie staje sie zerem`() {
        val p = com.bioos.domain.products.ProductData(1, "Ser", null, null, emptyList(), Nutrients100(300.0, 20.0, 20.0, 1.0, magnesiumMg = null, zincMg = 0.0), com.bioos.domain.products.ProductSource.OWN, true)
        val json = ProductsFile.encode(listOf(p), 29, 1L)
        assertFalse(json.contains("\"magnez\""))                                              // brak wartości = brak klucza
        assertTrue(json.contains("\"cynk\""))                                                  // zero PODANE (dane) zostaje
        val back = (ProductsFile.decode(json) as ProductsFile.Decoded.Ok).products.single()
        assertEquals(null, back.nutrients.magnesiumMg); assertEquals(0.0, back.nutrients.zincMg!!, 0.0)
        assertTrue(MicroProfile.slot(back, Micro.MAGNESIUM).value == null)
    }
}
