package com.bioos.domain.checkin

import com.bioos.domain.profile.Goal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reguły utrzymania M1–M5 (zatwierdzone przez użytkownika): M4 przed M3, bez pomiarów obwodów brak zmian. */
class MaintainRulesTest {

    private fun ctx(
        offset: Int = 0, allowed: Boolean = true, diet: Adherence? = Adherence(6, 7), training: Adherence? = Adherence(3, 3),
        strength: Double? = null, hrv: List<Double?> = emptyList(), sleep: Double? = null
    ) = CorrectionContext(Goal.MAINTAIN, offset, 2700, allowed, 1800, diet, training, strength, null, hrv, sleep, emptyMap())

    private fun sig(wr: Double? = 0.0, prev: Double? = 0.0, waist: Double? = 0.0, biceps: Double? = null, chest: Double? = null) =
        Signals(wr, prev, waist, biceps, chest, null, null, null, null)

    private fun decide(s: Signals, c: CorrectionContext) = WeeklyCorrection.decide(s, c)
    private fun CorrectionReport.kcal() = changes.filterIsInstance<Change.KcalOffset>().singleOrNull()

    // ---------- M1: bez zmian ----------
    @Test fun `M1 pozytywny - waga i talia stabilne przez 2 tygodnie - utrzymanie dziala, bez zmian`() {
        val r = decide(sig(wr = 0.1, prev = -0.1, waist = 0.2), ctx())
        assertEquals(VerdictKind.IDEAL, r.verdictKind)
        assertTrue(r.changes.isEmpty()); assertTrue(1 in r.matchedRules)
        assertTrue(r.verdict, "Utrzymanie działa" in r.verdict && "+0,10" in r.verdict)
    }

    @Test fun `M1 graniczny - 0,25 i talia 0,5 wlacznie, 0,26 juz nie`() {
        assertEquals(VerdictKind.IDEAL, decide(sig(wr = 0.25, prev = -0.25, waist = 0.5), ctx()).verdictKind)
        assertFalse(decide(sig(wr = 0.26, prev = 0.0, waist = 0.5), ctx()).verdictKind == VerdictKind.IDEAL)
        assertFalse(decide(sig(wr = 0.0, prev = 0.0, waist = 0.6), ctx()).verdictKind == VerdictKind.IDEAL)
        assertFalse(decide(sig(wr = 0.0, prev = 0.3, waist = 0.0), ctx()).verdictKind == VerdictKind.IDEAL) // drugi tydzień poza zakresem
    }

    // ---------- M2: za dużo ----------
    @Test fun `M2 pozytywny - waga rosnie 2 tygodnie i talia +1 cm - minus 150 kcal`() {
        val r = decide(sig(wr = 0.4, prev = 0.3, waist = 1.2), ctx(offset = 0))
        val k = r.kcal()!!
        assertEquals(VerdictKind.CHANGES, r.verdictKind)
        assertEquals(-150, k.deltaKcal); assertEquals(-150, k.newOffsetKcal); assertEquals(2, k.rule)
        assertTrue(k.text, "+0,40" in k.text && "+0,30" in k.text && "+1,2 cm" in k.text && "150" in k.text)
    }

    @Test fun `M2 graniczny - talia 1,0 wlacznie, 0,9 nie, waga 0,25 to jeszcze nie, drugi tydzien musi rosnac`() {
        assertEquals(-150, decide(sig(wr = 0.3, prev = 0.3, waist = 1.0), ctx()).kcal()!!.deltaKcal)
        assertNull(decide(sig(wr = 0.3, prev = 0.3, waist = 0.9), ctx()).kcal())
        assertNull(decide(sig(wr = 0.25, prev = 0.3, waist = 1.2), ctx()).kcal())
        assertNull(decide(sig(wr = 0.3, prev = 0.25, waist = 1.2), ctx()).kcal())
        assertNull(decide(sig(wr = 0.3, prev = null, waist = 1.2), ctx()).kcal())
    }

