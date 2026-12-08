package com.bioos.domain.kitchen

import com.bioos.domain.products.UsageStat
import org.junit.Assert.*
import org.junit.Test

class IngredientDictationTest {
    @Test fun fullShoppingListWithCorrection() {
        val result = IngredientDictation.parse("200 gram serka wiejskiego protein plus łaciate, 2 banany, 100 gramow kako dekomoreno, 200 mililitrow mleka. lyzeczka majonezu. sol pieprz, lyzka cukru, a nie jednak 100 gram, keczup 3 lyzeczki.")
        assertTrue(result.unrecognized.toString(), result.unrecognized.isEmpty())
        assertNull(result.previousCorrection)
        val items = result.ingredients
        assertEquals(listOf("serka wiejskiego protein plus łaciate", "banany", "kako dekomoreno", "mleka", "majonezu", "sól", "pieprz", "cukru", "keczup"), items.map { it.product })
        assertEquals(listOf(200.0, null, 100.0, null, null, null, null, 100.0, null), items.map { it.quantity.grams })
        assertEquals(2.0, items[1].quantity.pieces)
        assertEquals("200 ml", items[3].quantity.measure)
        assertEquals("1 lyzeczka", items[4].quantity.measure)
        assertEquals("3 lyzeczki", items[8].quantity.measure)
    }

    @Test fun decimalsAndCorrectionsInNextUtterance() {
        val list = IngredientDictation.parse("a nie, jednak 100 gram, 0,2 litra mleka 3,2%")
        assertEquals(Quantity(grams = 100.0), list.previousCorrection)
        assertEquals(ToolCall.AddIngredient("mleka 3,2%", Quantity(measure = "200 ml")), list.ingredients.single())
        assertTrue(list.unrecognized.isEmpty())
    }

    @Test fun speechWithoutPunctuationKeepsPercentWithMilk() {
        val list = IngredientDictation.parse("200 ml mleka 3,2% 2 banany 100 g cukru")
        assertEquals(listOf("mleka 3,2%", "banany", "cukru"), list.ingredients.map { it.product })
        assertTrue(list.unrecognized.isEmpty())
    }

    @Test fun freshMilkWinsWithinMatchingVariantsOnly() {
        val base = Kit.catalogProducts().first()
        fun milk(id: Long, name: String, brand: String) = base.copy(id = id, name = name, brand = brand, barcode = null)
        val milks = listOf(milk(1, "Mleko UHT 3,2%", "Mleczna Dolina"), milk(2, "Mleko 2%", "Łaciate"),
            milk(3, "Mleko kokosowe", "X"), milk(4, "Mleko czekoladowe", "Y"))
        val usage = mapOf(1L to UsageStat(1, 30), 2L to UsageStat(20, 10), 3L to UsageStat(2, 80), 4L to UsageStat(3, 90))
        fun choose(name: String) = DictationProductChoice.choose(name, milks, usage, emptyList())?.product?.id
        assertEquals(1L, choose("mleka"))
        assertEquals(2L, choose("mleko 2%"))
        assertNull(choose("mleko Piątnica"))
    }
}
