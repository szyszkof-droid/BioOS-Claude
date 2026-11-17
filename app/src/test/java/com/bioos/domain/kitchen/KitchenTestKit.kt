package com.bioos.domain.kitchen

import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.MealType
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource

/** Atrapy i dane testowe „Kuchni Live” (liczby umowne — nie są twierdzeniem o prawdziwych produktach). */
object Kit {
    fun product(id: Long, name: String, brand: String? = null, n: Nutrients100, piece: Double? = null, confirmed: Boolean = true, aliases: List<String> = emptyList()) =
        ProductData(id, name, brand, null, aliases, n, ProductSource.OWN, confirmed, piece)

    val egg = Nutrients100(140.0, 12.0, 10.0, 1.0, fiberG = 0.0, sodiumMg = 140.0, potassiumMg = 130.0, magnesiumMg = 10.0, zincMg = 1.3, seleniumMcg = 30.0, vitaminDIu = 80.0, omega3Mg = 100.0)
    val rice = Nutrients100(360.0, 7.0, 1.0, 80.0, fiberG = 1.0, sodiumMg = 5.0, potassiumMg = 100.0, magnesiumMg = 30.0, zincMg = 1.0, seleniumMcg = 10.0, vitaminDIu = 0.0, omega3Mg = 0.0)
    val mayo = Nutrients100(700.0, 1.0, 75.0, 2.0)
    val cottage = Nutrients100(98.0, 11.0, 4.0, 3.5)
    val butter = Nutrients100(740.0, 0.7, 82.0, 0.7)
    val cocoa = Nutrients100(230.0, 20.0, 11.0, 12.0)

    fun catalogProducts(): MutableList<ProductData> = mutableListOf(
        product(1, "Jajka", n = egg, aliases = listOf("jajko", "jajo")),
        product(2, "Ryż", n = rice),
        product(3, "Majonez", n = mayo),
        product(4, "Serek wiejski naturalny", "Piątnica", cottage),
        product(5, "Serek wiejski light", "Mlekovita", cottage),
        product(6, "Kakao ciemne", "Deco Moreno", cocoa),
        product(7, "Masło extra", "Łaciate", butter),
        product(8, "Mleko 2%", n = Nutrients100(50.0, 3.4, 2.0, 4.8)),
        product(9, "Mleko 3,2%", n = Nutrients100(60.0, 3.2, 3.2, 4.8)),
        product(10, "Orzechy włoskie", n = Nutrients100(650.0, 15.0, 65.0, 7.0)),
        product(11, "Masło orzechowe", n = Nutrients100(590.0, 25.0, 50.0, 15.0))
    )

    class FakeCatalog(val products: MutableList<ProductData> = catalogProducts()) : ProductCatalog {
        override suspend fun all() = products.toList()
        override suspend fun setPieceWeight(id: Long, grams: Double): Result<ProductData> {
            val i = products.indexOfFirst { it.id == id }
            if (i < 0) return Result.failure(IllegalStateException("brak"))
            products[i] = products[i].copy(pieceWeightG = grams)
            return Result.success(products[i])
        }

        // ---- internet (atrapa): wyniki zadane z góry, zapis „do potwierdzenia” jak w ProductRepository.adoptOnline ----
        var online: Boolean? = false
        val webResults = mutableMapOf<String, OnlineLookup>()
        val searched = mutableListOf<String>()
        override fun onlineEnabled() = online
        override fun setOnlineEnabled(value: Boolean) { online = value }
        override suspend fun searchOnline(query: String): OnlineLookup {
            if (online != true) return OnlineLookup.Off
            searched += query
            return webResults[query.lowercase()] ?: OnlineLookup.NoHits("Dane: Open Food Facts")
        }
        override suspend fun adopt(product: ProductData): ProductData? {
            products.firstOrNull { it.barcode != null && it.barcode == product.barcode }?.let { return it }
            val saved = product.copy(id = (products.maxOfOrNull { it.id } ?: 0) + 1, source = "OFF", confirmed = false)
            products += saved
            return saved
        }
        override suspend fun confirmProduct(id: Long): Boolean {
            val i = products.indexOfFirst { it.id == id }
            if (i < 0) return false
            products[i] = products[i].copy(confirmed = true); return true
        }
    }

    class FakeDrafts(var draft: KitchenDraft = KitchenDraft()) : DraftStore {
        override suspend fun load() = draft
        override suspend fun save(draft: KitchenDraft) { this.draft = draft }
    }

    data class MealWrite(val name: String, val ingredients: List<IngredientRef>, val cooked: Double?, val portions: Int?, val type: MealType, val eaten: Double?)

    class FakeWriter(var ok: Boolean = true) : DishWriter {
        val dishes = mutableListOf<String>()
        val meals = mutableListOf<MealWrite>()
        val undone = mutableListOf<Long>()
        override suspend fun undoMeal(logId: Long): WriteOutcome {
            if (ok) { undone += logId; meals.removeLastOrNull() }
            return WriteOutcome(ok, if (ok) "Cofnąłem zapis." else "Błąd cofania.", logId)
        }
        override suspend fun saveDish(name: String, ingredients: List<IngredientRef>, cookedWeightG: Double?, portions: Int?): WriteOutcome {
            if (ok) dishes += name
            return WriteOutcome(ok, if (ok) "Zapisano danie." else "Błąd zapisu.", if (ok) 1L else null)
        }
        override suspend fun logMeal(name: String, ingredients: List<IngredientRef>, cookedWeightG: Double?, portions: Int?, mealType: MealType, eatenGrams: Double?): WriteOutcome {
            if (ok) meals += MealWrite(name, ingredients, cookedWeightG, portions, mealType, eatenGrams)
            return WriteOutcome(ok, if (ok) "Zapisano posiłek." else "Błąd zapisu.", if (ok) 1L else null)
        }
    }

    class FakeDiary(var sums: DaySums = DaySums(0, 0, 0, 0, 0, 0, 0)) : DiaryReader {
        override suspend fun today() = sums
    }

    class Env(
        val catalog: FakeCatalog = FakeCatalog(),
        val drafts: FakeDrafts = FakeDrafts(),
        val writer: FakeWriter = FakeWriter(),
        val diary: FakeDiary = FakeDiary(),
        var exclusions: List<FoodExclusion> = emptyList()
    ) {
        val executor = DefaultKitchenToolExecutor(catalog, drafts, writer, diary) { exclusions }
    }
}
