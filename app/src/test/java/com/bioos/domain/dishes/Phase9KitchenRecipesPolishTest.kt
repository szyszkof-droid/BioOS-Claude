package com.bioos.domain.dishes

import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.dishes.RecipeLinkService
import com.bioos.data.products.AdoptResult
import com.bioos.data.products.OffSource
import com.bioos.data.products.ProductPickerController
import com.bioos.data.products.ProductRepository
import com.bioos.data.products.ProductStore
import com.bioos.domain.format.PolishNumbers
import com.bioos.domain.ingredients.UsdaProductBuilder
import com.bioos.domain.kitchen.AssumedCulinaryMeasures
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.OnlineLookup
import com.bioos.domain.kitchen.ProposalIngredient
import com.bioos.domain.nutrition.EstimateSource
import com.bioos.domain.nutrition.ProductLogTitle
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.UsdaFood
import com.bioos.ui.dishes.FormLine
import com.bioos.ui.dishes.FormLines
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase9KitchenRecipesPolishTest {
    private fun usdaFood(fdcId: Long, desc: String, portions: List<Pair<String, Double>> = emptyList()) = UsdaFood(
        fdcId = fdcId, categoryId = 11, category = "Vegetables and Vegetable Products", description = desc,
        commonNames = emptyList(), kcal = 50.0, proteinG = 1.0, fatG = 0.2, carbsG = 10.0,
        fiberG = null, sodiumMg = null, potassiumMg = null, magnesiumMg = null, zincMg = null,
        seleniumMcg = null, vitaminDIu = null, calciumMg = null, ironMg = null, phosphorusMg = null,
        vitaminCMg = null, vitaminEMg = null, folateDfeMcg = null, b12Mcg = null,
        cupG = null, tbspG = null, tspG = null, portions = portions
    )

    private fun prod(name: String, brand: String? = null, source: String = ProductSource.OFF) =
        ProductData(10L, name, brand, null, emptyList(), Nutrients100(50.0, 2.0, 1.0, 8.0), source, true)

    @Test fun `usda piece weight supports medium fallbacks and extra portion patterns`() {
        assertEquals(118.0, UsdaProductBuilder.pieceWeight(usdaFood(173944L, "Bananas, raw", listOf("cup, mashed" to 225.0)))!!, 0.0)
        assertEquals(110.0, UsdaProductBuilder.pieceWeight(usdaFood(170000L, "Onions, raw", listOf("cup, chopped" to 160.0)))!!, 0.0)
        assertEquals(119.0, UsdaProductBuilder.pieceWeight(usdaFood(170108L, "Peppers, sweet, red, raw"))!!, 0.0)
        assertEquals(61.0, UsdaProductBuilder.pieceWeight(usdaFood(170393L, "Carrots, raw"))!!, 0.0)
        assertEquals(150.0, UsdaProductBuilder.pieceWeight(usdaFood(171705L, "Avocados, raw"))!!, 0.0)
        assertEquals(213.0, UsdaProductBuilder.pieceWeight(usdaFood(170026L, "Potatoes, flesh and skin, raw", listOf("potato medium (2-1/4\" to 3-1/4\" dia)" to 213.0)))!!, 0.0)
        assertEquals(301.0, UsdaProductBuilder.pieceWeight(usdaFood(168409L, "Cucumber, with peel, raw", listOf("cucumber (8-1/4\")" to 301.0)))!!, 0.0)
        assertEquals(84.0, UsdaProductBuilder.pieceWeight(usdaFood(167746L, "Lemons, raw, without peel", listOf("fruit (2-1/8\" dia)" to 58.0, "fruit (2-3/8\" dia)" to 84.0)))!!, 0.0)
    }

    @Test fun `assumed culinary measures covers common vegetables and fruits`() {
        assertEquals(110.0, AssumedCulinaryMeasures.pieceWeight(prod("Cebula"))!!.grams, 0.0)
        assertEquals(61.0, AssumedCulinaryMeasures.pieceWeight(prod("Marchew"))!!.grams, 0.0)
        assertEquals(119.0, AssumedCulinaryMeasures.pieceWeight(prod("Papryka czerwona"))!!.grams, 0.0)
        assertNull(AssumedCulinaryMeasures.pieceWeight(prod("Papryka słodka mielona")))
        assertEquals(170.0, AssumedCulinaryMeasures.pieceWeight(prod("Ziemniak"))!!.grams, 0.0)
        assertEquals(150.0, AssumedCulinaryMeasures.pieceWeight(prod("Awokado"))!!.grams, 0.0)
    }

    @Test fun `two pinches scale pinch weight and jsonld strips wordpress of and szczypty`() {
        val q2 = QuantityParser.parse("2 szczypty sól")
        assertEquals(2.0, q2.smallCount!!, 0.0)
        val salt = prod("Sól")
        val res = QuantityResolver.grams(q2, salt)!!
        assertEquals(RecipeQtyParams.PINCH_G * 2.0, res.grams, 1e-9)
        assertTrue(res.warn)

        assertEquals("200 g ryż", JsonLdRecipe.cleanWpOf("200 g of ryż"))
        assertEquals("2 szczypty sól", JsonLdRecipe.cleanWpOf("2 szczypty of sól"))
        assertEquals("350 ml woda", JsonLdRecipe.cleanWpOf("350 ml of woda"))
        assertEquals("1 szt. cebula", JsonLdRecipe.cleanWpOf("1 szt. of cebula"))
        assertEquals("sól", IngredientLine.nameOf("2 szczypty sól"))
        assertEquals("Dane ze znaczników przepisu na stronie (bez AI).", RecipeLinkService.VIA_JSONLD)
    }

    @Test fun `gramsWithAssumed converts liquids without product density but never dry flour`() {
        val milk = prod("Mleko 2%", "Łaciate")
        val water = prod("Woda")
        val flour = prod("Mąka pszenna")

        val milkRes = QuantityResolver.gramsWithAssumed(QuantityParser.parse("2 łyżki mleka"), milk, "2 łyżki mleka")!!
        assertEquals(30.0 * 1.03, milkRes.grams, 1e-6)
        assertTrue(milkRes.warn)
        assertTrue(milkRes.note, milkRes.note.contains("1,03 g/ml"))

        val waterRes = QuantityResolver.gramsWithAssumed(QuantityParser.parse("350 ml woda"), water, "350 ml woda")!!
        assertEquals(350.0, waterRes.grams, 1e-6)
        assertTrue(waterRes.warn)

        assertNull(QuantityResolver.gramsWithAssumed(QuantityParser.parse("szklanka mąki"), flour, "szklanka mąki"))
    }

    @Test fun `form lines regram uses assumed piece weight and liquid density or sets reason note`() {
        val onion = prod("Cebula")
        val onionLine = FormLine(onion.id, onion.displayName, "", qty = QuantityParser.parse("1 cebula"), source = "1 cebula")
        val regrammedOnion = FormLines.regram(onionLine, onion)
        assertEquals("110", regrammedOnion.grams)
        assertTrue(regrammedOnion.estimated)

        val flour = prod("Mąka pszenna")
        val flourLine = FormLine(flour.id, flour.displayName, "", qty = QuantityParser.parse("1 szklanka mąki"), source = "1 szklanka mąki")
        val regrammedFlour = FormLines.regram(flourLine, flour)
        assertEquals("", regrammedFlour.grams)
        assertNotNull(regrammedFlour.note)
        assertTrue(regrammedFlour.note!!.contains("gęstości"))
    }

    @Test fun `product picker searchOnline appends deduped online hits below local hits`() = runBlocking {
        val local = Kit.product(1, "Ryż biały", "Sonko", Kit.rice)
        val cat = Kit.FakeCatalog(mutableListOf(local))
        cat.online = true
        val onlineExtra = ProductData(0, "Ryż basmati", "Halina", "590111", emptyList(), Kit.rice, ProductSource.OFF, false)
        cat.webResults["ryż"] = OnlineLookup.Hits(listOf(local.copy(id = 0), onlineExtra), "OFF")
        val ctrl = ProductPickerController(cat, CoroutineScope(Dispatchers.Unconfined))
        ctrl.open("ryż")
        ctrl.setQuery("ryż")
        ctrl.runSearch("ryż")
        assertEquals(listOf("Ryż biały"), ctrl.state.value.hits.map { it.product.name })

        ctrl.searchOnline()
        val names = ctrl.state.value.hits.map { it.product.name }
        assertEquals(listOf("Ryż biały", "Ryż basmati"), names)
    }

    @Test fun `adoptCatalog renames legacy english usda row to polish name`() = runBlocking {
        val rows = mutableListOf(
            ProductData(5L, "Bananas, raw", null, null, emptyList(), Nutrients100(89.0, 1.1, 0.3, 22.8), ProductSource.USDA, true)
        )
        val flow = MutableStateFlow(rows.toList())
        val store = object : ProductStore {
            override fun observeAll(): Flow<List<ProductData>> = flow
            override suspend fun byBarcode(code: String) = rows.firstOrNull { it.barcode == code }
            override suspend fun get(id: Long) = rows.firstOrNull { it.id == id }
            override suspend fun insert(product: ProductData, nowMs: Long): Long {
                val id = (rows.maxOfOrNull { it.id } ?: 0L) + 1L
                rows += product.copy(id = id); flow.value = rows.toList(); return id
            }
            override suspend fun update(product: ProductData, nowMs: Long) {
                val idx = rows.indexOfFirst { it.id == product.id }
                if (idx >= 0) { rows[idx] = product; flow.value = rows.toList() }
            }
            override suspend fun delete(id: Long) { rows.removeAll { it.id == id }; flow.value = rows.toList() }
        }
        val repo = ProductRepository(store, OffSource { Result.failure(Exception("offline")) })
        val incoming = ProductData(0L, "Bananas, raw", null, null, emptyList(), Nutrients100(89.0, 1.1, 0.3, 22.8), ProductSource.USDA, true, polishLabel = "Banan, surowy")
        val adopted = repo.adoptCatalog(incoming) as AdoptResult.Existing
        assertEquals("Banan, surowy", adopted.product.name)
        assertEquals("Banan, surowy", store.get(5L)!!.name)
    }

    @Test fun `polish plurals and unit inflection format naturally`() {
        assertEquals("1 porcja", PolishNumbers.portions(1))
        assertEquals("2 porcje", PolishNumbers.portions(2))
        assertEquals("5 porcji", PolishNumbers.portions(5))
        assertEquals("12 porcji", PolishNumbers.portions(12))
        assertEquals("22 porcje", PolishNumbers.portions(22))
        assertEquals("1 krok", PolishNumbers.steps(1))
        assertEquals("3 kroki", PolishNumbers.steps(3))
        assertEquals("5 kroków", PolishNumbers.steps(5))
        assertEquals("2 łyżki mleka", ProposalIngredient("mleka", 2.0, "łyżka").display())
        assertEquals("1 łyżeczka soli", ProposalIngredient("soli", 1.0, "łyżeczka").display())
        assertEquals("2 szczypty soli", ProposalIngredient("soli", 2.0, "szczypta").display())
    }

    @Test fun `meal type default picks from recipe tags first then time of day`() {
        assertEquals(MealType.BREAKFAST, MealType.defaultFor(hour = 19, tags = listOf("śniadanie")))
        assertEquals(MealType.DINNER, MealType.defaultFor(hour = 9, tags = listOf("kolacja")))
        assertEquals(MealType.SNACK, MealType.defaultFor(hour = 13, tags = listOf("przekąska")))
        assertEquals(MealType.BREAKFAST, MealType.defaultFor(hour = 8))
        assertEquals(MealType.LUNCH, MealType.defaultFor(hour = 13))
        assertEquals(MealType.DINNER, MealType.defaultFor(hour = 20))
    }

    @Test fun `product log title updates stale partial dish weight after editing ingredients`() {
        val orig = listOf(IngredientRef(1L, "Kurczak", 100.0), IngredientRef(2L, "Ryż", 65.0))
        val log = NutritionLogEntity(
            id = 1L, dayKey = "2026-12-13", timestampMs = 1L,
            mealDescription = "Zupa z przepisu (165 g z 330 g)",
            calories = 300, proteinG = 25, fatG = 5, carbsG = 35,
            estimateSource = EstimateSource.DATABASE,
            ingredientsJson = IngredientsJson.encode(orig)
        )
        val edited = listOf(IngredientRef(1L, "Kurczak", 200.0), IngredientRef(2L, "Ryż", 65.0))
        assertEquals("Zupa z przepisu (265 g)", ProductLogTitle.current(log, edited))

        val fullLog = log.copy(mealDescription = "Ryż z olejem (165 g z 165 g)")
        assertEquals("Ryż z olejem (165 g z 165 g)", ProductLogTitle.current(fullLog, edited))
    }
}
