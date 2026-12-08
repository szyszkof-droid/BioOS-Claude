package com.bioos.data.dishes

import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.products.ProductStore
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.dishes.MealType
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

/** Edycja składników wpisu dziennika (v35): zapis składników przy wpisie, zmiana gramatury i ponowny wybór produktu; sumy liczy silnik dań. */
class LogEditServiceTest {
    private class FakeDishStore : DishStore {
        val dishes = linkedMapOf<Long, SavedDishEntity>(); val logs = mutableListOf<NutritionLogEntity>(); private var next = 1L
        override suspend fun getDish(id: Long) = dishes[id]
        override suspend fun insertDish(dish: SavedDishEntity): Long { val id = next++; dishes[id] = dish.copy(id = id); return id }
        override suspend fun updateDish(dish: SavedDishEntity) { dishes[dish.id] = dish }
        override suspend fun insertLog(log: NutritionLogEntity): Long { val id = (logs.size + 1).toLong(); logs += log.copy(id = id); return id }
        override suspend fun getLog(id: Long) = logs.firstOrNull { it.id == id }
        override suspend fun updateLog(log: NutritionLogEntity) { val i = logs.indexOfFirst { it.id == log.id }; if (i >= 0) logs[i] = log }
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

    private val rice = Nutrients100(360.0, 7.0, 1.0, 80.0, fiberG = 1.0, sodiumMg = 5.0, potassiumMg = 100.0, magnesiumMg = 30.0, zincMg = 1.0, seleniumMcg = 10.0, vitaminDIu = 0.0, omega3Mg = 0.0)
    private val oil = Nutrients100(900.0, 0.0, 100.0, 0.0, fiberG = 0.0, sodiumMg = 0.0, potassiumMg = 0.0, magnesiumMg = 0.0, zincMg = 0.0, seleniumMcg = 0.0, vitaminDIu = 0.0, omega3Mg = 0.0)
    private val pasta = Nutrients100(350.0, 12.0, 2.0, 70.0, fiberG = 3.0, sodiumMg = 5.0, potassiumMg = 150.0, magnesiumMg = 40.0, zincMg = 1.2, seleniumMcg = 15.0, vitaminDIu = 0.0, omega3Mg = 0.0)

    private class Env(val dishes: FakeDishStore, val products: FakeProducts, val dish: DishService, val edit: LogEditService)

    private fun env(): Env {
        val d = FakeDishStore(); val p = FakeProducts()
        fun add(id: Long, name: String, n: Nutrients100) { p.rows[id] = ProductData(id, name, null, null, emptyList(), n, ProductSource.OWN, true) }
        add(1, "Ryż", rice); add(2, "Olej", oil); add(3, "Makaron", pasta)
        val service = DishService(d, p) { 1_800_000_000_000L }
        return Env(d, p, service, LogEditService(d, service))
    }

    @Test fun `podglad porcji i wybor energii sa zapisywane razem`() = runBlocking {
        val e = env()
        val product = e.products.rows.getValue(1).copy(source = ProductSource.LABEL,
            nutrients = Nutrients100(186.0, 20.0, 0.4, 3.6))
        e.products.rows[1] = product
        val ref = IngredientRef(1, product.name, 250.0)
        val id = (e.dish.logDraft(DishSpec("Test", listOf(ref)), MealType.LUNCH) as LogMealResult.Logged).logId
        val initial = requireNotNull(e.dishes.getLog(id))
        val portion = listOf(ref.copy(grams = 500.0))
        val preview = e.edit.preview(id, portion) as LogEditPreview.Ok
        assertEquals(PortionEnergyOptions(930, 490, PortionEnergySource.LABEL), preview.energyOptions)
        assertEquals(initial, e.dishes.getLog(id))
        val saved = e.edit.saveEdit(id, portion, null, initial.timestampMs, energySource = PortionEnergySource.MACROS,
            expectedPreview = preview) as LogEditResult.Ok
        assertEquals(490, saved.kcalAfter)
        val reopened = e.edit.preview(id, null) as LogEditPreview.Ok
        assertEquals(PortionEnergyOptions(930, 490, PortionEnergySource.MACROS), reopened.energyOptions)
        assertTrue(e.edit.saveEdit(id, null, null, initial.timestampMs, energySource = PortionEnergySource.LABEL,
            expectedPreview = preview) is LogEditResult.Rejected)
        val restored = e.edit.saveEdit(id, null, null, initial.timestampMs, energySource = PortionEnergySource.LABEL,
            expectedPreview = reopened) as LogEditResult.Ok
        assertEquals(930, restored.kcalAfter)
    }

