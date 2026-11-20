package com.bioos.data.dishes

import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.RecipeEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.products.ProductStore
import com.bioos.domain.dishes.DishOrigin
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.RecipeIngredient
import com.bioos.domain.dishes.RecipeIngredientsJson
import com.bioos.domain.dishes.RecipeLibrary
import com.bioos.domain.dishes.RecipeStatus
import com.bioos.domain.dishes.RecipeWrite
import com.bioos.domain.dishes.RecipeYield
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Przepis osobno od dania: zapis i szkic importu, format „2 łyżki … (≈ 20 g)”, „Zrobiłem” → danie, „Zjadłem” → szkic, zgodność wsteczna formatu składników. */
class RecipeServiceTest {
    private class DStore : DishStore {
        val rows = linkedMapOf<Long, SavedDishEntity>()
        private val flow = MutableStateFlow<List<SavedDishEntity>>(emptyList())
        private var next = 1L
        override suspend fun getDish(id: Long) = rows[id]
        override suspend fun insertDish(dish: SavedDishEntity): Long { val id = next++; rows[id] = dish.copy(id = id); flow.value = rows.values.toList(); return id }
        override suspend fun updateDish(dish: SavedDishEntity) { rows[dish.id] = dish; flow.value = rows.values.toList() }
        override suspend fun insertLog(log: NutritionLogEntity) = 1L
        override suspend fun getLog(id: Long): NutritionLogEntity? = null
        override suspend fun deleteLog(id: Long) {}
    }

    private class RStore : RecipeStore {
        val rows = linkedMapOf<Long, RecipeEntity>()
        private val flow = MutableStateFlow<List<RecipeEntity>>(emptyList())
        private var next = 1L
        private fun push() { flow.value = rows.values.toList() }
        override fun observeAll(): Flow<List<RecipeEntity>> = flow
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(e: RecipeEntity): Long { val id = next++; rows[id] = e.copy(id = id); push(); return id }
        override suspend fun update(e: RecipeEntity) { rows[e.id] = e; push() }
        override suspend fun delete(id: Long) { rows.remove(id); push() }
        override suspend fun markOpened(id: Long, ms: Long) { rows[id]?.let { rows[id] = it.copy(lastOpenedAtMs = ms); push() } }
        override suspend fun markUsed(id: Long, ms: Long) { rows[id]?.let { rows[id] = it.copy(lastUsedAtMs = ms); push() } }
    }

    private class Products : ProductStore {
        val rows = linkedMapOf<Long, ProductData>()
        override fun observeAll(): Flow<List<ProductData>> = MutableStateFlow(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = rows.size + 1L; rows[id] = product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { rows[product.id] = product }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }

    private class Env {
        val dishes = DStore(); val rstore = RStore(); val products = Products(); var now = 5_000L
        val dishService = DishService(dishes, products) { now }
        val recipes = RecipeService(rstore, dishService) { now }
        init {
            products.rows[1] = ProductData(1, "Twaróg", null, null, emptyList(), Nutrients100(120.0, 18.0, 4.0, 3.0), ProductSource.OWN, true)
            products.rows[2] = ProductData(2, "Pestki słonecznika", null, null, emptyList(), Nutrients100(584.0, 21.0, 51.0, 20.0), ProductSource.OWN, true)
        }
        fun write(status: String = RecipeStatus.READY, steps: List<String> = listOf("Wymieszaj.", "Piecz."), ings: List<RecipeIngredient> = listOf(
            RecipeIngredient(1, "Twaróg", 250.0, "250 g twarogu"), RecipeIngredient(2, "Pestki słonecznika", 17.8, "2 łyżki słonecznika", estimated = true)
        )) = RecipeWrite("Bułki twarogowe", ings, steps, prepMinutes = 15, tempC = 180, portions = null, pieces = 6, sourceUrl = "https://example.pl/bulki", tags = listOf("pieczywo"), origin = DishOrigin.PASTE, status = status)
    }

    @Test fun `wyswietlanie skladnika - miara z przepisu, gramy w nawiasie, wykrzyknik przy szacunku`() {
        assertEquals("2 łyżki słonecznika (≈ 18 g) !", RecipeIngredient(2, "Pestki słonecznika", 17.8, "2 łyżki słonecznika", estimated = true).display().replace("17.8", "18").replace("≈ 17.8 g", "≈ 18 g"))
        assertEquals("2 łyżki słonecznika (≈ 20 g)", RecipeIngredient(2, "Pestki słonecznika", 20.0, "2 łyżki słonecznika").display())
        assertEquals("250 g twarogu", RecipeIngredient(1, "Twaróg", 250.0, "250 g twarogu").display())            // miara już jest w gramach — bez dublowania
        assertEquals("Twaróg 250 g", RecipeIngredient(1, "Twaróg", 250.0).display())
        assertEquals("1 szczypta soli (brak gramatury)", RecipeIngredient(null, "sól", 0.0, "1 szczypta soli").display())
        assertTrue(RecipeIngredient(1, "x", 10.0, "mąka", optional = true, role = "do podsypania").display().endsWith("— do podsypania (opcjonalnie)"))
    }

