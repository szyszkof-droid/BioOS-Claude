package com.bioos.domain.nutrition

import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.products.ProductPickerController
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class Phase6DietPolishTest {

    @Test
    fun `ExactMacroSums P3-6 sumuje niezaokraglone makro zanim zaokragli wynik koncowy`() {
        // Produkt: 8.86 g białka / 100 g → 5 wpisów po 100 g ma po zaokrągleniu 9 g każdy (suma naiwna 45 g),
        // podczas gdy dokładna suma to 5 * 8.86 = 44.3 g → po zaokrągleniu 44 g!
        val prod = ProductData(
            id = 10L,
            name = "Produkt testowy",
            brand = null,
            barcode = null,
            aliases = emptyList(),
            nutrients = Nutrients100(kcal = 100.4, proteinG = 8.86, fatG = 2.44, carbsG = 10.44),
            source = ProductSource.OWN,
            confirmed = true
        )
        val json = IngredientsJson.encode(listOf(IngredientRef(10L, "Produkt testowy", 100.0)))
        val logs = List(5) { idx ->
            NutritionLogEntity(
                id = idx + 1L,
                dayKey = "2026-12-12",
                timestampMs = 1_000L + idx,
                mealDescription = "Produkt testowy: 100 g",
                calories = 100,
                proteinG = 9,
                fatG = 2,
                carbsG = 10,
                estimateSource = EstimateSource.DATABASE,
                estimateConfirmed = true,
                ingredientsJson = json
            )
        }
        val exact = ExactMacroSums.sum(logs, mapOf(10L to prod))
        assertEquals("5 * 100.4 = 502 kcal", 502, exact.kcal)
        assertEquals("5 * 8.86 = 44.3 -> 44 g (nie 45 g)", 44, exact.proteinG)
        assertEquals("5 * 2.44 = 12.2 -> 12 g (nie 10 g)", 12, exact.fatG)
        assertEquals("5 * 10.44 = 52.2 -> 52 g (nie 50 g)", 52, exact.carbsG)

        // Bezpiecznik: gdy produkt w bazie został później mocno zmieniony, trzyma się snapshotu z wpisu
        val editedProd = prod.copy(nutrients = Nutrients100(kcal = 250.0, proteinG = 25.0, fatG = 10.0, carbsG = 15.0))
        val fallback = ExactMacroSums.sum(logs, mapOf(10L to editedProd))
        assertEquals(500, fallback.kcal)
        assertEquals(45, fallback.proteinG)
    }

    @Test
    fun `ProductPickerController P3-8 deduplikuje niemal identyczne wyniki zachowujac rozne marki i rozne kcal`() = runBlocking {
        val ownBanana = ProductData(
            id = 1L, name = "Banan", brand = null, barcode = null, aliases = emptyList(),
            nutrients = Nutrients100(89.0, 1.1, 0.3, 22.8), source = ProductSource.OWN, confirmed = true
        )
        val usdaBanana = ProductData(
            id = 0L, name = "Bananas, raw", brand = null, barcode = null, aliases = listOf("banan"),
            nutrients = Nutrients100(89.0, 1.1, 0.3, 22.8), source = ProductSource.USDA, confirmed = true,
            polishLabel = "Banan, surowy"
        )
        val driedBanana = ProductData(
            id = 0L, name = "Bananas, dehydrated", brand = null, barcode = null, aliases = listOf("banan"),
            nutrients = Nutrients100(346.0, 3.9, 1.8, 88.3), source = ProductSource.USDA, confirmed = true,
            polishLabel = "Banan suszony"
        )
        val zott1 = ProductData(
            id = 0L, name = "Jogurt naturalny", brand = "Zott", barcode = "590001", aliases = emptyList(),
            nutrients = Nutrients100(62.0, 4.3, 3.0, 4.5), source = ProductSource.OFF, confirmed = false
        )
        val zott2 = ProductData(
            id = 0L, name = "Jogurt naturalny", brand = "Zott", barcode = "590002", aliases = emptyList(),
            nutrients = Nutrients100(63.0, 4.3, 3.0, 4.6), source = ProductSource.OFF, confirmed = false
        )
        val piatnica = ProductData(
            id = 0L, name = "Jogurt naturalny", brand = "Piątnica", barcode = "590003", aliases = emptyList(),
            nutrients = Nutrients100(62.0, 4.5, 3.0, 4.3), source = ProductSource.OFF, confirmed = false
        )

        assertEquals(ProductPickerController.dedupSignature(ownBanana), ProductPickerController.dedupSignature(usdaBanana))
        assertNotEquals(ProductPickerController.dedupSignature(ownBanana), ProductPickerController.dedupSignature(driedBanana))
        assertEquals(ProductPickerController.dedupSignature(zott1), ProductPickerController.dedupSignature(zott2))
        assertNotEquals(ProductPickerController.dedupSignature(zott1), ProductPickerController.dedupSignature(piatnica))

        val cat = object : Kit.FakeCatalog(mutableListOf(ownBanana)) {
            override suspend fun searchReference(query: String, limit: Int): List<ProductData> =
                if (query.lowercase().contains("banan")) listOf(usdaBanana, driedBanana) else emptyList()
        }
        cat.online = false
        cat.communityCountValue = 1
        cat.communityFn = { q ->
            if (q.lowercase().contains("jogurt")) listOf(zott1, zott2, piatnica) else emptyList()
        }

        val controller = ProductPickerController(cat, CoroutineScope(Dispatchers.Unconfined))
        controller.open("Szukaj")
        controller.setQuery("banan")
        controller.runSearch("banan")
        assertEquals(listOf("Banan", "Banan suszony"), controller.state.value.hits.map { it.product.displayName })

        controller.setQuery("jogurt")
        controller.runSearch("jogurt")
        assertEquals(listOf("Zott", "Piątnica"), controller.state.value.hits.map { it.product.brand })
    }
}
