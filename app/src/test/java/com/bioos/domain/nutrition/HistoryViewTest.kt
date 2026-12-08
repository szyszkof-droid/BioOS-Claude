package com.bioos.domain.nutrition

import com.bioos.domain.nutrition.HistoryView.DayTotals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryViewTest {
    private fun day(k: String, kcal: Int, meals: Int = 3) = DayTotals(k, kcal, kcal / 20, kcal / 8, kcal / 30, meals)

    @Test fun `odmiana posilkow`() {
        val exp = mapOf(0 to "0 posiłków", 1 to "1 posiłek", 2 to "2 posiłki", 4 to "4 posiłki", 5 to "5 posiłków", 11 to "11 posiłków", 12 to "12 posiłków", 14 to "14 posiłków",
            21 to "21 posiłków", 22 to "22 posiłki", 25 to "25 posiłków", 112 to "112 posiłków", 122 to "122 posiłki")
        for ((n, t) in exp) assertEquals(t, HistoryView.mealsText(n))
    }

    @Test fun `dzien ponizej 1000 kcal jest niepelny, od 1000 pelny`() {
        assertFalse(HistoryView.isComplete(999)); assertTrue(HistoryView.isComplete(1000))
        assertTrue(HistoryView.dayLabel("24.11.2026", day("2026-11-24", 600, 2)).endsWith("dzień niepełny"))
        assertEquals("24.11.2026 (3 posiłki)", HistoryView.dayLabel("24.11.2026", day("2026-11-24", 2400, 3)))
    }

    @Test fun `bilans liczy tylko pelne dni a niepelne sa wylaczone`() {
        val w = HistoryView.weekly(listOf(day("a", 2000), day("b", 2200), day("c", 2400), day("d", 300), day("e", 0)))
        assertEquals(3, w.completeDays); assertEquals(2, w.incompleteDays); assertTrue(w.enough)
        assertEquals(2200, w.avgKcal)                    // (2000+2200+2400)/3, niepełne pominięte
        assertEquals("Dni niepełne nie są liczone (2).", w.note)
    }

    @Test fun `mniej niz 3 pelne dni to malo danych`() {
        val w = HistoryView.weekly(listOf(day("a", 2000), day("b", 2100), day("c", 400)))
        assertFalse(w.enough); assertEquals(2, w.completeDays)
        assertTrue(w.note!!.startsWith("Mało danych")); assertTrue(w.note!!.contains("jest 2"))
        assertEquals("Bilans tygodniowy (średnia z 2 pełnych dni vs cel)", w.title)
    }

    @Test fun `brak dni - malo danych i brak dzielenia przez zero`() {
        val w = HistoryView.weekly(emptyList())
        assertFalse(w.enough); assertEquals(0, w.avgKcal); assertNotNull(w.note)
    }

    @Test fun `trzy pelne dni bez niepelnych - bez notatki`() {
        val w = HistoryView.weekly(listOf(day("a", 2000), day("b", 2100), day("c", 2200)))
        assertTrue(w.enough); assertNull(w.note)
    }

    @Test fun `niepelny dzien nie jest kolorowany jako deficyt`() {
        assertFalse(HistoryView.colorizeDeficit(day("a", 500))); assertTrue(HistoryView.colorizeDeficit(day("a", 1800)))
    }
}
