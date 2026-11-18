package com.bioos.domain.micro

import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.dishes.DishMapper
import com.bioos.data.micro.LogMicroMapper
import com.bioos.domain.dishes.DishCalc
import com.bioos.domain.dishes.DishCalculation
import com.bioos.domain.dishes.DishDraft
import com.bioos.domain.dishes.Ingredient
import com.bioos.domain.dishes.MealType
import com.bioos.domain.dishes.PortionCalc
import com.bioos.domain.dishes.PortionResult
import com.bioos.domain.nutrition.EstimateSource
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MicroSumsTest {
    private val full = Nutrients100(100.0, 5.0, 2.0, 15.0, fiberG = 2.0, sodiumMg = 10.0, potassiumMg = 100.0, magnesiumMg = 20.0, zincMg = 1.0, seleniumMcg = 5.0, vitaminDIu = 40.0, omega3Mg = 50.0)

    private fun ing(name: String, grams: Double, n: Nutrients100 = full, micro: Map<Micro, MicroEntry> = emptyMap(), source: String = ProductSource.OWN) =
        Ingredient(1, name, grams, n, true, micro, source)

    private fun usda(m: Micro, v: Double) = m to MicroEntry(v, MicroSource.USDA, MicroConfidence.HIGH)
    private fun ai(m: Micro, v: Double) = m to MicroEntry(v, MicroSource.AI_ESTIMATE, MicroConfidence.MEDIUM)

    private fun calc(vararg i: Ingredient) = DishCalc.compute(DishDraft("Test", i.toList())) as DishCalculation.Ok

    // ---------- sumy dania ----------

    @Test fun `suma 7 nowych mikro ze wszystkich skladnikow, gdy kazdy produkt ma dane`() {
        val a = ing("A", 200.0, micro = mapOf(usda(Micro.IRON, 2.0), usda(Micro.CALCIUM, 100.0)))
        val b = ing("B", 100.0, micro = mapOf(usda(Micro.IRON, 1.0), usda(Micro.CALCIUM, 50.0)))
        val m = calc(a, b).totals.micros
        assertEquals(5.0, m.extra.getValue(Micro.IRON).value, 1e-9)            // 2·2 + 1·1
        assertEquals(250.0, m.extra.getValue(Micro.CALCIUM).value, 1e-9)
        assertTrue(m.extra.getValue(Micro.IRON).complete && m.extra.getValue(Micro.CALCIUM).complete)
        // pozostałe 5 nowych: żaden produkt nie ma danych → niekompletne, a wartość NIE jest udawanym zerem „kompletnym”
        assertFalse(m.extra.getValue(Micro.PHOSPHORUS).complete)
        assertEquals(setOf(Micro.PHOSPHORUS, Micro.VITAMIN_B12, Micro.VITAMIN_C, Micro.VITAMIN_E, Micro.FOLATE), m.missingKeys())
    }

    @Test fun `jeden produkt bez wartosci - suma tego skladnika niekompletna, pozostale kompletne`() {
        val a = ing("A", 100.0, micro = mapOf(usda(Micro.IRON, 2.0)))
        val b = ing("B", 100.0)   // bez żelaza
        val m = calc(a, b).totals.micros
        assertFalse(m.extra.getValue(Micro.IRON).complete); assertEquals(2.0, m.extra.getValue(Micro.IRON).value, 1e-9) // tylko to, co znane
        assertTrue(m.magnesiumMg.complete)                                                                             // dawne mikro nadal kompletne
    }

    @Test fun `dawne 8 mikro - brak wartosci w produkcie daje niekompletne, flaga dawna bez zmian`() {
        val m = calc(ing("A", 100.0, full.copy(zincMg = null))).totals.micros
        assertFalse(m.zincMg.complete); assertTrue(m.incomplete)
        assertFalse(calc(ing("A", 100.0)).totals.micros.incomplete)       // komplet dawnych 8 → flaga dawna false mimo braków nowych 7
    }

    @Test fun `szacunki AI w skladnikach - znacznik w sumie tylko dla tych skladnikow`() {
        val a = ing("A", 100.0, micro = mapOf(ai(Micro.VITAMIN_C, 5.0), usda(Micro.IRON, 1.0)))
        val m = calc(a).totals.micros
        assertTrue(m.extra.getValue(Micro.VITAMIN_C).ai); assertFalse(m.extra.getValue(Micro.IRON).ai)
        assertEquals(setOf(Micro.VITAMIN_C), m.aiKeys())
        // produkt będący szacunkiem AI: jego dawne wartości (błonnik) też oznaczone
        val aiProduct = calc(ing("Ai", 100.0, Nutrients100(50.0, 5.0, 1.0, 5.0, fiberG = 1.0), source = ProductSource.AI_ESTIMATE)).totals.micros
        assertTrue(aiProduct.fiberG.ai)
    }

    // ---------- porcje ----------

    @Test fun `porcja skaluje dodatkowe mikro proporcjonalnie i zachowuje brak danych oraz AI`() {
        val a = ing("A", 200.0, micro = mapOf(usda(Micro.IRON, 2.0), ai(Micro.VITAMIN_C, 10.0)))
        val stored = PortionCalc.storedFrom(calc(a), "Danie")
        assertEquals(4.0, stored.extra.getValue(Micro.IRON), 1e-9)
        val entry = (PortionCalc.byGrams(stored, 100.0, MealType.LUNCH) as PortionResult.Ok).entry   // połowa dania
        assertEquals(2.0, entry.extra.getValue(Micro.IRON), 1e-9); assertEquals(10.0, entry.extra.getValue(Micro.VITAMIN_C), 1e-9)
        assertTrue(Micro.PHOSPHORUS in entry.missing); assertFalse(Micro.IRON in entry.missing)
        assertEquals(setOf(Micro.VITAMIN_C), entry.ai)
    }

    @Test fun `zapis i odczyt dania i wpisu - kodowanie w Room nie gubi wartosci ani flag`() {
        val a = ing("A", 100.0, micro = mapOf(usda(Micro.IRON, 1.5), ai(Micro.FOLATE, 30.0)))
        val c = calc(a)
        val entity = DishMapper.toEntity(c, com.bioos.data.dishes.DishSpec("Danie", emptyList()), 1)
        val stored = DishMapper.toStored(entity)
        assertEquals(1.5, stored.extra.getValue(Micro.IRON), 1e-9)
        assertEquals(setOf(Micro.FOLATE), stored.ai); assertTrue(Micro.PHOSPHORUS in stored.missing)
        val log = DishMapper.toLog((PortionCalc.byGrams(stored, 50.0, null) as PortionResult.Ok).entry, "2026-11-18", 1L)
        val logged = LogMicroMapper.toLogged(log)
        assertEquals(0.75, logged.extra.getValue(Micro.IRON), 1e-9); assertEquals(setOf(Micro.FOLATE), logged.ai)
    }

    // ---------- suma dnia (jedno źródło prawdy) ----------

    private fun logged(extra: Map<Micro, Double> = emptyMap(), missing: Set<Micro> = emptySet(), ai: Set<Micro> = emptySet(), legacyIncomplete: Boolean = false, source: String = EstimateSource.DATABASE, mg: Double = 0.0) =
        LoggedMicros(mapOf(Micro.MAGNESIUM to mg), extra, missing, ai, legacyIncomplete, source)

    @Test fun `suma dnia - dodaje wpisy, niekompletne gdy ktorykolwiek wpis ma brak, brak danych nie jest zerem kompletnym`() {
        val t = DayMicros.total(listOf(
            logged(extra = mapOf(Micro.IRON to 3.0), missing = setOf(Micro.CALCIUM), mg = 100.0),
            logged(extra = mapOf(Micro.IRON to 2.0), missing = setOf(Micro.IRON, Micro.CALCIUM), mg = 50.0)
        )).associateBy { it.micro }
        assertEquals(5.0, t.getValue(Micro.IRON).value, 1e-9); assertTrue(t.getValue(Micro.IRON).incomplete)     // drugi wpis nie miał pełnych danych
        assertTrue(t.getValue(Micro.CALCIUM).incomplete); assertEquals(0.0, t.getValue(Micro.CALCIUM).value, 0.0)
        assertEquals(150.0, t.getValue(Micro.MAGNESIUM).value, 1e-9); assertFalse(t.getValue(Micro.MAGNESIUM).incomplete)
    }

    @Test fun `suma dnia - dawna flaga niekompletnosci dotyczy tylko dawnych 8, a oznaczenie AI wpisow z AI i katalogu`() {
        val t = DayMicros.total(listOf(logged(legacyIncomplete = true, missing = setOf(), mg = 10.0))).associateBy { it.micro }
        assertTrue(t.getValue(Micro.ZINC).incomplete); assertFalse(t.getValue(Micro.IRON).incomplete)
        val aiDay = DayMicros.total(listOf(logged(source = EstimateSource.AI, mg = 40.0), logged(extra = mapOf(Micro.IRON to 1.0), ai = setOf(Micro.IRON)))).associateBy { it.micro }
        assertTrue(aiDay.getValue(Micro.MAGNESIUM).ai)       // wpis z szacunku AI
        assertTrue(aiDay.getValue(Micro.IRON).ai)            // szacunek AI w produkcie
        assertFalse(aiDay.getValue(Micro.CALCIUM).ai)
        assertFalse(DayMicros.total(listOf(logged(source = EstimateSource.DATABASE, mg = 40.0))).first { it.micro == Micro.MAGNESIUM }.ai)
        assertEquals(15, DayMicros.total(emptyList()).size)
    }

    @Test fun `stary wpis dziennika z bazy - dodatkowe 7 to brak danych, a nie zero`() {
        val old = NutritionLogEntity(dayKey = "2026-11-17", timestampMs = 1, mealDescription = "x", calories = 100, proteinG = 1, fatG = 1, carbsG = 1, magnesiumMg = 30)
        val t = DayMicros.total(listOf(LogMicroMapper.toLogged(old))).associateBy { it.micro }
        assertTrue(Micro.ALL.filter { !it.legacy }.all { t.getValue(it).incomplete })
        assertEquals(30.0, t.getValue(Micro.MAGNESIUM).value, 0.0)
    }

    @Test fun `kodek - round trip wartosci i zbiorow, odporny na smieci`() {
        val v = mapOf(Micro.IRON to 1.25, Micro.FOLATE to 30.0)
        assertEquals(v, MicroCodec.decodeValues(MicroCodec.encodeValues(v)))
        assertEquals(setOf(Micro.CALCIUM, Micro.VITAMIN_E), MicroCodec.decodeSet(MicroCodec.encodeSet(setOf(Micro.VITAMIN_E, Micro.CALCIUM))))
        assertTrue(MicroCodec.decodeValues("śmieci;zelazo=abc;=5;wapn=NaN").isEmpty())
        assertTrue(MicroCodec.decodeSet("").isEmpty())
        assertNull(MicroCodec.decodeValues("wapn=2").get(Micro.IRON))
    }
}
