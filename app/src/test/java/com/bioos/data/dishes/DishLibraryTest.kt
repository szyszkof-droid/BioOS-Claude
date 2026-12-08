package com.bioos.data.dishes

import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.kitchen.KitchenLlm
import com.bioos.data.micro.ImportReport
import com.bioos.data.micro.ProductsBackupService
import com.bioos.data.products.ProductStore
import com.bioos.domain.dishes.DishCard
import com.bioos.domain.dishes.DishFilter
import com.bioos.domain.dishes.DishLibrary
import com.bioos.domain.dishes.DishOrigin
import com.bioos.domain.dishes.DishSort
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.MealType
import com.bioos.domain.dishes.ParsedIngredient
import com.bioos.domain.dishes.RecipeMeta
import com.bioos.domain.dishes.RecipeMetaCodec
import com.bioos.domain.dishes.RecipeParse
import com.bioos.domain.dishes.RecipeParser
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.micro.ProductsFile
import com.bioos.domain.nutrition.EstimateSource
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

/** Moje dania i Moje przepisy: filtry i wyszukiwanie, zapis przepisu, sumy z DishCalc, wklejony tekst z atrapą modelu, eksport/import. */
class DishLibraryTest {
    // ---------- atrapy ----------
    private class Store : DishStore, DishLibraryStore {
        val rows = linkedMapOf<Long, SavedDishEntity>()
        val logs = mutableListOf<NutritionLogEntity>()
        private val flow = MutableStateFlow<List<SavedDishEntity>>(emptyList())
        private var next = 1L
        private fun push() { flow.value = rows.values.toList() }
        override fun observeAll(): Flow<List<SavedDishEntity>> = flow
        override suspend fun getDish(id: Long) = rows[id]
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insertDish(dish: SavedDishEntity): Long { val id = next++; rows[id] = dish.copy(id = id); push(); return id }
        override suspend fun insert(e: SavedDishEntity) = insertDish(e)
        override suspend fun updateDish(dish: SavedDishEntity) { rows[dish.id] = dish; push() }
        override suspend fun update(e: SavedDishEntity) = updateDish(e)
        override suspend fun delete(id: Long) { rows.remove(id); push() }
        override suspend fun insertLog(log: NutritionLogEntity): Long { logs += log.copy(id = logs.size + 1L); return logs.size.toLong() }
        override suspend fun getLog(id: Long) = logs.firstOrNull { it.id == id }
        override suspend fun deleteLog(id: Long) { logs.removeAll { it.id == id } }
        override suspend fun markUsed(id: Long, nowMs: Long) { rows[id]?.let { rows[id] = it.copy(lastUsedAtMs = nowMs); push() } }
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

    private val egg = Nutrients100(140.0, 12.0, 10.0, 1.0)
    private val rice = Nutrients100(360.0, 7.0, 1.0, 80.0)
    private class Env(val store: Store, val products: Products, val service: DishService, val library: DishLibraryService)

    private fun env(now: () -> Long = { 1_000L }): Env {
        val s = Store(); val p = Products()
        p.rows[1] = ProductData(1, "Jajko", null, "5900000000001", emptyList(), egg, ProductSource.OWN, true)
        p.rows[2] = ProductData(2, "Ryż", "Sonko", null, emptyList(), rice, ProductSource.OWN, true)
        return Env(s, p, DishService(s, p, now), DishLibraryService(s))
    }

    private val eggRice = listOf(IngredientRef(1, "Jajko", 100.0), IngredientRef(2, "Ryż", 100.0))

    private fun card(id: Long, name: String, protein: Int = 20, portions: Int? = null, prep: Int? = null, fav: Boolean = false, used: Long? = null, steps: List<String> = emptyList(), tags: List<String> = emptyList(), ingr: String = "") =
        DishCard(id, name, ingr, 400, 600, protein, portions, prep, steps, "", tags, DishOrigin.MANUAL, fav, used, true, true)

    // ---------- sekcje bez duplikatów ----------

