package com.bioos.domain.voice

import com.bioos.domain.voice.WakeGateMatcher.Rule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeGateMatcherTest {
    private fun m(s: String, r: Rule = Rule.R1) = WakeGateMatcher.matches(s, r)

    @Test fun `warianty zapisu hasla pasuja`() {
        for (s in listOf("Hej Bajo", "hej bajo.", "Hej, Bajo!", "hey bajo", "ej bajo", "Hejbajo", "hej Bajor", "Hej Bajo, dodaj dwa jajka")) assertTrue(s, m(s))
    }

    @Test fun `zwykla mowa i podobne slowa nie pasuja w R1`() {
        for (s in listOf("Kochanie, gdzie są kluczyki od samochodu?", "dodaj dwa jajka", "hej bajka", "hej ho", "Sto gramów twarogu", "", "bajka o żabie", "okap działa")) assertFalse(s, m(s))
    }

    @Test fun `R2 przyjmuje samo bajo, R1 nie`() { assertFalse(m("Bajo, dodaj mleko")); assertTrue(m("Bajo, dodaj mleko", Rule.R2)); assertFalse(m("bajka", Rule.R2)) }

    @Test fun `haslo musi byc na poczatku`() { assertFalse(m("dzisiaj na obiad jest zupa i potem powiedz hej bajo")) }

    @Test fun `reszta po hasle`() {
        assertEquals("dodaj dwa jajka", WakeGateMatcher.remainder("Hej Bajo, dodaj dwa jajka"))
        assertEquals("", WakeGateMatcher.remainder("Hej bajo."))
        assertEquals(null, WakeGateMatcher.remainder("dodaj dwa jajka"))
    }

    @Test fun `Moje slowa dodaja cele`() {
        assertFalse(WakeGateMatcher.matches("hej kuchnio", Rule.R1)); assertTrue(WakeGateMatcher.matches("hej kuchnio", Rule.R1, listOf("hej bajo", "hej kuchnio")))
    }
}
