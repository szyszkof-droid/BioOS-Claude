package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kontrola wiarygodności odczytu etykiety: zgubiony przecinek (nasycone 530 przy tłuszczu 76,3) blokuje zapis i daje PODPOWIEDŹ ÷10/÷100, nigdy poprawkę automatyczną. */
class LabelPlausibilityTest {
    private fun vals(vararg p: Pair<LabelField, Double>) = p.toMap<LabelField, Double?>()
    private val ok = vals(LabelField.KCAL to 700.0, LabelField.PROTEIN to 5.0, LabelField.FAT to 76.3, LabelField.SATURATED to 53.0, LabelField.CARBS to 10.0, LabelField.SUGARS to 3.0)

    @Test fun `przypadek z telefonu - nasycone 530 przy tluszczu 76,3 - komunikat z liczbami i podpowiedz 53,0`() {
        val r = LabelPlausibility.check(ok + (LabelField.SATURATED to 530.0))
        val i = r.single { it.field == LabelField.SATURATED }
        assertEquals("niemożliwa wartość: nasycone 530 g > tłuszcz 76,3 g — sprawdź przecinek", i.message)
        assertEquals(53.0, i.suggestion!!, 1e-9); assertEquals("53,0", i.suggestionText)
    }

    @Test fun `poprawne wartosci i granice - rowne rodzicowi, suma rowno 100 - bez uwag`() {
        assertTrue(LabelPlausibility.check(ok).isEmpty())
        assertTrue(LabelPlausibility.check(ok + (LabelField.SATURATED to 76.3)).isEmpty())
        assertTrue(LabelPlausibility.check(vals(LabelField.PROTEIN to 30.0, LabelField.FAT to 40.0, LabelField.CARBS to 30.0)).isEmpty())
        assertTrue(LabelPlausibility.check(vals(LabelField.PROTEIN to 30.0, LabelField.FAT to 40.0, LabelField.CARBS to 32.0)).isEmpty())
    }

    @Test fun `cukry wieksze niz weglowodany - komunikat i podpowiedz`() {
        val i = LabelPlausibility.check(vals(LabelField.PROTEIN to 5.0, LabelField.FAT to 3.0, LabelField.CARBS to 45.0, LabelField.SUGARS to 450.0)).single { it.field == LabelField.SUGARS }
        assertTrue(i.message.contains("cukry 450 g > węglowodany 45 g")); assertEquals(45.0, i.suggestion!!, 1e-9)
    }

    @Test fun `wartosc ponad 100 g na 100 g - podpowiedz dziesiec razy mniej, a gdy nie pomaga - sto razy mniej`() {
        val a = LabelPlausibility.check(vals(LabelField.PROTEIN to 12.0, LabelField.FAT to 4.0, LabelField.CARBS to 600.0)).single { it.field == LabelField.CARBS }
        assertEquals(60.0, a.suggestion!!, 1e-9)
        val b = LabelPlausibility.check(vals(LabelField.PROTEIN to 12.0, LabelField.FAT to 4.0, LabelField.CARBS to 7000.0)).single { it.field == LabelField.CARBS }
        assertEquals(70.0, b.suggestion!!, 1e-9)
    }

    @Test fun `suma makro ponad 100 - komunikat przy najwiekszej wartosci, z blonnikiem jesli podany`() {
        val r = LabelPlausibility.check(vals(LabelField.PROTEIN to 40.0, LabelField.FAT to 40.0, LabelField.CARBS to 40.0)).single()
        assertTrue(r.message.startsWith("niemożliwa wartość: białko + tłuszcz + węglowodany = 120 g > 100 g"))
        val f = LabelPlausibility.check(vals(LabelField.PROTEIN to 30.0, LabelField.FAT to 30.0, LabelField.CARBS to 35.0, LabelField.FIBER to 10.0)).single()
        assertTrue(f.message.contains("+ błonnik"))
    }

    @Test fun `sod - sol wyliczona ponad 100 g jest niemozliwa`() {
        val r = LabelPlausibility.check(vals(LabelField.PROTEIN to 5.0, LabelField.FAT to 5.0, LabelField.CARBS to 5.0, LabelField.SODIUM to 50000.0)).single { it.field == LabelField.SODIUM }
        assertEquals(5000.0, r.suggestion!!, 1e-9)
        assertTrue(LabelPlausibility.check(vals(LabelField.PROTEIN to 5.0, LabelField.FAT to 5.0, LabelField.CARBS to 5.0, LabelField.SODIUM to 40000.0)).isEmpty())
    }

    @Test fun `bez podpowiedzi gdy zadne przesuniecie przecinka nie pomaga`() {
        val r = LabelPlausibility.check(ok + (LabelField.SATURATED to 99999.0)).single { it.field == LabelField.SATURATED }
        assertNull(r.suggestion)
    }

    @Test fun `produkt porcjowy - tylko relacje, bez limitu 100 g`() {
        assertTrue(LabelPlausibility.check(vals(LabelField.PROTEIN to 150.0, LabelField.FAT to 200.0, LabelField.CARBS to 120.0), portionMode = true).isEmpty())
        assertTrue(LabelPlausibility.check(vals(LabelField.FAT to 3.0, LabelField.SATURATED to 30.0), portionMode = true).any { it.field == LabelField.SATURATED })
    }

    @Test fun `brak wartosci jest pomijany, a sprawdzenie niczego nie poprawia automatycznie`() {
        assertTrue(LabelPlausibility.check(emptyMap()).isEmpty())
        val edit = LabelEdit(texts = mapOf(LabelField.FAT to "76,3", LabelField.SATURATED to "530"), touched = setOf(LabelField.FAT, LabelField.SATURATED))
        assertEquals("530", edit.texts[LabelField.SATURATED])
        assertEquals(1, edit.plausibility(LabelMerge.merge(emptyList())).size)
    }

    @Test fun `zapis jest zablokowany do poprawy, po poprawce na 53,0 blokady nie ma`() {
        val m = LabelMerge.merge(emptyList())
        val base = LabelEdit(
            texts = mapOf(LabelField.KCAL to "700", LabelField.PROTEIN to "5", LabelField.FAT to "76,3", LabelField.SATURATED to "530", LabelField.CARBS to "10"),
            touched = LabelField.values().toSet(), name = "Masło", checkedWithPackage = true
        )
        val blocked = base.build(m) as LabelBuild.Errors
        assertTrue(blocked.messages.joinToString(), blocked.messages.any { it.contains("nasycone 530 g > tłuszcz 76,3 g") })
        val fixed = base.set(LabelField.SATURATED, "53,0").withChecked(true)
        assertTrue(fixed.plausibility(m).isEmpty())
    }
}