    @Test fun `sekcje listy - danie nie powtarza sie miedzy ostatnio otwierane, ostatnio uzyte i pozostale`() {
        val all = listOf(card(1, "A", used = 10), card(2, "B", used = 20), card(3, "C"), card(4, "D"))
        val opened = listOf(all[1])                          // B otwarte
        val recent = listOf(all[1], all[0])                  // B i A użyte
        val sec = DishLibrary.sections(opened, recent, all, filtering = false)
        assertEquals(listOf(2L), sec.opened.map { it.id })
        assertEquals(listOf(1L), sec.recent.map { it.id })   // B tylko raz (w otwieranych)
        assertEquals(listOf(3L, 4L), sec.rest.map { it.id }) // A i B nie wracają w pozostałych
        val ids = sec.opened.map { it.id } + sec.recent.map { it.id } + sec.rest.map { it.id }
        assertEquals(ids.size, ids.toSet().size); assertEquals(4, ids.size)
    }

    @Test fun `przy filtrowaniu sekcji nie ma i lista zostaje pelna`() {
        val all = listOf(card(1, "A", used = 10), card(2, "B"))
        val sec = DishLibrary.sections(listOf(all[0]), listOf(all[0]), all, filtering = true)
        assertTrue(sec.opened.isEmpty() && sec.recent.isEmpty()); assertEquals(2, sec.rest.size); assertFalse(sec.hasPreview)
    }

    // ---------- filtry i wyszukiwanie ----------

    @Test fun `wyszukiwanie po nazwie, tagach i skladnikach, odporne na ogonki i koncowki`() {
        val list = listOf(card(1, "Zupa pomidorowa", tags = listOf("obiad"), ingr = "pomidory 400 g, makaron 80 g"), card(2, "Owsianka", tags = listOf("sniadanie", "szybkie")), card(3, "Kurczak z ryżem", ingr = "pierś z kurczaka 200 g, ryż 100 g"))
        assertEquals(listOf(1L), DishLibrary.filter(list, DishFilter(query = "pomidorowa")).map { it.id })
        assertEquals(listOf(2L), DishLibrary.filter(list, DishFilter(query = "śniadanie")).map { it.id })      // ogonki: tag bez ogonków
        assertEquals(listOf(3L), DishLibrary.filter(list, DishFilter(query = "kurczaka ryz")).map { it.id })   // wszystkie słowa
        assertEquals(listOf(1L), DishLibrary.filter(list, DishFilter(query = "makaron")).map { it.id })         // po składnikach
        assertEquals(3, DishLibrary.filter(list, DishFilter(query = "  ")).size)
        assertTrue(DishLibrary.filter(list, DishFilter(query = "pizza")).isEmpty())
    }

    @Test fun `filtry - ulubione, czas przygotowania (brak czasu nie jest szybki), bialko na porcje, tylko przepisy`() {
        val list = listOf(
            card(1, "A", protein = 60, portions = 2, prep = 15, fav = true, steps = listOf("x")), card(2, "B", protein = 30, portions = 1, prep = 45),
            card(3, "C", protein = 90, portions = 3, prep = null), card(4, "D", protein = 20, portions = null, prep = 30, steps = listOf("y"))
        )
        assertEquals(listOf(1L), DishLibrary.filter(list, DishFilter(favoritesOnly = true)).map { it.id })
        assertEquals(listOf(1L, 4L), DishLibrary.filter(list, DishFilter(maxPrepMinutes = 30)).map { it.id })              // granica włącznie; C bez czasu odpada
        assertEquals(listOf(1L, 2L, 3L), DishLibrary.filter(list, DishFilter(minProteinPerPortionG = 30)).map { it.id })
        assertEquals(listOf(1L, 4L), DishLibrary.filter(list, DishFilter(recipesOnly = true)).map { it.id })
        assertEquals(listOf(1L), DishLibrary.filter(list, DishFilter(maxPrepMinutes = 30, minProteinPerPortionG = 30, recipesOnly = true)).map { it.id })
    }

