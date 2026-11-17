package com.bioos.domain.dishes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DishSimulatorTest {
    private val f = DishFixtures
    private fun eggRice(cooked: Double? = null, portions: Int? = null) =
        f.ok(f.draft(f.ing("jajko", 100.0, f.egg, id = 1), f.ing("ryz", 100.0, f.rice, id = 2), cooked = cooked, portions = portions))

    @Test fun `podmiana 2 jajek na majonez - roznica liczona kodem`() {
        val sim = DishSimulator.replace(eggRice(), 0, f.ing("majonez", 100.0, f.mayo))
        val d = sim.diff!!
        assertEquals(560.0, d.total.kcal, 1e-9)   // 1060 − 500
        assertEquals(-11.0, d.total.proteinG, 1e-9)
        assertEquals(65.0, d.total.fatG, 1e-9)
        assertEquals(1.0, d.total.carbsG, 1e-9)
        assertEquals(1060.0, (sim.modified as DishCalculation.Ok).totals.macros.kcal, 1e-9)
    }

    @Test fun `symulacja nie zmienia oryginalu`() {
        val orig = eggRice()
        val snapshot = orig.copy()
        DishSimulator.replace(orig, 0, f.ing("majonez", 100.0, f.mayo))
        DishSimulator.changeAmount(orig, 1, 500.0)
        assertEquals(snapshot, orig)
        assertEquals(500.0, orig.totals.macros.kcal, 1e-9)
    }

    @Test fun `zmiana ilosci - polowa ryzu`() {
        val sim = DishSimulator.changeAmount(eggRice(), 1, 50.0)
        assertEquals(-180.0, sim.diff!!.total.kcal, 1e-9)
        assertEquals(-50.0, sim.diff!!.weightG, 1e-9)
    }

    @Test fun `roznica na 100 g i na porcje`() {
        val sim = DishSimulator.replace(eggRice(portions = 2), 0, f.ing("majonez", 100.0, f.mayo))
        val d = sim.diff!!
        assertEquals(280.0, d.perPortion!!.kcal, 1e-9)        // 560 / 2
        assertEquals(1060.0 / 2 - 500.0 / 2, d.per100g.kcal, 1e-9) // ta sama waga 200 g
    }

    @Test fun `nieznany zamiennik - bez roznicy, nie zgadujemy`() {
        val sim = DishSimulator.replace(eggRice(), 0, f.ing("tajemniczy", 100.0, null))
        assertTrue(sim.modified is DishCalculation.Unknown)
        assertNull(sim.diff)
    }

    @Test fun `zla pozycja, zerowa waga i usuniecie ostatniego skladnika to bledy`() {
        assertTrue(DishSimulator.changeAmount(eggRice(), 5, 10.0).modified is DishCalculation.Invalid)
        assertTrue(DishSimulator.changeAmount(eggRice(), 0, 0.0).modified is DishCalculation.Invalid)
        val single = f.ok(f.draft(f.ing("jajko", 100.0, f.egg)))
        assertTrue(DishSimulator.remove(single, 0).modified is DishCalculation.Invalid)
        assertNull(DishSimulator.remove(single, 0).diff)
    }

    @Test fun `usuniecie i dodanie skladnika`() {
        assertEquals(-360.0, DishSimulator.remove(eggRice(), 1).diff!!.total.kcal, 1e-9)
        assertEquals(700.0 * 0.2, DishSimulator.add(eggRice(), f.ing("majonez", 20.0, f.mayo)).diff!!.total.kcal, 1e-9)
    }

    @Test fun `zwazona waga gotowego dania jest skalowana i oznaczona jako przyblizenie`() {
        val orig = eggRice(cooked = 150.0)
        assertFalse(orig.weightApproximate)
        val m = DishSimulator.remove(orig, 1).modified as DishCalculation.Ok // surowe 200 → 100 g
        assertEquals(75.0, m.weightG, 1e-9)
        assertTrue(m.weightApproximate)
    }

    @Test fun `blonnik nieporownywalny gdy ktoras wersja ma niekompletny blonnik`() {
        val sim = DishSimulator.replace(eggRice(), 0, f.ing("majonez", 100.0, f.mayo)) // majonez bez błonnika
        assertFalse(sim.diff!!.fiberComparable)
        assertTrue(DishSimulator.changeAmount(eggRice(), 1, 50.0).diff!!.fiberComparable)
    }
}
