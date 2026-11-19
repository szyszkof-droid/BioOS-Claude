package com.bioos.domain.voice

import com.bioos.data.voice.MyWordsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dopasowanie fonetyczne marek i nazw po rozpoznaniu mowy (tętnica → Piątnica), transkrypt z niepewnymi słowami, lista „moich słów” i podpowiedzi słownikowe. */
class PhoneticTest {
    private val brands = listOf("Piątnica", "Deco Morreno", "Mlekovita", "Bakoma", "Hochland", "Łaciate", "Danone")
    private val terms = VoiceTerms(myWords = listOf("Sporo"), brands = brands, names = listOf("Serek wiejski", "Płatki owsiane", "Jajka", "Masło orzechowe"))

    private fun tok(s: String) = s.split(" ")
    private fun suggest(spoken: String) = Phonetic.suggest(tok(spoken), 0, tok(spoken).size, terms.phoneticTargets())

    // ---------- dopasowanie fonetyczne ----------

    @Test fun `tetnica to Piatnica, dekomoreno to Deco Morreno`() {
        val a = suggest("tętnica")!!; assertEquals("Piątnica", a.to); assertTrue(a.similarity >= Phonetic.MIN_SIMILARITY)
        val b = suggest("dekomoreno")!!; assertEquals("Deco Morreno", b.to); assertEquals(1.0, b.similarity, 1e-9)
        assertEquals("Deco Morreno", suggest("deko moreno")!!.to)                                   // dwa słowa sklejone
    }

    @Test fun `normalizacja dzwiekow - ą ę, ó u, rz ż, ch h, ni ń, w v, podwojone litery`() {
        assertEquals(Phonetic.key("rzeżucha"), Phonetic.key("żeżuha")); assertEquals(Phonetic.key("góra"), Phonetic.key("gura"))
        assertEquals(Phonetic.key("chleb"), Phonetic.key("hleb")); assertEquals(Phonetic.key("koń"), Phonetic.key("kon")); assertEquals(Phonetic.key("Morreno"), Phonetic.key("moreno"))
        assertEquals(Phonetic.key("Mlekowita"), Phonetic.key("Mlekovita")); assertEquals(Phonetic.key("piątnica"), Phonetic.key("piatnica"))
        assertEquals(Phonetic.key("Deco"), Phonetic.key("Deko"))
    }

    @Test fun `brak prawa tylko nie jest dopasowywane do zadnej marki ani nazwy`() {
        for (w in listOf("brak", "prawa", "tylko", "brak prawa tylko", "prawa tylko")) assertNull(w, suggest(w))
        val review = TranscriptChecker.analyze("brak prawa tylko", terms)
        assertTrue(review.suggestions.isEmpty())                                                   // żadnej podpowiedzi
        assertEquals(listOf("prawa", "tylko"), review.uncertainWords)                              // „brak” ma 4 litery — poniżej minimum
    }

    @Test fun `prog fonetyczny jest osobny od literowek i ma dodatkowy warunek wspolnego poczatku lub konca`() {
        assertTrue(Phonetic.MIN_SIMILARITY < 0.8)                                                  // luźniejszy niż zwykłe literówki
        assertNull("krótkie słowa nie są dopasowywane", Phonetic.suggest(listOf("bak"), 0, 1, listOf("Bakoma")))
        assertNull("podobieństwo bez wspólnego brzegu odrzucone", Phonetic.suggest(listOf("zielonka"), 0, 1, listOf("Mlekovita")))
    }

    // ---------- transkrypt z niepewnymi słowami ----------

    @Test fun `transkrypt - niepewne slowo z podpowiedzia, reszta znana`() {
        val r = TranscriptChecker.analyze("dodaj tętnica 200 gramów serka", terms)
        assertTrue(r.needsReview); assertEquals(listOf("tętnica"), r.uncertainWords)
        val s = r.suggestions.single(); assertEquals("Piątnica", s.to); assertEquals(1, s.start)
        assertEquals("dodaj Piątnica 200 gramów serka", TranscriptChecker.apply(r.original, s))
    }

    @Test fun `poprawnie rozpoznane marki i nazwy oraz liczby i polecenia nie sa niepewne`() {
        val r = TranscriptChecker.analyze("dodaj 200 gramów serka wiejskiego Piątnica i dwa jajka oraz Sporo", terms)
        assertFalse(r.needsReview); assertTrue(r.suggestions.isEmpty())
        assertFalse(TranscriptChecker.analyze("Mlekovita płatki owsiane", terms).needsReview)
    }

    @Test fun `dwa slowa sklejone w podpowiedzi - zamiana obejmuje oba i zachowuje reszte tekstu`() {
        val text = "dodaj deko moreno 10 gramów, potem jajka"
        val s = Phonetic.suggest(tok(text), 1, 3, terms.phoneticTargets())!!
        assertEquals("Deco Morreno", s.to); assertEquals(2, s.endExclusive - s.start)
        assertEquals("dodaj Deco Morreno 10 gramów, potem jajka", TranscriptChecker.apply(text, s))
        // jedno sklejone słowo z transkryptu też dostaje podpowiedź (dekomoreno → Deco Morreno), a interpunkcja zostaje
        val r = TranscriptChecker.analyze("dodaj dekomoreno, 10 gramów", terms)
        assertEquals("dodaj Deco Morreno, 10 gramów", TranscriptChecker.apply(r.original, r.suggestions.single()))
    }

    @Test fun `analiza niczego nie zmienia - oryginal zostaje, a zamiana to osobne wywolanie`() {
        val text = "dodaj tętnica 200 g"
        val r = TranscriptChecker.analyze(text, terms)
        assertEquals(text, r.original); assertEquals(text, r.tokens.joinToString(" ") { it.text })
    }

    // ---------- lista podpowiedzi słownikowych ----------

    @Test fun `podpowiedz slownikowa - moje slowa pierwsze, potem marki, potem nazwy, bez duplikatow i w limitach`() {
        val hints = terms.sttHints()
        assertEquals("Sporo", hints.first()); assertTrue(hints.indexOf("Piątnica") < hints.indexOf("Serek wiejski"))
        assertEquals(hints.size, hints.distinctBy { it.lowercase() }.size)
        val big = VoiceTerms(myWords = listOf("Moje"), brands = (1..300).map { "Marka numer $it" }, names = emptyList()).sttHints()
        assertTrue(big.size <= SttVocabulary.MAX_TERMS); assertEquals("Moje", big.first())
        assertTrue(SttVocabulary.asPrompt(hints).contains("Sporo") && SttVocabulary.asPrompt(hints).contains("Piątnica"))
    }

    @Test fun `moje slowa - czyszczenie i odczyt zapisu`() {
        assertEquals("Deco Morreno", MyWordsStore.clean("  Deco   Morreno "))
        assertEquals(listOf("Piątnica", "Deco Morreno"), MyWordsStore.decode("Piątnica\n\n Deco Morreno \nPiątnica"))
        assertEquals(emptyList<String>(), MyWordsStore.decode(null))
    }

    @Test fun `cele fonetyczne - moje slowa wygrywaja, krotkie i duplikaty odpadaja`() {
        val t = VoiceTerms(myWords = listOf("Piątnica"), brands = listOf("piątnica", "Ab"), names = listOf("Mleko"))
        assertEquals(listOf("Piątnica", "Mleko"), t.phoneticTargets())
    }
}