    @Test fun `M2 dolna granica korekty utrzymania -300 kcal - bez zmiany, z jawnym powodem`() {
        val r = decide(sig(wr = 0.4, prev = 0.4, waist = 1.5), ctx(offset = -300))
        assertNull(r.kcal())
        assertTrue(r.deferred.joinToString(), r.deferred.any { "granica bezpieczeństwa" in it.reason })
        assertEquals(-300, decide(sig(wr = 0.4, prev = 0.4, waist = 1.5), ctx(offset = -200)).kcal()!!.newOffsetKcal) // obcięte do −300 (−100)
    }

    // ---------- M3: za mało ----------
    @Test fun `M3 pozytywny - waga spada 2 tygodnie, sila nie rosnie - plus 150 kcal`() {
        val r = decide(sig(wr = -0.4, prev = -0.3, waist = -0.4), ctx(strength = 0.0))
        val k = r.kcal()!!
        assertEquals(150, k.deltaKcal); assertEquals(150, k.newOffsetKcal); assertEquals(3, k.rule)
        assertTrue(k.text, "−0,40".replace('−', '-') in k.text.replace('−', '-') && "150" in k.text)
    }

    @Test fun `M3 graniczny - waga -0,25 to jeszcze nie, sila rosnie lub nieznana - bez zmiany`() {
        assertNull(decide(sig(wr = -0.25, prev = -0.3, waist = -0.4), ctx(strength = 0.0)).kcal())
        assertNull(decide(sig(wr = -0.3, prev = -0.25, waist = -0.4), ctx(strength = 0.0)).kcal())
        assertNull(decide(sig(wr = -0.3, prev = -0.3, waist = -0.4), ctx(strength = 0.01)).kcal())
        val unknown = decide(sig(wr = -0.3, prev = -0.3, waist = -0.4), ctx(strength = null))
        assertNull(unknown.kcal())
        assertEquals(VerdictKind.INSUFFICIENT_DATA, unknown.verdictKind)
        assertTrue(unknown.verdict, "trendu siły" in unknown.verdict)
    }

    // ---------- M4: ochrona mięśni ----------
    @Test fun `M4 pozytywny - sila -5 procent i waga spada - plus 150 kcal i porada o adherence`() {
        val r = decide(sig(wr = -0.15, prev = 0.0, waist = -0.2), ctx(strength = -0.06))
        val k = r.kcal()!!
        assertEquals(150, k.deltaKcal); assertEquals(4, k.rule)
        assertTrue(k.text, "6%" in k.text && "-0,15".replace('-', '−') in k.text.replace('-', '−'))
        assertTrue(r.advice.joinToString(), r.advice.any { "adherence" in it })
    }

    @Test fun `M4 graniczny - dokladnie -5 procent i waga -0,1 wlacznie, -4,9 procent albo waga -0,09 nie`() {
        assertEquals(150, decide(sig(wr = -0.1, prev = 0.0, waist = 0.0), ctx(strength = -0.05)).kcal()!!.deltaKcal)
        assertNull(decide(sig(wr = -0.1, prev = 0.0, waist = 0.0), ctx(strength = -0.049)).kcal())
        assertNull(decide(sig(wr = -0.09, prev = 0.0, waist = 0.0), ctx(strength = -0.08)).kcal())
        assertNull(decide(sig(wr = 0.2, prev = 0.0, waist = 0.0), ctx(strength = -0.08)).kcal()) // waga nie spada
    }

    // ---------- M5: rekompozycja ----------
    @Test fun `M5 pozytywny - biceps i klatka rosna przy stabilnej talii - rekompozycja, bez zmian`() {
        val r = decide(sig(wr = 0.0, prev = 0.0, waist = 0.1, biceps = 0.4, chest = 0.5), ctx())
        assertEquals(VerdictKind.IDEAL, r.verdictKind)
        assertTrue(5 in r.matchedRules); assertTrue(r.changes.isEmpty())
        assertTrue(r.verdict, "Rekompozycja" in r.verdict && "+0,4" in r.verdict && "+0,5" in r.verdict)
    }

