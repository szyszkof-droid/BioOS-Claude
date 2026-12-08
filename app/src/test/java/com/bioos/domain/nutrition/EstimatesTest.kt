package com.bioos.domain.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EstimatesTest {

    @Test fun `do potwierdzenia sa tylko niepotwierdzone szacunki AI i offline, nie wpisy uzytkownika ani starsze`() {
        assertTrue(Estimates.needsConfirmation(EstimateSource.AI, false))
        assertTrue(Estimates.needsConfirmation(EstimateSource.OFFLINE, false))
        assertFalse(Estimates.needsConfirmation(EstimateSource.AI, true))
        assertFalse(Estimates.needsConfirmation(EstimateSource.USER, false))
        assertFalse(Estimates.needsConfirmation(EstimateSource.UNKNOWN, false))
    }

    @Test fun `etykiety - po polsku, szacunek do potwierdzenia jest oczekujacy, stare wpisy bez znacznika`() {
        assertEquals("szacunek AI — do potwierdzenia", Estimates.label(EstimateSource.AI, false)!!.text)
        assertTrue(Estimates.label(EstimateSource.AI, false)!!.pending)
        assertEquals("szacunek AI — potwierdzony", Estimates.label(EstimateSource.AI, true)!!.text)
        assertFalse(Estimates.label(EstimateSource.AI, true)!!.pending)
        assertTrue(Estimates.label(EstimateSource.OFFLINE, false)!!.text.contains("katalogu offline"))
        assertEquals("wpisane przez Ciebie", Estimates.label(EstimateSource.USER, true)!!.text)
        assertNull(Estimates.label(EstimateSource.UNKNOWN, true))
    }

    @Test fun `energia z makro - 4 4 9 kcal na gram`() {
        assertEquals(4 * 30 + 4 * 50 + 9 * 15, Estimates.energyFromMacros(30, 15, 50))
        assertEquals(0, Estimates.energyFromMacros(0, 0, 0))
    }

    @Test fun `kontrola kcal vs makro - zgodne w tolerancji 25 procent, granica wlacznie, powyzej komunikat z liczbami`() {
        assertNull(Estimates.macroMismatch(455, 30, 15, 50)) // 455 vs 455
        // 400 kcal, makro dają 500 (30B*4+60W*4... ) → różnica 20% względem 500 = w tolerancji
        assertNull(Estimates.macroMismatch(400, 25, 20, 55)) // 100+220+180 = 500; |400-500|/500 = 0,20
        val msg = Estimates.macroMismatch(300, 50, 30, 80)!!  // makro: 200+320+270 = 790
        assertTrue(msg, "300 kcal" in msg && "790" in msg && "62%" in msg)
        // dokładnie 25%: kcal 600 vs makro 800 → 200/800 = 0,25 → jeszcze OK
        assertNull(Estimates.macroMismatch(600, 50, 20, 105)) // 200+420+180 = 800
        assertNotNull(Estimates.macroMismatch(599, 50, 20, 105))
    }

    @Test fun `kontrola kcal vs makro - bardzo male wpisy (woda, kawa) nie sa porownywane`() {
        assertNull(Estimates.macroMismatch(5, 0, 0, 1))
        assertNull(Estimates.macroMismatch(0, 0, 0, 0))
        assertNotNull(Estimates.macroMismatch(0, 30, 10, 60)) // 0 kcal przy makro 450 kcal to błąd
    }

    @Test fun `korekta uzytkownika - poprawne liczby z przecinkiem, zaokraglone, z ostrzezeniem przy niezgodnosci`() {
        val ok = Estimates.validateCorrection("455", "30", "15", "50").getOrThrow()
        assertEquals(455, ok.kcal); assertNull(ok.warning)
        val comma = Estimates.validateCorrection("300,4", "10,5", "5", "40").getOrThrow()
        assertEquals(300, comma.kcal); assertEquals(11, comma.proteinG)
        val warn = Estimates.validateCorrection("100", "50", "30", "80").getOrThrow()
        assertNotNull(warn.warning) // zapis dozwolony, ale z ostrzeżeniem
    }

    @Test fun `korekta uzytkownika - bledy z komunikatem, granice 0 i maksimum wlacznie`() {
        assertTrue(Estimates.validateCorrection("abc", "1", "1", "1").exceptionOrNull()!!.message!!.startsWith("Kalorie"))
        assertTrue(Estimates.validateCorrection("100", "", "1", "1").exceptionOrNull()!!.message!!.startsWith("Białko"))
        assertTrue(Estimates.validateCorrection("100", "1", "-1", "1").exceptionOrNull()!!.message!!.startsWith("Tłuszcze"))
        assertTrue(Estimates.validateCorrection("100", "1", "1", "501").exceptionOrNull()!!.message!!.startsWith("Węglowodany"))
        assertTrue(Estimates.validateCorrection("5001", "1", "1", "1").isFailure)
        assertTrue(Estimates.validateCorrection("5000", "500", "500", "500").isSuccess)
        assertTrue(Estimates.validateCorrection("0", "0", "0", "0").isSuccess)
    }

    @Test fun `zrodlo baza produktow - potwierdzone bez przycisku, niepotwierdzone (Open Food Facts) do potwierdzenia`() {
        assertFalse(Estimates.needsConfirmation(EstimateSource.DATABASE, true))
        assertTrue(Estimates.needsConfirmation(EstimateSource.DATABASE, false))
        assertEquals("z bazy produktów", Estimates.label(EstimateSource.DATABASE, true)!!.text)
        assertTrue(Estimates.label(EstimateSource.DATABASE, false)!!.pending)
    }
}
