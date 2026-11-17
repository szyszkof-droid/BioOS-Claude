package com.bioos.domain.dishes

import com.bioos.domain.products.Nutrients100
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dane testowe są umowne (nie są twierdzeniem o prawdziwych produktach). */
object DishFixtures {
    val egg = Nutrients100(140.0, 12.0, 10.0, 1.0, fiberG = 0.0, sodiumMg = 140.0, potassiumMg = 130.0, magnesiumMg = 10.0, zincMg = 1.3, seleniumMcg = 30.0, vitaminDIu = 80.0, omega3Mg = 100.0)
    val mayo = Nutrients100(700.0, 1.0, 75.0, 2.0) // tylko makro: mikro i błonnik = brak danych (NULL)
    val rice = Nutrients100(360.0, 7.0, 1.0, 80.0, fiberG = 1.0, sodiumMg = 5.0, potassiumMg = 100.0, magnesiumMg = 30.0, zincMg = 1.0, seleniumMcg = 10.0, vitaminDIu = 0.0, omega3Mg = 0.0)

    fun ing(name: String, grams: Double, n: Nutrients100?, confirmed: Boolean = true, id: Long? = null) = Ingredient(id, name, grams, n, confirmed)
    fun draft(vararg i: Ingredient, cooked: Double? = null, portions: Int? = null) = DishDraft("Danie", i.toList(), cooked, portions = portions)
    fun ok(d: DishDraft) = DishCalc.compute(d) as DishCalculation.Ok
}

class DishCalcTest {
    private val f = DishFixtures

    @Test fun `sumy makro ze skladnikow w gramach`() {
        val c = f.ok(f.draft(f.ing("jajko", 100.0, f.egg), f.ing("majonez", 20.0, f.mayo)))
        val m = c.totals.macros
        assertEquals(280.0, m.kcal, 1e-9); assertEquals(12.2, m.proteinG, 1e-9)
        assertEquals(25.0, m.fatG, 1e-9); assertEquals(1.4, m.carbsG, 1e-9)
        assertEquals(120.0, c.rawWeightG, 1e-9)
    }

    @Test fun `bez wagi gotowego dania - waga z sumy surowych, przyblizenie, wartosci na 100 g`() {
        val c = f.ok(f.draft(f.ing("jajko", 100.0, f.egg), f.ing("majonez", 20.0, f.mayo)))
        assertEquals(120.0, c.weightG, 1e-9); assertTrue(c.weightApproximate)
        assertEquals(280.0 * 100 / 120, c.per100g.macros.kcal, 1e-9)
    }

    @Test fun `z waga gotowego dania - porcje i na 100 g z tej wagi, bez przyblizenia`() {
        val c = f.ok(f.draft(f.ing("jajko", 100.0, f.egg), f.ing("majonez", 20.0, f.mayo), cooked = 100.0))
        assertEquals(100.0, c.weightG, 1e-9); assertFalse(c.weightApproximate)
        assertEquals(280.0, c.per100g.macros.kcal, 1e-9) // 280 kcal w 100 g gotowego dania
        assertEquals(120.0, c.rawWeightG, 1e-9)         // sumy nadal z surowych
        assertEquals(280.0, c.totals.macros.kcal, 1e-9)
    }

    @Test fun `mikro niekompletne - brak wartosci w jednym skladniku nie jest zerem`() {
        val c = f.ok(f.draft(f.ing("jajko", 100.0, f.egg), f.ing("majonez", 20.0, f.mayo)))
        val u = c.totals.micros
        assertFalse(u.sodiumMg.complete); assertEquals(140.0, u.sodiumMg.value, 1e-9) // tylko znane
        assertFalse(u.fiberG.complete); assertFalse(u.omega3Mg.complete)
        assertTrue(u.incomplete)
    }

    @Test fun `mikro kompletne gdy kazdy skladnik ma dane`() {
        val c = f.ok(f.draft(f.ing("jajko", 100.0, f.egg), f.ing("ryz", 100.0, f.rice)))
        val u = c.totals.micros
        assertFalse(u.incomplete)
        assertEquals(145.0, u.sodiumMg.value, 1e-9); assertEquals(1.0, u.fiberG.value, 1e-9)
        assertEquals(2.3, u.zincMg.value, 1e-9)
    }

    @Test fun `wartosc zero w produkcie to dane, a nie brak - wit D ryzu`() {
        val c = f.ok(f.draft(f.ing("ryz", 100.0, f.rice)))
        assertTrue(c.totals.micros.vitaminDIu.complete); assertEquals(0.0, c.totals.micros.vitaminDIu.value, 0.0)
    }

    @Test fun `nieznany produkt - Unknown z nazwami, bez sum`() {
        val r = DishCalc.compute(f.draft(f.ing("jajko", 100.0, f.egg), f.ing("tajemniczy ser", 50.0, null), f.ing("sos", 10.0, null)))
        assertEquals(listOf("tajemniczy ser", "sos"), (r as DishCalculation.Unknown).ingredients)
    }

    @Test fun `zerowe, ujemne i niepoprawne wagi to bledy`() {
        assertTrue(DishCalc.compute(f.draft(f.ing("jajko", 0.0, f.egg))) is DishCalculation.Invalid)
        assertTrue(DishCalc.compute(f.draft(f.ing("jajko", -5.0, f.egg))) is DishCalculation.Invalid)
        assertTrue(DishCalc.compute(f.draft(f.ing("jajko", Double.NaN, f.egg))) is DishCalculation.Invalid)
        assertTrue(DishCalc.compute(f.draft(f.ing("jajko", 100.0, f.egg), cooked = 0.0)) is DishCalculation.Invalid)
        assertTrue(DishCalc.compute(f.draft(f.ing("jajko", 100.0, f.egg), portions = 0)) is DishCalculation.Invalid)
        assertTrue(DishCalc.compute(f.draft()) is DishCalculation.Invalid) // puste danie
    }

    @Test fun `blad wagi ma pierwszenstwo przed nieznanym produktem i wymienia skladnik`() {
        val r = DishCalc.compute(f.draft(f.ing("sos", 0.0, null))) as DishCalculation.Invalid
        assertTrue(r.messages.single().contains("sos"))
    }

    @Test fun `porcje - waga porcji i sumy na porcje`() {
        val c = f.ok(f.draft(f.ing("jajko", 100.0, f.egg), f.ing("ryz", 100.0, f.rice), portions = 4))
        assertEquals(50.0, c.portionWeightG!!, 1e-9)
        assertEquals(125.0, c.perPortion!!.macros.kcal, 1e-9)
        assertNull(f.ok(f.draft(f.ing("jajko", 100.0, f.egg))).portionWeightG)
    }

    @Test fun `niepotwierdzony produkt z Open Food Facts oznacza danie jako niepotwierdzone`() {
        assertTrue(f.ok(f.draft(f.ing("a", 10.0, f.egg), f.ing("b", 10.0, f.rice))).allProductsConfirmed)
        assertFalse(f.ok(f.draft(f.ing("a", 10.0, f.egg), f.ing("b", 10.0, f.rice, confirmed = false))).allProductsConfirmed)
    }
}
