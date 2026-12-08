package com.bioos.domain.diag

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pomiar czasów: wyłączony bez ujścia (no-op), a po włączeniu loguje WYŁĄCZNIE flow/etap i czas w ms (bez tekstu i audio). */
class TimingTest {
    @After fun off() { Timing.sink = null }

    @Test fun `bez ujscia nic nie loguje i zwraca wynik`() {
        assertEquals(42, Timing.stage("tekst", "x") { 42 })
    }

    @Test fun `z ujsciem loguje tylko nazwe etapu i milisekundy`() {
        val out = mutableListOf<String>()
        Timing.sink = { out += it }
        Timing.stage("tekst", "faza1_parsowanie_llm") { Thread.sleep(5) }
        Timing.log("stop", "od_wykrycia_konca_do_zatrzymania", 123)
        assertEquals(2, out.size)
        assertTrue(out[0], Regex("czas tekst/faza1_parsowanie_llm = \\d+ ms").matches(out[0]))
        assertEquals("czas stop/od_wykrycia_konca_do_zatrzymania = 123 ms", out[1])
    }
}