    @Test fun `sortowanie i ostatnio uzyte`() {
        val list = listOf(card(1, "Banan", used = 100), card(2, "ananas", fav = true, used = 300), card(3, "Cebula", used = null), card(4, "Dynia", used = 200))
        assertEquals(listOf(2L, 4L, 1L, 3L), DishLibrary.sort(list, DishSort.RECENT).map { it.id })
        assertEquals(listOf(2L, 4L, 1L, 3L), DishLibrary.sort(list, DishSort.FAVORITES).map { it.id })     // ulubione, potem ostatnio użyte
        assertEquals(listOf(2L, 1L, 3L, 4L), DishLibrary.sort(list, DishSort.NAME).map { it.id })          // ananas, Banan, Cebula, Dynia
        assertEquals(listOf(2L, 4L, 1L), DishLibrary.recent(list, 3).map { it.id })                         // tylko faktycznie użyte
        assertEquals(DishLibrary.copyName("Zupa", listOf("Zupa")), "Zupa (kopia)")
        assertEquals("Zupa (kopia 2)", DishLibrary.copyName("Zupa (kopia)", listOf("Zupa", "Zupa (kopia)")))
        assertEquals(listOf("szybkie", "obiad"), RecipeMetaCodec.parseTags(" Szybkie, obiad ;SZYBKIE,, "))
    }

    // ---------- zapis przepisu, sumy z DishCalc ----------

    @Test fun `zapis przepisu - kroki, czas, tagi, zrodlo, a sumy z DishCalc takie same jak dla zwyklego dania`() = runBlocking {
        val e = env()
        val plain = (e.service.saveDish(DishSpec("Jajka z ryżem", eggRice, null, 2)) as SaveDishResult.Saved)
        val meta = RecipeMeta(listOf("Ugotuj ryż.", "Usmaż jajka."), 20, "Nie solić.", listOf("obiad", "szybkie"), DishOrigin.MANUAL)
        val recipe = (e.service.saveDish(DishSpec("Jajka z ryżem – przepis", eggRice, null, 2, meta)) as SaveDishResult.Saved)
        val a = e.store.rows[plain.id]!!; val b = e.store.rows[recipe.id]!!
        assertEquals(listOf(a.totalCalories, a.totalProteinG, a.totalFatG, a.totalCarbsG), listOf(b.totalCalories, b.totalProteinG, b.totalFatG, b.totalCarbsG))   // jedna logika sum
        assertEquals(500, b.totalCalories); assertEquals(19, b.totalProteinG)
        assertEquals("Ugotuj ryż.\nUsmaż jajka.", b.steps); assertEquals(20, b.prepMinutes); assertEquals("obiad,szybkie", b.tags); assertEquals("Nie solić.", b.notes)
        assertEquals(EstimateSource.DATABASE, b.estimateSource)
        val cards = e.library.cards().first()
        assertTrue(cards.first { it.id == recipe.id }.isRecipe); assertFalse(cards.first { it.id == plain.id }.isRecipe)       // przepis = danie z krokami
        assertEquals(9.5, cards.first { it.id == recipe.id }.proteinPerPortionG, 1e-9)
    }

    @Test fun `nieznany skladnik - nic nie jest zapisane, a edycja zachowuje ulubione i ostatnio uzyte`() = runBlocking {
        val e = env(now = { 5_000L })
        assertTrue(e.service.saveDish(DishSpec("Xyz", listOf(IngredientRef(99, "Nieznany", 100.0)), null, null)) is SaveDishResult.Unknown)
        assertTrue(e.store.rows.isEmpty())
        val id = (e.service.saveDish(DishSpec("Danie", eggRice)) as SaveDishResult.Saved).id
        e.library.toggleFavorite(id)
        e.service.logPortion(id, PortionSpec.Grams(100.0), MealType.LUNCH)
        assertEquals(5_000L, e.store.rows[id]!!.lastUsedAtMs)                                       // ostatnio użyte po dodaniu porcji
        e.service.saveDish(DishSpec("Danie 2", eggRice, null, 4, RecipeMeta(listOf("krok"), 10)), existingId = id)
        val row = e.store.rows[id]!!
        assertEquals("Danie 2", row.dishName); assertTrue(row.favorite); assertEquals(5_000L, row.lastUsedAtMs); assertEquals("krok", row.steps)
        assertEquals(1, e.store.logs.size)                                                          // dziennik: ta sama tabela co reszta aplikacji
    }

