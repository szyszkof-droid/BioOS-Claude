package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Liczenie skuteczności ewaluacji (sam odczyt zdjęć wymaga telefonu — patrz tools/label-eval). */
class LabelEvalTest {
    private val merged = LabelMerge.merge(listOf(PhotoReading(1, ReadOrigin.LOCAL, LabelReading(per100 = mapOf(LabelField.KCAL to 394.0, LabelField.PROTEIN to 10.0, LabelField.FAT to 15.0)))))

    @Test fun `oczekiwania z JSON, ocena OK zle brak`() {
        val exp = LabelEval.parseExpected("""{"kcal":395,"protein":10,"fat":12,"carbs":50,"vitamin_d":80,"nieznane":1}""")
        assertEquals(5, exp.size); assertEquals(80.0, exp[LabelField.VITAMIN_D]!!, 0.0)
        val s = LabelEval.score(exp, merged).associateBy { it.field }
        assertEquals(LabelEval.Status.OK, s[LabelField.KCAL]!!.status)          // 394 vs 395 w tolerancji
        assertEquals(LabelEval.Status.OK, s[LabelField.PROTEIN]!!.status)
        assertEquals(LabelEval.Status.WRONG, s[LabelField.FAT]!!.status)        // 15 vs 12
        assertEquals(LabelEval.Status.MISSING, s[LabelField.CARBS]!!.status)
        assertTrue(LabelEval.parseExpected("to nie json").isEmpty())
    }

    @Test fun `podsumowanie per pole i raport`() {
        val exp = LabelEval.parseExpected("""{"kcal":394,"fat":12,"carbs":50}""")
        val a = LabelEval.score(exp, merged)
        val b = LabelEval.score(LabelEval.parseExpected("""{"kcal":394,"fat":15}"""), merged)
        val sum = LabelEval.summarize(listOf(a, b))
        assertEquals(LabelEval.Tally(2, 0, 0), sum[LabelField.KCAL]); assertEquals(LabelEval.Tally(1, 1, 0), sum[LabelField.FAT]); assertEquals(LabelEval.Tally(0, 0, 1), sum[LabelField.CARBS])
        assertEquals(0.5, sum[LabelField.FAT]!!.rate, 0.0)
        val report = LabelEval.report(mapOf("kefir" to a, "skyr" to b))
        assertTrue(report.contains("Skuteczność per pole")); assertTrue(report.contains("RAZEM")); assertTrue(report.contains("Tłuszcz: oczekiwano 12.0, odczytano 15.0"))
    }
}