    private fun logMeal(e: Env): Long = runBlocking {
        val spec = DishSpec("Ryż z olejem", listOf(IngredientRef(1, "Ryż", 100.0), IngredientRef(2, "Olej", 10.0)))
        (e.dish.logDraft(spec, MealType.LUNCH) as LogMealResult.Logged).logId
    }

    @Test fun `tytul produktu pokazuje aktualna gramature takze dla starego wpisu`() = runBlocking {
        val e = env()
        e.products.rows[1] = e.products.rows.getValue(1).copy(brand = "Bio")
        val id = (e.dish.logProductGrams(1, 50.0, MealType.SNACK) as LogMealResult.Logged).logId
        val before = e.dishes.logs.single()
        val after = (e.edit.changeGrams(id, 0, 100.5) as LogEditResult.Ok).entry
        assertEquals("Ryż (Bio): 50 g", before.mealDescription)
        assertEquals("Ryż (Bio): 100,5 g", after.mealDescription)
        val stale = after.copy(mealDescription = before.mealDescription)
        assertEquals(after, com.bioos.domain.nutrition.ProductLogTitle.forDisplay(stale))
        val custom = stale.copy(mealDescription = "Domowy obiad: 50 g")
        assertEquals(custom, com.bioos.domain.nutrition.ProductLogTitle.forDisplay(custom))
    }

    @Test fun `wpis z szkicu zapisuje skladniki zjedzonej porcji`() {
        val e = env(); val id = logMeal(e)
        val refs = IngredientsJson.decode(e.dishes.logs.single { it.id == id }.ingredientsJson)!!
        assertEquals(listOf(100.0, 10.0), refs.map { it.grams }); assertEquals(listOf(1L, 2L), refs.map { it.productId })
    }

    @Test fun `czesc zjedzona - skladniki skalowane do zjedzonej porcji`() {
        val e = env()
        val id = runBlocking { (e.dish.logDraft(DishSpec("Ryż z olejem", listOf(IngredientRef(1, "Ryż", 100.0), IngredientRef(2, "Olej", 10.0))), MealType.LUNCH, eatenGrams = 55.0) as LogMealResult.Logged).logId }
        val refs = IngredientsJson.decode(e.dishes.logs.single { it.id == id }.ingredientsJson)!!
        assertEquals(listOf(50.0, 5.0), refs.map { it.grams })
    }

    @Test fun `zmiana gramatury przelicza sumy silnikiem dan i zachowuje czas dzien opis i typ`() {
        val e = env(); val id = logMeal(e); val before = e.dishes.logs.single { it.id == id }
        val r = runBlocking { e.edit.changeGrams(id, 0, 200.0) } as LogEditResult.Ok
        val after = e.dishes.logs.single { it.id == id }
        assertEquals(before.calories + 360, after.calories)                      // +100 g ryżu = +360 kcal
        assertEquals(before.dayKey, after.dayKey); assertEquals(before.timestampMs, after.timestampMs); assertEquals(before.mealDescription, after.mealDescription); assertEquals(before.mealType, after.mealType)
        assertEquals(before.calories, r.kcalBefore); assertEquals(after.calories, r.kcalAfter)
        assertEquals(200.0, IngredientsJson.decode(after.ingredientsJson)!![0].grams, 1e-9)
    }

    @Test fun `ponowny wybor produktu zachowuje gramature, zmienia liczby`() {
        val e = env(); val id = logMeal(e); val before = e.dishes.logs.single { it.id == id }
        val r = runBlocking { e.edit.replaceProduct(id, 0, e.products.rows[3]!!) }
        assertTrue(r.toString(), r is LogEditResult.Ok)
        val after = e.dishes.logs.single { it.id == id }
        val refs = IngredientsJson.decode(after.ingredientsJson)!!
        assertEquals(3L, refs[0].productId); assertEquals("Makaron", refs[0].name); assertEquals(100.0, refs[0].grams, 1e-9)
        assertEquals(before.calories - 10, after.calories)                       // 350 zamiast 360 kcal / 100 g
        assertEquals(before.proteinG + 5, after.proteinG)                        // 12 zamiast 7 g białka / 100 g
    }

