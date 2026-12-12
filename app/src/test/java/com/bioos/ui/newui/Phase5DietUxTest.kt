package com.bioos.ui.newui

import com.bioos.domain.dishes.MealType
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase5DietUxTest {

    @After fun cleanup() {
        BatchLogDraftStore.clear()
    }

    private fun prod(id: Long, name: String, kcal: Double, source: String = ProductSource.OFF, brand: String? = null) =
        ProductData(id, name, brand, null, emptyList(), Nutrients100(kcal, 10.0, 5.0, 50.0), source, confirmed = true)

    @Test fun `BatchLogDraftStore przechowuje szkic wyboru miedzy przelaczeniami zakladek i czysci na zadanie`() {
        val p1 = prod(0L, "Pomidor, surowy", 18.0, ProductSource.USDA)
        val p2 = prod(0L, "Ogórek ze skórką, surowy", 15.0, ProductSource.USDA)

        BatchLogDraftStore.update {
            it.copy(
                meal = MealType.BREAKFAST,
                selected = listOf(p1, p2),
                amounts = mapOf(batchProductKey(p1) to "120 g", batchProductKey(p2) to "80 g"),
                inBatchMode = true,
                query = "pomidor, ogórek"
            )
        }
        assertTrue(BatchLogDraftStore.hasUnsavedItems())
        assertEquals(2, BatchLogDraftStore.state.value.selected.size)
        assertEquals("120 g", BatchLogDraftStore.state.value.amounts[batchProductKey(p1)])
        assertNotEquals(batchProductKey(p1), batchProductKey(p2))

        BatchLogDraftStore.clear()
        assertFalse(BatchLogDraftStore.hasUnsavedItems())
        assertTrue(BatchLogDraftStore.state.value.selected.isEmpty())
    }

    @Test fun `portionSanityWarning ostrzega o duzej porcji suchego ryzu i nie ostrzega dla malych lub ugotowanych porcji`() {
        val dryRice = prod(1L, "Ryż biały", 358.0)
        val cookedRice = prod(2L, "Ryż biały gotowany", 130.0)
        val butter = prod(3L, "Masło 82%", 740.0)

        val warnDry = portionSanityWarning(dryRice, 200.0)
        assertNotNull(warnDry)
        assertTrue(warnDry!!.contains("suchego produktu"))

        assertNull("standardowa porcja suchego ryżu 80 g bez ostrzeżenia", portionSanityWarning(dryRice, 80.0))
        assertNull("gotowany ryż 250 g bez ostrzeżenia", portionSanityWarning(cookedRice, 250.0))

        val warnButter = portionSanityWarning(butter, 120.0)
        assertNotNull(warnButter)
        assertTrue(warnButter!!.contains("kcal"))
    }
}