    @Test fun `akcje - ulubione, duplikuj z nowa nazwa, usun, opis starego dania bez skladnikow`() = runBlocking {
        val e = env()
        val id = (e.service.saveDish(DishSpec("Zupa", eggRice, null, 2, RecipeMeta(listOf("a"), 5, "", listOf("t")))) as SaveDishResult.Saved).id
        e.library.toggleFavorite(id)
        val copyId = (e.library.duplicate(id, e.store.rows.values.map { it.dishName }) as LibraryResult.Ok).id!!
        val copy = e.store.rows[copyId]!!
        assertEquals("Zupa (kopia)", copy.dishName); assertFalse(copy.favorite); assertNull(copy.lastUsedAtMs)
        assertEquals(e.store.rows[id]!!.totalCalories, copy.totalCalories); assertEquals("a", copy.steps)
        assertTrue(e.library.delete(copyId) is LibraryResult.Ok); assertNull(e.store.rows[copyId])
        assertTrue(e.library.delete(copyId) is LibraryResult.Rejected)
        e.store.rows[77] = SavedDishEntity(77, "Stare AI", "x", 400, 800, 70, 20, 60)
        assertTrue(e.library.updateDescription(77, "Stare AI 2", 2, RecipeMeta(listOf("k1"), 15, "n", listOf("a"))) is LibraryResult.Ok)
        assertEquals(800, e.store.rows[77]!!.totalCalories)                                         // sumy nietknięte
        assertTrue(e.library.updateDescription(77, "x", null, RecipeMeta()) is LibraryResult.Rejected)
    }

    // ---------- wklejony tekst z atrapą modelu ----------

    private val json = "{\"nazwa\":\"Jajka z ryżem\",\"porcje\":2,\"czas_min\":20,\"skladniki\":[{\"nazwa\":\"ryż\",\"gramy\":100,\"sztuki\":null},{\"nazwa\":\"jajko\",\"gramy\":null,\"sztuki\":2}," +
        "{\"nazwa\":\"sól\",\"gramy\":null,\"sztuki\":null}],\"kroki\":[\"Ugotuj ryż.\",\"Usmaż jajka.\"],\"tagi\":[\"Obiad\"]}"

    @Test fun `parser wklejonego przepisu - struktura, sztuki, brak ilosci to null, wartosci poza zakresem odrzucone`() {
        val r = (RecipeParser.parse(json) as RecipeParse.Ok).recipe
        assertEquals("Jajka z ryżem", r.name); assertEquals(2, r.portions); assertEquals(20, r.prepMinutes); assertEquals(listOf("obiad"), r.tags)
        assertEquals(listOf(ParsedIngredient("ryż", 100.0, null), ParsedIngredient("jajko", null, 2.0), ParsedIngredient("sól", null, null)), r.ingredients)
        assertEquals(2, r.steps.size)
        val bad = "{\"nazwa\":\"X Y\",\"porcje\":99,\"czas_min\":0,\"skladniki\":[{\"nazwa\":\"a\",\"gramy\":-5},{\"nazwa\":\"b\",\"gramy\":99999}],\"kroki\":[]}"
        val b = (RecipeParser.parse(bad) as RecipeParse.Ok).recipe
        assertNull(b.portions); assertNull(b.prepMinutes); assertTrue(b.ingredients.all { it.grams == null })
        assertTrue(RecipeParser.parse("nie json") is RecipeParse.Bad); assertTrue(RecipeParser.parse("{\"nazwa\":\"A\"}") is RecipeParse.Bad)
        assertTrue(RecipeParser.parse("{\"nazwa\":\"Zupa\",\"skladniki\":[]}") is RecipeParse.Bad)
    }