    @Test fun `usuniecie skladnika, ostatniego nie wolno`() {
        val e = env(); val id = logMeal(e)
        assertTrue(runBlocking { e.edit.removeIngredient(id, 1) } is LogEditResult.Ok)
        assertEquals(1, IngredientsJson.decode(e.dishes.logs.single { it.id == id }.ingredientsJson)!!.size)
        val last = runBlocking { e.edit.removeIngredient(id, 0) }
        assertTrue(last is LogEditResult.Rejected && last.message.contains("co najmniej jeden"))
    }

    @Test fun `bledne dane sa odrzucane z komunikatem i wpis zostaje bez zmian`() {
        val e = env(); val id = logMeal(e); val before = e.dishes.logs.single { it.id == id }
        for (g in listOf(0.0, -5.0, Double.NaN, 6000.0)) assertTrue("g=$g", runBlocking { e.edit.changeGrams(id, 0, g) } is LogEditResult.Rejected)
        assertTrue(runBlocking { e.edit.changeGrams(id, 7, 10.0) } is LogEditResult.Rejected)
        assertEquals(before, e.dishes.logs.single { it.id == id })
    }

    @Test fun `produkt usuniety z bazy to blad z nazwa, nie zgadywanie`() {
        val e = env(); val id = logMeal(e); e.products.rows.remove(2)
        val r = runBlocking { e.edit.changeGrams(id, 0, 120.0) }
        assertTrue(r is LogEditResult.Rejected && r.message.contains("Olej"))
        val lines = runBlocking { e.edit.load(id) }!!
        assertEquals(listOf(true, false), lines.map { it.productKnown })
    }

    @Test fun `wpis bez skladnikow nie jest przeliczany`() {
        val e = env()
        val id = runBlocking { e.dishes.insertLog(NutritionLogEntity(dayKey = "2026-11-24", timestampMs = 1, mealDescription = "ręczny", calories = 300, proteinG = 10, fatG = 10, carbsG = 40)) }
        assertNull(runBlocking { e.edit.load(id) })
        val r = runBlocking { e.edit.save(id, listOf(IngredientRef(1, "Ryż", 50.0))) }
        assertTrue(r is LogEditResult.Rejected && r.message.contains("Popraw liczby"))
        assertEquals(300, e.dishes.logs.single().calories)
    }

    @Test fun `brak wpisu to komunikat`() {
        val e = env()
        assertTrue(runBlocking { e.edit.changeGrams(99, 0, 10.0) } is LogEditResult.Rejected)
        assertNotNull(runBlocking { e.edit.save(99, listOf(IngredientRef(1, "Ryż", 50.0))) })
    }

    // ---- 2e1: podgląd „Razem po zmianach” (bez zapisu, ten sam silnik co zapis) ----

    @Test fun `podglad liczy te same sumy co zapis i niczego nie zapisuje`() {
        val e = env(); val id = logMeal(e); val before = e.dishes.logs.single { it.id == id }
        val refs = IngredientsJson.decode(before.ingredientsJson)!!.toMutableList().also { it[0] = it[0].copy(grams = 200.0) }
        val pv = runBlocking { e.edit.preview(id, refs) } as LogEditPreview.Ok
        assertEquals(before.calories + 360, pv.kcal); assertEquals(before.calories, pv.kcalBefore)
        assertEquals("podgląd nie zmienia wpisu", before, e.dishes.logs.single { it.id == id })
        val saved = runBlocking { e.edit.save(id, refs) } as LogEditResult.Ok
        assertEquals(pv.kcal, saved.kcalAfter); assertEquals(pv.proteinG, saved.entry.proteinG); assertEquals(pv.fatG, saved.entry.fatG); assertEquals(pv.carbsG, saved.entry.carbsG)
    }

