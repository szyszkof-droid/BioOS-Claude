package com.bioos.domain.hrv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class DfaAlpha1Test {

    @Test fun `za malo danych zwraca INSUFFICIENT_DATA`() {
        val empty = DfaAlpha1.compute(emptyList())
        assertEquals(DfaStatus.INSUFFICIENT_DATA, empty.status)
        assertNull(empty.alpha1)

        val short = DfaAlpha1.compute(List(80) { 600.0 + (it % 5) * 4.0 })
        assertEquals(DfaStatus.INSUFFICIENT_DATA, short.status)
        assertEquals(80, short.validBeats)
    }

    @Test fun `ponad 5 procent artefaktow blokuje estymacje statusem TOO_NOISY`() {
        val rr = MutableList(180) { 500.0 + sin(it * 0.2) * 15.0 }
        // 15 skoków spoza zakresu fizjologicznego -> 8.3% artefaktów (> 5%)
        for (i in 0 until 15) {
            rr[i * 10 + 5] = 2500.0
        }
        val res = DfaAlpha1.compute(rr)
        assertEquals(DfaStatus.TOO_NOISY, res.status)
        assertNull(res.alpha1)
        assertTrue(res.artifactFraction > 0.05)
        assertTrue(res.summary.contains("artefakt"))
    }

    @Test fun `bialy szum daje alpha1 okolo 0,50 a skorelowany sygnal powyzej 0,90 i zawsze oznacza estymacje`() {
        // Deterministyczny nieskorelowany szum (LCG) wokół 460 ms (±18 ms, ok. 130 bpm)
        var seed = 123456789L
        val whiteNoise = List(240) {
            seed = (seed * 1103515245L + 12345L) and 0x7fffffffL
            val u = (seed.toDouble() / 0x7fffffffL.toDouble()) * 2.0 - 1.0
            460.0 + u * 18.0
        }
        val wnRes = DfaAlpha1.compute(whiteNoise)
        assertEquals(DfaStatus.OK, wnRes.status)
        assertNotNull(wnRes.alpha1)
        assertTrue("Biały szum powinien mieć α1 ~ 0.50, było ${wnRes.alpha1}", wnRes.alpha1!! in 0.35..0.68)
        assertTrue(wnRes.summary.contains("estymacja"))
        assertTrue(wnRes.summary.contains("testem mowy"))

        // Silnie skorelowany (powolna fala + małe kroki) wokół 500 ms (120 bpm)
        val correlated = List(240) { i ->
            500.0 + 35.0 * sin(2.0 * PI * i / 48.0) + 12.0 * sin(2.0 * PI * i / 19.0)
        }
        val corrRes = DfaAlpha1.compute(correlated)
        assertEquals(DfaStatus.OK, corrRes.status)
        assertNotNull(corrRes.alpha1)
        assertTrue("Skorelowany sygnał powinien mieć α1 > 0.90, było ${corrRes.alpha1}", corrRes.alpha1!! > 0.90)
        assertEquals(DfaZone.BELOW_VT1, corrRes.zone)
        assertTrue(corrRes.summary.contains("estymacja"))
        assertTrue(corrRes.summary.contains("testem mowy"))
    }

    @Test fun `estimateVt1Bpm interpoluje prog przy alpha1 0,75 i odrzuca bledne serie`() {
        val ramp = listOf(
            DfaWindowPoint(120, 1.05),
            DfaWindowPoint(130, 0.90),
            DfaWindowPoint(140, 0.74),
            DfaWindowPoint(150, 0.58)
        )
        val est = DfaAlpha1.estimateVt1Bpm(ramp)
        assertNotNull(est)
        assertTrue("VT1 powinno wypaść w okolicach 139 bpm, było ${est!!.vt1Bpm}", est.vt1Bpm in 137..142)
        assertEquals(est.vt1Bpm, est.suggestedZone2.last)
        assertEquals(est.vt1Bpm - 15, est.suggestedZone2.first)
        assertTrue(est.note.contains("Estymacja"))
        assertTrue(est.note.contains("testem mowy"))

        // Za mało okien
        assertNull(DfaAlpha1.estimateVt1Bpm(ramp.take(2)))
        // Brak spadku α1 (rosnące lub płaskie)
        assertNull(DfaAlpha1.estimateVt1Bpm(listOf(DfaWindowPoint(120, 0.70), DfaWindowPoint(130, 0.75), DfaWindowPoint(140, 0.85))))
        // Daleko poza zakresem 0.75 (wszystkie > 0.90)
        assertNull(DfaAlpha1.estimateVt1Bpm(listOf(DfaWindowPoint(110, 1.15), DfaWindowPoint(120, 1.05), DfaWindowPoint(130, 0.95))))
    }
}
