package com.bioos.domain.readiness

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** „Zapisz poranek” (2b): kolejność zapisów (waga → sen → gotowość), pola puste pominięte, walidacja bez częściowych zapisów, częściowe niepowodzenie z nazwą kroku. */
class MorningSaverTest {
    private class Fake(val failWeight: String? = null, val failSleep: String? = null, val failReadiness: String? = null, val throwOn: MorningStep? = null) {
        val calls = mutableListOf<String>()
        val saver = MorningSaver(
            saveWeight = { calls += "waga:$it"; if (throwOn == MorningStep.WEIGHT) error("boom"); failWeight },
            saveSleep = { calls += "sen:$it"; if (throwOn == MorningStep.SLEEP) error("boom"); failSleep },
            saveReadiness = { calls += "gotowosc:$it"; if (throwOn == MorningStep.READINESS) error("boom"); failReadiness }
        )
    }

    private fun run(f: Fake, w: String = "", s: String = "", r: Int? = null) = runBlocking { f.saver.save(MorningInput(w, s, r)) }

    @Test fun zapisyIdaPoKoleiWagaSenGotowosc() {
        val f = Fake(); val o = run(f, "78,5", "7,5", 8) as MorningOutcome.Done
        assertEquals(listOf("waga:78.5", "sen:7.5", "gotowosc:8"), f.calls)
        assertEquals(listOf(MorningStep.WEIGHT, MorningStep.SLEEP, MorningStep.READINESS), o.saved); assertTrue(o.allOk)
        assertEquals("Zapisano: waga, sen, gotowość.", o.message())
    }

    @Test fun pustePolaSaPominieteNiczegoNieZgadujemy() {
        val f = Fake(); val o = run(f, s = "6") as MorningOutcome.Done
        assertEquals(listOf("sen:6.0"), f.calls); assertEquals(listOf(MorningStep.SLEEP), o.saved)
        val f2 = Fake(); run(f2, r = 3); assertEquals(listOf("gotowosc:3"), f2.calls)
    }

    @Test fun wszystkoPusteToNicDoZapisania() {
        val f = Fake(); assertTrue(run(f) is MorningOutcome.NothingToSave); assertTrue(run(f, "  ", " ", null) is MorningOutcome.NothingToSave); assertTrue(f.calls.isEmpty())
    }

    @Test fun niepoprawnePoleBlokujeWszystkieZapisy() {
        for ((w, s, r, step) in listOf(
            listOf("abc", "7", 5, MorningStep.WEIGHT), listOf("39,9", "7", 5, MorningStep.WEIGHT), listOf("250,1", "7", 5, MorningStep.WEIGHT),
            listOf("80", "17", 5, MorningStep.SLEEP), listOf("80", "-1", 5, MorningStep.SLEEP), listOf("80", "x", 5, MorningStep.SLEEP),
            listOf("80", "7", 11, MorningStep.READINESS), listOf("80", "7", 0, MorningStep.READINESS)
        )) {
            val f = Fake(); val o = run(f, w as String, s as String, r as Int)
            assertTrue("$w/$s/$r", o is MorningOutcome.Invalid && o.step == step); assertTrue("żaden zapis przy błędnym polu: $w/$s/$r", f.calls.isEmpty())
        }
    }

    @Test fun granicePoprawnychWartosci() {
        val f = Fake(); val o = run(f, "40", "0", 1) as MorningOutcome.Done; assertTrue(o.allOk)
        val f2 = Fake(); val o2 = run(f2, "250", "16", 10) as MorningOutcome.Done; assertTrue(o2.allOk)
    }

    @Test fun czesciowaPorazkaPokazujeKtoryKrokSieNieUdalIReszteZapisuje() {
        val f = Fake(failWeight = "Nie udało się zapisać wagi.")
        val o = run(f, "78", "7", 6) as MorningOutcome.Done
        assertEquals(listOf("waga:78.0", "sen:7.0", "gotowosc:6"), f.calls)                  // kolejne kroki wykonane mimo błędu wagi
        assertEquals(listOf(MorningStep.SLEEP, MorningStep.READINESS), o.saved); assertEquals(listOf(MorningStep.WEIGHT to "Nie udało się zapisać wagi."), o.failed)
        assertEquals("Zapisano: sen, gotowość. NIE zapisano: waga (Nie udało się zapisać wagi.).", o.message())
    }

    @Test fun wyjatekKrokuToTenKrokNiezapisanyZPowodem() {
        val f = Fake(throwOn = MorningStep.SLEEP)
        val o = run(f, "78", "7", 6) as MorningOutcome.Done
        assertEquals(listOf(MorningStep.WEIGHT, MorningStep.READINESS), o.saved)
        assertEquals(MorningStep.SLEEP, o.failed.single().first); assertTrue(o.failed.single().second.contains("boom")); assertTrue(o.message().contains("NIE zapisano: sen"))
    }

    @Test fun wszystkieKrokiNiepowodzenie() {
        val f = Fake(failWeight = "a", failSleep = "b", failReadiness = "c")
        val o = run(f, "78", "7", 6) as MorningOutcome.Done
        assertTrue(o.saved.isEmpty()); assertEquals(3, o.failed.size); assertEquals("Nic nie zapisano. Nie udało się: waga (a); sen (b); gotowość (c).", o.message())
    }
}