    @Test fun `podglad odrzuca bledne dane tak jak zapis`() {
        val e = env(); val id = logMeal(e)
        val refs = IngredientsJson.decode(e.dishes.logs.single { it.id == id }.ingredientsJson)!!
        for (g in listOf(0.0, -1.0, Double.NaN, 6000.0)) assertTrue("g=$g", runBlocking { e.edit.preview(id, refs.map { it.copy(grams = g) }) } is LogEditPreview.Rejected)
        assertTrue(runBlocking { e.edit.preview(id, emptyList()) } is LogEditPreview.Rejected)
        assertTrue(runBlocking { e.edit.preview(999L, refs) } is LogEditPreview.Rejected)
    }

    // ---- 2e2: typ posiłku i godzina (saveEdit) — tylko mealType i timestampMs, w jednym zapisie ----

    private val utc = java.time.ZoneId.of("UTC")
    private fun ms(h: Int, m: Int, sec: Int = 0) = java.time.LocalDateTime.of(2026, 11, 27, h, m, sec).atZone(utc).toInstant().toEpochMilli()
    /** Wpis z kontrolowanym dniem i czasem (deterministycznie, bez zależności od zegara). */
    private fun pinned(e: Env, id: Long, dayKey: String = "2026-11-27", ts: Long = ms(12, 20, 32)): NutritionLogEntity {
        val i = e.dishes.logs.indexOfFirst { it.id == id }
        e.dishes.logs[i] = e.dishes.logs[i].copy(dayKey = dayKey, timestampMs = ts); return e.dishes.logs[i]
    }

    @Test fun `zmiana samego typu przenosi grupe i nie rusza liczb dnia ani czasu`() {
        val e = env(); val id = logMeal(e); val before = pinned(e, id)
        val r = runBlocking { e.edit.saveEdit(id, null, com.bioos.domain.nutrition.LogMetaEdit("DINNER", 12 * 60 + 20), ms(13, 0), utc) } as LogEditResult.Ok
        val after = e.dishes.logs.single { it.id == id }
        assertEquals("DINNER", after.mealType)
        assertEquals(before.copy(mealType = "DINNER"), after)                         // wszystko inne bez zmian: kcal, makro, mikro, dzień, czas, opis, składniki
        assertEquals(before.calories, r.kcalAfter)
    }

    @Test fun `zmiana godziny zmienia tylko znacznik czasu i zostaje w tym samym dniu`() {
        val e = env(); val id = logMeal(e); val before = pinned(e, id)
        runBlocking { e.edit.saveEdit(id, null, com.bioos.domain.nutrition.LogMetaEdit(before.mealType, 8 * 60 + 5), ms(13, 0), utc) }
        val after = e.dishes.logs.single { it.id == id }
        assertEquals(ms(8, 5), after.timestampMs); assertEquals(before.copy(timestampMs = ms(8, 5)), after); assertEquals("2026-11-27", after.dayKey)
    }

    @Test fun `godzina z przyszlosci albo wpis z innego dnia - odrzucone, nic nie zapisane`() {
        val e = env(); val id = logMeal(e); val before = pinned(e, id)
        val future = runBlocking { e.edit.saveEdit(id, null, com.bioos.domain.nutrition.LogMetaEdit("LUNCH", 14 * 60), ms(13, 0), utc) }
        assertTrue(future is LogEditResult.Rejected && future.message.contains("późniejsza"))
        assertEquals(before, e.dishes.logs.single { it.id == id })
        val old = pinned(e, id, dayKey = "2026-11-26", ts = java.time.LocalDateTime.of(2026, 11, 26, 20, 0).atZone(utc).toInstant().toEpochMilli())
        val r = runBlocking { e.edit.saveEdit(id, null, com.bioos.domain.nutrition.LogMetaEdit("DINNER", 20 * 60), ms(13, 0), utc) }
        assertTrue(r is LogEditResult.Rejected && r.message.contains("dzisiaj")); assertEquals(old, e.dishes.logs.single { it.id == id })
    }

