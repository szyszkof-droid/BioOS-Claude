package com.bioos.domain.products

import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pełny zestaw polskich liter (ą ć ę ł ń ó ś ź ż i wielkie) w tekstach wpisanych przez użytkownika, nazwach produktów i stanach — na telefonie wpisanie Unicode przez adb nie jest możliwe, więc pilnuje tego test JVM. */
class PolishCharsTest {
    private val letters = "ąćęłńóśźż ĄĆĘŁŃÓŚŹŻ"

    @Test fun `fold sprowadza wszystkie polskie litery do podstaw`() {
        assertEquals("acelnoszz acelnoszz", PolishText.fold(letters))
        assertEquals("zazolc gesla jazn", PolishText.fold("Zażółć gęślą jaźń"))
    }

    @Test fun `stany z polskimi znakami - na twardo, usmazone, gotowane, pieczone, surowe, zawiera tez wielkie litery`() {
        assertEquals(CookState.HARD_BOILED, Qualifiers.stateIn("Jajka NA TWARDO"))
        assertEquals(CookState.FRIED, Qualifiers.stateIn("UŚMAŻONE")); assertEquals(CookState.FRIED, Qualifiers.stateIn("smażone"))
        assertEquals(CookState.COOKED, Qualifiers.stateIn("Ugotowane")); assertEquals(CookState.BAKED, Qualifiers.stateIn("Pieczone")); assertEquals(CookState.RAW, Qualifiers.stateIn("Surowe"))
    }

    @Test fun `czat dodaje produkty z polskimi znakami w nazwie i w tekscie uzytkownika`() = runBlocking {
        val products = mutableListOf(
            ProductData(1, "Płatki owsiane", null, null, listOf("platki owsiane"), Nutrients100(372.0, 13.0, 7.0, 60.0), ProductSource.OWN, true),
            ProductData(2, "Twaróg półtłusty", "Piątnica", null, emptyList(), Nutrients100(133.0, 18.0, 4.0, 3.5), ProductSource.OWN, true),
            ProductData(3, "Żółtko jaja", null, null, listOf("zoltko"), Nutrients100(322.0, 16.0, 27.0, 3.6), ProductSource.OWN, true),
            ProductData(4, "Śledź w oleju", null, null, emptyList(), Nutrients100(300.0, 15.0, 26.0, 0.0), ProductSource.OWN, true)
        )
        val e = Kit.Env(catalog = Kit.FakeCatalog(products))
        for ((phrase, id) in listOf("płatki owsiane" to 1L, "Twaróg półtłusty" to 2L, "żółtko jaja" to 3L, "ŚLEDŹ w oleju" to 4L)) {
            val before = e.drafts.draft.ingredients.size
            val r = e.executor.execute(ToolCall.AddIngredient(phrase, Quantity(grams = 50.0)))
            assertTrue("«$phrase» → $r", r is ToolResult.Ok)
            assertEquals("«$phrase»", id, e.drafts.draft.ingredients[before].productId)
        }
    }
}