    @Test fun `M5 graniczny - wzrost 0,2 i talia 0,5 wlacznie, 0,19, talia 0,6 albo brak jednego obwodu nie`() {
        assertTrue(5 in decide(sig(wr = 0.0, prev = 0.0, waist = 0.5, biceps = 0.2, chest = 0.2), ctx()).matchedRules)
        assertFalse(5 in decide(sig(wr = 0.0, prev = 0.0, waist = 0.0, biceps = 0.19, chest = 0.5), ctx()).matchedRules)
        assertFalse(5 in decide(sig(wr = 0.0, prev = 0.0, waist = 0.6, biceps = 0.5, chest = 0.5), ctx()).matchedRules)
        assertFalse(5 in decide(sig(wr = 0.0, prev = 0.0, waist = 0.0, biceps = 0.5, chest = null), ctx()).matchedRules)
    }

    // ---------- konflikty ----------
    @Test fun `konflikt M4 kontra M3 - M4 ma pierwszenstwo, jedna zmiana kcal, M3 nie jest w dopasowanych`() {
        val r = decide(sig(wr = -0.4, prev = -0.4, waist = -0.5), ctx(strength = -0.08))
        assertEquals(1, r.changes.size)
        assertEquals(4, r.kcal()!!.rule)
        assertTrue(4 in r.matchedRules); assertFalse(3 in r.matchedRules)
        assertTrue(r.advice.joinToString(), r.advice.any { "M4" in it && "pierwszeństwo" in it })
    }

    @Test fun `konflikt M4 kontra M5 - ochrona miesni wygrywa z rekompozycja`() {
        val r = decide(sig(wr = -0.2, prev = -0.1, waist = 0.0, biceps = 0.5, chest = 0.5), ctx(strength = -0.07))
        assertEquals(4, r.kcal()!!.rule)
        assertFalse(5 in r.matchedRules)
    }

    @Test fun `konflikt M5 kontra M3 - rosnace miesnie wygrywaja, kalorii nie ruszam`() {
        val r = decide(sig(wr = -0.4, prev = -0.4, waist = 0.0, biceps = 0.4, chest = 0.4), ctx(strength = 0.0))
        assertNull(r.kcal())
        assertEquals(VerdictKind.IDEAL, r.verdictKind)
        assertTrue(5 in r.matchedRules); assertFalse(3 in r.matchedRules)
    }

    // ---------- brak pomiarów i bezpieczeństwo ----------
    @Test fun `w utrzymaniu bez trendu talii nie ma zadnych zmian nawet gdy sila i waga spelniaja M4`() {
        val r = decide(sig(wr = -0.4, prev = -0.4, waist = null), ctx(strength = -0.1))
        assertTrue(r.changes.isEmpty())
        assertEquals(VerdictKind.INSUFFICIENT_DATA, r.verdictKind)
        assertTrue(r.verdict, "obwodów" in r.verdict)
    }

    @Test fun `bez trendu wagi - za malo danych, bez zmian`() {
        val r = decide(sig(wr = null, prev = null, waist = 1.5), ctx())
        assertTrue(r.changes.isEmpty()); assertEquals(VerdictKind.INSUFFICIENT_DATA, r.verdictKind)
    }

    @Test fun `bezpieczenstwo - adherence diety ponizej 70 procent blokuje M2, kcal zmieniane niedawno odklada M2`() {
        val s = sig(wr = 0.4, prev = 0.4, waist = 1.5)
        val blocked = decide(s, ctx(diet = Adherence(2, 7)))
        assertTrue(blocked.changes.isEmpty())
        assertEquals(VerdictKind.ADHERENCE_FIRST, blocked.verdictKind)
        val locked = decide(s, ctx(allowed = false))
        assertTrue(locked.changes.isEmpty())
        assertTrue(locked.deferred.joinToString(), locked.deferred.any { "7 dni" in it.reason })
    }

    @Test fun `bezpieczenstwo - deload z HRV i snu wygrywa z M2, a limit zmian nie jest przekroczony`() {
        val s = sig(wr = 0.4, prev = 0.4, waist = 1.5)
        assertEquals(VerdictKind.DELOAD, decide(s, ctx(hrv = listOf(45.0, 48.0, 52.0), sleep = 5.0)).verdictKind)
        assertTrue(decide(s, ctx()).changes.size <= Thresholds.MAX_CHANGES)
    }
}