    @Test fun `brak typu mozna ustawic i wyczyscic`() {
        val e = env(); val id = logMeal(e); pinned(e, id)
        runBlocking { e.edit.saveEdit(id, null, com.bioos.domain.nutrition.LogMetaEdit(null, 12 * 60 + 20), ms(13, 0), utc) }
        assertEquals(null, e.dishes.logs.single { it.id == id }.mealType)
        runBlocking { e.edit.saveEdit(id, null, com.bioos.domain.nutrition.LogMetaEdit("SNACK", 12 * 60 + 20), ms(13, 0), utc) }
        assertEquals("SNACK", e.dishes.logs.single { it.id == id }.mealType)
    }

    @Test fun `skladniki i typ w jednym zapisie, blad czesci cofa calosc`() {
        val e = env(); val id = logMeal(e); val before = pinned(e, id)
        val refs = IngredientsJson.decode(before.ingredientsJson)!!.toMutableList().also { it[0] = it[0].copy(grams = 200.0) }
        val ok = runBlocking { e.edit.saveEdit(id, refs, com.bioos.domain.nutrition.LogMetaEdit("DINNER", 12 * 60 + 20), ms(13, 0), utc) } as LogEditResult.Ok
        val after = e.dishes.logs.single { it.id == id }
        assertEquals(before.calories + 360, after.calories); assertEquals("DINNER", after.mealType); assertEquals(before.timestampMs, after.timestampMs)
        assertEquals(ok.kcalAfter, after.calories)
        val bad = runBlocking { e.edit.saveEdit(id, refs.map { it.copy(grams = 100.0) }, com.bioos.domain.nutrition.LogMetaEdit("LUNCH", 23 * 60), ms(13, 0), utc) }
        assertTrue(bad is LogEditResult.Rejected); assertEquals("zmiana składników nie zapisała się częściowo", after, e.dishes.logs.single { it.id == id })
    }

    @Test fun `brak wpisu daje komunikat`() {
        val e = env()
        assertTrue(runBlocking { e.edit.saveEdit(404L, null, com.bioos.domain.nutrition.LogMetaEdit(null, 0), ms(13, 0), utc) } is LogEditResult.Rejected)
    }

    // ---- 2e3: dodanie składnika do istniejącego wpisu (saveEdit): przeliczenie silnikiem dań, atomowo z innymi zmianami, tylko dziś ----

    private fun addPasta(e: Env, id: Long, grams: Double = 100.0): List<IngredientRef> =
        IngredientsJson.decode(e.dishes.logs.single { it.id == id }.ingredientsJson)!! + IngredientRef(3, "Makaron", grams)

    @Test fun `dodanie skladnika przelicza kcal makro i zapisuje skladnik, czas dzien opis zostaja`() {
        val e = env(); val id = logMeal(e); val before = pinned(e, id)
        val r = runBlocking { e.edit.saveEdit(id, addPasta(e, id), null, ms(13, 0), utc) } as LogEditResult.Ok
        val after = e.dishes.logs.single { it.id == id }
        assertEquals(before.calories + 350, after.calories); assertEquals(before.proteinG + 12, after.proteinG)          // 100 g makaronu: 350 kcal, 12 g białka
        assertEquals(3, IngredientsJson.decode(after.ingredientsJson)!!.size); assertEquals(3L, IngredientsJson.decode(after.ingredientsJson)!!.last().productId)
        assertEquals(before.dayKey, after.dayKey); assertEquals(before.timestampMs, after.timestampMs); assertEquals(before.mealDescription, after.mealDescription); assertEquals(before.mealType, after.mealType)
        assertEquals(before.calories, r.kcalBefore); assertEquals(after.calories, r.kcalAfter)
    }

    @Test fun `podglad dodania zgadza sie z zapisem`() {
        val e = env(); val id = logMeal(e); pinned(e, id)
        val refs = addPasta(e, id, 150.0)
        val pv = runBlocking { e.edit.preview(id, refs) } as LogEditPreview.Ok
        val saved = runBlocking { e.edit.saveEdit(id, refs, null, ms(13, 0), utc) } as LogEditResult.Ok
        assertEquals(pv.kcal, saved.kcalAfter); assertEquals(pv.proteinG, saved.entry.proteinG); assertEquals(pv.fatG, saved.entry.fatG); assertEquals(pv.carbsG, saved.entry.carbsG)
    }

