package com.bioos.domain.products

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductValidationTest {
    private fun n(kcal: Double, p: Double, f: Double, c: Double, fiber: Double? = null) = Nutrients100(kcal, p, f, c, fiber)

    @Test fun `poprawny produkt bez ostrzezen`() {
        val r = ProductValidation.check("Serek", n(98.0, 11.0, 4.0, 3.5)) // makro dają ok. 94 kcal
        assertTrue(r.ok); assertTrue(r.warnings.isEmpty())
    }

    @Test fun `nazwa za krotka i kcal poza zakresem to bledy`() {
        assertFalse(ProductValidation.check("A", n(100.0, 1.0, 1.0, 1.0)).ok)
        assertFalse(ProductValidation.check("Test", n(906.0, 1.0, 1.0, 1.0)).ok)
        assertTrue(ProductValidation.check("Test", n(900.0, 0.0, 100.0, 0.0)).ok) // granica: czysty tłuszcz
        assertTrue(ProductValidation.check("Smalec (Lard)", n(902.0, 0.0, 100.0, 0.0)).ok) // USDA Lard = 902 kcal/100 g
    }

    @Test fun `makro powyzej 100 g na 100 g to blad`() {
        assertFalse(ProductValidation.check("Test", n(400.0, 50.0, 40.0, 30.0)).ok)
        assertTrue(ProductValidation.check("Test", n(400.0, 40.0, 30.0, 30.0)).ok) // dokładnie 100
    }

    @Test fun `niespojne kcal i makro to ostrzezenie, nie blad`() {
        val r = ProductValidation.check("Test", n(300.0, 30.0, 20.0, 40.0)) // makro dają 460 kcal
        assertTrue(r.ok); assertTrue(r.warnings.isNotEmpty())
    }

    @Test fun `ujemne wartosci i blonnik powyzej 100 to bledy`() {
        assertFalse(ProductValidation.check("Test", n(100.0, -1.0, 1.0, 1.0)).ok)
        assertFalse(ProductValidation.check("Test", n(100.0, 1.0, 1.0, 1.0, fiber = 101.0)).ok)
    }
}
