package com.bioos.data.products

import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.dishes.DishService
import com.bioos.data.dishes.DishStore
import com.bioos.domain.dishes.MealType
import com.bioos.domain.ingredients.TypicalOffAsset
import com.bioos.domain.ingredients.TypicalReference
import com.bioos.domain.ingredients.TypicalSet
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.EstimateSource
import com.bioos.domain.products.DiaryDecision
import com.bioos.domain.products.DiaryForm
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.ScannerDiary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** „Dodaj do dziennika” ze skanera (2f3): decyzja przycisku (czysta funkcja) i ścieżka zapisu przez silnik dań (blokada 108, porcje, cofnięcie, tylko dziś). */
class ScannerDiaryTest {
    private class Logs : DishStore {
        val logs = mutableListOf<NutritionLogEntity>()
        override suspend fun getDish(id: Long): SavedDishEntity? = null
        override suspend fun insertDish(dish: SavedDishEntity) = 0L
        override suspend fun updateDish(dish: SavedDishEntity) {}
        override suspend fun insertLog(log: NutritionLogEntity): Long { val id = logs.size + 1L; logs += log.copy(id = id); return id }
        override suspend fun getLog(id: Long) = logs.firstOrNull { it.id == id }
        override suspend fun deleteLog(id: Long) { logs.removeAll { it.id == id } }
    }
    private class Products : com.bioos.data.products.ProductStore {
        val rows = linkedMapOf<Long, ProductData>()
        override fun observeAll(): Flow<List<ProductData>> = MutableStateFlow(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = rows.size + 1L; rows[id] = product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { rows[product.id] = product }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }

    private val now = 1_800_000_000_000L
    private val set = TypicalOffAsset.parse(File("src/main/assets/typical_off.tsv").readLines(Charsets.UTF_8).asSequence())
    @Before fun setUp() { TypicalReference.set = set }
    @After fun tearDown() { TypicalReference.set = TypicalSet.EMPTY }

    private fun p(id: Long, name: String, kcal: Double, confirmed: Boolean = true, source: String = ProductSource.OWN, piece: Double? = null, portion: Boolean = false) =
        ProductData(id, name, "Marka", null, emptyList(), Nutrients100(kcal, kcal / 20, kcal / 20, kcal / 10), source, confirmed, pieceWeightG = piece, portionBased = portion, portionLabel = if (portion) "saszetka" else null)

    private class Env(val logs: Logs, val products: Products, val service: DishService, val logger: ScannerLogger)
    private fun env(vararg items: ProductData): Env {
        val l = Logs(); val pr = Products(); items.forEach { pr.rows[it.id] = it }
        val s = DishService(l, pr) { now }
        return Env(l, pr, s, ScannerLogger(s) { l.logs.sumOf { it.calories } })
    }

    // --- decyzja przycisku ---------------------------------------------------------------------------------------------------------------------------------

    @Test fun `bez ilosci przycisk nieaktywny - Podaj ilosc, bez posilku - Wybierz posilek, oba podane - gotowe`() {
        val milk = p(1, "Mleko 2%", 50.0)
        assertEquals(DiaryDecision.Blocked("Podaj ilość"), ScannerDiary.decide(DiaryForm(milk, "", MealType.LUNCH)))
        assertEquals(DiaryDecision.Blocked("Wybierz posiłek"), ScannerDiary.decide(DiaryForm(milk, "200 g", null)))
        assertEquals(DiaryDecision.Ready(200.0, null), ScannerDiary.decide(DiaryForm(milk, "200 g", MealType.BREAKFAST)))
    }

    @Test fun `zla ilosc blokuje z powodem, a brak typu nie jest nigdy domyslny`() {
        val milk = p(1, "Mleko 2%", 50.0)
        val d = ScannerDiary.decide(DiaryForm(milk, "abc xyz", MealType.LUNCH))
        assertTrue(d is DiaryDecision.Blocked && d.label == "Popraw ilość" && !d.detail.isNullOrBlank())
        assertTrue("brak wyboru posiłku = zawsze blokada", ScannerDiary.decide(DiaryForm(milk, "100 g")) is DiaryDecision.Blocked)
    }

