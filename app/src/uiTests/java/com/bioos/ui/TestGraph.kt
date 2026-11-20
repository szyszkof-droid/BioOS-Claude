package com.bioos.ui

import android.content.Context
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.dishes.DishLibraryService
import com.bioos.data.dishes.DishService
import com.bioos.data.dishes.RecipeImportService
import com.bioos.data.dishes.RecipeKitchenService
import com.bioos.data.dishes.RecipeLinkService
import com.bioos.data.dishes.RecipeService
import com.bioos.data.dishes.RoomDishLibraryStore
import com.bioos.data.dishes.RoomDishStore
import com.bioos.data.dishes.RoomRecipeStore
import com.bioos.data.kitchen.KitchenLlm
import com.bioos.data.kitchen.KitchenRepository
import com.bioos.data.kitchen.RecipeWiring
import com.bioos.data.kitchen.RoomKitchenStore
import com.bioos.data.kitchen.RoomProductCatalog
import com.bioos.data.products.OffSource
import com.bioos.data.products.ProductRepository
import com.bioos.data.products.RoomProductStore
import com.bioos.domain.dishes.FetchResult
import com.bioos.data.dishes.PageFetcher
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.ui.dishes.DishUiDeps
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking

/**
 * Graf usług do testów interfejsu: baza Room W PAMIĘCI (dane użytkownika na telefonie nie są ruszane), atrapa modelu AI i atrapa pobierania stron — bez sieci.
 * Zależności są te same co w aplikacji ([RecipeWiring], serwisy z `BioOsApp`), więc testy chodzą po prawdziwym kodzie ekranów.
 */
class TestGraph(context: Context, llm: KitchenLlm = KitchenLlm { _, _ -> Result.failure(IllegalStateException("atrapa modelu: brak odpowiedzi")) }, pages: Map<String, String> = emptyMap()) {
    val db: BioDatabase = Room.inMemoryDatabaseBuilder(context, BioDatabase::class.java).allowMainThreadQueries().build()
    private val dao = db.bioDao()
    val productStore = RoomProductStore(dao)
    val products = ProductRepository(productStore, OffSource { Result.failure(IllegalStateException("bez sieci")) })
    val dishService = DishService(RoomDishStore(dao), productStore)
    val library = DishLibraryService(RoomDishLibraryStore(dao))
    val recipes = RecipeService(RoomRecipeStore(dao), dishService)
    val kitchenRepo = KitchenRepository(RoomKitchenStore(dao))
    val recipeKitchen = RecipeKitchenService(kitchenRepo, recipes, dishService)
    val catalog = RoomProductCatalog(productStore, products)
    val importService = RecipeImportService(llm, RecipeWiring.matcher(llm, productStore, products, dishService, dao, { emptyList() }, null, null, null, null))
    val linkImport = RecipeLinkService(PageFetcher { url -> pages[url]?.let { FetchResult.Ok(it, url) } ?: FetchResult.Failed("brak strony w atrapie: $url") }, importService)
    val shared = MutableStateFlow<String?>(null)
    val openedKitchen = mutableListOf<Long>()

    val deps = DishUiDeps(library, dishService, products, importService, recipeKitchen, recipes, catalog, { error("ConfigRepository niedostępny w testach") }, linkImport, shared) { openedKitchen += it }

    /** Produkt do bazy testowej (kcal/białko/tłuszcz/węgle na 100 g). */
    fun product(name: String, kcal: Double, p: Double = 10.0, f: Double = 5.0, c: Double = 20.0, brand: String? = null): ProductData = runBlocking {
        val d = ProductData(0L, name, brand, null, emptyList(), Nutrients100(kcal, p, f, c), ProductSource.OWN, confirmed = true)
        d.copy(id = productStore.insert(d, System.currentTimeMillis()))
    }

    /** Zamknięcie bazy PO opróżnieniu kolejek Room (zapytania z efektów Compose potrafią jeszcze lecieć w tle: wyścig „connection pool has been closed”). */
    fun close() {
        repeat(3) {
            val q = java.util.concurrent.CountDownLatch(1); val t = java.util.concurrent.CountDownLatch(1)
            runCatching { db.queryExecutor.execute { q.countDown() }; db.transactionExecutor.execute { t.countDown() } }
            q.await(2, java.util.concurrent.TimeUnit.SECONDS); t.await(2, java.util.concurrent.TimeUnit.SECONDS)
            Thread.sleep(40)
        }
        db.close()
    }
}
