package com.bioos.domain.kitchen

import com.bioos.domain.dishes.IngredientRef
import kotlinx.coroutines.flow.MutableStateFlow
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

    open class FakeCatalog(val products: MutableList<ProductData> = catalogProducts()) : ProductCatalog {
        /** Atrapa rozstrzygacza (rozpoznawacza): baza startowa jest rozstrzygana WYŁĄCZNIE przez niego, nie po aliasach produktów — testy podają tu zachowanie rozpoznawacza dla swoich fraz. */
        var sharedFn: (suspend (String) -> com.bioos.domain.kitchen.SharedResolution)? = null
        override suspend fun resolveShared(phrase: String): com.bioos.domain.kitchen.SharedResolution = sharedFn?.invoke(phrase) ?: run {
            // domyślnie jak rozpoznawacz dla frazy równej nazwie/aliasowi produktu referencyjnego (USDA/Matvaretabellen/CIQUAL); reszta nieznana
            fun f(s: String) = com.bioos.domain.products.PolishText.fold(s)
            products.firstOrNull { com.bioos.domain.products.ProductSource.isReference(it.source) && (f(it.name) == f(phrase) || it.aliases.any { a -> f(a) == f(phrase) }) }?.let { com.bioos.domain.kitchen.SharedResolution.Sure(it) } ?: com.bioos.domain.kitchen.SharedResolution.Unknown
        }
        override suspend fun all() = products.toList()
        override suspend fun setPieceWeight(id: Long, grams: Double): Result<ProductData> {
            val i = products.indexOfFirst { it.id == id }
            if (i < 0) return Result.failure(IllegalStateException("brak"))
            products[i] = products[i].copy(pieceWeightG = grams, pieceWeightDefault = false, pieceWeightAi = false)
            return Result.success(products[i])
        }

        // ---- internet, baza społeczności PL i szacunek AI (atrapy): wyniki zadane z góry ----
        private val onlineFlow = MutableStateFlow<Boolean?>(false)
        var online: Boolean?
            get() = onlineFlow.value
            set(v) { onlineFlow.value = v }
        val webResults = mutableMapOf<String, OnlineLookup>()
        val searched = mutableListOf<String>()
        val communityResults = mutableMapOf<String, List<ProductData>>()
        val communitySearched = mutableListOf<String>()
        val aiResults = mutableMapOf<String, AiEstimateOutcome>()
        val aiAsked = mutableListOf<String>()
        /** Indeks marek (poza markami własnych produktów): „znana marka” = baza PL + własne. */
        val knownBrands = mutableSetOf<String>()
        var communityCountValue = 0
        private fun asBrand(b: String) = ProductData(0, "x", b, null, emptyList(), Nutrients100(1.0, 0.0, 0.0, 0.0), ProductSource.OFF, false)
        private fun allBrands() = knownBrands + products.mapNotNull { it.brand }
        override suspend fun isKnownBrand(text: String) = allBrands().any { com.bioos.domain.products.BrandMatch.isExactBrand(text, asBrand(it)) }
        override suspend fun mentionsKnownBrand(text: String) = allBrands().any { com.bioos.domain.products.BrandMatch.matches(text, asBrand(it)) }
        override suspend fun communityCount() = communityCountValue
        override fun onlineEnabled() = online
        override fun setOnlineEnabled(value: Boolean) { online = value }
        override fun onlineEnabledFlow(): kotlinx.coroutines.flow.Flow<Boolean?> = onlineFlow
        override suspend fun searchOnline(query: String): OnlineLookup {
            if (online != true) return OnlineLookup.Off
            searched += query
            return webResults[query.lowercase()] ?: OnlineLookup.NoHits("Dane: Open Food Facts")
        }
        /** Opcjonalnie: prawdziwe wyszukiwanie w próbce bazy PL (zamiast mapy z góry zadanych wyników). */
        var communityFn: (suspend (String) -> List<ProductData>)? = null
        /** Opcjonalnie: lista „wszystkich trafień” (do wyników wyszukiwania i list marki). */
        var communityAllFn: (suspend (String, Int) -> List<ProductData>)? = null
        override suspend fun searchCommunityAll(query: String, limit: Int): List<ProductData> = communityAllFn?.invoke(query, limit) ?: searchCommunity(query)

        // ---- szacunek AI wagi sztuki (atrapa): wynik zadany z góry; zapis przy produkcie ze znacznikiem AI ----
        val pieceResults = mutableMapOf<String, PieceWeightOutcome>()
        val pieceAsked = mutableListOf<String>()
        override suspend fun estimatePieceWeight(product: ProductData): PieceWeightOutcome {
            pieceAsked += product.name
            val r = pieceResults[product.name.lowercase()] ?: return PieceWeightOutcome.Off
            if (r is PieceWeightOutcome.Estimated) {
                val i = products.indexOfFirst { it.id == product.id }
                products[i] = products[i].copy(pieceWeightG = r.grams, pieceWeightDefault = false, pieceWeightAi = true)
                return PieceWeightOutcome.Estimated(r.grams, products[i])
            }
            return r
        }

        override suspend fun searchCommunity(query: String): List<ProductData> { communitySearched += query; return communityFn?.invoke(query) ?: communityResults[query.lowercase()].orEmpty() }
        override suspend fun estimateAi(name: String): AiEstimateOutcome {
            aiAsked += name
            return aiResults[name.lowercase()]?.let { r ->
                if (r is AiEstimateOutcome.Estimated) AiEstimateOutcome.Estimated(adopt(r.product.copy(source = "AI_ESTIMATE", confirmed = false))!!) else r
            } ?: AiEstimateOutcome.Off
        }
        override suspend fun adopt(product: ProductData): ProductData? {
            products.firstOrNull { it.barcode != null && it.barcode == product.barcode }?.let { return it }
            products.firstOrNull { it.id != 0L && it.id == product.id }?.let { return it }
            val saved = product.copy(id = (products.maxOfOrNull { it.id } ?: 0) + 1, source = if (product.source == "AI_ESTIMATE") "AI_ESTIMATE" else "OFF", confirmed = false)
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
        val savedSteps = mutableListOf<List<String>>()
        val meals = mutableListOf<MealWrite>()
        val undone = mutableListOf<Long>()
        override suspend fun undoMeal(logId: Long): WriteOutcome {
            if (ok) { undone += logId; meals.removeLastOrNull() }
            return WriteOutcome(ok, if (ok) "Cofnąłem zapis." else "Błąd cofania.", logId)
        }
        override suspend fun saveDish(name: String, ingredients: List<IngredientRef>, cookedWeightG: Double?, portions: Int?, steps: List<String>): WriteOutcome {
            savedSteps += listOf(steps)
            if (ok) dishes += name
            return WriteOutcome(ok, if (ok) "Zapisano danie." else "Błąd zapisu.", if (ok) 1L else null)
        }
        override suspend fun logMeal(name: String, ingredients: List<IngredientRef>, cookedWeightG: Double?, portions: Int?, mealType: MealType, eatenGrams: Double?, expectedProducts: Map<Long, ProductData>): WriteOutcome {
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
