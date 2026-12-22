package com.bioos.data.dishes

import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.products.ProductStore
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.MealType
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.EstimateSource
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DishServiceTest {

    private class FakeDishStore : DishStore {
        val dishes = linkedMapOf<Long, SavedDishEntity>()
        val logs = mutableListOf<NutritionLogEntity>()
        private var next = 1L
        override suspend fun getDish(id: Long) = dishes[id]
        override suspend fun insertDish(dish: SavedDishEntity): Long { val id = next++; dishes[id] = dish.copy(id = id); return id }
        override suspend fun updateDish(dish: SavedDishEntity) { dishes[dish.id] = dish }
        override suspend fun insertLog(log: NutritionLogEntity): Long { val id = (logs.size + 1).toLong(); logs += log.copy(id = id); return id }
        override suspend fun getLog(id: Long) = logs.firstOrNull { it.id == id }
        override suspend fun deleteLog(id: Long) { logs.removeAll { it.id == id } }
    }

    private class FakeProducts : ProductStore {
        val rows = linkedMapOf<Long, ProductData>()
        override fun observeAll(): Flow<List<ProductData>> = MutableStateFlow(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = rows.size + 1L; rows[id] = product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { rows[product.id] = product }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }

    private val now = 1_800_000_000_000L // stały zegar
    private val egg = Nutrients100(140.0, 12.0, 10.0, 1.0, fiberG = 0.0, sodiumMg = 140.0, potassiumMg = 130.0, magnesiumMg = 10.0, zincMg = 1.3, seleniumMcg = 30.0, vitaminDIu = 80.0, omega3Mg = 100.0)
    private val rice = Nutrients100(360.0, 7.0, 1.0, 80.0, fiberG = 1.0, sodiumMg = 5.0, potassiumMg = 100.0, magnesiumMg = 30.0, zincMg = 1.0, seleniumMcg = 10.0, vitaminDIu = 0.0, omega3Mg = 0.0)
    private val mayo = Nutrients100(700.0, 1.0, 75.0, 2.0)

    private class Env(val dishes: FakeDishStore, val products: FakeProducts, val service: DishService)

    private fun env(): Env {
        val d = FakeDishStore(); val p = FakeProducts()
        fun add(id: Long, name: String, n: Nutrients100, confirmed: Boolean = true) { p.rows[id] = ProductData(id, name, null, null, emptyList(), n, ProductSource.OWN, confirmed) }
        add(1, "Jajko", egg); add(2, "Ryż", rice); add(3, "Majonez", mayo); add(4, "Ser z OFF", rice, confirmed = false)
        return Env(d, p, DishService(d, p) { 1_800_000_000_000L })
    }

    private fun spec(vararg refs: IngredientRef, name: String = "Jajka z ryżem", cooked: Double? = null, portions: Int? = null) =
        DishSpec(name, refs.toList(), cooked, portions)

    private val eggRice = arrayOf(IngredientRef(1, "Jajko", 100.0), IngredientRef(2, "Ryż", 100.0))

    @Test fun `zapis dania z Kuchni (przycisk Zapisz jako danie) - komunikat wskazuje Produkty, Moje dania`() = runBlocking {
        // błąd z telefonu 22.12.2026: główna ścieżka zapisu (ServiceDishWriter) miała stary tekst bez wskazania zakładki
        val e = env()
        val out = com.bioos.data.kitchen.ServiceDishWriter(e.service).saveDish("Test QA 23 ", eggRice.toList(), null, null, emptyList())
        assertTrue(out.ok)
        assertEquals("Zapisano danie „Test QA 23” (Produkty → Moje dania).", out.message)
        assertEquals(out.message, com.bioos.data.kitchen.ServiceDishWriter.savedMessage("Test QA 23"))
    }

    @Test fun `zapis dania - sumy, skladniki jako odwolania, zrodlo baza produktow, istniejace dania nietkniete`() = runBlocking {
        val e = env()
        e.dishes.dishes[99] = SavedDishEntity(99, "Stare", "x", 400, 800, 70, 20, 60)
        val saved = e.service.saveDish(spec(*eggRice, cooked = 180.0, portions = 3)) as SaveDishResult.Saved
        val row = e.dishes.dishes[saved.id]!!
        assertEquals(500, row.totalCalories); assertEquals(180, row.totalWeightGrams); assertEquals(180, row.cookedWeightGrams); assertEquals(3, row.portions)
        assertEquals(EstimateSource.DATABASE, row.estimateSource); assertTrue(row.estimateConfirmed); assertFalse(row.microIncomplete)
        assertTrue(row.ingredientsJson!!.contains("\"productId\":1"))
        assertEquals(145, row.totalSodiumMg); assertEquals(80, row.totalVitaminDIu)
        assertEquals(800, e.dishes.dishes[99]!!.totalCalories) // starsze danie bez zmian
    }

    @Test fun `bez wagi gotowego dania - waga z surowych, brak cookedWeightGrams`() = runBlocking {
        val e = env()
        val id = (e.service.saveDish(spec(*eggRice)) as SaveDishResult.Saved).id
        assertEquals(200, e.dishes.dishes[id]!!.totalWeightGrams); assertNull(e.dishes.dishes[id]!!.cookedWeightGrams)
    }

    @Test fun `skladnik bez mikro oznacza danie jako niekompletne mikro`() = runBlocking {
        val e = env()
        val id = (e.service.saveDish(spec(IngredientRef(1, "Jajko", 100.0), IngredientRef(3, "Majonez", 20.0))) as SaveDishResult.Saved).id
        assertTrue(e.dishes.dishes[id]!!.microIncomplete)
    }

    @Test fun `nieznany produkt (brak w bazie lub usuniety) - nic nie zapisane, nazwy w wyniku`() = runBlocking {
        val e = env()
        val r = e.service.saveDish(spec(IngredientRef(1, "Jajko", 100.0), IngredientRef(77, "Tajemniczy ser", 50.0), IngredientRef(null, "Sos", 10.0)))
        assertEquals(listOf("Tajemniczy ser", "Sos"), (r as SaveDishResult.Unknown).ingredients)
        assertTrue(e.dishes.dishes.isEmpty())
    }

    @Test fun `zerowa waga, pusta nazwa i brak skladnikow - odrzucone`() = runBlocking {
        val e = env()
        assertTrue(e.service.saveDish(spec(IngredientRef(1, "Jajko", 0.0))) is SaveDishResult.Rejected)
        assertTrue(e.service.saveDish(spec(*eggRice, name = " ")) is SaveDishResult.Rejected)
        assertTrue(e.service.saveDish(spec()) is SaveDishResult.Rejected)
        assertTrue(e.dishes.dishes.isEmpty())
    }

    @Test fun `zjadlem 150 g dania - wpis w dzienniku z typem, dniem i wartosciami proporcjonalnie`() = runBlocking {
        val e = env()
        val id = (e.service.saveDish(spec(*eggRice)) as SaveDishResult.Saved).id
        val r = e.service.logPortion(id, PortionSpec.Grams(150.0), MealType.BREAKFAST) as LogMealResult.Logged
        val log = e.dishes.logs.single()
        assertEquals(375, log.calories); assertEquals(14, log.proteinG)
        assertEquals("BREAKFAST", log.mealType); assertEquals(DayKeys.of(now), log.dayKey); assertEquals(now, log.timestampMs)
        assertEquals(EstimateSource.DATABASE, log.estimateSource); assertFalse(log.needsAiSync)
        assertEquals(r.entry.description, log.mealDescription)
    }

    @Test fun `jedno zrodlo prawdy - dzienne sumy to suma wpisow nutrition_logs`() = runBlocking {
        val e = env()
        val id = (e.service.saveDish(spec(*eggRice, portions = 4)) as SaveDishResult.Saved).id
        e.service.logPortion(id, PortionSpec.Portions(1.0), MealType.BREAKFAST)
        e.service.logPortion(id, PortionSpec.Grams(100.0), MealType.SNACK)
        e.service.logDraft(spec(IngredientRef(1, "Jajko", 100.0), name = "Jajka"), MealType.DINNER)
        val day = DayKeys.of(now)
        val sumKcal = e.dishes.logs.filter { it.dayKey == day }.sumOf { it.calories }
        assertEquals(125 + 250 + 140, sumKcal)
    }

    @Test fun `niekompletne mikro i niepotwierdzony produkt przechodza do wpisu dziennika`() = runBlocking {
        val e = env()
        val id = (e.service.saveDish(spec(IngredientRef(1, "Jajko", 100.0), IngredientRef(3, "Majonez", 20.0), IngredientRef(4, "Ser z OFF", 10.0))) as SaveDishResult.Saved).id
        e.service.logPortion(id, PortionSpec.Grams(60.0), MealType.LUNCH)
        val log = e.dishes.logs.single()
        assertTrue(log.microIncomplete); assertFalse(log.estimateConfirmed)
    }

    @Test fun `zapisane danie jest stabilne - edycja i usuniecie produktu nie zmieniaja porcji`() = runBlocking {
        val e = env()
        val id = (e.service.saveDish(spec(*eggRice)) as SaveDishResult.Saved).id
        e.products.rows[1] = e.products.rows[1]!!.copy(nutrients = egg.copy(kcal = 999.0)) // produkt zmieniony po zapisie dania
        e.products.rows.remove(2)                                                         // i usunięty
        e.service.logPortion(id, PortionSpec.Grams(200.0), MealType.LUNCH)
        assertEquals(500, e.dishes.logs.single().calories)
    }

    @Test fun `porcja wieksza niz danie, nieistniejace danie i porcje bez podzialu - odrzucone bez wpisu`() = runBlocking {
        val e = env()
        val id = (e.service.saveDish(spec(*eggRice)) as SaveDishResult.Saved).id
        assertTrue(e.service.logPortion(id, PortionSpec.Grams(500.0), MealType.LUNCH) is LogMealResult.Rejected)
        assertTrue(e.service.logPortion(id, PortionSpec.Portions(1.0), MealType.LUNCH) is LogMealResult.Rejected)
        assertTrue(e.service.logPortion(12345, PortionSpec.Grams(10.0), MealType.LUNCH) is LogMealResult.Rejected)
        assertTrue(e.dishes.logs.isEmpty())
    }

    @Test fun `starsze danie (bez skladnikow) tez da sie zjesc proporcjonalnie`() = runBlocking {
        val e = env()
        e.dishes.dishes[50] = SavedDishEntity(50, "Stare", "x", 400, 800, 70, 20, 60, estimateSource = "AI", estimateConfirmed = false)
        e.service.logPortion(50, PortionSpec.Grams(100.0), MealType.DINNER)
        val log = e.dishes.logs.single()
        assertEquals(200, log.calories); assertEquals("AI", log.estimateSource); assertFalse(log.estimateConfirmed); assertEquals(0, log.sodiumMg)
    }

    @Test fun `posilek ze szkicu bez zapisu dania - calosc albo podana ilosc, nieznany produkt odrzucony`() = runBlocking {
        val e = env()
        e.service.logDraft(spec(*eggRice, name = "Śniadanie"), MealType.BREAKFAST)
        e.service.logDraft(spec(*eggRice, name = "Śniadanie"), MealType.SNACK, eatenGrams = 100.0)
        assertEquals(listOf(500, 250), e.dishes.logs.map { it.calories })
        assertEquals(listOf("BREAKFAST", "SNACK"), e.dishes.logs.map { it.mealType })
        assertTrue(e.dishes.dishes.isEmpty()) // danie nie zostało zapisane
        assertTrue(e.service.logDraft(spec(IngredientRef(88, "Nieznane", 50.0)), MealType.LUNCH) is LogMealResult.Rejected)
        assertEquals(2, e.dishes.logs.size)
    }

    @Test fun `zmiana istniejacego dania zachowuje id i nadpisuje liczby`() = runBlocking {
        val e = env()
        val id = (e.service.saveDish(spec(*eggRice)) as SaveDishResult.Saved).id
        val again = e.service.saveDish(spec(IngredientRef(1, "Jajko", 200.0), name = "Same jajka"), existingId = id) as SaveDishResult.Saved
        assertEquals(id, again.id); assertEquals(1, e.dishes.dishes.size)
        assertEquals(280, e.dishes.dishes[id]!!.totalCalories); assertNotNull(e.dishes.dishes[id])
        assertTrue(e.service.saveDish(spec(*eggRice), existingId = 404) is SaveDishResult.Rejected)
    }

    @Test fun `szybkie Zjedz Xg z Moich Dan - bez typu posilku, bez doklejonego sodu, porcja wieksza niz danie odrzucona`() = runBlocking {
        val e = env()
        e.dishes.dishes[60] = SavedDishEntity(60, "Stare", "x", 400, 800, 70, 20, 60, estimateSource = "AI", estimateConfirmed = false)
        val r = e.service.logPortion(60, PortionSpec.Grams(100.0), null) as LogMealResult.Logged
        val log = e.dishes.logs.single()
        assertNull(log.mealType); assertEquals(0, log.sodiumMg) // dawniej doklejano 300 mg × udział — to nie były dane
        assertEquals(200, log.calories); assertEquals(r.entry.description, log.mealDescription)
        assertTrue(e.service.logPortion(60, PortionSpec.Grams(401.0), null) is LogMealResult.Rejected)
        assertEquals(1, e.dishes.logs.size)
    }

    @Test fun `cofniecie zapisu usuwa wpis z silnika dan, ale nie rusza wpisow recznych ani AI`() = runBlocking {
        val e = env()
        val id = (e.service.saveDish(spec(*eggRice)) as SaveDishResult.Saved).id
        val logId = (e.service.logPortion(id, PortionSpec.Grams(100.0), MealType.LUNCH) as LogMealResult.Logged).logId
        e.dishes.logs += NutritionLogEntity(id = 500, dayKey = "d", timestampMs = 1, mealDescription = "ręcznie", calories = 300, proteinG = 1, fatG = 1, carbsG = 1, estimateSource = "USER")
        e.dishes.logs += NutritionLogEntity(id = 501, dayKey = "d", timestampMs = 1, mealDescription = "AI", calories = 300, proteinG = 1, fatG = 1, carbsG = 1, estimateSource = "AI")

        assertFalse(e.service.undoLog(500)); assertFalse(e.service.undoLog(501)); assertFalse(e.service.undoLog(9999))
        assertEquals(3, e.dishes.logs.size)
        assertTrue(e.service.undoLog(logId))
        assertEquals(listOf(500L, 501L), e.dishes.logs.map { it.id })
        assertFalse(e.service.undoLog(logId)) // drugi raz nic nie robi
    }
}