    private fun matcherOver(env: () -> Kit.Env) = ExecutorIngredientMatcher({ val e = env(); e.executor to e.drafts }, { Kit.catalogProducts() })

    @Test fun `import tekstu - model porzadkuje, kod dopasowuje do bazy, nic nie jest zapisane do potwierdzenia`() = runBlocking {
        var calls = 0
        val llm = KitchenLlm { _, p -> calls++; assertTrue(p.contains("Tekst przepisu")); Result.success(json) }
        val svc = RecipeImportService(llm, matcherOver { Kit.Env() })
        val res = svc.structure("Jajka z ryżem: 100 g ryżu, 2 jajka, sól. Ugotuj ryż. Usmaż jajka.") as RecipeImportResult.Draft
        val lines = res.draft.lines
        assertEquals(3, lines.size); assertEquals(1, calls)
        assertEquals(LineStatus.MATCHED, lines[0].status); assertEquals(100.0, lines[0].grams!!, 0.0); assertNotNull(lines[0].product)
        assertFalse(lines[2].ready)                                                              // „sól” bez ilości: brak gramatury, nie zgadujemy
        assertTrue(res.draft.problems.isNotEmpty())
        // spec do zapisu zawiera tylko gotowe składniki i oznacza pochodzenie PASTE
        val spec = RecipeImportService.specOf("Jajka z ryżem", 2, RecipeMeta(res.draft.recipe.steps, 20, "", res.draft.recipe.tags), lines)
        assertTrue(spec.ingredients.size < 3); assertEquals(DishOrigin.PASTE, spec.meta.origin)
    }

    @Test fun `import tekstu - zly JSON raz ponowiony, potem komunikat, a brak AI i blad sieci to jasny komunikat`() = runBlocking {
        val answers = ArrayDeque(listOf("bla bla", json))
        val ok = RecipeImportService(KitchenLlm { _, _ -> Result.success(answers.removeFirst()) }, matcherOver { Kit.Env() })
        assertTrue(ok.structure("Przepis na jajka z ryżem: składniki i kroki w tekście.") is RecipeImportResult.Draft)
        val bad = RecipeImportService(KitchenLlm { _, _ -> Result.success("śmieci") }, matcherOver { Kit.Env() }).structure("Przepis na jajka z ryżem: składniki i kroki w tekście.")
        assertTrue(bad is RecipeImportResult.Failed)
        assertTrue((RecipeImportService(null, matcherOver { Kit.Env() }).structure("Przepis na jajka z ryżem: składniki i kroki w tekście.") as RecipeImportResult.Failed).message.contains("Ustawieniach"))
        assertTrue((RecipeImportService(KitchenLlm { _, _ -> Result.failure(RuntimeException("timeout")) }, matcherOver { Kit.Env() }).structure("Przepis na jajka z ryżem: składniki i kroki w tekście.") as RecipeImportResult.Failed).message.contains("timeout"))
        assertTrue((ok.structure("za krótko") as RecipeImportResult.Failed).message.isNotBlank())
    }

    @Test fun `dopasowanie skladnikow ta sama drabina co czat - nieznany, sztuki bez wagi, brak ilosci, wykluczenie`() = runBlocking {
        val m = matcherOver { Kit.Env() }
        assertEquals(LineStatus.UNKNOWN, m.match(ParsedIngredient("zupełnienieznany", 50.0, null)).status)
        assertEquals(LineStatus.NO_AMOUNT, m.match(ParsedIngredient("ryż", null, null)).status)                // produkt znaleziony, ilość do uzupełnienia
        assertNotNull(m.match(ParsedIngredient("ryż", null, null)).product)
        val pieces = m.match(ParsedIngredient("jajka", null, 2.0))
        assertTrue(pieces.status == LineStatus.NO_AMOUNT && !pieces.ready)                                    // brak wagi sztuki: pytanie zamiast zgadywania
        val excluded = matcherOver { Kit.Env(exclusions = listOf(com.bioos.domain.kitchen.FoodExclusion("nie jem", "ryż"))) }.match(ParsedIngredient("ryż", 100.0, null))
        assertEquals(LineStatus.EXCLUDED, excluded.status); assertFalse(excluded.ready)
    }

