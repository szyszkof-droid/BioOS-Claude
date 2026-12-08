package com.bioos.ui.products

import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Przycisk „Dodaj do moich produktów” zmienia się na „Dodano ✓”, gdy produkt o tym kodzie jest już na liście użytkownika. */
class AddedStateTest {
    private fun p(code: String?) = ProductData(name = "Serek", barcode = code, nutrients = Nutrients100(84.0, 12.0, 3.0, 2.3), source = ProductSource.OFF)

    @Test fun `produkt z tym samym kodem jest dodany`() = assertTrue(isAdded(listOf(p("5900001")), p("5900001")))
    @Test fun `inny kod nie jest dodany`() = assertFalse(isAdded(listOf(p("5900001")), p("5900002")))
    @Test fun `brak kodu nigdy nie jest dodany`() { assertFalse(isAdded(listOf(p(null)), p(null))); assertFalse(isAdded(listOf(p("")), p(""))) }
}
