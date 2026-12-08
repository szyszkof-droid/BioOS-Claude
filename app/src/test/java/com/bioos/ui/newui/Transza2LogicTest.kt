package com.bioos.ui.newui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Czysta logika komponentów transzy 2 (etap 2a): ułamek pierścienia/paska i separator tysięcy. */
class Transza2LogicTest {
    @Test fun `ulamek pierscienia - zwykly, ponad cel, brak danych i cel zero`() {
        assertEquals(0.5904762f, ringFraction(1240, 2100), 0.0001f)
        assertEquals(1f, ringFraction(2500, 2100), 0f)          // ponad cel: pierścień pełny, bez przekroczenia
        assertEquals(0f, ringFraction(null, 2100), 0f)          // brak danych ≠ postęp
        assertEquals(0f, ringFraction(100, 0), 0f)              // cel 0: bez dzielenia przez zero
        assertEquals(0f, ringFraction(0, 2100), 0f)
    }

    @Test fun `separator tysiecy spacja`() {
        assertEquals("1 240", groupDigits(1240)); assertEquals("2 100", groupDigits(2100)); assertEquals("999", groupDigits(999)); assertEquals("0", groupDigits(0))
        assertEquals("12 345 678", groupDigits(12345678)); assertEquals("-1 240", groupDigits(-1240))
    }
}