    // ---------- eksport / import dań i przepisów ----------

    @Test fun `eksport i import w obie strony - dania i przepisy z krokami, tagami, ulubionymi, sumy przeliczone z DishCalc`() = runBlocking {
        val src = env()
        val id = (src.service.saveDish(DishSpec("Jajka z ryżem", eggRice, null, 2, RecipeMeta(listOf("a", "b"), 20, "nota", listOf("obiad"), DishOrigin.PASTE))) as SaveDishResult.Saved).id
        src.library.toggleFavorite(id)
        src.service.saveDish(DishSpec("Samo jajko", listOf(IngredientRef(1, "Jajko", 150.0))))
        src.store.rows[50] = SavedDishEntity(50, "Stare AI", "x", 400, 800, 70, 20, 60)                      // bez składników: nie ma w eksporcie
        val bytes = ProductsBackupService(src.products, 28, { 1L }, DishTransferService(src.store, src.service, src.products)).export()
        assertEquals(2, ProductsFile.SCHEMA_VERSION); assertTrue(String(bytes, Charsets.UTF_8).contains("\"dishes\""))

        val dst = env().also { it.store.rows.clear(); it.products.rows.clear() }
        val report = ProductsBackupService(dst.products, 28, { 1L }, DishTransferService(dst.store, dst.service, dst.products)).import(bytes) as ImportReport.Done
        assertEquals(2, report.dishesAdded); assertEquals(0, report.dishesSkipped)
        val recipe = dst.store.rows.values.first { it.dishName == "Jajka z ryżem" }
        assertEquals("a\nb", recipe.steps); assertEquals(20, recipe.prepMinutes); assertEquals("obiad", recipe.tags); assertEquals(DishOrigin.PASTE, recipe.origin); assertTrue(recipe.favorite)
        assertEquals(500, recipe.totalCalories); assertEquals(2, recipe.portions)
        // powtórny import niczego nie dubluje
        val again = ProductsBackupService(dst.products, 28, { 1L }, DishTransferService(dst.store, dst.service, dst.products)).import(bytes) as ImportReport.Done
        assertEquals(0, again.dishesAdded); assertEquals(2, again.dishesSkipped); assertEquals(2, dst.store.rows.size)
    }

    @Test fun `import dan - skladnik bez produktu w bazie pomija danie, stary plik schematu 1 nadal sie wczytuje`() = runBlocking {
        val src = env()
        src.service.saveDish(DishSpec("Jajka z ryżem", eggRice))
        val bytes = ProductsBackupService(src.products, 28, { 1L }, DishTransferService(src.store, src.service, src.products)).export()
        val dst = env().also { it.store.rows.clear(); it.products.rows.remove(2) }                          // docelowa baza nie ma ryżu... ale import produktów go doda
        val r = ProductsBackupService(dst.products, 28, { 1L }, DishTransferService(dst.store, dst.service, dst.products)).import(bytes) as ImportReport.Done
        assertEquals(1, r.dishesAdded)                                                                      // produkty z pliku dodane PRZED daniami
        val noProducts = ProductsFile.encode(emptyList(), 28, 1L, ProductsFile.decode(String(bytes, Charsets.UTF_8)).let { (it as ProductsFile.Decoded.Ok).dishes })
        val empty = env().also { it.store.rows.clear(); it.products.rows.clear() }
        val r2 = ProductsBackupService(empty.products, 28, { 1L }, DishTransferService(empty.store, empty.service, empty.products)).import(noProducts.toByteArray()) as ImportReport.Done
        assertEquals(0, r2.dishesAdded); assertEquals(1, r2.dishesSkipped)
        val v1 = "{\"format\":\"BioOS-products\",\"schemaVersion\":1,\"products\":[]}"
        assertTrue(ProductsFile.decode(v1) is ProductsFile.Decoded.Ok)
    }
}