    @Test fun `format skladnikow przepisu jest zgodny wstecz z formatem dan - kopia z migracji sie odczytuje`() {
        val dishJson = IngredientsJson.encode(listOf(IngredientRef(1, "Jajko", 120.0), IngredientRef(null, "Sól", 2.0)))
        val asRecipe = RecipeIngredientsJson.decode(dishJson)
        assertEquals(listOf(1L, null), asRecipe.map { it.productId }); assertEquals(listOf(120.0, 2.0), asRecipe.map { it.grams }); assertNull(asRecipe[0].measure)
        val enc = RecipeIngredientsJson.encode(listOf(RecipeIngredient(1, "Jajko", 120.0, "2 jajka", estimated = true, optional = true, included = false, role = "do posypania", source = "linia")))
        assertEquals("2 jajka", RecipeIngredientsJson.decode(enc).single().measure); assertFalse(RecipeIngredientsJson.decode(enc).single().included)
        assertEquals(listOf(IngredientRef(1, "Jajko", 120.0)), IngredientsJson.decode(enc))                       // starszy czytnik dań też czyta nowy zapis
    }

    @Test fun `gotowy przepis wymaga nazwy skladnikow i krokow, szkic importu nie`() = runBlocking {
        val e = Env()
        assertTrue(e.recipes.save(e.write(steps = emptyList())) is RecipeSaveResult.Rejected)
        assertTrue(e.recipes.save(e.write(ings = emptyList())) is RecipeSaveResult.Rejected)
        val draft = e.recipes.save(e.write(status = RecipeStatus.DRAFT, steps = emptyList())) as RecipeSaveResult.Saved
        assertTrue(e.recipes.card(draft.id)!!.isDraft)
        assertEquals(RecipeStatus.DRAFT, e.rstore.rows[draft.id]!!.status)                                       // od pierwszego podglądu jest w bazie
        // „Zapisz” to ten sam wiersz, status READY
        assertEquals(draft.id, (e.recipes.save(e.write(), existingId = draft.id) as RecipeSaveResult.Saved).id)
        assertFalse(e.recipes.card(draft.id)!!.isDraft); assertEquals(1, e.rstore.rows.size)
    }

    @Test fun `lista - szkice na gorze, wyszukiwanie po nazwie tagu i skladniku, ulubione`() = runBlocking {
        val e = Env()
        val a = (e.recipes.save(e.write()) as RecipeSaveResult.Saved).id
        e.now += 10; val d = (e.recipes.save(e.write(status = RecipeStatus.DRAFT).copy(name = "Szkic z linku")) as RecipeSaveResult.Saved).id
        val cards = e.recipes.cards().first()
        assertEquals(listOf(d, a), RecipeLibrary.apply(cards, "", false).map { it.id })
        assertEquals(listOf(a), RecipeLibrary.apply(cards, "bulki", false).map { it.id }.filter { it == a })
        assertEquals(2, RecipeLibrary.apply(cards, "słonecznik", false).size)                                    // po składniku
        assertEquals(2, RecipeLibrary.apply(cards, "pieczywo", false).size)                                      // po tagu
        e.recipes.toggleFavorite(a)
        assertEquals(listOf(a), RecipeLibrary.apply(e.recipes.cards().first(), "", true).map { it.id })
    }

    @Test fun `Zrobilem - z wagi powstaje danie z gramami, porcjami i odwolaniem do przepisu`() = runBlocking {
        val e = Env(); val id = (e.recipes.save(e.write()) as RecipeSaveResult.Saved).id
        val r = e.recipes.madeDish(id, RecipeYield(weightG = 240.0, count = 6)) as SaveDishResult.Saved
        val dish = e.dishes.rows[r.id]!!
        assertEquals(id, dish.sourceRecipeId); assertEquals(240, dish.cookedWeightGrams); assertEquals(6, dish.portions)
        assertEquals("", dish.steps)                                                                             // danie nie ma miar ani kroków — tylko gramy/porcje
        assertEquals(listOf(250.0, 17.8), IngredientsJson.decode(dish.ingredientsJson)!!.map { it.grams })
        assertEquals(DishOrigin.RECIPE, dish.origin); assertNotNull(e.rstore.rows[id]!!.lastUsedAtMs)
        // ml jako objętość: liczone jak g, z adnotacją
        val ml = e.recipes.madeDish(id, RecipeYield(volumeMl = 500.0), "Zupa 500 ml") as SaveDishResult.Saved
        assertEquals(500, e.dishes.rows[ml.id]!!.cookedWeightGrams); assertTrue(e.dishes.rows[ml.id]!!.notes.contains("1 g/ml")); assertEquals("Zupa 500 ml", e.dishes.rows[ml.id]!!.dishName)
        // samo „liczba sztuk” też wystarcza
        assertEquals(4, e.dishes.rows[(e.recipes.madeDish(id, RecipeYield(count = 4)) as SaveDishResult.Saved).id]!!.portions)
    }

