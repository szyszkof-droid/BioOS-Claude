package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.data.products.ProductRepository
import com.bioos.data.products.ProductStore
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.KitchenDraft
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.products.CommunityProduct
import com.bioos.domain.products.CommunityStore
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.dishes.DishService
import com.bioos.data.dishes.DishStore
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.dishes.MealType
import kotlinx.coroutines.flow.MutableStateFlow

/** Dwie drogi wejścia do Kuchni. Dyktowanie zaczyna się od transkrypcji. Brak połączeń z usługami i mikrofonem. */
class EanEtap9Test {
    private class Logs : DishStore {
        val entries = mutableListOf<NutritionLogEntity>()
        override suspend fun getDish(id: Long): SavedDishEntity? = null
        override suspend fun insertDish(dish: SavedDishEntity): Long = error("Nieoczekiwany zapis dania")
        override suspend fun updateDish(dish: SavedDishEntity): Unit = error("Nieoczekiwana zmiana dania")
        override suspend fun insertLog(log: NutritionLogEntity): Long {
            val id = entries.size + 1L
            entries += log.copy(id = id)
            return id
        }
        override suspend fun getLog(id: Long) = entries.singleOrNull { it.id == id }
        override suspend fun deleteLog(id: Long): Unit = error("Nieoczekiwane usunięcie wpisu")
    }

    private class Local(row: ProductData) : ProductStore {
        val rows = MutableStateFlow(listOf(row))
        override fun observeAll() = rows
        override suspend fun byBarcode(code: String) = rows.value.singleOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows.value.singleOrNull { it.id == id }
        override suspend fun insert(product: ProductData, nowMs: Long): Long {
            val id = rows.value.size + 1L
            rows.value += product.copy(id = id)
            return id
        }
        override suspend fun update(product: ProductData, nowMs: Long): Unit = error("Nieoczekiwana zmiana produktu")
        override suspend fun delete(id: Long): Unit = error("Nieoczekiwane usunięcie produktu")
    }

    private class Community(private val row: CommunityProduct) : CommunityStore {
        override suspend fun count() = 1
        override suspend fun importedAtMs() = 1L
        override suspend fun candidates(queryTerms: List<String>, limit: Int) = listOf(row)
        override suspend fun byCode(code: String) = row.takeIf { it.code == code }
        override suspend fun replaceAll(products: Sequence<CommunityProduct>, nowMs: Long, onProgress: (Int) -> Unit): Unit =
            error("Import w podglądzie")
    }

    private fun exercise(portion: Boolean, same: Boolean, mic: Boolean) = runBlocking {
        val code = "5901234123457"
        val name = if (portion) "Baton kakaowy" else "Mleko bez laktozy"
        val off = if (portion) CommunityProduct(code, name, null, 400.0, 12.0, 16.0, 52.0, null, null, null, null)
            else CommunityProduct(code, name, null, 50.0, 3.0, 2.0, 5.0, null, null, null, null)
        val local = ProductData(id = 1L, name = if (portion) name else "Mleko z laktozą",
            barcode = if (same) code else "4006381333931",
            nutrients = if (portion) Nutrients100(120.0, 3.6, 4.8, 15.6) else Nutrients100(60.0, 3.5, 3.0, 4.9),
            source = ProductSource.OWN, portionBased = portion, portionLabel = if (portion) "1 batonik" else null)
        val store = Local(local)
        val catalog = RoomProductCatalog(store, ProductRepository(store, { error("Internet") }), community = Community(off))
        val text = if (portion) "30 g batonu kakaowego" else "200 ml mleka bez laktozy"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val llm = FakeLlm()
            val logs = Logs()
            val writer = ServiceDishWriter(DishService(logs, store))
            val repo = KitchenRepository(FakeKitchenStore())
            val id = repo.newConversation()
            repo.saveDraft(id, KitchenDraft(portions = 2))
            val brain = KitchenBrain(llm, repo, { n ->
                val drafts = RepoDraftStore(repo, n)
                val tools = DefaultKitchenToolExecutor(catalog, drafts, writer, Kit.FakeDiary()) { emptyList() }
                KitchenSession(n, tools, drafts, catalog)
            }, { emptyList() }, bgScope = scope)
            val ui = KitchenChatController(id, brain, repo, { emptyList() }, { LookupResult.Failed("test") }, scope)
            if (mic) ui.dictate(text) else ui.send(text, askAi = false)
            ui.join()
            val refs = repo.draft(id).ingredients
            assertTrue("Przed potwierdzeniem dziennik musi pozostać pusty", logs.entries.isEmpty())
            ui.setMealType(MealType.LUNCH)
            val saved = ui.saveMealOneTap()
            assertTrue("Dopasowanie miało być lokalne", llm.calls.isEmpty())
            assertEquals(local, store.get(local.id))
            if (same) {
                val detail = "Szkic $refs, wpisy w dzienniku ${logs.entries.map { it.calories }} kcal"
                assertTrue("Kolizja EAN nie może zmienić wariantu w dzienniku. $detail", logs.entries.isEmpty())
                assertFalse("Kolizja wymaga rozstrzygnięcia. $detail", saved)
                assertFalse("Obcy wariant lub karta porcjowa podpięta do gramów. $detail",
                    refs.any { it.productId == local.id && it.grams > 0.0 })
            } else {
                assertNull(ui.state.value.error)
                assertTrue("Różne kody EAN powinny pozwolić zapisać właściwy produkt. $refs", saved)
                val entry = logs.entries.single()
                val ref = checkNotNull(IngredientsJson.decode(entry.ingredientsJson)).single()
                val linked = checkNotNull(store.get(checkNotNull(ref.productId)))
                assertEquals(code, linked.barcode)
                assertEquals(name, linked.name)
                assertFalse(linked.portionBased)
                assertEquals(if (portion) 30.0 else 206.0, ref.grams, 0.001)
                assertEquals(if (portion) 120 else 103, entry.calories)
            }
        } finally {
            scope.cancel()
        }
    }

    @Test fun textRejectsMilkEanConflict() = exercise(portion = false, same = true, mic = false)
    @Test fun dictationRejectsMilkEanConflict() = exercise(portion = false, same = true, mic = true)
    @Test fun textRejectsPortionEanConflict() = exercise(portion = true, same = true, mic = false)
    @Test fun dictationRejectsPortionEanConflict() = exercise(portion = true, same = true, mic = true)
    @Test fun textMilkDifferentEan() = exercise(portion = false, same = false, mic = false)
    @Test fun dictationMilkDifferentEan() = exercise(portion = false, same = false, mic = true)
    @Test fun textBarDifferentEan() = exercise(portion = true, same = false, mic = false)
    @Test fun dictationBarDifferentEan() = exercise(portion = true, same = false, mic = true)
}