    @Test fun `dodanie skladnika i zmiana typu w jednym zapisie, blad czesci cofa calosc`() {
        val e = env(); val id = logMeal(e); val before = pinned(e, id)
        val ok = runBlocking { e.edit.saveEdit(id, addPasta(e, id), com.bioos.domain.nutrition.LogMetaEdit("DINNER", 12 * 60 + 20), ms(13, 0), utc) } as LogEditResult.Ok
        val after = e.dishes.logs.single { it.id == id }
        assertEquals("DINNER", after.mealType); assertEquals(before.calories + 350, after.calories); assertEquals(3, IngredientsJson.decode(after.ingredientsJson)!!.size); assertEquals(ok.kcalAfter, after.calories)
        val bad = runBlocking { e.edit.saveEdit(id, addPasta(e, id, 200.0), com.bioos.domain.nutrition.LogMetaEdit("LUNCH", 23 * 60), ms(13, 0), utc) }    // godzina z przyszłości
        assertTrue(bad is LogEditResult.Rejected); assertEquals("nowy składnik nie zapisał się częściowo", after, e.dishes.logs.single { it.id == id })
    }

    @Test fun `skladniki tylko we wpisach z dzisiaj - przeszly i przyszly dzien odrzucone bez zapisu`() {
        val e = env(); val id = logMeal(e)
        val past = pinned(e, id, dayKey = "2026-11-26", ts = java.time.LocalDateTime.of(2026, 11, 26, 20, 0).atZone(utc).toInstant().toEpochMilli())
        val rp = runBlocking { e.edit.saveEdit(id, addPasta(e, id), null, ms(13, 0), utc) }
        assertTrue(rp is LogEditResult.Rejected && rp.message.contains("dzisiaj")); assertEquals(past, e.dishes.logs.single { it.id == id })
        val future = pinned(e, id, dayKey = "2026-11-28", ts = java.time.LocalDateTime.of(2026, 11, 28, 9, 0).atZone(utc).toInstant().toEpochMilli())
        val rf = runBlocking { e.edit.saveEdit(id, addPasta(e, id), null, ms(13, 0), utc) }
        assertTrue(rf is LogEditResult.Rejected && rf.message.contains("dzisiaj")); assertEquals(future, e.dishes.logs.single { it.id == id })
    }

    @Test fun `limit skladnikow, zla gramatura i nieznany produkt odrzucane z komunikatem`() {
        val e = env(); val id = logMeal(e); val before = pinned(e, id)
        val many = List(com.bioos.domain.nutrition.LogAdd.MAX_INGREDIENTS + 1) { IngredientRef(1, "Ryż", 1.0) }
        val r1 = runBlocking { e.edit.saveEdit(id, many, null, ms(13, 0), utc) }
        assertTrue(r1 is LogEditResult.Rejected && r1.message.contains("najwyżej"))
        for (g in listOf(0.0, -3.0, Double.NaN, 6000.0)) assertTrue("g=$g", runBlocking { e.edit.saveEdit(id, addPasta(e, id, g), null, ms(13, 0), utc) } is LogEditResult.Rejected)
        e.products.rows.remove(3)
        val unknown = runBlocking { e.edit.saveEdit(id, IngredientsJson.decode(before.ingredientsJson)!! + IngredientRef(3, "Makaron", 100.0), null, ms(13, 0), utc) }
        assertTrue(unknown is LogEditResult.Rejected && unknown.message.contains("Makaron"))
        assertEquals(before, e.dishes.logs.single { it.id == id })
    }

    @Test fun `dzien niepelny wynika z nowych sum dnia`() {
        val e = env(); val id = logMeal(e); pinned(e, id)                      // ryż 100 g + olej 10 g = 450 kcal
        val dayKcal = { e.dishes.logs.filter { it.dayKey == "2026-11-27" }.sumOf { it.calories } }
        assertFalse(com.bioos.domain.nutrition.HistoryView.isComplete(dayKcal()))
        runBlocking { e.edit.saveEdit(id, addPasta(e, id, 200.0), null, ms(13, 0), utc) }     // +700 kcal
        assertEquals(1150, dayKcal()); assertTrue("po dodaniu dzień ma ≥ 1000 kcal", com.bioos.domain.nutrition.HistoryView.isComplete(dayKcal()))
    }
}
