package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductFormTest {
    private fun ok(f: ProductForm) = (f.build() as FormResult.Ok).product
    private val base = ProductForm(name = "Serek", kcal = "98", protein = "11", fat = "4", carbs = "3,5")

    @Test fun `przecinek dziesietny, puste opcjonalne to null, nie zero`() {
        val p = ok(base)
        assertEquals(3.5, p.nutrients.carbsG, 0.0)
        assertNull(p.nutrients.fiberG); assertNull(p.nutrients.sodiumMg)
        assertNull(p.brand); assertNull(p.barcode)
        assertEquals(ProductSource.OWN, p.source)
    }

    @Test fun `brak wymaganych i zle liczby daja czytelne bledy`() {
        val r = ProductForm(name = "X", kcal = "", protein = "abc", fat = "4", carbs = "1").build() as FormResult.Errors
        assertEquals(2, r.messages.size)
        assertTrue(r.messages.any { "kalorie" in it }); assertTrue(r.messages.any { "białko" in it && "abc" in it })
    }

    @Test fun `aliasy po przecinku i srednikach`() {
        assertEquals(listOf("jajko", "jajo", "kurze"), ok(base.copy(aliases = "jajko, jajo; kurze,")).aliases)
    }

    @Test fun `z etykiety - tylko znalezione pola nadpisuja, zrodlo LABEL, nazwa nie jest nadpisywana`() {
        val f = base.copy(fiber = "2").withLabel(LabelParse(kcal = 120.0, proteinG = 20.0), name = "Inna nazwa", brand = "Marka")
        assertEquals("Serek", f.name); assertEquals("Marka", f.brand)
        assertEquals("120", f.kcal); assertEquals("20", f.protein)
        assertEquals("4", f.fat); assertEquals("2", f.fiber)
        assertEquals(ProductSource.LABEL, f.source)
    }

    @Test fun `edycja produktu zachowuje mikro bez pol w formularzu`() {
        val orig = ProductData(7, "Mleko", "Łaciate", "4006381333931", listOf("mleczko"),
            Nutrients100(46.0, 3.0, 1.5, 4.8, potassiumMg = 150.0, magnesiumMg = 11.0), ProductSource.OFF, false)
        val p = ok(ProductForm.from(orig).copy(kcal = "47"))
        assertEquals(47.0, p.nutrients.kcal, 0.0)
        assertEquals(150.0, p.nutrients.potassiumMg!!, 0.0); assertEquals(11.0, p.nutrients.magnesiumMg!!, 0.0)
        assertEquals(7L, p.id); assertEquals(listOf("mleczko"), p.aliases)
    }

    @Test fun `formatowanie liczb - calkowite bez przecinka, ulamki z przecinkiem`() {
        val f = ProductForm.from(ProductData(1, "A", null, null, emptyList(), Nutrients100(98.0, 11.0, 0.5, 3.25), ProductSource.OWN))
        assertEquals("98", f.kcal); assertEquals("0,5", f.fat); assertEquals("3,25", f.carbs)
    }

    @Test fun `waga sztuki - przecinek, puste to null, zla wartosc to blad, edycja zachowuje`() {
        assertEquals(55.5, ok(base.copy(pieceWeight = "55,5")).pieceWeightG!!, 0.0)
        assertNull(ok(base).pieceWeightG)
        assertTrue(base.copy(pieceWeight = "abc").build() is FormResult.Errors)
        val p = ProductData(3, "Jajko", null, null, emptyList(), Nutrients100(140.0, 12.0, 10.0, 1.0), ProductSource.OWN, pieceWeightG = 55.0)
        assertEquals("55", ProductForm.from(p).pieceWeight)
        assertEquals(55.0, ok(ProductForm.from(p)).pieceWeightG!!, 0.0)
    }
}