    @Test fun `odchylenie 108 blokuje do potwierdzenia, po potwierdzeniu jest gotowe`() {
        val off = p(1, "Łaciate mleko", 499.0, confirmed = false, source = ProductSource.OFF)
        val blocked = ScannerDiary.decide(DiaryForm(off, "100 g", MealType.LUNCH))
        assertTrue(blocked is DiaryDecision.Blocked && blocked.label == "Najpierw potwierdź z opakowaniem" && blocked.detail!!.contains("499"))
        assertEquals(DiaryDecision.Ready(100.0, null), ScannerDiary.decide(DiaryForm(off.copy(confirmed = true), "100 g", MealType.LUNCH)))
    }

    @Test fun `niepotwierdzony OFF bez odchylenia jest dozwolony`() {
        val off = p(1, "Mleko 2%", 50.0, confirmed = false, source = ProductSource.OFF)
        assertEquals(DiaryDecision.Ready(100.0, null), ScannerDiary.decide(DiaryForm(off, "100 g", MealType.LUNCH)))
    }

    @Test fun `produkt porcjowy - liczba porcji z krokiem 0,5, limit i przelaczenie na gramy tylko z waga porcji`() {
        val sachet = p(1, "Witaminy", 10.0, portion = true, piece = 5.0)
        assertEquals(DiaryDecision.Blocked("Podaj liczbę porcji"), ScannerDiary.decide(DiaryForm(sachet, "", MealType.LUNCH)))
        assertEquals(DiaryDecision.Ready(null, 1.5), ScannerDiary.decide(DiaryForm(sachet, "", MealType.LUNCH, portionsText = "1,5")))
        assertEquals("1", ScannerDiary.stepPortions("0,5", true))
        assertEquals("0,5", ScannerDiary.stepPortions("", true))
        assertEquals("", ScannerDiary.stepPortions("0,5", false))
        assertEquals("20", ScannerDiary.stepPortions("20", true))
        assertTrue(ScannerDiary.decide(DiaryForm(sachet, "", MealType.LUNCH, portionsText = "25")) is DiaryDecision.Blocked)
        assertTrue(ScannerDiary.canSwitchToGrams(sachet)); assertFalse(ScannerDiary.canSwitchToGrams(sachet.copy(pieceWeightG = null)))
        assertEquals(DiaryDecision.Ready(null, 2.0), ScannerDiary.decide(DiaryForm(sachet, "10 g", MealType.LUNCH, portionMode = false)))
        assertEquals(DiaryDecision.Blocked("Brak wagi porcji — podaj liczbę porcji"), ScannerDiary.decide(DiaryForm(sachet.copy(pieceWeightG = null), "10 g", MealType.LUNCH, portionMode = false)))
    }

    // --- ścieżka zapisu -----------------------------------------------------------------------------------------------------------------------------------

    @Test fun `zapis gramow - wpis z typem, czasem teraz, skladnikami i wartosciami z silnika dan, suma dnia`() = runBlocking {
        val e = env(p(1, "Mleko 2%", 50.0))
        val r = e.logger.add(e.products.rows[1]!!, DiaryDecision.Ready(200.0, null), MealType.BREAKFAST) as ScanLogResult.Added
        val log = e.logs.logs.single()
        assertEquals(100, log.calories); assertEquals(r.kcal, 100); assertEquals("BREAKFAST", log.mealType)
        assertEquals(DayKeys.of(now), log.dayKey); assertEquals(now, log.timestampMs)               // tylko dziś, czas = teraz
        assertEquals(EstimateSource.DATABASE, log.estimateSource); assertNotNull(log.ingredientsJson)  // składniki zjedzonej porcji (edycja wpisu 2e)
        assertEquals(100, r.todayKcal); assertFalse(r.estimate)
    }

