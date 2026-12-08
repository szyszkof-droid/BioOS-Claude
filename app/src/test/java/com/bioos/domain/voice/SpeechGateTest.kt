package com.bioos.domain.voice

import com.bioos.domain.voice.SpeechGate.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

/** Bramka dodań z mowy: frazy zaobserwowane na telefonie („A też te”, „Mhm”, angielska rozmowa) nie wchodzą do szkicu; polecenia, ilość z produktem, sam produkt i sama ilość tak. */
class SpeechGateTest {
    private val products = setOf("jajk", "twar", "mlek", "masł", "cebul")
    private val known: (String) -> Boolean = { w -> products.any { w.lowercase().startsWith(it) } }
    private fun v(t: String) = SpeechGate.classify(t, known)

    @Test fun `zaobserwowane na telefonie - cudza mowa i szum sa niepewne`() {
        for (t in listOf("A też te", "Nie.", "Mhm", "Keeping the session active with the dashboard account.", "Yeah, it's changed because it goes to the previous session", "It just tries to adjust", "", "Kochanie, gdzie są kluczyki od samochodu?", "Zaraz wracam, tylko odbiorę telefon."))
            assertEquals(t, Verdict.UNSURE, v(t))
    }

    @Test fun `program kulinarny - liczba mnoga pierwszej osoby i rozkaz do widzow nie sa poleceniem`() {
        assertEquals(Verdict.UNSURE, v("Dodajemy teraz masło do patelni"))
        // OGRANICZENIE reguły „ilość + znany produkt”: rozkaz do widzów z ilością i produktem przechodzi (nie da się go odróżnić od dyktowania bez czasownika) — trafia do szkicu jako „z mowy” i da się cofnąć
        assertEquals(Verdict.QUANTITY_AND_PRODUCT, v("Weźcie dwa jajka i wbijcie je do miski"))
    }

    @Test fun `polecenia przechodza bez znajomosci produktu`() {
        for (t in listOf("Dodaj kakao Deco Moreno 10 g", "Usuń cebulę", "Skasuj masło", "Nie, to było mleko 2%", "Popraw jajka na trzy", "Zjadłam jajka", "Zjadłem dwie kromki", "Mam twaróg", "Ile to razem?", "Wpisz oliwę"))
            assertEquals(t, Verdict.COMMAND, v(t))
    }

    @Test fun `ilosc z produktem`() {
        for (t in listOf("2 jajka", "sto gramów twarogu", "szklanka mleka", "pół szklanki mleka", "150 g cebuli", "jajka M 3 sztuki")) assertEquals(t, Verdict.QUANTITY_AND_PRODUCT, v(t))
    }

    @Test fun `sam znany produkt i sama ilosc to do uzupelnienia a nie niepewne - decyzja 98`() {
        for (t in listOf("jajka", "twaróg", "mleko", "dwa", "200 g", "sto gramów", "pół szklanki", "dwie łyżki")) assertEquals(t, Verdict.INCOMPLETE, v(t))
    }

    @Test fun `regresja z telefonu - Jogurt Bieluch i Cukier trafiaja do szkicu bez ilosci, szum jest niepewny`() {
        val knownLive: (String) -> Boolean = { w -> w.lowercase().let { it.startsWith("jogurt") || it.startsWith("bieluch") || it.startsWith("cukier") } }
        for (t in listOf("Jogurt Bieluch", "Cukier", "Jogurt Bieluch.", "cukier")) assertEquals(t, Verdict.INCOMPLETE, SpeechGate.classify(t, knownLive))   // znany produkt → „BEZ ILOŚCI” z mowy (decyzja 98)
        for (t in listOf("Mhm", "tak dokładnie", "kochanie gdzie są kluczyki", "")) assertEquals(t, Verdict.UNSURE, SpeechGate.classify(t, knownLive))   // bez rozpoznanego produktu / treści: niepewne
        assertEquals(Verdict.QUANTITY_AND_PRODUCT, SpeechGate.classify("200 g jogurtu Bieluch", knownLive))      // z ilością nadal przechodzi
        assertEquals(Verdict.COMMAND, SpeechGate.classify("Dodaj cukier", knownLive))                              // z czasownikiem nadal przechodzi
    }

    @Test fun `ilosc bez znanego produktu to niepewne`() {
        assertEquals(Verdict.UNSURE, v("dwa razy dziennie biorę lek")); assertEquals(Verdict.UNSURE, v("sto lat temu było inaczej"))
    }
}

class VoiceStopTest {
    @org.junit.Test fun `stop i stop i wyslij - same i na koncu wypowiedzi`() {
        org.junit.Assert.assertEquals(VoiceStop.Result("", false), VoiceStop.parse("Stop."))
        org.junit.Assert.assertEquals(VoiceStop.Result("", true), VoiceStop.parse("stop i wyślij"))
        org.junit.Assert.assertEquals(VoiceStop.Result("", true), VoiceStop.parse("Stop i wyslij!"))
        org.junit.Assert.assertEquals(VoiceStop.Result("2 jajka i 100 g twarogu", false), VoiceStop.parse("2 jajka i 100 g twarogu stop"))
        org.junit.Assert.assertEquals(VoiceStop.Result("Dodaj mleko", true), VoiceStop.parse("Dodaj mleko, stop i wyślij."))
        org.junit.Assert.assertEquals(VoiceStop.Result("", true), VoiceStop.parse("Wyślij."))
        org.junit.Assert.assertEquals(VoiceStop.Result("2 jajka", true), VoiceStop.parse("2 jajka, wyślij"))
        org.junit.Assert.assertEquals(VoiceStop.Result("", true), VoiceStop.parse("wyslij i stop"))
        org.junit.Assert.assertEquals(VoiceStop.Result("", false), VoiceStop.parse("koniec"))
        org.junit.Assert.assertEquals(VoiceStop.Result("", false), VoiceStop.parse("Zatrzymaj."))
    }

    @org.junit.Test fun `stop w srodku zdania i zwykle wypowiedzi nie sa poleceniem`() {
        for (t in listOf("stop kiedy tam dojdziemy", "dodaj mleko", "koniec dnia już blisko", "przystanek stopklatka", "", "to jest stoper")) org.junit.Assert.assertNull(t, VoiceStop.parse(t))
    }
}
