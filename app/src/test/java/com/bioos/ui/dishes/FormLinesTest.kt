package com.bioos.ui.dishes

import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Podstawienie produktu z paska wyboru nie rusza ilości składnika (gramów, miary z przepisu, fragmentu źródła, opcjonalności). */
class FormLinesTest {
    private val line = FormLine(null, "twarogu", "250", note = "nie znaleziono", warn = true, optional = true, included = false, source = "250 g twarogu", measure = "250 g twarogu", estimated = true, role = "do podsypania")

    @Test fun `wybor produktu zachowuje ilosc, miare, zrodlo i opcjonalnosc`() {
        val p = ProductData(9, "Twaróg", "Polmlek", "590001", emptyList(), Nutrients100(120.0, 18.0, 4.0, 3.0), ProductSource.OWN, true)
        val r = FormLines.withProduct(line, p)
        assertEquals(9L, r.productId); assertEquals("Twaróg (Polmlek)", r.label)
        assertEquals("250", r.grams); assertEquals("250 g twarogu", r.measure); assertEquals("250 g twarogu", r.source)
        assertTrue(r.optional); assertFalse(r.included); assertEquals("do podsypania", r.role)
        assertNull(r.note); assertFalse(r.warn)                                          // potwierdzony produkt: bez ostrzeżenia
    }

    @Test fun `produkt z internetu i szacunek AI sa oznaczone wykrzyknikiem`() {
        val web = ProductData(9, "Twaróg", null, "1", emptyList(), Nutrients100(120.0, 18.0, 4.0, 3.0), ProductSource.OFF, false)
        assertEquals("do potwierdzenia !", FormLines.withProduct(line, web).note)
        val ai = web.copy(source = ProductSource.AI_ESTIMATE)
        assertEquals("szacunek AI !", FormLines.withProduct(line, ai).note); assertTrue(FormLines.withProduct(line, ai).warn)
    }
}