    @Test fun `opis wpisu ze skanera jest krotki, a opis z silnika dan (Kuchnia) bez zmian`() = runBlocking {
        val e = env(p(1, "Mleko 2%", 50.0))
        val r = e.logger.add(e.products.rows[1]!!, DiaryDecision.Ready(206.3, null), MealType.LUNCH) as ScanLogResult.Added
        assertEquals("Mleko 2% (Marka): 206,3 g", r.description); assertEquals("Mleko 2% (Marka): 206,3 g", e.logs.logs.single().mealDescription)
        val spec = com.bioos.data.dishes.DishSpec("Zupa", listOf(com.bioos.domain.dishes.IngredientRef(1, "Mleko 2%", 100.0)))
        val k = e.service.logDraft(spec, MealType.DINNER) as com.bioos.data.dishes.LogMealResult.Logged
        assertTrue("opis z Kuchni jak dotąd: ${k.entry.description}", k.entry.description.contains(" z ") || k.entry.description.contains("~"))
    }

    @Test fun `wpis z produktu niepotwierdzonego ma znacznik wykrzyknik, potwierdzony nie`() = runBlocking {
        val e = env(p(1, "Mleko 2%", 50.0, confirmed = false, source = ProductSource.OFF))
        val r = e.logger.add(e.products.rows[1]!!, DiaryDecision.Ready(100.0, null), MealType.LUNCH) as ScanLogResult.Added
        assertTrue(r.estimate); assertFalse(e.logs.logs.single().estimateConfirmed)
    }

    @Test fun `serwis odrzuca produkt z odchyleniem 108 nawet bez UI - nic nie jest zapisane`() = runBlocking {
        val e = env(p(1, "Łaciate mleko", 499.0, confirmed = false, source = ProductSource.OFF))
        val r = e.logger.add(e.products.rows[1]!!, DiaryDecision.Ready(100.0, null), MealType.LUNCH)
        assertTrue(r is ScanLogResult.Rejected && r.message.contains("potwierdź", ignoreCase = true)); assertTrue(e.logs.logs.isEmpty())
        e.products.rows[1] = e.products.rows[1]!!.copy(confirmed = true)
        assertTrue(e.logger.add(e.products.rows[1]!!, DiaryDecision.Ready(100.0, null), MealType.LUNCH) is ScanLogResult.Added)
    }

    @Test fun `granice ilosci - zero, ujemna, NaN i ponad limit sa odrzucone bez zapisu`() = runBlocking {
        val e = env(p(1, "Mleko 2%", 50.0))
        listOf(0.0, -5.0, Double.NaN, 10_001.0).forEach { g ->
            assertTrue("$g", e.logger.add(e.products.rows[1]!!, DiaryDecision.Ready(g, null), MealType.LUNCH) is ScanLogResult.Rejected)
        }
        assertTrue(e.logs.logs.isEmpty())
    }

    @Test fun `produkt porcjowy - wpis liczbą porcji tą samą drogą co Produkty`() = runBlocking {
        val e = env(p(1, "Witaminy", 40.0, portion = true, piece = 5.0))
        val r = e.logger.add(e.products.rows[1]!!, DiaryDecision.Ready(null, 1.5), MealType.SNACK) as ScanLogResult.Added
        assertEquals(60, e.logs.logs.single().calories); assertTrue(r.description.contains("1,5"))
    }

    @Test fun `cofniecie usuwa dokladnie ten wpis, powtorne cofniecie zwraca false`() = runBlocking {
        val e = env(p(1, "Mleko 2%", 50.0))
        val a = e.logger.add(e.products.rows[1]!!, DiaryDecision.Ready(100.0, null), MealType.LUNCH) as ScanLogResult.Added
        e.logger.add(e.products.rows[1]!!, DiaryDecision.Ready(50.0, null), MealType.DINNER)
        assertTrue(e.logger.undo(a.logId)); assertEquals(1, e.logs.logs.size); assertEquals(25, e.logs.logs.single().calories)
        assertFalse(e.logger.undo(a.logId))
    }

    @Test fun `podglad liczy ten sam silnik co zapis`() = runBlocking {
        val e = env(p(1, "Mleko 2%", 50.0, confirmed = false, source = ProductSource.OFF))
        val pv = e.service.previewProduct(1, 200.0)!!
        assertEquals(100.0, pv.macros.kcal, 0.01); assertTrue(pv.unconfirmed)
        assertNull(e.service.previewProduct(1, 0.0)); assertNull(e.service.previewProduct(99, 100.0))
    }
}