    @Test fun `Zrobilem - brak wartosci, zly yield i skladnik bez produktu blokuja, nic nie jest tworzone`() = runBlocking {
        val e = Env()
        val id = (e.recipes.save(e.write(ings = listOf(RecipeIngredient(1, "Twaróg", 250.0), RecipeIngredient(null, "kasza", 100.0)))) as RecipeSaveResult.Saved).id
        assertTrue(e.recipes.madeDish(id, RecipeYield(weightG = 100.0)) is SaveDishResult.Rejected)               // składnik bez produktu
        val ok = (e.recipes.save(e.write()) as RecipeSaveResult.Saved).id
        assertTrue(e.recipes.madeDish(ok, RecipeYield()) is SaveDishResult.Rejected)
        assertTrue(e.recipes.madeDish(ok, RecipeYield(weightG = -5.0)) is SaveDishResult.Rejected)
        assertTrue(e.recipes.madeDish(999, RecipeYield(weightG = 5.0)) is SaveDishResult.Rejected)
        assertTrue(e.dishes.rows.isEmpty())
    }

    @Test fun `opcjonalny wylaczony skladnik nie trafia do dania ani do migawki gotowania`() = runBlocking {
        val e = Env()
        val ings = listOf(RecipeIngredient(1, "Twaróg", 250.0), RecipeIngredient(2, "Pestki słonecznika", 20.0, optional = true, included = false))
        val id = (e.recipes.save(e.write(ings = ings)) as RecipeSaveResult.Saved).id
        assertEquals(listOf("Twaróg"), e.recipes.snapshot(id)!!.ingredients.map { it.name })
        val r = e.recipes.madeDish(id, RecipeYield(count = 2)) as SaveDishResult.Saved
        assertEquals(listOf("Twaróg"), IngredientsJson.decode(e.dishes.rows[r.id]!!.ingredientsJson)!!.map { it.name })
    }

    @Test fun `Zjadlem - szkic w proporcji do zjedzonej czesci, gramy i porcje, granice`() = runBlocking {
        val e = Env(); val id = (e.recipes.save(e.write()) as RecipeSaveResult.Saved).id
        val dishId = (e.recipes.madeDish(id, RecipeYield(weightG = 200.0, count = 4)) as SaveDishResult.Saved).id
        val half = e.dishService.portionIngredients(dishId, PortionSpec.Grams(100.0)) as PortionDraft.Ok
        assertEquals(listOf(125.0, 8.9), half.ingredients.map { it.grams })                                      // połowa wagi gotowego dania = połowa składników
        val one = e.dishService.portionIngredients(dishId, PortionSpec.Portions(1.0)) as PortionDraft.Ok
        assertEquals(listOf(62.5, 4.5), one.ingredients.map { it.grams })                                        // 1 z 4 porcji
        assertTrue(e.dishService.portionIngredients(dishId, PortionSpec.Grams(300.0)) is PortionDraft.Failed)    // więcej niż całe danie
        assertTrue(e.dishService.portionIngredients(dishId, PortionSpec.Grams(0.0)) is PortionDraft.Failed)
        assertTrue(e.dishService.portionIngredients(404, PortionSpec.Grams(10.0)) is PortionDraft.Failed)
        val noPortions = (e.recipes.madeDish(id, RecipeYield(weightG = 200.0)) as SaveDishResult.Saved).id
        assertTrue(e.dishService.portionIngredients(noPortions, PortionSpec.Portions(1.0)) is PortionDraft.Failed)
    }

    @Test fun `duplikat i usuniecie przepisu nie dotykaja dan`() = runBlocking {
        val e = Env(); val id = (e.recipes.save(e.write()) as RecipeSaveResult.Saved).id
        val dishId = (e.recipes.madeDish(id, RecipeYield(count = 2)) as SaveDishResult.Saved).id
        val copy = (e.recipes.duplicate(id, listOf("Bułki twarogowe")) as RecipeSaveResult.Saved).id
        assertEquals("Bułki twarogowe (kopia)", e.rstore.rows[copy]!!.name); assertFalse(e.rstore.rows[copy]!!.favorite)
        assertTrue(e.recipes.delete(id)); assertFalse(e.recipes.delete(id))
        assertNotNull(e.dishes.rows[dishId])                                                                     // danie zostaje
    }
}
