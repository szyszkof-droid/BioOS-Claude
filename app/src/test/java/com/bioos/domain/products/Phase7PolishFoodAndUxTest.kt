package com.bioos.domain.products

import com.bioos.data.products.ProductPickerController
import com.bioos.domain.kitchen.Kit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase7PolishFoodAndUxTest {

    @Test
    fun `N1 potwierdzony produkt referencyjny USDA wygrywa z niepotwierdzona kopia OFF a potwierdzony wlasny wygrywa z USDA`() = runBlocking {
        val unconfirmedOffBanana = ProductData(
            id = 5L,
            name = "Banan",
            brand = null,
            barcode = null,
            aliases = emptyList(),
            nutrients = Nutrients100(89.0, 1.1, 0.3, 22.8),
            source = ProductSource.OFF,
            confirmed = false
        )
        val confirmedUsdaBanana = ProductData(
            id = 0L,
            name = "Bananas, raw",
            brand = null,
            barcode = null,
            aliases = listOf("banan"),
            nutrients = Nutrients100(89.0, 1.1, 0.3, 22.8),
            source = ProductSource.USDA,
            confirmed = true,
            polishLabel = "Banan, surowy"
        )
        val catUnconfirmed = object : Kit.FakeCatalog(mutableListOf(unconfirmedOffBanana)) {
            override suspend fun searchReference(query: String, limit: Int): List<ProductData> =
                if (query.lowercase().contains("banan")) listOf(confirmedUsdaBanana) else emptyList()
        }
        catUnconfirmed.online = false

        val controller1 = ProductPickerController(catUnconfirmed, CoroutineScope(Dispatchers.Unconfined))
        controller1.open("Szukaj")
        controller1.setQuery("banan")
        controller1.runSearch("banan")

        assertEquals(1, controller1.state.value.hits.size)
        val winner1 = controller1.state.value.hits.first()
        assertEquals("Banan, surowy", winner1.product.displayName)
        assertEquals(ProductSource.USDA, winner1.product.source)
        assertTrue(winner1.product.confirmed)

        // Natomiast potwierdzony własny produkt użytkownika nadal ma pierwszeństwo przed USDA
        val confirmedOwnBanana = unconfirmedOffBanana.copy(id = 6L, source = ProductSource.OWN, confirmed = true)
        val catOwn = object : Kit.FakeCatalog(mutableListOf(confirmedOwnBanana)) {
            override suspend fun searchReference(query: String, limit: Int): List<ProductData> =
                if (query.lowercase().contains("banan")) listOf(confirmedUsdaBanana) else emptyList()
        }
        catOwn.online = false

        val controller2 = ProductPickerController(catOwn, CoroutineScope(Dispatchers.Unconfined))
        controller2.open("Szukaj")
        controller2.setQuery("banan")
        controller2.runSearch("banan")

        assertEquals(1, controller2.state.value.hits.size)
        assertEquals(ProductSource.OWN, controller2.state.value.hits.first().product.source)
        assertEquals("Banan", controller2.state.value.hits.first().product.displayName)
    }

    @Test
    fun `N2 angielskie pozycje z baz referencyjnych trafiaja za przelacznik gdy sa polskie wyniki a bez polskich wynikow sa promowane`() = runBlocking {
        val usdaBanana = ProductData(
            id = 0L,
            name = "Bananas, raw",
            brand = null,
            barcode = null,
            aliases = listOf("banan"),
            nutrients = Nutrients100(89.0, 1.1, 0.3, 22.8),
            source = ProductSource.USDA,
            confirmed = true,
            polishLabel = "Banan, surowy"
        )
        val englishMuffin = ProductData(
            id = 0L,
            name = "Muffin, banana, commercially prepared",
            brand = null,
            barcode = null,
            aliases = emptyList(),
            nutrients = Nutrients100(325.0, 4.5, 11.2, 52.0),
            source = ProductSource.USDA,
            confirmed = true,
            polishLabel = null
        )
        val englishPepper = ProductData(
            id = 0L,
            name = "Pepper, banana, raw",
            brand = null,
            barcode = null,
            aliases = emptyList(),
            nutrients = Nutrients100(27.0, 1.7, 0.5, 5.4),
            source = ProductSource.USDA,
            confirmed = true,
            polishLabel = null
        )
        val englishRambutan = ProductData(
            id = 0L,
            name = "Rambutan, canned, syrup pack",
            brand = null,
            barcode = null,
            aliases = emptyList(),
            nutrients = Nutrients100(82.0, 0.7, 0.2, 20.9),
            source = ProductSource.USDA,
            confirmed = true,
            polishLabel = null
        )

        val cat = object : Kit.FakeCatalog(mutableListOf()) {
            override suspend fun searchReference(query: String, limit: Int): List<ProductData> = when {
                query.lowercase().contains("banan") -> listOf(usdaBanana, englishMuffin, englishPepper)
                query.lowercase().contains("rambutan") -> listOf(englishRambutan)
                else -> emptyList()
            }
        }
        cat.online = false

        val controller = ProductPickerController(cat, CoroutineScope(Dispatchers.Unconfined))
        controller.open("Szukaj")
        controller.setQuery("banan")
        controller.runSearch("banan")

        // Główna lista ma tylko polską pozycję; 2 angielskie są ukryte w extraEnglishHits
        assertEquals(listOf("Banan, surowy"), controller.state.value.hits.map { it.product.displayName })
        assertEquals(2, controller.state.value.extraEnglishHits.size)
        assertFalse(controller.state.value.showExtraEnglish)

        controller.toggleExtraEnglish()
        assertTrue(controller.state.value.showExtraEnglish)
        controller.toggleExtraEnglish()
        assertFalse(controller.state.value.showExtraEnglish)

        // Dla czysto angielskiego zapytania bez polskich odpowiedników pozycje angielskie są promowane od razu
        controller.setQuery("rambutan")
        controller.runSearch("rambutan")
        assertEquals(listOf("Rambutan, canned, syrup pack"), controller.state.value.hits.map { it.product.displayName })
        assertTrue(controller.state.value.extraEnglishHits.isEmpty())
    }

    @Test
    fun `PolishProductDisplay hasPolishName i hitTrustRank klasyfikuja zrodla zgodnie z hierarchia zaufania`() {
        val usdaWithPl = ProductData(
            id = 0L, name = "Bananas, raw", brand = null, barcode = null, aliases = emptyList(),
            nutrients = Nutrients100(89.0, 1.1, 0.3, 22.8), source = ProductSource.USDA, confirmed = true, polishLabel = "Banan, surowy"
        )
        val usdaRawEn = ProductData(
            id = 0L, name = "Pepper, banana, raw", brand = null, barcode = null, aliases = emptyList(),
            nutrients = Nutrients100(27.0, 1.7, 0.5, 5.4), source = ProductSource.USDA, confirmed = true, polishLabel = null
        )
        val ownConfirmed = usdaWithPl.copy(id = 1L, name = "Banan", source = ProductSource.OWN, confirmed = true, polishLabel = null)
        val offConfirmed = usdaWithPl.copy(id = 2L, name = "Banan", source = ProductSource.OFF, confirmed = true, polishLabel = null)
        val offUnconfirmed = usdaWithPl.copy(id = 3L, name = "Banan", source = ProductSource.OFF, confirmed = false, polishLabel = null)
        val aiEstimate = usdaWithPl.copy(id = 4L, name = "Banan", source = ProductSource.AI_ESTIMATE, confirmed = false, polishLabel = null)

        assertTrue(PolishProductDisplay.hasPolishName(usdaWithPl))
        assertFalse(PolishProductDisplay.hasPolishName(usdaRawEn))
        assertFalse(PolishProductDisplay.hasPolishName(ownConfirmed))

        assertEquals(4, ProductPickerController.hitTrustRank(ownConfirmed))
        assertEquals(3, ProductPickerController.hitTrustRank(usdaWithPl))
        assertEquals(2, ProductPickerController.hitTrustRank(offConfirmed))
        assertEquals(1, ProductPickerController.hitTrustRank(offUnconfirmed))
        assertEquals(0, ProductPickerController.hitTrustRank(aiEstimate))
    }
}
